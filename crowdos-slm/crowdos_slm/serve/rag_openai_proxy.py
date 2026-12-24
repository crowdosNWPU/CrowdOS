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

"""OpenAI-compatible FastAPI RAG proxy for CrowdOS-SLM.

Exposes standard OpenAI endpoints pluggable directly into CrowdOS Web Console
Tab 4 (``baseUrl``) and ``crowdos-cli agent``:
    - ``GET  /health``
    - ``GET  /v1/models``
    - ``POST /v1/retrieve``
    - ``POST /v1/chat/completions``

Supports both local HuggingFace + PEFT QLoRA serving (``LocalPeftGenerator``)
and forwarding to an external OpenAI-compatible server such as vLLM
(``UpstreamOpenAIGenerator``).
"""

import argparse
import base64
from dataclasses import dataclass
import inspect
import io
import json
import logging
import os
from pathlib import Path
import re
import threading
import time
from typing import Any, Dict, List, Optional, Sequence, Tuple, Union
import uuid

from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel, ConfigDict, Field

from crowdos_slm.rag.hybrid_index import (
    ENV_EMBEDDING_MODEL,
    ENV_INDEX_DIR,
    sanitize_model_identifier,
)
from crowdos_slm.rag.retriever import HybridRetriever
from crowdos_slm.train.train_vlm_qlora import VLM_QUANT_SKIP_MODULES

logger = logging.getLogger(__name__)

DEFAULT_MODEL_NAME = "crowdos-slm-qwen2.5-7b"
ENV_BASE_MODEL = "CROWDOS_SLM_BASE_MODEL"
ENV_ADAPTER_DIR = "CROWDOS_SLM_ADAPTER_DIR"
ENV_UPSTREAM_URL = "CROWDOS_SLM_UPSTREAM_URL"
ENV_UPSTREAM_API_KEY = "CROWDOS_SLM_UPSTREAM_API_KEY"

_TOOL_CALL_TAG_RE = re.compile(r"<tool_call>\s*(\{.*?\})\s*</tool_call>", re.DOTALL)
_JSON_FENCE_RE = re.compile(r"```(?:json)?\s*(\{.*?\})\s*```", re.DOTALL | re.IGNORECASE)
_ACTION_INTENT_RE = re.compile(
    r"(?:派单|发任务|创建任务|发布任务|下发|发一个|发个|发一项|布置|"
    r"可用工人|几个工人|多少工人|哪些工人|谁能接|查工人|"
    r"加载场景|模拟|步进|横评|对比算法|基准|扫描|隐私|激励|重置|清空|快照|"
    r"dispatch|create\s+task|issue\s+a\s+task|post\s+a\s+task|"
    r"available\s+worker|eligible\s+worker|check_available_workers|"
    r"load\s+preset|spawn|benchmark|sweep|configure\s+privacy|evaluate|snapshot|action)",
    re.IGNORECASE,
)


@dataclass
class GenerationResult:
    """Normalized generation result returned by generator backends."""

    content: str
    tool_calls: Optional[List[Dict[str, Any]]] = None
    finish_reason: str = "stop"
    prompt_tokens: Optional[int] = None
    completion_tokens: Optional[int] = None


def _stringify_content(content: Any) -> str:
    """Convert string or multimodal OpenAI message content to plain text."""
    if content is None:
        return ""
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        parts: List[str] = []
        for item in content:
            if isinstance(item, str):
                parts.append(item)
            elif isinstance(item, dict) and isinstance(item.get("text"), str):
                parts.append(item["text"])
        return "\n".join(parts)
    return str(content)


