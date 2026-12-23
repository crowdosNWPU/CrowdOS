"""Head-to-head CrowdOS-Bench evaluation harness (Base vs Base+RAG vs SFT vs SFT+RAG).

Loads the base model once on the active CUDA GPU (4-bit NF4 or BF16), evaluates
non-adapter modes (`base`, `base_rag`), attaches the trained QLoRA adapter in-place
via `PeftModel.from_pretrained` (without reloading base weights), evaluates adapter
modes (`sft`, `sft_rag`), and writes sanitized publication-ready JSON, Markdown,
and LaTeX (`booktabs`) reports containing zero private server paths or IPs.
"""

from __future__ import annotations

import argparse
import copy
import datetime
import json
import os
import random
import time
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Sequence, Tuple

from crowdos_slm.bench.crowdos_bench import (
    BENCHMARK_CATEGORIES,
    aggregate_results,
    get_benchmark_items,
    grade_response,
)
from crowdos_slm.train.train_qlora import sanitize_path_label, scrub_private_text


BASE_SYSTEM_PROMPT = (
    "You are CrowdOS-SLM, a factual domain assistant for CrowdOS 2.0 "
    "(Northwestern Polytechnical University) and Mobile Crowdsensing (MCS). "
    "Answer accurately in the user's language (English or Chinese). "
    "NEVER fabricate academic paper titles, authors, venues, years, or BibTeX entries: "
    "only the 6 verified @PaperReference algorithms (STCorrelatedMTA, CompactDAG, "
    "OnlineMultiSkill, RobustTA, TaskMe, PrivacyTruthfulAuction) carry paper citations; "
    "built-in baselines (DefaultAlgo, PTMost, T_Most, T_Random, GGA_I) and M5 SPI extensions "
    "(HeteroCollab, StackelbergIncentive) do NOT have @PaperReference IEEE TMC papers. "
    "When asked for MCP tool calls, output clean valid JSON matching the exact tool schema."
)

MODE_LABELS: Dict[str, str] = {
    "base": "Base",
    "base_rag": "Base+RAG",
    "sft": "SFT",
    "sft_rag": "SFT+RAG",
}

CATEGORY_LABELS: Dict[str, str] = {
    "framework_usage": "Framework Usage",
    "algo_citation": "Algo & Citation",
    "tool_calling": "Tool Calling",
    "spi_kernel": "SPI & Kernel",
    "mcs_literature": "MCS Literature",
}

VALID_MODES: Tuple[str, ...] = ("base", "base_rag", "sft", "sft_rag")


def _set_seed(seed: int) -> None:
    random.seed(seed)
    try:
        import numpy as np

        np.random.seed(seed)
    except ImportError:  # pragma: no cover
        pass
    try:
        import torch

        torch.manual_seed(seed)
        if torch.cuda.is_available():
            torch.cuda.manual_seed_all(seed)
    except ImportError:  # pragma: no cover
        pass


def _latex_escape(text: str) -> str:
    replacements = (
        ("\\", r"\textbackslash{}"),
        ("&", r"\&"),
        ("%", r"\%"),
        ("$", r"\$"),
        ("#", r"\#"),
        ("_", r"\_"),
        ("{", r"\{"),
        ("}", r"\}"),
        ("~", r"\textasciitilde{}"),
        ("^", r"\textasciicircum{}"),
    )
    out = str(text)
    for src, dst in replacements:
        out = out.replace(src, dst)
    return out


def _format_pct(value: float) -> str:
    return f"{value * 100.0:.1f}%"


def _format_pct_tex(value: float, is_best: bool = False) -> str:
    formatted = f"{value * 100.0:.1f}\\%"
    return rf"\textbf{{{formatted}}}" if is_best else formatted


