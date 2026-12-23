"""Model-agnostic 4-bit NF4 QLoRA trainer for CrowdOS-SLM.

Designed for single 24 GiB RTX 3090 GPUs running Python 3.10 + PyTorch cu121 +
transformers 4.46.x + peft 0.14.x + bitsandbytes 0.45.x, using standard
transformers.Trainer with exact assistant-only loss masking (-100 on system/user
prompt tokens) so training is immune to TRL version drift and produces clean
ChatML supervision.
"""

from __future__ import annotations

import argparse
import datetime
import inspect
import json
import math
import os
import random
import re
import time
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Tuple

try:
    import yaml
except ImportError:  # pragma: no cover
    yaml = None

try:
    import torch
    from torch.utils.data import Dataset as TorchDataset
except ImportError:  # pragma: no cover
    torch = None
    TorchDataset = object


DEFAULT_TARGET_MODULES = [
    "q_proj",
    "k_proj",
    "v_proj",
    "o_proj",
    "gate_proj",
    "up_proj",
    "down_proj",
]

DEFAULT_CONFIG: Dict[str, Any] = {
    "model_path": "Qwen/Qwen2.5-7B-Instruct",
    "train_file": "",
    "val_file": "",
    "output_dir": "./outputs/crowdos-slm-lora",
    "epochs": 3.0,
    "batch_size": 2,
    "grad_accum": 8,
    "lr": 2e-4,
    "max_seq_len": 1536,
    "seed": 42,
    "max_steps": -1,
    "lora_r": 16,
    "lora_alpha": 32,
    "lora_dropout": 0.05,
    "target_modules": list(DEFAULT_TARGET_MODULES),
    "warmup_ratio": 0.05,
    "weight_decay": 0.01,
    "max_grad_norm": 1.0,
    "logging_steps": 10,
    "eval_steps": 50,
    "save_total_limit": 2,
    "gradient_checkpointing": True,
    "use_4bit": True,
    "bnb_4bit_quant_type": "nf4",
    "bnb_4bit_use_double_quant": True,
    "bnb_4bit_compute_dtype": "bfloat16",
    "optim": "paged_adamw_8bit",
    "lr_scheduler_type": "cosine",
}

_PRIVATE_PATH_RE = re.compile(
    r"(?:/(?:data|home|root|mnt|media|Users)/[^\s\"']+|[A-Za-z]:\\[^\s\"']+)"
)
_IPV4_RE = re.compile(r"\b(?:\d{1,3}\.){3}\d{1,3}\b")


def sanitize_path_label(value: Optional[str]) -> Optional[str]:
    """Return a clean, non-private label (HF repo id or basename) for any path."""
    if value is None:
        return None
    raw = str(value).strip()
    if not raw:
        return None
    normalized = raw.replace("\\", "/").rstrip("/")
    # Keep public HuggingFace-style repo ids like "Qwen/Qwen2.5-7B-Instruct" or "BAAI/bge-m3".
    parts = [p for p in normalized.split("/") if p]
    if (
        len(parts) == 2
        and not normalized.startswith(("/", "~", "."))
        and ":" not in normalized
        and parts[0].lower() not in {"data", "home", "tmp", "var", "opt", "mnt", "media", "users"}
    ):
        return f"{parts[0]}/{parts[1]}"
    return parts[-1] if parts else raw


def scrub_private_text(text: str) -> str:
    """Strip accidental filesystem paths or IPv4 addresses from log/report text."""
    cleaned = _PRIVATE_PATH_RE.sub(lambda m: sanitize_path_label(m.group(0)) or "<path>", text)
    cleaned = _IPV4_RE.sub("<redacted-ip>", cleaned)
    return cleaned


def _pick(mapping: Dict[str, Any], *keys: str) -> Any:
    for key in keys:
        if key in mapping and mapping[key] is not None:
            return mapping[key]
    return None


