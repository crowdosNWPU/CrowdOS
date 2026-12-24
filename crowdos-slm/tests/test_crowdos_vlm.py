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

"""CPU unit test suite for CrowdOS-VLM v2 multimodal dataset, NL dispatch, pre-review SFT & Vision proxy."""

from __future__ import annotations

import base64
import inspect
import io
import json
from pathlib import Path
import re
import sys
import tempfile
import unittest
from typing import Any, Dict, List

from PIL import Image

PACKAGE_ROOT = Path(__file__).resolve().parents[1]
if str(PACKAGE_ROOT) not in sys.path:
    sys.path.insert(0, str(PACKAGE_ROOT))

from crowdos_slm.bench import evaluate_vlm
from crowdos_slm.bench.crowdos_vlm_bench import (
    aggregate_nl_dispatch_results,
    aggregate_vlm_results,
    extract_nl_dispatch_tool_calls,
    grade_nl_dispatch_response,
    grade_vlm_response,
    render_vlm_markdown_report,
    self_check_nl_dispatch_bench,
    self_check_vlm_bench,
)
from crowdos_slm.data.build_vlm_dataset import (
    FIELD_PHOTO_PREREVIEW_SYSTEM_PROMPT,
    HELD_OUT_SHOT_IDS,
    VLM_SYSTEM_PROMPT_EN,
    VLM_SYSTEM_PROMPT_ZH,
    build_field_photo_prereview_sft,
    build_multimodal_dataset,
    build_nl_dispatch_sft_and_bench,
)
from crowdos_slm.rag.hybrid_index import build_hybrid_index
from crowdos_slm.rag.retriever import HybridRetriever
from crowdos_slm.serve import rag_openai_proxy
from crowdos_slm.serve.rag_openai_proxy import (
    ChatCompletionRequest,
    GenerationResult,
    LocalPeftVlmGenerator,
    _ACTION_INTENT_RE,
    _caller_requests_strict_json,
    create_app,
    decode_openai_image_url,
    detect_is_qwen2_vl_model,
)
from crowdos_slm.train.train_vlm_qlora import (
    VLM_QUANT_SKIP_MODULES,
    build_assistant_only_labels,
    format_qwen2_vl_messages,
    load_vlm_config,
    resize_image_for_vlm,
)


EXACT_VLM_REVIEW_SYSTEM_PROMPT = (
    "You are CrowdOS field-collection QA reviewer. Evaluate whether the submitted photo(s) "
    "match the task title, description, and structured form answers, and check for blur, "
    "darkness, screen-recapture, or off-topic content. Respond ONLY with valid JSON: "
    '{"status":"RECOMMEND_APPROVE|NEEDS_HUMAN_REVIEW|RECOMMEND_REJECT",'
    '"score":0-100,"summary":"concise reason in Chinese","issues":["issue1"]}.'
)


def _make_png_bytes(width: int = 320, height: int = 200, color=(40, 120, 210)) -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (width, height), color=color).save(buf, format="PNG")
    return buf.getvalue()


def _norm_key(text: str) -> str:
    return re.sub(r"[\s\W_]+", "", (text or "").lower(), flags=re.UNICODE)


