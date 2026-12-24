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

"""CPU unit test suite for CrowdOS-VLM multimodal dataset, trainer masking, bench & Vision proxy."""

from __future__ import annotations

import base64
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from typing import Any, Dict, List

from PIL import Image

PACKAGE_ROOT = Path(__file__).resolve().parents[1]
if str(PACKAGE_ROOT) not in sys.path:
    sys.path.insert(0, str(PACKAGE_ROOT))

from crowdos_slm.bench.crowdos_vlm_bench import (
    aggregate_vlm_results,
    grade_vlm_response,
    render_vlm_markdown_report,
    self_check_vlm_bench,
)
from crowdos_slm.data.build_vlm_dataset import build_multimodal_dataset
from crowdos_slm.rag.hybrid_index import build_hybrid_index
from crowdos_slm.rag.retriever import HybridRetriever
from crowdos_slm.serve.rag_openai_proxy import (
    GenerationResult,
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


def _make_png_bytes(width: int = 320, height: int = 200, color=(40, 120, 210)) -> bytes:
    buf = io.BytesIO()
    Image.new("RGB", (width, height), color=color).save(buf, format="PNG")
    return buf.getvalue()


class TestCrowdOSVlmMultimodal(unittest.TestCase):
    """End-to-end CPU tests for CrowdOS-VLM pipeline without requiring a GPU."""

    def test_vlm_dataset_builder_zero_leakage_and_bench_self_check(self) -> None:
        with tempfile.TemporaryDirectory(prefix="crowdos_vlm_test_") as tmp:
            root = Path(tmp)
            atlas = root / "atlas"
            shots = atlas / "screenshots"
            shots.mkdir(parents=True, exist_ok=True)

            for name in ("ops_overview_tasks", "ops_dark_mode", "research_overview_top", "worker_inbox_mobile"):
                (shots / f"{name}.png").write_bytes(_make_png_bytes(640, 400))

            manifest = {
                "version": "1.4.0",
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
                ],
            }
            (atlas / "ui_atlas_manifest.json").write_text(
                json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8"
            )

            out_dir = root / "dataset"
            stats = build_multimodal_dataset(atlas_dir=atlas, output_dir=out_dir, seed=42)
            self.assertEqual(stats["bench_image_leaks"], 0)
            self.assertGreater(stats["vlm_train_unique"], 5)
            self.assertGreater(stats["vlm_bench_total"], 5)
            self.assertGreaterEqual(stats["ui_rag_docs_added"], 5)

            check = self_check_vlm_bench(out_dir / "vlm_bench.jsonl")
            self.assertEqual(check["failed"], [], f"Bench reference check failed: {check['failed']}")
            self.assertEqual(check["summary"]["pass_rate"], 1.0)

    def test_assistant_only_loss_masking_and_message_formatting(self) -> None:
        # Tokens: [<|im_start|>=1, system=2, \n=3, ... <|im_end|>=9, <|im_start|>=1, user=4, \n=3, img_pad=99, 99, hi=5, <|im_end|>=9, <|im_start|>=1, assistant=6, \n=3, ans1=7, ans2=8, <|im_end|>=9]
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
        self.assertIn("visual", VLM_QUANT_SKIP_MODULES)
        self.assertIn("lm_head", VLM_QUANT_SKIP_MODULES)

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

            # Verify RAG grounding injected visual rule AND preserved the image_url block verbatim!
            self.assertEqual(captured_messages[0]["role"], "system")
            self.assertIn("Multimodal Screenshot Grounding", captured_messages[0]["content"])
            user_content = captured_messages[1]["content"]
            self.assertIsInstance(user_content, list)
            self.assertTrue(any(p.get("type") == "image_url" for p in user_content if isinstance(p, dict)))

    def test_vlm_bench_grading_and_markdown_report(self) -> None:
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
        md = render_vlm_markdown_report(
            {
                "base_model": "Qwen2-VL-7B-Instruct",
                "bench_total": 2,
                "seed": 42,
                "modes": {"sft_rag": {"summary": agg, "avg_latency_sec": 3.21}},
            }
        )
        self.assertIn("CrowdOS-VLM-Bench", md)
        self.assertIn("sft_rag", md)


if __name__ == "__main__":
    unittest.main()
