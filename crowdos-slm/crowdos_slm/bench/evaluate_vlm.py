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

"""Single-load 4-way evaluator for CrowdOS-VLM (Base vs Base+RAG vs SFT vs SFT+RAG).

Evaluates held-out ``CrowdOS-VLM-Bench`` (unseen screenshots, red-box crops, and
anti-hallucination probes) and optionally runs the 60-item pure-text ``CrowdOS-Bench``
retention check on the exact same loaded multimodal QLoRA model.
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import json
from pathlib import Path
import time
from typing import Any, Dict, List, Optional, Sequence

from PIL import Image

from crowdos_slm.bench.crowdos_bench import (
    aggregate_results as aggregate_text_results,
    get_benchmark_items,
    grade_response as grade_text_response,
)
from crowdos_slm.bench.crowdos_vlm_bench import (
    aggregate_nl_dispatch_results,
    aggregate_vlm_results,
    grade_nl_dispatch_response,
    grade_vlm_response,
    load_vlm_bench,
    render_vlm_markdown_report,
)
from crowdos_slm.data.build_vlm_dataset import (
    NL_DISPATCH_TOOL_SYSTEM_PROMPT,
    VLM_SYSTEM_PROMPT_EN,
    VLM_SYSTEM_PROMPT_ZH,
)
from crowdos_slm.rag.retriever import HybridRetriever
from crowdos_slm.train.train_qlora import sanitize_path_label
from crowdos_slm.train.train_vlm_qlora import (
    VLM_QUANT_SKIP_MODULES,
    format_qwen2_vl_messages,
    resize_image_for_vlm,
)


def _generate_qwen2_vl(
    model: Any,
    processor: Any,
    messages: List[Dict[str, Any]],
    image_path: Optional[Path] = None,
    max_new_tokens: int = 384,
    max_pixels: int = 1003520,
    min_pixels: int = 200704,
) -> str:
    import torch

    pil_images: List[Image.Image] = []
    if image_path is not None:
        with Image.open(image_path) as opened:
            pil_images.append(resize_image_for_vlm(opened, max_pixels=max_pixels, min_pixels=min_pixels))

    qwen_msgs = format_qwen2_vl_messages(messages, num_images=len(pil_images))
    prompt_text = processor.apply_chat_template(
        qwen_msgs,
        tokenize=False,
        add_generation_prompt=True,
    )
    if pil_images:
        inputs = processor(text=[prompt_text], images=pil_images, padding=True, return_tensors="pt")
    else:
        inputs = processor.tokenizer([prompt_text], padding=True, return_tensors="pt")

    device = getattr(model, "device", None) or next(model.parameters()).device
    inputs = {k: v.to(device) for k, v in inputs.items() if hasattr(v, "to")}
    prompt_len = int(inputs["input_ids"].shape[1])

    with torch.inference_mode():
        output_ids = model.generate(
            **inputs,
            max_new_tokens=max_new_tokens,
            do_sample=False,
            pad_token_id=processor.tokenizer.pad_token_id,
            eos_token_id=processor.tokenizer.eos_token_id,
        )
    gen_ids = output_ids[0][prompt_len:]
    return processor.tokenizer.decode(gen_ids, skip_special_tokens=True).strip()


def run_vlm_evaluation(
    base_model: str,
    adapter_dir: Optional[str],
    index_dir: Optional[str],
    embedding_model: Optional[str],
    bench_file: Path,
    image_root: Path,
    output_dir: Path,
    modes: Sequence[str] = ("base", "base_rag", "sft", "sft_rag"),
    max_new_tokens: int = 384,
    seed: int = 42,
    load_in_4bit: bool = True,
    run_text_retention: bool = True,
    retriever_device: str = "cpu",
    nl_dispatch_bench_file: Optional[Path] = None,
) -> Dict[str, Any]:
    import torch
    from peft import PeftModel
    from transformers import AutoProcessor, BitsAndBytesConfig, Qwen2VLForConditionalGeneration

    torch.manual_seed(seed)
    if torch.cuda.is_available():
        torch.cuda.manual_seed_all(seed)

    bench_items = load_vlm_bench(bench_file)
    retriever: Optional[HybridRetriever] = None
    if index_dir and Path(index_dir).is_dir():
        retriever = HybridRetriever.load(
            index_dir=index_dir,
            embedding_model_path=embedding_model,
            device=retriever_device,
            use_dense=True,
        )

    local_only = Path(base_model).exists()
    processor = AutoProcessor.from_pretrained(
        base_model,
        min_pixels=200704,
        max_pixels=1003520,
        local_files_only=local_only,
    )
    if processor.tokenizer.pad_token is None and processor.tokenizer.eos_token is not None:
        processor.tokenizer.pad_token = processor.tokenizer.eos_token

    compute_dtype = torch.bfloat16 if torch.cuda.is_bf16_supported() else torch.float16
    model_kwargs: Dict[str, Any] = {
        "local_files_only": local_only,
        "device_map": {"": 0} if torch.cuda.is_available() and torch.cuda.device_count() == 1 else "auto",
    }
    if load_in_4bit and torch.cuda.is_available():
        model_kwargs["quantization_config"] = BitsAndBytesConfig(
            load_in_4bit=True,
            bnb_4bit_quant_type="nf4",
            bnb_4bit_use_double_quant=True,
            bnb_4bit_compute_dtype=compute_dtype,
            llm_int8_skip_modules=list(VLM_QUANT_SKIP_MODULES),
        )
    else:
        model_kwargs["torch_dtype"] = compute_dtype if torch.cuda.is_available() else torch.float32

    model = Qwen2VLForConditionalGeneration.from_pretrained(base_model, **model_kwargs)
    has_adapter = bool(adapter_dir and Path(adapter_dir).is_dir())
    if has_adapter:
        model = PeftModel.from_pretrained(model, adapter_dir, is_trainable=False, local_files_only=True)
    model.eval()

    report: Dict[str, Any] = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "base_model": sanitize_path_label(base_model),
        "adapter": sanitize_path_label(adapter_dir) if has_adapter else "none",
        "seed": seed,
        "max_new_tokens": max_new_tokens,
        "bench_total": len(bench_items),
        "modes": {},
    }

    for mode in modes:
        use_sft = mode in ("sft", "sft_rag")
        use_rag = mode in ("base_rag", "sft_rag")
        if use_sft and not has_adapter:
            continue
        if use_rag and retriever is None:
            continue

        graded_rows: List[Dict[str, Any]] = []
        latencies: List[float] = []
        sample_outputs: List[Dict[str, Any]] = []

        ctx_manager = (
            model.disable_adapter()
            if (has_adapter and not use_sft and hasattr(model, "disable_adapter"))
            else _NullContext()
        )
        with ctx_manager:
            for item in bench_items:
                img_path = Path(item["image"])
                if not img_path.is_absolute():
                    img_path = image_root / item["image"]

                sys_base = (
                    VLM_SYSTEM_PROMPT_EN
                    if item.get("language") == "en"
                    else VLM_SYSTEM_PROMPT_ZH
                )
                if use_rag and retriever is not None:
                    # Enrich generic UI query with CrowdOS UI terms when prompt is short
                    rag_query = item["prompt"]
                    if len(rag_query) < 40:
                        rag_query = f"CrowdOS Web 界面 实景采集工作台 科研实验平台 工人采集端 {rag_query}"
                    hits = retriever.retrieve(rag_query, top_k=4)
                    ctx_txt = retriever.format_context(hits, max_chars=2600)
                    msgs = [
                        {
                            "role": "system",
                            "content": f"{sys_base}\n\n[Retrieved Evidence]\n{ctx_txt}",
                        },
                        {"role": "user", "content": item["prompt"]},
                    ]
                else:
                    msgs = [
                        {
                            "role": "system",
                            "content": sys_base,
                        },
                        {"role": "user", "content": item["prompt"]},
                    ]

                t0 = time.perf_counter()
                reply = _generate_qwen2_vl(
                    model=model,
                    processor=processor,
                    messages=msgs,
                    image_path=img_path,
                    max_new_tokens=max_new_tokens,
                )
                lat = round(time.perf_counter() - t0, 3)
                latencies.append(lat)

                g = grade_vlm_response(item, reply)
                g["latency_sec"] = lat
                graded_rows.append(g)
                sample_outputs.append(
                    {
                        "id": item["id"],
                        "category": item["category"],
                        "prompt": item["prompt"],
                        "score": g["score"],
                        "passed": g["passed"],
                        "response_preview": reply[:420],
                    }
                )

        summary = aggregate_vlm_results(graded_rows)
        report["modes"][mode] = {
            "summary": summary,
            "avg_latency_sec": round(sum(latencies) / max(1, len(latencies)), 3),
            "items": sample_outputs,
        }
        print(
            f"[VLM-Eval] mode={mode} mean={summary['mean_score']*100:.1f}% "
            f"pass={summary['passed_count']}/{summary['total']} "
            f"anti_halluc={summary['anti_hallucination_rate']*100:.1f}%",
            flush=True,
        )
        output_dir.mkdir(parents=True, exist_ok=True)
        (output_dir / "crowdos_vlm_bench_report.json").write_text(
            json.dumps(report, ensure_ascii=False, indent=2) + "\n",
            encoding="utf-8",
        )
        (output_dir / "crowdos_vlm_bench_report.md").write_text(
            render_vlm_markdown_report(report),
            encoding="utf-8",
        )

    # Optional held-out NL field-task dispatch & worker check evaluation (same single GPU load!)
    if nl_dispatch_bench_file is not None and nl_dispatch_bench_file.is_file():
        nl_items = load_vlm_bench(nl_dispatch_bench_file)
        nl_modes_to_run: List[str] = ["base"]
        if has_adapter:
            nl_modes_to_run.append("sft_rag")
        nl_comparison: Dict[str, Any] = {
            "bench_total": len(nl_items),
            "modes": {},
        }
        for nl_mode in nl_modes_to_run:
            use_sft = nl_mode == "sft_rag"
            use_rag = nl_mode == "sft_rag" and retriever is not None
            nl_graded: List[Dict[str, Any]] = []
            nl_lats: List[float] = []
            nl_samples: List[Dict[str, Any]] = []
            ctx_manager = (
                model.disable_adapter()
                if (has_adapter and not use_sft and hasattr(model, "disable_adapter"))
                else _NullContext()
            )
            with ctx_manager:
                for nl_item in nl_items:
                    sys_content = NL_DISPATCH_TOOL_SYSTEM_PROMPT
                    if use_rag and retriever is not None:
                        hits = retriever.retrieve(nl_item["prompt"], top_k=3)
                        ctx_txt = retriever.format_context(hits, max_chars=1800)
                        if ctx_txt:
                            sys_content = f"{sys_content}\n\n[Retrieved Evidence]\n{ctx_txt}"
                    nl_msgs = [
                        {"role": "system", "content": sys_content},
                        {"role": "user", "content": nl_item["prompt"]},
                    ]
                    t0 = time.perf_counter()
                    reply = _generate_qwen2_vl(
                        model=model,
                        processor=processor,
                        messages=nl_msgs,
                        image_path=None,
                        max_new_tokens=max_new_tokens,
                    )
                    lat = round(time.perf_counter() - t0, 3)
                    nl_lats.append(lat)
                    g = grade_nl_dispatch_response(nl_item, reply)
                    g["latency_sec"] = lat
                    nl_graded.append(g)
                    nl_samples.append(
                        {
                            "id": nl_item["id"],
                            "category": nl_item.get("category", "nl_dispatch"),
                            "prompt": nl_item["prompt"],
                            "score": g["score"],
                            "passed": g["passed"],
                            "tool_json_valid": g["tool_json_valid"],
                            "parsed_tool_names": g["parsed_tool_names"],
                            "response_preview": reply[:420],
                        }
                    )
            nl_summary = aggregate_nl_dispatch_results(nl_graded)
            nl_comparison["modes"][nl_mode] = {
                "summary": nl_summary,
                "avg_latency_sec": round(sum(nl_lats) / max(1, len(nl_lats)), 3),
                "items": nl_samples,
            }
            print(
                f"[NL-Dispatch-Eval] mode={nl_mode} mean={nl_summary['mean_score']*100:.1f}% "
                f"pass={nl_summary['passed_count']}/{nl_summary['total']} "
                f"json_valid={nl_summary['tool_json_valid_rate']*100:.1f}% "
                f"arg_match={nl_summary['arg_match_rate']*100:.1f}%",
                flush=True,
            )
            report["nl_dispatch_comparison"] = nl_comparison
            output_dir.mkdir(parents=True, exist_ok=True)
            (output_dir / "crowdos_vlm_bench_report.json").write_text(
                json.dumps(report, ensure_ascii=False, indent=2) + "\n",
                encoding="utf-8",
            )
            (output_dir / "crowdos_vlm_bench_report.md").write_text(
                render_vlm_markdown_report(report),
                encoding="utf-8",
            )

    # Optional 60-item pure-text CrowdOS-Bench retention verification on sft_rag
    if run_text_retention and has_adapter and retriever is not None:
        text_items = get_benchmark_items()
        text_grades: List[Dict[str, Any]] = []
        text_lats: List[float] = []
        for t_item in text_items:
            raw_msgs = [{"role": "user", "content": t_item["question"]}]
            aug_msgs, _ = retriever.build_grounded_messages(raw_msgs, top_k=5, max_context_chars=3600)
            t0 = time.perf_counter()
            reply = _generate_qwen2_vl(
                model=model,
                processor=processor,
                messages=aug_msgs,
                image_path=None,
                max_new_tokens=max_new_tokens,
            )
            text_lats.append(round(time.perf_counter() - t0, 3))
            text_grades.append(grade_text_response(t_item, reply))

        text_agg = aggregate_text_results(text_grades)
        report["text_crowdos_bench_retention_sft_rag"] = {
            "summary": text_agg,
            "avg_latency_sec": round(sum(text_lats) / max(1, len(text_lats)), 3),
        }
        print(
            f"[Text-Retention] sft_rag mean={text_agg.get('mean_score', 0.0)*100:.1f}% "
            f"pass={text_agg.get('pass_count', 0)}/{text_agg.get('total_items', len(text_grades))} "
            f"anti_halluc={text_agg.get('anti_hallucination_pass_rate', 0.0)*100:.1f}% "
            f"tool_json={text_agg.get('tool_json_valid_rate', 0.0)*100:.1f}%",
            flush=True,
        )

    output_dir.mkdir(parents=True, exist_ok=True)
    (output_dir / "crowdos_vlm_bench_report.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    (output_dir / "crowdos_vlm_bench_report.md").write_text(
        render_vlm_markdown_report(report),
        encoding="utf-8",
    )
    return report


class _NullContext:
    def __enter__(self) -> None:
        return None

    def __exit__(self, exc_type: Any, exc_val: Any, exc_tb: Any) -> None:
        return None


def parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Run 4-way CrowdOS-VLM-Bench evaluation.")
    parser.add_argument("--base-model", required=True)
    parser.add_argument("--adapter-dir", default="")
    parser.add_argument("--index-dir", default="")
    parser.add_argument("--embedding-model", default="")
    parser.add_argument("--bench-file", required=True)
    parser.add_argument("--image-root", required=True)
    parser.add_argument("--output-dir", required=True)
    parser.add_argument("--modes", default="base,base_rag,sft,sft_rag")
    parser.add_argument("--max-new-tokens", type=int, default=384)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--skip-text-retention", action="store_true")
    parser.add_argument("--retriever-device", default="cpu")
    parser.add_argument("--nl-dispatch-bench", default="", help="Optional held-out nl_dispatch_bench.jsonl path.")
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = parse_args(argv)
    modes = [m.strip() for m in args.modes.split(",") if m.strip()]
    run_vlm_evaluation(
        base_model=args.base_model,
        adapter_dir=args.adapter_dir or None,
        index_dir=args.index_dir or None,
        embedding_model=args.embedding_model or None,
        bench_file=Path(args.bench_file),
        image_root=Path(args.image_root),
        output_dir=Path(args.output_dir),
        modes=modes,
        max_new_tokens=args.max_new_tokens,
        seed=args.seed,
        run_text_retention=not args.skip_text_retention,
        retriever_device=args.retriever_device,
        nl_dispatch_bench_file=Path(args.nl_dispatch_bench) if args.nl_dispatch_bench else None,
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
