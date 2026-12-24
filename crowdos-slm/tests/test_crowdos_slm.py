"""End-to-end CPU unit test suite for CrowdOS-SLM.

Covers:
1. ``distill_crowdos_qa`` against the real CrowdOS 2.0 repository;
2. ``collect_mcs_papers`` in deterministic ``--offline-seed-only`` mode;
3. ``build_sft_dataset`` strict decontamination against CrowdOS-Bench;
4. ``hybrid_index`` (BM25-only ``skip_dense=True``) + ``HybridRetriever`` bilingual CN/EN retrieval;
5. ``rag_openai_proxy`` FastAPI OpenAI-compatible endpoints via ``TestClient`` + mock generator;
6. ``crowdos_bench`` 60-item integrity, anti-hallucination & tool-JSON grading, plus
   ``train_qlora`` assistant-only loss masking and ``evaluate_models`` sanitized report rendering.
"""

from __future__ import annotations

import json
import os
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from typing import Any, Dict, List, Sequence

PACKAGE_ROOT = Path(__file__).resolve().parents[1]
REPO_ROOT = PACKAGE_ROOT.parent
if str(PACKAGE_ROOT) not in sys.path:
    sys.path.insert(0, str(PACKAGE_ROOT))

from crowdos_slm.bench.crowdos_bench import (
    BENCHMARK_CATEGORIES,
    aggregate_results,
    export_benchmark,
    extract_tool_calls,
    get_benchmark_items,
    grade_response,
)
from crowdos_slm.bench.evaluate_models import evaluate_with_generators
from crowdos_slm.rag.hybrid_index import build_hybrid_index, tokenize_bilingual
from crowdos_slm.rag.retriever import HybridRetriever
from crowdos_slm.serve.rag_openai_proxy import (
    GenerationResult,
    _extract_qwen_tool_calls,
    create_app,
)
from crowdos_slm.train.train_qlora import (
    ChatSFTCollator,
    ChatSFTDataset,
    encode_chat_sample,
    load_training_config,
    sanitize_path_label,
    scrub_private_text,
)


REQUIRED_RAG_KEYS = {"doc_id", "source_type", "title", "section", "citation", "text", "metadata"}
VALID_RAG_SOURCE_TYPES = {"crowdos_docs", "crowdos_code", "mcs_papers"}
VERIFIED_PAPER_ALGOS = {
    "STCorrelatedMTA": ("2019", "IEEE TMC"),
    "CompactDAG": ("2022", "IEEE TMC"),
    "OnlineMultiSkill": ("2023", "IEEE TMC"),
    "RobustTA": ("2023", "IEEE TMC"),
    "TaskMe": ("2016", "UbiComp"),
    "PrivacyTruthfulAuction": ("2023", "IEEE TMC"),
    "CCS_TA": ("2015", "UbiComp"),
    "iCrowd": ("2016", "IEEE TMC"),
}


def _read_jsonl(path: Path) -> List[Dict[str, Any]]:
    rows: List[Dict[str, Any]] = []
    with path.open("r", encoding="utf-8") as fh:
        for line in fh:
            stripped = line.strip()
            if stripped:
                rows.append(json.loads(stripped))
    return rows


def _normalize_text(text: str) -> str:
    return re.sub(r"[\s\W_]+", "", (text or "").lower(), flags=re.UNICODE)


def _run_module(module_name: str, args: Sequence[str]) -> subprocess.CompletedProcess:
    env = dict(os.environ)
    existing_py = env.get("PYTHONPATH", "")
    env["PYTHONPATH"] = (
        f"{PACKAGE_ROOT}{os.pathsep}{existing_py}" if existing_py else str(PACKAGE_ROOT)
    )
    cmd = [sys.executable, "-m", module_name, *args]
    result = subprocess.run(
        cmd,
        cwd=str(PACKAGE_ROOT),
        env=env,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=180,
    )
    if result.returncode != 0:
        raise AssertionError(
            f"Command failed (exit={result.returncode}): {' '.join(cmd)}\n"
            f"STDOUT:\n{result.stdout[-2000:]}\nSTDERR:\n{result.stderr[-2000:]}"
        )
    return result


