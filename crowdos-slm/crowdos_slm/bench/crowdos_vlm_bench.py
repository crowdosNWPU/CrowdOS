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

"""Deterministic multimodal benchmark rubric & report builder for CrowdOS-VLM-Bench."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence


VLM_BENCH_CATEGORIES: Dict[str, str] = {
    "ui_full_page": "Unseen Full-Page UI Walkthrough",
    "ui_redbox_focus": "Unseen Red-Box Control Grounding",
    "ui_crop_zoom": "Unseen Local Panel Crop Recognition",
    "ui_workspace_distinction": "Bilingual Workspace Identification",
    "ui_anti_hallucination": "Visual Anti-Hallucination Refusal",
}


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
    text_ret = report.get("text_crowdos_bench_retention_sft_rag")
    if isinstance(text_ret, dict) and isinstance(text_ret.get("summary"), dict):
        ts = text_ret["summary"]
        lines.extend(
            [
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
    parser.add_argument("--bench-file", required=True, help="Path to vlm_bench.jsonl")
    parser.add_argument("--self-check", action="store_true", help="Grade reference answers.")
    args = parser.parse_args(argv)
    out = self_check_vlm_bench(Path(args.bench_file))
    print(json.dumps(out, ensure_ascii=False, indent=2))
    return 0 if not out["failed"] else 1


if __name__ == "__main__":
    raise SystemExit(main())
