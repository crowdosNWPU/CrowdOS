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

"""Weighted Reciprocal Rank Fusion (RRF) hybrid retriever for CrowdOS-SLM.

Combines dense cosine similarity (``bge-m3`` embeddings) with bilingual BM25
(``rank_bm25.BM25Okapi``) and constructs grounded, zero-fabrication prompts
for CrowdOS 2.0 & Mobile Crowdsensing (MCS) question answering.
"""

from __future__ import annotations

import argparse
import json
import logging
import os
from pathlib import Path
from typing import Any, Dict, List, Optional, Sequence, Set, Tuple, Union

import numpy as np
from rank_bm25 import BM25Okapi

from crowdos_slm.rag.hybrid_index import (
    DEFAULT_EMBEDDING_MODEL,
    ENV_EMBEDDING_MODEL,
    ENV_INDEX_DIR,
    load_sentence_transformer,
    normalize_corpus_record,
    resolve_device,
    tokenize_bilingual,
)

logger = logging.getLogger(__name__)

CROWDOS_SLM_SYSTEM_PROMPT = (
    "You are CrowdOS-SLM, a specialized domain assistant for the CrowdOS 2.0 "
    "Mobile Crowdsensing (MCS) platform (Northwestern Polytechnical University / OpenAtom) "
    "and peer-reviewed MCS academic literature.\n"
    "Grounding & Zero-Fabrication Rules:\n"
    "1. Ground every technical answer, CLI command, REST route, Java 8 SPI rule, and "
    "academic citation in the [Retrieved Evidence] below and verified CrowdOS 2.0 facts.\n"
    "2. Cite supporting evidence inline using bracket indices such as [1], [2] and exact "
    "verified titles, authors, venues, and years.\n"
    "3. NEVER fabricate, guess, or embellish paper titles, authors, venues (e.g. IEEE TMC), "
    "years, DOIs, or arXiv IDs. Among CrowdOS 2.0's 13 registered algorithms, ONLY the 6 "
    "verified NWPU @PaperReference algorithms (STCorrelatedMTA, CompactDAG, OnlineMultiSkill, "
    "RobustTA, TaskMe, PrivacyTruthfulAuction) carry paper citations; built-in kernel baselines "
    "(DefaultAlgo, PTMost, T_Most, T_Random, GGA_I) and M5 SPI extensions (HeteroCollab, "
    "StackelbergIncentive) do NOT have @PaperReference journal citations. State this truthfully "
    "if asked, and explicitly reject nonexistent algorithms.\n"
    "4. When asked for MCP or Live Web Agent tool calls, emit strictly valid JSON matching "
    "exact CrowdOS tool names and parameter schemas.\n"
    "5. Reply concisely and accurately in the same language as the user's question."
)

CROWDOS_VLM_VISUAL_ADDENDUM = (
    "6. Multimodal Screenshot Grounding: When the user attaches an image or CrowdOS Web UI "
    "screenshot (full page, cropped region, or red-boxed highlight), inspect the actual visible "
    "layout, buttons, tabs, maps, badges, and text first, combine them with [Retrieved Evidence], "
    "and explain each visible region clearly. If the image is NOT a CrowdOS interface or asks "
    "about a button/feature that does NOT exist in the screenshot, state that honestly and never "
    "fabricate nonexistent UI controls."
)


def _message_has_images(content: Any) -> bool:
    """Return True if an OpenAI message content array contains any image block."""
    if not isinstance(content, list):
        return False
    for item in content:
        if isinstance(item, dict) and item.get("type") in ("image_url", "image"):
            return True
    return False


def _extract_message_text(content: Any) -> str:
    """Extract plain text from OpenAI string or multimodal content list."""
    if content is None:
        return ""
    if isinstance(content, str):
        return content
    if isinstance(content, list):
        parts: List[str] = []
        for item in content:
            if isinstance(item, str):
                parts.append(item)
            elif isinstance(item, dict):
                text = item.get("text")
                if isinstance(text, str) and text.strip():
                    parts.append(text)
        return "\n".join(parts)
    return str(content)


