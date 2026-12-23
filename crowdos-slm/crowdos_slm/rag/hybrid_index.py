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

"""Hybrid dense (bge-m3) + bilingual BM25 index builder for CrowdOS-SLM.

Reads the frozen ``rag_corpus.jsonl`` schema:
    {"doc_id": str, "source_type": "crowdos_docs"|"crowdos_code"|"mcs_papers",
     "title": str, "section": str, "citation": str, "text": str, "metadata": dict}

Produces portable artifacts inside ``output_dir``:
    - ``documents.jsonl``
    - ``bm25_tokens.json``
    - ``embeddings.npy`` (float32 L2-normalized matrix, omitted when ``skip_dense=True``)
    - ``index_meta.json``
"""

from __future__ import annotations

import argparse
from collections import Counter
from datetime import datetime, timezone
import json
import logging
import os
from pathlib import Path
import re
from typing import Any, Dict, List, Optional, Sequence, Union

import numpy as np

logger = logging.getLogger(__name__)

DEFAULT_EMBEDDING_MODEL = "BAAI/bge-m3"
ENV_EMBEDDING_MODEL = "CROWDOS_SLM_EMBEDDING_MODEL"
ENV_INDEX_DIR = "CROWDOS_SLM_INDEX_DIR"

# Case-preserving ASCII/code tokens (CLI flags, paths, camelCase, dotted keys)
_ASCII_TOKEN_RE = re.compile(r"[A-Za-z0-9_./:-]+")
# Contiguous CJK ideograph runs for jieba-free unigram + bigram indexing
_CJK_RUN_RE = re.compile(r"[\u3400-\u4dbf\u4e00-\u9fff\uf900-\ufaff]+")
# Sub-token splitters for camelCase identifiers and punctuation-delimited flags/paths
_DELIM_SPLIT_RE = re.compile(r"[_./:-]+")
_CAMEL_PART_RE = re.compile(r"[A-Z]+(?=[A-Z][a-z])|[A-Z]?[a-z]+|[0-9]+|[A-Z]+")
_HAS_ALNUM_RE = re.compile(r"[A-Za-z0-9]")


def tokenize_bilingual(text: str) -> List[str]:
    """Tokenize mixed Chinese/English technical text for BM25 without jieba.

    - Extracts lowercase English/code tokens matching ``[a-z0-9_./:-]+``,
      preserving full CLI flags (e.g. ``--storage-type``), API routes
      (e.g. ``/api/v1/privacy/config``), and camelCase identifiers
      (e.g. ``heterocollab``), while also emitting camelCase / delimiter
      sub-tokens to improve partial lexical recall.
    - Extracts CJK unigrams and bigrams from every contiguous CJK span so
      Chinese queries achieve strong recall without external segmenters.
    """
    if not text:
        return []

    tokens: List[str] = []

    for match in _ASCII_TOKEN_RE.finditer(text):
        raw = match.group(0).rstrip(".:")
        if not raw or not _HAS_ALNUM_RE.search(raw):
            continue

        lowered = raw.lower()
        tokens.append(lowered)

        # Emit distinct sub-tokens for compound flags, API routes, and camelCase
        sub_seen = {lowered}
        for segment in _DELIM_SPLIT_RE.split(raw):
            if not segment:
                continue
            seg_lower = segment.lower()
            if seg_lower not in sub_seen:
                tokens.append(seg_lower)
                sub_seen.add(seg_lower)
            for camel_part in _CAMEL_PART_RE.findall(segment):
                part_lower = camel_part.lower()
                if part_lower and part_lower not in sub_seen:
                    tokens.append(part_lower)
                    sub_seen.add(part_lower)

    for match in _CJK_RUN_RE.finditer(text):
        run = match.group(0)
        # CJK unigrams
        tokens.extend(run)
        # CJK bigrams
        if len(run) >= 2:
            tokens.extend(run[i : i + 2] for i in range(len(run) - 1))

    return tokens


def resolve_device(device: Optional[str] = "auto") -> str:
    """Resolve ``auto`` to ``cuda`` when a CUDA device is available, else ``cpu``."""
    requested = (device or "auto").strip()
    if requested.lower() != "auto":
        return requested
    try:
        import torch

        return "cuda" if torch.cuda.is_available() else "cpu"
    except Exception:
        return "cpu"