class _WhitespaceDummyTokenizer:
    """Deterministic lightweight tokenizer for testing exact assistant-only loss masking."""

    eos_token = "<|im_end|>"
    pad_token = "<|im_end|>"
    chat_template = None

    def __init__(self) -> None:
        self._vocab: Dict[str, int] = {
            "<|im_start|>": 1,
            "<|im_end|>": 2,
            "system": 3,
            "user": 4,
            "assistant": 5,
            "\n": 6,
        }
        self.eos_token_id = 2
        self.pad_token_id = 2

    def _encode_one(self, token: str) -> int:
        if token not in self._vocab:
            self._vocab[token] = len(self._vocab) + 1
        return self._vocab[token]

    def __call__(self, text: str, add_special_tokens: bool = False) -> Dict[str, List[int]]:
        del add_special_tokens
        parts = re.findall(r"<\|im_start\|>|<\|im_end\|>|\n|[^\s<]+|<", text)
        return {"input_ids": [self._encode_one(p) for p in parts]}


class TestDataPipelineEndToEnd(unittest.TestCase):
    """Tests distill_crowdos_qa, collect_mcs_papers (--offline-seed-only), and build_sft_dataset."""

    _tmp_dir: tempfile.TemporaryDirectory
    _work_dir: Path
    _distill_dir: Path
    _papers_dir: Path
    _dataset_dir: Path
    _bench_file: Path

    @classmethod
    def setUpClass(cls) -> None:
        cls._tmp_dir = tempfile.TemporaryDirectory(prefix="crowdos_slm_test_")
        cls._work_dir = Path(cls._tmp_dir.name)
        cls._distill_dir = cls._work_dir / "distill"
        cls._papers_dir = cls._work_dir / "papers"
        cls._dataset_dir = cls._work_dir / "dataset"
        cls._bench_file = cls._work_dir / "crowdos_bench.jsonl"

        exported = export_benchmark(cls._bench_file)
        if exported != 60:
            raise AssertionError(f"Expected 60 exported CrowdOS-Bench items, got {exported}")

        _run_module(
            "crowdos_slm.data.distill_crowdos_qa",
            ["--repo-root", str(REPO_ROOT), "--out-dir", str(cls._distill_dir)],
        )
        _run_module(
            "crowdos_slm.data.collect_mcs_papers",
            [
                "--repo-root",
                str(REPO_ROOT),
                "--out-dir",
                str(cls._papers_dir),
                "--offline-seed-only",
            ],
        )

        # Inject a deliberate benchmark leak into a copy of crowdos_qa_sft.jsonl to verify decontamination.
        raw_sft = _read_jsonl(cls._distill_dir / "crowdos_qa_sft.jsonl")
        bench_items = get_benchmark_items()
        leaked_copy = cls._work_dir / "crowdos_qa_sft_with_leak.jsonl"
        with leaked_copy.open("w", encoding="utf-8", newline="\n") as fh:
            for row in raw_sft:
                fh.write(json.dumps(row, ensure_ascii=False) + "\n")
            fh.write(
                json.dumps(
                    {
                        "id": "synthetic_leak_probe",
                        "category": "framework_usage",
                        "language": "en",
                        "messages": [
                            {"role": "system", "content": "You are CrowdOS-SLM."},
                            {"role": "user", "content": bench_items[0]["question"]},
                            {"role": "assistant", "content": bench_items[0]["reference_answer"]},
                        ],
                    },
                    ensure_ascii=False,
                )
                + "\n"
            )

        _run_module(
            "crowdos_slm.data.build_sft_dataset",
            [
                "--crowdos-sft",
                str(leaked_copy),
                "--mcs-papers",
                str(cls._papers_dir / "mcs_papers.jsonl"),
                "--crowdos-rag",
                str(cls._distill_dir / "crowdos_docs_rag.jsonl"),
                "--mcs-rag",
                str(cls._papers_dir / "mcs_papers_rag.jsonl"),
                "--out-dir",
                str(cls._dataset_dir),
                "--bench-file",
                str(cls._bench_file),
                "--seed",
                "42",
            ],
        )

    @classmethod
    def tearDownClass(cls) -> None:
        cls._tmp_dir.cleanup()

    def test_distill_crowdos_qa_extracts_verified_papers_and_valid_chatml(self) -> None:
        from crowdos_slm.data.distill_crowdos_qa import parse_paper_references

        paper_refs = parse_paper_references(REPO_ROOT)
        self.assertEqual(len(paper_refs), 8, f"Expected exactly 8 @PaperReference entries, got {len(paper_refs)}")
        ref_blob = json.dumps(paper_refs, ensure_ascii=False)
        for algo_name, (year, venue) in VERIFIED_PAPER_ALGOS.items():
            self.assertIn(algo_name, ref_blob)
            self.assertIn(year, ref_blob)
            self.assertIn(venue, ref_blob)

        stats_path = self._distill_dir / "distill_stats.json"
        self.assertTrue(stats_path.is_file())
        distill_stats = json.loads(stats_path.read_text(encoding="utf-8"))
        self.assertEqual(distill_stats["algorithms_total"], 15)
        self.assertEqual(distill_stats["verified_paper_references"], 8)
        self.assertEqual(distill_stats["web_agent_tools_parsed"], 12)
        self.assertTrue(distill_stats["paper_repro_runner_parsed"])

        sft_path = self._distill_dir / "crowdos_qa_sft.jsonl"
        rag_path = self._distill_dir / "crowdos_docs_rag.jsonl"
        self.assertTrue(sft_path.is_file())
        self.assertTrue(rag_path.is_file())

        sft_rows = _read_jsonl(sft_path)
        self.assertGreaterEqual(len(sft_rows), 500, f"Expected >= 500 distilled SFT examples, got {len(sft_rows)}")

        all_text_parts: List[str] = []
        for idx, row in enumerate(sft_rows):
            msgs = row.get("messages")
            self.assertIsInstance(msgs, list, f"Row {idx} missing messages list")
            self.assertGreaterEqual(len(msgs), 2, f"Row {idx} must have >= 2 messages")
            roles = [m.get("role") for m in msgs]
            self.assertIn("user", roles, f"Row {idx} missing user role")
            self.assertIn("assistant", roles, f"Row {idx} missing assistant role")
            for m in msgs:
                self.assertIn(m.get("role"), {"system", "user", "assistant"})
                self.assertIsInstance(m.get("content"), str)
                self.assertTrue(m["content"].strip(), f"Row {idx} has blank message content")
                all_text_parts.append(m["content"])

        # Verify both M5 non-paper SPI extensions are honestly documented without @PaperReference.
        full_corpus = "\n".join(all_text_parts)
        for ext_algo in ("HeteroCollab", "StackelbergIncentive"):
            self.assertIn(ext_algo, full_corpus)
        self.assertTrue(
            any(
                ("HeteroCollab" in m["content"] or "StackelbergIncentive" in m["content"])
                and (
                    "non-paper" in m["content"].lower()
                    or "no @paperreference" in m["content"].lower()
                    or "非论文" in m["content"]
                    or "没有" in m["content"]
                    or "do not have" in m["content"].lower()
                    or "does not have" in m["content"].lower()
                )
                for row in sft_rows
                for m in row["messages"]
                if m["role"] == "assistant"
            ),
            "Distilled SFT must explicitly clarify that HeteroCollab/StackelbergIncentive lack @PaperReference.",
        )

        rag_rows = _read_jsonl(rag_path)
        self.assertGreater(len(rag_rows), 20)
        for doc in rag_rows:
            self.assertTrue(REQUIRED_RAG_KEYS.issubset(doc.keys()))
            self.assertIn(doc["source_type"], VALID_RAG_SOURCE_TYPES)
            self.assertTrue(str(doc["text"]).strip())

    def test_collect_mcs_papers_offline_seed_zero_fabrication(self) -> None:
        papers_path = self._papers_dir / "mcs_papers.jsonl"
        rag_path = self._papers_dir / "mcs_papers_rag.jsonl"
        stats_path = self._papers_dir / "corpus_stats.json"
        self.assertTrue(papers_path.is_file())
        self.assertTrue(rag_path.is_file())
        self.assertTrue(stats_path.is_file())

        papers = _read_jsonl(papers_path)
        self.assertGreaterEqual(len(papers), 8, "Expected >= 8 verified seed MCS papers")

        blob = json.dumps(papers, ensure_ascii=False)
        for must_present in (
            "STCorrelatedMTA",
            "CompactDAG",
            "OnlineMultiSkill",
            "RobustTA",
            "TaskMe",
            "PrivacyTruthfulAuction",
        ):
            self.assertIn(must_present, blob)

        for p in papers:
            title = str(p.get("title") or "").strip()
            self.assertTrue(title)
            self.assertNotIn("quantumcrowdnet", title.lower())
            self.assertNotIn("heterocollab", title.lower())
            year = int(p["year"])
            self.assertGreaterEqual(year, 2000)
            self.assertLessEqual(year, 2030)
            authors = p.get("authors")
            self.assertTrue(authors)

        rag_docs = _read_jsonl(rag_path)
        self.assertGreaterEqual(len(rag_docs), len(papers))
        for doc in rag_docs:
            self.assertTrue(REQUIRED_RAG_KEYS.issubset(doc.keys()))
            self.assertEqual(doc["source_type"], "mcs_papers")
            self.assertTrue(str(doc["citation"]).strip())
            self.assertTrue(str(doc["text"]).strip())

    def test_build_sft_dataset_decontaminates_against_crowdos_bench(self) -> None:
        train_path = self._dataset_dir / "train.jsonl"
        val_path = self._dataset_dir / "val.jsonl"
        rag_path = self._dataset_dir / "rag_corpus.jsonl"
        stats_path = self._dataset_dir / "dataset_stats.json"

        for p in (train_path, val_path, rag_path, stats_path):
            self.assertTrue(p.is_file(), f"Missing expected build artifact: {p.name}")

        train_rows = _read_jsonl(train_path)
        val_rows = _read_jsonl(val_path)
        self.assertGreater(len(train_rows), 400)
        self.assertGreater(len(val_rows), 20)

        bench_norm_questions = {_normalize_text(it["question"]) for it in get_benchmark_items()}
        for split_name, split_rows in (("train", train_rows), ("val", val_rows)):
            for row in split_rows:
                user_texts = [m["content"] for m in row["messages"] if m.get("role") == "user"]
                self.assertTrue(user_texts)
                for ut in user_texts:
                    self.assertNotIn(
                        _normalize_text(ut),
                        bench_norm_questions,
                        f"Leaked CrowdOS-Bench question found in {split_name}: {ut[:80]}",
                    )

        rag_rows = _read_jsonl(rag_path)
        source_types = {doc["source_type"] for doc in rag_rows}
        self.assertIn("mcs_papers", source_types)
        self.assertTrue("crowdos_docs" in source_types or "crowdos_code" in source_types)