def _parse_source_filter(
    source_filter: Optional[Union[str, Sequence[str]]],
) -> Optional[Set[str]]:
    """Normalize ``source_filter`` to a lowercase set of allowed ``source_type`` values."""
    if source_filter is None:
        return None
    if isinstance(source_filter, str):
        items = [part.strip() for part in source_filter.split(",") if part.strip()]
    else:
        items = [str(part).strip() for part in source_filter if str(part).strip()]
    return set(items) if items else None


class HybridRetriever:
    """Bilingual BM25 + dense vector retriever fused via weighted RRF."""

    def __init__(
        self,
        index_dir: Union[str, Path],
        documents: List[Dict[str, Any]],
        bm25_tokens: List[List[str]],
        embeddings: Optional[np.ndarray],
        meta: Dict[str, Any],
        embedding_model_path: Optional[str] = None,
        device: str = "cpu",
        eager_load: bool = False,
    ) -> None:
        self.index_dir = Path(index_dir)
        self.documents = documents
        self.bm25_tokens = bm25_tokens
        self._doc_token_sets: List[Set[str]] = [set(toks) for toks in bm25_tokens]
        self.meta = dict(meta)
        self.device = resolve_device(device)

        resolved_model = (
            (embedding_model_path or "").strip()
            or os.environ.get(ENV_EMBEDDING_MODEL, "").strip()
            or str(self.meta.get("embedding_model") or "").strip()
            or DEFAULT_EMBEDDING_MODEL
        )
        self.embedding_model_path = resolved_model

        if (
            embeddings is not None
            and isinstance(embeddings, np.ndarray)
            and embeddings.ndim == 2
            and embeddings.shape[0] == len(documents)
            and embeddings.shape[0] > 0
            and embeddings.shape[1] > 0
        ):
            arr = np.asarray(embeddings, dtype=np.float32)
            norms = np.linalg.norm(arr, axis=1, keepdims=True)
            self.embeddings: Optional[np.ndarray] = np.ascontiguousarray(
                arr / np.maximum(norms, np.float32(1e-12)),
                dtype=np.float32,
            )
        else:
            self.embeddings = None

        self.bm25: Optional[BM25Okapi] = None
        if bm25_tokens and any(bm25_tokens):
            self.bm25 = BM25Okapi(bm25_tokens)

        self._encoder: Any = None
        if eager_load and self.has_dense:
            self._get_encoder()

    @property
    def doc_count(self) -> int:
        """Total number of indexed documents."""
        return len(self.documents)

    @property
    def has_dense(self) -> bool:
        """Whether dense embeddings are loaded and available for hybrid search."""
        return self.embeddings is not None and self.embeddings.size > 0

    @classmethod
    def load(
        cls,
        index_dir: Union[str, Path],
        embedding_model_path: Optional[str] = None,
        device: str = "cpu",
        use_dense: bool = True,
        eager_load: bool = False,
    ) -> "HybridRetriever":
        """Load a hybrid index built by ``crowdos_slm.rag.hybrid_index``.

        Cleanly falls back to BM25-only when ``embeddings.npy`` is absent or
        ``use_dense=False``.
        """
        idx_path = Path(index_dir)
        if not idx_path.is_dir():
            raise FileNotFoundError(f"Hybrid index directory not found: {idx_path}")

        documents_file = idx_path / "documents.jsonl"
        tokens_file = idx_path / "bm25_tokens.json"
        meta_file = idx_path / "index_meta.json"
        embeddings_file = idx_path / "embeddings.npy"

        if not documents_file.is_file():
            raise FileNotFoundError(f"Missing documents.jsonl in index dir: {idx_path}")
        if not tokens_file.is_file():
            raise FileNotFoundError(f"Missing bm25_tokens.json in index dir: {idx_path}")

        documents: List[Dict[str, Any]] = []
        with documents_file.open("r", encoding="utf-8") as fh:
            for line in fh:
                stripped = line.strip()
                if not stripped:
                    continue
                documents.append(normalize_corpus_record(json.loads(stripped), len(documents)))

        with tokens_file.open("r", encoding="utf-8") as fh:
            bm25_tokens = json.load(fh)
        if not isinstance(bm25_tokens, list) or len(bm25_tokens) != len(documents):
            raise ValueError(
                f"Mismatch between documents ({len(documents)}) and bm25_tokens "
                f"({len(bm25_tokens) if isinstance(bm25_tokens, list) else 'invalid'})"
            )

        meta: Dict[str, Any] = {}
        if meta_file.is_file():
            with meta_file.open("r", encoding="utf-8") as fh:
                loaded_meta = json.load(fh)
                if isinstance(loaded_meta, dict):
                    meta = loaded_meta

        embeddings: Optional[np.ndarray] = None
        if use_dense and embeddings_file.is_file():
            loaded_emb = np.load(embeddings_file)
            if loaded_emb.ndim == 2 and loaded_emb.shape[0] == len(documents):
                embeddings = np.asarray(loaded_emb, dtype=np.float32)
            else:
                logger.warning(
                    "Ignoring embeddings.npy with shape %s (expected rows=%d); falling back to BM25-only.",
                    getattr(loaded_emb, "shape", None),
                    len(documents),
                )

        return cls(
            index_dir=idx_path,
            documents=documents,
            bm25_tokens=bm25_tokens,
            embeddings=embeddings,
            meta=meta,
            embedding_model_path=embedding_model_path,
            device=device,
            eager_load=eager_load,
        )

    def _get_encoder(self) -> Any:
        """Lazily load the dense query encoder on first dense retrieval call."""
        if self._encoder is None:
            self._encoder = load_sentence_transformer(
                self.embedding_model_path,
                device=self.device,
            )
        return self._encoder

    def _encode_query(self, query: str) -> np.ndarray:
        """Encode and L2-normalize a single query string into float32."""
        encoder = self._get_encoder()
        vec = encoder.encode(
            [query],
            normalize_embeddings=True,
            convert_to_numpy=True,
            show_progress_bar=False,
        )
        q_emb = np.asarray(vec[0], dtype=np.float32)
        norm = float(np.linalg.norm(q_emb))
        if norm > 1e-12:
            q_emb = q_emb / np.float32(norm)
        return q_emb

    def retrieve(
        self,
        query: str,
        top_k: int = 5,
        source_filter: Optional[Union[str, Sequence[str]]] = None,
        rrf_k: int = 60,
        dense_weight: float = 0.6,
        bm25_weight: float = 0.4,
    ) -> List[Dict[str, Any]]:
        """Retrieve top-k documents via weighted RRF across dense cosine and BM25 scores."""
        if top_k <= 0 or not self.documents or not (query or "").strip():
            return []

        allowed_sources = _parse_source_filter(source_filter)
        if allowed_sources is not None:
            candidate_indices = [
                idx
                for idx, doc in enumerate(self.documents)
                if doc.get("source_type") in allowed_sources
            ]
        else:
            candidate_indices = list(range(len(self.documents)))

        if not candidate_indices:
            return []

        rrf_k_safe = max(1, int(rrf_k))
        rrf_scores: Dict[int, float] = {idx: 0.0 for idx in candidate_indices}
        bm25_score_map: Dict[int, float] = {idx: 0.0 for idx in candidate_indices}
        dense_score_map: Dict[int, float] = {idx: 0.0 for idx in candidate_indices}

        # 1. BM25 lexical scoring + tiny-corpus overlap safeguard
        q_tokens = tokenize_bilingual(query)
        q_token_set = set(q_tokens)
        if q_tokens:
            if self.bm25 is not None:
                raw_bm25 = self.bm25.get_scores(q_tokens)
            else:
                raw_bm25 = np.zeros(len(self.documents), dtype=np.float64)

            overlap_map: Dict[int, int] = {
                idx: len(q_token_set.intersection(self._doc_token_sets[idx]))
                for idx in candidate_indices
            }
            max_raw_bm25 = max((float(raw_bm25[idx]) for idx in candidate_indices), default=0.0)

            for idx in candidate_indices:
                val = float(raw_bm25[idx])
                if max_raw_bm25 > 0.0:
                    bm25_score_map[idx] = max(0.0, val)
                elif overlap_map[idx] > 0:
                    # Handle N<=2 corpora where BM25Okapi IDF can collapse to <= 0
                    bm25_score_map[idx] = float(overlap_map[idx]) / float(max(1, len(q_token_set)))
                else:
                    bm25_score_map[idx] = 0.0

            bm25_ranked = [
                idx
                for idx in candidate_indices
                if bm25_score_map[idx] > 0.0 or overlap_map[idx] > 0
            ]
            bm25_ranked.sort(
                key=lambda idx: (bm25_score_map[idx], overlap_map[idx], -idx),
                reverse=True,
            )
            for rank, idx in enumerate(bm25_ranked, start=1):
                rrf_scores[idx] += float(bm25_weight) / float(rrf_k_safe + rank)

        # 2. Dense cosine similarity scoring (when embeddings.npy is loaded)
        if self.has_dense and self.embeddings is not None:
            q_emb = self._encode_query(query)
            if len(candidate_indices) == len(self.documents):
                dense_vals = self.embeddings @ q_emb
                for idx in candidate_indices:
                    dense_score_map[idx] = float(dense_vals[idx])
            else:
                sub_emb = self.embeddings[candidate_indices]
                dense_vals = sub_emb @ q_emb
                for pos, idx in enumerate(candidate_indices):
                    dense_score_map[idx] = float(dense_vals[pos])

            dense_ranked = sorted(
                candidate_indices,
                key=lambda idx: (dense_score_map[idx], -idx),
                reverse=True,
            )
            for rank, idx in enumerate(dense_ranked, start=1):
                rrf_scores[idx] += float(dense_weight) / float(rrf_k_safe + rank)

        # 3. Sort fused candidates and drop pure-zero lexical misses when BM25-only
        ranked = [
            idx
            for idx in candidate_indices
            if self.has_dense or rrf_scores[idx] > 0.0
        ]
        ranked.sort(
            key=lambda idx: (
                rrf_scores[idx],
                dense_score_map[idx],
                bm25_score_map[idx],
                -idx,
            ),
            reverse=True,
        )

        hits: List[Dict[str, Any]] = []
        for idx in ranked[: int(top_k)]:
            doc = self.documents[idx]
            hits.append(
                {
                    "doc_id": doc["doc_id"],
                    "source_type": doc["source_type"],
                    "title": doc["title"],
                    "section": doc["section"],
                    "citation": doc["citation"],
                    "text": doc["text"],
                    "score": round(float(rrf_scores[idx]), 6),
                    "dense_score": round(float(dense_score_map[idx]), 6),
                    "bm25_score": round(float(bm25_score_map[idx]), 6),
                    "metadata": doc.get("metadata", {}),
                }
            )
        return hits

    def format_context(
        self,
        hits: List[Dict[str, Any]],
        max_chars: int = 4200,
    ) -> str:
        """Format numbered grounded evidence blocks truncated safely to ``max_chars``."""
        if not hits or max_chars <= 0:
            return ""

        blocks: List[str] = []
        used_chars = 0

        for idx, hit in enumerate(hits, start=1):
            source_type = str(hit.get("source_type") or "unknown").strip()
            title = str(hit.get("title") or hit.get("doc_id") or "Untitled").strip()
            citation = str(hit.get("citation") or "").strip()
            section = str(hit.get("section") or "").strip()
            body = str(hit.get("text") or "").strip()

            if citation:
                header = f"[{idx}] [{source_type}] {title} — {citation}"
            else:
                header = f"[{idx}] [{source_type}] {title}"

            if section and section.lower() not in title.lower() and section.lower() not in citation.lower():
                block = f"{header}\nSection: {section}\n{body}" if body else f"{header}\nSection: {section}"
            else:
                block = f"{header}\n{body}" if body else header

            sep_len = 2 if blocks else 0
            if used_chars + sep_len + len(block) <= max_chars:
                blocks.append(block)
                used_chars += sep_len + len(block)
                continue

            remaining = max_chars - used_chars - sep_len
            if remaining <= 0:
                break
            if not blocks:
                if remaining <= 3:
                    blocks.append(block[:remaining])
                else:
                    blocks.append(block[: remaining - 3].rstrip() + "...")
                break
            if remaining >= len(header) + 24:
                blocks.append(block[: remaining - 3].rstrip() + "...")
            break

        return "\n\n".join(blocks)

    def build_grounded_messages(
        self,
        user_messages: List[Dict[str, Any]],
        top_k: int = 5,
        source_filter: Optional[Union[str, Sequence[str]]] = None,
        max_context_chars: int = 4200,
    ) -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
        """Inject retrieved evidence and anti-hallucination system prompt into chat messages."""
        latest_query = ""
        has_images = False
        for msg in user_messages:
            if _message_has_images(msg.get("content")):
                has_images = True
        for msg in reversed(user_messages):
            if msg.get("role") == "user":
                candidate = _extract_message_text(msg.get("content")).strip()
                if candidate:
                    latest_query = candidate
                    break

        retrieval_query = latest_query
        if has_images and len(retrieval_query) < 40:
            retrieval_query = (
                f"CrowdOS Web 界面 实景采集工作台 科研实验平台 工人采集端 按钮 面板 {retrieval_query}"
            ).strip()

        hits: List[Dict[str, Any]] = []
        if retrieval_query:
            hits = self.retrieve(
                query=retrieval_query,
                top_k=top_k,
                source_filter=source_filter,
            )

        context_text = self.format_context(hits, max_chars=max_context_chars)

        existing_system_parts: List[str] = []
        non_system_messages: List[Dict[str, Any]] = []
        for msg in user_messages:
            if msg.get("role") == "system":
                sys_text = _extract_message_text(msg.get("content")).strip()
                if sys_text:
                    existing_system_parts.append(sys_text)
            else:
                non_system_messages.append(dict(msg))

        system_sections = [CROWDOS_SLM_SYSTEM_PROMPT]
        if has_images:
            system_sections.append(CROWDOS_VLM_VISUAL_ADDENDUM)
        if existing_system_parts:
            system_sections.append(
                "[Additional System Instructions]\n" + "\n\n".join(existing_system_parts)
            )
        if context_text:
            system_sections.append("[Retrieved Evidence]\n" + context_text)
        else:
            system_sections.append(
                "[Retrieved Evidence]\n"
                "(No matching passages retrieved; answer conservatively and never fabricate citations.)"
            )

        augmented_messages: List[Dict[str, Any]] = [
            {"role": "system", "content": "\n\n".join(system_sections)}
        ]
        augmented_messages.extend(non_system_messages)
        return augmented_messages, hits