def load_training_config(config_path: Optional[str | Path]) -> Dict[str, Any]:
    """Load training configuration from a flat or nested YAML file with safe defaults."""
    cfg: Dict[str, Any] = dict(DEFAULT_CONFIG)
    cfg["target_modules"] = list(DEFAULT_TARGET_MODULES)
    if not config_path:
        return cfg

    path = Path(config_path)
    if not path.is_file():
        raise FileNotFoundError(f"Training config YAML not found: {path}")
    if yaml is None:
        raise ImportError("PyYAML is required to load YAML configs (`pip install pyyaml`).")

    with path.open("r", encoding="utf-8") as fh:
        raw = yaml.safe_load(fh) or {}
    if not isinstance(raw, dict):
        raise ValueError(f"Training config must be a YAML mapping, got {type(raw).__name__}")

    # Support both flat YAML keys and nested sections (model/quantization/lora/training/data/output).
    merged_flat: Dict[str, Any] = {}
    for k, v in raw.items():
        if not isinstance(v, dict):
            merged_flat[k] = v

    model_sec = raw.get("model") if isinstance(raw.get("model"), dict) else {}
    quant_sec = raw.get("quantization") if isinstance(raw.get("quantization"), dict) else {}
    lora_sec = raw.get("lora") if isinstance(raw.get("lora"), dict) else {}
    train_sec = raw.get("training") if isinstance(raw.get("training"), dict) else {}
    data_sec = raw.get("data") if isinstance(raw.get("data"), dict) else {}
    out_sec = raw.get("output") if isinstance(raw.get("output"), dict) else {}

    mapping_rules: List[Tuple[str, Any]] = [
        (
            "model_path",
            _pick(model_sec, "model_path", "name_or_path", "base_model", "model_name_or_path")
            or _pick(merged_flat, "model_path", "base_model", "model_name_or_path"),
        ),
        (
            "train_file",
            _pick(data_sec, "train_file", "train_path")
            or _pick(merged_flat, "train_file", "train_path"),
        ),
        (
            "val_file",
            _pick(data_sec, "val_file", "eval_file", "val_path")
            or _pick(merged_flat, "val_file", "eval_file", "val_path"),
        ),
        (
            "output_dir",
            _pick(out_sec, "output_dir", "dir")
            or _pick(train_sec, "output_dir")
            or _pick(merged_flat, "output_dir"),
        ),
        (
            "epochs",
            _pick(train_sec, "epochs", "num_train_epochs")
            if _pick(train_sec, "epochs", "num_train_epochs") is not None
            else _pick(merged_flat, "epochs", "num_train_epochs"),
        ),
        (
            "batch_size",
            _pick(train_sec, "batch_size", "per_device_train_batch_size")
            if _pick(train_sec, "batch_size", "per_device_train_batch_size") is not None
            else _pick(merged_flat, "batch_size", "per_device_train_batch_size"),
        ),
        (
            "grad_accum",
            _pick(train_sec, "grad_accum", "gradient_accumulation_steps")
            if _pick(train_sec, "grad_accum", "gradient_accumulation_steps") is not None
            else _pick(merged_flat, "grad_accum", "gradient_accumulation_steps"),
        ),
        (
            "lr",
            _pick(train_sec, "lr", "learning_rate")
            if _pick(train_sec, "lr", "learning_rate") is not None
            else _pick(merged_flat, "lr", "learning_rate"),
        ),
        (
            "max_seq_len",
            _pick(train_sec, "max_seq_len", "max_seq_length", "max_length")
            or _pick(data_sec, "max_seq_len", "max_seq_length")
            or _pick(merged_flat, "max_seq_len", "max_seq_length", "max_length"),
        ),
        (
            "seed",
            _pick(train_sec, "seed")
            if _pick(train_sec, "seed") is not None
            else _pick(merged_flat, "seed"),
        ),
        (
            "max_steps",
            _pick(train_sec, "max_steps")
            if _pick(train_sec, "max_steps") is not None
            else _pick(merged_flat, "max_steps"),
        ),
        (
            "lora_r",
            _pick(lora_sec, "r", "lora_r")
            if _pick(lora_sec, "r", "lora_r") is not None
            else _pick(merged_flat, "lora_r", "r"),
        ),
        (
            "lora_alpha",
            _pick(lora_sec, "lora_alpha", "alpha")
            if _pick(lora_sec, "lora_alpha", "alpha") is not None
            else _pick(merged_flat, "lora_alpha", "alpha"),
        ),
        (
            "lora_dropout",
            _pick(lora_sec, "lora_dropout", "dropout")
            if _pick(lora_sec, "lora_dropout", "dropout") is not None
            else _pick(merged_flat, "lora_dropout", "dropout"),
        ),
        (
            "target_modules",
            _pick(lora_sec, "target_modules")
            or _pick(merged_flat, "target_modules"),
        ),
        (
            "warmup_ratio",
            _pick(train_sec, "warmup_ratio")
            if _pick(train_sec, "warmup_ratio") is not None
            else _pick(merged_flat, "warmup_ratio"),
        ),
        (
            "weight_decay",
            _pick(train_sec, "weight_decay")
            if _pick(train_sec, "weight_decay") is not None
            else _pick(merged_flat, "weight_decay"),
        ),
        (
            "max_grad_norm",
            _pick(train_sec, "max_grad_norm")
            if _pick(train_sec, "max_grad_norm") is not None
            else _pick(merged_flat, "max_grad_norm"),
        ),
        (
            "logging_steps",
            _pick(train_sec, "logging_steps")
            if _pick(train_sec, "logging_steps") is not None
            else _pick(merged_flat, "logging_steps"),
        ),
        (
            "eval_steps",
            _pick(train_sec, "eval_steps")
            if _pick(train_sec, "eval_steps") is not None
            else _pick(merged_flat, "eval_steps"),
        ),
        (
            "save_total_limit",
            _pick(train_sec, "save_total_limit")
            if _pick(train_sec, "save_total_limit") is not None
            else _pick(merged_flat, "save_total_limit"),
        ),
        (
            "gradient_checkpointing",
            _pick(train_sec, "gradient_checkpointing")
            if _pick(train_sec, "gradient_checkpointing") is not None
            else _pick(merged_flat, "gradient_checkpointing"),
        ),
        (
            "use_4bit",
            _pick(quant_sec, "load_in_4bit", "use_4bit")
            if _pick(quant_sec, "load_in_4bit", "use_4bit") is not None
            else _pick(merged_flat, "load_in_4bit", "use_4bit"),
        ),
        (
            "bnb_4bit_quant_type",
            _pick(quant_sec, "bnb_4bit_quant_type", "quant_type")
            or _pick(merged_flat, "bnb_4bit_quant_type"),
        ),
        (
            "bnb_4bit_use_double_quant",
            _pick(quant_sec, "bnb_4bit_use_double_quant", "double_quant")
            if _pick(quant_sec, "bnb_4bit_use_double_quant", "double_quant") is not None
            else _pick(merged_flat, "bnb_4bit_use_double_quant"),
        ),
        (
            "bnb_4bit_compute_dtype",
            _pick(quant_sec, "bnb_4bit_compute_dtype", "compute_dtype")
            or _pick(merged_flat, "bnb_4bit_compute_dtype"),
        ),
        (
            "optim",
            _pick(train_sec, "optim", "optimizer")
            or _pick(merged_flat, "optim", "optimizer"),
        ),
        (
            "lr_scheduler_type",
            _pick(train_sec, "lr_scheduler_type", "lr_scheduler")
            or _pick(merged_flat, "lr_scheduler_type", "lr_scheduler"),
        ),
    ]

    for key, val in mapping_rules:
        if val is not None:
            cfg[key] = val

    # Coerce numeric types safely (handles YAML scientific notation strings like "2e-4").
    cfg["epochs"] = float(cfg["epochs"])
    cfg["batch_size"] = int(cfg["batch_size"])
    cfg["grad_accum"] = int(cfg["grad_accum"])
    cfg["lr"] = float(cfg["lr"])
    cfg["max_seq_len"] = int(cfg["max_seq_len"])
    cfg["seed"] = int(cfg["seed"])
    cfg["max_steps"] = int(cfg["max_steps"])
    cfg["lora_r"] = int(cfg["lora_r"])
    cfg["lora_alpha"] = int(cfg["lora_alpha"])
    cfg["lora_dropout"] = float(cfg["lora_dropout"])
    cfg["warmup_ratio"] = float(cfg["warmup_ratio"])
    cfg["weight_decay"] = float(cfg["weight_decay"])
    cfg["max_grad_norm"] = float(cfg["max_grad_norm"])
    cfg["logging_steps"] = int(cfg["logging_steps"])
    cfg["eval_steps"] = int(cfg["eval_steps"])
    cfg["save_total_limit"] = int(cfg["save_total_limit"])
    cfg["gradient_checkpointing"] = bool(cfg["gradient_checkpointing"])
    cfg["use_4bit"] = bool(cfg["use_4bit"])
    cfg["bnb_4bit_use_double_quant"] = bool(cfg["bnb_4bit_use_double_quant"])
    if isinstance(cfg["target_modules"], str):
        cfg["target_modules"] = [m.strip() for m in cfg["target_modules"].split(",") if m.strip()]
    else:
        cfg["target_modules"] = list(cfg["target_modules"])
    return cfg


