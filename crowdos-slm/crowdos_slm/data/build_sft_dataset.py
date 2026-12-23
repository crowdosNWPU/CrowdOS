"""Merge CrowdOS SFT QA with grounded MCS literature QA, decontaminate, and build unified RAG corpus.

Steps:
  1. Generate strictly grounded bilingual (CN + EN) MCS literature QA pairs solely from
     real fields in ``mcs_papers.jsonl`` (title, authors, venue/source, year, abstract,
     paper_id, URL) — never fabricating metrics, authors, venues, or results.
  2. Merge with ``crowdos_qa_sft.jsonl`` and deduplicate by normalized user prompt.
  3. Apply strict decontamination against an optional ``--bench-file`` (JSONL or JSON
     export of ``CrowdOS-Bench``), removing any candidate with exact normalized match,
     normalized substring overlap, or bilingual token Jaccard similarity > threshold
     (default 0.65).
  4. Deterministically shuffle with ``--seed`` and split 92% / 8% (stratified by category)
     into ``train.jsonl`` and ``val.jsonl``.
  5. Merge ``crowdos_docs_rag.jsonl`` + ``mcs_papers_rag.jsonl`` into unified
     ``rag_corpus.jsonl`` validating the frozen 7-key RAG schema, and write sanitized
     ``dataset_stats.json``.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import random
import re
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence, Set, Tuple

from crowdos_slm import RAG_SOURCE_TYPES, SYSTEM_PROMPT_EN, SYSTEM_PROMPT_ZH


# ---------------------------------------------------------------------------
# Normalization, Bilingual Tokenization & Decontamination
# ---------------------------------------------------------------------------

_ASCII_TOKEN_RE = re.compile(r"[a-z0-9_./:-]+")
_CJK_RUN_RE = re.compile(r"[\u4e00-\u9fff]+")


def normalize_for_dedup(text: str) -> str:
    """Normalize text for exact deduplication and containment checks."""
    lowered = (text or "").lower().strip()
    return re.sub(r"[\s\W_]+", "", lowered, flags=re.UNICODE)


def bilingual_token_set(text: str) -> Set[str]:
    """Extract lowercase ASCII/code tokens and CJK unigrams + bigrams for Jaccard overlap."""
    lowered = (text or "").lower()
    tokens: Set[str] = set(_ASCII_TOKEN_RE.findall(lowered))
    for run in _CJK_RUN_RE.findall(lowered):
        for ch in run:
            tokens.add(ch)
        for i in range(len(run) - 1):
            tokens.add(run[i : i + 2])
    return tokens


def jaccard_similarity(text_a: str, text_b: str) -> float:
    """Compute bilingual token-set Jaccard similarity in [0.0, 1.0]."""
    set_a = bilingual_token_set(text_a)
    set_b = bilingual_token_set(text_b)
    if not set_a or not set_b:
        return 0.0
    inter = len(set_a & set_b)
    union = len(set_a | set_b)
    return inter / union if union else 0.0


def _read_jsonl(path: Path) -> List[Dict[str, Any]]:
    rows: List[Dict[str, Any]] = []
    if not path or not path.exists():
        return rows
    with path.open("r", encoding="utf-8") as fh:
        for line in fh:
            clean = line.strip()
            if not clean:
                continue
            rows.append(json.loads(clean))
    return rows


def load_benchmark_prompts(bench_file: Optional[Path]) -> List[str]:
    """Load held-out benchmark prompt strings from a JSONL or JSON file."""
    if not bench_file or not Path(bench_file).exists():
        return []
    raw_text = Path(bench_file).read_text(encoding="utf-8").strip()
    if not raw_text:
        return []

    records: List[Dict[str, Any]] = []
    if raw_text.startswith("["):
        parsed = json.loads(raw_text)
        if isinstance(parsed, list):
            records = [r for r in parsed if isinstance(r, dict)]
    else:
        for line in raw_text.splitlines():
            clean = line.strip()
            if clean:
                obj = json.loads(clean)
                if isinstance(obj, dict):
                    records.append(obj)

    prompts: List[str] = []
    for rec in records:
        for key in ("prompt", "question", "query", "input", "user"):
            val = rec.get(key)
            if isinstance(val, str) and val.strip():
                prompts.append(val.strip())
                break
        else:
            msgs = rec.get("messages")
            if isinstance(msgs, list):
                for m in msgs:
                    if isinstance(m, dict) and m.get("role") == "user" and isinstance(m.get("content"), str):
                        prompts.append(m["content"].strip())
                        break
    return prompts


def _extract_user_text(example: Dict[str, Any]) -> str:
    for msg in example.get("messages", []):
        if msg.get("role") == "user":
            return str(msg.get("content", "")).strip()
    return str(example.get("prompt", "")).strip()


def decontaminate_examples(
    examples: Sequence[Dict[str, Any]],
    bench_prompts: Sequence[str],
    jaccard_threshold: float = 0.65,
) -> Tuple[List[Dict[str, Any]], int]:
    """Remove any SFT example overlapping held-out benchmark prompts."""
    if not bench_prompts:
        return list(examples), 0

    bench_norms = [normalize_for_dedup(p) for p in bench_prompts if p.strip()]
    bench_tokens = [bilingual_token_set(p) for p in bench_prompts if p.strip()]

    kept: List[Dict[str, Any]] = []
    removed = 0
    for ex in examples:
        user_txt = _extract_user_text(ex)
        u_norm = normalize_for_dedup(user_txt)
        u_toks = bilingual_token_set(user_txt)
        contaminated = False

        for b_norm, b_toks in zip(bench_norms, bench_tokens):
            if not b_norm:
                continue
            # 1. Exact normalized match
            if u_norm == b_norm:
                contaminated = True
                break
            # 2. Substring containment for non-trivial prompts
            shorter = min(len(u_norm), len(b_norm))
            if shorter >= 24 and (u_norm in b_norm or b_norm in u_norm):
                contaminated = True
                break
            # 3. Bilingual token Jaccard similarity > threshold
            if u_toks and b_toks:
                sim = len(u_toks & b_toks) / len(u_toks | b_toks)
                if sim > jaccard_threshold:
                    contaminated = True
                    break

        if contaminated:
            removed += 1
        else:
            kept.append(ex)

    return kept, removed


# ---------------------------------------------------------------------------
# Grounded MCS Literature QA Generator (Zero Fabrication)
# ---------------------------------------------------------------------------

def _stable_id(prefix: str, key: str) -> str:
    return f"{prefix}_{hashlib.sha1(key.encode('utf-8')).hexdigest()[:12]}"


def _chat_item(category: str, language: str, user: str, assistant: str, source: str) -> Dict[str, Any]:
    sys_prompt = SYSTEM_PROMPT_ZH if language == "zh" else SYSTEM_PROMPT_EN
    return {
        "id": _stable_id(f"mcs_{language}", user),
        "category": category,
        "language": language,
        "source": source,
        "messages": [
            {"role": "system", "content": sys_prompt},
            {"role": "user", "content": user.strip()},
            {"role": "assistant", "content": assistant.strip()},
        ],
    }


def _trim_abstract(abstract: str, max_chars: int = 900) -> str:
    clean = re.sub(r"\s+", " ", (abstract or "")).strip()
    if len(clean) <= max_chars:
        return clean
    clipped = clean[:max_chars]
    last_dot = max(clipped.rfind(". "), clipped.rfind("。"))
    if last_dot > max_chars // 2:
        return clipped[: last_dot + 1].strip()
    return clipped.rstrip() + "..."


def generate_paper_qa_pairs(
    papers: Sequence[Dict[str, Any]],
    max_paper_qa: int = 600,
) -> List[Dict[str, Any]]:
    """Generate bilingual ChatML QA pairs grounded strictly in real paper metadata & abstracts."""
    pairs: List[Dict[str, Any]] = []
    if not papers:
        return pairs

    # 1. Per-paper grounded summary & citation verification pairs
    for idx, paper in enumerate(papers):
        title = (paper.get("title") or "").strip()
        authors = (paper.get("authors") or "").strip()
        year = paper.get("year") or "n.d."
        venue = (paper.get("venue_or_source") or paper.get("source") or "").strip()
        abstract = _trim_abstract(paper.get("abstract") or "")
        paper_id = (paper.get("paper_id") or "").strip()
        url = (paper.get("url") or "").strip()
        topics = paper.get("topics") or []
        algo = (paper.get("crowdos_algorithm") or "").strip()
        if not title or not authors or not abstract:
            continue

        algo_en = f"\n- **CrowdOS 2.0 Implementation**: `{algo}` (verified `@PaperReference`)" if algo else ""
        algo_zh = f"\n- **CrowdOS 2.0 对应实现**：`{algo}`（已核验 `@PaperReference`）" if algo else ""
        topics_str = ", ".join(topics) if topics else "mobile_crowdsensing"

        # Alternate CN & EN for large live pools; emit BOTH for verified seeds & NWPU papers
        emit_both = bool(paper.get("verified_seed") or paper.get("is_nwpu_team"))
        if emit_both or idx % 2 == 0:
            pairs.append(
                _chat_item(
                    "mcs_literature",
                    "en",
                    f"Summarize the verified Mobile Crowdsensing paper \"{title}\" and provide its exact citation metadata.",
                    (
                        f"**Title**: {title}\n"
                        f"- **Authors**: {authors}\n"
                        f"- **Venue / Source**: {venue} ({year})\n"
                        f"- **Identifier / URL**: `{paper_id}` ({url})\n"
                        f"- **Topics**: {topics_str}{algo_en}\n\n"
                        f"**Grounded Summary (from verified record)**:\n{abstract}"
                    ),
                    paper_id,
                )
            )
        if emit_both or idx % 2 == 1:
            pairs.append(
                _chat_item(
                    "mcs_literature",
                    "zh",
                    f"请基于已核验文献信息，简要介绍群智感知论文《{title}》的核心内容与准确出处。",
                    (
                        f"**论文标题**：{title}\n"
                        f"- **作者**：{authors}\n"
                        f"- **期刊/会议或来源**：{venue}（{year}）\n"
                        f"- **核验标识 / 链接**：`{paper_id}`（{url}）\n"
                        f"- **研究主题**：{topics_str}{algo_zh}\n\n"
                        f"**核验摘要概述**：\n{abstract}"
                    ),
                    paper_id,
                )
            )

        if len(pairs) >= max_paper_qa - 30:
            break

    # 2. Topic-level & NWPU group grounded literature reading-list synthesis
    topic_labels = {
        "task_allocation": ("MCS task allocation", "移动群智感知任务分配"),
        "truth_discovery": ("MCS truth discovery and data quality estimation", "移动群智感知真值发现与数据质量评估"),
        "incentive_mechanism": ("MCS incentive mechanisms, Stackelberg games, and truthful auctions", "移动群智感知博弈激励、Stackelberg 机制与真实拍卖"),
        "location_privacy": ("MCS differential privacy and Geo-Indistinguishability", "移动群智感知差分隐私与地理不可区分性（Geo-DP）"),
        "heterogeneous_uav_vehicular": ("UAV, vehicular, and heterogeneous mobile crowdsensing", "无人机、车载与人-机-物异构移动群智感知"),
        "sparse_mcs": ("sparse mobile crowdsensing", "稀疏移动群智感知（Sparse MCS）"),
        "dag_scheduling": ("DAG task-graph scheduling in mobile crowdsourcing", "群智计算 DAG 依赖任务图调度"),
        "multi_skill": ("multi-skill collaborative team organization in MCS", "群智感知多技能协作团队组织"),
        "robustness": ("robust and reliability-aware task assignment in MCS", "面向履约不确定性的鲁棒任务分配"),
    }

    by_topic: Dict[str, List[Dict[str, Any]]] = {}
    for p in papers:
        for t in p.get("topics", []):
            by_topic.setdefault(t, []).append(p)

    for t_key, (label_en, label_zh) in topic_labels.items():
        group = by_topic.get(t_key, [])
        if not group:
            continue
        top_refs = group[:6]
        bullets_en = "\n".join(
            f"- **{p['title']}** — {p['authors']} (*{p.get('venue_or_source', '')} {p.get('year', '')}*, `{p['paper_id']}`)"
            for p in top_refs
        )
        bullets_zh = "\n".join(
            f"- **《{p['title']}》** — {p['authors']}（*{p.get('venue_or_source', '')} {p.get('year', '')}*，`{p['paper_id']}`）"
            for p in top_refs
        )
        pairs.append(
            _chat_item(
                "mcs_literature",
                "en",
                f"Recommend verified research papers on {label_en} from the CrowdOS MCS literature corpus.",
                f"Here are verified papers on **{label_en}** in the CrowdOS-SLM literature corpus (strictly grounded in real metadata, zero fabricated citations):\n\n{bullets_en}",
                f"topic:{t_key}",
            )
        )
        pairs.append(
            _chat_item(
                "mcs_literature",
                "zh",
                f"请推荐几篇已核验的关于「{label_zh}」的群智感知代表文献。",
                f"以下为 CrowdOS-SLM 文献库中关于**{label_zh}**的已核验论文（均来源于真实 `@PaperReference`、经典 DOI 或 arXiv 记录）：\n\n{bullets_zh}",
                f"topic:{t_key}",
            )
        )

    # 3. NWPU Prof. Zhiwen Yu / Bin Guo / Liang Wang group overview
    nwpu_papers = [p for p in papers if p.get("is_nwpu_team")]
    if nwpu_papers:
        top_nwpu = nwpu_papers[:8]
        nwpu_en = "\n".join(
            f"- **{p['title']}** — {p['authors']} (*{p.get('venue_or_source', '')} {p.get('year', '')}*, `{p['paper_id']}`)"
            for p in top_nwpu
        )
        nwpu_zh = "\n".join(
            f"- **《{p['title']}》** — {p['authors']}（*{p.get('venue_or_source', '')} {p.get('year', '')}*，`{p['paper_id']}`）"
            for p in top_nwpu
        )
        pairs.append(
            _chat_item(
                "mcs_literature",
                "en",
                "List verified Mobile Crowdsensing papers and platform works from the NWPU CrowdOS research group (Zhiwen Yu, Bin Guo, Liang Wang, Yan Liu, et al.).",
                f"Verified NWPU CrowdOS / MCS publications in the corpus:\n\n{nwpu_en}",
                "nwpu_group",
            )
        )
        pairs.append(
            _chat_item(
                "mcs_literature",
                "zh",
                "请列举西北工业大学（NWPU）CrowdOS 与群智感知团队（於志文、郭斌、王亮、刘琰等）的已核验代表论文与平台成果。",
                f"语料库中已核验的西工大 CrowdOS / 群智感知团队代表成果包括：\n\n{nwpu_zh}",
                "nwpu_group",
            )
        )

    return pairs[:max_paper_qa]


# ---------------------------------------------------------------------------
# Unified RAG Merger & Stratified Train/Val Splitter
# ---------------------------------------------------------------------------

def merge_rag_corpora(crowdos_rag_path: Path, mcs_rag_path: Path) -> List[Dict[str, Any]]:
    """Merge CrowdOS docs/code RAG and MCS paper RAG, validating frozen 7-key schema."""
    required_keys = ("doc_id", "source_type", "title", "section", "citation", "text", "metadata")
    merged: List[Dict[str, Any]] = []
    seen_ids: Set[str] = set()

    for path in (crowdos_rag_path, mcs_rag_path):
        for row in _read_jsonl(path):
            doc_id = str(row.get("doc_id") or "").strip()
            if not doc_id or doc_id in seen_ids:
                continue
            source_type = row.get("source_type")
            if source_type not in RAG_SOURCE_TYPES:
                raise ValueError(f"Invalid RAG source_type={source_type!r} in {path.name}")
            for k in required_keys:
                if k not in row:
                    raise ValueError(f"Missing required RAG key {k!r} for doc_id={doc_id}")
            seen_ids.add(doc_id)
            merged.append(
                {
                    "doc_id": doc_id,
                    "source_type": source_type,
                    "title": str(row["title"]),
                    "section": str(row["section"]),
                    "citation": str(row["citation"]),
                    "text": str(row["text"]),
                    "metadata": row["metadata"] if isinstance(row["metadata"], dict) else {},
                }
            )
    return merged


def stratified_train_val_split(
    examples: Sequence[Dict[str, Any]],
    val_ratio: float = 0.08,
    seed: int = 42,
) -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
    """Deterministically shuffle and split examples (~92%/8%) stratified by category."""
    rng = random.Random(seed)
    by_cat: Dict[str, List[Dict[str, Any]]] = {}
    for ex in examples:
        by_cat.setdefault(str(ex.get("category", "general")), []).append(ex)

    train_rows: List[Dict[str, Any]] = []
    val_rows: List[Dict[str, Any]] = []
    for cat in sorted(by_cat.keys()):
        bucket = list(by_cat[cat])
        rng.shuffle(bucket)
        if len(bucket) <= 1 or val_ratio <= 0.0:
            train_rows.extend(bucket)
            continue
        n_val = max(1, int(round(len(bucket) * val_ratio)))
        if n_val >= len(bucket):
            n_val = len(bucket) - 1
        val_rows.extend(bucket[:n_val])
        train_rows.extend(bucket[n_val:])

    rng.shuffle(train_rows)
    rng.shuffle(val_rows)
    return train_rows, val_rows


def build_dataset(
    crowdos_sft_path: Path,
    mcs_papers_path: Path,
    crowdos_rag_path: Path,
    mcs_rag_path: Path,
    out_dir: Path,
    bench_file: Optional[Path] = None,
    seed: int = 42,
    val_ratio: float = 0.08,
    jaccard_threshold: float = 0.65,
    max_paper_qa: int = 600,
) -> Dict[str, Any]:
    """Build decontaminated train/val ChatML SFT JSONL + unified rag_corpus.jsonl + stats."""
    out_dir = Path(out_dir).resolve()
    out_dir.mkdir(parents=True, exist_ok=True)

    crowdos_sft = _read_jsonl(Path(crowdos_sft_path))
    mcs_papers = _read_jsonl(Path(mcs_papers_path))
    paper_sft = generate_paper_qa_pairs(mcs_papers, max_paper_qa=max_paper_qa)

    # Merge & deduplicate by normalized user prompt
    combined: List[Dict[str, Any]] = []
    seen_norms: Set[str] = set()
    dup_removed = 0
    for ex in crowdos_sft + paper_sft:
        u_txt = _extract_user_text(ex)
        u_norm = normalize_for_dedup(u_txt)
        if not u_norm or u_norm in seen_norms:
            dup_removed += 1
            continue
        seen_norms.add(u_norm)
        combined.append(ex)

    # Strict decontamination against CrowdOS-Bench
    bench_prompts = load_benchmark_prompts(bench_file)
    clean_examples, decontam_removed = decontaminate_examples(
        combined, bench_prompts, jaccard_threshold=jaccard_threshold
    )

    train_rows, val_rows = stratified_train_val_split(clean_examples, val_ratio=val_ratio, seed=seed)
    rag_corpus = merge_rag_corpora(Path(crowdos_rag_path), Path(mcs_rag_path))

    train_path = out_dir / "train.jsonl"
    val_path = out_dir / "val.jsonl"
    rag_out_path = out_dir / "rag_corpus.jsonl"
    stats_path = out_dir / "dataset_stats.json"

    for path, rows in ((train_path, train_rows), (val_path, val_rows), (rag_out_path, rag_corpus)):
        with path.open("w", encoding="utf-8", newline="\n") as fh:
            for row in rows:
                fh.write(json.dumps(row, ensure_ascii=False) + "\n")

    cat_dist: Dict[str, int] = {}
    lang_dist: Dict[str, int] = {}
    for ex in clean_examples:
        cat_dist[ex.get("category", "general")] = cat_dist.get(ex.get("category", "general"), 0) + 1
        lang_dist[ex.get("language", "en")] = lang_dist.get(ex.get("language", "en"), 0) + 1

    rag_dist: Dict[str, int] = {}
    for doc in rag_corpus:
        st = doc["source_type"]
        rag_dist[st] = rag_dist.get(st, 0) + 1

    stats = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "seed": seed,
        "val_ratio": val_ratio,
        "jaccard_threshold": jaccard_threshold,
        "input_crowdos_sft": len(crowdos_sft),
        "input_mcs_papers": len(mcs_papers),
        "generated_paper_qa": len(paper_sft),
        "removed_duplicates": dup_removed,
        "bench_prompts_checked": len(bench_prompts),
        "removed_by_decontamination": decontam_removed,
        "total_clean_sft": len(clean_examples),
        "train_examples": len(train_rows),
        "val_examples": len(val_rows),
        "sft_by_category": dict(sorted(cat_dist.items())),
        "sft_by_language": dict(sorted(lang_dist.items())),
        "rag_corpus_total": len(rag_corpus),
        "rag_by_source_type": dict(sorted(rag_dist.items())),
        "outputs": {
            "train_file": train_path.name,
            "val_file": val_path.name,
            "rag_corpus_file": rag_out_path.name,
        },
    }
    stats_path.write_text(json.dumps(stats, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return stats


def build_arg_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Build decontaminated CrowdOS-SLM ChatML train/val datasets and unified RAG corpus."
    )
    parser.add_argument("--crowdos-sft", type=Path, required=True, help="Path to crowdos_qa_sft.jsonl.")
    parser.add_argument("--mcs-papers", type=Path, required=True, help="Path to mcs_papers.jsonl.")
    parser.add_argument("--crowdos-rag", type=Path, required=True, help="Path to crowdos_docs_rag.jsonl.")
    parser.add_argument("--mcs-rag", type=Path, required=True, help="Path to mcs_papers_rag.jsonl.")
    parser.add_argument("--out-dir", type=Path, required=True, help="Output directory for train/val/rag_corpus/stats.")
    parser.add_argument(
        "--bench-file",
        type=Path,
        default=None,
        help="Optional exported CrowdOS-Bench JSONL/JSON file for strict decontamination.",
    )
    parser.add_argument("--seed", type=int, default=42, help="Deterministic shuffle/split seed (default: 42).")
    parser.add_argument("--val-ratio", type=float, default=0.08, help="Validation split fraction (default: 0.08).")
    parser.add_argument(
        "--jaccard-threshold",
        type=float,
        default=0.65,
        help="Bilingual token Jaccard decontamination threshold (default: 0.65).",
    )
    parser.add_argument(
        "--max-paper-qa",
        type=int,
        default=600,
        help="Maximum grounded MCS literature QA pairs to generate (default: 600).",
    )
    return parser


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = build_arg_parser().parse_args(argv)
    stats = build_dataset(
        crowdos_sft_path=args.crowdos_sft,
        mcs_papers_path=args.mcs_papers,
        crowdos_rag_path=args.crowdos_rag,
        mcs_rag_path=args.mcs_rag,
        out_dir=args.out_dir,
        bench_file=args.bench_file,
        seed=args.seed,
        val_ratio=args.val_ratio,
        jaccard_threshold=args.jaccard_threshold,
        max_paper_qa=args.max_paper_qa,
    )
    print(json.dumps(stats, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