def sanitize_model_identifier(model_name_or_path: str) -> str:
    """Return a clean, non-private model label suitable for metadata JSON."""
    raw = (model_name_or_path or DEFAULT_EMBEDDING_MODEL).strip()
    if not raw:
        return DEFAULT_EMBEDDING_MODEL
    path = Path(raw)
    if path.is_absolute() or path.exists() or "\\" in raw:
        return path.name or DEFAULT_EMBEDDING_MODEL
    return raw


def load_sentence_transformer(
    embedding_model: str,
    device: str = "auto",
) -> Any:
    """Load a ``SentenceTransformer`` encoder with offline local-path auto-detection."""
    from sentence_transformers import SentenceTransformer

    resolved_device = resolve_device(device)
    is_local = Path(embedding_model).exists()
    logger.info(
        "Loading SentenceTransformer model=%s device=%s local_files_only=%s",
        sanitize_model_identifier(embedding_model),
        resolved_device,
        is_local,
    )
    try:
        return SentenceTransformer(
            embedding_model,
            device=resolved_device,
            local_files_only=is_local,
        )
    except TypeError:
        return SentenceTransformer(embedding_model, device=resolved_device)


def normalize_corpus_record(record: Dict[str, Any], index: int) -> Dict[str, Any]:
    """Normalize a single ``rag_corpus.jsonl`` record to the frozen schema."""
    metadata = record.get("metadata")
    if not isinstance(metadata, dict):
        metadata = {}

    doc_id = str(record.get("doc_id") or f"doc_{index}").strip()
    source_type = str(record.get("source_type") or "crowdos_docs").strip()
    title = str(record.get("title") or "").strip()
    section = str(record.get("section") or "").strip()
    citation = str(record.get("citation") or "").strip()
    text = str(record.get("text") or "").strip()

    return {
        "doc_id": doc_id,
        "source_type": source_type,
        "title": title,
        "section": section,
        "citation": citation,
        "text": text,
        "metadata": metadata,
    }


def load_corpus_jsonl(corpus_path: Union[str, Path]) -> List[Dict[str, Any]]:
    """Load and normalize records from a ``rag_corpus.jsonl`` file."""
    path = Path(corpus_path)
    if not path.is_file():
        raise FileNotFoundError(f"RAG corpus file not found: {path}")

    documents: List[Dict[str, Any]] = []
    with path.open("r", encoding="utf-8") as fh:
        for line_num, raw_line in enumerate(fh, start=1):
            line = raw_line.strip()
            if not line:
                continue
            try:
                parsed = json.loads(line)
            except json.JSONDecodeError as exc:
                raise ValueError(
                    f"Invalid JSON at line {line_num} of {path}: {exc}"
                ) from exc
            if not isinstance(parsed, dict):
                raise ValueError(
                    f"Expected JSON object at line {line_num} of {path}, got {type(parsed).__name__}"
                )
            documents.append(normalize_corpus_record(parsed, len(documents)))
    return documents


def build_searchable_text(doc: Dict[str, Any]) -> str:
    """Concatenate ``title``, ``section``, ``citation``, and ``text`` for indexing."""
    parts = [
        str(doc.get("title") or "").strip(),
        str(doc.get("section") or "").strip(),
        str(doc.get("citation") or "").strip(),
        str(doc.get("text") or "").strip(),
    ]
    return "\n".join(part for part in parts if part)


def _l2_normalize_matrix(matrix: np.ndarray) -> np.ndarray:
    """Convert to contiguous float32 and L2-normalize every row."""
    arr = np.asarray(matrix, dtype=np.float32)
    if arr.ndim == 1:
        arr = arr.reshape(1, -1)
    norms = np.linalg.norm(arr, axis=1, keepdims=True)
    return np.ascontiguousarray(arr / np.maximum(norms, np.float32(1e-12)), dtype=np.float32)