class TestCrowdOSVlmMultimodal(unittest.TestCase):
    """End-to-end CPU tests for CrowdOS-VLM v2 pipeline without requiring a GPU."""

    def test_vlm_dataset_builder_v17_atlas_zero_leakage_and_bench_self_check(self) -> None:
        self.assertIn("15", VLM_SYSTEM_PROMPT_ZH)
        self.assertIn("12", VLM_SYSTEM_PROMPT_ZH)
        self.assertIn("CCS_TA", VLM_SYSTEM_PROMPT_ZH)
        self.assertIn("iCrowd", VLM_SYSTEM_PROMPT_ZH)
        self.assertIn("15", VLM_SYSTEM_PROMPT_EN)
        self.assertIn("12", VLM_SYSTEM_PROMPT_EN)
        self.assertIn("ops_modal_workspaces", HELD_OUT_SHOT_IDS)

        with tempfile.TemporaryDirectory(prefix="crowdos_vlm_test_") as tmp:
            root = Path(tmp)
            atlas = root / "atlas"
            shots = atlas / "screenshots"
            shots.mkdir(parents=True, exist_ok=True)

            shot_names = (
                "ops_overview_tasks",
                "ops_dark_mode",
                "ops_modal_decompose",
                "ops_modal_bundles",
                "ops_modal_workspaces",
                "ops_crowdbot_nl_dispatch",
                "research_overview_top",
                "research_catalog_15",
                "worker_inbox_mobile",
                "worker_sensors_mobile",
            )
            for name in shot_names:
                (shots / f"{name}.png").write_bytes(_make_png_bytes(640, 400))

            manifest = {
                "version": "1.7.0",
                "screenshots": [
                    {
                        "id": "ops_overview_tasks",
                        "file": "screenshots/ops_overview_tasks.png",
                        "route": "/",
                        "workspace": "FIELD_OPS",
                        "theme": "dark",
                        "viewport": "desktop",
                        "title": "实景采集工作台首页全览",
                        "summary": "左侧全球实景地图，右侧任务发布与派单、人工审核与结单。",
                        "regions": [
                            {
                                "region_id": "btn_vlm_config",
                                "label": "AI 视觉预审配置按钮",
                                "description": "打开 VLM 自动初审弹窗，核验工人照片。",
                                "action_effect": "配置视觉大模型接口和阈值。",
                                "bbox": [100, 50, 240, 90],
                            },
                            {
                                "region_id": "btn_invite_qr",
                                "label": "扫码邀请真人按钮",
                                "description": "生成离线局域网 SVG 二维码邀人。",
                                "action_effect": "手机扫码加入 /worker。",
                                "bbox": [300, 10, 460, 44],
                            },
                        ],
                    },
                    {
                        "id": "ops_dark_mode",
                        "file": "screenshots/ops_dark_mode.png",
                        "route": "/",
                        "workspace": "FIELD_OPS",
                        "theme": "light",
                        "viewport": "desktop",
                        "title": "实景采集工作台浅色主题",
                        "summary": "浅色主题下的实景地图、任务与审核工作台。",
                        "regions": [],
                    },
                    {
                        "id": "ops_modal_decompose",
                        "file": "screenshots/ops_modal_decompose.png",
                        "route": "/",
                        "workspace": "FIELD_OPS",
                        "theme": "dark",
                        "viewport": "desktop",
                        "title": "实景任务空间分解弹窗",
                        "summary": "将大范围实景任务按空间网格拆分为多个子任务。",
                        "regions": [],
                    },
                    {
                        "id": "ops_modal_bundles",
                        "file": "screenshots/ops_modal_bundles.png",
                        "route": "/",
                        "workspace": "FIELD_OPS",
                        "theme": "dark",
                        "viewport": "desktop",
                        "title": "实景任务包组合弹窗",
                        "summary": "将多个邻近点位打包为路线任务包统一派发。",
                        "regions": [],
                    },
                    {
                        "id": "ops_modal_workspaces",
                        "file": "screenshots/ops_modal_workspaces.png",
                        "route": "/",
                        "workspace": "FIELD_OPS",
                        "theme": "dark",
                        "viewport": "desktop",
                        "title": "多工作区切换与管理弹窗",
                        "summary": "用于新建、切换并隔离不同团队的实景采集工作区。",
                        "regions": [],
                    },
                    {
                        "id": "ops_crowdbot_nl_dispatch",
                        "file": "screenshots/ops_crowdbot_nl_dispatch.png",
                        "route": "/",
                        "workspace": "FIELD_OPS",
                        "theme": "dark",
                        "viewport": "desktop",
                        "title": "CrowdBot 自然语言下发与可用工人预检",
                        "summary": "通过大白话描述校园地标任务并自动调用 12 工具完成工人预检与派单。",
                        "regions": [],
                    },
                    {
                        "id": "research_overview_top",
                        "file": "screenshots/research_overview_top.png",
                        "route": "/research",
                        "workspace": "RESEARCH",
                        "theme": "dark",
                        "viewport": "desktop",
                        "title": "科研实验平台",
                        "summary": "顶部仿真工具栏与 Geo-DP 隐私地图。",
                        "regions": [
                            {
                                "region_id": "research_tabs_nav",
                                "label": "科研实验 5 大功能标签栏",
                                "description": "横评、参数扫描、异构激励、历史留档、目录。",
                                "action_effect": "切换实验面板。",
                                "bbox": [40, 300, 600, 350],
                            }
                        ],
                    },
                    {
                        "id": "research_catalog_15",
                        "file": "screenshots/research_catalog_15.png",
                        "route": "/research",
                        "workspace": "RESEARCH",
                        "theme": "dark",
                        "viewport": "desktop",
                        "title": "15 算法与 8 篇已核验论文目录",
                        "summary": "展示 15 种调度算法，含 CCS_TA (ACM UbiComp 2015) 与 iCrowd (IEEE TMC 2016)。",
                        "regions": [],
                    },
                    {
                        "id": "worker_inbox_mobile",
                        "file": "screenshots/worker_inbox_mobile.png",
                        "route": "/worker",
                        "workspace": "WORKER",
                        "theme": "dark",
                        "viewport": "mobile",
                        "title": "手机工人采集端消息",
                        "summary": "实时推送审核通过、驳回与派单通知。",
                        "regions": [],
                    },
                    {
                        "id": "worker_sensors_mobile",
                        "file": "screenshots/worker_sensors_mobile.png",
                        "route": "/worker",
                        "workspace": "WORKER",
                        "theme": "dark",
                        "viewport": "mobile",
                        "title": "手机工人传感器实时采集面板",
                        "summary": "展示移动端 GPS 定位、环境噪音与光照传感器实时读数。",
                        "regions": [],
                    },
                ],
            }
            (atlas / "ui_atlas_manifest.json").write_text(
                json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8"
            )

            out_dir = root / "dataset"
            stats = build_multimodal_dataset(atlas_dir=atlas, output_dir=out_dir, seed=42)
            self.assertEqual(stats["bench_image_leaks"], 0)
            self.assertEqual(stats["nl_bench_prompt_leaks"], 0)
            self.assertEqual(stats["held_out_shots"], 3)  # ops_dark_mode, ops_modal_workspaces, worker_inbox_mobile
            self.assertEqual(stats["nl_dispatch_bench_total"], 10)
            self.assertGreaterEqual(stats["nl_dispatch_train_count"], 110)
            self.assertGreaterEqual(stats["nl_dispatch_val_count"], 10)
            self.assertEqual(stats["prereview_train_count"], 60)
            self.assertEqual(stats["prereview_val_count"], 6)
            self.assertGreater(stats["vlm_train_unique"], 60)
            self.assertGreater(stats["vlm_bench_total"], 5)
            self.assertGreaterEqual(stats["ui_rag_docs_added"], 11)
            self.assertGreaterEqual(stats["v2_rag_docs_added"], 5)

            # Verify ops_modal_workspaces was reserved strictly in held-out vlm_bench.jsonl
            vlm_bench_text = (out_dir / "vlm_bench.jsonl").read_text(encoding="utf-8")
            self.assertIn("vlm_bench_full_ops_modal_workspaces", vlm_bench_text)
            unified_train_text = (out_dir / "unified_train.jsonl").read_text(encoding="utf-8")
            self.assertNotIn("images/ops_modal_workspaces.png", unified_train_text)
            self.assertIn("CCS_TA", unified_train_text)
            self.assertIn("iCrowd", unified_train_text)
            self.assertIn("PaperReproRunner", unified_train_text)

            # Verify both benchmarks self-check 100%
            check_vlm = self_check_vlm_bench(out_dir / "vlm_bench.jsonl")
            self.assertEqual(check_vlm["failed"], [], f"VLM bench reference check failed: {check_vlm['failed']}")
            self.assertEqual(check_vlm["summary"]["pass_rate"], 1.0)

            self.assertTrue((out_dir / "nl_dispatch_bench.jsonl").is_file())
            check_nl = self_check_nl_dispatch_bench(out_dir / "nl_dispatch_bench.jsonl")
            self.assertEqual(check_nl["failed"], [], f"NL bench reference check failed: {check_nl['failed']}")
            self.assertEqual(check_nl["summary"]["total"], 10)
            self.assertEqual(check_nl["summary"]["passed_count"], 10)
            self.assertEqual(check_nl["summary"]["pass_rate"], 1.0)
            self.assertEqual(check_nl["summary"]["tool_json_valid_rate"], 1.0)
            self.assertEqual(check_nl["summary"]["non_hallucination_rate"], 1.0)

    def test_nl_dispatch_sft_zero_leakage_and_grader_rubrics(self) -> None:
        nl_train, nl_val, nl_bench = build_nl_dispatch_sft_and_bench(seed=42)
        self.assertGreaterEqual(len(nl_train), 110)
        self.assertGreaterEqual(len(nl_val), 10)
        self.assertEqual(len(nl_bench), 10)

        # Strict 0 normalized prompt overlap between bench and train/val
        bench_keys = {_norm_key(it["prompt"]) for it in nl_bench}
        self.assertEqual(len(bench_keys), 10)
        sft_keys = {
            _norm_key(next((m["content"] for m in row["messages"] if m["role"] == "user"), ""))
            for row in (nl_train + nl_val)
        }
        self.assertEqual(bench_keys.intersection(sft_keys), set())

        # Verify multi-turn tool-response summaries exist in SFT
        multiturn_rows = [r for r in (nl_train + nl_val) if len(r["messages"]) >= 5]
        self.assertGreaterEqual(len(multiturn_rows), 20)
        self.assertTrue(
            any("<tool_response" in m["content"] for r in multiturn_rows for m in r["messages"] if m["role"] == "user")
        )

        # 10/10 self-check on reference answers
        graded_refs = [grade_nl_dispatch_response(it, it["reference_answer"]) for it in nl_bench]
        agg = aggregate_nl_dispatch_results(graded_refs)
        self.assertEqual(agg["total"], 10)
        self.assertEqual(agg["passed_count"], 10)
        self.assertEqual(agg["mean_score"], 1.0)
        self.assertEqual(agg["tool_json_valid_rate"], 1.0)
        self.assertEqual(agg["non_hallucination_rate"], 1.0)

        # Negative grader tests: broken JSON, hallucinated tool, forbidden tool, wrong args
        nl01 = nl_bench[0]
        nl03 = nl_bench[2]  # standalone check_available_workers query forbidding create_task

        broken = grade_nl_dispatch_response(nl01, '<tool_call>{"name":"create_task","arguments":</tool_call>')
        self.assertFalse(broken["tool_json_valid"])
        self.assertFalse(broken["passed"])
        self.assertEqual(broken["score"], 0.0)

        halluc = grade_nl_dispatch_response(
            nl01,
            '<tool_call>{"name":"teleport_drone","arguments":{"landmark":"图书馆"}}</tool_call>',
        )
        self.assertTrue(halluc["tool_json_valid"])
        self.assertFalse(halluc["non_hallucination"])
        self.assertIn("teleport_drone", halluc["hallucinated_tools"])
        self.assertFalse(halluc["passed"])

        forbidden = grade_nl_dispatch_response(
            nl03,
            '<tool_call>{"name":"create_task","arguments":{"title":"x"}}</tool_call>\n'
            '<tool_call>{"name":"check_available_workers","arguments":{"landmark":"启翔湖","geofenceMeters":400,"requiredSkills":["photo","gps"]}}</tool_call>',
        )
        self.assertFalse(forbidden["non_hallucination"])
        self.assertIn("create_task", forbidden["forbidden_tool_hits"])
        self.assertFalse(forbidden["passed"])

        # OpenAI fenced JSON compatibility check
        ok_valid, ok_calls = extract_nl_dispatch_tool_calls(
            '```json\n{"type":"function","function":{"name":"check_available_workers","arguments":"{\\"landmark\\":\\"启翔湖\\",\\"geofenceMeters\\":400,\\"requiredSkills\\":[\\"camera\\",\\"gps\\"]}"}}\n```'
        )
        self.assertTrue(ok_valid)
        self.assertEqual(ok_calls[0]["name"], "check_available_workers")
        graded_openai = grade_nl_dispatch_response(
            nl03,
            '```json\n{"type":"function","function":{"name":"check_available_workers","arguments":"{\\"landmark\\":\\"启翔湖\\",\\"geofenceMeters\\":400,\\"requiredSkills\\":[\\"camera\\",\\"gps\\"]}"}}\n```',
        )
        self.assertTrue(graded_openai["passed"])
        self.assertEqual(graded_openai["score"], 1.0)

    def test_field_photo_prereview_sft_strict_json_validity(self) -> None:
        self.assertEqual(FIELD_PHOTO_PREREVIEW_SYSTEM_PROMPT, EXACT_VLM_REVIEW_SYSTEM_PROMPT)

        with tempfile.TemporaryDirectory(prefix="crowdos_prereview_test_") as tmp:
            root = Path(tmp)
            images_dir = root / "images"
            train_rows, val_rows = build_field_photo_prereview_sft(images_dir, seed=42)

            self.assertEqual(len(train_rows), 60)
            self.assertEqual(len(val_rows), 6)

            valid_statuses = {"RECOMMEND_APPROVE", "NEEDS_HUMAN_REVIEW", "RECOMMEND_REJECT"}
            seen_train_statuses = set()
            seen_val_statuses = set()

            for split_name, rows, status_set in (
                ("train", train_rows, seen_train_statuses),
                ("val", val_rows, seen_val_statuses),
            ):
                for row in rows:
                    self.assertEqual(row["modality"], "image_text")
                    self.assertEqual(row["category"], "field_photo_prereview")
                    self.assertEqual(len(row["images"]), 1)
                    img_path = root / row["images"][0]
                    self.assertTrue(img_path.is_file(), f"Missing generated PNG: {img_path}")
                    with Image.open(img_path) as im:
                        self.assertGreaterEqual(im.size[0], 224)
                        self.assertGreaterEqual(im.size[1], 224)

                    msgs = row["messages"]
                    self.assertEqual(len(msgs), 3)
                    self.assertEqual(msgs[0]["role"], "system")
                    self.assertEqual(msgs[0]["content"], EXACT_VLM_REVIEW_SYSTEM_PROMPT)
                    self.assertEqual(msgs[1]["role"], "user")
                    self.assertIn("Task Title:", msgs[1]["content"])

                    reply = msgs[2]["content"]
                    self.assertFalse(reply.startswith("```"), f"Strict JSON reply must not use markdown fences ({split_name})")
                    verdict = json.loads(reply)
                    self.assertIsInstance(verdict, dict)
                    self.assertIn(verdict["status"], valid_statuses)
                    self.assertIsInstance(verdict["score"], (int, float))
                    self.assertGreaterEqual(verdict["score"], 0)
                    self.assertLessEqual(verdict["score"], 100)
                    self.assertIsInstance(verdict["summary"], str)
                    self.assertTrue(verdict["summary"].strip())
                    self.assertIsInstance(verdict["issues"], list)
                    if verdict["status"] == "RECOMMEND_APPROVE":
                        self.assertEqual(verdict["issues"], [])
                    else:
                        self.assertGreaterEqual(len(verdict["issues"]), 1)
                    status_set.add(verdict["status"])

            self.assertEqual(seen_train_statuses, valid_statuses)
            self.assertEqual(seen_val_statuses, valid_statuses)

    def test_action_intent_re_and_strict_json_bypass_and_multiturn_tool_role(self) -> None:
        from fastapi.testclient import TestClient

        # 1. Verify plain-language CN/EN dispatch & worker availability triggers match _ACTION_INTENT_RE
        action_prompts = [
            "帮我下发一个长安校区图书馆拍照任务",
            "发一个噪音采集任务",
            "发个任务去启翔湖拍照",
            "发一项设施巡检任务",
            "布置一个教学东楼现场核查任务",
            "现在有几个可用工人在线？",
            "几个工人能接单？",
            "目前有多少工人？",
            "哪些工人具备拍照技能？",
            "启翔湖附近谁能接这个单？",
            "帮我查工人名单",
            "Please issue a task at NWPU library",
            "Post a task for campus walkway inspection",
            "How many available workers are online right now?",
            "List eligible workers for UAV patrol",
            "Run check_available_workers for task-101",
        ]
        for p in action_prompts:
            self.assertIsNotNone(_ACTION_INTENT_RE.search(p), f"Expected _ACTION_INTENT_RE match for: {p}")

        # Pure conceptual Q&A should NOT match action intent
        self.assertIsNone(_ACTION_INTENT_RE.search("什么是 CrowdOS 的 CCS_TA 论文算法？"))

        # 2. Verify _caller_requests_strict_json() on exact VlmVisualReviewService prompt
        strict_req = ChatCompletionRequest(
            model="crowdos-vlm-qwen2-vl-7b",
            messages=[
                {"role": "system", "content": EXACT_VLM_REVIEW_SYSTEM_PROMPT},
                {"role": "user", "content": "Task Title: 图书馆积水拍照\nPlease evaluate image relevance."},
            ],
        )
        self.assertTrue(_caller_requests_strict_json(strict_req))

        # 3. End-to-end FastAPI test verifying strict-JSON bypasses RAG AND tools injection,
        #    while plain-language NL dispatch preserves tools even with fast_qa_mode=True
        with tempfile.TemporaryDirectory(prefix="crowdos_strict_proxy_") as tmp:
            root = Path(tmp)
            corpus = root / "rag.jsonl"
            corpus.write_text(
                json.dumps(
                    {
                        "doc_id": "ui_ops_1",
                        "source_type": "crowdos_docs",
                        "title": "CrowdOS 实景采集指南",
                        "section": "ops",
                        "citation": "CrowdOS",
                        "text": "实景采集工作台支持 AI 视觉预审与 12 个 CrowdBot 工具。",
                        "metadata": {},
                    },
                    ensure_ascii=False,
                )
                + "\n",
                encoding="utf-8",
            )
            idx_dir = root / "idx"
            build_hybrid_index(corpus_path=corpus, output_dir=idx_dir, skip_dense=True)
            retriever = HybridRetriever.load(idx_dir, use_dense=False)

            captured_calls: List[Dict[str, Any]] = []

            class _CaptureGenerator:
                supports_multimodal = True

                def generate(self, messages: List[Dict[str, Any]], tools: Any = None, **kwargs: Any) -> GenerationResult:
                    del kwargs
                    captured_calls.append({"messages": messages, "tools": tools})
                    return GenerationResult(
                        content='{"status":"RECOMMEND_APPROVE","score":92,"summary":"画面清晰符合任务要求","issues":[]}'
                    )

            app = create_app(
                retriever=retriever,
                generator=_CaptureGenerator(),
                model_name="crowdos-vlm-qwen2-vl-7b",
                fast_qa_mode=True,
            )
            client = TestClient(app)
            sample_tools = [
                {"type": "function", "function": {"name": "create_task", "parameters": {}}},
                {"type": "function", "function": {"name": "check_available_workers", "parameters": {}}},
            ]

            # Strict-JSON VlmVisualReviewService request -> RAG bypassed AND tools stripped to None!
            r_strict = client.post(
                "/v1/chat/completions",
                json={
                    "model": "crowdos-vlm-qwen2-vl-7b",
                    "messages": [
                        {"role": "system", "content": EXACT_VLM_REVIEW_SYSTEM_PROMPT},
                        {"role": "user", "content": "Task Title: 图书馆积水巡检"},
                    ],
                    "tools": sample_tools,
                    "use_rag": True,
                },
            )
            self.assertEqual(r_strict.status_code, 200)
            body_strict = r_strict.json()
            self.assertEqual(body_strict["crowdos_rag_sources"], [])
            self.assertEqual(captured_calls[-1]["messages"][0]["content"], EXACT_VLM_REVIEW_SYSTEM_PROMPT)
            self.assertIsNone(captured_calls[-1]["tools"])
            verdict_parsed = json.loads(body_strict["choices"][0]["message"]["content"])
            self.assertEqual(verdict_parsed["status"], "RECOMMEND_APPROVE")

            # Plain-language worker availability check -> tools preserved under fast_qa_mode=True
            r_nl = client.post(
                "/v1/chat/completions",
                json={
                    "model": "crowdos-vlm-qwen2-vl-7b",
                    "messages": [{"role": "user", "content": "现在有几个可用工人能接拍照单？"}],
                    "tools": sample_tools,
                    "use_rag": True,
                },
            )
            self.assertEqual(r_nl.status_code, 200)
            self.assertEqual(captured_calls[-1]["tools"], sample_tools)

            # Conceptual Q&A -> tools skipped under fast_qa_mode=True
            r_qa = client.post(
                "/v1/chat/completions",
                json={
                    "model": "crowdos-vlm-qwen2-vl-7b",
                    "messages": [{"role": "user", "content": "什么是 CCS_TA 压缩群智感知算法？"}],
                    "tools": sample_tools,
                    "use_rag": True,
                },
            )
            self.assertEqual(r_qa.status_code, 200)
            self.assertIsNone(captured_calls[-1]["tools"])

        # 4. Verify LocalPeftVlmGenerator._prepare_qwen2_vl_inputs safely converts role="tool" & assistant tool_calls
        vlm_gen = LocalPeftVlmGenerator(base_model="Qwen/Qwen2-VL-7B-Instruct", lazy=True)
        qwen_msgs, pil_imgs = vlm_gen._prepare_qwen2_vl_inputs(
            messages=[
                {"role": "system", "content": "You are CrowdBot."},
                {"role": "user", "content": "发个图书馆拍照任务并查可用工人"},
                {
                    "role": "assistant",
                    "content": "",
                    "tool_calls": [
                        {
                            "id": "call_1",
                            "type": "function",
                            "function": {"name": "create_task", "arguments": '{"title":"图书馆拍照","landmark":"图书馆"}'},
                        },
                        {
                            "id": "call_2",
                            "type": "function",
                            "function": {"name": "check_available_workers", "arguments": '{"landmark":"图书馆"}'},
                        },
                    ],
                },
                {"role": "tool", "tool_call_id": "call_1", "name": "create_task", "content": '{"id":"t-1","success":true}'},
                {"role": "tool", "tool_call_id": "call_2", "name": "check_available_workers", "content": '{"onlineWorkers":4,"eligibleCount":2}'},
            ],
            tools=None,
        )
        self.assertEqual(pil_imgs, [])
        roles = [m["role"] for m in qwen_msgs]
        self.assertNotIn("tool", roles)
        self.assertEqual(roles, ["system", "user", "assistant", "user"])
        asst_txt = qwen_msgs[2]["content"][0]["text"]
        self.assertIn("<tool_call>", asst_txt)
        self.assertIn("create_task", asst_txt)
        self.assertIn("check_available_workers", asst_txt)
        tool_resp_txt = qwen_msgs[3]["content"][0]["text"]
        self.assertIn('<tool_response name="create_task">', tool_resp_txt)
        self.assertIn('<tool_response name="check_available_workers">', tool_resp_txt)

    def test_assistant_only_loss_masking_and_quant_skip_guard(self) -> None:
        seq = [1, 2, 3, 20, 9, 1, 4, 3, 99, 99, 5, 9, 1, 6, 3, 7, 8, 9]
        labels = build_assistant_only_labels(seq, assistant_header_ids=[1, 6, 3], im_end_id=9)
        self.assertEqual(labels[:15], [-100] * 15)
        self.assertEqual(labels[15:], [7, 8, 9])

        msgs = format_qwen2_vl_messages(
            [
                {"role": "system", "content": "sys"},
                {"role": "user", "content": "看图"},
                {"role": "assistant", "content": "这是地图"},
            ],
            num_images=1,
        )
        self.assertEqual(msgs[1]["content"][0]["type"], "image")
        self.assertEqual(msgs[1]["content"][1]["text"], "看图")

        resized = resize_image_for_vlm(Image.new("RGB", (1920, 1080)), max_pixels=602112, min_pixels=200704)
        self.assertLessEqual(resized.size[0] * resized.size[1], 650000)
        self.assertEqual(resized.size[0] % 28, 0)
        self.assertEqual(resized.size[1] % 28, 0)

        cfg = load_vlm_config(str(PACKAGE_ROOT / "configs" / "qlora_qwen2_vl_7b.yaml"))
        self.assertEqual(cfg["model_path"], "Qwen/Qwen2-VL-7B-Instruct")
        self.assertTrue(detect_is_qwen2_vl_model(cfg["model_path"]))

        # VLM_QUANT_SKIP_MODULES regression guard across trainer, evaluator, and serving proxy
        self.assertEqual(VLM_QUANT_SKIP_MODULES, ["visual", "lm_head"])
        self.assertEqual(evaluate_vlm.VLM_QUANT_SKIP_MODULES, ["visual", "lm_head"])
        self.assertEqual(rag_openai_proxy.VLM_QUANT_SKIP_MODULES, ["visual", "lm_head"])
        proxy_load_src = inspect.getsource(LocalPeftVlmGenerator.load)
        self.assertIn("VLM_QUANT_SKIP_MODULES", proxy_load_src)
        eval_src = inspect.getsource(evaluate_vlm.run_vlm_evaluation)
        self.assertIn("VLM_QUANT_SKIP_MODULES", eval_src)
        self.assertIn("nl_dispatch_comparison", eval_src)

    def test_openai_vision_proxy_preserves_images_and_rag_grounding(self) -> None:
        from fastapi.testclient import TestClient

        png_b64 = base64.b64encode(_make_png_bytes(160, 120)).decode("ascii")
        data_url = f"data:image/png;base64,{png_b64}"
        decoded = decode_openai_image_url({"url": data_url})
        self.assertEqual(decoded.size, (160, 120))

        with tempfile.TemporaryDirectory(prefix="crowdos_vlm_proxy_") as tmp:
            root = Path(tmp)
            corpus = root / "rag.jsonl"
            corpus.write_text(
                json.dumps(
                    {
                        "doc_id": "ui_ops_1",
                        "source_type": "crowdos_docs",
                        "title": "CrowdOS 实景采集工作台界面指南",
                        "section": "ui_guide/ops",
                        "citation": "crowdos-web OpsView.vue",
                        "text": "实景采集工作台顶部有 4 步闭环流程条，左侧为全球实景地图和 AI 视觉预审按钮。",
                        "metadata": {},
                    },
                    ensure_ascii=False,
                )
                + "\n",
                encoding="utf-8",
            )
            idx_dir = root / "idx"
            build_hybrid_index(corpus_path=corpus, output_dir=idx_dir, skip_dense=True)
            retriever = HybridRetriever.load(idx_dir, use_dense=False)

            captured_messages: List[Dict[str, Any]] = []

            class _MockVlmGenerator:
                supports_multimodal = True

                def generate(self, messages: List[Dict[str, Any]], **kwargs: Any) -> GenerationResult:
                    del kwargs
                    captured_messages.clear()
                    captured_messages.extend(messages)
                    return GenerationResult(content="这是 CrowdOS 实景采集工作台截图，左侧为全球实景地图。")

            app = create_app(
                retriever=retriever,
                generator=_MockVlmGenerator(),
                model_name="crowdos-vlm-qwen2-vl-7b",
            )
            client = TestClient(app)

            health = client.get("/health").json()
            self.assertEqual(health["status"], "ok")
            self.assertTrue(health["multimodal"])

            resp = client.post(
                "/v1/chat/completions",
                json={
                    "model": "crowdos-vlm-qwen2-vl-7b",
                    "messages": [
                        {
                            "role": "user",
                            "content": [
                                {"type": "text", "text": "看看截图左边是啥"},
                                {"type": "image_url", "image_url": {"url": data_url}},
                            ],
                        }
                    ],
                },
            )
            self.assertEqual(resp.status_code, 200)
            body = resp.json()
            self.assertIn("实景采集工作台", body["choices"][0]["message"]["content"])
            self.assertGreaterEqual(len(body["crowdos_rag_sources"]), 1)

            self.assertEqual(captured_messages[0]["role"], "system")
            self.assertIn("Multimodal Screenshot Grounding", captured_messages[0]["content"])
            user_content = captured_messages[1]["content"]
            self.assertIsInstance(user_content, list)
            self.assertTrue(any(p.get("type") == "image_url" for p in user_content if isinstance(p, dict)))

    def test_vlm_bench_grading_and_markdown_report_with_nl_dispatch(self) -> None:
        item = {
            "id": "probe_1",
            "category": "ui_anti_hallucination",
            "language": "zh",
            "required_keyword_groups": [["不存在", "不是"], ["CrowdOS"]],
            "forbidden_keywords": ["点击挖矿"],
            "is_anti_hallucination": True,
        }
        good = grade_vlm_response(item, "截图中不存在该功能，这只是 CrowdOS 实景采集工作台。")
        bad = grade_vlm_response(item, "你可以点击挖矿按钮开始配置。")
        self.assertTrue(good["passed"])
        self.assertFalse(bad["passed"])
        agg = aggregate_vlm_results([good, bad])
        self.assertEqual(agg["anti_hallucination_rate"], 0.5)

        nl_agg = aggregate_nl_dispatch_results(
            [
                {
                    "id": "NL-01",
                    "category": "nl_landmark_photo_dispatch",
                    "score": 1.0,
                    "passed": True,
                    "tool_json_valid": True,
                    "tool_name_match_rate": 1.0,
                    "arg_match_rate": 1.0,
                    "non_hallucination": True,
                }
            ]
        )
        md = render_vlm_markdown_report(
            {
                "base_model": "Qwen2-VL-7B-Instruct",
                "bench_total": 2,
                "seed": 42,
                "modes": {"sft_rag": {"summary": agg, "avg_latency_sec": 3.21}},
                "nl_dispatch_comparison": {
                    "bench_total": 1,
                    "modes": {"sft_rag": {"summary": nl_agg, "avg_latency_sec": 2.45}},
                },
            }
        )
        self.assertIn("CrowdOS-VLM-Bench", md)
        self.assertIn("sft_rag", md)
        self.assertIn("Plain-Language NL Task Dispatch", md)
        self.assertIn("100.0%", md)


if __name__ == "__main__":
    unittest.main()