def _estimate_token_count(payload: Any) -> int:
    """Cheap deterministic token-count fallback when a backend omits usage."""
    if isinstance(payload, str):
        text = payload
    elif isinstance(payload, list):
        text = "\n".join(_stringify_content(m.get("content")) for m in payload if isinstance(m, dict))
    else:
        text = str(payload)
    if not text:
        return 0
    return max(1, (len(text) + 3) // 4)


def _parse_tool_call_json_object(raw_json: str, idx: int) -> Optional[Dict[str, Any]]:
    try:
        parsed = json.loads(raw_json)
    except json.JSONDecodeError:
        return None
    if not isinstance(parsed, dict):
        return None
    if parsed.get("type") == "function" and isinstance(parsed.get("function"), dict):
        parsed = parsed["function"]
    name = parsed.get("name")
    if not name or not isinstance(name, str):
        return None
    args = parsed.get("arguments", {})
    if not isinstance(args, str):
        args_str = json.dumps(args, ensure_ascii=False)
    else:
        args_str = args
    return {
        "id": f"call_{uuid.uuid4().hex[:12]}_{idx}",
        "type": "function",
        "function": {
            "name": name.strip(),
            "arguments": args_str,
        },
    }


def _extract_qwen_tool_calls(text: str) -> Tuple[str, Optional[List[Dict[str, Any]]]]:
    """Parse Qwen2.5 ``<tool_call>{...}</tool_call>`` or fenced JSON tool blocks into OpenAI ``tool_calls``."""
    matches = list(_TOOL_CALL_TAG_RE.finditer(text))
    pattern_used = _TOOL_CALL_TAG_RE
    if not matches:
        matches = list(_JSON_FENCE_RE.finditer(text))
        pattern_used = _JSON_FENCE_RE

    tool_calls: List[Dict[str, Any]] = []
    matched_spans: List[Tuple[int, int]] = []
    for idx, match in enumerate(matches, start=1):
        call = _parse_tool_call_json_object(match.group(1).strip(), idx)
        if call is not None:
            tool_calls.append(call)
            matched_spans.append(match.span())

    if not tool_calls:
        stripped = text.strip()
        if stripped.startswith("{") and stripped.endswith("}"):
            single = _parse_tool_call_json_object(stripped, 1)
            if single is not None:
                return "", [single]
        return text, None

    if pattern_used is _TOOL_CALL_TAG_RE:
        cleaned = _TOOL_CALL_TAG_RE.sub("", text).strip()
    else:
        parts: List[str] = []
        cursor = 0
        for start, end in matched_spans:
            parts.append(text[cursor:start])
            cursor = end
        parts.append(text[cursor:])
        cleaned = "".join(parts).strip()
    return cleaned, tool_calls


def _should_skip_tools_for_fast_qa(
    messages: List[Dict[str, Any]],
    tools: Optional[List[Dict[str, Any]]],
    tool_choice: Optional[Any],
    fast_qa_mode: bool,
) -> bool:
    """Skip verbose tool schemas for pure Q&A turns when fast_qa_mode is active."""
    if not fast_qa_mode or not tools:
        return False
    if tool_choice == "none":
        return True
    if tool_choice not in (None, "auto"):
        return False
    # Never strip tools if a tool result message is already in the conversation loop
    if any(m.get("role") == "tool" or m.get("tool_calls") for m in messages):
        return False
    latest_user = ""
    for msg in reversed(messages):
        if msg.get("role") == "user":
            latest_user = _stringify_content(msg.get("content"))
            break
    if not latest_user.strip():
        return False
    return _ACTION_INTENT_RE.search(latest_user) is None


def _apply_stop_sequences(text: str, stop: Optional[Union[str, List[str]]]) -> str:
    """Truncate generated text at the earliest matching stop string."""
    if not stop or not text:
        return text
    stops = [stop] if isinstance(stop, str) else [s for s in stop if isinstance(s, str) and s]
    earliest: Optional[int] = None
    for seq in stops:
        pos = text.find(seq)
        if pos != -1 and (earliest is None or pos < earliest):
            earliest = pos
    return text[:earliest] if earliest is not None else text


class LocalPeftGenerator:
    """Local HuggingFace CausalLM + optional PEFT LoRA adapter backend."""

    def __init__(
        self,
        base_model: str,
        adapter_dir: Optional[str] = None,
        load_in_4bit: bool = False,
        device_map: Union[str, Dict[str, Any]] = "auto",
        max_input_tokens: int = 12288,
        lazy: bool = False,
    ) -> None:
        self.base_model = base_model
        self.adapter_dir = adapter_dir
        self.load_in_4bit = bool(load_in_4bit)
        self.device_map = device_map
        self.max_input_tokens = max(256, int(max_input_tokens))

        self._lock = threading.Lock()
        self._tokenizer: Any = None
        self._model: Any = None

        if not lazy:
            self.load()

    def load(self) -> None:
        """Load tokenizer, base model (4-bit NF4 or BF16), and optional LoRA adapter."""
        if self._model is not None and self._tokenizer is not None:
            return

        import torch
        from transformers import AutoModelForCausalLM, AutoTokenizer, BitsAndBytesConfig

        local_only = Path(self.base_model).exists()
        cuda_available = torch.cuda.is_available()

        logger.info(
            "Loading LocalPeftGenerator base_model=%s adapter=%s load_in_4bit=%s cuda=%s local_only=%s",
            sanitize_model_identifier(self.base_model),
            sanitize_model_identifier(self.adapter_dir) if self.adapter_dir else "none",
            self.load_in_4bit,
            cuda_available,
            local_only,
        )

        tokenizer = AutoTokenizer.from_pretrained(
            self.base_model,
            local_files_only=local_only,
            trust_remote_code=False,
        )
        if tokenizer.pad_token is None and tokenizer.eos_token is not None:
            tokenizer.pad_token = tokenizer.eos_token

        model_kwargs: Dict[str, Any] = {
            "local_files_only": local_only,
            "trust_remote_code": False,
        }

        if cuda_available:
            compute_dtype = torch.bfloat16 if torch.cuda.is_bf16_supported() else torch.float16
            if self.device_map == "auto" and torch.cuda.device_count() == 1:
                resolved_device_map: Union[str, Dict[str, Any]] = {"": 0}
            else:
                resolved_device_map = self.device_map
            model_kwargs["device_map"] = resolved_device_map

            if self.load_in_4bit:
                # CRITICAL: Keep Qwen2-VL visual encoder (ViT + merger) & lm_head in BF16;
                # quantizing `visual` to 4-bit NF4 destroys spatial OCR features.
                model_kwargs["quantization_config"] = BitsAndBytesConfig(
                    load_in_4bit=True,
                    bnb_4bit_quant_type="nf4",
                    bnb_4bit_use_double_quant=True,
                    bnb_4bit_compute_dtype=compute_dtype,
                    llm_int8_skip_modules=list(VLM_QUANT_SKIP_MODULES),
                )
            else:
                model_kwargs["torch_dtype"] = compute_dtype
        else:
            if self.load_in_4bit:
                logger.warning(
                    "CUDA is unavailable; ignoring --load-in-4bit and loading on CPU in float32."
                )
            model_kwargs["torch_dtype"] = torch.float32

        model = AutoModelForCausalLM.from_pretrained(self.base_model, **model_kwargs)

        if self.adapter_dir:
            from peft import PeftModel

            adapter_kwargs: Dict[str, Any] = {"is_trainable": False}
            if Path(self.adapter_dir).exists():
                adapter_kwargs["local_files_only"] = True
            model = PeftModel.from_pretrained(model, self.adapter_dir, **adapter_kwargs)

        model.eval()
        self._tokenizer = tokenizer
        self._model = model

    @staticmethod
    def _input_device(model: Any) -> Any:
        device = getattr(model, "device", None)
        if device is not None and str(device) != "meta":
            return device
        return next(model.parameters()).device

    def _prepare_messages(self, messages: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
        normalized: List[Dict[str, Any]] = []
        for msg in messages:
            role = str(msg.get("role") or "user")
            content = _stringify_content(msg.get("content"))
            item: Dict[str, Any] = {"role": role, "content": content}
            if msg.get("tool_calls"):
                item["tool_calls"] = msg["tool_calls"]
            if msg.get("tool_call_id"):
                item["tool_call_id"] = msg["tool_call_id"]
            if msg.get("name"):
                item["name"] = msg["name"]
            normalized.append(item)
        return normalized

    def generate(
        self,
        messages: List[Dict[str, Any]],
        temperature: float = 0.2,
        max_tokens: int = 512,
        top_p: float = 0.95,
        tools: Optional[List[Dict[str, Any]]] = None,
        tool_choice: Optional[Any] = None,
        stop: Optional[Union[str, List[str]]] = None,
    ) -> GenerationResult:
        """Run chat completion generation on the loaded HF/PEFT model."""
        del tool_choice  # Handled via chat template prompt instructions
        if self._model is None or self._tokenizer is None:
            self.load()

        import torch

        tokenizer = self._tokenizer
        model = self._model
        norm_messages = self._prepare_messages(messages)

        template_kwargs: Dict[str, Any] = {
            "tokenize": False,
            "add_generation_prompt": True,
        }
        if tools:
            try:
                prompt_text = tokenizer.apply_chat_template(
                    norm_messages,
                    tools=tools,
                    **template_kwargs,
                )
            except TypeError:
                tool_note = (
                    "\n\nAvailable tools (JSON schema):\n"
                    + json.dumps(tools, ensure_ascii=False)
                )
                fallback_msgs = [dict(m) for m in norm_messages]
                if fallback_msgs and fallback_msgs[0].get("role") == "system":
                    fallback_msgs[0]["content"] = fallback_msgs[0]["content"] + tool_note
                else:
                    fallback_msgs.insert(0, {"role": "system", "content": tool_note.strip()})
                prompt_text = tokenizer.apply_chat_template(fallback_msgs, **template_kwargs)
        else:
            prompt_text = tokenizer.apply_chat_template(norm_messages, **template_kwargs)

        encoded = tokenizer(
            prompt_text,
            return_tensors="pt",
            truncation=True,
            max_length=self.max_input_tokens,
        )
        target_device = self._input_device(model)
        input_ids = encoded["input_ids"].to(target_device)
        attention_mask = encoded["attention_mask"].to(target_device)
        prompt_tokens = int(input_ids.shape[-1])

        gen_kwargs: Dict[str, Any] = {
            "max_new_tokens": max(1, int(max_tokens)),
            "pad_token_id": tokenizer.pad_token_id,
            "eos_token_id": tokenizer.eos_token_id,
        }
        temp_val = float(temperature) if temperature is not None else 0.0
        if temp_val > 0.0:
            gen_kwargs["do_sample"] = True
            gen_kwargs["temperature"] = temp_val
            gen_kwargs["top_p"] = float(top_p) if top_p is not None else 0.95
        else:
            gen_kwargs["do_sample"] = False

        with self._lock:
            with torch.inference_mode():
                outputs = model.generate(
                    input_ids=input_ids,
                    attention_mask=attention_mask,
                    **gen_kwargs,
                )

        generated_ids = outputs[0][prompt_tokens:]
        completion_tokens = int(generated_ids.shape[-1])
        decoded = tokenizer.decode(generated_ids, skip_special_tokens=True)
        decoded = _apply_stop_sequences(decoded, stop).strip()

        tool_calls: Optional[List[Dict[str, Any]]] = None
        finish_reason = "stop"
        if tools:
            decoded, tool_calls = _extract_qwen_tool_calls(decoded)
            if tool_calls:
                finish_reason = "tool_calls"

        return GenerationResult(
            content=decoded,
            tool_calls=tool_calls,
            finish_reason=finish_reason,
            prompt_tokens=prompt_tokens,
            completion_tokens=completion_tokens,
        )


_DATA_URL_RE = re.compile(
    r"^data:image/(?:png|jpeg|jpg|webp|bmp|gif);base64,([A-Za-z0-9+/=\s]+)$",
    re.IGNORECASE,
)
MAX_DECODED_IMAGE_BYTES = 12 * 1024 * 1024


def decode_openai_image_url(url_or_obj: Any) -> Any:
    """Decode an OpenAI ``image_url`` payload (data:image/...;base64,...) into a PIL RGB Image."""
    from PIL import Image

    if isinstance(url_or_obj, dict):
        raw_url = str(url_or_obj.get("url") or "").strip()
    else:
        raw_url = str(url_or_obj or "").strip()

    if not raw_url:
        raise ValueError("Empty image_url payload")

    match = _DATA_URL_RE.match(raw_url)
    if match:
        b64_data = re.sub(r"\s+", "", match.group(1))
        raw_bytes = base64.b64decode(b64_data, validate=True)
        if len(raw_bytes) > MAX_DECODED_IMAGE_BYTES:
            raise ValueError(f"Decoded image exceeds {MAX_DECODED_IMAGE_BYTES} bytes limit")
        with Image.open(io.BytesIO(raw_bytes)) as img:
            return img.convert("RGB")

    # Allow raw base64 without data: prefix as graceful fallback
    if len(raw_url) > 64 and not raw_url.startswith(("http://", "https://", "/")):
        try:
            raw_bytes = base64.b64decode(re.sub(r"\s+", "", raw_url), validate=True)
            if len(raw_bytes) <= MAX_DECODED_IMAGE_BYTES:
                with Image.open(io.BytesIO(raw_bytes)) as img:
                    return img.convert("RGB")
        except Exception:
            pass

    raise ValueError("Only base64 data:image/*;base64,... URLs are accepted by local VLM proxy")


def detect_is_qwen2_vl_model(model_path_or_id: str) -> bool:
    """Detect whether a local model directory or HF identifier refers to a Qwen2-VL model."""
    p = Path(model_path_or_id)
    cfg_file = p / "config.json"
    if cfg_file.is_file():
        try:
            cfg = json.loads(cfg_file.read_text(encoding="utf-8"))
            if str(cfg.get("model_type") or "").lower() == "qwen2_vl":
                return True
            archs = [str(a) for a in (cfg.get("architectures") or [])]
            if any("Qwen2VL" in a for a in archs):
                return True
        except Exception:
            pass
    lowered = model_path_or_id.lower()
    return "qwen2-vl" in lowered or "qwen2_vl" in lowered


class LocalPeftVlmGenerator:
    """Local HuggingFace Qwen2-VL + optional PEFT QLoRA backend supporting text & image inputs."""

    supports_multimodal = True

    def __init__(
        self,
        base_model: str,
        adapter_dir: Optional[str] = None,
        load_in_4bit: bool = True,
        device_map: Union[str, Dict[str, Any]] = "auto",
        max_input_tokens: int = 8192,
        min_pixels: int = 200704,
        max_pixels: int = 1003520,
        lazy: bool = False,
    ) -> None:
        self.base_model = base_model
        self.adapter_dir = adapter_dir
        self.load_in_4bit = bool(load_in_4bit)
        self.device_map = device_map
        self.max_input_tokens = max(512, int(max_input_tokens))
        self.min_pixels = int(min_pixels)
        self.max_pixels = int(max_pixels)

        self._lock = threading.Lock()
        self._processor: Any = None
        self._model: Any = None

        if not lazy:
            self.load()

    def load(self) -> None:
        if self._model is not None and self._processor is not None:
            return

        import torch
        from transformers import AutoProcessor, BitsAndBytesConfig, Qwen2VLForConditionalGeneration

        local_only = Path(self.base_model).exists()
        cuda_available = torch.cuda.is_available()

        logger.info(
            "Loading LocalPeftVlmGenerator base_model=%s adapter=%s load_in_4bit=%s cuda=%s",
            sanitize_model_identifier(self.base_model),
            sanitize_model_identifier(self.adapter_dir) if self.adapter_dir else "none",
            self.load_in_4bit,
            cuda_available,
        )

        processor = AutoProcessor.from_pretrained(
            self.base_model,
            min_pixels=self.min_pixels,
            max_pixels=self.max_pixels,
            local_files_only=local_only,
        )
        if processor.tokenizer.pad_token is None and processor.tokenizer.eos_token is not None:
            processor.tokenizer.pad_token = processor.tokenizer.eos_token

        model_kwargs: Dict[str, Any] = {"local_files_only": local_only}
        if cuda_available:
            compute_dtype = torch.bfloat16 if torch.cuda.is_bf16_supported() else torch.float16
            if self.device_map == "auto" and torch.cuda.device_count() == 1:
                resolved_device_map: Union[str, Dict[str, Any]] = {"": 0}
            else:
                resolved_device_map = self.device_map
            model_kwargs["device_map"] = resolved_device_map
            if self.load_in_4bit:
                # CRITICAL: Keep Qwen2-VL visual encoder (ViT + merger) & lm_head in BF16;
                # quantizing `visual` to 4-bit NF4 destroys spatial OCR features.
                model_kwargs["quantization_config"] = BitsAndBytesConfig(
                    load_in_4bit=True,
                    bnb_4bit_quant_type="nf4",
                    bnb_4bit_use_double_quant=True,
                    bnb_4bit_compute_dtype=compute_dtype,
                    llm_int8_skip_modules=list(VLM_QUANT_SKIP_MODULES),
                )
            else:
                model_kwargs["torch_dtype"] = compute_dtype
        else:
            model_kwargs["torch_dtype"] = torch.float32

        model = Qwen2VLForConditionalGeneration.from_pretrained(self.base_model, **model_kwargs)
        if self.adapter_dir:
            from peft import PeftModel

            adapter_kwargs: Dict[str, Any] = {"is_trainable": False}
            if Path(self.adapter_dir).exists():
                adapter_kwargs["local_files_only"] = True
            model = PeftModel.from_pretrained(model, self.adapter_dir, **adapter_kwargs)

        model.eval()
        self._processor = processor
        self._model = model

    @staticmethod
    def _format_assistant_tool_calls(tool_calls: Any) -> str:
        """Serialize OpenAI ``tool_calls`` back into Qwen ``<tool_call>`` blocks."""
        if not isinstance(tool_calls, list):
            return ""
        blocks: List[str] = []
        for tc in tool_calls:
            if not isinstance(tc, dict):
                continue
            fn = tc.get("function") if isinstance(tc.get("function"), dict) else tc
            name = str(fn.get("name") or "").strip()
            if not name:
                continue
            raw_args = fn.get("arguments", {})
            if isinstance(raw_args, str):
                try:
                    args_obj: Any = json.loads(raw_args) if raw_args.strip() else {}
                except json.JSONDecodeError:
                    args_obj = raw_args
            else:
                args_obj = raw_args if raw_args is not None else {}
            payload = json.dumps({"name": name, "arguments": args_obj}, ensure_ascii=False)
            blocks.append(f"<tool_call>{payload}</tool_call>")
        return "\n".join(blocks)

    def _prepare_qwen2_vl_inputs(
        self, messages: List[Dict[str, Any]], tools: Optional[List[Dict[str, Any]]]
    ) -> Tuple[List[Dict[str, Any]], List[Any]]:
        from crowdos_slm.train.train_vlm_qlora import resize_image_for_vlm

        qwen_messages: List[Dict[str, Any]] = []
        pil_images: List[Any] = []
        pending_tool_blocks: List[str] = []

        def _flush_tool_blocks() -> None:
            if pending_tool_blocks:
                qwen_messages.append(
                    {
                        "role": "user",
                        "content": [{"type": "text", "text": "\n".join(pending_tool_blocks)}],
                    }
                )
                pending_tool_blocks.clear()

        for msg in messages:
            role = str(msg.get("role") or "user")
            content = msg.get("content")

            # Qwen2-VL chat templates expect only system/user/assistant roles; convert OpenAI
            # `role="tool"` turns safely into grouped `<tool_response>` user blocks.
            if role == "tool":
                tool_name = str(msg.get("name") or "").strip()
                body = _stringify_content(content).strip()
                header = f'<tool_response name="{tool_name}">' if tool_name else "<tool_response>"
                pending_tool_blocks.append(f"{header}\n{body}\n</tool_response>")
                continue

            _flush_tool_blocks()

            if role not in ("system", "user", "assistant"):
                role = "user"

            if isinstance(content, list):
                parts: List[Dict[str, Any]] = []
                for item in content:
                    if isinstance(item, str):
                        parts.append({"type": "text", "text": item})
                    elif isinstance(item, dict):
                        itype = item.get("type")
                        if itype == "image_url" and item.get("image_url"):
                            pil_img = decode_openai_image_url(item["image_url"])
                            pil_images.append(
                                resize_image_for_vlm(
                                    pil_img,
                                    max_pixels=self.max_pixels,
                                    min_pixels=self.min_pixels,
                                )
                            )
                            parts.append({"type": "image"})
                        elif itype == "text" and isinstance(item.get("text"), str):
                            parts.append({"type": "text", "text": item["text"]})
                if role == "assistant" and msg.get("tool_calls"):
                    tc_text = self._format_assistant_tool_calls(msg["tool_calls"])
                    if tc_text:
                        parts.append({"type": "text", "text": tc_text})
                if not parts:
                    parts.append({"type": "text", "text": ""})
                qwen_messages.append({"role": role, "content": parts})
            else:
                text_val = str(content or "")
                if role == "assistant" and msg.get("tool_calls"):
                    tc_text = self._format_assistant_tool_calls(msg["tool_calls"])
                    if tc_text:
                        text_val = f"{text_val}\n{tc_text}".strip() if text_val.strip() else tc_text
                qwen_messages.append({"role": role, "content": [{"type": "text", "text": text_val}]})

        _flush_tool_blocks()

        if tools:
            tool_note = (
                "\n\nAvailable tools (JSON schema). Emit <tool_call>{\"name\":\"...\",\"arguments\":{...}}</tool_call> "
                "only when an action tool is explicitly needed:\n"
                + json.dumps(tools, ensure_ascii=False)
            )
            if qwen_messages and qwen_messages[0].get("role") == "system":
                sys_parts = qwen_messages[0]["content"]
                if sys_parts and isinstance(sys_parts[-1], dict) and sys_parts[-1].get("type") == "text":
                    sys_parts[-1]["text"] = str(sys_parts[-1].get("text") or "") + tool_note
                else:
                    sys_parts.append({"type": "text", "text": tool_note})
            else:
                qwen_messages.insert(0, {"role": "system", "content": [{"type": "text", "text": tool_note.strip()}]})

        return qwen_messages, pil_images

    def generate(
        self,
        messages: List[Dict[str, Any]],
        temperature: float = 0.2,
        max_tokens: int = 512,
        top_p: float = 0.95,
        tools: Optional[List[Dict[str, Any]]] = None,
        tool_choice: Optional[Any] = None,
        stop: Optional[Union[str, List[str]]] = None,
    ) -> GenerationResult:
        del tool_choice
        if self._model is None or self._processor is None:
            self.load()

        import torch

        processor = self._processor
        model = self._model
        qwen_msgs, pil_images = self._prepare_qwen2_vl_inputs(messages, tools=tools)

        prompt_text = processor.apply_chat_template(
            qwen_msgs,
            tokenize=False,
            add_generation_prompt=True,
        )
        if pil_images:
            encoded = processor(
                text=[prompt_text],
                images=pil_images,
                padding=True,
                return_tensors="pt",
            )
        else:
            encoded = processor.tokenizer(
                [prompt_text],
                padding=True,
                truncation=True,
                max_length=self.max_input_tokens,
                return_tensors="pt",
            )

        target_device = LocalPeftGenerator._input_device(model)
        encoded = {k: v.to(target_device) for k, v in encoded.items() if hasattr(v, "to")}
        prompt_tokens = int(encoded["input_ids"].shape[-1])

        gen_kwargs: Dict[str, Any] = {
            "max_new_tokens": max(1, int(max_tokens)),
            "pad_token_id": processor.tokenizer.pad_token_id,
            "eos_token_id": processor.tokenizer.eos_token_id,
        }
        temp_val = float(temperature) if temperature is not None else 0.0
        if temp_val > 0.0:
            gen_kwargs["do_sample"] = True
            gen_kwargs["temperature"] = temp_val
            gen_kwargs["top_p"] = float(top_p) if top_p is not None else 0.95
        else:
            gen_kwargs["do_sample"] = False

        with self._lock:
            with torch.inference_mode():
                outputs = model.generate(**encoded, **gen_kwargs)

        generated_ids = outputs[0][prompt_tokens:]
        completion_tokens = int(generated_ids.shape[-1])
        decoded = processor.tokenizer.decode(generated_ids, skip_special_tokens=True)
        decoded = _apply_stop_sequences(decoded, stop).strip()

        tool_calls: Optional[List[Dict[str, Any]]] = None
        finish_reason = "stop"
        if tools:
            decoded, tool_calls = _extract_qwen_tool_calls(decoded)
            if tool_calls:
                finish_reason = "tool_calls"

        return GenerationResult(
            content=decoded,
            tool_calls=tool_calls,
            finish_reason=finish_reason,
            prompt_tokens=prompt_tokens,
            completion_tokens=completion_tokens,
        )


class UpstreamOpenAIGenerator:
    """Generator backend forwarding RAG-augmented chats to an upstream OpenAI/vLLM server."""

    def __init__(
        self,
        upstream_url: str,
        model: str,
        api_key: Optional[str] = None,
        timeout: float = 120.0,
    ) -> None:
        self.endpoint = self._resolve_endpoint(upstream_url)
        self.model = model
        self.api_key = (api_key or "").strip()
        self.timeout = float(timeout)

    @staticmethod
    def _resolve_endpoint(upstream_url: str) -> str:
        url = (upstream_url or "").strip().rstrip("/")
        if not url:
            raise ValueError("upstream_url must be a non-empty URL")
        if url.endswith("/chat/completions"):
            return url
        if url.endswith("/v1"):
            return f"{url}/chat/completions"
        return f"{url}/v1/chat/completions"

    def generate(
        self,
        messages: List[Dict[str, Any]],
        temperature: float = 0.2,
        max_tokens: int = 512,
        top_p: float = 0.95,
        tools: Optional[List[Dict[str, Any]]] = None,
        tool_choice: Optional[Any] = None,
        stop: Optional[Union[str, List[str]]] = None,
    ) -> GenerationResult:
        """Forward a chat completion request to the configured upstream server."""
        import requests

        payload: Dict[str, Any] = {
            "model": self.model,
            "messages": messages,
            "temperature": float(temperature) if temperature is not None else 0.2,
            "max_tokens": max(1, int(max_tokens)),
            "top_p": float(top_p) if top_p is not None else 0.95,
        }
        if tools:
            payload["tools"] = tools
            if tool_choice is not None:
                payload["tool_choice"] = tool_choice
        if stop is not None:
            payload["stop"] = stop

        headers = {"Content-Type": "application/json", "Accept": "application/json"}
        if self.api_key:
            headers["Authorization"] = f"Bearer {self.api_key}"

        try:
            resp = requests.post(
                self.endpoint,
                json=payload,
                headers=headers,
                timeout=self.timeout,
            )
            resp.raise_for_status()
            data = resp.json()
        except Exception as exc:
            msg = str(exc)
            if self.api_key:
                msg = msg.replace(self.api_key, "[REDACTED]")
            raise RuntimeError(f"Upstream OpenAI request failed: {msg}") from exc

        choices = data.get("choices") or []
        if not choices or not isinstance(choices[0], dict):
            raise RuntimeError("Upstream OpenAI response contained no choices")

        choice = choices[0]
        message = choice.get("message") or {}
        usage = data.get("usage") or {}

        return GenerationResult(
            content=_stringify_content(message.get("content")),
            tool_calls=message.get("tool_calls"),
            finish_reason=str(choice.get("finish_reason") or "stop"),
            prompt_tokens=usage.get("prompt_tokens"),
            completion_tokens=usage.get("completion_tokens"),
        )


def _normalize_generator_output(raw: Any) -> GenerationResult:
    """Normalize backend or unit-test mock return values into ``GenerationResult``."""
    if isinstance(raw, GenerationResult):
        return raw
    if isinstance(raw, str):
        return GenerationResult(content=raw)
    if isinstance(raw, dict):
        if "choices" in raw and isinstance(raw["choices"], list) and raw["choices"]:
            first = raw["choices"][0]
            msg = first.get("message") or {}
            usage = raw.get("usage") or {}
            return GenerationResult(
                content=_stringify_content(msg.get("content")),
                tool_calls=msg.get("tool_calls"),
                finish_reason=str(first.get("finish_reason") or "stop"),
                prompt_tokens=usage.get("prompt_tokens"),
                completion_tokens=usage.get("completion_tokens"),
            )
        usage = raw.get("usage") if isinstance(raw.get("usage"), dict) else {}
        return GenerationResult(
            content=_stringify_content(raw.get("content", "")),
            tool_calls=raw.get("tool_calls"),
            finish_reason=str(raw.get("finish_reason") or "stop"),
            prompt_tokens=raw.get("prompt_tokens", usage.get("prompt_tokens")),
            completion_tokens=raw.get("completion_tokens", usage.get("completion_tokens")),
        )
    return GenerationResult(content=str(raw))


def _invoke_generator(
    generator: Any,
    messages: List[Dict[str, Any]],
    temperature: float,
    max_tokens: int,
    top_p: float,
    tools: Optional[List[Dict[str, Any]]],
    tool_choice: Optional[Any],
    stop: Optional[Union[str, List[str]]],
) -> GenerationResult:
    """Invoke either a generator object (``.generate(...)``) or a callable mock."""
    fn = generator.generate if hasattr(generator, "generate") and callable(generator.generate) else generator
    if not callable(fn):
        raise TypeError("Configured generator must define a callable .generate(...) method or be callable")

    candidate_kwargs: Dict[str, Any] = {
        "temperature": temperature,
        "max_tokens": max_tokens,
        "top_p": top_p,
        "tools": tools,
        "tool_choice": tool_choice,
        "stop": stop,
    }

    try:
        sig = inspect.signature(fn)
        params = sig.parameters
        accepts_var_kw = any(p.kind == inspect.Parameter.VAR_KEYWORD for p in params.values())
        if accepts_var_kw:
            call_kwargs = candidate_kwargs
        else:
            call_kwargs = {k: v for k, v in candidate_kwargs.items() if k in params}
    except (TypeError, ValueError):
        call_kwargs = candidate_kwargs

    raw = fn(messages, **call_kwargs)
    return _normalize_generator_output(raw)


def _caller_requests_strict_json(request: "ChatCompletionRequest") -> bool:
    """Skip RAG system-prompt override when a caller (e.g. VlmVisualReviewService) requires strict JSON output."""
    raw_rf = getattr(request, "response_format", None)
    if isinstance(raw_rf, dict) and str(raw_rf.get("type") or "").lower() in ("json_object", "json_schema"):
        return True
    for msg in request.messages:
        if msg.get("role") == "system":
            sys_txt = _stringify_content(msg.get("content")).lower()
            if "respond only with valid json" in sys_txt or "return only valid json" in sys_txt:
                return True
    return False


class RetrieveRequest(BaseModel):
    """Request schema for ``POST /v1/retrieve``."""

    model_config = ConfigDict(extra="allow")

    query: str = Field(..., min_length=1)
    top_k: Optional[int] = Field(default=None, ge=1, le=50)
    source_filter: Optional[str] = None
    rrf_k: int = Field(default=60, ge=1)
    dense_weight: float = Field(default=0.6, ge=0.0)
    bm25_weight: float = Field(default=0.4, ge=0.0)


class ChatCompletionRequest(BaseModel):
    """OpenAI-compatible request schema for ``POST /v1/chat/completions``."""

    model_config = ConfigDict(extra="allow")

    model: Optional[str] = None
    messages: List[Dict[str, Any]]
    temperature: Optional[float] = 0.2
    max_tokens: Optional[int] = 512
    top_p: Optional[float] = 0.95
    tools: Optional[List[Dict[str, Any]]] = None
    tool_choice: Optional[Any] = None
    stop: Optional[Union[str, List[str]]] = None
    use_rag: bool = True
    top_k: Optional[int] = Field(default=None, ge=1, le=50)
    source_filter: Optional[str] = None
    max_context_chars: int = Field(default=4800, ge=256, le=32000)
    fast_qa_mode: Optional[bool] = None


def create_app(
    retriever: Optional[HybridRetriever] = None,
    generator: Optional[Any] = None,
    model_name: str = DEFAULT_MODEL_NAME,
    default_top_k: int = 5,
    fast_qa_mode: bool = False,
) -> FastAPI:
    """Create a FastAPI OpenAI-compatible RAG proxy application.

    Designed for dependency injection so CPU unit tests can supply a BM25
    ``HybridRetriever`` and a lightweight mock ``generator`` without loading
    any GPU weights.
    """
    created_at = int(time.time())
    app = FastAPI(
        title="CrowdOS-SLM OpenAI-Compatible RAG Proxy",
        version="1.0.0",
    )
    app.add_middleware(
        CORSMiddleware,
        allow_origins=["*"],
        allow_credentials=False,
        allow_methods=["*"],
        allow_headers=["*"],
    )

    app.state.retriever = retriever
    app.state.generator = generator
    app.state.model_name = model_name
    app.state.default_top_k = max(1, int(default_top_k))
    app.state.fast_qa_mode = bool(fast_qa_mode)

    @app.get("/health")
    def health() -> Dict[str, Any]:
        ret: Optional[HybridRetriever] = app.state.retriever
        gen = app.state.generator
        multimodal = bool(getattr(gen, "supports_multimodal", False))
        return {
            "status": "ok",
            "model": app.state.model_name,
            "multimodal": multimodal,
            "rag_loaded": ret is not None,
            "doc_count": ret.doc_count if ret is not None else 0,
            "has_dense": ret.has_dense if ret is not None else False,
        }

    @app.get("/v1/models")
    def list_models() -> Dict[str, Any]:
        return {
            "object": "list",
            "data": [
                {
                    "id": app.state.model_name,
                    "object": "model",
                    "created": created_at,
                    "owned_by": "crowdos-slm",
                }
            ],
        }

    @app.post("/v1/retrieve")
    def retrieve_endpoint(request: RetrieveRequest) -> Dict[str, Any]:
        ret: Optional[HybridRetriever] = app.state.retriever
        if ret is None:
            raise HTTPException(status_code=503, detail="RAG retriever is not loaded")

        effective_top_k = request.top_k if request.top_k is not None else app.state.default_top_k
        started = time.perf_counter()
        hits = ret.retrieve(
            query=request.query,
            top_k=effective_top_k,
            source_filter=request.source_filter,
            rrf_k=request.rrf_k,
            dense_weight=request.dense_weight,
            bm25_weight=request.bm25_weight,
        )
        latency_ms = round((time.perf_counter() - started) * 1000.0, 2)
        return {
            "query": request.query,
            "hits": hits,
            "latency_ms": latency_ms,
        }

    @app.post("/v1/chat/completions")
    def chat_completions(request: ChatCompletionRequest) -> Dict[str, Any]:
        if not request.messages:
            raise HTTPException(status_code=400, detail="messages must be a non-empty list")

        gen = app.state.generator
        if gen is None:
            raise HTTPException(status_code=503, detail="No LLM generator backend configured")

        ret: Optional[HybridRetriever] = app.state.retriever
        effective_top_k = request.top_k if request.top_k is not None else app.state.default_top_k

        strict_json = _caller_requests_strict_json(request)
        hits: List[Dict[str, Any]] = []
        if request.use_rag and ret is not None and not strict_json:
            augmented_messages, hits = ret.build_grounded_messages(
                user_messages=request.messages,
                top_k=effective_top_k,
                source_filter=request.source_filter,
                max_context_chars=request.max_context_chars,
            )
        else:
            augmented_messages = [dict(msg) for msg in request.messages]

        effective_fast_qa = (
            bool(request.fast_qa_mode)
            if request.fast_qa_mode is not None
            else bool(getattr(app.state, "fast_qa_mode", False))
        )
        effective_tools = (
            None
            if strict_json
            or _should_skip_tools_for_fast_qa(
                augmented_messages, request.tools, request.tool_choice, effective_fast_qa
            )
            else request.tools
        )

        try:
            result = _invoke_generator(
                generator=gen,
                messages=augmented_messages,
                temperature=request.temperature if request.temperature is not None else 0.2,
                max_tokens=request.max_tokens if request.max_tokens is not None else 512,
                top_p=request.top_p if request.top_p is not None else 0.95,
                tools=effective_tools,
                tool_choice=None if effective_tools is None else request.tool_choice,
                stop=request.stop,
            )
        except HTTPException:
            raise
        except Exception as exc:
            logger.exception("Generation failed")
            raise HTTPException(status_code=502, detail=f"Generation failed: {exc}") from exc

        message_payload: Dict[str, Any] = {
            "role": "assistant",
            "content": result.content,
        }
        if result.tool_calls:
            message_payload["tool_calls"] = result.tool_calls

        prompt_tokens = (
            int(result.prompt_tokens)
            if result.prompt_tokens is not None
            else _estimate_token_count(augmented_messages)
        )
        completion_tokens = (
            int(result.completion_tokens)
            if result.completion_tokens is not None
            else _estimate_token_count(result.content)
        )

        rag_sources = [
            {
                "rank": idx,
                "doc_id": hit.get("doc_id", ""),
                "source_type": hit.get("source_type", ""),
                "title": hit.get("title", ""),
                "section": hit.get("section", ""),
                "citation": hit.get("citation", ""),
                "score": hit.get("score", 0.0),
                "dense_score": hit.get("dense_score", 0.0),
                "bm25_score": hit.get("bm25_score", 0.0),
            }
            for idx, hit in enumerate(hits, start=1)
        ]

        return {
            "id": f"chatcmpl-{uuid.uuid4().hex[:24]}",
            "object": "chat.completion",
            "created": int(time.time()),
            "model": request.model or app.state.model_name,
            "choices": [
                {
                    "index": 0,
                    "message": message_payload,
                    "finish_reason": result.finish_reason or "stop",
                }
            ],
            "usage": {
                "prompt_tokens": prompt_tokens,
                "completion_tokens": completion_tokens,
                "total_tokens": prompt_tokens + completion_tokens,
            },
            "crowdos_rag_sources": rag_sources,
        }

    return app


def parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    """Parse CLI arguments for starting the CrowdOS-SLM RAG OpenAI proxy."""
    parser = argparse.ArgumentParser(
        prog="python -m crowdos_slm.serve.rag_openai_proxy",
        description="Serve CrowdOS-SLM with Hybrid RAG behind an OpenAI-compatible FastAPI proxy.",
    )
    env_index_dir = (os.environ.get(ENV_INDEX_DIR) or "").strip() or None
    env_base_model = (os.environ.get(ENV_BASE_MODEL) or "").strip() or None
    env_adapter_dir = (os.environ.get(ENV_ADAPTER_DIR) or "").strip() or None
    env_embedding_model = (os.environ.get(ENV_EMBEDDING_MODEL) or "").strip() or None
    env_upstream_url = (os.environ.get(ENV_UPSTREAM_URL) or "").strip() or None
    env_upstream_api_key = (os.environ.get(ENV_UPSTREAM_API_KEY) or "").strip() or None

    parser.add_argument(
        "--index-dir",
        default=env_index_dir,
        help=f"Hybrid RAG index directory (or set {ENV_INDEX_DIR}).",
    )
    parser.add_argument(
        "--base-model",
        default=env_base_model,
        help=f"Base HuggingFace model ID or local path (or set {ENV_BASE_MODEL}).",
    )
    parser.add_argument(
        "--adapter-dir",
        default=env_adapter_dir,
        help=f"Optional QLoRA PEFT adapter directory (or set {ENV_ADAPTER_DIR}).",
    )
    parser.add_argument(
        "--embedding-model",
        default=env_embedding_model,
        help=f"Embedding model ID or local path for query encoding (or set {ENV_EMBEDDING_MODEL}).",
    )
    parser.add_argument(
        "--upstream-url",
        default=env_upstream_url,
        help=f"Optional upstream OpenAI/vLLM base URL to forward generations (or set {ENV_UPSTREAM_URL}).",
    )
    parser.add_argument(
        "--upstream-api-key",
        default=env_upstream_api_key,
        help=f"Optional API key for upstream OpenAI/vLLM server (or set {ENV_UPSTREAM_API_KEY}).",
    )
    parser.add_argument(
        "--model-name",
        default=DEFAULT_MODEL_NAME,
        help=f"Public model ID advertised via /v1/models (default: {DEFAULT_MODEL_NAME}).",
    )
    parser.add_argument(
        "--top-k",
        type=int,
        default=5,
        help="Default number of RAG evidence passages retrieved per turn (default: 5).",
    )
    parser.add_argument(
        "--retriever-device",
        default="cpu",
        help="Device for query embedding encoder: cpu, cuda, or auto (default: cpu).",
    )
    parser.add_argument(
        "--skip-dense",
        action="store_true",
        help="Run RAG retrieval in BM25-only mode even if embeddings.npy is present.",
    )
    parser.add_argument(
        "--load-in-4bit",
        action="store_true",
        help="Load LocalPeftGenerator base model in 4-bit NF4 via bitsandbytes.",
    )
    parser.add_argument(
        "--max-input-tokens",
        type=int,
        default=12288,
        help="Maximum prompt input tokens for LocalPeftGenerator (default: 12288).",
    )
    parser.add_argument(
        "--fast-qa-mode",
        action="store_true",
        help="Skip verbose tool schemas on pure Q&A turns to accelerate local inference.",
    )
    parser.add_argument(
        "--vision-mode",
        choices=("auto", "qwen2_vl", "text"),
        default="auto",
        help="Backend mode: auto (detect Qwen2-VL from config), qwen2_vl, or text (default: auto).",
    )
    parser.add_argument(
        "--min-pixels",
        type=int,
        default=200704,
        help="Minimum vision pixel budget for Qwen2-VL (default: 200704 = 256*28*28).",
    )
    parser.add_argument(
        "--max-pixels",
        type=int,
        default=1003520,
        help="Maximum vision pixel budget for Qwen2-VL (default: 1003520 = 1280*28*28).",
    )
    parser.add_argument(
        "--host",
        default="127.0.0.1",
        help="Bind host address (default: 127.0.0.1).",
    )
    parser.add_argument(
        "--port",
        type=int,
        default=8000,
        help="Bind port (default: 8000).",
    )
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    """CLI entrypoint for ``python -m crowdos_slm.serve.rag_openai_proxy``."""
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
    )
    args = parse_args(argv)

    retriever: Optional[HybridRetriever] = None
    if args.index_dir:
        retriever = HybridRetriever.load(
            index_dir=args.index_dir,
            embedding_model_path=args.embedding_model,
            device=args.retriever_device,
            use_dense=not args.skip_dense,
        )
    else:
        logger.warning("Starting proxy without --index-dir; RAG retrieval is disabled.")

    generator: Any
    if args.upstream_url:
        upstream_model = args.base_model or args.model_name
        generator = UpstreamOpenAIGenerator(
            upstream_url=args.upstream_url,
            model=upstream_model,
            api_key=args.upstream_api_key,
        )
    elif args.base_model:
        use_vlm = args.vision_mode == "qwen2_vl" or (
            args.vision_mode == "auto" and detect_is_qwen2_vl_model(args.base_model)
        )
        if use_vlm:
            generator = LocalPeftVlmGenerator(
                base_model=args.base_model,
                adapter_dir=args.adapter_dir,
                load_in_4bit=args.load_in_4bit,
                max_input_tokens=args.max_input_tokens,
                min_pixels=args.min_pixels,
                max_pixels=args.max_pixels,
            )
        else:
            generator = LocalPeftGenerator(
                base_model=args.base_model,
                adapter_dir=args.adapter_dir,
                load_in_4bit=args.load_in_4bit,
                max_input_tokens=args.max_input_tokens,
            )
    else:
        raise SystemExit(
            f"Either --base-model (${ENV_BASE_MODEL}) or --upstream-url (${ENV_UPSTREAM_URL}) "
            "must be provided."
        )

    app = create_app(
        retriever=retriever,
        generator=generator,
        model_name=args.model_name,
        default_top_k=args.top_k,
        fast_qa_mode=args.fast_qa_mode,
    )

    import uvicorn

    uvicorn.run(app, host=args.host, port=args.port)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