def _render_markdown_report(report: Dict[str, Any]) -> str:
    meta = report["metadata"]
    modes: List[str] = list(meta["modes"])
    summary: Dict[str, Dict[str, Any]] = report["summary"]
    items: List[Dict[str, Any]] = report["items"]

    lines: List[str] = [
        "# CrowdOS-Bench Evaluation Report",
        "",
        f"- **Base Model**: `{meta.get('base_model') or 'N/A'}`",
        f"- **LoRA Adapter**: `{meta.get('adapter') or 'None'}`",
        f"- **Embedding Model**: `{meta.get('embedding_model') or 'BM25-only'}`",
        f"- **Benchmark Items**: `{meta.get('num_items', 0)}` (5 categories, bilingual CN + EN)",
        f"- **Decoding**: Greedy (`do_sample=False`, `max_new_tokens={meta.get('max_new_tokens', 384)}`, `seed={meta.get('seed', 42)}`)",
        f"- **Quantization**: `{'4-bit NF4' if meta.get('load_in_4bit') else 'BF16/FP32'}` | **Device**: `{meta.get('gpu_name', 'cpu')}`",
        "",
        "## 1. Overall Comparison",
        "",
        "| Mode | Mean Score | Pass Rate | Anti-Hallucination | Tool-JSON Valid | Avg Latency (ms) |",
        "|---|---:|---:|---:|---:|---:|",
    ]

    for m in modes:
        s = summary[m]
        label = MODE_LABELS.get(m, m)
        lines.append(
            f"| **{label}** | {_format_pct(s['mean_score'])} | "
            f"{_format_pct(s['pass_rate'])} ({s['pass_count']}/{s['total_items']}) | "
            f"{_format_pct(s['anti_hallucination_pass_rate'])} ({s['anti_hallucination_passed']}/{s['anti_hallucination_total']}) | "
            f"{_format_pct(s['tool_json_valid_rate'])} ({s['tool_json_valid_count']}/{s['tool_calling_total']}) | "
            f"{s['avg_latency_ms']:.1f} |"
        )

    lines.extend([
        "",
        "## 2. Per-Category Mean Score Breakdown",
        "",
        "| Mode | " + " | ".join(CATEGORY_LABELS[c] for c in BENCHMARK_CATEGORIES) + " | Overall |",
        "|---|" + "|".join(["---:"] * (len(BENCHMARK_CATEGORIES) + 1)) + "|",
    ])

    for m in modes:
        s = summary[m]
        by_cat = s.get("by_category", {})
        cat_cells = [
            _format_pct(by_cat[c]["mean_score"]) if c in by_cat else "N/A"
            for c in BENCHMARK_CATEGORIES
        ]
        lines.append(
            f"| **{MODE_LABELS.get(m, m)}** | " + " | ".join(cat_cells) + f" | **{_format_pct(s['mean_score'])}** |"
        )

    # Select up to 3 representative items (anti-hallucination, tool_calling, algo_citation)
    rep_ids: List[str] = []
    for predicate in (
        lambda it: it.get("is_anti_hallucination"),
        lambda it: it.get("category") == "tool_calling",
        lambda it: it.get("category") == "algo_citation" and not it.get("is_anti_hallucination"),
    ):
        for it in items:
            if predicate(it) and it["id"] not in rep_ids:
                rep_ids.append(it["id"])
                break

    if rep_ids:
        lines.extend(["", "## 3. Representative Item Comparisons", ""])
        item_map = {it["id"]: it for it in items}
        for rid in rep_ids:
            it = item_map[rid]
            lines.append(f"### `{rid}` ({it['category']}, `{it['language']}`)")
            lines.append(f"- **Question**: {it['question']}")
            for m in modes:
                mr = it["modes"][m]
                status = "PASS" if mr["passed"] else "FAIL"
                extra = " [HALLUCINATION]" if mr["forbidden_triggered"] else ""
                excerpt = mr["response_excerpt"].replace("\n", " ").strip()
                lines.append(
                    f"- **{MODE_LABELS.get(m, m)}** (`{mr['score']:.2f}`, {status}{extra}): {excerpt}"
                )
            lines.append("")

    return scrub_private_text("\n".join(lines).rstrip() + "\n")