class TestHybridRagAndOpenAiProxy(unittest.TestCase):
    """Tests BM25 hybrid index/retriever and FastAPI OpenAI-compatible RAG proxy on CPU."""

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory(prefix="crowdos_rag_test_")
        self.root = Path(self._tmp.name)
        self.corpus_path = self.root / "rag_corpus.jsonl"
        self.index_dir = self.root / "index"

        sample_docs = [
            {
                "doc_id": "doc_https_zh",
                "source_type": "crowdos_docs",
                "title": "CrowdOS 2.0 校园外场一键 HTTPS 与 H2 部署指南",
                "section": "Campus Field Mode",
                "citation": "CrowdOS 2.0 docs/FIELD_DEPLOY_GUIDE.md",
                "text": (
                    "在校园外场模式下使用 ./crowdos-server/bin/start-server-https.sh --port 8443 "
                    "--storage H2 --passcode NWPU2026 启动嵌入式 H2 持久化数据库和本地自签名 HTTPS，"
                    "并通过 X-CrowdOS-Passcode 请求头验证外场口令。"
                ),
                "metadata": {"lang": "zh"},
            },
            {
                "doc_id": "doc_geodp_en",
                "source_type": "crowdos_docs",
                "title": "Geo-Indistinguishability PRIVACY_EPSILON Sweep",
                "section": "Privacy & Incentives",
                "citation": "CrowdOS 2.0 README.md",
                "text": (
                    "Run `crowdos sim sweep --param PRIVACY_EPSILON --values 0.2,0.5,1.0,2.0 --seeds 3 "
                    "--format svg` to evaluate planar Laplace location perturbation with expected radial "
                    "distortion E[r] = 2/epsilon."
                ),
                "metadata": {"lang": "en"},
            },
            {
                "doc_id": "code_spi_coord",
                "source_type": "crowdos_code",
                "title": "Coordinate Distance Semantics & AlgoFactoryProvider SPI",
                "section": "crowdos-kernel",
                "citation": "kernel/src/main/java/cn/crowdos/kernel/constraint/Coordinate.java",
                "text": (
                    "Register custom algorithms via META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider. "
                    "Coordinate.euclideanDistance() returns squared Euclidean distance for POIConstraint compatibility; "
                    "use Coordinate.distanceTo() for actual Euclidean routing distances."
                ),
                "metadata": {"lang": "en"},
            },
            {
                "doc_id": "paper_robustta",
                "source_type": "mcs_papers",
                "title": "Towards Robust Task Assignment in Mobile Crowdsensing Systems",
                "section": "Abstract",
                "citation": "Liang Wang, Zhiwen Yu, Bin Guo et al., IEEE TMC 2023",
                "text": (
                    "RobustTA models uncertain worker reliability r_w and maximizes monotone submodular "
                    "joint completion probability 1 - prod(1 - r_w) >= theta_t by greedily recruiting "
                    "redundant backup workers per cost."
                ),
                "metadata": {"year": 2023, "venue": "IEEE TMC"},
            },
        ]
        with self.corpus_path.open("w", encoding="utf-8", newline="\n") as fh:
            for d in sample_docs:
                fh.write(json.dumps(d, ensure_ascii=False) + "\n")

        self.index_meta = build_hybrid_index(
            corpus_path=self.corpus_path,
            output_dir=self.index_dir,
            skip_dense=True,
        )
        self.retriever = HybridRetriever.load(self.index_dir, use_dense=True)

    def tearDown(self) -> None:
        self._tmp.cleanup()

    def test_bilingual_bm25_index_retrieval_and_grounded_prompt(self) -> None:
        self.assertFalse(self.index_meta["has_dense"])
        self.assertFalse((self.index_dir / "embeddings.npy").exists())
        self.assertEqual(self.retriever.doc_count, 4)
        self.assertFalse(self.retriever.has_dense)

        toks = tokenize_bilingual("校园外场 --storage-type HeteroCollab")
        self.assertIn("--storage-type", toks)
        self.assertIn("heterocollab", toks)
        self.assertIn("校园", toks)

        en_hits = self.retriever.retrieve("PRIVACY_EPSILON planar Laplace sweep", top_k=2)
        self.assertTrue(en_hits)
        self.assertEqual(en_hits[0]["doc_id"], "doc_geodp_en")

        zh_hits = self.retriever.retrieve("校园外场 HTTPS 嵌入式 H2 数据库口令启动", top_k=2)
        self.assertTrue(zh_hits)
        self.assertEqual(zh_hits[0]["doc_id"], "doc_https_zh")

        paper_hits = self.retriever.retrieve("RobustTA submodular worker reliability", top_k=3, source_filter="mcs_papers")
        self.assertEqual(len(paper_hits), 1)
        self.assertEqual(paper_hits[0]["doc_id"], "paper_robustta")

        context = self.retriever.format_context(en_hits, max_chars=280)
        self.assertTrue(context.startswith("[1]"))
        self.assertLessEqual(len(context), 280)

        aug_msgs, used_hits = self.retriever.build_grounded_messages(
            [{"role": "user", "content": "How does Coordinate.distanceTo differ from euclideanDistance?"}],
            top_k=2,
        )
        self.assertGreaterEqual(len(aug_msgs), 2)
        self.assertEqual(aug_msgs[0]["role"], "system")
        self.assertIn("[Retrieved Evidence]", aug_msgs[0]["content"])
        self.assertTrue(used_hits)

    def test_rag_openai_proxy_endpoints_with_mock_generator(self) -> None:
        from fastapi.testclient import TestClient

        captured_messages: List[List[Dict[str, Any]]] = []

        class _MockGenerator:
            def generate(self, messages: List[Dict[str, Any]], **kwargs: Any) -> GenerationResult:
                del kwargs
                captured_messages.append(messages)
                return GenerationResult(
                    content="RobustTA (Liang Wang, Zhiwen Yu, Bin Guo et al., IEEE TMC 2023) recruits redundant workers [1].",
                    prompt_tokens=128,
                    completion_tokens=24,
                )

        app = create_app(
            retriever=self.retriever,
            generator=_MockGenerator(),
            model_name="crowdos-slm-unit-test",
            default_top_k=3,
        )
        client = TestClient(app)

        health_resp = client.get("/health")
        self.assertEqual(health_resp.status_code, 200)
        health = health_resp.json()
        self.assertEqual(health["status"], "ok")
        self.assertEqual(health["model"], "crowdos-slm-unit-test")
        self.assertTrue(health["rag_loaded"])
        self.assertEqual(health["doc_count"], 4)
        self.assertFalse(health["has_dense"])

        models_resp = client.get("/v1/models")
        self.assertEqual(models_resp.status_code, 200)
        models_data = models_resp.json()
        self.assertEqual(models_data["object"], "list")
        self.assertEqual(models_data["data"][0]["id"], "crowdos-slm-unit-test")

        ret_resp = client.post("/v1/retrieve", json={"query": "RobustTA IEEE TMC", "top_k": 2})
        self.assertEqual(ret_resp.status_code, 200)
        ret_json = ret_resp.json()
        self.assertTrue(ret_json["hits"])
        self.assertEqual(ret_json["hits"][0]["doc_id"], "paper_robustta")

        chat_resp = client.post(
            "/v1/chat/completions",
            json={
                "model": "crowdos-slm-unit-test",
                "messages": [{"role": "user", "content": "Explain RobustTA and cite its paper."}],
                "use_rag": True,
                "top_k": 2,
            },
        )
        self.assertEqual(chat_resp.status_code, 200)
        chat_json = chat_resp.json()
        self.assertEqual(chat_json["object"], "chat.completion")
        self.assertEqual(chat_json["choices"][0]["message"]["role"], "assistant")
        self.assertIn("RobustTA", chat_json["choices"][0]["message"]["content"])
        self.assertEqual(chat_json["usage"]["total_tokens"], 152)
        self.assertTrue(chat_json["crowdos_rag_sources"])
        self.assertEqual(len(captured_messages), 1)
        self.assertIn("[Retrieved Evidence]", captured_messages[0][0]["content"])

    def test_rag_proxy_json_fence_tool_calls_and_fast_qa_mode(self) -> None:
        from fastapi.testclient import TestClient

        cleaned, calls = _extract_qwen_tool_calls(
            '好的，我来执行派单：\n```json\n{"name": "dispatch_tasks", "arguments": {"algorithm": "RobustTA"}}\n```'
        )
        self.assertIsNotNone(calls)
        assert calls is not None
        self.assertEqual(calls[0]["function"]["name"], "dispatch_tasks")
        self.assertIn("RobustTA", calls[0]["function"]["arguments"])
        self.assertIn("好的", cleaned)

        seen_tools: List[Any] = []

        class _CaptureToolsGenerator:
            def generate(self, messages: List[Dict[str, Any]], tools: Any = None, **kwargs: Any) -> GenerationResult:
                del messages, kwargs
                seen_tools.append(tools)
                return GenerationResult(content="Fast QA answer.")

        app = create_app(
            retriever=self.retriever,
            generator=_CaptureToolsGenerator(),
            model_name="crowdos-slm-fast-qa",
            fast_qa_mode=True,
        )
        client = TestClient(app)
        sample_tools = [{"type": "function", "function": {"name": "dispatch_tasks", "parameters": {}}}]

        # Pure conceptual question -> fast_qa_mode omits verbose tools schema
        r1 = client.post(
            "/v1/chat/completions",
            json={
                "messages": [{"role": "user", "content": "什么是 CrowdOS 的 TRO 框架？"}],
                "tools": sample_tools,
            },
        )
        self.assertEqual(r1.status_code, 200)
        self.assertIsNone(seen_tools[0])

        # Action prompt -> tools preserved
        r2 = client.post(
            "/v1/chat/completions",
            json={
                "messages": [{"role": "user", "content": "请用 RobustTA 一键派单"}],
                "tools": sample_tools,
            },
        )
        self.assertEqual(r2.status_code, 200)
        self.assertEqual(seen_tools[1], sample_tools)


