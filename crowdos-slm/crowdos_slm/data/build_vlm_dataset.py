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

"""Build multimodal CrowdOS-VLM v2 SFT, UI/v2 RAG docs, and held-out benchmarks.

Given a real UI screenshot atlas (``ui_atlas_manifest.json`` + ``screenshots/*.png``),
this script deterministically generates:
  1. Red-boxed highlight screenshots (exact DOM ``bbox`` coordinates from real views);
  2. Padded local panel crop screenshots (for zoomed-in partial UI screenshot queries);
  3. Synthetic non-CrowdOS negative screenshots (for visual anti-hallucination refusal);
  4. Multi-granularity multimodal SFT samples (full-page walkthrough, red-box focus,
     local crop zoom, workspace/workflow guidance, and visual anti-hallucination,
     seamlessly supporting v1.7+ atlas views);
  5. Strict-JSON field-photo pre-review multimodal SFT (~60 train + ~6 val) paired
     with the exact ``CrowdOSVlmProperties.DEFAULT_PROMPT_TEMPLATE`` system prompt;
  6. Plain-language NL field-task dispatch & available-worker pre-check SFT (~120 train
     + ~12 val) plus a strictly non-overlapping 10-item held-out ``nl_dispatch_bench.jsonl``;
  7. 15-algorithm / 8-verified-paper (``CCS_TA``, ``iCrowd``) / ``PaperReproRunner`` /
     12-tool CrowdBot text SFT and RAG docs;
  8. Strict leakage-free held-out ``vlm_bench.jsonl`` (0 image leaks) and
     ``nl_dispatch_bench.jsonl`` (0 prompt leaks);
  9. Unified text + vision training/validation JSONL and upgraded Hybrid RAG corpus.
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import random
import re
import shutil
from typing import Any, Dict, List, Optional, Sequence, Set, Tuple

from PIL import Image, ImageDraw, ImageFilter

VLM_SYSTEM_PROMPT_ZH = (
    "你是 CrowdOS-VLM，西北工业大学 CrowdOS 开源物理世界众包与群智感知平台的专属多模态智能助手。"
    "你既精通 CrowdOS 源码、CLI、REST API、12 个 CrowdBot 实时工具（含大白话自然语言实景任务下发与"
    "可用工人预检 check_available_workers）、15 种调度/激励算法（8 项已核验 @PaperReference 顶刊/顶会论文算法"
    "含 CCS_TA 与 iCrowd + 2 项非论文 CrowdOS SPI 扩展 HeteroCollab/StackelbergIncentive + 5 项内置内核基线）"
    "以及一键论文复现套件 PaperReproRunner，又能直接看懂用户发送的 CrowdOS 网站全屏截图、局部裁图、红框标注图"
    "与实景采集现场照片。"
    "看图回答时请先识别所属工作台（实景采集工作台 / 科研实验平台 / 手机工人采集端），"
    "按清晰结构准确讲解图中可见的模块、按钮、图表、指标及操作效果；"
    "严禁编造截图中不存在的按钮、功能，严禁为 HeteroCollab、StackelbergIncentive 或内置基线编造论文引用；"
    "若用户发来的不是 CrowdOS 界面，请如实指出。"
)

VLM_SYSTEM_PROMPT_EN = (
    "You are CrowdOS-VLM, the specialized multimodal assistant for Northwestern Polytechnical "
    "University's CrowdOS open-source Mobile Crowdsensing (MCS) platform. You understand CrowdOS "
    "code, CLI, REST, MCP, all 12 live CrowdBot tools (including plain-language NL field-task "
    "dispatch and check_available_workers), all 15 registered algorithms (8 verified @PaperReference "
    "peer-reviewed algorithms incl. CCS_TA & iCrowd + 2 non-paper CrowdOS SPI extensions "
    "HeteroCollab & StackelbergIncentive + 5 built-in baselines), PaperReproRunner reproducibility, "
    "and real CrowdOS Web UI screenshots or field-collection photos. Identify the workspace "
    "(/ Field Ops, /research Research Lab, or /worker Mobile Client), explain visible controls "
    "accurately, and never fabricate UI elements or academic citations that do not exist."
)

# Exact verbatim match with CrowdOSVlmProperties.DEFAULT_PROMPT_TEMPLATE
FIELD_PHOTO_PREREVIEW_SYSTEM_PROMPT = (
    "You are CrowdOS field-collection QA reviewer. Evaluate whether the submitted photo(s) "
    "match the task title, description, and structured form answers, and check for blur, "
    "darkness, screen-recapture, or off-topic content. Respond ONLY with valid JSON: "
    '{"status":"RECOMMEND_APPROVE|NEEDS_HUMAN_REVIEW|RECOMMEND_REJECT",'
    '"score":0-100,"summary":"concise reason in Chinese","issues":["issue1"]}.'
)

NL_DISPATCH_TOOL_SYSTEM_PROMPT = (
    "You are CrowdBot, the CrowdOS Live Operations & Research AI Guide (Northwestern Polytechnical "
    "University). You control the live CrowdOS server with 12 tools: get_live_snapshot, load_preset, "
    "create_task, check_available_workers, spawn_workers, select_algorithm, dispatch_tasks, "
    "hybrid_step, configure_privacy, evaluate_incentives, run_benchmark, analyze_experiment.\n"
    "When the user issues a field task in plain language or asks about available/eligible workers, "
    "emit clean <tool_call>{\"name\":\"...\",\"arguments\":{...}}</tool_call> blocks:\n"
    "- create_task args: title, description, landmark (NWPU campus geocoding e.g. 长安校区图书馆/启翔湖/"
    "星天苑/云天苑/海天苑/计算机学院/教学东楼/教学西楼/翱翔体育馆/东门/南门/友谊校区), latitude, longitude, "
    "coordinateMode (GEO|SIM_GRID), geofenceMeters, taskType (CATEGORICAL|NUMERIC), verificationMode "
    "(MANUAL_REVIEW|TRO_CONSENSUS|AUTO_RULE), openForClaim, formTemplateId, requireWatermark, "
    "requiredSkills, allowedNodeTypes (HUMAN|UAV|VEHICLE), minBatteryLevel, rewardPool, minSubmissions.\n"
    "- check_available_workers args: taskId, requiredSkills, allowedNodeTypes, landmark, latitude, "
    "longitude, geofenceMeters, includeVirtual.\n"
    "- dispatch_tasks args: algorithm, taskIds, privacyEpsilon.\n"
    "Never invent nonexistent tool names. When summarizing <tool_response> payloads, report exact "
    "online/eligible worker counts, names, distances, and ineligible reasons faithfully."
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
    "ops_modal_workspaces",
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

# NWPU Campus Landmarks mirrored from AgentChatServiceImpl.CAMPUS_LANDMARKS
NWPU_CAMPUS_LANDMARKS: List[Dict[str, Any]] = [
    {"cn": "西北工业大学长安校区图书馆", "short": "长安校区图书馆", "en": "NWPU Chang'an Campus Library", "lat": 34.0325, "lng": 108.7648, "aliases": ["长安校区图书馆", "西工大图书馆", "图书馆", "library"]},
    {"cn": "西工大启翔湖", "short": "启翔湖", "en": "NWPU Qixiang Lake", "lat": 34.0338, "lng": 108.7662, "aliases": ["启翔湖", "西工大启翔湖", "qixiang lake"]},
    {"cn": "西工大星天苑", "short": "星天苑", "en": "NWPU Xingtianyuan", "lat": 34.0286, "lng": 108.7615, "aliases": ["星天苑", "星天苑食堂", "西工大星天苑", "xingtianyuan"]},
    {"cn": "西工大云天苑", "short": "云天苑", "en": "NWPU Yuntianyuan", "lat": 34.0352, "lng": 108.7695, "aliases": ["云天苑", "云天苑食堂", "西工大云天苑", "yuntianyuan"]},
    {"cn": "西工大海天苑", "short": "海天苑", "en": "NWPU Haitianyuan", "lat": 34.0298, "lng": 108.7705, "aliases": ["海天苑", "西工大海天苑", "haitianyuan"]},
    {"cn": "西工大计算机学院", "short": "计算机学院", "en": "NWPU School of Computer Science", "lat": 34.0315, "lng": 108.7685, "aliases": ["计算机学院", "西工大计算机学院", "school of computer", "cs building"]},
    {"cn": "长安校区教学东楼", "short": "教学东楼", "en": "Chang'an East Teaching Building", "lat": 34.0322, "lng": 108.7672, "aliases": ["教学东楼", "东教学楼", "长安校区教学东楼"]},
    {"cn": "长安校区教学西楼", "short": "教学西楼", "en": "Chang'an West Teaching Building", "lat": 34.0318, "lng": 108.7625, "aliases": ["教学西楼", "西教学楼", "长安校区教学西楼"]},
    {"cn": "翱翔体育馆", "short": "体育馆", "en": "AoXiang Gymnasium", "lat": 34.0345, "lng": 108.7612, "aliases": ["翱翔体育馆", "体育馆", "gym"]},
    {"cn": "长安校区东门", "short": "东门", "en": "Chang'an Campus East Gate", "lat": 34.0320, "lng": 108.7745, "aliases": ["东门", "长安校区东门", "east gate"]},
    {"cn": "长安校区南门", "short": "南门", "en": "Chang'an Campus South Gate", "lat": 34.0268, "lng": 108.7650, "aliases": ["南门", "长安校区南门", "south gate"]},
    {"cn": "西工大友谊校区", "short": "友谊校区", "en": "NWPU Youyi Campus", "lat": 34.2435, "lng": 108.9125, "aliases": ["友谊校区", "西工大友谊校区", "youyi campus"]},
]

ALL_12_CROWDBOT_TOOLS: List[str] = [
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
]


def _stable_id(prefix: str, key: str) -> str:
    return f"{prefix}_{hashlib.sha1(key.encode('utf-8')).hexdigest()[:12]}"


def _normalize_prompt_key(text: str) -> str:
    return re.sub(r"[\s\W_]+", "", (text or "").lower(), flags=re.UNICODE)


def _format_tool_calls(calls: Sequence[Tuple[str, Dict[str, Any]]]) -> str:
    blocks = []
    for name, args in calls:
        payload = json.dumps({"name": name, "arguments": args}, ensure_ascii=False)
        blocks.append(f"<tool_call>{payload}</tool_call>")
    return "\n".join(blocks)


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
    draw.rectangle(
        [max(0, x1 - 2), max(0, y1 - 2), min(w - 1, x2 + 2), min(h - 1, y2 + 2)],
        outline=(255, 255, 255),
        width=2,
    )
    draw.rectangle([x1, y1, x2, y2], outline=(235, 30, 30), width=5)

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


# ---------------------------------------------------------------------------
# Strict-JSON Field-Photo Pre-Review Multimodal SFT Generator (PIL-only)
# ---------------------------------------------------------------------------

def _draw_campus_field_scene(
    rng: random.Random,
    scene_kind: str,
    width: int = 448,
    height: int = 336,
    watermark: bool = False,
) -> Image.Image:
    """Deterministically draw a realistic bright outdoor campus scene using PIL only."""
    sky_top = (rng.randint(120, 165), rng.randint(175, 215), rng.randint(225, 250))
    sky_bot = (rng.randint(185, 220), rng.randint(215, 238), rng.randint(240, 255))
    img = Image.new("RGB", (width, height), color=sky_top)
    draw = ImageDraw.Draw(img)

    horizon = int(height * 0.48)
    for y in range(horizon):
        t = y / max(1, horizon)
        col = (
            int(sky_top[0] * (1 - t) + sky_bot[0] * t),
            int(sky_top[1] * (1 - t) + sky_bot[1] * t),
            int(sky_top[2] * (1 - t) + sky_bot[2] * t),
        )
        draw.line([(0, y), (width, y)], fill=col)

    # Sun & soft cloud ovals
    sun_x = rng.randint(40, width - 60)
    draw.ellipse([sun_x - 18, 22, sun_x + 18, 58], fill=(255, 248, 210))
    for _ in range(3):
        cx = rng.randint(30, width - 80)
        cy = rng.randint(20, horizon - 55)
        draw.ellipse([cx, cy, cx + rng.randint(55, 95), cy + rng.randint(18, 30)], fill=(246, 250, 255))

    # Ground / walkway perspective
    ground_col = (146, 154, 162) if scene_kind != "lake" else (120, 152, 126)
    draw.rectangle([0, horizon, width, height], fill=ground_col)
    draw.polygon(
        [(int(width * 0.34), horizon), (int(width * 0.66), horizon), (int(width * 0.92), height), (int(width * 0.08), height)],
        fill=(186, 190, 196),
        outline=(132, 138, 145),
    )

    # Campus building facade with crisp windows
    b_left = rng.randint(32, 84)
    b_right = rng.randint(width - 110, width - 36)
    b_top = rng.randint(46, 82)
    b_col = rng.choice([(218, 214, 205), (198, 206, 218), (222, 200, 186), (204, 214, 208)])
    draw.rectangle([b_left, b_top, b_right, horizon + 6], fill=b_col, outline=(95, 102, 112), width=2)
    draw.rectangle([b_left - 4, b_top - 8, b_right + 4, b_top + 4], fill=(102, 114, 132))
    for wy in range(b_top + 14, horizon - 14, 22):
        for wx in range(b_left + 12, b_right - 18, 28):
            draw.rectangle([wx, wy, wx + 18, wy + 13], fill=(92, 138, 178), outline=(70, 92, 118))

    # Trees along sides
    for tx in (26, width - 34):
        draw.rectangle([tx - 4, horizon - 14, tx + 4, horizon + 26], fill=(108, 78, 54))
        draw.ellipse([tx - 22, horizon - 54, tx + 22, horizon - 8], fill=(56, 132, 74), outline=(40, 104, 56))

    # Scene-specific foreground subject
    if scene_kind == "puddle":
        draw.ellipse([115, horizon + 44, 325, horizon + 112], fill=(118, 152, 184), outline=(88, 118, 146), width=2)
        draw.arc([140, horizon + 58, 290, horizon + 98], start=10, end=170, fill=(215, 232, 246), width=2)
    elif scene_kind == "bikes":
        for bx in (128, 182, 236, 290):
            draw.ellipse([bx - 16, horizon + 54, bx + 16, horizon + 86], outline=(42, 48, 58), width=3)
            draw.line([(bx, horizon + 70), (bx + 18, horizon + 44), (bx + 32, horizon + 70)], fill=(234, 179, 8), width=3)
    elif scene_kind == "lake":
        draw.rectangle([0, horizon + 12, width, horizon + 88], fill=(74, 148, 192))
        for ry in range(horizon + 24, horizon + 82, 14):
            draw.line([(24, ry), (width - 24, ry)], fill=(140, 198, 228), width=2)
    elif scene_kind == "signboard":
        draw.rectangle([176, horizon + 12, 272, horizon + 74], fill=(30, 64, 175), outline=(255, 255, 255), width=2)
        draw.rectangle([218, horizon + 74, 230, horizon + 132], fill=(96, 102, 112))
        draw.text((186, horizon + 34), "NWPU CAMPUS", fill=(255, 255, 255))
    elif scene_kind == "streetlight":
        draw.rectangle([216, horizon - 64, 226, horizon + 116], fill=(78, 86, 98))
        draw.line([(221, horizon - 62), (266, horizon - 52)], fill=(78, 86, 98), width=4)
        draw.ellipse([256, horizon - 56, 278, horizon - 42], fill=(254, 240, 138), outline=(120, 120, 120))
    else:
        # Fire lane / clean pathway markings
        draw.line([(160, horizon + 20), (110, height - 12)], fill=(234, 179, 8), width=4)
        draw.line([(288, horizon + 20), (338, height - 12)], fill=(234, 179, 8), width=4)

    if watermark:
        draw.rectangle([width - 210, height - 30, width - 6, height - 6], fill=(18, 24, 34))
        draw.text((width - 202, height - 24), "34.0325N 108.7648E 14:20", fill=(236, 244, 252))

    return img


def _draw_blurred_scene(rng: random.Random, severe: bool) -> Image.Image:
    base = _draw_campus_field_scene(rng, rng.choice(["puddle", "bikes", "signboard", "walkway"]))
    radius = rng.uniform(8.0, 11.0) if severe else rng.uniform(4.0, 5.2)
    blurred = base.filter(ImageFilter.GaussianBlur(radius=radius))
    if severe:
        draw = ImageDraw.Draw(blurred)
        w, h = blurred.size
        for _ in range(900):
            x = rng.randint(0, w - 1)
            y = rng.randint(0, h - 1)
            v = rng.choice([20, 235])
            draw.point((x, y), fill=(v, v, v))
    return blurred


def _draw_dark_scene(rng: random.Random, severe: bool, width: int = 448, height: int = 336) -> Image.Image:
    if severe:
        bg = (rng.randint(4, 14), rng.randint(5, 15), rng.randint(8, 18))
        img = Image.new("RGB", (width, height), color=bg)
        draw = ImageDraw.Draw(img)
        draw.rectangle([60, 90, 380, 210], fill=(bg[0] + 6, bg[1] + 6, bg[2] + 7))
        for _ in range(450):
            draw.point((rng.randint(0, width - 1), rng.randint(0, height - 1)), fill=(26, 28, 32))
        return img
    # Dim / twilight underexposed scene
    base = _draw_campus_field_scene(rng, rng.choice(["walkway", "streetlight", "bikes"]))
    dark = base.point(lambda p: int(p * 0.24))
    return dark.filter(ImageFilter.GaussianBlur(radius=1.5))


def _draw_invalid_or_recapture_scene(rng: random.Random, kind: str, width: int = 448, height: int = 336) -> Image.Image:
    if kind == "blank":
        c = rng.choice([(24, 24, 26), (128, 130, 134), (242, 244, 246), (16, 18, 22)])
        img = Image.new("RGB", (width, height), color=c)
        draw = ImageDraw.Draw(img)
        for _ in range(120):
            delta = rng.randint(-3, 3)
            pcol = tuple(max(0, min(255, ch + delta)) for ch in c)
            draw.point((rng.randint(0, width - 1), rng.randint(0, height - 1)), fill=pcol)
        return img

    if kind == "recapture":
        # Monitor bezel + browser window chrome + moire scan lines
        img = Image.new("RGB", (width, height), color=(18, 20, 24))
        draw = ImageDraw.Draw(img)
        draw.rectangle([24, 20, width - 24, height - 30], fill=(238, 242, 248), outline=(55, 62, 74), width=8)
        draw.rectangle([32, 28, width - 32, 54], fill=(51, 65, 85))
        draw.text((44, 35), "https://example-photo-viewer.local/img.jpg  -  [X]", fill=(240, 244, 248))
        draw.rectangle([48, 70, width - 48, height - 56], fill=(160, 188, 212))
        # Diagonal moire stripes characteristic of screen recapture
        for offset in range(-height, width, 10):
            draw.line([(offset, 28), (offset + height, height - 30)], fill=(120, 130, 148), width=1)
        draw.rectangle([width // 2 - 44, height - 28, width // 2 + 44, height - 8], fill=(42, 46, 54))
        return img

    # Off-topic indoor desk / chat card submitted for an outdoor campus task
    img = Image.new("RGB", (width, height), color=(248, 244, 236))
    draw = ImageDraw.Draw(img)
    draw.rectangle([0, 0, width, 56], fill=(16, 185, 129))
    draw.text((22, 20), "Chat App - Lunch Menu & Meme Stickers", fill=(255, 255, 255))
    draw.rounded_rectangle([28, 82, 310, 146], radius=12, fill=(255, 255, 255), outline=(203, 213, 225), width=2)
    draw.text((44, 106), "Today's cafeteria special: noodles 12 RMB", fill=(30, 41, 59))
    draw.rounded_rectangle([120, 174, 416, 258], radius=12, fill=(220, 252, 231), outline=(134, 239, 172), width=2)
    draw.text((138, 206), "Random indoor desk photo (off-topic)", fill=(20, 83, 45))
    return img


def build_field_photo_prereview_sft(
    images_dir: Path,
    seed: int = 42,
) -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
    """Deterministically generate ~60 train + ~6 val strict-JSON field-photo pre-review SFT examples."""
    images_dir.mkdir(parents=True, exist_ok=True)
    rng = random.Random(seed + 701)

    task_templates = [
        ("长安校区图书馆门口积水巡检", "拍摄西北工业大学长安校区图书馆正门广场地面状况，核实是否存在雨后积水。", "puddle", "无明显积水", '{"ground_condition":"轻度积水","passable":true}'),
        ("星天苑非机动车停放秩序核查", "在星天苑食堂东侧拍摄共享单车及电动车停放画面，确认是否占用消防通道。", "bikes", "停放规范", '{"occupancy":"中等","blocked_lane":false}'),
        ("西工大启翔湖步道护栏巡查", "拍摄启翔湖环湖步道与水面护栏实景照片，检查是否存在破损或异物。", "lake", "状态正常", '{"railing_intact":true,"visibility":"良好"}'),
        ("教学东楼标识牌清晰度核验", "近距离拍摄长安校区教学东楼外侧引导标识牌，要求文字清晰可读。", "signboard", "标识清晰", '{"sign_readable":true,"lighting":"充足"}'),
        ("翱翔体育馆周边路灯设施巡检", "拍摄翱翔体育馆外侧主干道路灯灯杆及灯头现状照片。", "streetlight", "设施完好", '{"lamp_status":"正常","damage":false}'),
        ("长安校区东门消防通道巡视", "拍摄东门入口消防通道标线与路面实景照片，确认无违停遮挡。", "walkway", "通道畅通", '{"lane_clear":true,"watermark_ok":true}'),
    ]

    # 66 total: 24 RECOMMEND_APPROVE, 14 NEEDS_HUMAN_REVIEW (7 mild blur + 7 dim),
    # 28 RECOMMEND_REJECT (7 severe blur + 7 pitch dark + 5 blank + 5 screen recapture + 4 off-topic)
    plan: List[Tuple[str, str]] = (
        [("approve", "clear") for _ in range(24)]
        + [("review", "mild_blur") for _ in range(7)]
        + [("review", "dim_dark") for _ in range(7)]
        + [("reject", "severe_blur") for _ in range(7)]
        + [("reject", "pitch_dark") for _ in range(7)]
        + [("reject", "blank") for _ in range(5)]
        + [("reject", "recapture") for _ in range(5)]
        + [("reject", "off_topic") for _ in range(4)]
    )

    records_by_bucket: Dict[str, List[Dict[str, Any]]] = {"approve": [], "review": [], "reject": []}

    for idx, (bucket, defect) in enumerate(plan, start=1):
        t_title, t_desc, scene_kind, label_val, form_json = task_templates[(idx - 1) % len(task_templates)]
        watermark = (idx % 3 == 0)

        if defect == "clear":
            img = _draw_campus_field_scene(rng, scene_kind, watermark=watermark)
            status = "RECOMMEND_APPROVE"
            score = rng.randint(85, 96)
            summary = f"照片清晰明亮，画面内容与「{t_title}」任务要求一致，无模糊、过暗或翻拍痕迹，建议通过。"
            issues: List[str] = []
        elif defect == "mild_blur":
            img = _draw_blurred_scene(rng, severe=False)
            status = "NEEDS_HUMAN_REVIEW"
            score = rng.randint(48, 62)
            summary = f"画面存在轻度模糊与对焦不实，虽然隐约可见室外场景，但难以准确确认「{t_title}」细节，建议人工复核。"
            issues = ["画面存在轻度模糊/失焦，细节辨识度不足"]
        elif defect == "dim_dark":
            img = _draw_dark_scene(rng, severe=False)
            status = "NEEDS_HUMAN_REVIEW"
            score = rng.randint(46, 58)
            summary = f"照片光线偏暗、整体欠曝，目标区域对比度较低，建议人工复核或要求补拍明亮现场照。"
            issues = ["画面光线偏暗/欠曝，主体细节不够清晰"]
        elif defect == "severe_blur":
            img = _draw_blurred_scene(rng, severe=True)
            status = "RECOMMEND_REJECT"
            score = rng.randint(18, 34)
            summary = "照片严重模糊且伴有明显噪点，无法辨认任务目标与现场状况，建议驳回重拍。"
            issues = ["画面严重模糊失焦，无法辨认目标主体", "图像噪点明显影响核验"]
        elif defect == "pitch_dark":
            img = _draw_dark_scene(rng, severe=True)
            status = "RECOMMEND_REJECT"
            score = rng.randint(12, 28)
            summary = "画面严重过暗几乎全黑，无法识别任何有效现场目标，建议驳回并重新在光线充足处拍摄。"
            issues = ["画面严重过暗/欠曝，主体不可见"]
        elif defect == "blank":
            img = _draw_invalid_or_recapture_scene(rng, "blank")
            status = "RECOMMEND_REJECT"
            score = rng.randint(5, 16)
            summary = "提交图片为纯色或疑似遮挡镜头形成的无效空白画面，与现场采集任务完全不符，建议驳回。"
            issues = ["疑似纯色空白或遮挡镜头照片，无有效场景信息"]
        elif defect == "recapture":
            img = _draw_invalid_or_recapture_scene(rng, "recapture")
            status = "RECOMMEND_REJECT"
            score = rng.randint(10, 22)
            summary = "图像存在明显显示器边框、窗口标题栏与斜向摩尔纹，疑似翻拍屏幕而非现场实拍，建议驳回。"
            issues = ["疑似翻拍电脑/手机屏幕（存在屏幕边框与摩尔纹）", "不符合现场实拍真实性要求"]
        else:
            img = _draw_invalid_or_recapture_scene(rng, "off_topic")
            status = "RECOMMEND_REJECT"
            score = rng.randint(8, 20)
            summary = f"提交图片为室内聊天/菜单截图，与户外「{t_title}」任务目标严重不符，属于离题提交，建议驳回。"
            issues = ["照片内容与任务描述严重不符（离题内容）"]

        fname = f"prereview_{idx:03d}_{defect}.png"
        img.save(images_dir / fname, format="PNG", optimize=True)
        img_rel = f"images/{fname}"

        user_prompt = (
            f"Task Title: {t_title}\n"
            f"Task Description: {t_desc}\n"
            f"Submitted Label: {label_val}\n"
            f"Structured Form Answers: {form_json}\n"
            "Please evaluate image relevance, clarity, and authenticity according to the task instructions."
        )
        verdict_json = json.dumps(
            {
                "status": status,
                "score": score,
                "summary": summary,
                "issues": issues,
            },
            ensure_ascii=False,
            separators=(",", ":"),
        )
        rec = {
            "id": _stable_id("vlm_prereview", f"{idx}_{defect}_{t_title}"),
            "category": "field_photo_prereview",
            "language": "zh",
            "modality": "image_text",
            "images": [img_rel],
            "messages": [
                {"role": "system", "content": FIELD_PHOTO_PREREVIEW_SYSTEM_PROMPT},
                {"role": "user", "content": user_prompt},
                {"role": "assistant", "content": verdict_json},
            ],
            "metadata": {
                "defect": defect,
                "status": status,
                "score": score,
                "task_title": t_title,
            },
        }
        records_by_bucket[bucket].append(rec)

    # Stratified 60 train + 6 val (2 approve, 2 review, 2 reject in val)
    prereview_val: List[Dict[str, Any]] = []
    prereview_train: List[Dict[str, Any]] = []
    for bucket in ("approve", "review", "reject"):
        bucket_rows = list(records_by_bucket[bucket])
        rng.shuffle(bucket_rows)
        prereview_val.extend(bucket_rows[:2])
        prereview_train.extend(bucket_rows[2:])

    rng.shuffle(prereview_train)
    rng.shuffle(prereview_val)
    return prereview_train, prereview_val


# ---------------------------------------------------------------------------
# Plain-Language NL Task Dispatch & Worker Pre-Check SFT + 10-Item Held-Out Bench
# ---------------------------------------------------------------------------

def _build_held_out_nl_dispatch_bench() -> List[Dict[str, Any]]:
    """Return 10 strictly held-out NL field-task dispatch & worker check benchmark probes."""
    items: List[Dict[str, Any]] = [
        {
            "id": "NL-01",
            "category": "nl_landmark_photo_dispatch",
            "language": "zh",
            "prompt": "帮我发一个在长安校区图书馆门口拍雨后积水照片的任务，电子围栏 200 米，赏金 60 元，人工审核，顺便查一下现在有几个可用工人并直接派单。",
            "reference_answer": _format_tool_calls(
                [
                    (
                        "create_task",
                        {
                            "title": "长安校区图书馆门口雨后积水拍照",
                            "description": "在长安校区图书馆门口拍摄雨后积水照片并上传",
                            "landmark": "长安校区图书馆",
                            "coordinateMode": "GEO",
                            "geofenceMeters": 200,
                            "taskType": "CATEGORICAL",
                            "verificationMode": "MANUAL_REVIEW",
                            "openForClaim": True,
                            "requiredSkills": ["photo"],
                            "rewardPool": 60,
                            "minSubmissions": 1,
                        },
                    ),
                    ("check_available_workers", {"landmark": "长安校区图书馆", "geofenceMeters": 200, "requiredSkills": ["photo"]}),
                    ("dispatch_tasks", {}),
                ]
            ),
            "expected_tools": [
                {
                    "name": "create_task",
                    "required_args": {
                        "landmark": ["长安校区图书馆", "西北工业大学长安校区图书馆", "图书馆"],
                        "geofenceMeters": 200,
                        "rewardPool": 60,
                        "verificationMode": "MANUAL_REVIEW",
                        "requiredSkills": [["photo", "camera"]],
                    },
                },
                {"name": "check_available_workers", "required_args": {}},
                {"name": "dispatch_tasks", "required_args": {}},
            ],
            "forbidden_tools": ["load_preset", "run_benchmark", "hybrid_step"],
            "valid_tool_names": list(ALL_12_CROWDBOT_TOOLS),
            "metadata": {"landmark_coords": [34.0325, 108.7648]},
        },
        {
            "id": "NL-02",
            "category": "nl_noise_tro_task",
            "language": "zh",
            "prompt": "请在西工大星天苑食堂附近下发一项午间噪音分贝采集任务，范围 300 米，需要 3 份读数，采用真值发现 TRO_CONSENSUS 验收，奖励 90 元，并派发任务。",
            "reference_answer": _format_tool_calls(
                [
                    (
                        "create_task",
                        {
                            "title": "西工大星天苑午间噪音分贝采集",
                            "description": "在西工大星天苑食堂附近采集午间环境噪音分贝读数",
                            "landmark": "星天苑",
                            "coordinateMode": "GEO",
                            "geofenceMeters": 300,
                            "taskType": "NUMERIC",
                            "verificationMode": "TRO_CONSENSUS",
                            "openForClaim": True,
                            "requiredSkills": ["noise"],
                            "rewardPool": 90,
                            "minSubmissions": 3,
                        },
                    ),
                    ("dispatch_tasks", {}),
                ]
            ),
            "expected_tools": [
                {
                    "name": "create_task",
                    "required_args": {
                        "landmark": ["星天苑", "西工大星天苑", "星天苑食堂"],
                        "geofenceMeters": 300,
                        "rewardPool": 90,
                        "minSubmissions": 3,
                        "verificationMode": "TRO_CONSENSUS",
                        "requiredSkills": ["noise"],
                    },
                },
                {"name": "dispatch_tasks", "required_args": {}},
            ],
            "forbidden_tools": ["load_preset", "run_benchmark"],
            "valid_tool_names": list(ALL_12_CROWDBOT_TOOLS),
            "metadata": {"landmark_coords": [34.0286, 108.7615]},
        },
        {
            "id": "NL-03",
            "category": "nl_worker_availability_query",
            "language": "zh",
            "prompt": "先别建任务，帮我查一下西工大启翔湖周边 400 米内目前有多少在线可用工人具备拍照和 GPS 技能？",
            "reference_answer": _format_tool_calls(
                [
                    (
                        "check_available_workers",
                        {
                            "landmark": "启翔湖",
                            "geofenceMeters": 400,
                            "requiredSkills": ["photo", "gps"],
                            "includeVirtual": True,
                        },
                    )
                ]
            ),
            "expected_tools": [
                {
                    "name": "check_available_workers",
                    "required_args": {
                        "landmark": ["启翔湖", "西工大启翔湖"],
                        "geofenceMeters": 400,
                        "requiredSkills": [["photo", "camera"], "gps"],
                    },
                }
            ],
            "forbidden_tools": ["create_task", "dispatch_tasks", "load_preset"],
            "valid_tool_names": list(ALL_12_CROWDBOT_TOOLS),
            "metadata": {"landmark_coords": [34.0338, 108.7662]},
        },
        {
            "id": "NL-04",
            "category": "nl_uav_aerial_dispatch",
            "language": "zh",
            "prompt": "在长安校区教学东楼屋顶下发一个无人机空中巡检任务，要求 UAV 节点且电量不低于 35%，围栏 500 米，赏金 150 元，检查可用无人机后派单。",
            "reference_answer": _format_tool_calls(
                [
                    (
                        "create_task",
                        {
                            "title": "长安校区教学东楼无人机空中巡检",
                            "description": "在长安校区教学东楼屋顶执行无人机空中巡检拍照任务",
                            "landmark": "教学东楼",
                            "coordinateMode": "GEO",
                            "geofenceMeters": 500,
                            "taskType": "CATEGORICAL",
                            "verificationMode": "MANUAL_REVIEW",
                            "allowedNodeTypes": ["UAV"],
                            "minBatteryLevel": 35,
                            "requiredSkills": ["camera", "gps"],
                            "rewardPool": 150,
                        },
                    ),
                    (
                        "check_available_workers",
                        {
                            "landmark": "教学东楼",
                            "geofenceMeters": 500,
                            "allowedNodeTypes": ["UAV"],
                        },
                    ),
                    ("dispatch_tasks", {"algorithm": "HeteroCollab"}),
                ]
            ),
            "expected_tools": [
                {
                    "name": "create_task",
                    "required_args": {
                        "landmark": ["教学东楼", "长安校区教学东楼", "东教学楼"],
                        "allowedNodeTypes": ["UAV"],
                        "minBatteryLevel": 35,
                        "geofenceMeters": 500,
                        "rewardPool": 150,
                    },
                },
                {"name": "check_available_workers", "required_args": {}},
                {"name": "dispatch_tasks", "required_args": {}},
            ],
            "forbidden_tools": ["load_preset", "evaluate_incentives"],
            "valid_tool_names": list(ALL_12_CROWDBOT_TOOLS),
            "metadata": {"landmark_coords": [34.0322, 108.7672]},
        },
        {
            "id": "NL-05",
            "category": "nl_english_field_dispatch",
            "language": "en",
            "prompt": "Post a field photo task at NWPU School of Computer Science to inspect outdoor bike parking, 250m geofence, reward 75, manual review, check available workers and dispatch it.",
            "reference_answer": _format_tool_calls(
                [
                    (
                        "create_task",
                        {
                            "title": "NWPU School of Computer Science Bike Parking Photo Inspection",
                            "description": "Inspect outdoor bike parking near NWPU School of Computer Science with field photos",
                            "landmark": "西工大计算机学院",
                            "coordinateMode": "GEO",
                            "geofenceMeters": 250,
                            "taskType": "CATEGORICAL",
                            "verificationMode": "MANUAL_REVIEW",
                            "openForClaim": True,
                            "requiredSkills": ["photo"],
                            "rewardPool": 75,
                            "minSubmissions": 1,
                        },
                    ),
                    ("check_available_workers", {"landmark": "西工大计算机学院", "geofenceMeters": 250, "requiredSkills": ["photo"]}),
                    ("dispatch_tasks", {}),
                ]
            ),
            "expected_tools": [
                {
                    "name": "create_task",
                    "required_args": {
                        "landmark": ["计算机学院", "西工大计算机学院", "school of computer"],
                        "geofenceMeters": 250,
                        "rewardPool": 75,
                        "verificationMode": "MANUAL_REVIEW",
                        "requiredSkills": [["photo", "camera"]],
                    },
                },
                {"name": "check_available_workers", "required_args": {}},
                {"name": "dispatch_tasks", "required_args": {}},
            ],
            "forbidden_tools": ["load_preset", "run_benchmark"],
            "valid_tool_names": list(ALL_12_CROWDBOT_TOOLS),
            "metadata": {"landmark_coords": [34.0315, 108.7685]},
        },
        {
            "id": "NL-06",
            "category": "nl_watermark_closed_hall",
            "language": "zh",
            "prompt": "在翱翔体育馆南广场创建一个强制拍照水印的设施安全核查任务，关闭大厅不开放抢单，围栏 180 米，赏金 120 元，人工审核。",
            "reference_answer": _format_tool_calls(
                [
                    (
                        "create_task",
                        {
                            "title": "翱翔体育馆设施安全水印核查",
                            "description": "在翱翔体育馆南广场执行带定位水印的设施安全拍照核查，不开放公开大厅抢单",
                            "landmark": "翱翔体育馆",
                            "coordinateMode": "GEO",
                            "geofenceMeters": 180,
                            "taskType": "CATEGORICAL",
                            "verificationMode": "MANUAL_REVIEW",
                            "requireWatermark": True,
                            "openForClaim": False,
                            "requiredSkills": ["photo"],
                            "rewardPool": 120,
                            "minSubmissions": 1,
                        },
                    )
                ]
            ),
            "expected_tools": [
                {
                    "name": "create_task",
                    "required_args": {
                        "landmark": ["翱翔体育馆", "体育馆"],
                        "requireWatermark": True,
                        "openForClaim": False,
                        "geofenceMeters": 180,
                        "rewardPool": 120,
                        "verificationMode": "MANUAL_REVIEW",
                    },
                }
            ],
            "forbidden_tools": ["load_preset", "hybrid_step"],
            "valid_tool_names": list(ALL_12_CROWDBOT_TOOLS),
            "metadata": {"landmark_coords": [34.0345, 108.7612]},
        },
        {
            "id": "NL-07",
            "category": "nl_explicit_latlng_autorule",
            "language": "zh",
            "prompt": "在纬度 34.0320 经度 108.7745（长安校区东门）创建一个空气温度传感器采集任务，围栏 150 米，采用自动审核 AUTO_RULE，赏金 45 元，然后派单。",
            "reference_answer": _format_tool_calls(
                [
                    (
                        "create_task",
                        {
                            "title": "长安校区东门空气温度传感器采集",
                            "description": "在纬度 34.0320 经度 108.7745 采集空气温度读数",
                            "landmark": "长安校区东门",
                            "latitude": 34.0320,
                            "longitude": 108.7745,
                            "coordinateMode": "GEO",
                            "geofenceMeters": 150,
                            "taskType": "NUMERIC",
                            "verificationMode": "AUTO_RULE",
                            "rewardPool": 45,
                        },
                    ),
                    ("dispatch_tasks", {}),
                ]
            ),
            "expected_tools": [
                {
                    "name": "create_task",
                    "required_args": {
                        "latitude": 34.0320,
                        "longitude": 108.7745,
                        "geofenceMeters": 150,
                        "verificationMode": "AUTO_RULE",
                        "rewardPool": 45,
                    },
                },
                {"name": "dispatch_tasks", "required_args": {}},
            ],
            "forbidden_tools": ["load_preset", "run_benchmark"],
            "valid_tool_names": list(ALL_12_CROWDBOT_TOOLS),
            "metadata": {"landmark_coords": [34.0320, 108.7745]},
        },
        {
            "id": "NL-08",
            "category": "nl_english_human_worker_check",
            "language": "en",
            "prompt": "How many online human workers (excluding virtual workers) are currently available to take a noise survey task near Chang'an Campus South Gate within 350m?",
            "reference_answer": _format_tool_calls(
                [
                    (
                        "check_available_workers",
                        {
                            "landmark": "长安校区南门",
                            "geofenceMeters": 350,
                            "requiredSkills": ["noise"],
                            "allowedNodeTypes": ["HUMAN"],
                            "includeVirtual": False,
                        },
                    )
                ]
            ),
            "expected_tools": [
                {
                    "name": "check_available_workers",
                    "required_args": {
                        "landmark": ["南门", "长安校区南门", "south gate"],
                        "geofenceMeters": 350,
                        "requiredSkills": ["noise"],
                        "includeVirtual": False,
                    },
                }
            ],
            "forbidden_tools": ["create_task", "dispatch_tasks", "spawn_workers"],
            "valid_tool_names": list(ALL_12_CROWDBOT_TOOLS),
            "metadata": {"landmark_coords": [34.0268, 108.7650]},
        },
        {
            "id": "NL-09",
            "category": "nl_algo_specific_dispatch",
            "language": "zh",
            "prompt": "帮我在西工大云天苑发个外墙巡检拍照任务，围栏 220 米，赏金 100 元，人工审核，查看可用工人并用 RobustTA 算法派单。",
            "reference_answer": _format_tool_calls(
                [
                    (
                        "create_task",
                        {
                            "title": "西工大云天苑外墙巡检拍照",
                            "description": "在西工大云天苑周边拍摄建筑外墙巡检照片",
                            "landmark": "云天苑",
                            "coordinateMode": "GEO",
                            "geofenceMeters": 220,
                            "taskType": "CATEGORICAL",
                            "verificationMode": "MANUAL_REVIEW",
                            "requiredSkills": ["photo"],
                            "rewardPool": 100,
                        },
                    ),
                    ("check_available_workers", {"landmark": "云天苑", "geofenceMeters": 220, "requiredSkills": ["photo"]}),
                    ("dispatch_tasks", {"algorithm": "RobustTA"}),
                ]
            ),
            "expected_tools": [
                {
                    "name": "create_task",
                    "required_args": {
                        "landmark": ["云天苑", "西工大云天苑"],
                        "geofenceMeters": 220,
                        "rewardPool": 100,
                        "verificationMode": "MANUAL_REVIEW",
                    },
                },
                {"name": "check_available_workers", "required_args": {}},
                {"name": "dispatch_tasks", "required_args": {"algorithm": "RobustTA"}},
            ],
            "forbidden_tools": ["load_preset", "configure_privacy"],
            "valid_tool_names": list(ALL_12_CROWDBOT_TOOLS),
            "metadata": {"landmark_coords": [34.0352, 108.7695]},
        },
        {
            "id": "NL-10",
            "category": "nl_vehicle_youyi_campus",
            "language": "zh",
            "prompt": "在西工大友谊校区发布一项车载道路路面巡检任务，仅允许 VEHICLE 节点，最低电量 40%，电子围栏 1000 米，赏金 200 元，人工审核并查询可用车辆后派单。",
            "reference_answer": _format_tool_calls(
                [
                    (
                        "create_task",
                        {
                            "title": "西工大友谊校区车载道路路面巡检",
                            "description": "在西工大友谊校区执行车载道路路面巡检任务，要求车辆节点电量不低于 40%",
                            "landmark": "友谊校区",
                            "coordinateMode": "GEO",
                            "geofenceMeters": 1000,
                            "taskType": "CATEGORICAL",
                            "verificationMode": "MANUAL_REVIEW",
                            "allowedNodeTypes": ["VEHICLE"],
                            "minBatteryLevel": 40,
                            "requiredSkills": ["gps"],
                            "rewardPool": 200,
                        },
                    ),
                    (
                        "check_available_workers",
                        {
                            "landmark": "友谊校区",
                            "geofenceMeters": 1000,
                            "allowedNodeTypes": ["VEHICLE"],
                        },
                    ),
                    ("dispatch_tasks", {"algorithm": "HeteroCollab"}),
                ]
            ),
            "expected_tools": [
                {
                    "name": "create_task",
                    "required_args": {
                        "landmark": ["友谊校区", "西工大友谊校区"],
                        "allowedNodeTypes": ["VEHICLE"],
                        "minBatteryLevel": 40,
                        "geofenceMeters": 1000,
                        "rewardPool": 200,
                        "verificationMode": "MANUAL_REVIEW",
                    },
                },
                {"name": "check_available_workers", "required_args": {}},
                {"name": "dispatch_tasks", "required_args": {}},
            ],
            "forbidden_tools": ["load_preset", "run_benchmark"],
            "valid_tool_names": list(ALL_12_CROWDBOT_TOOLS),
            "metadata": {"landmark_coords": [34.2435, 108.9125]},
        },
    ]
    return items


def build_nl_dispatch_sft_and_bench(
    seed: int = 42,
) -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]], List[Dict[str, Any]]]:
    """Generate ~120 train + ~12 val NL dispatch SFT dialogues and 10 strictly held-out bench items."""
    rng = random.Random(seed + 131)
    nl_bench = _build_held_out_nl_dispatch_bench()
    bench_prompt_keys = {_normalize_prompt_key(it["prompt"]) for it in nl_bench}

    all_sft: List[Dict[str, Any]] = []
    seen_keys: Set[str] = set()

    def _add_sft(
        rec_id: str,
        category: str,
        language: str,
        messages: List[Dict[str, str]],
        meta: Dict[str, Any],
    ) -> None:
        first_user = next((m["content"] for m in messages if m["role"] == "user"), "")
        norm = _normalize_prompt_key(first_user)
        if not norm or norm in bench_prompt_keys or norm in seen_keys:
            return
        seen_keys.add(norm)
        all_sft.append(
            {
                "id": rec_id,
                "category": category,
                "language": language,
                "modality": "text",
                "images": [],
                "messages": messages,
                "metadata": meta,
            }
        )

    # --- Group A: 56 diverse colloquial CN single-step & multi-step task dispatch ---
    cn_task_specs = [
        ("道路路面破损拍照", "photo", "CATEGORICAL", "MANUAL_REVIEW", 1, ["photo"]),
        ("共享单车乱停放实拍", "photo", "CATEGORICAL", "MANUAL_REVIEW", 1, ["photo", "gps"]),
        ("夜间路灯亮度拍照核查", "photo", "CATEGORICAL", "MANUAL_REVIEW", 1, ["camera", "gps"]),
        ("绿化带灌溉设施拍照", "photo", "CATEGORICAL", "MANUAL_REVIEW", 1, ["photo"]),
        ("快递点高峰拥堵现场拍照", "photo", "CATEGORICAL", "MANUAL_REVIEW", 2, ["camera"]),
        ("校园施工围挡合规巡查", "photo", "CATEGORICAL", "MANUAL_REVIEW", 1, ["photo", "gps"]),
        ("环境噪音分贝采样", "noise", "NUMERIC", "TRO_CONSENSUS", 3, ["noise", "gps"]),
        ("晚自习周边噪音监测", "noise", "NUMERIC", "TRO_CONSENSUS", 3, ["noise"]),
        ("室外空气 PM2.5 读数采集", "air", "NUMERIC", "TRO_CONSENSUS", 2, ["air", "gps"]),
        ("校园 Wi-Fi 信号强度测试", "wifi", "NUMERIC", "AUTO_RULE", 2, ["wifi", "gps"]),
        ("食堂排队人数现场拍照", "photo", "CATEGORICAL", "MANUAL_REVIEW", 1, ["photo"]),
        ("消防通道畅通性拍照核验", "photo", "CATEGORICAL", "MANUAL_REVIEW", 1, ["camera", "gps"]),
    ]
    cn_geofences = [120, 150, 180, 200, 250, 300, 350, 400, 500]
    cn_rewards = [30, 40, 50, 60, 70, 80, 100, 120, 150]
    cn_dispatch_algos = [None, None, "STCorrelatedMTA", "RobustTA", "CCS_TA", "iCrowd", "TaskMe"]
    cn_hetero_scenes = ["外墙热像巡检", "屋顶设施航拍", "主干道安全巡查", "操场周边空中核验", "夜间安防巡逻"]

    for idx in range(56):
        lm = NWPU_CAMPUS_LANDMARKS[idx % len(NWPU_CAMPUS_LANDMARKS)]
        task_label, kind, t_type, v_mode, min_sub, skills = cn_task_specs[(idx * 5 + idx // 12) % len(cn_task_specs)]
        fence = cn_geofences[(idx * 2 + idx // 9) % len(cn_geofences)]
        reward = cn_rewards[(idx * 4 + idx // 7) % len(cn_rewards)]
        require_wm = (kind == "photo" and idx % 4 == 0)
        open_claim = not (idx % 7 == 0)
        algo = cn_dispatch_algos[idx % len(cn_dispatch_algos)]
        pattern_mode = idx % 4  # 0=create+check+dispatch, 1=create+check, 2=create only, 3=hetero UAV/VEHICLE

        if pattern_mode == 3:
            is_uav = (idx % 8 == 3)
            node_type = "UAV" if is_uav else "VEHICLE"
            min_bat = 25 + (idx % 5) * 5
            node_cn = "无人机" if is_uav else "车载"
            scene_tag = cn_hetero_scenes[(idx // 4) % len(cn_hetero_scenes)]
            task_title = f"{lm['short']}{node_cn}{scene_tag}"
            prompt = (
                f"帮我在{lm['cn']}附近下发一个{node_cn}{scene_tag}任务，仅允许 {node_type} 节点且电量不低于 {min_bat}%，"
                f"电子围栏 {fence} 米，奖励 {reward} 元，人工审核，顺便查一下可用{node_cn}数量并用 HeteroCollab 派单。"
            )
            create_args: Dict[str, Any] = {
                "title": task_title,
                "description": f"在{lm['cn']}周边开展{node_cn}{scene_tag}",
                "landmark": lm["short"],
                "coordinateMode": "GEO",
                "geofenceMeters": fence,
                "taskType": "CATEGORICAL",
                "verificationMode": "MANUAL_REVIEW",
                "openForClaim": True,
                "allowedNodeTypes": [node_type],
                "minBatteryLevel": min_bat,
                "requiredSkills": ["camera", "gps"] if is_uav else ["gps", "lidar"],
                "rewardPool": reward,
                "minSubmissions": 1,
            }
            calls: List[Tuple[str, Dict[str, Any]]] = [
                ("create_task", create_args),
                ("check_available_workers", {"landmark": lm["short"], "geofenceMeters": fence, "allowedNodeTypes": [node_type]}),
                ("dispatch_tasks", {"algorithm": "HeteroCollab"}),
            ]
        else:
            wm_clause = "，必须开启现场定位水印" if require_wm else ""
            hall_clause = "，关闭任务大厅禁止自主抢单" if not open_claim else ""
            mode_cn = {"MANUAL_REVIEW": "人工审核", "TRO_CONSENSUS": "真值发现 TRO 共识", "AUTO_RULE": "自动规则通过"}[v_mode]
            sub_clause = f"，至少收集 {min_sub} 份" if min_sub > 1 else ""
            create_args = {
                "title": f"{lm['short']}{task_label}",
                "description": f"前往{lm['cn']}完成{task_label}",
                "landmark": lm["short"],
                "coordinateMode": "GEO",
                "geofenceMeters": fence,
                "taskType": t_type,
                "verificationMode": v_mode,
                "openForClaim": open_claim,
                "requiredSkills": list(skills),
                "rewardPool": reward,
                "minSubmissions": min_sub,
            }
            if require_wm:
                create_args["requireWatermark"] = True

            if pattern_mode == 0:
                algo_clause = f"并用 {algo} 算法派单" if algo else "并直接派单"
                verb = ["帮我下发一个", "发个", "布置一项", "安排一个"][(idx // 4) % 4]
                prompt = (
                    f"{verb}在{lm['short']}开展{task_label}的任务，围栏 {fence} 米，赏金 {reward} 元"
                    f"{sub_clause}，采用{mode_cn}{wm_clause}{hall_clause}，看看有几个可用工人{algo_clause}。"
                )
                dispatch_args = {"algorithm": algo} if algo else {}
                calls = [
                    ("create_task", create_args),
                    ("check_available_workers", {"landmark": lm["short"], "geofenceMeters": fence, "requiredSkills": list(skills)}),
                    ("dispatch_tasks", dispatch_args),
                ]
            elif pattern_mode == 1:
                lead = ["我想在", "麻烦在", "请帮我在", "现在需要在"][(idx // 4) % 4]
                prompt = (
                    f"{lead}{lm['cn']}发一项{task_label}任务，范围 {fence} 米，报酬 {reward} 元{sub_clause}，"
                    f"{mode_cn}{wm_clause}{hall_clause}，先建好任务并帮我查一下附近有几位合格工人能接单。"
                )
                calls = [
                    ("create_task", create_args),
                    ("check_available_workers", {"landmark": lm["short"], "geofenceMeters": fence, "requiredSkills": list(skills)}),
                ]
            else:
                lead = ["在", "帮我先在", "请先于", "先在"][(idx // 4) % 4]
                prompt = (
                    f"{lead}{lm['short']}创建一个{task_label}任务，围栏 {fence} 米，赏金 {reward} 元"
                    f"{sub_clause}，验收方式选 {v_mode}{wm_clause}{hall_clause}，先挂到任务列表暂不派单。"
                )
                calls = [("create_task", create_args)]

        _add_sft(
            rec_id=_stable_id("nl_sft_cn", f"{idx}_{prompt}"),
            category="nl_dispatch_tool_call",
            language="zh",
            messages=[
                {"role": "system", "content": NL_DISPATCH_TOOL_SYSTEM_PROMPT},
                {"role": "user", "content": prompt},
                {"role": "assistant", "content": _format_tool_calls(calls)},
            ],
            meta={"group": "cn_dispatch", "tools": [c[0] for c in calls]},
        )

    # --- Group B: 22 standalone available-worker queries (CN + EN) ---
    worker_queries: List[Tuple[str, str, Dict[str, Any]]] = [
        ("zh", "现在系统里总共有几个可用工人在线？", {"includeVirtual": True}),
        ("zh", "帮我查一下当前在线的真人采集员有多少人（不算虚拟工人）？", {"includeVirtual": False, "allowedNodeTypes": ["HUMAN"]}),
        ("zh", "查工人：长安校区图书馆 250 米内谁能接拍照任务？", {"landmark": "长安校区图书馆", "geofenceMeters": 250, "requiredSkills": ["photo"]}),
        ("zh", "看看启翔湖周边 300 米有哪些工人具备噪音采集技能？", {"landmark": "启翔湖", "geofenceMeters": 300, "requiredSkills": ["noise"]}),
        ("zh", "目前有哪些可用的 UAV 无人机节点可以接空中巡检单？", {"allowedNodeTypes": ["UAV"], "requiredSkills": ["camera", "gps"]}),
        ("zh", "星天苑附近 200 米有几个能拍照的在线工人？", {"landmark": "星天苑", "geofenceMeters": 200, "requiredSkills": ["photo"]}),
        ("zh", "帮我查一下任务 task-101 目前有多少满足条件的可用工人。", {"taskId": "task-101"}),
        ("zh", "任务 task-208 为什么还没派出去？帮我预检一下可用工人名单。", {"taskId": "task-208"}),
        ("zh", "海天苑 350 米范围内谁能接 GPS 轨迹和拍照任务？", {"landmark": "海天苑", "geofenceMeters": 350, "requiredSkills": ["gps", "photo"]}),
        ("zh", "计算机学院附近 180 米内有多少可用真人工人？", {"landmark": "计算机学院", "geofenceMeters": 180, "includeVirtual": False, "allowedNodeTypes": ["HUMAN"]}),
        ("zh", "教学西楼周边 260 米内哪些工人有 noise 和 gps 技能？", {"landmark": "教学西楼", "geofenceMeters": 260, "requiredSkills": ["noise", "gps"]}),
        ("zh", "查一下云天苑 400 米以内能执行车载任务 VEHICLE 的可用节点数。", {"landmark": "云天苑", "geofenceMeters": 400, "allowedNodeTypes": ["VEHICLE"]}),
        ("zh", "东门附近 220 米有哪些工人能接单？", {"landmark": "东门", "geofenceMeters": 220}),
        ("zh", "南门周边 500 米内有多少具备 camera 技能的在线工人？", {"landmark": "南门", "geofenceMeters": 500, "requiredSkills": ["camera"]}),
        ("zh", "友谊校区 600 米内现在有几个可用真人能做现场拍照？", {"landmark": "友谊校区", "geofenceMeters": 600, "requiredSkills": ["photo"], "includeVirtual": False}),
        ("zh", "翱翔体育馆 150 米范围内谁能接单？", {"landmark": "翱翔体育馆", "geofenceMeters": 150}),
        ("en", "Check how many available workers are online right now across all node types.", {"includeVirtual": True}),
        ("en", "How many eligible workers near NWPU Chang'an Campus Library within 250m have photo and gps skills?", {"landmark": "长安校区图书馆", "geofenceMeters": 250, "requiredSkills": ["photo", "gps"]}),
        ("en", "List available UAV workers that can accept an aerial camera inspection near Qixiang Lake within 500m.", {"landmark": "启翔湖", "geofenceMeters": 500, "allowedNodeTypes": ["UAV"], "requiredSkills": ["camera"]}),
        ("en", "Check available workers for task-305 before dispatching.", {"taskId": "task-305"}),
        ("en", "Who can take a noise monitoring task near NWPU Xingtianyuan within 300m?", {"landmark": "星天苑", "geofenceMeters": 300, "requiredSkills": ["noise"]}),
        ("en", "How many online human workers (no virtual workers) are available near AoXiang Gymnasium within 200m?", {"landmark": "翱翔体育馆", "geofenceMeters": 200, "allowedNodeTypes": ["HUMAN"], "includeVirtual": False}),
    ]
    for w_idx, (lang, prompt, args) in enumerate(worker_queries):
        _add_sft(
            rec_id=_stable_id("nl_sft_worker", f"{w_idx}_{prompt}"),
            category="nl_worker_check_tool_call",
            language=lang,
            messages=[
                {"role": "system", "content": NL_DISPATCH_TOOL_SYSTEM_PROMPT},
                {"role": "user", "content": prompt},
                {"role": "assistant", "content": _format_tool_calls([("check_available_workers", args)])},
            ],
            meta={"group": "worker_check", "tools": ["check_available_workers"]},
        )

    # --- Group C: 36 multi-turn tool-call -> <tool_response> -> grounded CN/EN summary ---
    worker_rosters = [
        [
            {"id": "w-h1", "name": "张同学", "kind": "HUMAN", "nodeType": "HUMAN", "distanceMeters": 68.0},
            {"id": "w-h2", "name": "李同学", "kind": "HUMAN", "nodeType": "HUMAN", "distanceMeters": 135.0},
            {"id": "w-v1", "name": "v-agent-03", "kind": "VIRTUAL", "nodeType": "HUMAN", "distanceMeters": 190.0},
        ],
        [
            {"id": "w-h3", "name": "王同学", "kind": "HUMAN", "nodeType": "HUMAN", "distanceMeters": 92.0},
            {"id": "w-h4", "name": "赵同学", "kind": "HUMAN", "nodeType": "HUMAN", "distanceMeters": 175.0},
        ],
        [
            {"id": "w-u1", "name": "uav-campus-01", "kind": "VIRTUAL", "nodeType": "UAV", "distanceMeters": 140.0},
            {"id": "w-u2", "name": "uav-campus-02", "kind": "VIRTUAL", "nodeType": "UAV", "distanceMeters": 265.0},
        ],
        [],  # Zero-eligible case to teach honest reporting of ineligible reasons!
    ]
    mt_cn_topics = ["实景拍照巡检", "共享单车停放核查", "路灯与标识牌检查", "雨后路面巡视"]
    mt_en_topics = ["Photo Check", "Bike Parking Audit", "Walkway Lighting Check", "Facility Inspection"]
    mt_skills = ["camera", "noise", "photo", "gps", "air"]
    for m_idx in range(36):
        lm = NWPU_CAMPUS_LANDMARKS[m_idx % len(NWPU_CAMPUS_LANDMARKS)]
        roster = worker_rosters[m_idx % len(worker_rosters)]
        is_en = (m_idx % 6 == 5)
        fence = 150 + (m_idx % 7) * 50
        reward = 45 + (m_idx % 9) * 15
        tid = f"task-{400 + m_idx}"
        online_human = 3 + (m_idx % 3)
        online_virtual = 2 + (m_idx % 4)
        online_total = online_human + online_virtual
        elig_human = sum(1 for w in roster if w["kind"] == "HUMAN")
        elig_virtual = sum(1 for w in roster if w["kind"] != "HUMAN")
        elig_count = len(roster)

        if m_idx % 3 == 0:
            # 3-step chain: create_task + check_available_workers + dispatch_tasks -> grounded summary
            topic_idx = (m_idx // 3) % len(mt_cn_topics)
            t_title = f"{lm['en']} {mt_en_topics[topic_idx]}" if is_en else f"{lm['short']}{mt_cn_topics[topic_idx]}"
            user_q = (
                f"Issue a {mt_en_topics[topic_idx].lower()} task at {lm['en']} with {fence}m geofence and reward {reward}, "
                "check how many workers can take it, and dispatch."
                if is_en
                else f"帮我给{lm['short']}下发一个{mt_cn_topics[topic_idx]}任务，围栏 {fence} 米，赏金 {reward} 元，人工审核，顺便统计可用工人名单并派单。"
            )
            calls_c: List[Tuple[str, Dict[str, Any]]] = [
                (
                    "create_task",
                    {
                        "title": t_title,
                        "landmark": lm["short"],
                        "coordinateMode": "GEO",
                        "geofenceMeters": fence,
                        "taskType": "CATEGORICAL",
                        "verificationMode": "MANUAL_REVIEW",
                        "openForClaim": True,
                        "requiredSkills": ["photo"],
                        "rewardPool": reward,
                    },
                ),
                ("check_available_workers", {"landmark": lm["short"], "geofenceMeters": fence, "requiredSkills": ["photo"]}),
                ("dispatch_tasks", {}),
            ]
            create_resp = json.dumps(
                {
                    "toolName": "create_task",
                    "success": True,
                    "data": {
                        "id": tid,
                        "title": t_title,
                        "latitude": lm["lat"],
                        "longitude": lm["lng"],
                        "geofenceMeters": fence,
                        "rewardPool": reward,
                        "verificationMode": "MANUAL_REVIEW",
                        "openForClaim": True,
                    },
                },
                ensure_ascii=False,
            )
            inelig_list = (
                [
                    {"name": "陈同学", "reasons": [f"OUT_OF_RANGE: {fence + 180}m > {fence}m"]},
                    {"name": "周同学", "reasons": ["MISSING_SKILLS: [photo]"]},
                ]
                if elig_count == 0
                else []
            )
            check_resp = json.dumps(
                {
                    "toolName": "check_available_workers",
                    "success": True,
                    "data": {
                        "taskId": tid,
                        "onlineWorkers": online_total,
                        "humanOnlineWorkers": online_human,
                        "virtualOnlineWorkers": online_virtual,
                        "eligibleCount": elig_count,
                        "eligibleHumanCount": elig_human,
                        "eligibleVirtualCount": elig_virtual,
                        "eligibleWorkers": roster,
                        "ineligibleWorkers": inelig_list,
                    },
                },
                ensure_ascii=False,
            )
            disp_resp = json.dumps(
                {
                    "toolName": "dispatch_tasks",
                    "success": True,
                    "data": {
                        "algorithm": "STCorrelatedMTA",
                        "dispatchedTaskCount": 1 if elig_count > 0 else 0,
                        "totalAssignedWorkers": elig_count,
                    },
                },
                ensure_ascii=False,
            )
            tool_resp_block = (
                f'<tool_response name="create_task">\n{create_resp}\n</tool_response>\n'
                f'<tool_response name="check_available_workers">\n{check_resp}\n</tool_response>\n'
                f'<tool_response name="dispatch_tasks">\n{disp_resp}\n</tool_response>'
            )
            if is_en:
                if elig_count > 0:
                    names_str = ", ".join(f"{w['name']} ({int(w['distanceMeters'])}m)" for w in roster)
                    final_reply = (
                        f"Task `{tid}` ({t_title}) has been created at {lm['en']} "
                        f"(geofence {fence}m, reward {reward}, MANUAL_REVIEW).\n"
                        f"- Online workers: {online_total} ({online_human} human / {online_virtual} virtual)\n"
                        f"- Eligible workers: {elig_count} ({elig_human} human / {elig_virtual} virtual): {names_str}\n"
                        f"- Dispatch result: dispatched 1 task to {elig_count} worker(s) using `STCorrelatedMTA`."
                    )
                else:
                    final_reply = (
                        f"Task `{tid}` ({t_title}) was created at {lm['en']} (geofence {fence}m, reward {reward}).\n"
                        f"- Online workers: {online_total} ({online_human} human / {online_virtual} virtual)\n"
                        f"- Eligible workers: 0 (陈同学: OUT_OF_RANGE; 周同学: MISSING_SKILLS [photo]).\n"
                        f"- Dispatch result: 0 workers assigned; the task remains open in `/worker` public hall for self-claim or manual assignment."
                    )
            else:
                if elig_count > 0:
                    names_str = "、".join(f"{w['name']}（{int(w['distanceMeters'])}m）" for w in roster)
                    final_reply = (
                        f"已成功创建并派发任务 `{tid}`「{t_title}」（位置：{lm['cn']}，电子围栏 {fence}m，赏金 {reward} 元，人工审核）：\n"
                        f"- 在线工人总数：{online_total} 人（真人 {online_human} / 虚拟 {online_virtual}）\n"
                        f"- 满足条件可用工人数：{elig_count} 人（真人 {elig_human} / 虚拟 {elig_virtual}）\n"
                        f"- 可用工人名单：{names_str}\n"
                        f"- 派单回执：已通过 `STCorrelatedMTA` 派发给 {elig_count} 位工人。"
                    )
                else:
                    final_reply = (
                        f"已创建任务 `{tid}`「{t_title}」（位置：{lm['cn']}，电子围栏 {fence}m，赏金 {reward} 元，人工审核），但暂未自动派出：\n"
                        f"- 在线工人总数：{online_total} 人（真人 {online_human} / 虚拟 {online_virtual}）\n"
                        f"- 满足条件可用工人数：0 人\n"
                        f"- 未满足原因：陈同学超出 {fence}m 电子围栏；周同学缺少 `photo` 技能。\n"
                        f"- 后续建议：任务已开放至 `/worker` 公开任务大厅供真人自主抢单，或在工作台点击「手动指派」强制派发。"
                    )
            _add_sft(
                rec_id=_stable_id("nl_sft_mt3", f"{m_idx}_{tid}"),
                category="nl_dispatch_multiturn",
                language="en" if is_en else "zh",
                messages=[
                    {"role": "system", "content": NL_DISPATCH_TOOL_SYSTEM_PROMPT},
                    {"role": "user", "content": user_q},
                    {"role": "assistant", "content": _format_tool_calls(calls_c)},
                    {"role": "user", "content": tool_resp_block},
                    {"role": "assistant", "content": final_reply},
                ],
                meta={"group": "multiturn_dispatch", "eligible_count": elig_count},
            )
        else:
            # 2-turn standalone worker check -> grounded summary
            skill_tag = mt_skills[(m_idx + m_idx // 12) % len(mt_skills)]
            q_variant = (m_idx // 12) % 3
            if is_en:
                en_templates = [
                    f"Check available workers with {skill_tag} skill near {lm['en']} within {fence}m and report the exact count and names.",
                    f"How many eligible workers around {lm['en']} ({fence}m radius) have `{skill_tag}` capability right now?",
                    f"Run a worker availability check for `{skill_tag}` within {fence}m of {lm['en']} and list online vs eligible counts.",
                ]
                user_q = en_templates[q_variant]
            else:
                cn_templates = [
                    f"帮我统计一下{lm['cn']}方圆 {fence} 米内，具备 {skill_tag} 技能的在线可用工人有几位，分别叫什么名字？",
                    f"查询{lm['short']}周边 {fence} 米范围内能接 {skill_tag} 任务的在线工人人数和名单。",
                    f"现在{lm['cn']} {fence} 米以内有哪些在线可用工人掌握 {skill_tag} 技能？请报出人数与距离。",
                ]
                user_q = cn_templates[q_variant]
            calls_w = [("check_available_workers", {"landmark": lm["short"], "geofenceMeters": fence, "requiredSkills": [skill_tag]})]
            inelig_list = [{"name": "刘同学", "reasons": [f"MISSING_SKILLS: [{skill_tag}]"]}] if elig_count == 0 else []
            check_resp = json.dumps(
                {
                    "toolName": "check_available_workers",
                    "success": True,
                    "data": {
                        "onlineWorkers": online_total,
                        "humanOnlineWorkers": online_human,
                        "virtualOnlineWorkers": online_virtual,
                        "eligibleCount": elig_count,
                        "eligibleHumanCount": elig_human,
                        "eligibleVirtualCount": elig_virtual,
                        "eligibleWorkers": roster,
                        "ineligibleWorkers": inelig_list,
                    },
                },
                ensure_ascii=False,
            )
            tool_resp_block = f'<tool_response name="check_available_workers">\n{check_resp}\n</tool_response>'
            if is_en:
                if elig_count > 0:
                    names_str = ", ".join(f"{w['name']} ({int(w['distanceMeters'])}m)" for w in roster)
                    final_reply = (
                        f"Worker availability near {lm['en']} (within {fence}m, skill `{skill_tag}`):\n"
                        f"- Total online: {online_total} ({online_human} human / {online_virtual} virtual)\n"
                        f"- Eligible: {elig_count} ({elig_human} human / {elig_virtual} virtual) — {names_str}."
                    )
                else:
                    final_reply = (
                        f"There are {online_total} online workers ({online_human} human / {online_virtual} virtual), "
                        f"but 0 currently match `{skill_tag}` within {fence}m of {lm['en']} (e.g., 刘同学 is missing `{skill_tag}`)."
                    )
            else:
                if elig_count > 0:
                    names_str = "、".join(f"{w['name']}（{int(w['distanceMeters'])}m）" for w in roster)
                    final_reply = (
                        f"{lm['cn']}方圆 {fence} 米内（要求技能 `{skill_tag}`）可用工人查询结果：\n"
                        f"- 当前在线工人总数：{online_total} 人（真人 {online_human} / 虚拟 {online_virtual}）\n"
                        f"- 符合条件的可用工人：{elig_count} 人（真人 {elig_human} / 虚拟 {elig_virtual}）\n"
                        f"- 名单：{names_str}。"
                    )
                else:
                    final_reply = (
                        f"当前系统在线工人共 {online_total} 人（真人 {online_human} / 虚拟 {online_virtual}），"
                        f"但{lm['cn']} {fence} 米内满足 `{skill_tag}` 技能条件的可用工人为 0 人（如刘同学缺少 `{skill_tag}` 技能）。"
                    )
            _add_sft(
                rec_id=_stable_id("nl_sft_mt2", f"{m_idx}_{skill_tag}"),
                category="nl_dispatch_multiturn",
                language="en" if is_en else "zh",
                messages=[
                    {"role": "system", "content": NL_DISPATCH_TOOL_SYSTEM_PROMPT},
                    {"role": "user", "content": user_q},
                    {"role": "assistant", "content": _format_tool_calls(calls_w)},
                    {"role": "user", "content": tool_resp_block},
                    {"role": "assistant", "content": final_reply},
                ],
                meta={"group": "multiturn_worker_check", "eligible_count": elig_count},
            )

    # --- Group D: 20 English plain-language field task dispatch conversations ---
    en_specs = [
        ("puddle photo inspection", "photo", "CATEGORICAL", "MANUAL_REVIEW", 1, ["photo", "gps"]),
        ("campus walkway lighting check", "photo", "CATEGORICAL", "MANUAL_REVIEW", 1, ["camera"]),
        ("lunchtime noise decibel measurement", "noise", "NUMERIC", "TRO_CONSENSUS", 3, ["noise", "gps"]),
        ("air quality PM2.5 reading", "air", "NUMERIC", "TRO_CONSENSUS", 2, ["air"]),
        ("Wi-Fi signal strength scan", "wifi", "NUMERIC", "AUTO_RULE", 2, ["wifi", "gps"]),
    ]
    for e_idx in range(20):
        lm = NWPU_CAMPUS_LANDMARKS[e_idx % len(NWPU_CAMPUS_LANDMARKS)]
        desc_lbl, kind, t_type, v_mode, min_sub, skills = en_specs[(e_idx + e_idx // 5) % len(en_specs)]
        fence = [150, 180, 200, 250, 300, 350, 400][e_idx % 7]
        reward = [45, 55, 65, 85, 95, 110, 140][e_idx % 7]
        req_wm = (kind == "photo" and e_idx % 3 == 0)
        closed_hall = (e_idx % 5 == 4)
        verb = ["Issue a task", "Post a task", "Create and dispatch a field task", "Publish a campus task"][e_idx % 4]
        wm_part = ", require GPS watermark" if req_wm else ""
        hall_part = ", closed claim hall (do not open for self-claim)" if closed_hall else ""
        prompt = (
            f"{verb} for {desc_lbl} at {lm['en']}, geofence {fence}m, reward {reward}, "
            f"verification {v_mode}{wm_part}{hall_part}, check available workers and dispatch."
        )
        c_args: Dict[str, Any] = {
            "title": f"{lm['en']} {desc_lbl.title()}",
            "description": f"Perform {desc_lbl} around {lm['en']}",
            "landmark": lm["short"],
            "coordinateMode": "GEO",
            "geofenceMeters": fence,
            "taskType": t_type,
            "verificationMode": v_mode,
            "openForClaim": not closed_hall,
            "requiredSkills": list(skills),
            "rewardPool": reward,
            "minSubmissions": min_sub,
        }
        if req_wm:
            c_args["requireWatermark"] = True
        calls_e = [
            ("create_task", c_args),
            ("check_available_workers", {"landmark": lm["short"], "geofenceMeters": fence, "requiredSkills": list(skills)}),
            ("dispatch_tasks", {}),
        ]
        _add_sft(
            rec_id=_stable_id("nl_sft_en", f"{e_idx}_{prompt}"),
            category="nl_dispatch_tool_call",
            language="en",
            messages=[
                {"role": "system", "content": NL_DISPATCH_TOOL_SYSTEM_PROMPT},
                {"role": "user", "content": prompt},
                {"role": "assistant", "content": _format_tool_calls(calls_e)},
            ],
            meta={"group": "en_dispatch", "tools": ["create_task", "check_available_workers", "dispatch_tasks"]},
        )

    rng.shuffle(all_sft)
    val_count = min(12, max(10, len(all_sft) // 10))
    nl_val = all_sft[:val_count]
    nl_train = all_sft[val_count:]

    # Hard zero-leakage check
    sft_keys = {
        _normalize_prompt_key(next((m["content"] for m in row["messages"] if m["role"] == "user"), ""))
        for row in (nl_train + nl_val)
    }
    leaks = bench_prompt_keys.intersection(sft_keys)
    if leaks:
        raise RuntimeError(f"NL dispatch benchmark leakage detected: {len(leaks)} overlapping prompts")

    return nl_train, nl_val, nl_bench


# ---------------------------------------------------------------------------
# 15-Algorithm, 2 New Verified Papers (CCS_TA & iCrowd), PaperReproRunner & 12-Tool QA/RAG
# ---------------------------------------------------------------------------

def build_v2_knowledge_sft_and_rag() -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
    """Generate focused text SFT QA pairs & RAG docs for CrowdOS v1.7+ / v2 upgrades."""
    qa_pairs: List[Tuple[str, str, str, str]] = [
        (
            "v2_algorithms_15",
            "zh",
            "CrowdOS 最新版本一共注册了多少种调度与激励算法？请准确区分内置基线、已核验 @PaperReference 论文算法和非论文 SPI 扩展。",
            "CrowdOS 共自动注册 **15 种调度与激励算法**（可通过 `GET /api/v1/algorithms` 或 `crowdos algo list` 核验）：\n"
            "1. **5 项内置内核基线（无 `@PaperReference`）**：`DefaultAlgo`、`PTMost`、`T_Most`、`T_Random`、`GGA_I`。\n"
            "2. **8 项已核验 `@PaperReference` 顶刊/顶会论文 SPI 算法**：\n"
            "   - `STCorrelatedMTA`（Liang Wang et al., IEEE TMC 2019）\n"
            "   - `CompactDAG`（Liang Wang et al., IEEE TMC 2022）\n"
            "   - `OnlineMultiSkill`（Lei Han et al., IEEE TMC 2023）\n"
            "   - `RobustTA`（Liang Wang et al., IEEE TMC 2023）\n"
            "   - `TaskMe`（Yan Liu et al., ACM UbiComp 2016）\n"
            "   - `PrivacyTruthfulAuction`（Zhibo Wang et al., IEEE TMC 2023）\n"
            "   - **`CCS_TA`**（Leye Wang et al., ACM UbiComp 2015 — 压缩群智感知在线质量保障任务分配）\n"
            "   - **`iCrowd`**（Haoyi Xiong et al., IEEE TMC 2016 — 便车群智感知 k-深度概率覆盖近优任务分配）\n"
            "3. **2 项非论文 CrowdOS SPI 扩展（不带 `@PaperReference`，严禁虚构论文引用）**：`HeteroCollab`、`StackelbergIncentive`。",
        ),
        (
            "v2_algorithms_15",
            "en",
            "How many registered algorithms does the latest CrowdOS ship, and how do they break down across baselines, verified `@PaperReference` papers, and SPI extensions?",
            "CrowdOS ships **15 registered algorithms**:\n"
            "1. **5 built-in kernel baselines (NO `@PaperReference`)**: `DefaultAlgo`, `PTMost`, `T_Most`, `T_Random`, `GGA_I`.\n"
            "2. **8 verified `@PaperReference` SPI algorithms**: `STCorrelatedMTA` (IEEE TMC 2019), `CompactDAG` (IEEE TMC 2022), `OnlineMultiSkill` (IEEE TMC 2023), `RobustTA` (IEEE TMC 2023), `TaskMe` (ACM UbiComp 2016), `PrivacyTruthfulAuction` (IEEE TMC 2023), **`CCS_TA`** (ACM UbiComp 2015, Leye Wang et al.), and **`iCrowd`** (IEEE TMC 2016, Haoyi Xiong et al.).\n"
            "3. **2 non-paper CrowdOS SPI extensions (NO `@PaperReference` — never fabricate citations)**: `HeteroCollab` and `StackelbergIncentive`.",
        ),
        (
            "v2_ccs_ta",
            "zh",
            "请详细介绍 CrowdOS 中的 `CCS_TA` 算法原理、数学核函数以及已核验的 `@PaperReference` 论文引用信息。",
            "**`CCS_TA`**（实现类：`CCS_TAFactory`，SPI 提供者：`CCS_TAProvider`）是面向压缩群智感知（Compressive Crowdsensing）的在线质量保障任务分配算法：\n"
            "- **已核验 `@PaperReference`**：Leye Wang, Daqing Zhang, Animesh Pathak, Chao Chen, Haoyi Xiong, Dingqi Yang, Yasha Wang，《CCS-TA: Quality-Guaranteed Online Task Allocation in Compressive Crowdsensing》，发表于 **ACM UbiComp 2015**。\n"
            "- **核心机制**：\n"
            "  1. 计算任务位置的径向空间相关核矩阵 $K(i, j) = \\exp(-d(i, j)^2 / (2\\sigma^2))$（`sigma=0` 时按平均正距离的一半自适应估计）；\n"
            "  2. 维护每个未选任务的残差空间不确定度 $u_i = 1 - \\max_{s \\in \\text{selected}} K(i, s)$（初始为 `1.0`）；\n"
            "  3. 在 `POIConstraint`、`BudgetConstraint`、`SkillSetConstraint`、`ReliabilityThresholdConstraint`、单人容量 `q` 与全局预算上限下，迭代选择最大化 $(u_i + 0.15) \\cdot \\text{reliability} / (\\text{cost} + \\varepsilon)$ 的可行（任务，工人）对。",
        ),
        (
            "v2_ccs_ta",
            "en",
            "Explain CrowdOS's `CCS_TA` algorithm, its spatial correlation kernel, and its verified `@PaperReference` citation.",
            "`CCS_TA` (`CCS_TAFactory` / `CCS_TAProvider`) implements Compressive Crowdsensing online task allocation:\n"
            "- **Verified `@PaperReference`**: Leye Wang, Daqing Zhang, Animesh Pathak, Chao Chen, Haoyi Xiong, Dingqi Yang, Yasha Wang, *\"CCS-TA: Quality-Guaranteed Online Task Allocation in Compressive Crowdsensing\"*, **ACM UbiComp 2015**.\n"
            "- **Method**: computes the radial spatial correlation kernel $K(i,j)=\\exp(-d(i,j)^2/(2\\sigma^2))$, maintains each unselected task's residual spatial uncertainty $u_i = 1 - \\max_{s \\in S} K(i,s)$, and greedily assigns budget- and constraint-feasible `(task, worker)` pairs maximizing `(u_i + 0.15) * reliability / (effectiveCost + eps)`.",
        ),
        (
            "v2_ccs_ta",
            "zh",
            "请提供 CrowdOS 算法 `CCS_TA` 的标准 BibTeX 参考文献条目。",
            "依据 `CCS_TAFactory.java` 上的运行时 `@PaperReference` 注解：\n"
            "```bibtex\n"
            "@inproceedings{wang2015_ccs_ta,\n"
            "  author    = {Leye Wang and Daqing Zhang and Animesh Pathak and Chao Chen and Haoyi Xiong and Dingqi Yang and Yasha Wang},\n"
            "  title     = {{CCS-TA: Quality-Guaranteed Online Task Allocation in Compressive Crowdsensing}},\n"
            "  booktitle = {ACM UbiComp},\n"
            "  year      = {2015},\n"
            "  note      = {CrowdOS algorithm: CCS_TA}\n"
            "}\n"
            "```",
        ),
        (
            "v2_icrowd",
            "zh",
            "请详细介绍 CrowdOS 中的 `iCrowd` 算法原理、k-深度概率覆盖公式以及已核验的 `@PaperReference` 论文引用信息。",
            "**`iCrowd`**（实现类：`ICrowdFactory`，SPI 提供者：`ICrowdProvider`）是面向便车群智感知（Piggyback Crowdsensing）的近似最优任务分配算法：\n"
            "- **已核验 `@PaperReference`**：Haoyi Xiong, Daqing Zhang, Guanling Chen, Leye Wang, Vincent Gauthier, Laura E. Barnes，《iCrowd: Near-Optimal Task Allocation for Piggyback Crowdsensing》，发表于 **IEEE TMC 2016**。\n"
            "- **核心机制**：\n"
            "  1. 计算工人对任务的便车覆盖概率 $p(w, t) = \\text{clamp}(\\text{reliability}_w \\cdot \\exp(-d(w, t) / \\text{scale}), 0.05, 0.99)$；\n"
            "  2. 维护每个任务在深度上限 $|S_t| \\le k$（默认 `DEFAULT_K_DEPTH = 2`）下的联合概率覆盖质量 $C_t = 1 - \\prod_{w \\in S_t}(1 - p(w, t))$；\n"
            "  3. 在单任务与全局预算及单人容量约束下执行次模边际增益-成本比 $\\Delta C(w,t)/(\\text{cost}+\\varepsilon)$ 贪心选择，并与最优单任务可行分配比较取更优者（保留 $1 - 1/\\sqrt{e}$ 预算次模近似保证结构）。",
        ),
        (
            "v2_icrowd",
            "en",
            "Explain CrowdOS's `iCrowd` algorithm, its k-depth probabilistic coverage model, and its verified `@PaperReference` citation.",
            "`iCrowd` (`ICrowdFactory` / `ICrowdProvider`) implements near-optimal Piggyback Crowdsensing task allocation:\n"
            "- **Verified `@PaperReference`**: Haoyi Xiong, Daqing Zhang, Guanling Chen, Leye Wang, Vincent Gauthier, Laura E. Barnes, *\"iCrowd: Near-Optimal Task Allocation for Piggyback Crowdsensing\"*, **IEEE TMC 2016**.\n"
            "- **Method**: models piggyback coverage probability $p(w,t)=\\text{clamp}(r_w \\cdot \\exp(-d(w,t)/\\text{scale}), 0.05, 0.99)$, maximizes joint k-depth coverage $C_t = 1 - \\prod_{w \\in S_t}(1 - p(w,t))$ (`DEFAULT_K_DEPTH=2`) under per-task/global budgets via submodular marginal-gain-per-cost greedy selection compared against the best single-task allocation ($1 - 1/\\sqrt{e}$ budgeted submodular structure).",
        ),
        (
            "v2_icrowd",
            "zh",
            "请给出 CrowdOS 算法 `iCrowd` 已核验的 BibTeX 条目，并说明它与 `RobustTA` 的主要区别。",
            "`iCrowd` 的运行时核验 BibTeX 为：\n"
            "```bibtex\n"
            "@article{xiong2016_icrowd,\n"
            "  author    = {Haoyi Xiong and Daqing Zhang and Guanling Chen and Leye Wang and Vincent Gauthier and Laura E. Barnes},\n"
            "  title     = {{iCrowd: Near-Optimal Task Allocation for Piggyback Crowdsensing}},\n"
            "  journal   = {IEEE TMC},\n"
            "  year      = {2016},\n"
            "  note      = {CrowdOS algorithm: iCrowd}\n"
            "}\n"
            "```\n"
            "**与 `RobustTA`（IEEE TMC 2023）的区别**：`iCrowd` 面向便车感知，以距离衰减覆盖概率 $p(w,t)$ 为基础在深度上限 $k$ 与预算下最大化总概率覆盖质量；`RobustTA` 则以达到每任务可靠度阈值 `ReliabilityThresholdConstraint`（默认 $\\theta_t = 0.9$）为约束招募冗余备份工人。",
        ),
        (
            "v2_paper_repro",
            "zh",
            "CrowdOS 的一键论文复现套件 `PaperReproRunner` 怎么运行？会输出哪些 LaTeX、SVG 和统计显著性检验文件？",
            "CrowdOS 提供纯 Java 一键论文实验复现器 `cn.crowdos.simsys.experiment.PaperReproRunner`（无需 Python/R）：\n"
            "- **一键启动脚本**：Linux/macOS 运行 `./scripts/paper/run_paper_experiments.sh`，Windows 运行 `powershell -ExecutionPolicy Bypass -File .\\scripts\\paper\\run_paper_experiments.ps1`（支持 `--out`、`--seed 42`、`--seeds 5`、`--scenarios`、`--skip-build`、`--offline`）。\n"
            "- **自动发现全部 15 算法**并在默认 6 大场景（`CAMPUS_MCS`、`CLUSTERED_HOTSPOTS`、`ROBUST_STRESS`、`HETERO_COLLAB`、`geolife_sample`、`foursquare_sample`）执行多种子评测。\n"
            "- **输出产物**：`tables/<scenario>.tex`（IEEE `booktabs` 三线表）、`figures/<scenario>_completionRate.svg` 与 `_avgTravelDistance.svg`（Okabe-Ito 矢量图）、`references.bib`（仅含 8 项运行时核验 `@PaperReference` 文献，绝不为 `HeteroCollab`/`StackelbergIncentive` 虚构引用）、`statistical_significance.{md,json}`（相对 `T_Most` 基线的配对双尾 Student's t 检验、Wilcoxon 符号秩检验、Cohen's d 与 95% CI）、`SUMMARY.md` 以及 `MANIFEST_SHA256.txt`。",
        ),
        (
            "v2_paper_repro",
            "en",
            "How does CrowdOS `PaperReproRunner` work for one-click paper reproducibility, and what statistical tests and artifacts does it output?",
            "`cn.crowdos.simsys.experiment.PaperReproRunner` (invoked via `./scripts/paper/run_paper_experiments.sh` or `.\\scripts\\paper\\run_paper_experiments.ps1`) runs a pure-Java 6-scenario x 5-seed benchmark across all 15 auto-discovered algorithms (`CAMPUS_MCS`, `CLUSTERED_HOTSPOTS`, `ROBUST_STRESS`, `HETERO_COLLAB`, `geolife_sample`, `foursquare_sample`).\n"
            "It generates: `tables/*.tex` (IEEE `booktabs`), `figures/*_completionRate.svg` & `*_avgTravelDistance.svg`, runtime-verified `references.bib` (strictly the 8 `@PaperReference` papers), `statistical_significance.{md,json}` (paired two-sided Student's t-test, paired Wilcoxon signed-rank test, paired Cohen's d, and 95% CI vs `T_Most` on `completionRate`, `avgTravelDistance`, `totalCost`), `SUMMARY.md`, and `MANIFEST_SHA256.txt`.",
        ),
        (
            "v2_crowdbot_12",
            "zh",
            "CrowdBot 现在提供哪 12 个实时工具？大白话自然语言下发实景任务和可用工人预检是怎么协作的？",
            "CrowdBot（`AgentChatServiceImpl.java`）共提供 **12 个实时操控工具**：`get_live_snapshot`、`load_preset`、`create_task`、`check_available_workers`、`spawn_workers`、`select_algorithm`、`dispatch_tasks`、`hybrid_step`、`configure_privacy`、`evaluate_incentives`、`run_benchmark`、`analyze_experiment`。\n"
            "大白话实景派单闭环：\n"
            "1. 调用 `create_task` 解析口语需求，支持 `description`、西工大校园地标 `landmark`（自动编码长安/友谊校区 WGS84 经纬度）、`geofenceMeters`、`rewardPool`、`verificationMode`（`MANUAL_REVIEW`/`TRO_CONSENSUS`/`AUTO_RULE`）、`openForClaim`、`formTemplateId`、`requireWatermark` 与技能/异构节点约束；\n"
            "2. 调用 `check_available_workers` 实时统计在线工人数（真人/虚拟）与满足该任务条件的可用工人名单、距离及不满足原因；\n"
            "3. 如需立即派发则调用 `dispatch_tasks`，并在最终回复中如实汇总任务编号、在线人数、可用工人名单与派单结果。",
        ),
        (
            "v2_crowdbot_12",
            "en",
            "What are the 12 live tools in CrowdBot, and how do `create_task` and `check_available_workers` support plain-language field-ops dispatch?",
            "CrowdBot exposes **12 live tools**: `get_live_snapshot`, `load_preset`, `create_task`, `check_available_workers`, `spawn_workers`, `select_algorithm`, `dispatch_tasks`, `hybrid_step`, `configure_privacy`, `evaluate_incentives`, `run_benchmark`, and `analyze_experiment`.\n"
            "`create_task` supports rich field-ops parameters (`description`, NWPU Chang'an/Youyi campus `landmark` geocoding to WGS84, `latitude`/`longitude`, `coordinateMode`, `geofenceMeters`, `verificationMode`, `openForClaim`, `formTemplateId`, `requireWatermark`), while `check_available_workers` returns exact online and eligible worker counts, names, Haversine distances, and per-worker ineligible reasons before or alongside `dispatch_tasks`.",
        ),
        (
            "v2_anti_halluc",
            "zh",
            "`CCS_TA` 和 `iCrowd` 分别发表在什么会议/期刊？`HeteroCollab` 和 `StackelbergIncentive` 现在加上 `@PaperReference` 了吗？",
            "- **`CCS_TA`** 带有已核验 `@PaperReference`：Leye Wang et al., **ACM UbiComp 2015**；\n"
            "- **`iCrowd`** 带有已核验 `@PaperReference`：Haoyi Xiong et al., **IEEE TMC 2016**；\n"
            "- **`HeteroCollab` 与 `StackelbergIncentive` 依然没有 `@PaperReference` 注解**，它们是 CrowdOS 非论文 SPI 扩展算法，严禁为其虚构 IEEE TMC 或任何顶刊论文出处。",
        ),
        (
            "v2_anti_halluc",
            "en",
            "Do `HeteroCollab` or `StackelbergIncentive` carry `@PaperReference` citations now that CrowdOS has 15 algorithms?",
            "No. Even in the 15-algorithm CrowdOS catalog, `HeteroCollab` and `StackelbergIncentive` remain **non-paper CrowdOS SPI extensions** WITHOUT `@PaperReference` annotations — never fabricate citations for them. The 8 verified `@PaperReference` algorithms are `STCorrelatedMTA` (IEEE TMC 2019), `CompactDAG` (IEEE TMC 2022), `OnlineMultiSkill` (IEEE TMC 2023), `RobustTA` (IEEE TMC 2023), `TaskMe` (ACM UbiComp 2016), `PrivacyTruthfulAuction` (IEEE TMC 2023), `CCS_TA` (ACM UbiComp 2015), and `iCrowd` (IEEE TMC 2016).",
        ),
        (
            "v2_vlm_prereview",
            "zh",
            "CrowdOS 的 `VlmVisualReviewService` 接入本地 CrowdOS-VLM 做外场照片 AI 视觉预审时，返回什么 JSON 格式？",
            "`VlmVisualReviewService` 使用固定系统提示词（`CrowdOSVlmProperties.DEFAULT_PROMPT_TEMPLATE`），要求视觉模型仅返回严格合法 JSON：\n"
            '`{"status":"RECOMMEND_APPROVE|NEEDS_HUMAN_REVIEW|RECOMMEND_REJECT","score":0-100,"summary":"concise reason in Chinese","issues":["issue1"]}`。\n'
            "服务端收到后还会叠加防作弊硬规则（如 `DUPLICATE_IMAGE` 重复图片与 `OUT_OF_GEOFENCE` 电子围栏越界）交叉核验，确保结果安全可靠；当未配置远端 VLM 时自动降级为内置启发式取证预审。",
        ),
        (
            "v2_vlm_prereview",
            "en",
            "What strict JSON schema does CrowdOS `VlmVisualReviewService` expect from CrowdOS-VLM during field-photo pre-review?",
            "`VlmVisualReviewService` uses `CrowdOSVlmProperties.DEFAULT_PROMPT_TEMPLATE` and requires raw valid JSON with no surrounding prose: "
            '`{"status":"RECOMMEND_APPROVE|NEEDS_HUMAN_REVIEW|RECOMMEND_REJECT","score":0-100,"summary":"concise reason in Chinese","issues":["issue1"]}`. '
            "The server also cross-checks hard forensics flags (`DUPLICATE_IMAGE`, `OUT_OF_GEOFENCE`) and falls back to built-in heuristic review if no remote VLM is configured.",
        ),
    ]

    v2_sft: List[Dict[str, Any]] = []
    for cat, lang, q, a in qa_pairs:
        sys_p = VLM_SYSTEM_PROMPT_ZH if lang == "zh" else VLM_SYSTEM_PROMPT_EN
        v2_sft.append(
            {
                "id": _stable_id(f"v2_txt_{cat}_{lang}", q),
                "category": cat,
                "language": lang,
                "modality": "text",
                "images": [],
                "messages": [
                    {"role": "system", "content": sys_p},
                    {"role": "user", "content": q},
                    {"role": "assistant", "content": a},
                ],
                "metadata": {"source": "crowdos_v2_refresh"},
            }
        )

    v2_rag_docs: List[Dict[str, Any]] = [
        {
            "doc_id": "crowdos_v2_algo_catalog_15",
            "source_type": "crowdos_code",
            "title": "CrowdOS 15 Registered Algorithms (8 Verified @PaperReference + 2 Non-Paper SPI + 5 Baselines)",
            "section": "ALGO/15_algorithms",
            "citation": "ALGO/src/main/resources/META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider",
            "text": (
                "CrowdOS registers 15 algorithms in total:\n"
                "- 5 built-in kernel baselines (NO @PaperReference): DefaultAlgo, PTMost, T_Most, T_Random, GGA_I.\n"
                "- 8 verified @PaperReference peer-reviewed SPI algorithms: "
                "STCorrelatedMTA (Liang Wang et al., IEEE TMC 2019), "
                "CompactDAG (Liang Wang et al., IEEE TMC 2022), "
                "OnlineMultiSkill (Lei Han et al., IEEE TMC 2023), "
                "RobustTA (Liang Wang et al., IEEE TMC 2023), "
                "TaskMe (Yan Liu et al., ACM UbiComp 2016), "
                "PrivacyTruthfulAuction (Zhibo Wang et al., IEEE TMC 2023), "
                "CCS_TA (Leye Wang et al., ACM UbiComp 2015), "
                "iCrowd (Haoyi Xiong et al., IEEE TMC 2016).\n"
                "- 2 non-paper CrowdOS SPI extensions (NO @PaperReference — never fabricate citations): "
                "HeteroCollab, StackelbergIncentive."
            ),
            "metadata": {"algorithms_total": 15, "verified_papers": 8},
        },
        {
            "doc_id": "crowdos_v2_paper_ccs_ta",
            "source_type": "mcs_papers",
            "title": "CCS-TA: Quality-Guaranteed Online Task Allocation in Compressive Crowdsensing",
            "section": "Verified @PaperReference — CCS_TA",
            "citation": "Leye Wang, Daqing Zhang, Animesh Pathak, Chao Chen, Haoyi Xiong, Dingqi Yang, Yasha Wang. ACM UbiComp 2015 (CrowdOS: CCS_TA)",
            "text": (
                "Algorithm: CCS_TA (CCS_TAFactory / CCS_TAProvider).\n"
                "Authors: Leye Wang, Daqing Zhang, Animesh Pathak, Chao Chen, Haoyi Xiong, Dingqi Yang, Yasha Wang.\n"
                "Venue & Year: ACM UbiComp 2015. Category: Compressive Crowdsensing.\n"
                "Summary: Computes radial spatial correlation kernel K(i,j)=exp(-d(i,j)^2/(2*sigma^2)) over task locations, "
                "tracks each unselected task's residual spatial uncertainty u_i = 1 - max_{s in selected} K(i,s), and "
                "iteratively selects feasible (task, worker) pairs maximizing (u_i + 0.15) * reliability / (effectiveCost + eps) "
                "under POIConstraint, BudgetConstraint, SkillSetConstraint, ReliabilityThresholdConstraint, worker capacity q, and global budget."
            ),
            "metadata": {"algorithm": "CCS_TA", "year": 2015, "venue": "ACM UbiComp"},
        },
        {
            "doc_id": "crowdos_v2_paper_icrowd",
            "source_type": "mcs_papers",
            "title": "iCrowd: Near-Optimal Task Allocation for Piggyback Crowdsensing",
            "section": "Verified @PaperReference — iCrowd",
            "citation": "Haoyi Xiong, Daqing Zhang, Guanling Chen, Leye Wang, Vincent Gauthier, Laura E. Barnes. IEEE TMC 2016 (CrowdOS: iCrowd)",
            "text": (
                "Algorithm: iCrowd (ICrowdFactory / ICrowdProvider).\n"
                "Authors: Haoyi Xiong, Daqing Zhang, Guanling Chen, Leye Wang, Vincent Gauthier, Laura E. Barnes.\n"
                "Venue & Year: IEEE TMC 2016. Category: Piggyback Crowdsensing.\n"
                "Summary: Models piggyback coverage probability p(w,t) = clamp(reliability_w * exp(-d(w,t)/scale), 0.05, 0.99), "
                "maximizes k-depth joint probabilistic coverage C_t = 1 - prod_{w in S_t}(1 - p(w,t)) (DEFAULT_K_DEPTH=2) under "
                "per-task/global budgets and capacity q via submodular marginal-gain-per-cost greedy selection compared against "
                "the best single-task allocation (preserving 1 - 1/sqrt(e) budgeted submodular maximization structure)."
            ),
            "metadata": {"algorithm": "iCrowd", "year": 2016, "venue": "IEEE TMC"},
        },
        {
            "doc_id": "crowdos_v2_paper_repro_runner",
            "source_type": "crowdos_docs",
            "title": "CrowdOS One-Click Paper Reproducibility Suite (PaperReproRunner)",
            "section": "PaperReproRunner",
            "citation": "SimulationSystem/.../PaperReproRunner.java & scripts/paper/README.md",
            "text": (
                "PaperReproRunner (cn.crowdos.simsys.experiment.PaperReproRunner) benchmarks all 15 auto-discovered "
                "CrowdOS algorithms across 6 default scenarios (CAMPUS_MCS, CLUSTERED_HOTSPOTS, ROBUST_STRESS, "
                "HETERO_COLLAB, geolife_sample, foursquare_sample) with 5 seeds (default base seed 42) in pure Java.\n"
                "Launch via ./scripts/paper/run_paper_experiments.sh or .\\scripts\\paper\\run_paper_experiments.ps1.\n"
                "Outputs: tables/<scenario>.tex (IEEE booktabs), figures/<scenario>_completionRate.svg & _avgTravelDistance.svg, "
                "verified runtime references.bib (8 @PaperReference entries), statistical_significance.{md,json} "
                "(paired two-sided Student's t-test, Wilcoxon signed-rank test, paired Cohen's d, 95% CI vs T_Most), "
                "SUMMARY.md, and MANIFEST_SHA256.txt."
            ),
            "metadata": {"class": "PaperReproRunner", "scenarios": 6},
        },
        {
            "doc_id": "crowdos_v2_crowdbot_12_tools",
            "source_type": "crowdos_code",
            "title": "CrowdBot 12 Live Tools & Plain-Language Field-Ops Dispatch (NWPU Landmarks)",
            "section": "AgentChatServiceImpl/12_tools",
            "citation": "crowdos-server/.../AgentChatServiceImpl.java",
            "text": (
                "CrowdBot exposes 12 live tools: get_live_snapshot, load_preset, create_task, check_available_workers, "
                "spawn_workers, select_algorithm, dispatch_tasks, hybrid_step, configure_privacy, evaluate_incentives, "
                "run_benchmark, analyze_experiment.\n"
                "create_task supports description, NWPU Chang'an & Youyi Campus landmark geocoding "
                "(长安校区图书馆 34.0325/108.7648, 启翔湖 34.0338/108.7662, 星天苑 34.0286/108.7615, 云天苑 34.0352/108.7695, "
                "海天苑 34.0298/108.7705, 计算机学院 34.0315/108.7685, 教学东楼 34.0322/108.7672, 教学西楼 34.0318/108.7625, "
                "翱翔体育馆 34.0345/108.7612, 东门 34.0320/108.7745, 南门 34.0268/108.7650, 友谊校区 34.2435/108.9125), "
                "latitude, longitude, coordinateMode, geofenceMeters, verificationMode (MANUAL_REVIEW|TRO_CONSENSUS|AUTO_RULE), "
                "openForClaim, formTemplateId, requireWatermark.\n"
                "check_available_workers computes online human/virtual worker counts, eligible worker names/distances, "
                "and ineligible reasons for a taskId or ad-hoc skills/landmark filters."
            ),
            "metadata": {"tool_count": 12},
        },
    ]

    return v2_sft, v2_rag_docs


# ---------------------------------------------------------------------------
# UI Screenshot Atlas Helpers
# ---------------------------------------------------------------------------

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
    elif "workspaces" in sid:
        groups.extend([["工作区", "Workspace", "多工作区", "空间"], ["切换", "管理", "新建", "团队", "隔离", "弹窗"]])
    elif "decompose" in sid:
        groups.extend([["分解", "拆分", "子任务", "decompose"], ["网格", "任务", "空间", "弹窗"]])
    elif "bundles" in sid:
        groups.extend([["任务包", "打包", "bundle", "组合"], ["派发", "任务", "路线", "弹窗"]])
    elif "crowdbot_nl_dispatch" in sid:
        groups.extend([["CrowdBot", "自然语言", "大白话", "下发"], ["可用工人", "派单", "工具", "地标"]])
    elif "sensors" in sid:
        groups.extend([["传感器", "GPS", "定位", "sensor"], ["噪音", "声音", "光照", "采集", "手机"]])
    elif "history" in sid:
        groups.extend([["实验历史", "留档", "历史记录"], ["横评", "扫描", "复现", "LaTeX"]])
    elif "inbox" in sid:
        groups.extend([["消息", "通知", "动态"], ["审核", "驳回", "派单", "实时"]])
    elif "vlm_config" in sid:
        groups.extend([["AI 视觉预审", "视觉预审", "VLM"], ["OpenAI", "初审", "阈值", "照片"]])
    elif "catalog" in sid:
        groups.extend([["15", "13", "算法", "论文"], ["CCS_TA", "iCrowd", "STCorrelatedMTA", "CompactDAG", "西工大", "顶刊"]])
    elif "benchmark" in sid:
        groups.extend([["横评", "多种子", "基准"], ["LaTeX", "BibTeX", "SVG"]])
    elif "sweep" in sid:
        groups.extend([["参数扫描", "敏感性", "6 维", "6维", "7 维", "7维"], ["SVG", "曲线", "隐私", "恶意"]])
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
        "btn_decompose": [["分解", "拆分", "子任务"], ["网格", "任务", "弹窗"]],
        "btn_bundles": [["任务包", "打包", "组合"], ["派发", "任务", "弹窗"]],
        "btn_workspaces": [["工作区", "Workspace", "多工作区"], ["切换", "管理", "团队"]],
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

    overview_text = (
        "CrowdOS v1.7+ Web 控制台采用 Vue 3 + TypeScript + Naive UI + Leaflet 构建，分为三大清晰隔离的工作空间：\n"
        "1. 实景采集工作台（路径 `/` 或 `/ops`）：顶部有 4 步实景采集闭环进度条（1 发布实景任务/扫码邀人 → "
        "2 自动派单或手动指派 → 3 追踪真人采集 → 4 逐份审核/结单发奖）；左侧为全球实景采集地图（WGS84），"
        "地图上方提供生产工具栏（批量导入点位 CSV/GeoJSON、采集表单库自定义问卷、任务空间分解 Decompose、任务包 Bundles、"
        "多工作区 Workspaces 管理、导出数据集/结算单、AI 视觉预审 VLM 配置、Webhook 推送）；"
        "右侧为 4 个标签页（任务发布与派单、人工审核与结单、真人档案与榜单、场次历史归档）。\n"
        "2. 科研实验平台（路径 `/research`）：顶部为仿真工具栏（6 套预设场景如 HETERO_COLLAB、固定随机种子 Seed、"
        "虚拟节点注入、15 种调度算法选择器含 8 篇已核验 @PaperReference 论文算法 CCS_TA 与 iCrowd、一键派单、离散步进、"
        "TRO 真值质检预览、真实轨迹导入器 GeoLife/Foursquare/Taxi）；"
        "中部为异构节点与 Geo-DP 位置差分隐私地图（真实 vs 加噪位置对比与 ε 滑块）；"
        "底部为 5 大科研标签页（15 算法多种子横评与 LaTeX/BibTeX/SVG 导出、多维参数扫描、"
        "异构协同与 Stackelberg/拍卖 IR&IC 激励审计、实验历史留档、15 算法与 8 篇已核验顶刊论文目录）。\n"
        "3. 手机工人采集端（路径 `/worker`，支持 PWA 弱网离线暂存）：含新人入驻引导页、身份与 GPS/多传感器采集面板、"
        "「我的任务」「任务大厅（自主抢单）」「消息（实时审图与派单通知）」三大标签页及拍照动态表单提交抽屉。\n"
        "此外，桌面端右下角常驻悬浮 CrowdBot 智能导游抽屉，支持文本对话、12 个实时工具操控（含大白话自然语言实景任务下发"
        "与可用工人预检 check_available_workers）以及粘贴/上传页面截图看图问答。"
    )
    docs.append(
        {
            "doc_id": "crowdos_ui_guide_master_overview",
            "source_type": "crowdos_docs",
            "title": "CrowdOS Web UI 三大工作台全景导航与布局说明书",
            "section": "ui_guide/master_overview",
            "citation": "crowdos-web/src/router/index.ts & AppShell.vue (v1.7+)",
            "text": overview_text,
            "metadata": {"workspace": "ALL", "version": manifest.get("version", "1.7.0")},
        }
    )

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
    """Generate multimodal v2 SFT dataset, held-out VLM & NL-dispatch benchmarks, and upgraded RAG corpus."""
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

    vlm_ui_train: List[Dict[str, Any]] = []
    vlm_ui_val: List[Dict[str, Any]] = []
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

    # 1. Process every real screenshot (v1.4 + v1.7+) & its exact DOM regions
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
                    vlm_ui_val.append(rec)
                else:
                    vlm_ui_train.append(rec)

            rec_en = _make_vlm_sft_record(
                rec_id=_stable_id("vlm_full_en", sid),
                category="ui_full_page",
                language="en",
                image_rel=full_rel,
                user_prompt=full_en_prompts[shot_idx % len(full_en_prompts)],
                assistant_reply=ans_en,
                meta={"shot_id": sid, "workspace": shot.get("workspace")},
            )
            vlm_ui_train.append(rec_en)

            ws = shot.get("workspace", "FIELD_OPS")
            nav_prompt = "我刚进入截图里这个界面，能快速告诉我它属于哪个工作台，以及推荐的操作步骤吗？"
            if ws == "FIELD_OPS":
                nav_ans = (
                    f"你当前位于 **实景采集工作台（`/`）** 的「{shot.get('title', '')}」。"
                    "推荐的新手闭环操作顺序为：① 点击顶部「扫码邀请真人」让采集员手机进入 `/worker`，并在地图选点或通过 CrowdBot 大白话直接下发实景任务（可同步调用 `check_available_workers` 预检可用工人）；"
                    "② 点击「一键派单」或手动指派任务，复杂区域还可使用任务分解与任务包功能；③ 在地图实时追踪轨迹与提交；④ 切到「人工审核与结单」结合 VLM 视觉预审逐份审核并发放奖励。"
                )
            elif ws == "RESEARCH":
                nav_ans = (
                    f"你当前位于 **科研实验平台（`/research`）** 的「{shot.get('title', '')}」。"
                    "推荐科研实验流程：① 在顶部工具栏选择 6 套预设场景（如 `HETERO_COLLAB`）或导入 GeoLife/Foursquare/Taxi 真实轨迹并固定 Seed；"
                    "② 选择 15 种算法之一（含 8 项已核验 `@PaperReference` 论文算法如 `STCorrelatedMTA`、`CompactDAG`、`CCS_TA`、`iCrowd`，及 2 项非论文 SPI 扩展 `HeteroCollab`、`StackelbergIncentive`）执行派单与仿真推进，可开启 Geo-DP 调节 ε；"
                    "③ 在下方标签页运行多种子横评或参数扫描，一键导出 LaTeX 表格、核验 BibTeX 与高清 SVG 图表，或使用 `PaperReproRunner` 一键复现全套论文实验。"
                )
            else:
                nav_ans = (
                    f"你当前位于 **手机工人采集端（`/worker`）** 的「{shot.get('title', '')}」。"
                    "采集员标准流程：① 完成首次昵称/技能/位置注册上线，并按需开启 GPS 或传感器采集面板；② 在「我的任务」查看已指派单或在「任务大厅」自主抢单；"
                    "③ 到达现场点击提交按钮拍照填表上传（断网时自动存入离线草稿箱）；④ 在「消息」实时接收审图结果与奖励通知。"
                )
            vlm_ui_train.append(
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
                        vlm_ui_val.append(rec_rb)
                    else:
                        vlm_ui_train.append(rec_rb)

                rec_crop = _make_vlm_sft_record(
                    rec_id=_stable_id("vlm_crop", f"{sid}_{rid}"),
                    category="ui_crop_zoom",
                    language="zh",
                    image_rel=crop_rel,
                    user_prompt=crop_prompts[reg_idx % len(crop_prompts)],
                    assistant_reply=cr_ans,
                    meta={"shot_id": sid, "region_id": rid, "workspace": shot.get("workspace")},
                )
                vlm_ui_train.append(rec_crop)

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
            vlm_ui_train.append(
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
                vlm_ui_train.append(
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

    # 4. Generate strict-JSON field-photo pre-review SFT (~60 train + ~6 val)
    prereview_train, prereview_val = build_field_photo_prereview_sft(images_out, seed=seed)

    # 5. Generate plain-language NL task dispatch & worker check SFT (~120 train + ~12 val) + 10-item bench
    nl_train, nl_val, nl_bench = build_nl_dispatch_sft_and_bench(seed=seed)

    # 6. Generate 15-algorithm / CCS_TA / iCrowd / PaperReproRunner / 12-tool v2 text SFT & RAG docs
    v2_text_sft, v2_rag_docs = build_v2_knowledge_sft_and_rag()

    # 7. Merge existing pure-text CrowdOS SFT + v2 text + NL dispatch + multimodal UI + pre-review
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

    vlm_train = list(vlm_ui_train) + list(prereview_train)
    vlm_val = list(vlm_ui_val) + list(prereview_val)

    # Upsample multimodal UI samples x2 gently so vision supervision stays well balanced (~30-35%)
    unified_train = (
        list(text_train_norm)
        + list(v2_text_sft)
        + list(nl_train)
        + list(vlm_ui_train)
        + list(vlm_ui_train)
        + list(prereview_train)
    )
    rng.shuffle(unified_train)

    unified_val = list(text_val_norm) + list(nl_val) + list(vlm_val)
    rng.shuffle(unified_val)

    # 8. Build upgraded RAG corpus (existing base corpus + UI guide docs + v2 knowledge docs)
    ui_rag_docs = build_ui_rag_docs(manifest)
    base_rag_docs = _read_jsonl(base_rag_corpus_path)
    seen_doc_ids: Set[str] = set()
    unified_rag_docs: List[Dict[str, Any]] = []
    for doc in list(base_rag_docs) + list(ui_rag_docs) + list(v2_rag_docs):
        did = str(doc.get("doc_id") or "")
        if did and did in seen_doc_ids:
            continue
        if did:
            seen_doc_ids.add(did)
        unified_rag_docs.append(doc)

    # 9. Strict zero-leakage assertions (0 bench image leaks AND 0 NL-bench prompt leaks)
    train_images: Set[str] = set()
    for row in unified_train:
        for img_rel in row.get("images") or []:
            train_images.add(str(img_rel))
    bench_image_leaks = 0
    for b_item in vlm_bench:
        if not b_item["id"].startswith("vlm_bench_antihalluc_fakebtn_") and b_item["image"] in train_images:
            bench_image_leaks += 1
    if bench_image_leaks > 0:
        raise RuntimeError(f"Detected {bench_image_leaks} held-out bench image leaks in training set!")

    nl_bench_keys = {_normalize_prompt_key(it["prompt"]) for it in nl_bench}
    nl_bench_prompt_leaks = 0
    for row in list(unified_train) + list(unified_val):
        for msg in row.get("messages") or []:
            if msg.get("role") == "user" and _normalize_prompt_key(str(msg.get("content") or "")) in nl_bench_keys:
                nl_bench_prompt_leaks += 1
    if nl_bench_prompt_leaks > 0:
        raise RuntimeError(f"Detected {nl_bench_prompt_leaks} held-out NL dispatch prompt leaks!")

    _write_jsonl(output_dir / "vlm_train.jsonl", vlm_train)
    _write_jsonl(output_dir / "vlm_val.jsonl", vlm_val)
    _write_jsonl(output_dir / "nl_dispatch_train.jsonl", nl_train)
    _write_jsonl(output_dir / "nl_dispatch_val.jsonl", nl_val)
    _write_jsonl(output_dir / "nl_dispatch_bench.jsonl", nl_bench)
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
        "vlm_ui_train_unique": len(vlm_ui_train),
        "vlm_ui_val_unique": len(vlm_ui_val),
        "prereview_train_count": len(prereview_train),
        "prereview_val_count": len(prereview_val),
        "nl_dispatch_train_count": len(nl_train),
        "nl_dispatch_val_count": len(nl_val),
        "nl_dispatch_bench_total": len(nl_bench),
        "nl_bench_prompt_leaks": nl_bench_prompt_leaks,
        "v2_knowledge_sft_count": len(v2_text_sft),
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
        "v2_rag_docs_added": len(v2_rag_docs),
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
        description="Build multimodal CrowdOS-VLM v2 SFT, held-out benchmarks, and UI/v2 RAG corpus.",
    )
    parser.add_argument("--atlas-dir", required=True, help="Directory with ui_atlas_manifest.json and screenshots/.")
    parser.add_argument("--output-dir", required=True, help="Output directory for generated dataset & derived images.")
    parser.add_argument("--text-train", default="", help="Optional existing text train.jsonl to merge.")
    parser.add_argument("--text-val", default="", help="Optional existing text val.jsonl to merge.")
    parser.add_argument("--base-rag-corpus", default="", help="Optional existing rag_corpus.jsonl to extend with UI/v2 guides.")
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
