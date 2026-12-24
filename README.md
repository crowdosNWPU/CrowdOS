[![License](https://img.shields.io/github/license/crowdosNWPU/CrowdOS)](https://www.apache.org/licenses/LICENSE-2.0)
[![Build](https://img.shields.io/github/actions/workflow/status/crowdosNWPU/CrowdOS/maven.yml?branch=main)](https://github.com/crowdosNWPU/CrowdOS/actions)
[![Issues](https://img.shields.io/github/issues/crowdosNWPU/CrowdOS)](https://github.com/crowdosNWPU/CrowdOS/issues)
[![Forks](https://img.shields.io/github/forks/crowdosNWPU/CrowdOS?style=social)](https://github.com/crowdosNWPU/CrowdOS/network/members)
[![Stars](https://img.shields.io/github/stars/crowdosNWPU/CrowdOS?style=social)](https://github.com/crowdosNWPU/CrowdOS/stargazers)

**English** | [简体中文](README_zh.md)

<p align="center">
  <img src="https://raw.githubusercontent.com/crowdosNWPU/CrowdOS/main/src/site/resources/images/CrowdOSlogo.png" alt="CrowdOS Logo" width="420" />
</p>

# CrowdOS 2.0

**CrowdOS** is a ubiquitous operating system for [Crowdsourcing](https://en.wikipedia.org/wiki/Crowdsourcing) and [Mobile Crowdsensing (MCS)](https://en.wikipedia.org/wiki/Crowdsensing) developed by the **CrowdOS Group at Northwestern Polytechnical University (NWPU)** and hosted under the **OpenAtom Foundation**.

Built on a unified pure **Java 8 (JDK 1.8) + Maven + Spring Boot 2.3.3.RELEASE + Zero-Build Native Web UI** stack, **CrowdOS 2.0 (Milestones 1–8)** unifies a pluggable crowdsensing kernel, **13 built-in and Java SPI algorithms** (including **6 verified NWPU top-venue research algorithms**), TRO truth discovery & multi-backend persistence (Memory / atomic JSON / embedded H2), a real-world dataset & publication-export research suite, Human-UAV-Vehicle (HMT) heterogeneous scheduling with Geo-Indistinguishability (Geo-DP) and game-theoretic incentives, campus field multimodal HTTPS/QR deployment, a full-stack **11-tool live AI Agent + MCP bridge**, and the standalone Python 3.10 **[`crowdos-slm/`](crowdos-slm/README.md)** domain small language model & verified MCS literature Hybrid RAG module.

---

## Navigation

- [Quick Start](#quick-start)
- [8-Module Architecture](#8-module-architecture)
- [13 Built-in & SPI Algorithms](#13-built-in--spi-algorithms)
- [Research & Publication Suite (M4)](#research--publication-suite-m4)
- [Heterogeneous HMT, Geo-DP & Game Incentives (M5)](#heterogeneous-hmt-geo-dp--game-incentives-m5)
- [Campus Field Multimodal Deployment (M6)](#campus-field-multimodal-deployment-m6)
- [Full-Stack Live AI Agent, 11-Tool MCP Bridge & Local Release (M7)](#full-stack-live-ai-agent-11-tool-mcp-bridge--local-release-m7)
- [CrowdOS-SLM Domain Model & Verified MCS Hybrid RAG (M8)](#crowdos-slm-domain-model--verified-mcs-hybrid-rag-m8)
- [Kernel Design & Spring Boot Integration](#kernel-design--spring-boot-integration)
- [Academic Citations](#academic-citations)
- [Documentation, Community & License](#documentation-community--license)

---

## Quick Start

### Prerequisites

- **JDK 8+** (full JDK recommended, including `keytool` for 1-click campus HTTPS)
- **Maven 3.6+** (tested with Maven 3.9.9)
- Zero external database, Redis, or Node.js installation required

### 1. Build & Launch the Runnable Live Platform

```bash
# Build and test all modules
mvn -B clean package

# Option A: Launch live HTTP server directly
java -jar crowdos-server/target/crowdos-server-1.0.4.jar

# Option B: Use cross-platform helper scripts or Docker
#   Windows:     crowdos-server\bin\start-server.cmd
#   Linux/macOS: ./crowdos-server/bin/start-server.sh
#   Docker:      docker compose up -d
```

Once started (~2 seconds), open:

- **Admin Control Dashboard**: `http://localhost:8080/` — 4-step guided onboarding, 13-algorithm hot switching, 2D spatial canvas & optional Leaflet/OSM campus map, HMT battery/Geo-DP/trajectory/heatmap layers, TRO quality feedback, 3-mode Research Lab, and 11-tool Web AI Agent.
- **Mobile / Browser Worker H5 Client**: `http://localhost:8080/worker` — live SSE task inbox, node type & battery management, compressed rear-camera photo upload, continuous GPS trajectory reporting, ambient dB sampling, and Geo-DP preview.
- **OpenAPI 3.0.3 Specification**: `http://localhost:8080/api/v1/openapi.json`
- **Live SSE Event Stream**: `http://localhost:8080/api/v1/events/stream`

### 2. Launch Campus Field Mode (1-Click Local HTTPS + Embedded H2 + Passcode)

Mobile browsers require **HTTPS (Secure Context)** outside `localhost` to unlock real GPS and camera APIs. CrowdOS ships 1-click JDK `keytool` scripts that automatically mint a LAN-IP SAN self-signed PKCS12 certificate:

```bash
# Windows
crowdos-server\bin\start-server-https.cmd --port 8443 --storage H2 --passcode NWPU2026

# Linux / macOS
./crowdos-server/bin/start-server-https.sh --port 8443 --storage H2 --passcode NWPU2026
```

Then open `https://<LAN_IP>:8443/`, click **`QR Join`** to display the offline ISO/IEC 18004 SVG QR code, and onboard smartphones over Wi-Fi or a mobile hotspot. See [docs/FIELD_DEPLOY_GUIDE.md](docs/FIELD_DEPLOY_GUIDE.md).

### 3. CLI, Live Server Bridge & Stdio MCP Server

```bash
# Inspect all 13 algorithms and verified @PaperReference citations
./crowdos-cli/bin/crowdos algo list --papers --format md

# Import a built-in anonymized real dataset sample (GeoLife or Foursquare)
./crowdos-cli/bin/crowdos sim import --sample --format geolife --out geolife.json

# Run a multi-seed benchmark and export a LaTeX booktabs table
./crowdos-cli/bin/crowdos sim benchmark --algos all --dataset geolife_sample --seeds 5 --format latex --out table.tex

# Run a Geo-DP epsilon sensitivity sweep and export an Okabe-Ito error-bar SVG
./crowdos-cli/bin/crowdos sim sweep --param PRIVACY_EPSILON --values 0.2,0.5,1.0,2.0 --algos T_Most,PrivacyTruthfulAuction,HeteroCollab --seeds 3 --format svg --out sweep.svg

# Inspect and steer a running crowdos-server instance from CLI
./crowdos-cli/bin/crowdos live status
./crowdos-cli/bin/crowdos live snapshot
./crowdos-cli/bin/crowdos live action --action load_preset --params '{"preset":"HETERO_COLLAB"}'

# Start the 11-tool Stdio JSON-RPC 2.0 MCP Server (for Antigravity / Claude Code / Cursor)
java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar mcp
```

### 4. Maven Dependency (Embed `crowdos-kernel` or `crowdos-spring-boot-starter`)

`crowdos-kernel` is published on Maven Central:

```xml
<dependencies>
    <dependency>
        <groupId>cn.crowdos</groupId>
        <artifactId>crowdos-kernel</artifactId>
        <version>1.0.4</version>
    </dependency>
</dependencies>
```

When building from this reactor, add `crowdos-spring-boot-starter` for zero-config Spring Boot 2.x auto-wiring of `CrowdKernel`, `KernelEventBus`, optional `ALGO` REST endpoints, `DataService` repositories (`MEMORY` / `JSON` / `H2`), and `CrowdOSPluginSupport`.

---

## 8-Module Architecture

The Maven reactor (`pom.xml` parent + 7 Java 8 child modules = **8 Maven reactor modules**), paired with `crowdos-plugin/` and `scripts/`, provides an end-to-end crowdsensing platform:

![CrowdOS Framework](https://raw.githubusercontent.com/crowdosNWPU/CrowdOS/main/src/site/resources/images/FrameWork.png)

| Module / Directory | Artifact ID | Role & Key Capabilities |
|---|---|---|
| `pom.xml` | `cn.crowdos:CrowdOS` | Multi-module Maven reactor parent (Java 8, Spring Boot `2.3.3.RELEASE`, JUnit 5) |
| `kernel/` | `crowdos-kernel` | Core `CrowdKernel`, constraint/condition double dispatch, `@ability` reflection, `AlgoFactoryProvider` SPI, `@PaperReference`, `NodeType` / `NodeCapabilityCondition` / `HeterogeneousNodeConstraint`, `PrivacyLocationConstraint` (Geo-DP), `KernelEventBus`, 5 built-in algorithms |
| `DataService/` | `crowdos-dataservice` | `Task`/`Participant`/`Submission` repositories (In-Memory & atomic JSON), TRO quality evaluators (`majority`, `truth-discovery`, `outlier-mean`), `QualityFeedbackService` credibility closed loop, `SensorPipelineService` |
| `ALGO/` | `crowdos-aaas` | 6 verified NWPU `@PaperReference` SPI algorithms + 2 M5 SPI extensions (`HeteroCollab`, `StackelbergIncentive`), `AlgorithmCatalog`, `StackelbergIncentiveMechanism`, `IncentiveEvaluator` (IR/IC audit), AaaS REST (`/api/v1/algorithms`, `/api/v1/assign`, `/api/v1/auction/settle`, `/api/v1/auction/stackelberg`) |
| `SimulationSystem/` | `crowdos-simsys` | 6 seeded synthetic presets (`CAMPUS_MCS`..`HETERO_COLLAB`), GeoLife/Foursquare/Taxi real dataset adapters + built-in samples, discrete-time & HMT/Geo-DP/incentive `SimulationEngine`, `MultiSeedBenchmarkRunner`, 7-dimension `ParameterSweepRunner`, LaTeX / BibTeX / Okabe-Ito SVG exporters |
| `crowdos-spring-boot-starter/` | `crowdos-spring-boot-starter` | Zero-config Spring Boot 2.x auto-configuration (`crowdos.*` properties incl. `MEMORY`/`JSON`/`H2`), optional `ALGO` & `DataService` wiring, `CrowdOSPluginSupport` SPI validation SDK |
| `crowdos-cli/` | `crowdos-cli` | Executable Fat JAR (`crowdos-cli-1.0.4.jar`) with deterministic CLI (`algo`, `sim`, `task`, `data`, `plugin`, `live`), interactive `agent` with task memoization, `LiveServerHttpClient`, and **11-tool Stdio MCP Server** |
| `crowdos-server/` | `crowdos-server` | All-in-one executable Fat JAR (`crowdos-server-1.0.4.jar`) with REST/SSE/OpenAPI 3.0.3, JSON/H2 persistence, field media/trajectories/passcode, offline QR, 11-tool Web AI Agent & paper analyzer, zero-build Admin Dashboard (`/`) and Worker H5 (`/worker`), HTTP/HTTPS launch scripts & Docker |
| `crowdos-plugin/` | *(AI Plugin Bundle)* | Antigravity / Claude Code / Cursor plugin package (`plugin.json`, `mcp_config.json`, `SKILL.md`, `agents/crowdos-researcher.md`, `rules/AGENTS.md`, `install-local.{ps1,sh}`). See [crowdos-plugin/README.md](crowdos-plugin/README.md) |
| `crowdos-slm/` | *(Python 3.10 SLM & RAG)* | Standalone domain small language model, verified arXiv MCS corpus collector, `bge-m3` + BM25 Hybrid RAG, OpenAI-compatible RAG proxy, 4-bit QLoRA trainer & 60-item `CrowdOS-Bench` (zero intrusion into the Java 8 Maven reactor). See [crowdos-slm/README.md](crowdos-slm/README.md) |
| `scripts/` | *(Release Packager)* | Cross-platform local release scripts (`build-release.ps1`, `build-release.sh`) assembling `dist/crowdos-2.0/` with `crowdos-plugin-2.0.zip`, `RELEASE_NOTES.txt`, and verified `SHA256SUMS.txt` |

---

## 13 Built-in & SPI Algorithms

CrowdOS 2.0 ships **13 ready-to-run algorithms** discoverable at runtime via `kernel.getRegisteredAlgorithms()` and `GET /api/v1/algorithms`. Academic citations are strictly grounded: **only the 6 verified NWPU `@PaperReference` algorithms** carry paper metadata, while built-in kernel baselines and M5 SPI extensions are explicitly labeled without fabricated venues.

| # | Algorithm Name | Type | Verified Citation / Origin | Core Capability |
|---|---|---|---|---|
| 1 | `DefaultAlgo` | Built-in Kernel | Kernel baseline (`AlgoFactoryAdapter`) | Default constraint-satisfaction task allocation, recommendation, and participant selection |
| 2 | `PTMost` | Built-in Kernel | Kernel baseline (`PTMostFactory`) | Participant-centric distance-matrix allocation maximizing tasks matched per worker |
| 3 | `T_Most` | Built-in Kernel | Kernel baseline (`T_MostFactory`) | Task-centric greedy allocation maximizing completed task count under distance constraints |
| 4 | `T_Random` | Built-in Kernel | Kernel baseline (`T_RandomFactory`) | Randomized feasible allocation baseline for unbiased ablation experiments |
| 5 | `GGA_I` | Built-in Kernel | Kernel baseline (`GGA_IFactory`) | Grouping Genetic Algorithm (GGA-I) evolutionary multi-task allocator |
| 6 | `STCorrelatedMTA` | SPI · NWPU Paper | Liang Wang, Zhiwen Yu, Daqing Zhang, Bin Guo, Chi Harold Liu (*IEEE TMC 2019*) | Two-stage spatiotemporal correlation multi-task assignment with quality-budget optimization and local swap refinement |
| 7 | `CompactDAG` | SPI · NWPU Paper | Liang Wang, Zhiwen Yu, Qi Han, Dingqi Yang, Shirui Pan, Yuan Yao, Daqing Zhang (*IEEE TMC 2022*) | DAG task-graph topological layering, critical-path priority, and compact worker scheduling over `DependenceConstraint` |
| 8 | `OnlineMultiSkill` | SPI · NWPU Paper | Lei Han, Zhiwen Yu, Zhiyong Yu, Liang Wang, Houchun Yin, Bin Guo (*IEEE TMC 2023*) | Online heterogeneous multi-skill task matching and minimal collaborative team formation |
| 9 | `RobustTA` | SPI · NWPU Paper | Liang Wang, Zhiwen Yu, Kaishun Wu, Dingqi Yang, En Wang, Tian Wang, Yihan Mei, Bin Guo (*IEEE TMC 2023*) | Reliability-aware redundant task assignment maximizing marginal joint-success gain per cost |
| 10 | `TaskMe` | SPI · NWPU Paper | Yan Liu, Bin Guo, Yang Wang, Wenle Wu, Zhiwen Yu, Daqing Zhang (*ACM UbiComp 2016*) | Dual-mode (FPMT intentional / MPMT opportunistic) multi-task allocation and participant selection |
| 11 | `PrivacyTruthfulAuction` | SPI · NWPU Paper | Zhibo Wang, Jingxin Li, Jiahui Hu, Ju Ren, Qian Wang, Zhetao Li, Yanjun Li (*IEEE TMC 2023*) | Privacy-preserving monotone reverse auction with planar Laplace perturbation and Myerson critical-value truthful payments |
| 12 | `HeteroCollab` | SPI Extension (CrowdOS 2.0) | Non-paper SPI extension (M5) | Human-UAV-Vehicle collaborative scheduler optimizing travel time, battery safety margin, sensing coverage, reliability, and workload balance |
| 13 | `StackelbergIncentive` | SPI Extension (CrowdOS 2.0) | Non-paper SPI extension (M5) | Stackelberg budget-feasible posted-price & online dynamic budget incentive allocator paired with empirical IR/IC truthfulness auditing |

---

## Research & Publication Suite (M4)

Designed for reproducible MCS experiments, coursework, and top-venue / thesis submissions:

- **Real-World Dataset Adapters & Built-in Samples**:
  - `GeoLifeDatasetAdapter` (`.plt`, recursive `Data/` folders, or aggregated CSV), `FoursquareDatasetAdapter` (TSV/CSV with deterministic POI-to-multi-skill mapping), and `TaxiTraceDatasetAdapter` (Rome Taxi / T-Drive / DiDi CSV/semicolon traces).
  - Ships 2 zero-download anonymized samples (`geolife_sample`, `foursquare_sample`) alongside 6 deterministic synthetic presets (`CAMPUS_MCS`, `MULTI_SKILL`, `DAG_WORKFLOW`, `ROBUST_STRESS`, `CLUSTERED_HOTSPOTS`, `HETERO_COLLAB`).
- **Multi-Seed Statistical Benchmarking**: `MultiSeedBenchmarkRunner` executes repeated seeded trials and reports `Mean ± Std`, min, and max across task completion, distance, workload Gini, reliability, energy, privacy distortion, and TRO truth MAE.
- **7-Dimension Parameter Sensitivity Sweeps**: `ParameterSweepRunner` sweeps `PARTICIPANT_COUNT`, `TASK_COUNT`, `MALICIOUS_RATIO`, `RELIABILITY_FLOOR`, `BUDGET_SCALE`, `TIME_SLOTS`, and `PRIVACY_EPSILON` via CLI (`crowdos sim sweep`), REST (`POST /api/v1/experiments/sweep`), MCP (`crowdos_run_sweep`), or Web Research Lab.
- **1-Click Publication Exports**:
  - **LaTeX `booktabs` Tables** (`LatexReportExporter`) with automatic bolding of best values and full LaTeX escaping.
  - **Verified BibTeX** (`BibTexExporter`) sourced strictly from runtime `@PaperReference` metadata + `@misc{crowdos_nwpu}` (zero fabricated entries).
  - **Colorblind-Safe SVG Charts** (`SvgChartExporter`) using Okabe-Ito palettes, distinct marker shapes, and `±1 SD` error bars.

Full dataset download links, column schemas, and thesis workflow examples: **[docs/DATASETS_GUIDE.md](docs/DATASETS_GUIDE.md)**.

---

## Heterogeneous HMT, Geo-DP & Game Incentives (M5)

- **Human-Machine-Thing (HMT) Heterogeneous Collaboration**:
  - Models `HUMAN`, `UAV`, and `VEHICLE` nodes (`NodeType`, `@ability NodeCapabilityCondition`, `HeterogeneousNodeConstraint`) with battery %, endurance/max range, speed, sensing radius, energy-per-unit-distance, and payload.
  - Live dashboard (2D Canvas & Leaflet) renders differentiated human/UAV/vehicle icons, sensing circles, real-time battery depletion bars, low-battery skip protection, and 1-click recharge (`POST /api/v1/participants/{id}/recharge`); `/worker` H5 lets mobile workers select node types and recharge.
- **Interactive Geo-Indistinguishability (Geo-DP)**:
  - Planar Laplace location perturbation (`PrivacyLocationConstraint`) with live dashboard toggle and privacy budget $\varepsilon$ slider (`GET/PUT /api/v1/privacy/config`), real vs. perturbed coordinate displacement overlays, and automated privacy-utility tradeoff curve analysis (`POST /api/v1/privacy/tradeoff` and `PRIVACY_EPSILON` sweep).
- **Game-Theoretic Incentives & Empirical IR/IC Auditing**:
  - `StackelbergIncentiveMechanism` supports `STACKELBERG_POSTED_PRICE`, `ONLINE_DYNAMIC_BUDGET`, and `FIRST_PRICE_BASELINE` via `POST /api/v1/auction/stackelberg`.
  - `IncentiveEvaluator` (`POST /api/v1/incentives/evaluate`) empirically audits Individual Rationality (IR) satisfaction rate and maximum DSIC unilateral deviation regret (`maxTruthfulnessRegret`), comparing mechanisms with interactive SVG visualizations in the Research Lab.

---

## Campus Field Multimodal Deployment (M6)

Turn any laptop into a zero-CDN campus or outdoor field sensing hub:

- **Offline ISO/IEC 18004 SVG QR Code**: Pure ES6 `qrcode-svg.js` generates scannable LAN join QR codes completely offline (no external QR API or CDN).
- **1-Click Local HTTPS (`start-server-https.{cmd,sh}`)**: Automatically detects the active LAN IPv4 address (skipping Docker/WSL/VPN virtual adapters) and invokes JDK `keytool` to create a SAN-matched PKCS12 certificate under `crowdos-runtime-data/certs/` (auto-reissued whenever the LAN IP changes).
- **Multimodal Mobile Capture (`/worker`) & Dashboard Visualization**:
  - Adaptive Canvas JPEG rear-camera compression (`<= 512 KB`, `POST /api/v1/media/upload`, supports photo-only task submissions) viewed in the Admin Dashboard thumbnail gallery & full-screen lightbox.
  - Continuous `watchPosition` GPS trajectory streaming (`POST /api/v1/participants/{id}/trajectory`, with 1-click simulated campus walk fallback), rendered as trajectory polylines and a spatial density heatmap on both 2D Canvas and Leaflet maps.
- **Embedded H2 Persistence & Optional Field Passcode**:
  - Enable single-JAR embedded **H2** (`2.1.214`) database persistence for runtime state, media BLOBs, and indexed trajectories via `--crowdos.storage-type=H2` (defaults to atomic `JSON`; `MEMORY` also available).
  - Protect field deployments with constant-time passcode authentication via `--crowdos.auth.enabled=true --crowdos.auth.passcode=<secret>` (`X-CrowdOS-Passcode` header or `?passcode=` query parameter).

Full firewall, hotspot, certificate-trust, and field-ops handbook: **[docs/FIELD_DEPLOY_GUIDE.md](docs/FIELD_DEPLOY_GUIDE.md)**.

---

## Full-Stack Live AI Agent, 11-Tool MCP Bridge & Local Release (M7)

### 1. Multi-Step Tool-Calling Web AI Agent (`POST /api/v1/agent/chat`)

- Executes **11 live orchestration tools** (`get_live_snapshot`, `load_preset`, `create_task`, `spawn_workers`, `select_algorithm`, `dispatch_tasks`, `hybrid_step`, `configure_privacy`, `evaluate_incentives`, `run_benchmark`, `analyze_experiment`) up to 8 steps per prompt.
- Works in two seamless modes:
  - **OpenAI-Compatible LLM Tool-Calling**: Supply `baseUrl`, `apiKey` (session-scoped in memory only — never written to disk, `localStorage`, or logs), and `model` to steer the live map with any OpenAI-compatible LLM.
  - **Zero-Network Deterministic Offline Workflow + Task Memoization**: Even without an API key or internet access, compound Chinese/English prompts automatically execute multi-step workflows, return structured collapsible `toolSteps` timelines, and auto-refresh the live canvas whenever `stateChanged == true`.

### 2. Bilingual (CN/EN) Paper Experiment Analysis (`POST /api/v1/agent/analyze-experiment`)

- Analyzes `BENCHMARK`, `SWEEP`, `INCENTIVE`, `PRIVACY_TRADEOFF`, and `LIVE_SNAPSHOT` payloads into `executiveSummary`, `keyFindings`, `groundedMetrics`, `markdownReport`, `citedPapers`, and publication-ready **`latexDiscussionSnippet`** blocks.
- Strictly grounds every metric in the input payload and restricts `citedPapers` exclusively to the 6 verified runtime `@PaperReference` papers (zero fabricated citations). Triggered in one click from the Research Lab, Privacy Tradeoff modal, AI Assistant tab, or `crowdos_analyze_experiment` MCP tool.

### 3. `crowdos-mcp` 11-Tool Live Bridge & `crowdos live` CLI

`crowdos-mcp` (`java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar mcp`) exposes **11 Stdio JSON-RPC 2.0 tools** — the 8 core research/simulation/quality/plugin tools plus **3 live server bridge tools**:

- `crowdos_live_snapshot` — query health or full live snapshot from a running `crowdos-server` (`CROWDOS_SERVER_URL` / `CROWDOS_SERVER_PASSCODE`).
- `crowdos_live_action` — invoke live actions (`load_preset`, `create_task`, `spawn_workers`, `select_algorithm`, `dispatch`, `step`, `reset`, `configure_privacy`, `evaluate_incentives`, `privacy_tradeoff`, `agent_chat`).
- `crowdos_analyze_experiment` — generate grounded CN/EN Markdown + LaTeX Discussion analysis via the live server (with deterministic offline fallback when `payload` is provided).

Installation for Antigravity, Claude Code, and Cursor: **[crowdos-plugin/README.md](crowdos-plugin/README.md)**.

### 4. Local Cross-Platform Release Packaging (`scripts/build-release.{ps1,sh}`)

Assemble a self-contained, checksum-verified release folder in `dist/crowdos-2.0/` (gitignored):

```powershell
# Windows PowerShell 5.1+ (use -NoCleanCli when crowdos-mcp locks crowdos-cli-1.0.4.jar)
powershell -ExecutionPolicy Bypass -File .\scripts\build-release.ps1 -NoCleanCli -SkipTests
```

```bash
# Linux / macOS (Bash 3.2+)
./scripts/build-release.sh --skip-tests
```

Produced bundle layout:

```text
dist/crowdos-2.0/
├── crowdos-server-1.0.4.jar      # All-in-one Spring Boot live server
├── crowdos-cli-1.0.4.jar         # CLI + interactive agent + 11-tool MCP server
├── crowdos-plugin-2.0.zip        # Cross-platform Antigravity / MCP plugin archive
├── bin/                          # start-server.{cmd,sh}, start-server-https.{cmd,sh}, crowdos{,.cmd}
├── docs/                         # DATASETS_GUIDE.md, FIELD_DEPLOY_GUIDE.md, PLUGIN_GUIDE.md
├── README.md / README_zh.md / LICENSE
├── RELEASE_NOTES.txt
└── SHA256SUMS.txt                # Deterministic sorted SHA-256 manifest (auto-verified)
```

---

## CrowdOS-SLM Domain Model & Verified MCS Hybrid RAG (M8)

**[`crowdos-slm/`](crowdos-slm/README.md)** is a standalone Python 3.10 companion module (zero impact on the 8-module Java 8 Maven build) delivering a domain-specialized CrowdOS 2.0 + Mobile Crowdsensing assistant, verified academic literature RAG, and reproducible benchmarking.

### Verified Artifacts & Metrics

| Component | Module / Report | Verified Output |
|---|---|---|
| **CrowdOS 2.0 Repo Distiller** | `distill_crowdos_qa.py` ([`distill_stats.json`](crowdos-slm/reports/distill_stats.json)) | Live-parses 8 Maven modules, 13 algorithms (6 `@PaperReference`, 5 built-in, 2 non-paper M5 SPI extensions), 11 MCP tools, 11 Web Agent tools, and 47 REST routes → **`913` bilingual SFT examples** (`441 EN / 472 ZH`) + **`197` RAG docs** (`160` docs + `37` code) |
| **Verified MCS Paper Collector** | `collect_mcs_papers.py` ([`corpus_stats.json`](crowdos-slm/reports/corpus_stats.json)) | **`63` verified papers** (`9` verified seeds + `54` live `export.arxiv.org` API records, including **`18` NWPU team papers**, 2012–2026; **zero fabricated citations**) |
| **Decontaminated SFT Builder** | `build_sft_dataset.py` ([`dataset_stats.json`](crowdos-slm/reports/dataset_stats.json)) | **`1,016` clean SFT samples** (`935 train / 81 val`, `493 EN / 523 ZH`), **`0` benchmark leaks** across all `60` `CrowdOS-Bench` prompts, plus **`260` unified RAG docs** |
| **Hybrid `bge-m3` + BM25 RAG** | `hybrid_index.py`, `retriever.py` ([`index_meta.json`](crowdos-slm/reports/index_meta.json)) | `BAAI/bge-m3` (1024-dim) + bilingual BM25 RRF over `260` docs achieving **92.76% evidence Recall@5** (`205/221` groups; mean top-1 dense cosine `0.6889`) on 60-item `CrowdOS-Bench`, including **100.0% (`61/61`)** on `framework_usage` |
| **OpenAI-Compatible RAG Proxy** | `rag_openai_proxy.py` ([`proxy_smoke_sample.json`](crowdos-slm/reports/proxy_smoke_sample.json)) | FastAPI `/v1/chat/completions`, `/v1/models`, `/v1/retrieve`, and `/health` pluggable directly into **CrowdOS Web Console Tab 4 (AI Assistant)** (`http://127.0.0.1:8000/v1`) and **`crowdos-cli agent`** |
| **Model-Agnostic QLoRA & 4-Way Eval** | `train_qlora.py`, `crowdos_bench.py`, `evaluate_models.py` ([`training_summary.json`](crowdos-slm/reports/training_summary.json), [`crowdos_bench_report.md`](crowdos-slm/reports/crowdos_bench_report.md), [`.tex`](crowdos-slm/reports/crowdos_bench_report.tex)) | Single RTX 3090 4-bit NF4 QLoRA on `Qwen2.5-7B-Instruct` (`174` steps, peak VRAM `13.61 GiB`, train loss `2.2556 → 0.7975`, val loss `0.6352`, perplexity `1.8874`) + full 4-way 60-item `CrowdOS-Bench` (`Base` vs `Base+RAG` vs `SFT` vs `SFT+RAG`) |

### `CrowdOS-Bench` 4-Way Benchmark Results (`Qwen2.5-7B-Instruct`, Single RTX 3090, 60 Items)

| Mode | Framework Usage | Algo & Citation | Tool Calling | SPI & Kernel | MCS Literature | Anti-Hallucination | Tool-JSON Valid | Pass Rate | **Overall Score** | Avg Latency |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **Base** | 24.1% | 33.0% | 12.7% | 42.6% | 83.3% | 25.0% (1/4) | 83.3% (10/12) | 25.0% (15/60) | **38.5%** | 13.46 s |
| **Base+RAG** (`bge-m3`+BM25) | 93.9% | 79.9% | 64.2% | 79.9% | **94.2%** | 50.0% (2/4) | 75.0% (9/12) | 83.3% (50/60) | **82.9%** | 14.21 s |
| **SFT** (4-bit QLoRA) | 75.5% | 75.5% | 85.3% | 66.8% | 73.3% | 25.0% (1/4) | **100.0% (12/12)** | 61.7% (37/60) | **75.6%** | 12.86 s |
| **SFT+RAG (`CrowdOS-SLM`)** | **98.6%** | **91.3%** | **97.5%** | **92.7%** | 79.6% | **100.0% (4/4)** | **100.0% (12/12)** | **91.7% (55/60)** | **92.1%** | **12.65 s** |

> Full per-item traces, Markdown breakdown, and ready-to-paste LaTeX `booktabs` table are archived in [`crowdos-slm/reports/crowdos_bench_report.md`](crowdos-slm/reports/crowdos_bench_report.md) and [`crowdos-slm/reports/crowdos_bench_report.tex`](crowdos-slm/reports/crowdos_bench_report.tex).

Full setup, training, evaluation, and Web Tab 4 / CLI integration instructions: **[`crowdos-slm/README.md`](crowdos-slm/README.md)**.

---

## Kernel Design & Spring Boot Integration

### Core Kernel Architecture

CrowdOS Kernel decouples domain modeling (`Task` + `Constraint`, `Participant` + `@ability Condition`), protected system resource views (`SystemResourceCollection` / `SystemResourceHandler<T>`), and pluggable scheduling (`AlgoFactory` / `AlgoFactoryProvider` SPI + `KernelEventBus`):

![CrowdOS App Architecture](https://raw.githubusercontent.com/crowdosNWPU/CrowdOS/main/src/site/resources/images/img1-1.png)

- **Constraint / Condition Double Dispatch**: `AbstractTask.canAssignTo(participant)` checks both that the participant exposes every required capability (`@ability`-annotated `Condition` fields via cached reflection in `AbstractParticipant`) and that each `Constraint.satisfy(condition)` returns `true`.
- **Dynamic Algorithm Registry & Java SPI**: Register custom factories at runtime via `kernel.registerAlgoFactory(name, factory)` or ship an external JAR declaring `META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider`. Scaffold a ready-to-build Java 8 SPI project in one command with `crowdos plugin scaffold --name MyAlgo --out ./my-algo`. See [docs/PLUGIN_GUIDE.md](docs/PLUGIN_GUIDE.md).

### Minimal Spring Boot Integration Example

```java
// 1. Define a Participant using @ability reflection
public class CampusWorker extends AbstractParticipant {
    @ability
    private Coordinate location;

    @ability
    private SkillSetCondition skills;

    @ability
    private NodeCapabilityCondition capability;
}

// 2. Define a Task with constraints and register with CrowdKernel
CrowdKernel kernel = Kernel.getKernel();
if (!kernel.isInitialed()) {
    kernel.initial();
}
kernel.algoSelect("HeteroCollab");
kernel.registerParticipant(worker);
kernel.submitTask(new SimpleTask(constraints, Task.TaskDistributionType.RECOMMENDATION));
```

See also the classic Spring Boot example repository [CrowdOS-demo](https://github.com/loyx/CrowdOS-demo).

---

## Academic Citations

If you use CrowdOS or any of its 6 paper-backed algorithms in your research, please cite the CrowdOS platform and the corresponding verified publication(s) below (identical to the output of `BibTexExporter`):

```bibtex
@misc{crowdos_nwpu,
  author       = {{CrowdOS Group, Northwestern Polytechnical University}},
  title        = {{CrowdOS}: An Ubiquitous Operating System for Crowdsourcing and Mobile Crowd Sensing},
  howpublished = {\url{https://github.com/crowdosNWPU/CrowdOS}},
  note         = {Open-source platform, Northwestern Polytechnical University}
}

@article{wang2019_stcorrelatedmta,
  author    = {Liang Wang and Zhiwen Yu and Daqing Zhang and Bin Guo and Chi Harold Liu},
  title     = {{Heterogeneous Multi-Task Assignment in Mobile Crowdsensing Using Spatiotemporal Correlation}},
  journal   = {IEEE TMC},
  year      = {2019},
  note      = {CrowdOS algorithm: STCorrelatedMTA}
}

@article{wang2022_compactdag,
  author    = {Liang Wang and Zhiwen Yu and Qi Han and Dingqi Yang and Shirui Pan and Yuan Yao and Daqing Zhang},
  title     = {{Compact Scheduling for Task Graph Oriented Mobile Crowdsourcing}},
  journal   = {IEEE TMC},
  year      = {2022},
  note      = {CrowdOS algorithm: CompactDAG}
}

@article{han2023_onlinemultiskill,
  author    = {Lei Han and Zhiwen Yu and Zhiyong Yu and Liang Wang and Houchun Yin and Bin Guo},
  title     = {{Online Organizing Large-Scale Heterogeneous Tasks and Multi-Skilled Participants in Mobile Crowdsensing}},
  journal   = {IEEE TMC},
  year      = {2023},
  note      = {CrowdOS algorithm: OnlineMultiSkill}
}

@article{wang2023_robustta,
  author    = {Liang Wang and Zhiwen Yu and Kaishun Wu and Dingqi Yang and En Wang and Tian Wang and Yihan Mei and Bin Guo},
  title     = {{Towards Robust Task Assignment in Mobile Crowdsensing Systems}},
  journal   = {IEEE TMC},
  year      = {2023},
  note      = {CrowdOS algorithm: RobustTA}
}

@inproceedings{liu2016_taskme,
  author    = {Yan Liu and Bin Guo and Yang Wang and Wenle Wu and Zhiwen Yu and Daqing Zhang},
  title     = {{TaskMe: Multi-Task Allocation in Mobile Crowd Sensing}},
  booktitle = {ACM UbiComp},
  year      = {2016},
  note      = {CrowdOS algorithm: TaskMe}
}

@article{wang2023_privacytruthfulauction,
  author    = {Zhibo Wang and Jingxin Li and Jiahui Hu and Ju Ren and Qian Wang and Zhetao Li and Yanjun Li},
  title     = {{Towards Privacy-Driven Truthful Incentives for Mobile Crowdsensing Under Untrusted Platform}},
  journal   = {IEEE TMC},
  year      = {2023},
  note      = {CrowdOS algorithm: PrivacyTruthfulAuction}
}
```

---

## Documentation, Community & License

- **Guides**:
  - [Real-World Datasets & Reproducible Research Guide](docs/DATASETS_GUIDE.md)
  - [Campus & Field Multimodal Deployment Guide](docs/FIELD_DEPLOY_GUIDE.md)
  - [Java SPI Algorithm Plugin & Extension Guide](docs/PLUGIN_GUIDE.md)
  - [AI Agent & 11-Tool MCP Plugin Bundle Guide](crowdos-plugin/README.md)
  - [CrowdOS-SLM Domain Model & MCS Hybrid RAG Guide](crowdos-slm/README.md)
  - [Contributing Guidelines](CONTRIBUTING.md)
- **Website & API Docs**: [www.crowdos.cn](https://www.crowdos.cn/) · [Javadoc Reference](https://crowdos.cn/crowdos_doc/public/apidocs/)
- **Contact & Issues**: Email `crowdos_nwpu@163.com` or open an issue on [GitHub Issues](https://github.com/crowdosNWPU/CrowdOS/issues) with your CrowdOS version, OS, and JDK version.
- **OpenAtom Foundation**: CrowdOS is an open-source project of the OpenAtom Foundation — [https://atomgit.com/transcend/CrowdOS](https://atomgit.com/transcend/CrowdOS).
- **License**: Released under the [Apache License 2.0](LICENSE).