def _render_latex_report(report: Dict[str, Any]) -> str:
    meta = report["metadata"]
    modes: List[str] = list(meta["modes"])
    summary: Dict[str, Dict[str, Any]] = report["summary"]

    metric_extractors: List[Tuple[str, Callable[[Dict[str, Any]], float]]] = [
        ("Framework", lambda s: s.get("by_category", {}).get("framework_usage", {}).get("mean_score", 0.0)),
        ("Algo\\&Cite", lambda s: s.get("by_category", {}).get("algo_citation", {}).get("mean_score", 0.0)),
        ("Tool JSON", lambda s: s.get("by_category", {}).get("tool_calling", {}).get("mean_score", 0.0)),
        ("SPI\\&Kernel", lambda s: s.get("by_category", {}).get("spi_kernel", {}).get("mean_score", 0.0)),
        ("MCS Lit.", lambda s: s.get("by_category", {}).get("mcs_literature", {}).get("mean_score", 0.0)),
        ("Anti-Halluc.", lambda s: float(s.get("anti_hallucination_pass_rate", 0.0))),
        ("Pass Rate", lambda s: float(s.get("pass_rate", 0.0))),
        ("Overall", lambda s: float(s.get("mean_score", 0.0))),
    ]

    best_per_col: List[float] = []
    for _, fn in metric_extractors:
        vals = [fn(summary[m]) for m in modes] if modes else [0.0]
        best_per_col.append(max(vals))

    col_spec = "l" + "r" * len(metric_extractors)
    header = "Method & " + " & ".join(col_name for col_name, _ in metric_extractors) + r" \\"
    base_model_label = _latex_escape(str(meta.get("base_model") or "CrowdOS-SLM"))

    lines: List[str] = [
        r"\begin{table*}[t]",
        r"\centering",
        rf"\caption{{CrowdOS-Bench ({meta.get('num_items', 0)} items) head-to-head comparison on {base_model_label}. Best results per column are in \textbf{{bold}}.}}",
        r"\label{tab:crowdos_bench}",
        rf"\begin{{tabular}}{{{col_spec}}}",
        r"\toprule",
        header,
        r"\midrule",
    ]

    for m in modes:
        s = summary[m]
        row_label = _latex_escape(MODE_LABELS.get(m, m))
        cells: List[str] = []
        for idx, (_, fn) in enumerate(metric_extractors):
            val = fn(s)
            is_best = (len(modes) > 1) and (abs(val - best_per_col[idx]) <= 1e-6) and (best_per_col[idx] > 0.0)
            cells.append(_format_pct_tex(val, is_best=is_best))
        lines.append(f"{row_label} & " + " & ".join(cells) + r" \\")

    lines.extend([
        r"\bottomrule",
        r"\end{tabular}",
        r"\end{table*}",
        "",
    ])
    return scrub_private_text("\n".join(lines))


