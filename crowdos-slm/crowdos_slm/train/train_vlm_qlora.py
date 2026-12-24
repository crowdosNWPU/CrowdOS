# Copyright 2019-2026 CrowdOS Group, Northwestern Polytechnical University.
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#   https://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

"""4-bit NF4 QLoRA multimodal trainer for CrowdOS-VLM (Qwen2-VL-7B-Instruct).

Supports unified mixed training over BOTH image+text UI screenshot SFT examples
and pure-text CrowdOS/MCS SFT examples on a single 24 GiB RTX 3090 GPU using
PyTorch 2.5.1+cu121 + transformers 4.46.x + peft 0.14.x + bitsandbytes 0.45.x.
Applies exact assistant-only loss masking (-100 on all system/user/vision tokens).
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
import math
from pathlib import Path
import random
import time
from typing import Any, Dict, List, Optional, Sequence, Tuple

try:
    import yaml
except ImportError:  # pragma: no cover
    yaml = None

from PIL import Image

from crowdos_slm.train.train_qlora import sanitize_path_label, scrub_private_text

DEFAULT_VLM_TARGET_MODULES = [
    "q_proj",
    "k_proj",
    "v_proj",
    "o_proj",
    "gate_proj",
    "up_proj",
    "down_proj",
]

VLM_QUANT_SKIP_MODULES = ["visual", "lm_head"]

DEFAULT_VLM_CONFIG: Dict[str, Any] = {
    "model_path": "Qwen/Qwen2-VL-7B-Instruct",
    "train_file": "",
    "val_file": "",
    "image_root": "",
    "output_dir": "./work_vlm/adapter_qwen2_vl_7b",
    "min_pixels": 200704,  # 256 * 28 * 28
    "max_pixels": 784000,  # 1000 * 28 * 28 (keeps small Chinese UI labels sharp)
    "epochs": 2.0,
    "batch_size": 1,
    "grad_accum": 16,
    "lr": 2.0e-4,
    "max_seq_len": 1792,
    "seed": 42,
    "max_steps": -1,
    "lora_r": 16,
    "lora_alpha": 32,
    "lora_dropout": 0.05,
    "target_modules": list(DEFAULT_VLM_TARGET_MODULES),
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


def load_vlm_config(config_path: Optional[str]) -> Dict[str, Any]:
    cfg = dict(DEFAULT_VLM_CONFIG)
    if not config_path:
        return cfg
    p = Path(config_path)
    if not p.is_file():
        raise FileNotFoundError(f"VLM training config not found: {p}")
    raw_text = p.read_text(encoding="utf-8")
    if p.suffix.lower() == ".json":
        parsed = json.loads(raw_text)
    else:
        if yaml is None:
            raise RuntimeError("PyYAML is required to load YAML config files")
        parsed = yaml.safe_load(raw_text) or {}
    if not isinstance(parsed, dict):
        raise ValueError(f"Config must be a mapping: {p}")
    cfg.update(parsed)
    return cfg


def build_assistant_only_labels(
    input_ids: Sequence[int],
    assistant_header_ids: Sequence[int],
    im_end_id: int,
) -> List[int]:
    """Mask every token except assistant reply bodies (and their closing ``<|im_end|>``) with ``-100``.

    Works identically across multimodal sequences (with hundreds of expanded ``<|image_pad|>``
    visual tokens) and pure-text sequences without fragile character-to-token alignment.
    """
    seq = [int(x) for x in input_ids]
    labels = [-100] * len(seq)
    header = [int(x) for x in assistant_header_ids]
    h_len = len(header)
    if h_len == 0:
        return labels

    i = 0
    n = len(seq)
    while i <= n - h_len:
        if seq[i : i + h_len] == header:
            j = i + h_len
            while j < n:
                labels[j] = seq[j]
                if seq[j] == im_end_id:
                    j += 1
                    break
                j += 1
            i = j
        else:
            i += 1
    return labels


def format_qwen2_vl_messages(
    messages: Sequence[Dict[str, Any]],
    num_images: int,
) -> List[Dict[str, Any]]:
    """Convert raw SFT chat messages into Qwen2-VL processor chat-template structure."""
    formatted: List[Dict[str, Any]] = []
    images_attached = False
    for msg in messages:
        role = str(msg.get("role") or "user")
        content = msg.get("content")
        if isinstance(content, list):
            formatted.append({"role": role, "content": content})
            if any(isinstance(p, dict) and p.get("type") in ("image", "image_url") for p in content):
                images_attached = True
            continue

        text = str(content or "")
        if role == "user" and num_images > 0 and not images_attached:
            parts: List[Dict[str, Any]] = [{"type": "image"} for _ in range(num_images)]
            parts.append({"type": "text", "text": text})
            formatted.append({"role": role, "content": parts})
            images_attached = True
        else:
            formatted.append({"role": role, "content": [{"type": "text", "text": text}]})
    return formatted


def resize_image_for_vlm(img: Image.Image, max_pixels: int = 602112, min_pixels: int = 200704) -> Image.Image:
    """Resize RGB image cleanly to multiples of 28 within Qwen2-VL pixel bounds."""
    rgb = img.convert("RGB")
    w, h = rgb.size
    if w <= 0 or h <= 0:
        return rgb
    pixels = w * h
    if pixels > max_pixels:
        scale = math.sqrt(max_pixels / float(pixels))
        w = max(28, int(round((w * scale) / 28.0)) * 28)
        h = max(28, int(round((h * scale) / 28.0)) * 28)
        rgb = rgb.resize((w, h), Image.Resampling.BICUBIC)
    elif pixels < min_pixels and min(w, h) < 224:
        scale = min(2.0, math.sqrt(min_pixels / float(pixels)))
        w = max(28, int(round((w * scale) / 28.0)) * 28)
        h = max(28, int(round((h * scale) / 28.0)) * 28)
        rgb = rgb.resize((w, h), Image.Resampling.BICUBIC)
    return rgb


def load_jsonl_records(path: Path) -> List[Dict[str, Any]]:
    rows: List[Dict[str, Any]] = []
    with path.open("r", encoding="utf-8") as fh:
        for line in fh:
            clean = line.strip()
            if clean:
                rows.append(json.loads(clean))
    return rows


class UnifiedVlmDataset:
    """Dataset yielding raw multimodal or pure-text chat samples for on-the-fly collation."""

    def __init__(self, records: Sequence[Dict[str, Any]], image_root: Path) -> None:
        self.records = list(records)
        self.image_root = image_root

    def __len__(self) -> int:
        return len(self.records)

    def __getitem__(self, idx: int) -> Dict[str, Any]:
        rec = self.records[idx]
        image_paths: List[Path] = []
        for rel in rec.get("images") or []:
            p = Path(rel)
            if not p.is_absolute():
                p = self.image_root / rel
            image_paths.append(p)
        return {
            "id": rec.get("id", f"row_{idx}"),
            "messages": rec.get("messages") or [],
            "image_paths": image_paths,
        }


class Qwen2VlDataCollator:
    """Collator encoding mixed image+text and pure-text samples with assistant-only ``-100`` masking."""

    def __init__(
        self,
        processor: Any,
        max_seq_len: int = 1792,
        max_pixels: int = 602112,
        min_pixels: int = 200704,
    ) -> None:
        self.processor = processor
        self.tokenizer = getattr(processor, "tokenizer", processor)
        self.max_seq_len = int(max_seq_len)
        self.max_pixels = int(max_pixels)
        self.min_pixels = int(min_pixels)
        self.assistant_header_ids = self.tokenizer.encode("<|im_start|>assistant\n", add_special_tokens=False)
        im_end = self.tokenizer.convert_tokens_to_ids("<|im_end|>")
        self.im_end_id = int(im_end) if im_end is not None and int(im_end) >= 0 else int(self.tokenizer.eos_token_id)

    def __call__(self, features: List[Dict[str, Any]]) -> Dict[str, Any]:
        import torch

        texts: List[str] = []
        all_images: List[Image.Image] = []

        for feat in features:
            img_paths: List[Path] = feat.get("image_paths") or []
            pil_imgs: List[Image.Image] = []
            for p in img_paths:
                with Image.open(p) as opened:
                    pil_imgs.append(resize_image_for_vlm(opened, self.max_pixels, self.min_pixels))
            qwen_msgs = format_qwen2_vl_messages(feat["messages"], num_images=len(pil_imgs))
            rendered = self.processor.apply_chat_template(
                qwen_msgs,
                tokenize=False,
                add_generation_prompt=False,
            )
            texts.append(rendered)
            all_images.extend(pil_imgs)

        if all_images:
            batch = self.processor(
                text=texts,
                images=all_images,
                padding=True,
                return_tensors="pt",
            )
        else:
            batch = self.tokenizer(
                texts,
                padding=True,
                truncation=True,
                max_length=self.max_seq_len,
                return_tensors="pt",
            )

        # Truncate only pure-text batches safely (never truncate mid-image-pad in multimodal batches)
        input_ids = batch["input_ids"]
        attention_mask = batch["attention_mask"]
        if not all_images and input_ids.shape[1] > self.max_seq_len:
            input_ids = input_ids[:, : self.max_seq_len]
            attention_mask = attention_mask[:, : self.max_seq_len]
            batch["input_ids"] = input_ids
            batch["attention_mask"] = attention_mask

        labels_list: List[List[int]] = []
        pad_id = self.tokenizer.pad_token_id
        for row_ids in input_ids.tolist():
            row_labels = build_assistant_only_labels(
                row_ids,
                assistant_header_ids=self.assistant_header_ids,
                im_end_id=self.im_end_id,
            )
            if pad_id is not None:
                row_labels = [
                    -100 if tok == pad_id and lbl == pad_id else lbl
                    for tok, lbl in zip(row_ids, row_labels)
                ]
            labels_list.append(row_labels)

        batch["labels"] = torch.tensor(labels_list, dtype=torch.long)
        return batch


def run_vlm_training(cfg: Dict[str, Any], dry_run: bool = False) -> Dict[str, Any]:
    """Run dry-run verification or full 4-bit NF4 QLoRA training of Qwen2-VL."""
    import torch
    from transformers import AutoProcessor, BitsAndBytesConfig, Qwen2VLForConditionalGeneration, Trainer, TrainingArguments

    train_path = Path(cfg["train_file"])
    val_path = Path(cfg["val_file"]) if cfg.get("val_file") else None
    image_root = Path(cfg["image_root"]) if cfg.get("image_root") else train_path.parent
    output_dir = Path(cfg["output_dir"])

    train_rows = load_jsonl_records(train_path)
    val_rows = load_jsonl_records(val_path) if val_path and val_path.is_file() else []

    seed = int(cfg.get("seed", 42))
    random.seed(seed)
    torch.manual_seed(seed)
    if torch.cuda.is_available():
        torch.cuda.manual_seed_all(seed)

    local_only = Path(cfg["model_path"]).exists()
    processor = AutoProcessor.from_pretrained(
        cfg["model_path"],
        min_pixels=int(cfg.get("min_pixels", 200704)),
        max_pixels=int(cfg.get("max_pixels", 602112)),
        local_files_only=local_only,
    )
    if processor.tokenizer.pad_token is None and processor.tokenizer.eos_token is not None:
        processor.tokenizer.pad_token = processor.tokenizer.eos_token

    train_ds = UnifiedVlmDataset(train_rows, image_root)
    val_ds = UnifiedVlmDataset(val_rows, image_root) if val_rows else None
    collator = Qwen2VlDataCollator(
        processor=processor,
        max_seq_len=int(cfg.get("max_seq_len", 1792)),
        max_pixels=int(cfg.get("max_pixels", 602112)),
        min_pixels=int(cfg.get("min_pixels", 200704)),
    )

    if dry_run:
        img_sample = next((train_ds[i] for i in range(len(train_ds)) if train_ds[i]["image_paths"]), None)
        txt_sample = next((train_ds[i] for i in range(len(train_ds)) if not train_ds[i]["image_paths"]), None)
        checks: Dict[str, Any] = {}
        if img_sample is not None:
            b = collator([img_sample])
            sup = int((b["labels"] != -100).sum().item())
            checks["multimodal_sample"] = {
                "input_ids_shape": list(b["input_ids"].shape),
                "pixel_values_shape": list(b["pixel_values"].shape) if "pixel_values" in b else None,
                "supervised_tokens": sup,
            }
        if txt_sample is not None:
            b = collator([txt_sample])
            sup = int((b["labels"] != -100).sum().item())
            checks["text_sample"] = {
                "input_ids_shape": list(b["input_ids"].shape),
                "supervised_tokens": sup,
            }
        return {
            "status": "dry_run_ok",
            "model": sanitize_path_label(cfg["model_path"]),
            "train_count": len(train_ds),
            "val_count": len(val_ds) if val_ds else 0,
            "multimodal_train_count": sum(1 for r in train_rows if r.get("images")),
            "text_train_count": sum(1 for r in train_rows if not r.get("images")),
            "checks": checks,
        }

    from peft import LoraConfig, get_peft_model, prepare_model_for_kbit_training

    compute_dtype = torch.bfloat16 if torch.cuda.is_bf16_supported() else torch.float16
    model_kwargs: Dict[str, Any] = {
        "local_files_only": local_only,
        "device_map": {"": 0} if torch.cuda.is_available() and torch.cuda.device_count() == 1 else "auto",
    }
    if cfg.get("use_4bit", True) and torch.cuda.is_available():
        model_kwargs["quantization_config"] = BitsAndBytesConfig(
            load_in_4bit=True,
            bnb_4bit_quant_type=str(cfg.get("bnb_4bit_quant_type", "nf4")),
            bnb_4bit_use_double_quant=bool(cfg.get("bnb_4bit_use_double_quant", True)),
            bnb_4bit_compute_dtype=compute_dtype,
            llm_int8_skip_modules=list(VLM_QUANT_SKIP_MODULES),
        )
    else:
        model_kwargs["torch_dtype"] = compute_dtype if torch.cuda.is_available() else torch.float32

    model = Qwen2VLForConditionalGeneration.from_pretrained(cfg["model_path"], **model_kwargs)
    model.config.use_cache = False

    if cfg.get("use_4bit", True) and torch.cuda.is_available():
        model = prepare_model_for_kbit_training(
            model,
            use_gradient_checkpointing=bool(cfg.get("gradient_checkpointing", True)),
            gradient_checkpointing_kwargs={"use_reentrant": False},
        )
    elif cfg.get("gradient_checkpointing", True):
        model.gradient_checkpointing_enable(gradient_checkpointing_kwargs={"use_reentrant": False})

    # Freeze visual encoder explicitly so only language & cross-modal LoRA weights train
    if hasattr(model, "visual"):
        for param in model.visual.parameters():
            param.requires_grad = False

    lora_cfg = LoraConfig(
        r=int(cfg.get("lora_r", 16)),
        lora_alpha=int(cfg.get("lora_alpha", 32)),
        lora_dropout=float(cfg.get("lora_dropout", 0.05)),
        target_modules=list(cfg.get("target_modules", DEFAULT_VLM_TARGET_MODULES)),
        bias="none",
        task_type="CAUSAL_LM",
    )
    model = get_peft_model(model, lora_cfg)

    trainable_params = sum(p.numel() for p in model.parameters() if p.requires_grad)
    total_params = sum(p.numel() for p in model.parameters())

    output_dir.mkdir(parents=True, exist_ok=True)
    eval_strategy = "steps" if val_ds and len(val_ds) > 0 else "no"
    targs = TrainingArguments(
        output_dir=str(output_dir),
        num_train_epochs=float(cfg.get("epochs", 3.0)),
        max_steps=int(cfg.get("max_steps", -1)),
        per_device_train_batch_size=int(cfg.get("batch_size", 1)),
        per_device_eval_batch_size=1,
        gradient_accumulation_steps=int(cfg.get("grad_accum", 16)),
        learning_rate=float(cfg.get("lr", 1.5e-4)),
        warmup_ratio=float(cfg.get("warmup_ratio", 0.05)),
        weight_decay=float(cfg.get("weight_decay", 0.01)),
        max_grad_norm=float(cfg.get("max_grad_norm", 1.0)),
        lr_scheduler_type=str(cfg.get("lr_scheduler_type", "cosine")),
        optim=str(cfg.get("optim", "paged_adamw_8bit")),
        bf16=(compute_dtype == torch.bfloat16) if torch.cuda.is_available() else False,
        fp16=(compute_dtype == torch.float16) if torch.cuda.is_available() else False,
        logging_steps=int(cfg.get("logging_steps", 10)),
        eval_strategy=eval_strategy,
        eval_steps=int(cfg.get("eval_steps", 50)),
        save_strategy="steps",
        save_steps=int(cfg.get("eval_steps", 50)),
        save_total_limit=int(cfg.get("save_total_limit", 2)),
        dataloader_num_workers=0,
        remove_unused_columns=False,
        report_to="none",
        seed=seed,
    )

    trainer = Trainer(
        model=model,
        args=targs,
        train_dataset=train_ds,
        eval_dataset=val_ds,
        data_collator=collator,
    )

    if torch.cuda.is_available():
        torch.cuda.reset_peak_memory_stats()

    started = time.time()
    train_out = trainer.train()
    runtime_sec = round(time.time() - started, 2)

    eval_metrics: Dict[str, Any] = {}
    if val_ds and len(val_ds) > 0:
        eval_metrics = trainer.evaluate()

    model.save_pretrained(str(output_dir))
    processor.save_pretrained(str(output_dir))

    peak_vram_gib = (
        round(torch.cuda.max_memory_allocated() / (1024.0 ** 3), 3)
        if torch.cuda.is_available()
        else 0.0
    )
    eval_loss = eval_metrics.get("eval_loss")
    summary = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "status": "completed",
        "model": sanitize_path_label(cfg["model_path"]),
        "quantization": "4-bit NF4 double-quant + bfloat16" if cfg.get("use_4bit", True) else "bf16",
        "lora_r": int(cfg.get("lora_r", 16)),
        "lora_alpha": int(cfg.get("lora_alpha", 32)),
        "min_pixels": int(cfg.get("min_pixels", 200704)),
        "max_pixels": int(cfg.get("max_pixels", 602112)),
        "seed": seed,
        "train_samples": len(train_ds),
        "multimodal_train_samples": sum(1 for r in train_rows if r.get("images")),
        "text_train_samples": sum(1 for r in train_rows if not r.get("images")),
        "val_samples": len(val_ds) if val_ds else 0,
        "trainable_params": trainable_params,
        "total_params": total_params,
        "trainable_pct": round(100.0 * trainable_params / max(1, total_params), 4),
        "global_step": int(train_out.global_step),
        "train_loss": round(float(train_out.training_loss), 4),
        "eval_loss": round(float(eval_loss), 4) if eval_loss is not None else None,
        "eval_perplexity": round(math.exp(min(20.0, float(eval_loss))), 4) if eval_loss is not None else None,
        "runtime_seconds": runtime_sec,
        "peak_vram_gib": peak_vram_gib,
        "gpu_name": scrub_private_text(torch.cuda.get_device_name(0)) if torch.cuda.is_available() else "CPU",
    }
    (output_dir / "vlm_training_summary.json").write_text(
        json.dumps(summary, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    return summary


def parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        prog="python -m crowdos_slm.train.train_vlm_qlora",
        description="4-bit NF4 QLoRA multimodal trainer for CrowdOS-VLM (Qwen2-VL-7B-Instruct).",
    )
    parser.add_argument("--config", default="", help="Optional YAML/JSON config file.")
    parser.add_argument("--model-path", default="", help="Override base VLM model ID or local path.")
    parser.add_argument("--train-file", default="", help="Unified train JSONL path.")
    parser.add_argument("--val-file", default="", help="Optional unified val JSONL path.")
    parser.add_argument("--image-root", default="", help="Base directory for relative image paths.")
    parser.add_argument("--output-dir", default="", help="Output directory for LoRA adapter.")
    parser.add_argument("--epochs", type=float, default=None)
    parser.add_argument("--max-steps", type=int, default=None)
    parser.add_argument("--seed", type=int, default=None)
    parser.add_argument("--dry-run", action="store_true", help="Verify processor tokenization & loss masking only.")
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = parse_args(argv)
    cfg = load_vlm_config(args.config or None)
    if args.model_path:
        cfg["model_path"] = args.model_path
    if args.train_file:
        cfg["train_file"] = args.train_file
    if args.val_file:
        cfg["val_file"] = args.val_file
    if args.image_root:
        cfg["image_root"] = args.image_root
    if args.output_dir:
        cfg["output_dir"] = args.output_dir
    if args.epochs is not None:
        cfg["epochs"] = args.epochs
    if args.max_steps is not None:
        cfg["max_steps"] = args.max_steps
    if args.seed is not None:
        cfg["seed"] = args.seed

    summary = run_vlm_training(cfg, dry_run=args.dry_run)
    print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