def _parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        prog="python -m crowdos_slm.rag.retriever",
        description="Query a CrowdOS-SLM hybrid index from the command line.",
    )
    env_index_dir = (os.environ.get(ENV_INDEX_DIR) or "").strip() or None
    env_embedding_model = (os.environ.get(ENV_EMBEDDING_MODEL) or "").strip() or None
    parser.add_argument(
        "--index-dir",
        default=env_index_dir,
        required=env_index_dir is None,
        help=f"Hybrid index directory (or set {ENV_INDEX_DIR}).",
    )
    parser.add_argument(
        "--query",
        required=True,
        help="User query (Chinese or English).",
    )
    parser.add_argument(
        "--top-k",
        type=int,
        default=5,
        help="Number of results to return (default: 5).",
    )
    parser.add_argument(
        "--source-filter",
        default=None,
        help="Optional source_type filter (crowdos_docs, crowdos_code, mcs_papers).",
    )
    parser.add_argument(
        "--embedding-model",
        default=env_embedding_model,
        help="Optional embedding model name or local path override.",
    )
    parser.add_argument(
        "--device",
        default="cpu",
        help="Device for query encoding: cpu, cuda, or auto (default: cpu).",
    )
    parser.add_argument(
        "--skip-dense",
        action="store_true",
        help="Disable dense retrieval and run BM25-only.",
    )
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    """CLI smoke-test entrypoint for ``python -m crowdos_slm.rag.retriever``."""
    logging.basicConfig(
        level=logging.INFO,
        format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
    )
    args = _parse_args(argv)
    retriever = HybridRetriever.load(
        index_dir=args.index_dir,
        embedding_model_path=args.embedding_model,
        device=args.device,
        use_dense=not args.skip_dense,
    )
    hits = retriever.retrieve(
        query=args.query,
        top_k=args.top_k,
        source_filter=args.source_filter,
    )
    print(json.dumps({"query": args.query, "has_dense": retriever.has_dense, "hits": hits}, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