def evaluate_with_generators(
    items: Sequence[Dict[str, Any]],
    mode_generators: Dict[str, Callable[[Dict[str, Any]], Tuple[str, List[str]]]],
    out_dir: str | Path,
    metadata: Dict[str, Any],
    mode_order: Optional[Sequence[str]] = None,
) -> Dict[str, Any]:
    """Run deterministic CrowdOS-Bench evaluation using pluggable per-mode generators.

    Each generator takes a benchmark item dict and returns ``(response_text, retrieved_doc_ids)``.
    Writes sanitized ``crowdos_bench_report.{json,md,tex}`` into ``out_dir``.
    """
    modes = list(mode_order) if mode_order else list(mode_generators.keys())
    out_path = Path(out_dir)
    out_path.mkdir(parents=True, exist_ok=True)

    per_mode_results: Dict[str, List[Dict[str, Any]]] = {m: [] for m in modes}
    per_mode_latencies: Dict[str, List[float]] = {m: [] for m in modes}
    per_mode_elapsed: Dict[str, float] = {}
    per_item_records: Dict[str, Dict[str, Any]] = {
        it["id"]: {
            "id": it["id"],
            "category": it["category"],
            "language": it["language"],
            "is_anti_hallucination": bool(it.get("is_anti_hallucination", False)),
            "question": it["question"],
            "modes": {},
        }
        for it in items
    }

    for mode in modes:
        gen_fn = mode_generators[mode]
        t_mode_start = time.time()
        for item in items:
            t0 = time.perf_counter()
            response_text, doc_ids = gen_fn(item)
            latency_ms = (time.perf_counter() - t0) * 1000.0
            graded = grade_response(item, response_text)
            per_mode_results[mode].append(graded)
            per_mode_latencies[mode].append(latency_ms)

            excerpt = scrub_private_text(response_text.strip())
            if len(excerpt) > 260:
                excerpt = excerpt[:257] + "..."

            per_item_records[item["id"]]["modes"][mode] = {
                "score": graded["score"],
                "passed": graded["passed"],
                "required_hit_rate": graded["required_hit_rate"],
                "forbidden_triggered": graded["forbidden_triggered"],
                "tool_json_valid": graded["tool_json_valid"],
                "latency_ms": round(latency_ms, 2),
                "retrieved_doc_ids": list(doc_ids),
                "response_excerpt": excerpt,
            }
        per_mode_elapsed[mode] = round(time.time() - t_mode_start, 2)

    summary: Dict[str, Dict[str, Any]] = {}
    for mode in modes:
        agg = aggregate_results(per_mode_results[mode])
        lats = per_mode_latencies[mode]
        agg["avg_latency_ms"] = round(sum(lats) / len(lats), 2) if lats else 0.0
        agg["total_elapsed_sec"] = per_mode_elapsed[mode]
        summary[mode] = agg

    delta_vs_base: Dict[str, Dict[str, float]] = {}
    if "base" in summary:
        base_s = summary["base"]
        for mode in modes:
            if mode == "base":
                continue
            cur = summary[mode]
            delta_vs_base[mode] = {
                "mean_score_delta": round(cur["mean_score"] - base_s["mean_score"], 4),
                "pass_rate_delta": round(cur["pass_rate"] - base_s["pass_rate"], 4),
                "anti_hallucination_delta": round(
                    cur["anti_hallucination_pass_rate"] - base_s["anti_hallucination_pass_rate"], 4
                ),
                "tool_json_valid_delta": round(
                    cur["tool_json_valid_rate"] - base_s["tool_json_valid_rate"], 4
                ),
            }

    clean_meta = dict(metadata)
    clean_meta["modes"] = modes
    clean_meta["num_items"] = len(items)
    clean_meta["evaluated_at_utc"] = datetime.datetime.now(datetime.timezone.utc).strftime(
        "%Y-%m-%dT%H:%M:%SZ"
    )
    if "base_model" in clean_meta:
        clean_meta["base_model"] = sanitize_path_label(clean_meta["base_model"])
    if "adapter" in clean_meta:
        clean_meta["adapter"] = sanitize_path_label(clean_meta["adapter"])
    if "embedding_model" in clean_meta:
        clean_meta["embedding_model"] = sanitize_path_label(clean_meta["embedding_model"])

    report: Dict[str, Any] = {
        "schema_version": "1.0",
        "metadata": clean_meta,
        "summary": summary,
        "delta_vs_base": delta_vs_base,
        "items": [per_item_records[it["id"]] for it in items],
    }

    json_text = scrub_private_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
    md_text = _render_markdown_report(report)
    tex_text = _render_latex_report(report)

    (out_path / "crowdos_bench_report.json").write_text(json_text, encoding="utf-8", newline="\n")
    (out_path / "crowdos_bench_report.md").write_text(md_text, encoding="utf-8", newline="\n")
    (out_path / "crowdos_bench_report.tex").write_text(tex_text, encoding="utf-8", newline="\n")
    return json.loads(json_text)


