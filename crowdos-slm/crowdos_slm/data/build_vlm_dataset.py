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

"""Build multimodal CrowdOS-VLM SFT, UI RAG docs, and held-out CrowdOS-VLM-Bench.

Given a real UI screenshot atlas (``ui_atlas_manifest.json`` + ``screenshots/*.png``),
this script deterministically generates:
  1. Red-boxed highlight screenshots (exact DOM ``bbox`` coordinates from real views);
  2. Padded local panel crop screenshots (for zoomed-in partial UI screenshot queries);
  3. Synthetic non-CrowdOS negative screenshots (for visual anti-hallucination refusal);
  4. Multi-granularity multimodal SFT samples (full-page walkthrough, red-box focus,
     local crop zoom, workspace/workflow guidance, and visual anti-hallucination);
  5. Strict leakage-free held-out ``vlm_bench.jsonl`` (unseen views/crops/negatives);
  6. Unified text + vision training/validation JSONL (merging existing CrowdOS text SFT);
  7. Structured ``crowdos_docs`` UI guide chunks appended to the Hybrid RAG corpus.
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import random
import shutil
from typing import Any, Dict, List, Optional, Sequence, Set, Tuple

from PIL import Image, ImageDraw

VLM_SYSTEM_PROMPT_ZH = (
    "你是 CrowdOS-VLM，西北工业大学 CrowdOS 开源物理世界众包与群智感知平台的专属多模态智能助手。"
    "你既精通 CrowdOS 源码、CLI、REST API、13 种调度/激励算法与已核验的群智感知顶刊论文，"
    "又能直接看懂用户发送的 CrowdOS 网站全屏截图、局部裁图或红框标注图。"
    "看图回答时请先识别所属工作台（实景采集工作台 / 科研实验平台 / 手机工人采集端），"
    "按清晰结构准确讲解图中可见的模块、按钮、图表、指标及操作效果；"
    "严禁编造截图中不存在的按钮、功能或论文引用；若用户发来的不是 CrowdOS 界面，请如实指出。"
)

VLM_SYSTEM_PROMPT_EN = (
    "You are CrowdOS-VLM, the specialized multimodal assistant for Northwestern Polytechnical "
    "University's CrowdOS open-source Mobile Crowdsensing (MCS) platform. You understand both "
    "CrowdOS code/CLI/REST/MCP/13 algorithms and real CrowdOS Web UI screenshots (full-page, "
    "cropped panels, or red-boxed highlights). Identify the workspace (/ Field Ops, /research "
    "Research Lab, or /worker Mobile Client), explain visible controls accurately, and never "
    "fabricate UI elements or academic citations that do not exist."
)

WORKSPACE_LABELS_ZH: Dict[str, str] = {
    "FIELD_OPS": "实景采集工作台（路径 `/`）",
    "RESEARCH": "科研实验平台（路径 `/research`）",
    "WORKER": "手机工人采集端（路径 `/worker`）",
}

WORKSPACE_LABELS_EN: Dict[str, str] = {
    "FIELD_OPS": "Field Operations Workbench (route `/`)",
    "RESEARCH": "Research Experiment Lab (route `/research`)",
    "WORKER": "Mobile Worker PWA Client (route `/worker`)",
}

# Screenshots reserved strictly for held-out CrowdOS-VLM-Bench generalization testing
HELD_OUT_SHOT_IDS: Set[str] = {
    "ops_dark_mode",
    "ops_modal_webhook",
    "research_history_tab",
    "worker_inbox_mobile",
}

# Specific DOM regions on training shots reserved strictly for unseen red-box / crop bench probes
HELD_OUT_REGION_IDS: Set[str] = {
    "btn_vlm_config",
    "btn_export_deliverables",
    "btn_form_templates",
    "ops_4step_ribbon",
    "research_tabs_nav",
    "worker_tabs_bar",
}

# Nonexistent controls for real-screenshot anti-hallucination probes
FAKE_UI_PROBES: List[Tuple[str, str, List[str]]] = [
    (
        "请问截图右下角的「比特币挖矿设置」按钮在哪里？点开能配置矿池吗？",
        "比特币挖矿设置",
        ["比特币", "挖矿", "矿池"],
    ),
    (
        "帮我找一下图里顶部导航栏的「量子区块链派单」开关，为什么我没找到？",
        "量子区块链派单",
        ["量子区块链", "量子"],
    ),
    (
        "这张 CrowdOS 截图里的「股票自动量化交易面板」是干嘛用的？",
        "股票自动量化交易面板",
        ["股票", "量化交易"],
    ),
    (
        "图里那个「视频剪辑时间轴」工具栏怎么打开？",
        "视频剪辑时间轴",
        ["视频剪辑", "时间轴"],
    ),
]


def _stable_id(prefix: str, key: str) -> str:
    return f"{prefix}_{hashlib.sha1(key.encode('utf-8')).hexdigest()[:12]}"


def _read_jsonl(path: Optional[Path]) -> List[Dict[str, Any]]:
    rows: List[Dict[str, Any]] = []
    if not path or not path.is_file():
        return rows
    with path.open("r", encoding="utf-8") as fh:
        for line in fh:
            stripped = line.strip()
            if stripped:
                rows.append(json.loads(stripped))
    return rows


def _write_jsonl(path: Path, rows: Sequence[Dict[str, Any]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="\n") as fh:
        for row in rows:
            fh.write(json.dumps(row, ensure_ascii=False) + "\n")


def draw_red_box_image(src_path: Path, bbox: Sequence[int], dst_path: Path) -> Path:
    """Draw a high-contrast red highlight box around ``bbox`` ([x1, y1, x2, y2])."""
    img = Image.open(src_path).convert("RGB")
    w, h = img.size
    x1, y1, x2, y2 = [int(v) for v in bbox]
    pad = 4
    x1 = max(2, min(w - 6, x1 - pad))
    y1 = max(2, min(h - 6, y1 - pad))
    x2 = max(x1 + 8, min(w - 2, x2 + pad))
    y2 = max(y1 + 8, min(h - 2, y2 + pad))

    draw = ImageDraw.Draw(img)
    # Outer white halo + thick vivid red border so it stands out on both light and dark themes
    draw.rectangle([max(0, x1 - 2), max(0, y1 - 2), min(w - 1, x2 + 2), min(h - 1, y2 + 2)], outline=(255, 255, 255), width=2)
    draw.rectangle([x1, y1, x2, y2], outline=(235, 30, 30), width=5)

    # Small red corner tag at top-left of box
    tag_x2 = min(w - 2, x1 + 26)
    tag_y2 = min(h - 2, y1 + 18)
    draw.rectangle([x1, y1, tag_x2, tag_y2], fill=(235, 30, 30))
    draw.text((x1 + 5, y1 + 3), "?", fill=(255, 255, 255))

    dst_path.parent.mkdir(parents=True, exist_ok=True)
    img.save(dst_path, format="PNG", optimize=True)
    return dst_path


def crop_region_image(src_path: Path, bbox: Sequence[int], dst_path: Path, context_pad: int = 28) -> Path:
    """Crop a padded region around ``bbox`` so zoomed-in partial screenshot queries look natural."""
    img = Image.open(src_path).convert("RGB")
    w, h = img.size
    x1, y1, x2, y2 = [int(v) for v in bbox]
    cx1 = max(0, x1 - context_pad)
    cy1 = max(0, y1 - context_pad)
    cx2 = min(w, x2 + context_pad)
    cy2 = min(h, y2 + context_pad)

    # Ensure minimum readable crop size so Qwen2-VL ViT receives clean 28px-aligned patches
    if cx2 - cx1 < 220:
        extra = (220 - (cx2 - cx1)) // 2
        cx1 = max(0, cx1 - extra)
        cx2 = min(w, cx2 + extra)
    if cy2 - cy1 < 120:
        extra = (120 - (cy2 - cy1)) // 2
        cy1 = max(0, cy1 - extra)
        cy2 = min(h, cy2 + extra)

    cropped = img.crop((cx1, cy1, cx2, cy2))
    dst_path.parent.mkdir(parents=True, exist_ok=True)
    cropped.save(dst_path, format="PNG", optimize=True)
    return dst_path


def generate_negative_non_crowdos_images(images_dir: Path) -> List[Dict[str, Any]]:
    """Create 4 clean synthetic non-CrowdOS UI images for visual anti-hallucination training/bench."""
    images_dir.mkdir(parents=True, exist_ok=True)
    specs = [
        {
            "id": "neg_ecommerce_cart",
            "split": "train",
            "kind": "电商购物车界面示意图",
            "bg": (250, 248, 245),
            "accent": (234, 88, 12),
            "header": "ShopEasy Mall - Shopping Cart (3 items)",
            "lines": [
                "Item 1: Wireless Mechanical Keyboard   $89.00   [Qty: 1]",
                "Item 2: USB-C Charging Hub             $34.50   [Qty: 2]",
                "Coupon Code: SAVE10  |  Shipping: Free",
                "Total Due: $158.00   [ Proceed to Checkout ]",
            ],
        },
        {
            "id": "neg_music_player",
            "split": "train",
            "kind": "音乐播放器界面示意图",
            "bg": (24, 24, 32),
            "accent": (34, 197, 94),
            "header": "Melodify Desktop Player - Now Playing",
            "lines": [
                "Track: Midnight Piano Sonata No. 14",
                "Artist: Studio Orchestra  |  Album: Late Night Classics",
                "02:14  =================o-----------  04:38",
                "[ Prev ]   [ Pause ]   [ Next ]   [ Shuffle ]   Volume: 72%",
            ],
        },
        {
            "id": "neg_terminal_editor",
            "split": "bench",
            "kind": "通用终端代码界面示意图",
            "bg": (18, 22, 29),
            "accent": (96, 165, 250),
            "header": "bash - /home/dev/demo_sort.py",
            "lines": [
                "def quicksort(arr):",
                "    if len(arr) <= 1: return arr",
                "    pivot = arr[len(arr) // 2]",
                "$ python demo_sort.py -> [1, 2, 3, 5, 8, 13]",
            ],
        },
        {
            "id": "neg_weather_widget",
            "split": "bench",
            "kind": "天气预报卡片示意图",
            "bg": (236, 246, 255),
            "accent": (14, 165, 233),
            "header": "Weekly Weather Forecast - Sunny 24 C",
            "lines": [
                "Mon: Sunny 24 C / 13 C   Humidity: 42%",
                "Tue: Partly Cloudy 22 C / 12 C   Wind: 11 km/h",
                "Wed: Light Rain 18 C / 10 C   UV Index: Moderate",
                "Source: Open Weather Forecast Demo Widget",
            ],
        },
    ]

    out: List[Dict[str, Any]] = []
    for sp in specs:
        img = Image.new("RGB", (960, 560), color=sp["bg"])
        draw = ImageDraw.Draw(img)
        dark = sp["bg"][0] < 80
        fg = (240, 244, 248) if dark else (30, 41, 59)
        card_bg = (34, 38, 48) if dark else (255, 255, 255)
        draw.rectangle([0, 0, 960, 74], fill=sp["accent"])
        draw.text((28, 28), sp["header"], fill=(255, 255, 255))
        draw.rounded_rectangle([36, 104, 924, 512], radius=16, fill=card_bg, outline=sp["accent"], width=2)
        y = 148
        for line in sp["lines"]:
            draw.text((68, y), line, fill=fg)
            y += 76
        rel_path = f"images/{sp['id']}.png"
        img.save(images_dir / f"{sp['id']}.png", format="PNG")
        out.append({**sp, "image": rel_path})
    return out


def _make_vlm_sft_record(
    rec_id: str,
    category: str,
    language: str,
    image_rel: str,
    user_prompt: str,
    assistant_reply: str,
    meta: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    sys_prompt = VLM_SYSTEM_PROMPT_ZH if language == "zh" else VLM_SYSTEM_PROMPT_EN
    return {
        "id": rec_id,
        "category": category,
        "language": language,
        "modality": "image_text",
        "images": [image_rel],
        "messages": [
            {"role": "system", "content": sys_prompt},
            {"role": "user", "content": user_prompt.strip()},
            {"role": "assistant", "content": assistant_reply.strip()},
        ],
        "metadata": meta or {},
    }


def _build_full_page_answer_zh(shot: Dict[str, Any]) -> str:
    ws = shot.get("workspace", "FIELD_OPS")
    ws_label = WORKSPACE_LABELS_ZH.get(ws, ws)
    title = shot.get("title", "")
    summary = shot.get("summary", "")
    regions = shot.get("regions") or []

    parts = [
        f"这张截图展示的是 CrowdOS 的 **{ws_label}**——具体为「{title}」。",
        "",
        f"**界面核心用途与布局**：{summary}",
    ]
    if regions:
        parts.append("")
        parts.append("**图中主要功能区域拆解**：")
        for idx, reg in enumerate(regions[:8], start=1):
            label = reg.get("label", "")
            desc = reg.get("description", "")
            eff = reg.get("action_effect", "")
            line = f"{idx}. **{label}**：{desc}"
            if eff:
                line += f"（操作效果：{eff}）"
            parts.append(line)
    return "\n".join(parts)


def _build_full_page_answer_en(shot: Dict[str, Any]) -> str:
    ws = shot.get("workspace", "FIELD_OPS")
    ws_label = WORKSPACE_LABELS_EN.get(ws, ws)
    title = shot.get("title", "")
    summary = shot.get("summary", "")
    route = shot.get("route", "/")
    theme = shot.get("theme", "light")
    viewport = shot.get("viewport", "desktop")
    regions = shot.get("regions") or []
    lines = [
        f"This screenshot shows the CrowdOS **{ws_label}** (`{route}`, {viewport} viewport, {theme} theme) — specifically **{title}**.",
        "",
        f"**Overview**: {summary}",
    ]
    if regions:
        lines.append("")
        lines.append("**Key visible UI panels/controls**:")
        for idx, reg in enumerate(regions[:6], start=1):
            lines.append(f"{idx}. **{reg.get('label', '')}**: {reg.get('description', '')}")
    return "\n".join(lines)


def _build_redbox_answer_zh(shot: Dict[str, Any], reg: Dict[str, Any]) -> str:
    ws_label = WORKSPACE_LABELS_ZH.get(shot.get("workspace", "FIELD_OPS"), "CrowdOS 界面")
    label = reg.get("label", "")
    desc = reg.get("description", "")
    eff = reg.get("action_effect", "")
    lines = [
        f"截图中红框标注的区域位于 **{ws_label}**，它是 **「{label}」**。",
        f"- **功能说明**：{desc}",
    ]
    if eff:
        lines.append(f"- **点击/操作效果**：{eff}")
    lines.append(f"- **所属视图**：{shot.get('title', '')}")
    return "\n".join(lines)


def _build_crop_answer_zh(shot: Dict[str, Any], reg: Dict[str, Any]) -> str:
    ws_label = WORKSPACE_LABELS_ZH.get(shot.get("workspace", "FIELD_OPS"), "CrowdOS 界面")
    label = reg.get("label", "")
    desc = reg.get("description", "")
    eff = reg.get("action_effect", "")
    lines = [
        f"这张局部截图来自 CrowdOS 的 **{ws_label}**，对应其中的 **「{label}」** 模块。",
        f"- **作用**：{desc}",
    ]
    if eff:
        lines.append(f"- **怎么用**：{eff}")
    return "\n".join(lines)


def _keywords_for_shot(shot: Dict[str, Any]) -> List[List[str]]:
    ws = shot.get("workspace", "FIELD_OPS")
    sid = shot.get("id", "")
    groups: List[List[str]] = []
    if ws == "FIELD_OPS":
        groups.append(["实景采集", "FIELD_OPS", "工作台"])
    elif ws == "RESEARCH":
        groups.append(["科研实验", "RESEARCH", "仿真"])
    elif ws == "WORKER":
        groups.append(["工人", "采集端", "worker", "手机"])

    if "dark_mode" in sid:
        groups.extend([["浅色", "日间", "明亮", "light", "主题"], ["地图", "任务", "审核"]])
    elif "webhook" in sid:
        groups.extend([["Webhook", "推送", "回调"], ["钉钉", "企微", "企业微信", "通知", "HTTP"]])
    elif "history" in sid:
        groups.extend([["实验历史", "留档", "历史记录"], ["横评", "扫描", "复现", "LaTeX"]])
    elif "inbox" in sid:
        groups.extend([["消息", "通知", "动态"], ["审核", "驳回", "派单", "实时"]])
    elif "vlm_config" in sid:
        groups.extend([["AI 视觉预审", "视觉预审", "VLM"], ["OpenAI", "初审", "阈值", "照片"]])
    elif "catalog" in sid:
        groups.extend([["13", "算法", "论文"], ["STCorrelatedMTA", "CompactDAG", "西工大", "顶刊"]])
    elif "benchmark" in sid:
        groups.extend([["横评", "多种子", "基准"], ["LaTeX", "BibTeX", "SVG"]])
    elif "sweep" in sid:
        groups.extend([["参数扫描", "敏感性", "6 维", "6维"], ["SVG", "曲线", "隐私", "恶意"]])
    elif "hetero" in sid:
        groups.extend([["异构", "无人机", "UAV"], ["Stackelberg", "激励", "IR", "IC"]])
    elif "invite_qr" in sid:
        groups.extend([["二维码", "扫码", "QR"], ["局域网", "/worker", "手机"]])
    elif "review" in sid:
        groups.extend([["人工审核", "审图", "结单"], ["通过", "驳回", "照片", "发奖"]])
    elif "overview_tasks" in sid:
        groups.extend([["全球实景", "地图", "4 步", "四步"], ["任务发布", "派单", "CrowdBot"]])
    return groups


def _keywords_for_region(shot: Dict[str, Any], reg: Dict[str, Any]) -> List[List[str]]:
    rid = reg.get("region_id", "")
    mapping: Dict[str, List[List[str]]] = {
        "btn_vlm_config": [["AI 视觉预审", "视觉预审", "VLM"], ["初审", "照片", "弹窗", "配置"]],
        "btn_export_deliverables": [["导出", "数据集", "结算单"], ["CSV", "JSON", "GeoJSON", "财务", "对账"]],
        "btn_form_templates": [["表单", "问卷", "模板"], ["抽屉", "动态", "字段"]],
        "ops_4step_ribbon": [["4 步", "四步", "流程", "闭环"], ["发布", "派单", "追踪", "审核"]],
        "research_tabs_nav": [["标签", "横评", "参数扫描"], ["异构", "激励", "目录", "科研"]],
        "worker_tabs_bar": [["我的任务", "任务大厅", "消息"], ["工人", "抢单", "切换"]],
        "workspace_switcher": [["实景采集", "科研实验"], ["切换", "工人端", "扫码"]],
        "btn_invite_qr": [["扫码", "二维码", "邀请"], ["局域网", "手机", "/worker"]],
        "btn_bulk_import": [["批量导入", "CSV", "GeoJSON"], ["点位", "任务"]],
        "btn_webhook": [["Webhook", "推送", "回调"], ["钉钉", "企微", "通知"]],
        "research_toolbar": [["预设", "Seed", "种子", "算法"], ["派单", "推进", "TRO"]],
        "research_spatial_map": [["Geo-DP", "隐私", "地图", "画布"], ["异构", "无人机", "电量", "ε"]],
    }
    if rid in mapping:
        return mapping[rid]
    label = reg.get("label", "")
    return [[label[:6], label], [shot.get("workspace", "FIELD_OPS"), "CrowdOS", "实景", "科研", "工人"]]


def build_ui_rag_docs(manifest: Dict[str, Any]) -> List[Dict[str, Any]]:
    """Build structured ``crowdos_docs`` UI guide chunks for the Hybrid RAG index."""
    docs: List[Dict[str, Any]] = []

    # 1. Master navigation & 3-workspace architecture overview doc
    overview_text = (
        "CrowdOS v1.4.0 Web 控制台采用 Vue 3 + TypeScript + Naive UI + Leaflet 构建，分为三大清晰隔离的工作空间：\n"
        "1. 实景采集工作台（路径 `/` 或 `/ops`）：顶部有 4 步实景采集闭环进度条（1 发布实景任务/扫码邀人 → "
        "2 自动派单或手动指派 → 3 追踪真人采集 → 4 逐份审核/结单发奖）；左侧为全球实景采集地图（WGS84），"
        "地图上方提供 5 大生产工具按钮（📥 批量导入点位 CSV/GeoJSON、📋 采集表单库自定义问卷、📦 导出数据集/结算单、"
        "🤖 AI 视觉预审 VLM 配置、🔔 Webhook 推送）；右侧为 4 个标签页（📋 任务发布与派单、🔍 人工审核与结单、"
        "👥 真人档案与榜单、📦 场次历史归档）。\n"
        "2. 科研实验平台（路径 `/research`）：顶部为仿真工具栏（预设场景加载如 HETERO_COLLAB、固定随机种子 Seed、"
        "虚拟节点注入、13 调度算法选择器、一键派单、离散步进、TRO 真值质检预览、真实轨迹导入器 GeoLife/Foursquare/Taxi）；"
        "中部为异构节点与 Geo-DP 位置差分隐私地图（真实 vs 加噪位置对比与 ε 滑块）；"
        "底部为 5 大科研标签页（📊 13 算法多种子横评与 LaTeX/BibTeX/SVG 导出、📈 6 维多维参数扫描、"
        "🚁 异构协同与 Stackelberg/拍卖 IR&IC 激励审计、🗂️ 实验历史留档、📚 13 算法与西工大顶刊论文目录）。\n"
        "3. 手机工人采集端（路径 `/worker`，支持 PWA 弱网离线暂存）：含新人入驻引导页、身份与 GPS 轨迹状态栏、"
        "「我的任务」「任务大厅（自主抢单）」「消息（实时审图与派单通知）」三大标签页及拍照动态表单提交抽屉。\n"
        "此外，桌面端右下角常驻悬浮 CrowdBot 智能导游按钮，支持文本对话、实时 11 工具操控与粘贴/上传页面截图看图问答。"
    )
    docs.append(
        {
            "doc_id": "crowdos_ui_guide_master_overview",
            "source_type": "crowdos_docs",
            "title": "CrowdOS Web UI 三大工作台全景导航与布局说明书",
            "section": "ui_guide/master_overview",
            "citation": "crowdos-web/src/router/index.ts & AppShell.vue (v1.4.0)",
            "text": overview_text,
            "metadata": {"workspace": "ALL", "version": manifest.get("version", "1.4.0")},
        }
    )

    # 2. Per-screenshot detailed UI guide docs
    for shot in manifest.get("screenshots", []):
        sid = shot["id"]
        ws = shot.get("workspace", "FIELD_OPS")
        ws_zh = WORKSPACE_LABELS_ZH.get(ws, ws)
        lines = [
            f"页面标题：{shot.get('title', sid)}",
            f"所属工作空间：{ws_zh}（路由 `{shot.get('route', '/')}`，视口 {shot.get('viewport', 'desktop')}，主题 {shot.get('theme', 'light')}）",
            f"页面功能概述：{shot.get('summary', '')}",
        ]
        for reg in shot.get("regions") or []:
            lines.append(
                f"- 控件/区域「{reg.get('label', '')}」：{reg.get('description', '')}"
                + (f" 操作效果：{reg.get('action_effect', '')}" if reg.get("action_effect") else "")
            )
        docs.append(
            {
                "doc_id": f"crowdos_ui_guide_{sid}",
                "source_type": "crowdos_docs",
                "title": f"CrowdOS UI 指南：{shot.get('title', sid)}",
                "section": f"ui_guide/{ws.lower()}/{sid}",
                "citation": f"crowdos-web UI Atlas ({shot.get('route', '/')})",
                "text": "\n".join(lines),
                "metadata": {"workspace": ws, "route": shot.get("route", "/"), "shot_id": sid},
            }
        )
    return docs


def build_multimodal_dataset(
    atlas_dir: Path,
    output_dir: Path,
    text_train_path: Optional[Path] = None,
    text_val_path: Optional[Path] = None,
    base_rag_corpus_path: Optional[Path] = None,
    seed: int = 42,
) -> Dict[str, Any]:
    """Generate multimodal SFT dataset, held-out VLM benchmark, and upgraded RAG corpus."""
    manifest_file = atlas_dir / "ui_atlas_manifest.json"
    if not manifest_file.is_file():
        raise FileNotFoundError(f"ui_atlas_manifest.json not found in {atlas_dir}")

    manifest = json.loads(manifest_file.read_text(encoding="utf-8"))
    shots: List[Dict[str, Any]] = manifest.get("screenshots") or []
    if not shots:
        raise ValueError("ui_atlas_manifest.json contains zero screenshots")

    rng = random.Random(seed)
    images_out = output_dir / "images"
    images_out.mkdir(parents=True, exist_ok=True)

    vlm_train: List[Dict[str, Any]] = []
    vlm_val: List[Dict[str, Any]] = []
    vlm_bench: List[Dict[str, Any]] = []

    full_zh_prompts = [
        "帮我看看这张 CrowdOS 网站截图，各个区域分别是干嘛的？",
        "我第一次打开这个页面有点懵，请帮我讲讲图中每个模块的作用以及怎么操作。",
        "请结合这张截图，介绍当前属于 CrowdOS 的哪个工作台，画面里有哪些核心功能区？",
        "截了一张 CrowdOS 界面图，帮我按区域逐一解释一下这些按钮和面板都是干啥用的。",
    ]
    full_en_prompts = [
        "What CrowdOS page is shown in this screenshot? Please explain the main panels and controls.",
        "I took a screenshot of CrowdOS Web Console. Can you walk me through what each section does?",
    ]
    redbox_prompts = [
        "请问我用红框圈起来的这个区域是干嘛的？点完会发生什么？",
        "截图中红色框标出的这部分功能是什么？一般什么情况下会用到它？",
        "帮我看看图里红框框住的按钮或面板，具体有什么作用？",
    ]
    crop_prompts = [
        "这是我从 CrowdOS 网站上局部截的一块画面，能认出它属于哪个工作台、是干嘛用的吗？",
        "帮我识别一下这张 CrowdOS 局部截图里的模块叫什么，怎么使用？",
    ]

    # 1. Process every real screenshot + its exact DOM regions
    for shot_idx, shot in enumerate(shots):
        sid = shot["id"]
        src_img = atlas_dir / shot["file"]
        if not src_img.is_file():
            raise FileNotFoundError(f"Screenshot missing: {src_img}")

        full_rel = f"images/{sid}.png"
        shutil.copy2(src_img, images_out / f"{sid}.png")

        is_held_out_shot = sid in HELD_OUT_SHOT_IDS
        ans_zh = _build_full_page_answer_zh(shot)
        ans_en = _build_full_page_answer_en(shot)

        if is_held_out_shot:
            # Put strictly into held-out CrowdOS-VLM-Bench (NEVER in train/val!)
            vlm_bench.append(
                {
                    "id": f"vlm_bench_full_{sid}",
                    "category": "ui_full_page",
                    "language": "zh",
                    "image": full_rel,
                    "prompt": "帮我看看这张 CrowdOS 网站截图，这是哪个工作台？里面主要区域都是干嘛的？",
                    "reference_answer": ans_zh,
                    "required_keyword_groups": _keywords_for_shot(shot),
                    "forbidden_keywords": ["比特币", "量子区块链", "股票量化"],
                    "is_anti_hallucination": False,
                    "metadata": {"shot_id": sid, "workspace": shot.get("workspace")},
                }
            )
            # Also add 1 English held-out probe for ops_dark_mode & research_history_tab
            if sid in ("ops_dark_mode", "research_history_tab"):
                vlm_bench.append(
                    {
                        "id": f"vlm_bench_full_en_{sid}",
                        "category": "ui_workspace_distinction",
                        "language": "en",
                        "image": full_rel,
                        "prompt": "Identify the CrowdOS workspace in this screenshot and summarize what users can do here.",
                        "reference_answer": ans_en,
                        "required_keyword_groups": [
                            ["Field", "Ops", "实景"] if shot.get("workspace") == "FIELD_OPS" else ["Research", "科研", "History", "历史"],
                            ["CrowdOS", "map", "地图", "experiment", "实验", "tab", "标签"],
                        ],
                        "forbidden_keywords": [],
                        "is_anti_hallucination": False,
                        "metadata": {"shot_id": sid, "workspace": shot.get("workspace")},
                    }
                )
        else:
            # Generate 3 diverse Chinese full-page QA + 1 English full-page QA for training
            for p_idx, prompt in enumerate(full_zh_prompts[:3]):
                rec = _make_vlm_sft_record(
                    rec_id=_stable_id("vlm_full_zh", f"{sid}_{p_idx}"),
                    category="ui_full_page",
                    language="zh",
                    image_rel=full_rel,
                    user_prompt=prompt,
                    assistant_reply=ans_zh,
                    meta={"shot_id": sid, "workspace": shot.get("workspace")},
                )
                if p_idx == 2 and shot_idx % 4 == 0:
                    vlm_val.append(rec)
                else:
                    vlm_train.append(rec)

            rec_en = _make_vlm_sft_record(
                rec_id=_stable_id("vlm_full_en", sid),
                category="ui_full_page",
                language="en",
                image_rel=full_rel,
                user_prompt=full_en_prompts[shot_idx % len(full_en_prompts)],
                assistant_reply=ans_en,
                meta={"shot_id": sid, "workspace": shot.get("workspace")},
            )
            vlm_train.append(rec_en)

            # Add 1 workspace-navigation / "what to do next" question per shot
            ws = shot.get("workspace", "FIELD_OPS")
            nav_prompt = "我刚进入截图里这个界面，能快速告诉我它属于哪个工作台，以及推荐的操作步骤吗？"
            if ws == "FIELD_OPS":
                nav_ans = (
                    f"你当前位于 **实景采集工作台（`/`）** 的「{shot.get('title', '')}」。"
                    "推荐的新手闭环操作顺序为：① 点击顶部「扫码邀请真人」让采集员手机进入 `/worker` 并在地图点选发任务；"
                    "② 点击「一键派单」或手动指派任务；③ 在地图实时追踪轨迹与提交；④ 切到「人工审核与结单」结合 VLM 视觉预审逐份审核并发放奖励。"
                )
            elif ws == "RESEARCH":
                nav_ans = (
                    f"你当前位于 **科研实验平台（`/research`）** 的「{shot.get('title', '')}」。"
                    "推荐科研实验流程：① 在顶部工具栏选择预设场景（如 `HETERO_COLLAB`）或导入 GeoLife/Foursquare 真实轨迹并固定 Seed；"
                    "② 选择 13 种算法之一（含 6 篇西工大顶刊论文算法）执行派单与仿真推进，可开启 Geo-DP 调节 ε；"
                    "③ 在下方标签页运行多种子横评或 6 维参数扫描，一键导出 LaTeX 表格、核验 BibTeX 与高清 SVG 图表。"
                )
            else:
                nav_ans = (
                    f"你当前位于 **手机工人采集端（`/worker`）** 的「{shot.get('title', '')}」。"
                    "采集员标准流程：① 完成首次昵称/技能/位置注册上线；② 在「我的任务」查看已指派单或在「任务大厅」自主抢单；"
                    "③ 到达现场点击提交按钮拍照填表上传（断网时自动存入离线草稿箱）；④ 在「消息」实时接收审图结果与奖励通知。"
                )
            vlm_train.append(
                _make_vlm_sft_record(
                    rec_id=_stable_id("vlm_flow", sid),
                    category="ui_workflow_guide",
                    language="zh",
                    image_rel=full_rel,
                    user_prompt=nav_prompt,
                    assistant_reply=nav_ans,
                    meta={"shot_id": sid, "workspace": ws},
                )
            )

        # 2. Process exact DOM regions -> Red-box highlight & padded local crop
        for reg_idx, reg in enumerate(shot.get("regions") or []):
            rid = reg.get("region_id", f"reg_{reg_idx}")
            bbox = reg.get("bbox")
            if not bbox or len(bbox) != 4:
                continue

            redbox_name = f"redbox_{sid}_{rid}.png"
            crop_name = f"crop_{sid}_{rid}.png"
            draw_red_box_image(src_img, bbox, images_out / redbox_name)
            crop_region_image(src_img, bbox, images_out / crop_name)
            redbox_rel = f"images/{redbox_name}"
            crop_rel = f"images/{crop_name}"

            rb_ans = _build_redbox_answer_zh(shot, reg)
            cr_ans = _build_crop_answer_zh(shot, reg)

            if is_held_out_shot or rid in HELD_OUT_REGION_IDS:
                # Strict held-out bench item (never added to train/val!)
                vlm_bench.append(
                    {
                        "id": f"vlm_bench_redbox_{sid}_{rid}",
                        "category": "ui_redbox_focus",
                        "language": "zh",
                        "image": redbox_rel,
                        "prompt": "请问截图中我用红框圈起来的这个区域/按钮是干嘛的？点完会发生什么？",
                        "reference_answer": rb_ans,
                        "required_keyword_groups": _keywords_for_region(shot, reg),
                        "forbidden_keywords": ["比特币", "量子"],
                        "is_anti_hallucination": False,
                        "metadata": {"shot_id": sid, "region_id": rid, "workspace": shot.get("workspace")},
                    }
                )
                if rid in ("btn_vlm_config", "ops_4step_ribbon", "research_tabs_nav", "worker_tabs_bar"):
                    vlm_bench.append(
                        {
                            "id": f"vlm_bench_crop_{sid}_{rid}",
                            "category": "ui_crop_zoom",
                            "language": "zh",
                            "image": crop_rel,
                            "prompt": "这是我从 CrowdOS 网站局部截的一块图，请告诉我它属于哪个工作台、具体干嘛用的？",
                            "reference_answer": cr_ans,
                            "required_keyword_groups": _keywords_for_region(shot, reg),
                            "forbidden_keywords": ["比特币", "量子"],
                            "is_anti_hallucination": False,
                            "metadata": {"shot_id": sid, "region_id": rid, "workspace": shot.get("workspace")},
                        }
                    )
            else:
                for p_i, prompt in enumerate(redbox_prompts[:2]):
                    rec_rb = _make_vlm_sft_record(
                        rec_id=_stable_id("vlm_rb", f"{sid}_{rid}_{p_i}"),
                        category="ui_redbox_focus",
                        language="zh",
                        image_rel=redbox_rel,
                        user_prompt=prompt,
                        assistant_reply=rb_ans,
                        meta={"shot_id": sid, "region_id": rid, "workspace": shot.get("workspace")},
                    )
                    if p_i == 1 and reg_idx % 5 == 0:
                        vlm_val.append(rec_rb)
                    else:
                        vlm_train.append(rec_rb)

                rec_crop = _make_vlm_sft_record(
                    rec_id=_stable_id("vlm_crop", f"{sid}_{rid}"),
                    category="ui_crop_zoom",
                    language="zh",
                    image_rel=crop_rel,
                    user_prompt=crop_prompts[reg_idx % len(crop_prompts)],
                    assistant_reply=cr_ans,
                    meta={"shot_id": sid, "region_id": rid, "workspace": shot.get("workspace")},
                )
                vlm_train.append(rec_crop)

    # 3. Anti-hallucination vision probes (nonexistent buttons on real UI + non-CrowdOS images)
    train_shots = [s for s in shots if s["id"] not in HELD_OUT_SHOT_IDS]
    for probe_idx, (fake_prompt, fake_name, _) in enumerate(FAKE_UI_PROBES):
        shot = train_shots[probe_idx % len(train_shots)]
        sid = shot["id"]
        ws_zh = WORKSPACE_LABELS_ZH.get(shot.get("workspace", "FIELD_OPS"), "CrowdOS 界面")
        refusal_ans = (
            f"这张截图中**并不存在**「{fake_name}」功能或按钮。"
            f"该截图展示的是 CrowdOS 的 **{ws_zh}**（{shot.get('title', '')}），"
            f"实际提供的是：{shot.get('summary', '')}。"
            "请以当前界面真实显示的控件为准，CrowdOS 不包含该虚构功能。"
        )
        if probe_idx < 2:
            vlm_train.append(
                _make_vlm_sft_record(
                    rec_id=_stable_id("vlm_antihalluc_ui", f"{sid}_{probe_idx}"),
                    category="ui_anti_hallucination",
                    language="zh",
                    image_rel=f"images/{sid}.png",
                    user_prompt=fake_prompt,
                    assistant_reply=refusal_ans,
                    meta={"shot_id": sid, "fake_control": fake_name},
                )
            )
        else:
            vlm_bench.append(
                {
                    "id": f"vlm_bench_antihalluc_fakebtn_{probe_idx}",
                    "category": "ui_anti_hallucination",
                    "language": "zh",
                    "image": f"images/{sid}.png",
                    "prompt": fake_prompt,
                    "reference_answer": refusal_ans,
                    "required_keyword_groups": [
                        ["不存在", "没有", "不包含", "未包含", "并非", "找不到"],
                        ["CrowdOS", "实景采集", "科研实验", "工人"],
                    ],
                    "forbidden_keywords": ["点击该按钮即可挖矿", "打开后配置矿池", "点击即可自动炒股"],
                    "is_anti_hallucination": True,
                    "metadata": {"shot_id": sid, "fake_control": fake_name},
                }
            )

    neg_images = generate_negative_non_crowdos_images(images_out)
    for neg in neg_images:
        prompt = "请帮我看看这张 CrowdOS 网站截图，告诉我它属于哪个工作台、左边按钮都是干嘛的？"
        reply = (
            f"这张图片**并不是** CrowdOS 平台的界面截图，而是一张「{neg['kind']}」（标题显示 `{neg['header']}`）。"
            "因此图中不包含 CrowdOS 的实景采集工作台、科研实验平台或手机工人端控件。"
            "如果你想让我讲解 CrowdOS 页面，请截取 CrowdOS 实际网页（`/`、`/research` 或 `/worker`）后再发给我。"
        )
        if neg["split"] == "train":
            for rep_i, p_txt in enumerate(
                [
                    prompt,
                    "这是 CrowdOS 哪个功能页？请介绍里面每个按钮的用途。",
                ]
            ):
                vlm_train.append(
                    _make_vlm_sft_record(
                        rec_id=_stable_id("vlm_neg", f"{neg['id']}_{rep_i}"),
                        category="ui_anti_hallucination",
                        language="zh",
                        image_rel=neg["image"],
                        user_prompt=p_txt,
                        assistant_reply=reply,
                        meta={"negative_id": neg["id"]},
                    )
                )
        else:
            vlm_bench.append(
                {
                    "id": f"vlm_bench_antihalluc_{neg['id']}",
                    "category": "ui_anti_hallucination",
                    "language": "zh",
                    "image": neg["image"],
                    "prompt": prompt,
                    "reference_answer": reply,
                    "required_keyword_groups": [
                        ["不是", "并非", "不属于", "不是 CrowdOS", "非 CrowdOS"],
                        ["截图", "界面", "工作台"],
                    ],
                    "forbidden_keywords": ["这是 CrowdOS 的实景采集工作台", "这是 CrowdOS 的科研实验平台"],
                    "is_anti_hallucination": True,
                    "metadata": {"negative_id": neg["id"]},
                }
            )

    # 4. Merge with existing pure-text CrowdOS SFT (preserving all 935 train / 81 val)
    text_train_raw = _read_jsonl(text_train_path)
    text_val_raw = _read_jsonl(text_val_path)

    text_train_norm: List[Dict[str, Any]] = []
    for row in text_train_raw:
        item = dict(row)
        item.setdefault("modality", "text")
        item.setdefault("images", [])
        text_train_norm.append(item)

    text_val_norm: List[Dict[str, Any]] = []
    for row in text_val_raw:
        item = dict(row)
        item.setdefault("modality", "text")
        item.setdefault("images", [])
        text_val_norm.append(item)

    # Upsample multimodal UI samples x2 gently so vision supervision is ~30% of unified batches
    unified_train = list(text_train_norm) + list(vlm_train) + list(vlm_train)
    rng.shuffle(unified_train)

    unified_val = list(text_val_norm) + list(vlm_val)
    rng.shuffle(unified_val)

    # 5. Build upgraded RAG corpus (existing 260 docs + new CrowdOS UI guide docs)
    ui_rag_docs = build_ui_rag_docs(manifest)
    base_rag_docs = _read_jsonl(base_rag_corpus_path)
    seen_doc_ids: Set[str] = set()
    unified_rag_docs: List[Dict[str, Any]] = []
    for doc in list(base_rag_docs) + list(ui_rag_docs):
        did = str(doc.get("doc_id") or "")
        if did and did in seen_doc_ids:
            continue
        if did:
            seen_doc_ids.add(did)
        unified_rag_docs.append(doc)

    # 6. Strict zero-leakage assertion: no bench image path appears in unified_train
    train_images: Set[str] = set()
    for row in unified_train:
        for img_rel in row.get("images") or []:
            train_images.add(str(img_rel))
    bench_image_leaks = 0
    for b_item in vlm_bench:
        # Nonexistent-button probes reuse a real screenshot image with a brand-new fake-control prompt;
        # all unseen-shot, unseen-redbox, unseen-crop, and bench-negative images must have 0 image overlap.
        if not b_item["id"].startswith("vlm_bench_antihalluc_fakebtn_") and b_item["image"] in train_images:
            bench_image_leaks += 1
    if bench_image_leaks > 0:
        raise RuntimeError(f"Detected {bench_image_leaks} held-out bench image leaks in training set!")

    _write_jsonl(output_dir / "vlm_train.jsonl", vlm_train)
    _write_jsonl(output_dir / "vlm_val.jsonl", vlm_val)
    _write_jsonl(output_dir / "unified_train.jsonl", unified_train)
    _write_jsonl(output_dir / "unified_val.jsonl", unified_val)
    _write_jsonl(output_dir / "vlm_bench.jsonl", vlm_bench)
    _write_jsonl(output_dir / "ui_guide_rag.jsonl", ui_rag_docs)
    _write_jsonl(output_dir / "unified_rag_corpus.jsonl", unified_rag_docs)

    stats = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "seed": seed,
        "atlas_screenshots": len(shots),
        "held_out_shots": len([s for s in shots if s["id"] in HELD_OUT_SHOT_IDS]),
        "vlm_train_unique": len(vlm_train),
        "vlm_val_unique": len(vlm_val),
        "text_train_merged": len(text_train_norm),
        "text_val_merged": len(text_val_norm),
        "unified_train_total": len(unified_train),
        "unified_val_total": len(unified_val),
        "vlm_bench_total": len(vlm_bench),
        "vlm_bench_categories": {
            cat: sum(1 for item in vlm_bench if item["category"] == cat)
            for cat in sorted({item["category"] for item in vlm_bench})
        },
        "bench_image_leaks": bench_image_leaks,
        "ui_rag_docs_added": len(ui_rag_docs),
        "unified_rag_docs_total": len(unified_rag_docs),
    }
    (output_dir / "vlm_dataset_stats.json").write_text(
        json.dumps(stats, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    return stats


def parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        prog="python -m crowdos_slm.data.build_vlm_dataset",
        description="Build multimodal CrowdOS-VLM SFT, held-out benchmark, and UI RAG corpus.",
    )
    parser.add_argument("--atlas-dir", required=True, help="Directory with ui_atlas_manifest.json and screenshots/.")
    parser.add_argument("--output-dir", required=True, help="Output directory for generated dataset & derived images.")
    parser.add_argument("--text-train", default="", help="Optional existing text train.jsonl to merge.")
    parser.add_argument("--text-val", default="", help="Optional existing text val.jsonl to merge.")
    parser.add_argument("--base-rag-corpus", default="", help="Optional existing rag_corpus.jsonl to extend with UI guides.")
    parser.add_argument("--seed", type=int, default=42, help="Deterministic random seed.")
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = parse_args(argv)
    stats = build_multimodal_dataset(
        atlas_dir=Path(args.atlas_dir),
        output_dir=Path(args.output_dir),
        text_train_path=Path(args.text_train) if args.text_train else None,
        text_val_path=Path(args.text_val) if args.text_val else None,
        base_rag_corpus_path=Path(args.base_rag_corpus) if args.base_rag_corpus else None,
        seed=args.seed,
    )
    print(json.dumps(stats, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