def build_hybrid_index(
    corpus_path: Union[str, Path],
    output_dir: Union[str, Path],
    embedding_model: str = DEFAULT_EMBEDDING_MODEL,
    device: str = "auto",
    batch_size: int = 32,
    skip_dense: bool = False,
) -> Dict[str, Any]:
    """Build portable BM25 + optional dense (bge-m3) hybrid index artifacts.

    Parameters
    ----------
    corpus_path:
        Path to ``rag_corpus.jsonl``.
    output_dir:
        Destination directory where index artifacts will be written.
    embedding_model:
        HuggingFace model ID (default ``BAAI/bge-m3``) or local cached directory path.
    device:
        ``"auto"``, ``"cpu"``, or ``"cuda"`` (e.g. ``"cuda:0"``).
    batch_size:
        Batch size for dense embedding encoding.
    skip_dense:
        When ``True``, build BM25 + document metadata artifacts without encoding dense vectors.

    Returns
    -------
    Dict[str, Any]
        The written ``index_meta.json`` metadata dictionary.
    """
    out_path = Path(output_dir)
    out_path.mkdir(parents=True, exist_ok=True)

    documents = load_corpus_jsonl(corpus_path)
    searchable_texts = [build_searchable_text(doc) for doc in documents]
    bm25_tokens = [tokenize_bilingual(text) for text in searchable_texts]
    source_counts = dict(sorted(Counter(doc["source_type"] for doc in documents).items()))

    documents_file = out_path / "documents.jsonl"
    with documents_file.open("w", encoding="utf-8", newline="\n") as fh:
        for doc in documents:
            fh.write(json.dumps(doc, ensure_ascii=False) + "\n")

    tokens_file = out_path / "bm25_tokens.json"
    with tokens_file.open("w", encoding="utf-8", newline="\n") as fh:
        json.dump(bm25_tokens, fh, ensure_ascii=False)
        fh.write("\n")

    embeddings_file = out_path / "embeddings.npy"
    has_dense = False
    embedding_dim = 0

    if not skip_dense and documents:
        encoder = load_sentence_transformer(embedding_model, device=device)
        raw_embeddings = encoder.encode(
            searchable_texts,
            batch_size=max(1, int(batch_size)),
            normalize_embeddings=True,
            convert_to_numpy=True,
            show_progress_bar=False,
        )
        embeddings = _l2_normalize_matrix(raw_embeddings)
        np.save(embeddings_file, embeddings)
        has_dense = True
        embedding_dim = int(embeddings.shape[1]) if embeddings.ndim == 2 else 0
    elif embeddings_file.exists():
        # Prevent stale embeddings from a previous build from being loaded
        embeddings_file.unlink()

    meta: Dict[str, Any] = {
        "doc_count": len(documents),
        "embedding_model": sanitize_model_identifier(embedding_model),
        "embedding_dim": embedding_dim,
        "has_dense": has_dense,
        "source_counts": source_counts,
        "built_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
    }

    meta_file = out_path / "index_meta.json"
    with meta_file.open("w", encoding="utf-8", newline="\n") as fh:
        json.dump(meta, fh, ensure_ascii=False, indent=2)
        fh.write("\n")

    logger.info(
        "Built hybrid index: docs=%d has_dense=%s dim=%d sources=%s",
        meta["doc_count"],
        meta["has_dense"],
        meta["embedding_dim"],
        meta["source_counts"],
    )
    return meta


def parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    """Parse CLI arguments for building the hybrid index."""
    parser = argparse.ArgumentParser(
        prog="python -m crowdos_slm.rag.hybrid_index",
        description="Build portable bilingual BM25 + dense (bge-m3) hybrid index for CrowdOS-SLM.",
    )
    parser.add_argument(
        "--corpus",
        required=True,
        help="Path to input rag_corpus.jsonl.",
    )
    env_index_dir = (os.environ.get(ENV_INDEX_DIR) or "").strip() or None
    env_embedding_model = (
        (os.environ.get(ENV_EMBEDDING_MODEL) or "").strip() or DEFAULT_EMBEDDING_MODEL
    )
    parser.add_argument(
        "--out-dir",
        default=env_index_dir,
        required=env_index_dir is None,
        help=f"Output index directory (or set {ENV_INDEX_DIR}).",
    )
    parser.add_argument(
        "--embedding-model",
        default=env_embedding_model,
        help=(
            f"SentenceTransformer model name or local directory "
            f"(default: ${ENV_EMBEDDING_MODEL} or {DEFAULT_EMBEDDING_MODEL})."
        ),
    )
    parser.add_argument(
        "--device",
        default="auto",
        help="Device for dense encoding: auto, cpu, or cuda (default: auto).",
    )
    parser.add_argument(
        "--batch-size",
        type=int,
        default=32,
        help="Batch size for dense embedding encoding (default: 32).",
    )
    parser.add_argument(
        "--skip-dense",
        action="store_true",
        help="Build BM25 + metadata index only without computing dense embeddings.",
    )
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    """CLI entrypoint for ``python -m crowdos_slm.rag.hybrid_index``."""
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
    )
    args = parse_args(argv)
    meta = build_hybrid_index(
        corpus_path=args.corpus,
        output_dir=args.out_dir,
        embedding_model=args.embedding_model,
        device=args.device,
        batch_size=args.batch_size,
        skip_dense=args.skip_dense,
    )
    print(json.dumps(meta, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