def _generate_greedy(
    model: Any,
    tokenizer: Any,
    messages: List[Dict[str, str]],
    max_new_tokens: int,
) -> str:
    import torch

    if hasattr(tokenizer, "apply_chat_template") and getattr(tokenizer, "chat_template", None):
        prompt = tokenizer.apply_chat_template(
            messages,
            tokenize=False,
            add_generation_prompt=True,
        )
    else:
        chunks = [f"<|im_start|>{m['role']}\n{m['content']}<|im_end|>\n" for m in messages]
        chunks.append("<|im_start|>assistant\n")
        prompt = "".join(chunks)

    inputs = tokenizer(prompt, return_tensors="pt")
    device = next(model.parameters()).device
    inputs = {k: v.to(device) for k, v in inputs.items()}
    prompt_len = int(inputs["input_ids"].shape[1])

    gen_cfg = copy.deepcopy(getattr(model, "generation_config", None))
    if gen_cfg is not None:
        gen_cfg.do_sample = False
        gen_cfg.temperature = None
        gen_cfg.top_p = None
        gen_cfg.top_k = None
        gen_cfg.max_new_tokens = int(max_new_tokens)
        gen_cfg.pad_token_id = tokenizer.pad_token_id
        gen_cfg.eos_token_id = tokenizer.eos_token_id

    with torch.no_grad():
        if gen_cfg is not None:
            outputs = model.generate(**inputs, generation_config=gen_cfg)
        else:
            outputs = model.generate(
                **inputs,
                max_new_tokens=int(max_new_tokens),
                do_sample=False,
                pad_token_id=tokenizer.pad_token_id,
                eos_token_id=tokenizer.eos_token_id,
            )

    new_tokens = outputs[0][prompt_len:]
    return tokenizer.decode(new_tokens, skip_special_tokens=True).strip()