def extract_messages_from_record(record: Dict[str, Any]) -> List[Dict[str, str]]:
    """Normalize a JSONL SFT record into a validated ChatML messages list."""
    if "messages" in record and isinstance(record["messages"], list):
        msgs: List[Dict[str, str]] = []
        for item in record["messages"]:
            if isinstance(item, dict) and "role" in item and "content" in item:
                msgs.append({
                    "role": str(item["role"]).strip(),
                    "content": str(item["content"]),
                })
        return msgs

    # Fallback support for instruction/input/output or prompt/response schemas.
    if "instruction" in record and "output" in record:
        user_content = str(record["instruction"])
        extra = str(record.get("input", "")).strip()
        if extra:
            user_content = f"{user_content}\n\n{extra}"
        msgs = []
        if record.get("system"):
            msgs.append({"role": "system", "content": str(record["system"])})
        msgs.append({"role": "user", "content": user_content})
        msgs.append({"role": "assistant", "content": str(record["output"])})
        return msgs

    if "prompt" in record and "response" in record:
        return [
            {"role": "user", "content": str(record["prompt"])},
            {"role": "assistant", "content": str(record["response"])},
        ]

    raise ValueError("SFT record must contain 'messages', 'instruction'/'output', or 'prompt'/'response'.")


def load_jsonl_records(path: str | Path) -> List[Dict[str, Any]]:
    """Load non-empty JSON objects from a UTF-8 JSONL file."""
    records: List[Dict[str, Any]] = []
    with Path(path).open("r", encoding="utf-8") as fh:
        for line_no, raw_line in enumerate(fh, start=1):
            line = raw_line.strip()
            if not line:
                continue
            try:
                obj = json.loads(line)
            except json.JSONDecodeError as exc:
                raise ValueError(f"Invalid JSON at {path}:{line_no}: {exc}") from exc
            if not isinstance(obj, dict):
                raise ValueError(f"Expected JSON object at {path}:{line_no}")
            records.append(obj)
    return records