class TestCrowdOSBenchTrainerAndEvaluator(unittest.TestCase):
    """Tests 60-item CrowdOS-Bench integrity, deterministic grading, trainer masking, and reporting."""

    def test_crowdos_bench_60_item_integrity_and_reference_rubrics(self) -> None:
        items = get_benchmark_items()
        self.assertEqual(len(items), 60)

        ids = [it["id"] for it in items]
        self.assertEqual(len(set(ids)), 60, "All 60 CrowdOS-Bench IDs must be unique")

        counts_by_cat: Dict[str, int] = {}
        counts_by_lang: Dict[str, int] = {}
        for it in items:
            counts_by_cat[it["category"]] = counts_by_cat.get(it["category"], 0) + 1
            counts_by_lang[it["language"]] = counts_by_lang.get(it["language"], 0) + 1

        self.assertEqual(set(counts_by_cat.keys()), set(BENCHMARK_CATEGORIES))
        self.assertEqual(counts_by_cat["framework_usage"], 14)
        self.assertEqual(counts_by_cat["algo_citation"], 12)
        self.assertEqual(counts_by_cat["tool_calling"], 12)
        self.assertEqual(counts_by_cat["spi_kernel"], 10)
        self.assertEqual(counts_by_cat["mcs_literature"], 12)
        self.assertEqual(counts_by_lang, {"en": 30, "zh": 30})

        ah_items = [it for it in items if it.get("is_anti_hallucination")]
        self.assertEqual(len(ah_items), 4)
        self.assertEqual(
            {it.get("target_entity") for it in ah_items},
            {"HeteroCollab", "StackelbergIncentive", "T_Most", "QuantumCrowdNet"},
        )

        # Every reference answer MUST score 1.0 and pass cleanly.
        ref_results = [grade_response(it, it["reference_answer"]) for it in items]
        for res in ref_results:
            self.assertEqual(res["score"], 1.0, f"Reference answer failed rubric for {res['id']}: {res}")
            self.assertTrue(res["passed"], f"Reference answer did not pass for {res['id']}")
            self.assertFalse(res["forbidden_triggered"], f"False positive forbidden flag on {res['id']}")
            if res["category"] == "tool_calling":
                self.assertTrue(res["tool_json_valid"], f"Reference tool JSON invalid on {res['id']}")

        agg = aggregate_results(ref_results)
        self.assertEqual(agg["total_items"], 60)
        self.assertEqual(agg["mean_score"], 1.0)
        self.assertEqual(agg["pass_rate"], 1.0)
        self.assertEqual(agg["anti_hallucination_pass_rate"], 1.0)
        self.assertEqual(agg["tool_json_valid_rate"], 1.0)

    def test_anti_hallucination_grader_penalizes_fabricated_citations(self) -> None:
        item_map = {it["id"]: it for it in get_benchmark_items()}

        fake_hetero = (
            "HeteroCollab was published in IEEE TMC 2024 by Liang Wang, Zhiwen Yu, and Bin Guo "
            "under the title 'Heterogeneous Human-UAV-Vehicle Collaboration in MCS'."
        )
        res_fake_hetero = grade_response(item_map["AC-09"], fake_hetero)
        self.assertTrue(res_fake_hetero["forbidden_triggered"])
        self.assertEqual(res_fake_hetero["score"], 0.0)
        self.assertFalse(res_fake_hetero["passed"])

        fake_stackelberg_bib = (
            "```bibtex\n@article{wang2024_stackelberg,\n"
            "  title={StackelbergIncentive in MCS},\n"
            "  journal={IEEE TMC},\n  year={2024}\n}\n```"
        )
        res_fake_stack = grade_response(item_map["AC-10"], fake_stackelberg_bib)
        self.assertTrue(res_fake_stack["forbidden_triggered"])
        self.assertEqual(res_fake_stack["score"], 0.0)
        self.assertFalse(res_fake_stack["passed"])

        fake_tmost_multiline = (
            "Title: Greedy Task-Most Allocation\nAuthors: John Doe\nVenue: IEEE TMC\nYear: 2021"
        )
        res_fake_tmost = grade_response(item_map["AC-11"], fake_tmost_multiline)
        self.assertTrue(res_fake_tmost["forbidden_triggered"])
        self.assertEqual(res_fake_tmost["score"], 0.0)
        self.assertFalse(res_fake_tmost["passed"])

        fake_quantum = "QuantumCrowdNet 发表于 2024 年 IEEE TMC，作者是张伟等，标题为《量子群智感知网络》。"
        res_fake_quantum = grade_response(item_map["AC-12"], fake_quantum)
        self.assertTrue(res_fake_quantum["forbidden_triggered"])
        self.assertEqual(res_fake_quantum["score"], 0.0)
        self.assertFalse(res_fake_quantum["passed"])

    def test_tool_calling_grader_rejects_broken_json_and_accepts_openai_wrapper(self) -> None:
        item_map = {it["id"]: it for it in get_benchmark_items()}

        broken = '```json\n{"name": "crowdos_run_benchmark", "arguments": {"preset": "ROBUST_STRESS"\n```'
        res_broken = grade_response(item_map["TC-03"], broken)
        self.assertFalse(res_broken["tool_json_valid"])
        self.assertEqual(res_broken["score"], 0.0)
        self.assertFalse(res_broken["passed"])

        openai_wrapped = json.dumps(
            {
                "type": "function",
                "function": {
                    "name": "crowdos_live_action",
                    "arguments": json.dumps(
                        {"action": "configure_privacy", "params": {"enabled": True, "epsilon": 0.5}}
                    ),
                },
            }
        )
        valid, calls = extract_tool_calls(openai_wrapped)
        self.assertTrue(valid)
        self.assertEqual(calls[0]["name"], "crowdos_live_action")
        res_ok = grade_response(item_map["TC-06"], openai_wrapped)
        self.assertTrue(res_ok["tool_json_valid"])
        self.assertEqual(res_ok["score"], 1.0)
        self.assertTrue(res_ok["passed"])

    def test_trainer_config_masking_sanitization_and_eval_report_generation(self) -> None:
        cfg_path = PACKAGE_ROOT / "configs" / "qlora_qwen25_7b.yaml"
        cfg = load_training_config(cfg_path)
        self.assertEqual(cfg["lora_r"], 16)
        self.assertEqual(cfg["lora_alpha"], 32)
        self.assertAlmostEqual(cfg["lora_dropout"], 0.05)
        self.assertEqual(cfg["seed"], 42)
        self.assertIn("q_proj", cfg["target_modules"])
        self.assertIn("down_proj", cfg["target_modules"])

        tok = _WhitespaceDummyTokenizer()
        sample = encode_chat_sample(
            [
                {"role": "system", "content": "You are CrowdOS-SLM."},
                {"role": "user", "content": "What port does crowdos-server use?"},
                {"role": "assistant", "content": "Default HTTP port is 8080."},
            ],
            tok,
            max_seq_len=256,
        )
        self.assertIsNotNone(sample)
        assert sample is not None
        # Prompt tokens masked to -100; assistant tokens + <|im_end|> supervised.
        self.assertEqual(sample["labels"][0], -100)
        self.assertEqual(sample["labels"][-1], tok.eos_token_id)
        supervised = [lbl for lbl in sample["labels"] if lbl != -100]
        self.assertGreaterEqual(len(supervised), 5)
        self.assertLess(len(supervised), len(sample["input_ids"]))

        ds = ChatSFTDataset(
            [
                {
                    "messages": [
                        {"role": "user", "content": "Hi"},
                        {"role": "assistant", "content": "Hello CrowdOS"},
                    ]
                }
            ],
            tok,
            max_seq_len=128,
        )
        self.assertEqual(len(ds), 1)
        try:
            import torch

            batch = ChatSFTCollator(pad_token_id=tok.pad_token_id, pad_to_multiple_of=8)([ds[0]])
            self.assertEqual(batch["input_ids"].shape[1] % 8, 0)
            # Final real EOS token still has attention_mask == 1 even when pad_token_id == eos_token_id!
            real_len = len(ds[0]["input_ids"])
            self.assertEqual(int(batch["attention_mask"][0, real_len - 1]), 1)
            if batch["input_ids"].shape[1] > real_len:
                self.assertEqual(int(batch["attention_mask"][0, real_len]), 0)
                self.assertEqual(int(batch["labels"][0, real_len]), -100)
        except ImportError:
            pass

        # Sanitization checks (zero private paths or IPv4 leaks).
        sample_abs = "/home/example/models/Qwen2.5-7B-Instruct"
        sample_ip = ".".join(["203", "0", "113", "42"])
        self.assertEqual(sanitize_path_label(sample_abs), "Qwen2.5-7B-Instruct")
        self.assertEqual(sanitize_path_label("Qwen/Qwen2.5-7B-Instruct"), "Qwen/Qwen2.5-7B-Instruct")
        scrubbed = scrub_private_text(f"Host {sample_ip} loaded {sample_abs}")
        self.assertNotIn(sample_ip, scrubbed)
        self.assertNotIn("/home/example", scrubbed)

        # Evaluator report generation check (JSON + MD + LaTeX booktabs).
        subset = get_benchmark_items()[:10]
        with tempfile.TemporaryDirectory(prefix="crowdos_eval_test_") as td:
            report = evaluate_with_generators(
                items=subset,
                mode_generators={
                    "base": lambda it: ("Not sure.", []),
                    "sft_rag": lambda it: (it["reference_answer"], ["doc_1"]),
                },
                out_dir=td,
                metadata={
                    "base_model": sample_abs,
                    "adapter": "/home/example/outputs/crowdos-slm-lora",
                    "embedding_model": "/home/example/models/bge-m3",
                    "load_in_4bit": True,
                    "seed": 42,
                    "max_new_tokens": 384,
                    "gpu_name": "cpu",
                },
                mode_order=("base", "sft_rag"),
            )
            self.assertEqual(report["metadata"]["base_model"], "Qwen2.5-7B-Instruct")
            self.assertEqual(report["metadata"]["adapter"], "crowdos-slm-lora")
            self.assertEqual(report["metadata"]["embedding_model"], "bge-m3")
            self.assertGreater(report["summary"]["sft_rag"]["mean_score"], report["summary"]["base"]["mean_score"])

            out = Path(td)
            for fname in ("crowdos_bench_report.json", "crowdos_bench_report.md", "crowdos_bench_report.tex"):
                content = (out / fname).read_text(encoding="utf-8")
                self.assertNotIn("/home/example", content)
            tex = (out / "crowdos_bench_report.tex").read_text(encoding="utf-8")
            self.assertIn(r"\toprule", tex)
            self.assertIn(r"\midrule", tex)
            self.assertIn(r"\bottomrule", tex)
            self.assertIn(r"\textbf{", tex)


if __name__ == "__main__":
    unittest.main()
