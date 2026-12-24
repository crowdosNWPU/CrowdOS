# CrowdOS-SLM: Domain-Specialized Small Language Model & MCS Literature Hybrid RAG

**English** | [简体中文](#简体中文指南)

`crowdos-slm/` is an independent Python 3.10 module for **CrowdOS 2.0** (zero intrusion into the 8-module Java 8 Maven reactor) that pairs:

1. **Deterministic CrowdOS 2.0 Codebase Distillation** — dynamically parses real CrowdOS 2.0 Java/Markdown sources (all 13 built-in & SPI algorithms, 6 verified NWPU `@PaperReference` annotations, 11 MCP tools, 11 Web Agent tools, CLI subcommands, OpenAPI 3.0.3 REST routes, Spring Boot properties, and Java 8 SPI contracts) into 900+ bilingual (CN/EN) ChatML SFT examples + structured RAG chunks.
2. **Verified MCS Academic Literature Corpus (Zero Fabrication)** — seeds the 6 NWPU `@PaperReference` papers, NWPU CrowdOS platform reference, and foundational MCS classics (Yang et al., ACM MobiCom 2012; Andrés et al., ACM CCS 2013), enriched via the official arXiv Atom API (`export.arxiv.org`, polite rate limiting, optional OpenAlex).
3. **Hybrid Dense (`BAAI/bge-m3`) + Bilingual BM25 RAG** — weighted Reciprocal Rank Fusion (RRF) across `crowdos_docs`, `crowdos_code`, and `mcs_papers` with strict citation provenance.
4. **Model-Agnostic Single-GPU 4-bit NF4 QLoRA Fine-Tuning** — defaults to `Qwen/Qwen2.5-7B-Instruct` (~10–12 GiB VRAM on a single 24 GiB RTX 3090 with CUDA 12.1/12.2), with assistant-only loss masking and deterministic decontamination against the held-out 60-item `CrowdOS-Bench`.
5. **OpenAI-Compatible RAG Proxy (`FastAPI`)** — drops straight into **CrowdOS Web Console Tab 4 (AI Assistant)** and **`crowdos-cli agent`**.

---

## Architecture

```text
crowdos-slm/
├── README.md
├── requirements.txt                  # Python 3.10, PyTorch cu121, transformers 4.46, peft, bnb, bge-m3 (no xgrammar)
├── configs/
│   ├── qlora_qwen25_7b.yaml          # Model-agnostic 4-bit NF4 QLoRA config (default: Qwen/Qwen2.5-7B-Instruct)
│   └── rag_bge_m3.yaml               # Hybrid bge-m3 + bilingual BM25 RRF config
├── crowdos_slm/
│   ├── __init__.py
│   ├── data/
│   │   ├── distill_crowdos_qa.py     # Real CrowdOS 2.0 repo parser -> SFT QA + docs/code RAG JSONL
│   │   ├── collect_mcs_papers.py     # Verified seeds + official arXiv API (+ optional OpenAlex) MCS collector
│   │   └── build_sft_dataset.py      # Grounded paper QA + CrowdOS-Bench decontamination + train/val/RAG merge
│   ├── rag/
│   │   ├── hybrid_index.py           # Bilingual tokenizer + bge-m3 embeddings + BM25 index builder
│   │   └── retriever.py              # Weighted RRF HybridRetriever + anti-hallucination grounded prompt builder
│   ├── serve/
│   │   └── rag_openai_proxy.py       # OpenAI-compatible FastAPI proxy (/v1/chat/completions, /v1/models, /v1/retrieve, /health)
│   ├── train/
│   │   └── train_qlora.py            # Single-GPU 4-bit NF4 QLoRA trainer with assistant-only loss masking
│   └── bench/
│       ├── crowdos_bench.py          # Strictly held-out 60-item 5-category CrowdOS-Bench + deterministic grader
│       └── evaluate_models.py        # Head-to-head Base vs Base+RAG vs SFT vs SFT+RAG evaluator (JSON/MD/LaTeX)
├── reports/                          # Lightweight sanitized evaluation reports (no model weights or private paths)
└── tests/
    └── test_crowdos_slm.py           # Fast CPU-runnable unittest suite
```

---

## Model-Agnostic Design: Why `Qwen/Qwen2.5-7B-Instruct` Is the Default

- **Single RTX 3090 + CUDA 12.1 / 12.2 Compatibility**: `Qwen/Qwen2.5-7B-Instruct` runs natively on `PyTorch 2.5.1+cu121`, `transformers 4.46.x`, `peft 0.14.x`, and `bitsandbytes 0.45.x` (NVIDIA Driver <= 535.x / CUDA <= 12.2), requiring only **~10–12 GiB VRAM** for 4-bit NF4 QLoRA fine-tuning and single-GPU inference.
- **Why Not `Qwen4-35B-A3B` by Default**: `Qwen4-35B-A3B` (`qwen4_moe`, 256 experts, 56.8B total parameters / ~106 GiB BF16) requires `transformers >= 5.x`, newer CUDA/vLLM stacks, and multi-GPU VRAM unavailable on a single 24 GiB RTX 3090 under CUDA 12.1/12.2.
- **Fully Model-Agnostic**: Pass any compatible local directory or Hugging Face ID via `--model-path` (training), `--base-model` (evaluation/serving), or `--embedding-model` (RAG indexing) — e.g., `Qwen/Qwen2.5-3B-Instruct`, `Qwen/Qwen2.5-14B-Instruct`, or newer compatible models on upgraded drivers.

---

## Installation

```bash
cd crowdos-slm
# Install PyTorch cu121 matching your CUDA 12.1/12.2 driver if not already installed:
# pip install torch==2.5.1 --index-url https://download.pytorch.org/whl/cu121
pip install -r requirements.txt
```

> **Compatibility note**: Keep `numpy<2.0` and do **not** install `xgrammar` when running with `numpy 1.26.x`.

---

## Quickstart End-to-End Pipeline

All commands assume your current working directory is `crowdos-slm/` and use generic relative workspace paths (`./work`, `./outputs`). Replace `Qwen/Qwen2.5-7B-Instruct` and `BAAI/bge-m3` with local cached directories if running offline.

### 1. Distill CrowdOS 2.0 Codebase into Bilingual SFT QA & RAG Chunks

```bash
python -m crowdos_slm.data.distill_crowdos_qa \
    --repo-root .. \
    --out-dir ./work/distill
```

### 2. Collect Verified MCS Academic Papers (Seeds + Official arXiv API)

```bash
# Live official arXiv Atom API (polite 1.5s delay; add --use-openalex optionally)
python -m crowdos_slm.data.collect_mcs_papers \
    --repo-root .. \
    --out-dir ./work/papers \
    --max-per-query 25

# Or deterministic offline mode (6 @PaperReference + CrowdOS + Yang 2012 + Andres 2013 only)
python -m crowdos_slm.data.collect_mcs_papers \
    --repo-root .. \
    --out-dir ./work/papers \
    --offline-seed-only
```

### 3. Export `CrowdOS-Bench` & Build Decontaminated SFT + Unified RAG Corpus

```bash
python -m crowdos_slm.bench.crowdos_bench --export ./work/crowdos_bench.jsonl

python -m crowdos_slm.data.build_sft_dataset \
    --crowdos-sft ./work/distill/crowdos_qa_sft.jsonl \
    --mcs-papers ./work/papers/mcs_papers.jsonl \
    --crowdos-rag ./work/distill/crowdos_docs_rag.jsonl \
    --mcs-rag ./work/papers/mcs_papers_rag.jsonl \
    --bench-file ./work/crowdos_bench.jsonl \
    --out-dir ./work/sft \
    --seed 42
```

### 4. Build Hybrid Dense (`bge-m3`) + Bilingual BM25 RAG Index

```bash
python -m crowdos_slm.rag.hybrid_index \
    --corpus ./work/sft/rag_corpus.jsonl \
    --out-dir ./work/rag_index \
    --embedding-model BAAI/bge-m3 \
    --device auto \
    --batch-size 32
```

### 5. Fine-Tune with Single-GPU 4-bit NF4 QLoRA

```bash
python -m crowdos_slm.train.train_qlora \
    --config ./configs/qlora_qwen25_7b.yaml \
    --model-path Qwen/Qwen2.5-7B-Instruct \
    --train-file ./work/sft/train.jsonl \
    --val-file ./work/sft/val.jsonl \
    --output-dir ./outputs/crowdos-slm-qwen25-7b-qlora \
    --seed 42
```

### 6. Evaluate on `CrowdOS-Bench` (Base vs Base+RAG vs SFT vs SFT+RAG)

```bash
python -m crowdos_slm.bench.evaluate_models \
    --base-model Qwen/Qwen2.5-7B-Instruct \
    --adapter-dir ./outputs/crowdos-slm-qwen25-7b-qlora \
    --index-dir ./work/rag_index \
    --embedding-model BAAI/bge-m3 \
    --out-dir ./reports \
    --modes base,base_rag,sft,sft_rag \
    --load-in-4bit \
    --seed 42
```

### 7. Launch OpenAI-Compatible RAG Proxy & Connect to CrowdOS 2.0

```bash
python -m crowdos_slm.serve.rag_openai_proxy \
    --index-dir ./work/rag_index \
    --base-model Qwen/Qwen2.5-7B-Instruct \
    --adapter-dir ./outputs/crowdos-slm-qwen25-7b-qlora \
    --embedding-model BAAI/bge-m3 \
    --host 127.0.0.1 \
    --port 8000 \
    --load-in-4bit
```

#### Connect to CrowdOS Web Console (Tab 4 · AI Assistant)

1. Start `crowdos-server` (`http://127.0.0.1:8080/`).
2. Open **Tab 4 (AI Assistant)** → open the session-level LLM drawer and configure:
   - **Base URL**: `http://127.0.0.1:8000/v1`
   - **Model**: `crowdos-slm-qwen2.5-7b`
   - **API Key**: `local-crowdos-slm` (any non-empty token; held in session memory only, never persisted to disk)
3. Ask CrowdOS architecture, algorithm citation, live map control, or MCS literature questions directly with automatic RAG evidence grounding!

#### Connect to `crowdos-cli agent`

```bash
export CROWDOS_LLM_BASE_URL="http://127.0.0.1:8000/v1"
export CROWDOS_LLM_MODEL="crowdos-slm-qwen2.5-7b"
export CROWDOS_LLM_API_KEY="local-crowdos-slm"

java -jar ../crowdos-cli/target/crowdos-cli-1.0.4.jar agent \
    --prompt "Recommend an algorithm for ROBUST_STRESS and check whether HeteroCollab has an IEEE TMC paper."
```

### 8. Run CPU Unit Tests

```bash
python -m unittest discover -s tests -v
```

---

## Measured Benchmark Results (Single RTX 3090 · `Qwen2.5-7B-Instruct` + `bge-m3`)

- **4-bit NF4 QLoRA Fine-Tuning** ([`reports/training_summary.json`](reports/training_summary.json)): `935` train / `81` val decontaminated bilingual samples (`0` benchmark leaks), `3` epochs (`174` steps, effective batch `16`, LoRA `r=16, alpha=32` on 7 attention/MLP projections, assistant-only loss masking), peak VRAM **`13.61 GiB`**, train loss `2.2556 → 0.7975`, final eval loss **`0.6352`** (perplexity **`1.8874`**), runtime `35.2 min`.
- **Hybrid `bge-m3` (1024-dim) + BM25 RAG**: `260` unified docs (`160` docs, `37` code, `63` verified MCS papers incl. `18` NWPU team papers), **`92.76%` evidence Recall@5** on held-out 60-item `CrowdOS-Bench` (`100.0%` on `framework_usage`).
- **4-Way Head-to-Head `CrowdOS-Bench` (60 items, greedy decoding, `seed=42`)** ([`reports/crowdos_bench_report.md`](reports/crowdos_bench_report.md), [`reports/crowdos_bench_report.tex`](reports/crowdos_bench_report.tex)):

| Mode | Framework | Algo & Cite | Tool Calling | SPI & Kernel | MCS Lit. | Anti-Halluc. | Tool-JSON Valid | Pass Rate | **Overall** | Avg Latency |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **Base** | 24.1% | 33.0% | 12.7% | 42.6% | 83.3% | 25.0% (1/4) | 83.3% (10/12) | 25.0% (15/60) | **38.5%** | 13.46 s |
| **Base+RAG** | 93.9% | 79.9% | 64.2% | 79.9% | **94.2%** | 50.0% (2/4) | 75.0% (9/12) | 83.3% (50/60) | **82.9%** | 14.21 s |
| **SFT** | 75.5% | 75.5% | 85.3% | 66.8% | 73.3% | 25.0% (1/4) | **100.0% (12/12)** | 61.7% (37/60) | **75.6%** | 12.86 s |
| **SFT+RAG** | **98.6%** | **91.3%** | **97.5%** | **92.7%** | 79.6% | **100.0% (4/4)** | **100.0% (12/12)** | **91.7% (55/60)** | **92.1%** | **12.65 s** |

---

## Multimodal Extension: `CrowdOS-VLM` (Screenshot UI Guide & OpenAI Vision Proxy)

`crowdos-slm/` now also supports **multimodal visual-language understanding (`CrowdOS-VLM`)** built on **`Qwen/Qwen2-VL-7B-Instruct`**, enabling users in CrowdOS Web Console's **CrowdBot** drawer to **paste (`Ctrl+V`), upload, or capture live page screenshots** (full pages, cropped panels, or red-boxed controls) and receive accurate region-by-region explanations — while simultaneously serving OpenAI Vision requests for v1.4.0 field-photo pre-review.

### Key Components
- **`crowdos_slm/data/build_vlm_dataset.py`**: Turns a real CrowdOS UI screenshot atlas + DOM bounding boxes into multi-granularity visual QA (`ui_full_page`, `ui_redbox_focus`, `ui_crop_zoom`, `ui_workflow_guide`, `ui_anti_hallucination`), merges with existing pure-text SFT (`1,261` unified train / `107` val), exports a zero-leakage `22`-item held-out `CrowdOS-VLM-Bench`, and appends `26` structured UI guide docs to the `bge-m3` Hybrid RAG index (`286` docs total).
- **`crowdos_slm/train/train_vlm_qlora.py` + `configs/qlora_qwen2_vl_7b.yaml`**: Unified mixed text + image 4-bit NF4 QLoRA trainer with exact assistant-only `-100` loss masking (masking all prompt & `<|image_pad|>` vision tokens).
  > **Critical Quantization Guardrail (`llm_int8_skip_modules=["visual", "lm_head"]`)**: Keeping `Qwen2-VL`'s ViT visual encoder in BF16 while quantizing the 7B LLM backbone to 4-bit NF4 is essential — quantizing `visual` to 4-bit destroys spatial OCR features (verified `38.6%` → `90.1%` jump on held-out `CrowdOS-VLM-Bench`).
- **`crowdos_slm/serve/rag_openai_proxy.py` (`LocalPeftVlmGenerator`)**: Auto-detects `qwen2_vl`, decodes OpenAI `image_url` base64 attachments safely, preserves multimodal arrays through `bge-m3` RAG grounding, exposes `"multimodal": true` on `/health`, and auto-bypasses RAG prompt override when callers request strict JSON output.

### Measured `CrowdOS-VLM` Results (Single RTX 3090 · `Qwen2-VL-7B-Instruct` + `bge-m3`)

- **Unified Multimodal QLoRA** ([`reports/vlm_training_summary.json`](reports/vlm_training_summary.json)): `1,261` train (`326` image-text + `935` pure-text) / `107` val, `2` epochs (`156` steps, `max_pixels=784000`, BF16 ViT + 4-bit NF4 LLM, LoRA `r=16, alpha=32`), peak VRAM **`16.08 GiB`**, final eval loss **`0.5945`** (perplexity **`1.8121`**).
- **4-Way Held-Out `CrowdOS-VLM-Bench` (22 unseen screenshots / red-box crops / anti-hallucination probes, `seed=42`)** ([`reports/crowdos_vlm_bench_report.md`](reports/crowdos_vlm_bench_report.md)):

| Mode | Mean Score | Pass Rate | Anti-Hallucination | Unseen Full-Page | Unseen Red-Box | Unseen Crop | Avg Latency |
|---|---:|---:|---:|---:|---:|---:|---:|
| **`base`** | **51.5%** | 18.2% (4/22) | 25.0% (1/4) | 58.3% | 38.9% | 50.0% | 14.16 s |
| **`base_rag`** | **66.7%** | 40.9% (9/22) | 50.0% (2/4) | 66.7% | 55.6% | **100.0%** | 17.24 s |
| **`sft`** | **85.6%** | 72.7% (16/22) | **100.0% (4/4)** | **83.3%** | 72.2% | **100.0%** | 14.61 s |
| **`sft_rag` (`CrowdOS-VLM`)** | **90.1%** | **77.3% (17/22)** | **100.0% (4/4)** | **83.3%** | **83.3%** | **100.0%** | 19.47 s |

- **60-Item Pure-Text `CrowdOS-Bench` Retention (`sft_rag`)**: Mean **`83.8%`**, Pass **`81.7%` (49/60)**, Tool-JSON Valid **`100.0%` (12/12)**, Anti-Hallucination `75.0%` (3/4) — confirming strong retention of pure-text CrowdOS & MCS academic capability alongside multimodal UI comprehension.

### Quickstart: Launch Multimodal `CrowdOS-VLM` Proxy

```bash
python -m crowdos_slm.serve.rag_openai_proxy \
    --index-dir ./work_vlm/rag_index \
    --base-model Qwen/Qwen2-VL-7B-Instruct \
    --adapter-dir ./work_vlm/adapter_qwen2_vl_7b \
    --embedding-model BAAI/bge-m3 \
    --model-name crowdos-vlm-qwen2-vl-7b \
    --vision-mode qwen2_vl \
    --load-in-4bit \
    --fast-qa-mode \
    --host 127.0.0.1 \
    --port 8000
```

Then open CrowdOS Web Console → click the floating **CrowdBot** drawer → paste (`Ctrl+V`), upload (`🖼️`), or capture (`📸`) any CrowdOS screenshot and ask what each panel or highlighted button does!

---

## Academic Integrity & Security Guardrails

- **Zero Fabricated Citations**: Only the **6 verified NWPU `@PaperReference` algorithms** (`STCorrelatedMTA`, `CompactDAG`, `OnlineMultiSkill`, `RobustTA`, `TaskMe`, `PrivacyTruthfulAuction`) carry `@PaperReference` paper metadata. Built-in baselines (`DefaultAlgo`, `PTMost`, `T_Most`, `T_Random`, `GGA_I`) and Milestone 5 SPI extensions (`HeteroCollab`, `StackelbergIncentive`) intentionally carry **no** `@PaperReference`.
- **Zero Secrets or Heavy Artifacts in Git**: Model weights (`*.safetensors`, `*.gguf`), local caches, and `work/`/`outputs/`/`checkpoints/` are gitignored. Never hardcode private host IPs, usernames, or internal cluster paths.

---

<a id="简体中文指南"></a>

## 简体中文指南

`crowdos-slm/` 是 **CrowdOS 2.0** 的独立 Python 3.10 领域专属小模型与群智感知学术 RAG 模块（对 Java 8 八模块主干零侵入）：

1. **CrowdOS 2.0 全仓源码确定性蒸馏**（`distill_crowdos_qa.py`）：实时解析仓库源码（13 项算法含 6 项已核验 `@PaperReference` 与 2 项 M5 非论文 SPI 扩展、11 个 MCP 工具、11 个 Web Agent 实时工具、CLI 子命令、OpenAPI 3.0.3 REST 接口、Spring Boot 属性及 Java 8 SPI 守则），产出 900+ 中英双语 ChatML SFT 样本（含显式反引用幻觉样本）与文档/代码 RAG 知识切片。
2. **真实可核验 MCS 顶刊论文语料抓取**（`collect_mcs_papers.py`）：内置 6 篇西工大 `@PaperReference` 论文、CrowdOS 平台参考及 2 篇经典基石论文（Yang et al. ACM MobiCom 2012；Andrés et al. ACM CCS 2013），并通过官方 arXiv Atom API（`export.arxiv.org`，1.5 秒礼貌限速，可选 OpenAlex）抓取西工大於志文/郭斌/王亮/陈超/刘琰团队与全球群智感知核心论文，严禁编造任何文献。
3. **严格去污染 SFT 构建与统一 RAG 建库**（`build_sft_dataset.py`、`hybrid_index.py`、`retriever.py`）：对留出评测集 `CrowdOS-Bench`（60 题 5 维度）执行精确匹配与双语 Token Jaccard（> 0.65）去污染清洗，构建 `BAAI/bge-m3` 稠密向量 + 双语 BM25 的 RRF 混合检索库。
4. **单卡 RTX 3090 4-bit NF4 QLoRA 微调与三路实测**（`train_qlora.py`、`evaluate_models.py`）：默认选用与 `CUDA 12.1/12.2` + `transformers 4.46` 原生兼容的 `Qwen/Qwen2.5-7B-Instruct`（同时保持模型无关，可通过 `--model-path` 无缝切换任意兼容基座模型），完成 **Base vs Base+RAG vs SFT vs SFT+RAG** 评测并导出 JSON/Markdown/LaTeX 报告。
5. **无缝接入 CrowdOS 实时控制台与 CLI**（`rag_openai_proxy.py`）：暴露标准 OpenAI 兼容接口（`/v1/chat/completions`、`/v1/models`、`/v1/retrieve`、`/health`），在 CrowdOS Web 控制台 **CrowdBot 抽屉** 中填写 `baseUrl = http://127.0.0.1:8000/v1`、`model = crowdos-vlm-qwen2-vl-7b`（或纯文本 `crowdos-slm-qwen2.5-7b`）即可即插即用。
6. **多模态视觉升级（`CrowdOS-VLM`）**：基于 `Qwen2-VL-7B-Instruct`（关键守则：`llm_int8_skip_modules=["visual", "lm_head"]` 保持视觉编码器 BF16 无损）进行图文+纯文本联合 4-bit QLoRA 微调与 `286` 篇 `bge-m3` UI 混合 RAG 增强，支持 CrowdBot 抽屉 **Ctrl+V 粘贴截图 / 上传图片 / 一键截当前页** 问答；在 22 题留出 `CrowdOS-VLM-Bench` 上均分由原版 **`51.5%`** 跃升至 **`90.1%`**（视觉防幻觉 **100.0%**、未见红框定位 **83.3%**、局部裁图 **100.0%**），同时在 60 题纯文本 `CrowdOS-Bench` 保持 **`83.8%`** 均分与 **`100.0%`** 工具 JSON 合法率。