def _tokenize_no_special(tokenizer: Any, text: str) -> List[int]:
    encoded = tokenizer(text, add_special_tokens=False)
    ids = encoded["input_ids"] if isinstance(encoded, dict) else encoded.input_ids
    return [int(x) for x in ids]


def encode_chat_sample(
    messages: Sequence[Dict[str, str]],
    tokenizer: Any,
    max_seq_len: int = 1536,
) -> Optional[Dict[str, List[int]]]:
    """Encode ChatML messages with exact assistant-only loss masking (-100 on prompt turns).

    Supervises ONLY assistant response tokens plus the turn-closing EOS token
    (e.g. ``<|im_end|>`` for Qwen2.5 ChatML). Returns ``None`` if truncation leaves
    zero supervised tokens.
    """
    assistant_indices = [i for i, m in enumerate(messages) if m.get("role") == "assistant"]
    if not assistant_indices:
        return None

    use_template = bool(
        hasattr(tokenizer, "apply_chat_template") and getattr(tokenizer, "chat_template", None)
    )
    eos_token = getattr(tokenizer, "eos_token", None) or "<|im_end|>"
    input_ids: List[int] = []
    labels: List[int] = []

    if use_template:
        prev_text = ""
        last_asst_idx = assistant_indices[-1]
        for idx in assistant_indices:
            prefix_with_gen = tokenizer.apply_chat_template(
                list(messages[:idx]),
                tokenize=False,
                add_generation_prompt=True,
            )
            upto_turn = tokenizer.apply_chat_template(
                list(messages[: idx + 1]),
                tokenize=False,
                add_generation_prompt=False,
            )

            if prev_text and prefix_with_gen.startswith(prev_text):
                prompt_segment = prefix_with_gen[len(prev_text) :]
            else:
                prompt_segment = prefix_with_gen

            if upto_turn.startswith(prefix_with_gen):
                answer_segment = upto_turn[len(prefix_with_gen) :]
            else:
                answer_segment = str(messages[idx].get("content", "")) + eos_token

            prev_text = upto_turn

            # On the final assistant turn, trim trailing newline right after EOS token
            # so supervision terminates cleanly at <|im_end|> (eos_token_id).
            if idx == last_asst_idx and eos_token and answer_segment.endswith(eos_token + "\n"):
                answer_segment = answer_segment[:-1]

            prompt_ids = _tokenize_no_special(tokenizer, prompt_segment)
            answer_ids = _tokenize_no_special(tokenizer, answer_segment)

            input_ids.extend(prompt_ids)
            labels.extend([-100] * len(prompt_ids))
            input_ids.extend(answer_ids)
            labels.extend(answer_ids)
    else:
        # Clean deterministic ChatML fallback for tokenizers without a chat_template.
        last_asst_idx = assistant_indices[-1]
        for idx, msg in enumerate(messages):
            role = msg.get("role", "user")
            content = str(msg.get("content", ""))
            if role == "assistant":
                header_ids = _tokenize_no_special(tokenizer, "<|im_start|>assistant\n")
                tail = "" if idx == last_asst_idx else "\n"
                ans_ids = _tokenize_no_special(tokenizer, f"{content}{eos_token}{tail}")
                input_ids.extend(header_ids)
                labels.extend([-100] * len(header_ids))
                input_ids.extend(ans_ids)
                labels.extend(ans_ids)
            else:
                seg_ids = _tokenize_no_special(
                    tokenizer, f"<|im_start|>{role}\n{content}{eos_token}\n"
                )
                input_ids.extend(seg_ids)
                labels.extend([-100] * len(seg_ids))

    if max_seq_len > 0 and len(input_ids) > max_seq_len:
        input_ids = input_ids[:max_seq_len]
        labels = labels[:max_seq_len]

    if not any(lbl != -100 for lbl in labels):
        return None

    return {
        "input_ids": input_ids,
        "attention_mask": [1] * len(input_ids),
        "labels": labels,
    }