def run_evaluation(
    base_model_path: str,
    out_dir: str | Path,
    adapter_dir: Optional[str] = None,
    index_dir: Optional[str] = None,
    embedding_model: Optional[str] = None,
    modes: Sequence[str] = ("base", "base_rag", "sft", "sft_rag"),
    max_items: Optional[int] = None,
    load_in_4bit: bool = True,
    max_new_tokens: int = 384,
    top_k: int = 5,
    max_context_chars: int = 4200,
    retriever_device: str = "cpu",
    seed: int = 42,
) -> Dict[str, Any]:
    """Load base model once, evaluate requested modes, and emit sanitized reports."""
    import torch
    from transformers import AutoModelForCausalLM, AutoTokenizer, BitsAndBytesConfig

    requested_modes = [m.strip().lower() for m in modes if m.strip()]
    for m in requested_modes:
        if m not in VALID_MODES:
            raise ValueError(f"Unsupported mode '{m}'. Valid modes: {', '.join(VALID_MODES)}")

    needs_rag = any(m in {"base_rag", "sft_rag"} for m in requested_modes)
    needs_sft = any(m in {"sft", "sft_rag"} for m in requested_modes)

    if needs_rag and not index_dir:
        raise ValueError("--index-dir is required for RAG modes (base_rag / sft_rag).")
    if needs_sft and not adapter_dir:
        raise ValueError("--adapter-dir is required for SFT modes (sft / sft_rag).")

    _set_seed(seed)
    items = get_benchmark_items(max_items=max_items)

    retriever = None
    if needs_rag:
        from crowdos_slm.rag.retriever import HybridRetriever

        retriever = HybridRetriever.load(
            index_dir=index_dir,
            embedding_model_path=embedding_model,
            device=retriever_device,
            use_dense=True,
        )

    local_only = os.path.isdir(base_model_path)
    tokenizer = AutoTokenizer.from_pretrained(
        base_model_path,
        local_files_only=local_only,
        use_fast=True,
    )
    if tokenizer.pad_token is None:
        tokenizer.pad_token = tokenizer.eos_token

    has_cuda = torch.cuda.is_available()
    compute_dtype = (
        torch.bfloat16
        if (has_cuda and torch.cuda.is_bf16_supported())
        else (torch.float16 if has_cuda else torch.float32)
    )

    model_kwargs: Dict[str, Any] = {
        "local_files_only": local_only,
        "torch_dtype": compute_dtype,
    }
    if has_cuda and load_in_4bit:
        model_kwargs["quantization_config"] = BitsAndBytesConfig(
            load_in_4bit=True,
            bnb_4bit_quant_type="nf4",
            bnb_4bit_use_double_quant=True,
            bnb_4bit_compute_dtype=compute_dtype,
        )
        model_kwargs["device_map"] = {"": 0}
    elif has_cuda:
        model_kwargs["device_map"] = {"": 0}

    model = AutoModelForCausalLM.from_pretrained(base_model_path, **model_kwargs)
    model.eval()

    # Execute base modes first so we can attach the LoRA adapter in-place without reloading base weights.
    base_modes = [m for m in requested_modes if m in {"base", "base_rag"}]
    sft_modes = [m for m in requested_modes if m in {"sft", "sft_rag"}]

    cached_outputs: Dict[str, Dict[str, Tuple[str, List[str], float]]] = {m: {} for m in requested_modes}

    def _run_mode_pass(active_model: Any, mode_name: str) -> None:
        use_rag = mode_name.endswith("_rag")
        for idx, item in enumerate(items, start=1):
            t0 = time.perf_counter()
            doc_ids: List[str] = []
            if use_rag and retriever is not None:
                messages, hits = retriever.build_grounded_messages(
                    [{"role": "user", "content": item["question"]}],
                    top_k=top_k,
                    max_context_chars=max_context_chars,
                )
                doc_ids = [str(h.get("doc_id", "")) for h in hits if h.get("doc_id")]
            else:
                messages = [
                    {"role": "system", "content": BASE_SYSTEM_PROMPT},
                    {"role": "user", "content": item["question"]},
                ]

            resp = _generate_greedy(active_model, tokenizer, messages, max_new_tokens=max_new_tokens)
            dt_ms = (time.perf_counter() - t0) * 1000.0
            cached_outputs[mode_name][item["id"]] = (resp, doc_ids, dt_ms)
            if idx % 10 == 0 or idx == len(items):
                print(
                    f"[evaluate_models] mode={mode_name} progress={idx}/{len(items)} "
                    f"last_latency_ms={dt_ms:.1f}",
                    flush=True,
                )

    for m in base_modes:
        _run_mode_pass(model, m)

    if sft_modes:
        from peft import PeftModel

        assert adapter_dir is not None
        sft_model = PeftModel.from_pretrained(model, adapter_dir, is_trainable=False)
        sft_model.eval()
        for m in sft_modes:
            _run_mode_pass(sft_model, m)

    # Assemble deterministic report via shared evaluation & rendering path.
    out_path = Path(out_dir)
    out_path.mkdir(parents=True, exist_ok=True)

    per_mode_results: Dict[str, List[Dict[str, Any]]] = {m: [] for m in requested_modes}
    per_mode_latencies: Dict[str, List[float]] = {m: [] for m in requested_modes}
    per_item_records: List[Dict[str, Any]] = []

    for item in items:
        row: Dict[str, Any] = {
            "id": item["id"],
            "category": item["category"],
            "language": item["language"],
            "is_anti_hallucination": bool(item.get("is_anti_hallucination", False)),
            "question": item["question"],
            "modes": {},
        }
        for m in requested_modes:
            resp, doc_ids, lat_ms = cached_outputs[m][item["id"]]
            graded = grade_response(item, resp)
            per_mode_results[m].append(graded)
            per_mode_latencies[m].append(lat_ms)
            excerpt = scrub_private_text(resp.strip())
            if len(excerpt) > 260:
                excerpt = excerpt[:257] + "..."
            row["modes"][m] = {
                "score": graded["score"],
                "passed": graded["passed"],
                "required_hit_rate": graded["required_hit_rate"],
                "forbidden_triggered": graded["forbidden_triggered"],
                "tool_json_valid": graded["tool_json_valid"],
                "latency_ms": round(lat_ms, 2),
                "retrieved_doc_ids": doc_ids,
                "response_excerpt": excerpt,
            }
        per_item_records.append(row)

    summary: Dict[str, Dict[str, Any]] = {}
    for m in requested_modes:
        agg = aggregate_results(per_mode_results[m])
        lats = per_mode_latencies[m]
        agg["avg_latency_ms"] = round(sum(lats) / len(lats), 2) if lats else 0.0
        agg["total_elapsed_sec"] = round(sum(lats) / 1000.0, 2)
        summary[m] = agg

    delta_vs_base: Dict[str, Dict[str, float]] = {}
    if "base" in summary:
        base_s = summary["base"]
        for m in requested_modes:
            if m == "base":
                continue
            cur = summary[m]
            delta_vs_base[m] = {
                "mean_score_delta": round(cur["mean_score"] - base_s["mean_score"], 4),
                "pass_rate_delta": round(cur["pass_rate"] - base_s["pass_rate"], 4),
                "anti_hallucination_delta": round(
                    cur["anti_hallucination_pass_rate"] - base_s["anti_hallucination_pass_rate"], 4
                ),
                "tool_json_valid_delta": round(
                    cur["tool_json_valid_rate"] - base_s["tool_json_valid_rate"], 4
                ),
            }

    gpu_name = torch.cuda.get_device_name(0) if has_cuda else "cpu"
    report: Dict[str, Any] = {
        "schema_version": "1.0",
        "metadata": {
            "base_model": sanitize_path_label(base_model_path),
            "adapter": sanitize_path_label(adapter_dir) if needs_sft else None,
            "embedding_model": sanitize_path_label(embedding_model) if needs_rag else None,
            "load_in_4bit": bool(has_cuda and load_in_4bit),
            "seed": int(seed),
            "max_new_tokens": int(max_new_tokens),
            "top_k": int(top_k),
            "modes": requested_modes,
            "num_items": len(items),
            "gpu_name": gpu_name,
            "evaluated_at_utc": datetime.datetime.now(datetime.timezone.utc).strftime(
                "%Y-%m-%dT%H:%M:%SZ"
            ),
        },
        "summary": summary,
        "delta_vs_base": delta_vs_base,
        "items": per_item_records,
    }

    json_text = scrub_private_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n")
    md_text = _render_markdown_report(report)
    tex_text = _render_latex_report(report)

    (out_path / "crowdos_bench_report.json").write_text(json_text, encoding="utf-8", newline="\n")
    (out_path / "crowdos_bench_report.md").write_text(md_text, encoding="utf-8", newline="\n")
    (out_path / "crowdos_bench_report.tex").write_text(tex_text, encoding="utf-8", newline="\n")
    return json.loads(json_text)


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Evaluate Base, Base+RAG, SFT, and SFT+RAG models on CrowdOS-Bench."
    )
    parser.add_argument("--base-model", type=str, required=True, help="Base model path or HF repo id.")
    parser.add_argument("--adapter-dir", type=str, default=None, help="Trained QLoRA adapter directory.")
    parser.add_argument("--index-dir", type=str, default=None, help="Hybrid RAG index directory.")
    parser.add_argument("--embedding-model", type=str, default=None, help="Embedding model path or repo id.")
    parser.add_argument("--out-dir", type=str, required=True, help="Output directory for JSON/MD/TEX reports.")
    parser.add_argument(
        "--modes",
        type=str,
        default="base,base_rag,sft,sft_rag",
        help="Comma-separated evaluation modes from: base,base_rag,sft,sft_rag",
    )
    parser.add_argument("--max-items", type=int, default=60, help="Maximum CrowdOS-Bench items to evaluate.")
    parser.add_argument("--max-new-tokens", type=int, default=384, help="Max generated tokens per item.")
    parser.add_argument("--top-k", type=int, default=5, help="Hybrid RAG top-k retrieved chunks.")
    parser.add_argument("--max-context-chars", type=int, default=4200, help="Max RAG context characters.")
    parser.add_argument("--retriever-device", type=str, default="cpu", help="Device for query embedding model.")
    parser.add_argument("--load-in-4bit", action="store_true", help="Load base model in 4-bit NF4 quantization.")
    parser.add_argument("--seed", type=int, default=42, help="Deterministic evaluation seed.")
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = build_arg_parser()
    args = parser.parse_args(argv)
    modes = [m.strip() for m in args.modes.split(",") if m.strip()]

    report = run_evaluation(
        base_model_path=args.base_model,
        out_dir=args.out_dir,
        adapter_dir=args.adapter_dir,
        index_dir=args.index_dir,
        embedding_model=args.embedding_model,
        modes=modes,
        max_items=args.max_items,
        load_in_4bit=args.load_in_4bit,
        max_new_tokens=args.max_new_tokens,
        top_k=args.top_k,
        max_context_chars=args.max_context_chars,
        retriever_device=args.retriever_device,
        seed=args.seed,
    )
    print(json.dumps(report["summary"], ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
