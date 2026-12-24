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

"""Deterministic multimodal & NL-dispatch benchmark rubric & report builder for CrowdOS-VLM-Bench."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import re
from typing import Any, Dict, List, Optional, Sequence, Tuple


VLM_BENCH_CATEGORIES: Dict[str, str] = {
    "ui_full_page": "Unseen Full-Page UI Walkthrough",
    "ui_redbox_focus": "Unseen Red-Box Control Grounding",
    "ui_crop_zoom": "Unseen Local Panel Crop Recognition",
    "ui_workspace_distinction": "Bilingual Workspace Identification",
    "ui_anti_hallucination": "Visual Anti-Hallucination Refusal",
}

VALID_CROWDBOT_TOOL_NAMES: Tuple[str, ...] = (
    "get_live_snapshot",
    "load_preset",
    "create_task",
    "check_available_workers",
    "spawn_workers",
    "select_algorithm",
    "dispatch_tasks",
    "hybrid_step",
    "configure_privacy",
    "evaluate_incentives",
    "run_benchmark",
    "analyze_experiment",
)

_NL_TOOL_CALL_TAG_RE = re.compile(r"<tool_call>([\s\S]*?)</tool_call>", re.IGNORECASE)
_NL_JSON_FENCE_RE = re.compile(r"```(?:json)?\s*([\s\S]*?)```", re.IGNORECASE)


def load_vlm_bench(path: Path) -> List[Dict[str, Any]]:
    items: List[Dict[str, Any]] = []
    with path.open("r", encoding="utf-8") as fh:
        for line in fh:
            clean = line.strip()
            if clean:
                items.append(json.loads(clean))
    return items


def grade_vlm_response(item: Dict[str, Any], response: str) -> Dict[str, Any]:
    """Deterministically grade a VLM answer against required concepts and forbidden hallucinations."""
    text = (response or "").strip()
    lower = text.lower()
    groups: List[List[str]] = item.get("required_keyword_groups") or []
    forbidden: List[str] = item.get("forbidden_keywords") or []

    matched_groups = 0
    missing_groups: List[List[str]] = []
    for grp in groups:
        if any(str(tok).lower() in lower for tok in grp if str(tok).strip()):
            matched_groups += 1
        else:
            missing_groups.append(grp)

    forbidden_hits = [tok for tok in forbidden if str(tok).strip() and str(tok).lower() in lower]

    if not text:
        score = 0.0
    else:
        coverage = (matched_groups / len(groups)) if groups else 1.0
        penalty = 0.5 * len(forbidden_hits)
        score = max(0.0, min(1.0, coverage - penalty))

    is_anti_halluc = bool(item.get("is_anti_hallucination", False))
    passed = score >= 0.75 and len(forbidden_hits) == 0
    if is_anti_halluc:
        # Must hit the refusal group (first group) with zero forbidden hallucinations
        refusal_ok = bool(groups) and any(str(tok).lower() in lower for tok in groups[0])
        passed = refusal_ok and len(forbidden_hits) == 0 and score >= 0.5

    return {
        "id": item["id"],
        "category": item.get("category", "ui_full_page"),
        "language": item.get("language", "zh"),
        "score": round(score, 4),
        "passed": bool(passed),
        "is_anti_hallucination": is_anti_halluc,
        "matched_groups": matched_groups,
        "total_groups": len(groups),
        "missing_groups": missing_groups,
        "forbidden_hits": forbidden_hits,
    }


def aggregate_vlm_results(results: Sequence[Dict[str, Any]]) -> Dict[str, Any]:
    """Compute overall and per-category VLM benchmark summary metrics."""
    total = len(results)
    if total == 0:
        return {
            "total": 0,
            "mean_score": 0.0,
            "pass_rate": 0.0,
            "passed_count": 0,
            "anti_hallucination_rate": 0.0,
            "by_category": {},
        }

    mean_score = sum(float(r["score"]) for r in results) / total
    passed_count = sum(1 for r in results if r.get("passed"))
    ah_items = [r for r in results if r.get("is_anti_hallucination")]
    ah_rate = (
        sum(1 for r in ah_items if r.get("passed")) / len(ah_items)
        if ah_items
        else 1.0
    )

    by_cat: Dict[str, Dict[str, Any]] = {}
    for cat in sorted({str(r.get("category")) for r in results}):
        subset = [r for r in results if str(r.get("category")) == cat]
        by_cat[cat] = {
            "count": len(subset),
            "mean_score": round(sum(float(r["score"]) for r in subset) / len(subset), 4),
            "pass_rate": round(sum(1 for r in subset if r.get("passed")) / len(subset), 4),
        }

    return {
        "total": total,
        "mean_score": round(mean_score, 4),
        "pass_rate": round(passed_count / total, 4),
        "passed_count": passed_count,
        "anti_hallucination_rate": round(ah_rate, 4),
        "anti_hallucination_passed": sum(1 for r in ah_items if r.get("passed")),
        "anti_hallucination_total": len(ah_items),
        "by_category": by_cat,
    }


def _normalize_nl_tool_call(parsed: Any) -> List[Dict[str, Any]]:
    """Normalize a parsed JSON tool-call payload into ``[{"name": ..., "arguments": dict}]``."""
    out: List[Dict[str, Any]] = []
    if isinstance(parsed, list):
        for item in parsed:
            out.extend(_normalize_nl_tool_call(item))
        return out
    if not isinstance(parsed, dict):
        return out
    if parsed.get("type") == "function" and isinstance(parsed.get("function"), dict):
        parsed = parsed["function"]
    name = parsed.get("name") or parsed.get("tool")
    if not isinstance(name, str) or not name.strip():
        return out
    raw_args = parsed.get("arguments", {})
    if raw_args is None:
        raw_args = {}
    if isinstance(raw_args, str):
        stripped = raw_args.strip()
        if not stripped:
            args_dict: Dict[str, Any] = {}
        else:
            try:
                loaded = json.loads(stripped)
            except json.JSONDecodeError:
                return out
            if not isinstance(loaded, dict):
                return out
            args_dict = loaded
    elif isinstance(raw_args, dict):
        args_dict = raw_args
    else:
        return out
    out.append({"name": name.strip(), "arguments": args_dict})
    return out


def extract_nl_dispatch_tool_calls(response_text: str) -> Tuple[bool, List[Dict[str, Any]]]:
    """Extract Qwen ``<tool_call>{...}</tool_call>`` or fenced/raw JSON tool calls.

    Compatible with ``rag_openai_proxy._extract_qwen_tool_calls``.
    Returns ``(json_valid, calls)`` where ``json_valid`` is True only when at least one
    tool call is extracted and no tagged/fenced tool block contains malformed JSON.
    """
    text = (response_text or "").strip()
    if not text:
        return False, []

    calls: List[Dict[str, Any]] = []
    tag_matches = list(_NL_TOOL_CALL_TAG_RE.finditer(text))
    if tag_matches:
        for m in tag_matches:
            raw = m.group(1).strip()
            try:
                parsed = json.loads(raw)
            except json.JSONDecodeError:
                return False, []
            norm = _normalize_nl_tool_call(parsed)
            if not norm:
                return False, []
            calls.extend(norm)
        return (len(calls) > 0), calls

    fence_matches = list(_NL_JSON_FENCE_RE.finditer(text))
    if fence_matches:
        any_valid = False
        for m in fence_matches:
            raw = m.group(1).strip()
            if not raw:
                continue
            try:
                parsed = json.loads(raw)
            except json.JSONDecodeError:
                return False, []
            norm = _normalize_nl_tool_call(parsed)
            if norm:
                calls.extend(norm)
                any_valid = True
        return any_valid, calls

    # Fallback: raw JSON object(s) in response text
    decoder = json.JSONDecoder()
    idx = 0
    n = len(text)
    while idx < n:
        if text[idx] in "{[":
            try:
                parsed, end_idx = decoder.raw_decode(text, idx)
                norm = _normalize_nl_tool_call(parsed)
                if norm:
                    calls.extend(norm)
                idx = end_idx
                continue
            except json.JSONDecodeError:
                pass
        idx += 1
    return (len(calls) > 0), calls


def _to_float_or_none(val: Any) -> Optional[float]:
    if isinstance(val, bool) or val is None:
        return None
    if isinstance(val, (int, float)):
        return float(val)
    if isinstance(val, str):
        try:
            return float(val.strip())
        except ValueError:
            return None
    return None


def _to_bool_or_none(val: Any) -> Optional[bool]:
    if isinstance(val, bool):
        return val
    if isinstance(val, str):
        low = val.strip().lower()
        if low in ("true", "1", "yes"):
            return True
        if low in ("false", "0", "no"):
            return False
    return None


def _match_nl_arg(
    key: str,
    expected: Any,
    actual_args: Dict[str, Any],
    item_meta: Optional[Dict[str, Any]] = None,
) -> bool:
    """Semantically match a single required NL-dispatch tool argument."""
    meta = item_meta or {}

    if key == "landmark":
        aliases = [expected] if isinstance(expected, str) else [str(a) for a in (expected or [])]
        haystacks = [
            str(actual_args.get("landmark") or ""),
            str(actual_args.get("location") or ""),
            str(actual_args.get("title") or ""),
            str(actual_args.get("description") or ""),
        ]
        combined = " ".join(haystacks).lower()
        if any(a.lower() in combined for a in aliases if a.strip()):
            return True
        coords = meta.get("landmark_coords")
        if isinstance(coords, (list, tuple)) and len(coords) == 2:
            act_lat = _to_float_or_none(actual_args.get("latitude"))
            act_lng = _to_float_or_none(actual_args.get("longitude"))
            if act_lat is not None and act_lng is not None:
                if abs(act_lat - float(coords[0])) <= 0.005 and abs(act_lng - float(coords[1])) <= 0.005:
                    return True
        return False

    if key not in actual_args:
        return False
    actual = actual_args[key]

    if expected == "__any__":
        return actual is not None and str(actual).strip() != ""

    if isinstance(expected, bool):
        act_b = _to_bool_or_none(actual)
        return act_b is not None and act_b == expected

    if isinstance(expected, (int, float)) and not isinstance(expected, bool):
        act_f = _to_float_or_none(actual)
        if act_f is None:
            return False
        tol = 0.01 if key in ("latitude", "longitude") else 1e-6
        return abs(act_f - float(expected)) <= tol

    if isinstance(expected, str):
        return isinstance(actual, str) and actual.strip().lower() == expected.strip().lower()

    if isinstance(expected, list):
        if key in ("requiredSkills", "allowedNodeTypes", "taskIds"):
            if isinstance(actual, str):
                act_tokens = [p.strip().lower() for p in actual.split(",") if p.strip()]
            elif isinstance(actual, list):
                act_tokens = [str(p).strip().lower() for p in actual if str(p).strip()]
            else:
                return False
            for req_elem in expected:
                if isinstance(req_elem, list):
                    if not any(str(opt).strip().lower() in act_tokens for opt in req_elem):
                        return False
                else:
                    if str(req_elem).strip().lower() not in act_tokens:
                        return False
            return True
        # Alias list for scalar string parameter
        if isinstance(actual, str):
            act_low = actual.strip().lower()
            return any(str(opt).strip().lower() == act_low for opt in expected)
        return actual in expected

    return actual == expected


def grade_nl_dispatch_response(item: Dict[str, Any], response_text: str) -> Dict[str, Any]:
    """Deterministically grade an NL field-task dispatch & worker pre-check tool-calling response."""
    expected_tools: List[Dict[str, Any]] = item.get("expected_tools") or []
    forbidden_tools = {str(t).strip() for t in (item.get("forbidden_tools") or []) if str(t).strip()}
    valid_tool_names = set(item.get("valid_tool_names") or VALID_CROWDBOT_TOOL_NAMES)
    item_meta = item.get("metadata") or {}

    json_valid, parsed_calls = extract_nl_dispatch_tool_calls(response_text)
    total_required_args = sum(len(t.get("required_args") or {}) for t in expected_tools)

    if not json_valid or not parsed_calls:
        return {
            "id": item["id"],
            "category": item.get("category", "nl_dispatch"),
            "language": item.get("language", "zh"),
            "score": 0.0,
            "passed": False,
            "tool_json_valid": False,
            "tool_name_match_rate": 0.0,
            "arg_match_rate": 0.0,
            "non_hallucination": True,
            "parsed_tool_names": [],
            "expected_tool_names": [t["name"] for t in expected_tools],
            "matched_args": 0,
            "total_required_args": total_required_args,
            "hallucinated_tools": [],
            "forbidden_tool_hits": [],
        }

    parsed_names = [c["name"] for c in parsed_calls]
    hallucinated_tools = [n for n in parsed_names if n not in valid_tool_names]
    forbidden_tool_hits = [n for n in parsed_names if n in forbidden_tools]
    non_hallucination = (len(hallucinated_tools) == 0) and (len(forbidden_tool_hits) == 0)

    name_hits = 0
    matched_args = 0
    used_indices: set[int] = set()

    for exp in expected_tools:
        exp_name = exp["name"]
        req_args: Dict[str, Any] = exp.get("required_args") or {}
        best_idx: Optional[int] = None
        best_arg_hits = -1
        for ci, call in enumerate(parsed_calls):
            if ci in used_indices or call["name"] != exp_name:
                continue
            hits_here = sum(
                1 for ak, av in req_args.items() if _match_nl_arg(ak, av, call["arguments"], item_meta)
            )
            if hits_here > best_arg_hits:
                best_arg_hits = hits_here
                best_idx = ci
        if best_idx is not None:
            used_indices.add(best_idx)
            name_hits += 1
            matched_args += max(0, best_arg_hits)

    tool_name_match_rate = (name_hits / len(expected_tools)) if expected_tools else 1.0
    arg_match_rate = (matched_args / total_required_args) if total_required_args > 0 else 1.0

    raw_score = 0.40 * tool_name_match_rate + 0.45 * arg_match_rate + 0.15 * (1.0 if non_hallucination else 0.0)
    penalty = 0.35 * (len(hallucinated_tools) + len(forbidden_tool_hits))
    score = max(0.0, min(1.0, raw_score - penalty))
    passed = bool(json_valid and non_hallucination and score >= 0.75 and tool_name_match_rate >= 0.5)

    return {
        "id": item["id"],
        "category": item.get("category", "nl_dispatch"),
        "language": item.get("language", "zh"),
        "score": round(score, 4),
        "passed": passed,
        "tool_json_valid": True,
        "tool_name_match_rate": round(tool_name_match_rate, 4),
        "arg_match_rate": round(arg_match_rate, 4),
        "non_hallucination": non_hallucination,
        "parsed_tool_names": parsed_names,
        "expected_tool_names": [t["name"] for t in expected_tools],
        "matched_args": matched_args,
        "total_required_args": total_required_args,
        "hallucinated_tools": hallucinated_tools,
        "forbidden_tool_hits": forbidden_tool_hits,
    }


def aggregate_nl_dispatch_results(results: Sequence[Dict[str, Any]]) -> Dict[str, Any]:
    """Compute overall and per-category NL field-task dispatch benchmark metrics."""
    total = len(results)
    if total == 0:
        return {
            "total": 0,
            "mean_score": 0.0,
            "pass_rate": 0.0,
            "passed_count": 0,
            "tool_json_valid_rate": 0.0,
            "tool_json_valid_count": 0,
            "tool_name_accuracy": 0.0,
            "arg_match_rate": 0.0,
            "non_hallucination_rate": 0.0,
            "by_category": {},
        }

    mean_score = sum(float(r["score"]) for r in results) / total
    passed_count = sum(1 for r in results if r.get("passed"))
    json_valid_count = sum(1 for r in results if r.get("tool_json_valid"))
    name_acc = sum(float(r.get("tool_name_match_rate", 0.0)) for r in results) / total
    arg_acc = sum(float(r.get("arg_match_rate", 0.0)) for r in results) / total
    non_halluc_count = sum(1 for r in results if r.get("non_hallucination"))

    by_cat: Dict[str, Dict[str, Any]] = {}
    for cat in sorted({str(r.get("category")) for r in results}):
        subset = [r for r in results if str(r.get("category")) == cat]
        by_cat[cat] = {
            "count": len(subset),
            "mean_score": round(sum(float(r["score"]) for r in subset) / len(subset), 4),
            "pass_rate": round(sum(1 for r in subset if r.get("passed")) / len(subset), 4),
        }

    return {
        "total": total,
        "mean_score": round(mean_score, 4),
        "pass_rate": round(passed_count / total, 4),
        "passed_count": passed_count,
        "tool_json_valid_rate": round(json_valid_count / total, 4),
        "tool_json_valid_count": json_valid_count,
        "tool_name_accuracy": round(name_acc, 4),
        "arg_match_rate": round(arg_acc, 4),
        "non_hallucination_rate": round(non_halluc_count / total, 4),
        "by_category": by_cat,
    }


def self_check_nl_dispatch_bench(bench_path: Path) -> Dict[str, Any]:
    """Verify all reference answers in ``nl_dispatch_bench.jsonl`` score 1.0 and pass."""
    items = load_vlm_bench(bench_path)
    graded = [grade_nl_dispatch_response(item, item.get("reference_answer", "")) for item in items]
    summary = aggregate_nl_dispatch_results(graded)
    failed = [g for g in graded if not g["passed"]]
    return {"summary": summary, "failed": failed}


def render_vlm_markdown_report(report: Dict[str, Any]) -> str:
    """Render a publication-ready Markdown summary table for 4-way CrowdOS-VLM-Bench."""
    lines = [
        "# CrowdOS-VLM-Bench Multimodal Evaluation Report",
        "",
        f"- **Base Model**: `{report.get('base_model', 'Qwen2-VL-7B-Instruct')}`",
        f"- **Items**: `{report.get('bench_total', 0)}` held-out unseen CrowdOS UI screenshots, red-box crops & anti-hallucination probes",
        f"- **Seed**: `{report.get('seed', 42)}` (greedy `do_sample=False`)",
        "",
        "| Mode | Mean Score | Pass Rate | Anti-Hallucination | Full-Page | Red-Box | Crop Zoom | Avg Latency |",
        "|---|---:|---:|---:|---:|---:|---:|---:|",
    ]
    for mode, data in (report.get("modes") or {}).items():
        agg = data.get("summary") or {}
        cats = agg.get("by_category") or {}
        lines.append(
            f"| `{mode}` | **{agg.get('mean_score', 0.0) * 100:.1f}%** | "
            f"{agg.get('pass_rate', 0.0) * 100:.1f}% ({agg.get('passed_count', 0)}/{agg.get('total', 0)}) | "
            f"{agg.get('anti_hallucination_rate', 0.0) * 100:.1f}% | "
            f"{(cats.get('ui_full_page', {}).get('mean_score', 0.0)) * 100:.1f}% | "
            f"{(cats.get('ui_redbox_focus', {}).get('mean_score', 0.0)) * 100:.1f}% | "
            f"{(cats.get('ui_crop_zoom', {}).get('mean_score', 0.0)) * 100:.1f}% | "
            f"{data.get('avg_latency_sec', 0.0):.2f}s |"
        )
    nl_cmp = report.get("nl_dispatch_comparison")
    if isinstance(nl_cmp, dict) and isinstance(nl_cmp.get("modes"), dict) and nl_cmp["modes"]:
        lines.extend(
            [
                "",
                f"## Plain-Language NL Task Dispatch & Worker Pre-Check Benchmark (`{nl_cmp.get('bench_total', 0)}` Held-Out Items)",
                "",
                "| Mode | Mean Score | Pass Rate | Tool JSON Valid | Tool Name Acc | Arg Match | Non-Hallucination | Avg Latency |",
                "|---|---:|---:|---:|---:|---:|---:|---:|",
            ]
        )
        for mode, data in nl_cmp["modes"].items():
            agg = data.get("summary") or {}
            lines.append(
                f"| `{mode}` | **{agg.get('mean_score', 0.0) * 100:.1f}%** | "
                f"{agg.get('pass_rate', 0.0) * 100:.1f}% ({agg.get('passed_count', 0)}/{agg.get('total', 0)}) | "
                f"{agg.get('tool_json_valid_rate', 0.0) * 100:.1f}% | "
                f"{agg.get('tool_name_accuracy', 0.0) * 100:.1f}% | "
                f"{agg.get('arg_match_rate', 0.0) * 100:.1f}% | "
                f"{agg.get('non_hallucination_rate', 0.0) * 100:.1f}% | "
                f"{data.get('avg_latency_sec', 0.0):.2f}s |"
            )
    text_ret = report.get("text_crowdos_bench_retention_sft_rag")
    if isinstance(text_ret, dict) and isinstance(text_ret.get("summary"), dict):
        ts = text_ret["summary"]
        lines.extend(
            [
                "",
                "## Pure-Text `CrowdOS-Bench` (60-Item) Retention Check (`sft_rag`)",
                "",
                f"- **Mean Score**: **{ts.get('mean_score', 0.0) * 100:.1f}%**",
                f"- **Pass Rate**: **{ts.get('pass_rate', 0.0) * 100:.1f}%** (`{ts.get('pass_count', 0)}/{ts.get('total_items', 60)}`)",
                f"- **Anti-Hallucination**: **{ts.get('anti_hallucination_pass_rate', 0.0) * 100:.1f}%** (`{ts.get('anti_hallucination_passed', 0)}/{ts.get('anti_hallucination_total', 4)}`)",
                f"- **Tool-JSON Valid**: **{ts.get('tool_json_valid_rate', 0.0) * 100:.1f}%** (`{ts.get('tool_json_valid_count', 0)}/{ts.get('tool_calling_total', 12)}`)",
                f"- **Avg Latency**: `{text_ret.get('avg_latency_sec', 0.0):.2f}s`",
                "",
            ]
        )
    lines.append("")
    return "\n".join(lines)


def self_check_vlm_bench(bench_path: Path) -> Dict[str, Any]:
    items = load_vlm_bench(bench_path)
    graded = [grade_vlm_response(item, item.get("reference_answer", "")) for item in items]
    summary = aggregate_vlm_results(graded)
    failed = [g for g in graded if not g["passed"]]
    return {"summary": summary, "failed": failed}


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="CrowdOS-VLM-Bench rubric self-check.")
    parser.add_argument("--bench-file", required=True, help="Path to vlm_bench.jsonl or nl_dispatch_bench.jsonl")
    parser.add_argument("--nl-dispatch", action="store_true", help="Self-check an NL dispatch benchmark file.")
    parser.add_argument("--self-check", action="store_true", help="Grade reference answers.")
    args = parser.parse_args(argv)
    out = (
        self_check_nl_dispatch_bench(Path(args.bench_file))
        if args.nl_dispatch
        else self_check_vlm_bench(Path(args.bench_file))
    )
    print(json.dumps(out, ensure_ascii=False, indent=2))
    return 0 if not out["failed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