class ChatSFTDataset(TorchDataset):
    """Pre-tokenized ChatML SFT dataset with exact assistant-only label masking."""

    def __init__(
        self,
        records: Sequence[Dict[str, Any]],
        tokenizer: Any,
        max_seq_len: int = 1536,
    ) -> None:
        self.samples: List[Dict[str, List[int]]] = []
        self.skipped_count: int = 0
        self.truncated_count: int = 0

        for record in records:
            messages = extract_messages_from_record(record)
            encoded = encode_chat_sample(messages, tokenizer, max_seq_len=max_seq_len)
            if encoded is None:
                self.skipped_count += 1
                continue
            if len(encoded["input_ids"]) >= max_seq_len:
                self.truncated_count += 1
            self.samples.append(encoded)

    def __len__(self) -> int:
        return len(self.samples)

    def __getitem__(self, idx: int) -> Dict[str, List[int]]:
        return self.samples[idx]


class ChatSFTCollator:
    """Dynamic-padding collator preserving EOS attention_mask even when pad_token == eos_token."""

    def __init__(self, pad_token_id: int, pad_to_multiple_of: Optional[int] = 8) -> None:
        self.pad_token_id = int(pad_token_id)
        self.pad_to_multiple_of = pad_to_multiple_of

    def __call__(self, features: Sequence[Dict[str, List[int]]]) -> Dict[str, Any]:
        if torch is None:  # pragma: no cover
            raise ImportError("PyTorch is required to collate training batches.")

        max_len = max(len(f["input_ids"]) for f in features)
        if self.pad_to_multiple_of and max_len % self.pad_to_multiple_of != 0:
            max_len = ((max_len // self.pad_to_multiple_of) + 1) * self.pad_to_multiple_of

        batch_input_ids: List[List[int]] = []
        batch_attention_mask: List[List[int]] = []
        batch_labels: List[List[int]] = []

        for f in features:
            seq_len = len(f["input_ids"])
            pad_len = max_len - seq_len
            batch_input_ids.append(f["input_ids"] + [self.pad_token_id] * pad_len)
            batch_attention_mask.append(f["attention_mask"] + [0] * pad_len)
            batch_labels.append(f["labels"] + [-100] * pad_len)

        return {
            "input_ids": torch.tensor(batch_input_ids, dtype=torch.long),
            "attention_mask": torch.tensor(batch_attention_mask, dtype=torch.long),
            "labels": torch.tensor(batch_labels, dtype=torch.long),
        }


def _set_deterministic_seed(seed: int) -> None:
    random.seed(seed)
    os.environ["PYTHONHASHSEED"] = str(seed)
    try:
        import numpy as np

        np.random.seed(seed)
    except ImportError:  # pragma: no cover
        pass
    if torch is not None:
        torch.manual_seed(seed)
        if torch.cuda.is_available():
            torch.cuda.manual_seed_all(seed)


def _resolve_compute_dtype(name: str) -> Any:
    assert torch is not None
    normalized = str(name).strip().lower()
    if normalized in {"bf16", "bfloat16"}:
        if torch.cuda.is_available() and torch.cuda.is_bf16_supported():
            return torch.bfloat16
        return torch.float16 if torch.cuda.is_available() else torch.float32
    if normalized in {"fp16", "float16"}:
        return torch.float16 if torch.cuda.is_available() else torch.float32
    return torch.float32


def _count_parameters(model: Any) -> Tuple[int, int]:
    trainable = 0
    total = 0
    for param in model.parameters():
        n = param.numel()
        total += n
        if param.requires_grad:
            trainable += n
    return trainable, total


def train_qlora(cfg: Dict[str, Any], dry_run: bool = False) -> Dict[str, Any]:
    """Execute 4-bit NF4 QLoRA fine-tuning and write sanitized adapter + summary artifacts."""
    if not cfg.get("train_file"):
        raise ValueError("--train-file (or YAML data.train_file) is required.")
    if not cfg.get("model_path"):
        raise ValueError("--model-path (or YAML model.name_or_path) is required.")

    train_path = Path(cfg["train_file"])
    if not train_path.is_file():
        raise FileNotFoundError(f"Train JSONL file not found: {train_path}")

    val_path = Path(cfg["val_file"]) if cfg.get("val_file") else None
    if val_path is not None and not val_path.is_file():
        raise FileNotFoundError(f"Validation JSONL file not found: {val_path}")

    output_dir = Path(cfg["output_dir"])
    output_dir.mkdir(parents=True, exist_ok=True)

    seed = int(cfg["seed"])
    _set_deterministic_seed(seed)

    from transformers import (
        AutoModelForCausalLM,
        AutoTokenizer,
        BitsAndBytesConfig,
        Trainer,
        TrainingArguments,
    )

    model_path = str(cfg["model_path"])
    local_only = os.path.isdir(model_path)

    tokenizer = AutoTokenizer.from_pretrained(
        model_path,
        local_files_only=local_only,
        use_fast=True,
    )
    if tokenizer.pad_token is None:
        tokenizer.pad_token = tokenizer.eos_token
    tokenizer.padding_side = "right"

    train_records = load_jsonl_records(train_path)
    val_records = load_jsonl_records(val_path) if val_path is not None else []

    max_seq_len = int(cfg["max_seq_len"])
    train_dataset = ChatSFTDataset(train_records, tokenizer, max_seq_len=max_seq_len)
    val_dataset = (
        ChatSFTDataset(val_records, tokenizer, max_seq_len=max_seq_len)
        if val_records
        else None
    )

    if len(train_dataset) == 0:
        raise ValueError("Train dataset has 0 valid samples after assistant-only masking.")

    if dry_run:
        summary = {
            "mode": "dry_run",
            "base_model": sanitize_path_label(model_path),
            "train_samples": len(train_dataset),
            "train_skipped": train_dataset.skipped_count,
            "train_truncated": train_dataset.truncated_count,
            "val_samples": len(val_dataset) if val_dataset is not None else 0,
            "max_seq_len": max_seq_len,
            "seed": seed,
        }
        return summary

    if torch is None:
        raise ImportError("PyTorch is required to run QLoRA training.")

    from peft import LoraConfig, get_peft_model, prepare_model_for_kbit_training

    has_cuda = torch.cuda.is_available()
    compute_dtype = _resolve_compute_dtype(cfg.get("bnb_4bit_compute_dtype", "bfloat16"))
    use_bf16 = has_cuda and compute_dtype == torch.bfloat16
    use_fp16 = has_cuda and compute_dtype == torch.float16

    model_kwargs: Dict[str, Any] = {
        "local_files_only": local_only,
        "torch_dtype": compute_dtype,
    }
    if has_cuda and cfg.get("use_4bit", True):
        model_kwargs["quantization_config"] = BitsAndBytesConfig(
            load_in_4bit=True,
            bnb_4bit_quant_type=str(cfg.get("bnb_4bit_quant_type", "nf4")),
            bnb_4bit_use_double_quant=bool(cfg.get("bnb_4bit_use_double_quant", True)),
            bnb_4bit_compute_dtype=compute_dtype,
        )
        model_kwargs["device_map"] = {"": 0}
    elif has_cuda:
        model_kwargs["device_map"] = {"": 0}

    try:
        model = AutoModelForCausalLM.from_pretrained(
            model_path,
            attn_implementation="sdpa",
            **model_kwargs,
        )
    except Exception:
        model = AutoModelForCausalLM.from_pretrained(model_path, **model_kwargs)

    model.config.use_cache = False
    use_gc = bool(cfg.get("gradient_checkpointing", True))

    if has_cuda and cfg.get("use_4bit", True):
        model = prepare_model_for_kbit_training(
            model,
            use_gradient_checkpointing=use_gc,
            gradient_checkpointing_kwargs={"use_reentrant": False},
        )
    elif use_gc:
        model.gradient_checkpointing_enable(gradient_checkpointing_kwargs={"use_reentrant": False})

    lora_config = LoraConfig(
        r=int(cfg["lora_r"]),
        lora_alpha=int(cfg["lora_alpha"]),
        lora_dropout=float(cfg["lora_dropout"]),
        target_modules=list(cfg["target_modules"]),
        bias="none",
        task_type="CAUSAL_LM",
    )
    model = get_peft_model(model, lora_config)
    trainable_params, total_params = _count_parameters(model)

    if has_cuda:
        torch.cuda.reset_peak_memory_stats()

    max_steps = int(cfg["max_steps"])
    has_val = val_dataset is not None and len(val_dataset) > 0
    if has_val:
        if max_steps > 0:
            eval_strategy = "steps"
            eval_steps = max(1, min(int(cfg["eval_steps"]), max_steps))
            save_strategy = "no"
        else:
            eval_strategy = "epoch"
            eval_steps = None
            save_strategy = "epoch"
    else:
        eval_strategy = "no"
        eval_steps = None
        save_strategy = "no" if max_steps > 0 else "epoch"

    ta_params = inspect.signature(TrainingArguments.__init__).parameters
    eval_key = "eval_strategy" if "eval_strategy" in ta_params else "evaluation_strategy"

    optim_name = str(cfg.get("optim", "paged_adamw_8bit"))
    if not has_cuda and "8bit" in optim_name:
        optim_name = "adamw_torch"

    ta_kwargs: Dict[str, Any] = {
        "output_dir": str(output_dir),
        "num_train_epochs": float(cfg["epochs"]),
        "max_steps": max_steps,
        "per_device_train_batch_size": int(cfg["batch_size"]),
        "per_device_eval_batch_size": max(1, int(cfg["batch_size"])),
        "gradient_accumulation_steps": int(cfg["grad_accum"]),
        "learning_rate": float(cfg["lr"]),
        "lr_scheduler_type": str(cfg.get("lr_scheduler_type", "cosine")),
        "warmup_ratio": float(cfg["warmup_ratio"]),
        "weight_decay": float(cfg["weight_decay"]),
        "max_grad_norm": float(cfg["max_grad_norm"]),
        "optim": optim_name,
        "bf16": use_bf16,
        "fp16": use_fp16,
        "logging_steps": max(1, int(cfg["logging_steps"])),
        eval_key: eval_strategy,
        "save_strategy": save_strategy,
        "save_total_limit": int(cfg["save_total_limit"]),
        "gradient_checkpointing": use_gc,
        "seed": seed,
        "data_seed": seed,
        "remove_unused_columns": False,
        "report_to": "none",
        "dataloader_pin_memory": has_cuda,
    }
    if eval_steps is not None:
        ta_kwargs["eval_steps"] = eval_steps
    if use_gc and "gradient_checkpointing_kwargs" in ta_params:
        ta_kwargs["gradient_checkpointing_kwargs"] = {"use_reentrant": False}

    training_args = TrainingArguments(**ta_kwargs)
    collator = ChatSFTCollator(pad_token_id=tokenizer.pad_token_id, pad_to_multiple_of=8)

    trainer = Trainer(
        model=model,
        args=training_args,
        train_dataset=train_dataset,
        eval_dataset=val_dataset if has_val else None,
        data_collator=collator,
    )

    t0 = time.time()
    train_result = trainer.train()
    train_elapsed = time.time() - t0

    eval_metrics: Dict[str, Any] = {}
    if has_val:
        eval_metrics = trainer.evaluate()

    # Save LoRA adapter weights (safetensors) + adapter_config.json + tokenizer cleanly.
    model.save_pretrained(str(output_dir), safe_serialization=True)
    tokenizer.save_pretrained(str(output_dir))

    peak_vram_gb: Optional[float] = None
    gpu_name: Optional[str] = None
    if has_cuda:
        peak_vram_gb = round(torch.cuda.max_memory_allocated() / (1024.0 ** 3), 3)
        gpu_name = torch.cuda.get_device_name(0)

    eval_loss = eval_metrics.get("eval_loss")
    eval_ppl = None
    if isinstance(eval_loss, (int, float)) and eval_loss < 50.0:
        eval_ppl = round(math.exp(float(eval_loss)), 4)

    loss_history: List[Dict[str, Any]] = []
    for entry in getattr(trainer.state, "log_history", []):
        point: Dict[str, Any] = {}
        for k in ("step", "epoch", "loss", "eval_loss", "learning_rate", "grad_norm"):
            if k in entry and isinstance(entry[k], (int, float)):
                point[k] = round(float(entry[k]), 6) if k != "step" else int(entry[k])
        if point and ("loss" in point or "eval_loss" in point):
            loss_history.append(point)

    saved_files = sorted(
        p.name
        for p in output_dir.iterdir()
        if p.is_file() and p.name in {
            "adapter_model.safetensors",
            "adapter_config.json",
            "tokenizer.json",
            "tokenizer_config.json",
            "special_tokens_map.json",
            "vocab.json",
            "merges.txt",
        }
    )

    summary: Dict[str, Any] = {
        "schema_version": "1.0",
        "trained_at_utc": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "base_model": sanitize_path_label(model_path),
        "output_adapter": sanitize_path_label(str(output_dir)),
        "dataset": {
            "train_file_name": sanitize_path_label(str(train_path)),
            "val_file_name": sanitize_path_label(str(val_path)) if val_path else None,
            "train_samples": len(train_dataset),
            "train_skipped": train_dataset.skipped_count,
            "train_truncated": train_dataset.truncated_count,
            "val_samples": len(val_dataset) if val_dataset is not None else 0,
            "assistant_only_loss_masking": True,
        },
        "parameters": {
            "trainable_params": trainable_params,
            "total_params": total_params,
            "trainable_percent": round(100.0 * trainable_params / max(1, total_params), 4),
        },
        "quantization": {
            "load_in_4bit": bool(has_cuda and cfg.get("use_4bit", True)),
            "quant_type": str(cfg.get("bnb_4bit_quant_type", "nf4")),
            "double_quant": bool(cfg.get("bnb_4bit_use_double_quant", True)),
            "compute_dtype": str(compute_dtype).replace("torch.", ""),
        },
        "lora": {
            "r": int(cfg["lora_r"]),
            "lora_alpha": int(cfg["lora_alpha"]),
            "lora_dropout": float(cfg["lora_dropout"]),
            "target_modules": list(cfg["target_modules"]),
        },
        "hyperparameters": {
            "epochs": float(cfg["epochs"]),
            "max_steps": max_steps,
            "per_device_batch_size": int(cfg["batch_size"]),
            "gradient_accumulation_steps": int(cfg["grad_accum"]),
            "effective_batch_size": int(cfg["batch_size"]) * int(cfg["grad_accum"]),
            "learning_rate": float(cfg["lr"]),
            "lr_scheduler_type": str(cfg.get("lr_scheduler_type", "cosine")),
            "warmup_ratio": float(cfg["warmup_ratio"]),
            "weight_decay": float(cfg["weight_decay"]),
            "max_seq_len": max_seq_len,
            "optimizer": optim_name,
            "gradient_checkpointing": use_gc,
            "seed": seed,
        },
        "hardware": {
            "device": "cuda" if has_cuda else "cpu",
            "gpu_name": gpu_name,
            "peak_vram_gb": peak_vram_gb,
        },
        "metrics": {
            "global_step": int(getattr(train_result, "global_step", 0)),
            "train_loss": round(float(getattr(train_result, "training_loss", 0.0)), 6),
            "eval_loss": round(float(eval_loss), 6) if isinstance(eval_loss, (int, float)) else None,
            "eval_perplexity": eval_ppl,
            "train_runtime_sec": round(train_elapsed, 2),
            "train_samples_per_second": round(
                float(getattr(train_result, "metrics", {}).get("train_samples_per_second", 0.0)), 3
            ),
        },
        "loss_history": loss_history,
        "saved_files": saved_files,
    }

    summary_path = output_dir / "training_summary.json"
    summary_text = scrub_private_text(json.dumps(summary, ensure_ascii=False, indent=2) + "\n")
    summary_path.write_text(summary_text, encoding="utf-8", newline="\n")
    return json.loads(summary_text)


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="CrowdOS-SLM model-agnostic 4-bit NF4 QLoRA trainer (assistant-only loss masking)."
    )
    parser.add_argument("--config", type=str, default=None, help="Path to YAML training config.")
    parser.add_argument("--model-path", type=str, default=None, help="Base model path or HF repo id.")
    parser.add_argument("--train-file", type=str, default=None, help="Training SFT JSONL file.")
    parser.add_argument("--val-file", type=str, default=None, help="Validation SFT JSONL file.")
    parser.add_argument("--output-dir", type=str, default=None, help="Directory to save LoRA adapter & summary.")
    parser.add_argument("--epochs", type=float, default=None, help="Number of training epochs.")
    parser.add_argument("--batch-size", type=int, default=None, help="Per-device train batch size.")
    parser.add_argument("--grad-accum", type=int, default=None, help="Gradient accumulation steps.")
    parser.add_argument("--lr", type=float, default=None, help="Peak learning rate.")
    parser.add_argument("--max-seq-len", type=int, default=None, help="Maximum sequence length.")
    parser.add_argument("--seed", type=int, default=None, help="Deterministic random seed.")
    parser.add_argument("--max-steps", type=int, default=None, help="Optional max optimizer steps (-1 for full epochs).")
    parser.add_argument("--lora-r", type=int, default=None, help="LoRA rank r.")
    parser.add_argument("--lora-alpha", type=int, default=None, help="LoRA scaling alpha.")
    parser.add_argument("--lora-dropout", type=float, default=None, help="LoRA dropout.")
    parser.add_argument("--logging-steps", type=int, default=None, help="Logging interval in steps.")
    parser.add_argument("--eval-steps", type=int, default=None, help="Eval interval when --max-steps > 0.")
    parser.add_argument("--dry-run", action="store_true", help="Validate config & dataset masking without training.")
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = build_arg_parser()
    args = parser.parse_args(argv)
    cfg = load_training_config(args.config)

    overrides = {
        "model_path": args.model_path,
        "train_file": args.train_file,
        "val_file": args.val_file,
        "output_dir": args.output_dir,
        "epochs": args.epochs,
        "batch_size": args.batch_size,
        "grad_accum": args.grad_accum,
        "lr": args.lr,
        "max_seq_len": args.max_seq_len,
        "seed": args.seed,
        "max_steps": args.max_steps,
        "lora_r": args.lora_r,
        "lora_alpha": args.lora_alpha,
        "lora_dropout": args.lora_dropout,
        "logging_steps": args.logging_steps,
        "eval_steps": args.eval_steps,
    }
    for key, val in overrides.items():
        if val is not None:
            cfg[key] = val

    summary = train_qlora(cfg, dry_run=args.dry_run)
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
