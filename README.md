[![License](https://img.shields.io/github/license/crowdosNWPU/CrowdOS)](https://www.apache.org/licenses/LICENSE-2.0)
[![Build](https://img.shields.io/github/actions/workflow/status/crowdosNWPU/CrowdOS/maven.yml?branch=main)](https://github.com/crowdosNWPU/CrowdOS/actions)
[![Issues](https://img.shields.io/github/issues/crowdosNWPU/CrowdOS)](https://github.com/crowdosNWPU/CrowdOS/issues)
[![Forks](https://img.shields.io/github/forks/crowdosNWPU/CrowdOS?style=social)](https://github.com/crowdosNWPU/CrowdOS/network/members)
[![Stars](https://img.shields.io/github/stars/crowdosNWPU/CrowdOS?style=social)](https://github.com/crowdosNWPU/CrowdOS/stargazers)

**English** | [简体中文](README_zh.md)

<p align="center">
  <img src="https://raw.githubusercontent.com/crowdosNWPU/CrowdOS/main/src/site/resources/images/CrowdOSlogo.png" alt="CrowdOS Logo" width="420" />
</p>

# CrowdOS 1.8.3

**CrowdOS** is an open-source, self-hosted **AI-native physical-world crowdsourcing, Field-to-Dataset factory, and Mobile Crowdsensing (MCS) platform** developed by the **CrowdOS Group at Northwestern Polytechnical University (NWPU)** and hosted under the **OpenAtom Foundation**.

Designed around a **"One Core, Two Uses"** philosophy (faithful to our *IEEE TMC 2022* ubiquitous OS architecture):
1. **Out-of-the-Box Field-to-Dataset & Open Ops Platform (`/`, `/worker`)**: Deploy in 1 minute via `docker compose up` (or a single Fat JAR) to collect, annotate, QA, settle, and export training-ready physical-world AI datasets — featuring **4-Role Bilateral RBAC (`ADMIN` / `REVIEWER` / `MEMBER` / `WORKER`) with Ownership & Anti-Self-Claim Guards**, **Soft-Delete Task Recycle Bin**, **Global Audit Logs (`crowdos_audit_logs` + UTF-8 BOM CSV)**, **Public Guest Auto-Sandbox (`ws-guest-*`)**, **AES-256-GCM Worker Payout Profiles & QR Codes**, **Mobile `/worker` Electronic Wallet & Withdrawals**, **Payout Center with 3 Financial CSV Templates (`STANDARD` / `CAMPUS_HR` / `ALIPAY_BATCH`), Payment Receipts & Pluggable `PayoutGatewayProvider` Java SPI (`MANUAL_OFFLINE` / `MOCK_SANDBOX` / `ALIPAY_SANDBOX`) protected by 4-Guard `PayoutRiskGuard`**, an interactive **HTML5 Canvas 2D Bounding-Box Annotator**, **Two-Stage QA Verification (`PENDING_SECOND_REVIEW`)**, **Worker Rejection Appeal & Resolution Workflow**, **5-Format AI Dataset Exports (`STANDARD` / `YOLO` / `COCO` / `HUGGINGFACE` / `GEOPACKAGE`)**, **Dual H2 / PostgreSQL 16 Schema v9 (21 tables)**, **Official Zero-Dependency Python & TypeScript SDKs (`sdk/python`, `sdk/typescript`, 46 endpoints)**, **Modular Production Architecture** (`LiveCrowdServiceImpl` slimmed across 10 domain delegates; `H2RuntimeDatabase` across 7 JDBC repositories), **Spring Boot Actuator + Prometheus (`/actuator/prometheus`) + 11-Panel Grafana Dashboard (`--profile monitoring`)**, **Token-Bucket API Rate Limiting & HTTP Security Headers**, **Automated Backup/Restore (`scripts/backup-crowdos.*` / `restore-crowdos.*`)**, **Multi-Tenant Workspaces (`X-CrowdOS-Workspace`) & Scoped API Keys (`crdos_live_*`)**, **Pure-JDK AWS SigV4 S3/MinIO Media Storage (`--profile minio`)**, **Conditional `visibleWhen` Forms**, **Gold Standard Auto-Grading & `WorkerTier` Gating**, **Global WGS84 Map** (OSM / Carto / Amap GCJ-02 compensation), **TRAF Polygon/Polyline Auto-Decomposition & Periodic Patrol Schedules**, **IRM Cross-Task Data Reuse & TSP Route Bundling**, **Kernel `InterruptManager` SLA Watchdog**, **Offline PWA Worker (`/worker`)** with **Multimodal Sensing & IndexedDB Draft Queue**, **Multimodal VLM Pre-Review**, **Webhooks (HMAC-SHA256 / Feishu / DingTalk / WeCom)**, **Caddy Automatic HTTPS**, and the **12-tool floating 3D `CrowdBot`** (plain-language NL task dispatch + live worker pre-check + screenshot Q&A).
2. **Developer & Research Engine (`crowdos-kernel`, `crowdos-spring-boot-starter`, `/research`)**: Embeddable **JDK 17 + Spring Boot 3.3.6** scheduling/quality kernel with OpenAPI 3.0.3, **15 built-in & Java SPI algorithms** (**8 verified top-venue `@PaperReference` implementations**, incl. `CCS_TA` [ACM UbiComp 2015] & `iCrowd` [IEEE TMC 2016]), a 1-click **Paper Experiment Reproduction Pack** with paired Student's *t*-test / Wilcoxon / Cohen's *d* significance (`scripts/paper/run_paper_experiments.{ps1,sh}`), an isolated **Research Experiment Platform (`/research`, hideable via `CROWDOS_RESEARCH_ENABLED=false`)**, an **11-tool Stdio MCP Server**, **29-item real-browser Chrome CDP E2E** & **500-worker / 200-task load benchmarks** (`scripts/e2e`, `scripts/perf`), and the standalone Python 3.10 **[`crowdos-slm/`](crowdos-slm/README.md)** (**`CrowdOS-VLM v2`** multimodal model & `bge-m3` Hybrid RAG).

---

## Visual Showcase

<table>
  <tr>
    <td width="50%" align="center">
      <a href="docs/images/ops-console-v18.png"><img src="docs/images/ops-console-v18.png" alt="CrowdOS v1.8.2 Live Field Ops Console" width="100%" /></a><br />
      <b>Live Field Ops Console (<code>/</code>)</b> — Equal-height WGS84 map &amp; task list, non-blocking slide-over create drawer, place search, online edit, runtime RBAC &amp; <code>中/EN</code>
    </td>
    <td width="50%" align="center">
      <a href="docs/images/field-to-dataset-v18.png"><img src="docs/images/field-to-dataset-v18.png" alt="CrowdOS v1.8.2 Scale AI 3-Panel Review and Inline 2D BBox Studio" width="100%" /></a><br />
      <b>Review &amp; Inline 2D BBox Studio (<code>/</code>)</b> — Scale AI 3-panel triage with inline HTML5 Canvas bounding boxes, VLM pre-review &amp; <code>A/R/J/K</code> hotkeys
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <a href="docs/images/research-15algos-v18.png"><img src="docs/images/research-15algos-v18.png" alt="CrowdOS v1.8.2 Global Research Workbench" width="100%" /></a><br />
      <b>Global Research Workbench (<code>/research</code>)</b> — Auto-WGS84 &amp; custom global regions, crisp Geo-DP vectors, sortable benchmarks &amp; LaTeX/BibTeX/SVG
    </td>
    <td width="50%" align="center">
      <a href="docs/images/worker-mobile-v18.png"><img src="docs/images/worker-mobile-v18.png" alt="CrowdOS v1.8.2 Standalone Mobile Worker PWA" width="52%" /></a><br />
      <b>Standalone Mobile Worker PWA (<code>/worker</code>)</b> — Interactive map task picker, 1-tap external Amap/Baidu/Apple/Google navigation, bilingual skills &amp; <code>中/EN</code>
    </td>
  </tr>
</table>

---

## Navigation

- [Visual Showcase](#visual-showcase)
- [Quick Start (1-Minute Docker or Fat JAR)](#quick-start)
- [What's New in v1.8.3 (Bilateral RBAC Governance, Recycle Bin, Audit Logs, Worker Wallet & Pluggable Payout Gateway SPI)](#whats-new-in-v183-bilateral-rbac-governance-recycle-bin-audit-logs-worker-wallet--pluggable-payout-gateway-spi)
- [What's New in v1.8.2 (Participant Eviction, Runtime RBAC, Global Research Map & UX Polish)](#whats-new-in-v182-participant-eviction-runtime-rbac-global-research-map--ux-polish)
- [What's New in v1.8.1 (Frontend UI/UX Overhaul v2)](#whats-new-in-v181-frontend-uiux-overhaul-v2)
- [What's New in v1.8.0 (Field-to-Dataset Factory, 15-Algo OS & VLM v2)](#whats-new-in-v180-field-to-dataset-factory-15-algo-os--vlm-v2)
- [What's New in v1.7.0 (Modular Architecture, Production Ops & Full CI)](#whats-new-in-v170-modular-architecture-production-ops--full-ci)
- [What's New in v1.6.0 (Open Multi-Tenant OS Ecosystem)](#whats-new-in-v160-open-multi-tenant-os-ecosystem)
- [What's New in v1.5.0 (Paper OS Core)](#whats-new-in-v150-paper-os-core)
- [What's New in v1.3.0 (Practical Open-Source Edition)](#whats-new-in-v130-practical-open-source-edition)
- [8-Module Architecture, Vue 3 Frontend & Open SDKs](#8-module-architecture-vue-3-frontend--open-sdks)
- [15 Built-in & SPI Algorithms](#15-built-in--spi-algorithms)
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

### Option A: 1-Minute Self-Hosted Docker (Recommended)

```bash
# 1. Start HTTP platform on http://localhost:8080 (embedded H2 Schema v9 + disk media, zero external DB)
docker compose up -d

# 2. Or enable automatic HTTPS via Caddy 2 (unlocks smartphone real GPS & camera APIs)
cp .env.example .env   # edit CROWDOS_DOMAIN / CROWDOS_AUTH_ENABLED=true as needed
docker compose --profile https up -d

# 3. Or run with external PostgreSQL 16 (production multi-user persistence)
CROWDOS_STORAGE_TYPE=POSTGRES CROWDOS_DB_URL=jdbc:postgresql://postgres:5432/crowdos docker compose --profile postgres up -d

# 4. Or enable S3 / MinIO object storage for uploaded media assets (ports 9000 API / 9001 Console)
CROWDOS_MEDIA_STORAGE_TYPE=S3 CROWDOS_MEDIA_S3_ENDPOINT=http://minio:9000 CROWDOS_MEDIA_S3_BUCKET=crowdos-media docker compose --profile minio up -d

# 5. Or launch the Prometheus + 11-panel Grafana observability stack (ports 9090 / 3000)
docker compose --profile monitoring up -d
# Full 2C4G Cloud VPS production runbook: docs/PRODUCTION_DEPLOY_GUIDE.md
```

### Option B: Build & Run from Source (JDK 17 LTS + Maven 3.9+)

- **JDK 17 LTS+** (full JDK recommended, including `keytool` for local HTTPS)
- **Maven 3.9+** (tested with Maven 3.9.9)
- **Node.js 20 LTS** *(only required when editing `crowdos-web/`; compiled production SPA assets are bundled inside `crowdos-server`)*
- Zero external MySQL or Redis installation required (embedded **H2 Schema v9** + disk media enabled by default; external **PostgreSQL** supported via `CROWDOS_STORAGE_TYPE=POSTGRES` and S3/MinIO via `--crowdos.media.storage-type=S3`)

```bash
# (Optional) Rebuild the Vue 3 / TypeScript frontend into crowdos-server static resources
cd crowdos-web && npm ci && npm run build && cd ..

# Build and test all 8 Maven modules under JDK 17
mvn -B package

# Launch runnable Fat JAR directly (H2 Schema v9 + disk media enabled by default)
java -jar crowdos-server/target/crowdos-server-1.8.3.jar

# Optional: Enable 4-role bilateral RBAC & hide /research tab in pure production ops mode
java -jar crowdos-server/target/crowdos-server-1.8.3.jar \
  --crowdos.auth.enabled=true \
  --crowdos.ui.research-enabled=false

# Optional: Store uploaded field photos in S3 / MinIO via pure-JDK AWS SigV4
java -jar crowdos-server/target/crowdos-server-1.8.3.jar \
  --crowdos.media.storage-type=S3 \
  --crowdos.media.s3.endpoint=http://127.0.0.1:9000 \
  --crowdos.media.s3.bucket=crowdos-media \
  --crowdos.media.s3.access-key=crowdosminio \
  --crowdos.media.s3.secret-key=crowdos_minio_change_me

# Optional: Connect VLM visual pre-review (e.g. local Qwen2.5-VL or OpenAI GPT-4o-mini)
java -jar crowdos-server/target/crowdos-server-1.8.3.jar \
  --crowdos.vlm.base-url=http://127.0.0.1:8000/v1 \
  --crowdos.vlm.model=Qwen2.5-VL-7B-Instruct
```

Once started (~3 seconds), open:

- **Real-World Operations Workbench (`/`)**: `http://localhost:8080/` — global WGS84 map (OSM / Carto / Amap GCJ-02 switch), CSV/GeoJSON bulk import, custom collection form templates, dispatch diagnostics & manual assign, HITL photo review with anti-cheat badges, campaign archiving, 1-click Dataset `.zip` / Payout `.csv` export, and floating 3D **`CrowdBot`**.
- **Mobile-First Human Worker H5 (`/worker`)**: `http://localhost:8080/worker` — persistent worker account registration/login, dynamic form capture with camera-only enforcement, open hall 1-tap claim, GPS tracking, and live SSE review alerts.
- **Research Experiment Platform (`/research`)**: `http://localhost:8080/research` — isolated academic lab (**15 algorithms / 8 verified papers**, real datasets, multi-seed benchmarks, 7-dimension sweeps, Geo-DP & Stackelberg/Myerson audits, statistical significance & LaTeX/BibTeX/SVG export).
- **OpenAPI 3.0.3 Specification**: `http://localhost:8080/api/v1/openapi.json`
- **Actuator Health & Prometheus Metrics**: `http://localhost:8080/actuator/health` · `http://localhost:8080/actuator/prometheus`
- **Live SSE Event Stream**: `http://localhost:8080/api/v1/events/stream`

### 2. Launch Campus Field Mode (1-Click Local HTTPS + Embedded H2 + Passcode)

Mobile browsers require **HTTPS (Secure Context)** outside `localhost` to unlock real GPS and camera APIs. CrowdOS ships 1-click JDK `keytool` scripts that automatically mint a LAN-IP SAN self-signed PKCS12 certificate:

```bash
# Windows
crowdos-server\bin\start-server-https.cmd --port 8443 --storage H2 --passcode NWPU2026

# Linux / macOS
./crowdos-server/bin/start-server-https.sh --port 8443 --storage H2 --passcode NWPU2026
```

Then open `https://<LAN_IP>:8443/`, click **`QR Join`** to display the offline ISO/IEC 18004 SVG QR code (`GET /api/v1/system/qr.svg`), and onboard smartphones over Wi-Fi or a mobile hotspot. See [docs/FIELD_DEPLOY_GUIDE.md](docs/FIELD_DEPLOY_GUIDE.md).

### 3. CLI, Live Server Bridge & Stdio MCP Server

```bash
# Inspect all 15 algorithms and verified @PaperReference citations
./crowdos-cli/bin/crowdos algo list --papers --format md

# One-click 6-scenario x 15-algorithm paper reproduction pack (LaTeX + BibTeX + SVG + p-values)
./scripts/paper/run_paper_experiments.sh --seeds 5 --seed 42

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
java -jar crowdos-cli/target/crowdos-cli-1.8.3.jar mcp
```

### 4. Maven Dependency (Embed `crowdos-kernel` or `crowdos-spring-boot-starter`)

`crowdos-kernel` is published on Maven Central (v`1.0.4` for JDK 8; build `1.8.3` locally from this JDK 17 reactor):

```xml
<dependencies>
    <dependency>
        <groupId>cn.crowdos</groupId>
        <artifactId>crowdos-kernel</artifactId>
        <version>1.8.3</version>
    </dependency>
</dependencies>
```

When building from this reactor, add `crowdos-spring-boot-starter` for zero-config Spring Boot 3.3.x auto-wiring (`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`) of `CrowdKernel`, `KernelEventBus`, optional `ALGO` REST endpoints, `DataService` repositories (`MEMORY` / `JSON` / `H2`), and `CrowdOSPluginSupport`.

---

## 8-Module Architecture, Vue 3 Frontend & Open SDKs

The Maven reactor (`pom.xml` parent + 7 Java 17 child modules = **8 Maven reactor modules**), paired with `crowdos-web/`, `sdk/`, `mobile/`, `crowdos-plugin/`, `crowdos-slm/`, and `scripts/`, provides an end-to-end open crowdsensing ecosystem:

![CrowdOS Framework](https://raw.githubusercontent.com/crowdosNWPU/CrowdOS/main/src/site/resources/images/FrameWork.png)

| Module / Directory | Artifact ID | Role & Key Capabilities |
|---|---|---|
| `pom.xml` | `cn.crowdos:CrowdOS` | Multi-module Maven reactor parent (Java 17 LTS, Spring Boot `3.3.6`, JUnit 5) |
| `kernel/` | `crowdos-kernel` | Core `CrowdKernel`, constraint/condition double dispatch, `@ability` reflection, `AlgoFactoryProvider` SPI, `@PaperReference`, `NodeType` / `NodeCapabilityCondition` / `HeterogeneousNodeConstraint`, `PrivacyLocationConstraint` (Geo-DP), `TaskSubmission` (HITL review, sensor readings, gold-standard scores), `KernelEventBus`, 5 built-in algorithms |
| `DataService/` | `crowdos-dataservice` | `Task`/`Participant`/`Submission` repositories (In-Memory & atomic JSON), TRO quality evaluators (`majority`, `truth-discovery`, `outlier-mean`), `QualityFeedbackService` credibility closed loop, `SensorPipelineService` |
| `ALGO/` | `crowdos-aaas` | **8 verified `@PaperReference` SPI algorithms** (6 NWPU + `CCS_TA` [UbiComp 2015] + `iCrowd` [IEEE TMC 2016]) + 2 M5 SPI extensions (`HeteroCollab`, `StackelbergIncentive`), `AlgorithmCatalog`, `StackelbergIncentiveMechanism`, `IncentiveEvaluator` (IR/IC audit), AaaS REST (`/api/v1/algorithms`, `/api/v1/assign`, `/api/v1/auction/settle`, `/api/v1/auction/stackelberg`) |
| `SimulationSystem/` | `crowdos-simsys` | 6 seeded synthetic presets (`CAMPUS_MCS`..`HETERO_COLLAB`), GeoLife/Foursquare/Taxi real dataset adapters + built-in samples, discrete-time & HMT/Geo-DP/incentive `SimulationEngine`, `MultiSeedBenchmarkRunner`, `StatisticalSignificanceAnalyzer` (paired *t*-test / Wilcoxon / Cohen's *d*), `PaperReproRunner`, 7-dimension `ParameterSweepRunner`, LaTeX / BibTeX / Okabe-Ito SVG exporters |
| `crowdos-spring-boot-starter/` | `crowdos-spring-boot-starter` | Zero-config Spring Boot 3.3.x auto-configuration (`crowdos.*` properties incl. `MEMORY`/`JSON`/`H2`/`POSTGRES`), optional `ALGO` & `DataService` wiring, `CrowdOSPluginSupport` SPI validation SDK |
| `crowdos-cli/` | `crowdos-cli` | Executable Fat JAR (`crowdos-cli-1.8.3.jar`) with deterministic CLI (`algo`, `sim`, `task`, `data`, `plugin`, `live`), interactive `agent` with task memoization, `LiveServerHttpClient`, and **11-tool Stdio MCP Server** |
| `crowdos-server/` | `crowdos-server` | All-in-one executable Fat JAR (`crowdos-server-1.8.3.jar`) with modular 10-delegate domain services & JDBC repositories, **4-role bilateral `MEMBER` RBAC + `TaskOwnershipGuard` + Soft-Delete Recycle Bin + Global Audit Logs + Auto-Sandbox**, **AES-256-GCM worker payout profiles, electronic wallet & withdrawals, 3 financial CSV templates (`STANDARD`/`CAMPUS_HR`/`ALIPAY_BATCH`), payment receipts, pluggable `PayoutGatewayProvider` Java SPI (`MANUAL_OFFLINE`/`MOCK_SANDBOX`/`ALIPAY_SANDBOX`) & 4-guard `PayoutRiskGuard`**, Field-to-Dataset 5-format exporter (`STANDARD`/`YOLO`/`COCO`/`HUGGINGFACE`/`GEOPACKAGE`), 2D bbox annotation & two-stage QA + worker appeal engine, participant eviction, online task editing & batch actions, runtime RBAC toggle, built-in demo seed/clear, Spring Boot Actuator/Prometheus, token-bucket rate limiting & security headers, HikariCP PostgreSQL / embedded H2 **Schema v9 (21 tables)**, Multi-Workspace & Scoped API Keys, pure-JDK AWS SigV4 S3/MinIO media storage, Gold Standard & `WorkerTier` gating, conditional `visibleWhen` forms, TRAF/IRM/SLA/IDW Paper OS engines, HITL/VLM review, 12-tool `CrowdBot` AI Guide & bundled Vue 3 SPA |
| `crowdos-web/` | *(Vue 3 / TS SPA)* | Production **Vue 3 + TypeScript + Vite 5 + Pinia + Naive UI + Tailwind CSS + Lucide Icons + Leaflet** SPA compiling directly into `crowdos-server/src/main/resources/static/` (v1.8.3 Recycle Bin, Global Audit Logs, Payout Center with QR/receipt/SPI execution, `/worker` Electronic Wallet & QR upload, Auto-Sandbox banner, 4-role RBAC matrix, equal-height Ops map/task list, global WGS84 Research map & `中 / EN` i18n) |
| `sdk/` | *(Python & TS SDKs)* | Official zero-dependency **[Python SDK (`sdk/python`, `crowdos-sdk` 1.8.3)](sdk/python/README.md)** (pure Python 3.9+ stdlib, 13 unittest cases) and **[TypeScript SDK (`sdk/typescript`, `@crowdos/sdk` 1.8.3)](sdk/typescript/README.md)** (universal `fetch` ESM, Node 18+) covering **46 endpoints** (M15 Recycle Bin/Audit Logs/Auto-Sandbox + M16 Wallet/Payout Profiles/Withdrawals/SPI Gateways/3-Template CSV + all Field-to-Dataset & Ops routes) |
| `mobile/` | *(Native Containers)* | Decoupled mobile wrapper templates: **[Capacitor 6 Android & iOS (`mobile/capacitor`)](mobile/capacitor/README.md)** and **[WeChat Mini Program `<web-view>` (`mobile/wechat-miniprogram`)](mobile/wechat-miniprogram/README.md)** for packaging `/worker` |
| `crowdos-plugin/` | *(AI Plugin Bundle)* | Antigravity / Claude Code / Cursor plugin package (`plugin.json`, `mcp_config.json`, `SKILL.md`, `agents/crowdos-researcher.md`, `rules/AGENTS.md`, `install-local.{ps1,sh}`). See [crowdos-plugin/README.md](crowdos-plugin/README.md) |
| `crowdos-slm/` | *(Python 3.10 SLM & RAG)* | Standalone domain small language model, **`CrowdOS-VLM v2`** multimodal UI/VLM trainer, verified arXiv MCS corpus collector, `bge-m3` + BM25 Hybrid RAG, OpenAI-compatible RAG proxy & benchmarks (zero intrusion into the Java 17 Maven reactor). See [crowdos-slm/README.md](crowdos-slm/README.md) |
| `scripts/` & `deploy/` | *(Release, E2E, Paper & Ops)* | Cross-platform release builders (`build-release.{ps1,sh}` → `dist/crowdos-1.8/`), **29-item Chrome CDP E2E** (`scripts/e2e`), 500w/200t load suite (`scripts/perf`), 1-click paper repro pack (`scripts/paper`), automated backup/restore (`backup-crowdos.*`, `restore-crowdos.*`), Caddy TLS, Prometheus & 11-panel Grafana dashboard |

---

## What's New in v1.8.3 (Bilateral RBAC Governance, Recycle Bin, Audit Logs, Worker Wallet & Pluggable Payout Gateway SPI)

**CrowdOS v1.8.3** combines **Milestone 15 (Platform Governance, Bilateral RBAC, Recycle Bin, Audit Logs & Public Auto-Sandbox)** and **Milestone 16 (Compliant Payout Closure, Worker Electronic Wallet & Pluggable Payment Gateway SPI)** on top of idempotent **Schema v9 (21 tables)** with full Python/TypeScript SDK parity (**46 endpoints**):

- **Bilateral 4-Role RBAC (`MEMBER`), Ownership Guard & Anti-Self-Claim (M15)**:
  - Upgrades RBAC to 4 roles (`ADMIN` / `REVIEWER` / `MEMBER` / `WORKER`) with runtime toggle `allowMemberSelfPublish` in `PUT /api/v1/auth/settings` and 4-column permission matrix in `AuthSecurityModal.vue`.
  - Every created task stamps `creatorUserId` & `creatorDisplayName`. `TaskOwnershipGuard` strictly blocks non-owner non-`ADMIN` `PUT`/`DELETE`/review/dispatch/close calls with `HTTP 403 FORBIDDEN_NOT_OWNER`, and rejects workers claiming their own tasks with `HTTP 400 SELF_CLAIM_FORBIDDEN`.
- **Submission-Safe Soft-Delete Recycle Bin & Global Audit Logs (M15)**:
  - Tasks with existing submissions or status `SUBMITTED` / `APPROVED` / `COMPLETED` reject default `DELETE` with `HTTP 409 TASK_HAS_SUBMISSIONS` unless `ADMIN` passes `?force=true`. Standard deletion soft-deletes into `GET /api/v1/tasks/trash`, restorable in 1 click via `POST /api/v1/tasks/{taskId}/restore` (`TASK_RESTORED` SSE) or permanently purged by `ADMIN` via `DELETE /api/v1/tasks/{taskId}/purge` (`TaskTrashModal.vue`).
  - Persists immutable governance events in `crowdos_audit_logs` (zero passwords/tokens/plaintext accounts), exposed via strictly read-only ADMIN endpoints `GET /api/v1/audit-logs` & UTF-8 BOM `GET /api/v1/audit-logs/export.csv` (`AuditLogModal.vue`).
- **Public Demo Auto-Sandbox (`crowdos.demo.auto-sandbox`, M15)**:
  - Optional visitor isolation (`GET /api/v1/demo/sandbox-status`, `POST /api/v1/demo/sandbox-session`) provisions per-browser `ws-guest-<8hex>` workspaces with hourly TTL cleanup and optional `crowdos.demo.lock-auth-settings=true` (`403 AUTH_SETTINGS_LOCKED`) to prevent demo cross-talk or lockout.
- **Compliant Dual-Track Payout Closure & Worker Electronic Wallet (M16)**:
  - **Encrypted Payout Profiles & QR Codes (`GET/PUT /api/v1/participants/{id}/payout-profile`)**: Workers register Alipay, WeChat QR, Campus/Bank card, or Custom accounts + client-compressed QR code images (`<= 512 KB`). Account numbers are encrypted at rest via pure-JDK **AES-256-GCM** (`crowdos_worker_payout_profiles`) and masked on all reads/logs.
  - **Mobile `/worker` Wallet & Withdrawals (`WorkerWalletPanel.vue`)**: Live breakdown of **Available to Withdraw**, **Frozen in Review**, and **Total Paid** CNY, 1-tap withdrawal requests (`POST/GET /api/v1/withdrawals`, `POST /api/v1/withdrawals/{id}/reject`), and earnings/receipt ledger with payment receipt lightbox.
  - **Admin Payout Center (`PayoutCenterModal.vue`) & 3 Financial CSV Templates**: Freeze selected pending withdrawals or unpaid approved submissions, inspect worker QR codes, attach transfer receipt screenshots (`POST /api/v1/payout-batches/{batchId}/receipt`), and export UTF-8 BOM formula-safe CSVs in **`STANDARD`**, **`CAMPUS_HR`** (university payroll), or **`ALIPAY_BATCH`** formats (`GET /api/v1/payout-batches/{batchId}/export.csv?template=...`).
  - **Pluggable `PayoutGatewayProvider` Java SPI & 4-Guard `PayoutRiskGuard`**: Discovers gateways via `META-INF/services/cn.crowdos.server.payout.spi.PayoutGatewayProvider` (`GET /api/v1/payout-gateways`), shipping zero-risk `MANUAL_OFFLINE`, deterministic `MOCK_SANDBOX` (`LOCKED -> APPROVED_FOR_PAYOUT -> PROCESSING -> PAID` with `SBX-TX-*`), and env-only `ALIPAY_SANDBOX`. Protected by 4 mandatory guards: (1) live-money requires RBAC (`403 RBAC_REQUIRED_FOR_LIVE_PAYOUT`), (2) configurable single/daily CNY caps (`400 PAYOUT_LIMIT_EXCEEDED`), (3) dual-approval (`POST .../approve`, `403 DUAL_APPROVAL_REQUIRED`), and (4) strict `idempotencyKey` replay protection (`POST .../execute`). See **[docs/PAYOUT_GATEWAY_GUIDE.md](docs/PAYOUT_GATEWAY_GUIDE.md)**.
- **Verification**: 8/8 Maven modules (**406/406 JUnit 5 tests** incl. `V183GovernanceTest`, `V183PayoutWalletTest` & Schema v8→v9 H2 reboot recovery), Python SDK **13/13 unittest** & TypeScript SDK **46/46 endpoints**, and **29/29 real-browser Chrome CDP E2E** (`pageErrors=0`, `consoleErrors=0`, `localHttpErrors=0`, `brokenImages=0`).

---

## What's New in v1.8.2 (Participant Eviction, Runtime RBAC, Global Research Map & UX Polish)

**CrowdOS v1.8.2** addresses real-world operational, governance, and global research workflows end-to-end across backend APIs, Vue 3 SPA, and both official SDKs (now **27 parity endpoints**):

- **Participant Eviction & Demo Lifecycle (`DELETE /api/v1/participants/{id}`, `POST /api/v1/demo/{seed,clear}`)**:
  - Admins can kick/remove any active human or virtual participant directly from **Workers & Leaderboard** (`?purgeProfile=true` optional), automatically releasing their unsettled tasks back to `READY`, cleaning live trajectories, preserving settled payout audit records, and notifying `/worker` gracefully via `PARTICIPANT_DELETED` SSE.
  - Added 1-click **Seed Demo Scene** (`POST /api/v1/demo/seed`) and **Clear Demo / Virtual Data** (`POST /api/v1/demo/clear`) in the Ops workbench and empty states.
- **Useful Admin Account Menu & Runtime RBAC Control Center (`PUT /api/v1/auth/settings`, `AuthSecurityModal.vue`)**:
  - Unified topbar Account & Security dropdown works in both Open Demo Mode and RBAC Mode — always exposing **User & Role Management**, **Sign Out**, and the new **RBAC Security Control Center** (`AuthSecurityModal.vue`).
  - Admins can now toggle **3-Role RBAC (`ADMIN` / `REVIEWER` / `WORKER`)** live without restarting the JAR (guarded against self-lockout until an `ADMIN` account exists), configure worker invite codes, and inspect the live role permissions matrix.
- **Equal-Height Ops Layout, Slide-Over Task Creator, Online Edit, Batch Ops & Place Search**:
  - Locked the **Global Field Map (8 col)** and **Pure Task List & Dispatch Queue (4 col)** to equal height (`items-stretch`), moving **Create Field Task** into a non-blocking right slide-over drawer (`:show-mask="false"`) so clicking the map still fills coordinates live (and fixed Naive UI `:precision="6"` coordinate strikethrough).
  - Added **Online Task Editing (`PUT /api/v1/tasks/{id}`, `TaskEditModal.vue`)**, **Batch Task Operations (`POST /api/v1/tasks/batch`: Dispatch / Close / Delete)**, **Bilingual Skill Chips** (`拍照 photo`, `噪声 noise`, ...), and **Place / Address Search** in `RealWorldMap.vue` (instant global city/campus presets + live Nominatim geocoding with offline fallback).
- **Globalized Research Workbench (`/research`)**:
  - Removed noisy hardcoded `15` count prefixes from toolbar pills and tab headers (`Multi-Seed Benchmark`, `Algorithms & Papers`).
  - Replaced NWPU-only map lock with **Auto Global WGS84 Bounds**, 5 global city/campus presets (NWPU Chang'an/Youyi, Beijing GeoLife, NYC Foursquare, Tokyo), and **Custom Region (arbitrary lat/lng + span km + "Use Current Viewport")**; neutral academic coordinate grid in 2D vector mode for non-NWPU regions; sortable benchmark table with **best-metric emerald highlight** and 1-click **Copy Markdown / CSV**.
- **Mobile Worker Map Picker, External Turn-by-Turn Navigation & `中 / EN` i18n**:
  - Upgraded `/worker` List/Map views with interactive Premise/Meituan-style bottom floating task cards and a 1-tap **External Navigation Sheet** (**Amap GCJ-02**, **Baidu Maps**, **Apple Maps**, **Google Maps**, plus copy WGS84).
  - Added reactive **`中 / EN`** bilingual UI toggle across desktop and mobile topbars (`useI18n()`).
- **Verification**: 8/8 Maven modules (**398/398 JUnit 5 tests** incl. `V182UxAndRbacTest`), Python SDK `11/11` & TypeScript SDK `27/27` endpoints, and **21/21 real-browser Chrome CDP E2E** (`pageErrors=0`, `consoleErrors=0`, `localHttpErrors=0`, `brokenImages=0`).

---

## What's New in v1.8.1 (Frontend UI/UX Overhaul v2)

**CrowdOS v1.8.1** delivers a ground-up, spacious, industry-benchmarked **Frontend UI/UX Overhaul v2** across all three web workspaces (`/`, `/worker`, `/research`) with zero breaking changes to backend REST/SSE APIs, H2/PostgreSQL Schema v8, or SDK contracts:

- **Unified Airy Design System & Silky Motion Physics (`themeOverrides.ts`, `motion.css`, `GlidingSegmented.vue`)**:
  - Defaults to a crisp, high-readability **Light Mode** (`#f6f7f9` canvas, `#ffffff` elevated cards, `#2563eb` cobalt accent) with seamless toggle to a harmonized **Charcoal Dark Mode** (`#0b0d12` / `#13161f` / `#3b82f6`) — ending the Tailwind vs. Naive UI theme mismatch.
  - Replaced 100% of raw emoji UI glyphs across `.vue` views with crisp **`lucide-vue-next`** vector icons, spring-eased transitions (`cubic-bezier(0.22, 1, 0.36, 1)`), sliding pill selectors, and `prefers-reduced-motion` support.
- **Collapsible Left Sidebar & Docked `Ask CrowdBot` (`AppShell.vue`)**:
  - Replaces crowded multi-row top navigation with a clean collapsible left sidebar (`244px ↔ 72px`) and a single 56px top bar housing Workspace Switcher, API Keys, live SSE status pill, QR Invite, `+ Create Task`, and Light/Dark toggle.
  - Relocates the floating mascot out of bottom-right form corners into a clean docked **`Ask CrowdBot`** trigger at the sidebar footer, opening the overhauled 12-tool multimodal `CrowdBotDrawer`.
- **Fulcrum Map-First Dispatch & Scale AI 3-Panel Review Studio (`OpsView.vue`, `SubmissionReviewPanel.vue`, `ImageAnnotatorCanvas.vue`)**:
  - Consolidates 11 secondary operational buttons on the map header into a single structured **`Advanced Tools` (`高级工具`)** dropdown and refreshes the 4-card KPI strip for zero truncation.
  - Upgrades HITL inspection into a full-width **Scale AI 3-panel Review & Inline 2D BBox Annotation Studio** (left submission triage queue, center live `ImageAnnotatorCanvas` with normalized bbox drawing & `Ctrl+Z` undo, right VLM/anti-cheat forensics & verdict deck) with **`A` / `R` / `J` / `K`** keyboard shortcuts.
- **Premise-Inspired Standalone Mobile Worker Shell (`/worker`)**:
  - Decouples `/worker` completely from the desktop `AppShell` into a native-feeling mobile PWA container (56px frosted-glass topbar, Wallet/Trust hero card, gliding `List / Map` segmented toggle, and fixed 3-tab bottom bar `My Tasks` / `Open Hall` / `Inbox`).
- **W&B + Kepler.gl Research Workbench (`/research`)**:
  - Eliminates multi-layer coverage circle fog on `CampusMap.vue` (rendering razor-sharp dashed rings and cyan Geo-DP perturbation vectors over crystal-clear campus tiles), adds an airy 2-row control deck, and pairs bordered algorithm chips with compact venue badges (`TMC'23`, `UbiComp'15`).
- **Verified Regression Gates**: 8/8 Maven modules (**394/394 JUnit 5 tests**), TypeScript SDK 21-endpoint smoke test, and **21/21 real-browser Chrome CDP E2E checks** (`pageErrors=0`, `consoleErrors=0`, `localHttpErrors=0`, `brokenImages=0`).

---

## What's New in v1.8.0 (Field-to-Dataset Factory, 15-Algo OS & VLM v2)

**CrowdOS v1.8.0** closes the full **Field-to-Dataset** production loop — turning raw smartphone field captures into annotated, dual-reviewed, financially reconciled, and immediately trainable AI datasets — while bundling all M11–M14 breakthroughs (`CrowdOS-VLM v2`, 12-tool plain-language CrowdBot, 15 algorithms / 8 papers + 1-click paper reproduction, and 21-item real-browser CDP E2E + 500-worker load benchmarks) on top of **Dual H2 / PostgreSQL Schema v8 (18 tables)**:

- **Zero-Dependency HTML5 Canvas 2D Bounding-Box Annotator (`ImageAnnotatorModal.vue`)**:
  - Annotate any submitted field photo directly inside the Review Workbench with pointer-drag normalized `[0, 1]` bounding boxes (`x`, `y`, `width`, `height`), live dashed preview, deterministic per-class color palette, task-level `annotationLabels` chips, `Ctrl+Z` undo, and per-box delete list persisted via `PUT /api/v1/tasks/{taskId}/submissions/{submissionId}/annotations` (`SUBMISSION_ANNOTATED` SSE).
- **Two-Stage QA Verification (`requireSecondReview`) & Worker Appeals**:
  - Tasks created with `requireSecondReview=true` route first approvals to **`PENDING_SECOND_REVIEW`** (recording `firstReviewedBy`/`firstReviewedAt` without premature reward credit) until a second reviewer completes final `APPROVED` sign-off.
  - Rejected submissions expose a 1-tap **Appeal** flow inside `/worker` (`POST /api/v1/tasks/{taskId}/submissions/{submissionId}/appeal`, `SUBMISSION_APPEALED` SSE); reviewers resolve pending appeals via `POST .../appeal/resolve` (`UPHOLD` flips to `APPROVED` and restores `+10` credibility + `WorkerTier` sync, or `DENY` with audit note, `APPEAL_RESOLVED` SSE).
- **Auditable Frozen Payout Batches (`crowdos_payout_batches`, Schema v8)**:
  - Freeze all eligible approved, unbatched submissions atomically into a `LOCKED` batch (`POST /api/v1/payout-batches`, `PAYOUT_BATCH_CREATED` SSE), stamping `payoutBatchId` onto every included submission so **double-payout is impossible** (subsequent calls with no unbatched approvals return HTTP `400`).
  - Export Excel-ready UTF-8 BOM financial reconciliation CSV (`GET /api/v1/payout-batches/{batchId}/export.csv`) and transition `LOCKED → PAID` (`POST /api/v1/payout-batches/{batchId}/mark-paid`, `PAYOUT_BATCH_PAID` SSE).
- **5-Format Training-Ready AI Dataset Exports (`AiDatasetFormatExporter`)**:
  - `GET /api/v1/campaigns/{id|current}/export/dataset.zip?format=...&onlyApproved=true&workspaceId=...` streams:
    - **`STANDARD`** — Full audit bundle (`manifest.jsonl`, `submissions.csv`, `points.geojson`, original `media/`).
    - **`YOLO`** — Ultralytics YOLOv8/v11 ready (`images/`, `labels/*.txt` normalized `class cx cy w h` with full-image fallback, `classes.txt`, `data.yaml`).
    - **`COCO`** — Valid COCO 1.0 instance bundle (`images/`, `annotations/instances.json` with pixel bboxes & categories).
    - **`HUGGINGFACE`** — Ready for 1-line `datasets.load_dataset("imagefolder", data_dir=...)` (`train/<images>`, `train/metadata.jsonl`, `README.md`).
    - **`GEOPACKAGE`** — GIS spatial package (`crowdos_field_points.geojson` RFC 7946 with annotations/AI scores/payout metadata, `images/`, `metadata.json`).
- **Python & TypeScript SDK Full Parity + Tightened Dependabot**:
  - Both **[`sdk/python`](sdk/python/README.md)** (`crowdos-sdk` 1.8.0) and **[`sdk/typescript`](sdk/typescript/README.md)** (`@crowdos/sdk` 1.8.0) add full 21-endpoint parity (`downloadDatasetZip` with `format`/`onlyApproved`/`workspaceId`, `saveAnnotations`, `submitAppeal`, `resolveAppeal`, `listPayoutBatches`, `createPayoutBatch`, `markPayoutBatchPaid`, `downloadPayoutBatchCsv`).
  - `.github/dependabot.yml` restricts automated Maven, npm, and GitHub Actions updates to compatible minor/patch and security releases (`ignore: semver-major`).
- **Bundled M11–M14 Milestones**:
  - **`CrowdOS-VLM v2`** (`90.3%` on `CrowdOS-VLM-Bench`, `96.3%` [10/10] on `CrowdOS-NL-Dispatch-Bench`, live `usedRemoteVlm=true` strict-JSON visual pre-review), **12-tool plain-language CrowdBot** (`create_task → check_available_workers → dispatch_tasks`), **15 algorithms / 8 verified `@PaperReference` papers** (`CCS_TA` [ACM UbiComp 2015] & `iCrowd` [IEEE TMC 2016]) + 1-click paper reproduction kit (`scripts/paper/run_paper_experiments.{ps1,sh}`), and **21-item Chrome CDP E2E** + **500-worker / 200-task load benchmark** (`scripts/e2e`, `scripts/perf`).

---

## What's New in v1.7.0 (Modular Architecture, Production Ops & Full CI)

**CrowdOS v1.7.0** hardens the platform for long-term open-source maintenance and unattended 24/7 cloud production deployments — slimming monolithic backend services into clean domain modules while adding observability, traffic protection, connection pooling, automated disaster recovery, and end-to-end CI/CD gates:

- **Backend Architecture Slimming (Zero API Breakage)**:
  - Decomposed `LiveCrowdServiceImpl` (**7,232 → 718 lines**, `-90%`) into a crisp facade backed by **10 cohesive domain delegates & helpers** under `cn.crowdos.server.service.domain` (`LiveRuntimeContext`, `TaskAndParticipantDelegate`, `DispatchOrchestrationDelegate`, `DispatchDiagnosticSupport`, `QualityAndReviewDelegate`, `SubmissionVerificationSupport`, `CampaignAndArchiveDelegate`, `ResearchSimulationDelegate`, `ResearchSvgSupport`, `ScenarioPresetSupport`).
  - Decomposed `H2RuntimeDatabase` (**3,416 → 530 lines**, `-84%`) into **7 dedicated JDBC persistence modules** under `cn.crowdos.server.persistence` (`JdbcConnectionManager`, `JdbcHelper`, `JdbcSchemaMigrator`, `CoreStateMediaRepository`, `CampaignReviewRepository`, `AuthFormWebhookRepository`, `PaperOsTenantRepository`).
- **HikariCP PostgreSQL Connection Pooling & DDL-Only `WRITE_DELAY=0`**:
  - `JdbcConnectionManager` wires a tuned **HikariCP** connection pool (`CROWDOS_DB_POOL_MAX_SIZE`, `CROWDOS_DB_POOL_MIN_IDLE`, `CROWDOS_DB_POOL_TIMEOUT_MS`) for external PostgreSQL 16 production deployments.
  - For embedded H2 file databases, `WRITE_DELAY=0` is scoped strictly to schema DDL migration connections so legacy database upgrades stay 100% durable while preserving fast steady-state runtime I/O.
- **Spring Boot Actuator, Micrometer Prometheus & 11-Panel Grafana Stack**:
  - Exposes `/actuator/health`, `/actuator/info`, `/actuator/metrics`, and `/actuator/prometheus` powered by `CrowdOSMetricsBinder` (`crowdos_tasks_total`, `crowdos_tasks_active`, `crowdos_participants_total`, `crowdos_participants_human`, `crowdos_submissions_total`, `crowdos_rate_limited_total`, `crowdos_uptime_seconds`).
  - Ships ready-to-run `docker compose --profile monitoring up -d` with [`deploy/prometheus/prometheus.yml`](deploy/prometheus/prometheus.yml) and an import-ready **11-panel Grafana dashboard** ([`deploy/grafana/crowdos-dashboard.json`](deploy/grafana/crowdos-dashboard.json)).
- **Token-Bucket API Rate Limiting & HTTP Security Hardening**:
  - `ApiRateLimitFilter` enforces per-client token-bucket limits across API (`600 rpm`), Auth (`60 rpm`), and Upload (`120 rpm`) buckets via `crowdos.ops.*`, emitting `X-RateLimit-Limit`, `X-RateLimit-Remaining`, and `Retry-After` on HTTP `429` while tracking rejections in `crowdos_rate_limited_total`.
  - `SecurityHeadersFilter` attaches baseline hardening headers (`X-Content-Type-Options: nosniff`, `X-Frame-Options: SAMEORIGIN`, `Referrer-Policy`, `Permissions-Policy`) across all UI, API, and Actuator responses.
- **Cross-Platform Automated Backup/Restore & 2C4G Cloud VPS Runbook**:
  - Added [`scripts/backup-crowdos.sh`](scripts/backup-crowdos.sh) / [`scripts/backup-crowdos.ps1`](scripts/backup-crowdos.ps1) (checksummed archives with `BACKUP_MANIFEST.json`, `.sha256`, optional `pg_dump`, and retention pruning) and [`scripts/restore-crowdos.sh`](scripts/restore-crowdos.sh) / [`scripts/restore-crowdos.ps1`](scripts/restore-crowdos.ps1) (with `--dry-run` pre-flight SHA-256 verification and automatic rollback backup).
  - Published the complete 2C4G Cloud VPS production deployment & operations handbook: **[docs/PRODUCTION_DEPLOY_GUIDE.md](docs/PRODUCTION_DEPLOY_GUIDE.md)**.
- **Upgraded CI/CD & Supply-Chain Security**:
  - Upgraded `.github/workflows/maven.yml` and `release.yml` to run **Python SDK `unittest`**, **TypeScript SDK `tsc --noEmit` + `smoke.mjs`**, **8-module Maven tests**, and a **live Fat JAR smoke check** verifying `/api/v1/system/health`, `/actuator/health`, and `/actuator/prometheus`.
  - Added GitHub **CodeQL** security analysis (`.github/workflows/codeql.yml` for Java & JS/TS) and weekly **Dependabot** updates (`.github/dependabot.yml` for Maven, npm, and GitHub Actions).

---

## What's New in v1.6.0 (Open Multi-Tenant OS Ecosystem)

**CrowdOS v1.6.0** transforms CrowdOS into an open, multi-tenant crowdsensing OS ecosystem ready for external apps, team isolation, object storage, and automated worker qualification — backed by dual H2 / PostgreSQL **Schema v7** (`crowdos_workspaces`, `crowdos_app_api_keys`, plus `worker_tier`, `gold_attempts`, `gold_passed`, and `workspace_id` migrations):

- **Multi-Tenant Project Workspaces (`X-CrowdOS-Workspace`)**:
  - Full workspace lifecycle API (`GET/POST /api/v1/workspaces`, `PUT/DELETE /api/v1/workspaces/{id}`, with protected `ws-default`) and top-bar workspace switcher in `/` (`WorkspaceAndApiKeysModal.vue`).
  - Strict task, snapshot, dispatch, and campaign isolation scoped by `?workspaceId=` > `X-CrowdOS-Workspace` > bound API key workspace > `ws-default` (with `workspaceId=all` wildcard for global views).
- **Scoped Developer App API Keys (`X-CrowdOS-Api-Key`)**:
  - Issue `crdos_live_*` scoped API keys (`GET/POST /api/v1/api-keys`, `PATCH/PUT /api/v1/api-keys/{id}[/toggle]`, `DELETE /api/v1/api-keys/{id}`) bound to a workspace and role (`ADMIN` / `REVIEWER` / `WORKER`).
  - Plaintext keys are displayed **once** at creation; only SHA-256 hex hashes are persisted (`@JsonIgnore keyHash`). `FieldPasscodeFilter` enforces `X-CrowdOS-Api-Key` with immediate HTTP `401` rejection for invalid/disabled/expired keys across both auth-on and auth-off deployments.
- **Official Zero-Dependency Python & TypeScript SDKs (`sdk/python`, `sdk/typescript`)**:
  - **[`sdk/python/`](sdk/python/README.md)** (`crowdos-sdk` 1.6.0, pure Python 3.9+ stdlib) and **[`sdk/typescript/`](sdk/typescript/README.md)** (`@crowdos/sdk` 1.6.0, universal `fetch` ESM) provide 14 parity methods (`health`, `listWorkspaces`, `createTask`, `dispatch`, `registerParticipant`, `submitData`, `decomposePolygon`, `downloadDatasetZip`, `downloadPayoutCsv`, `getMediaStorageStatus`, etc.) with automatic `X-CrowdOS-Api-Key` and `X-CrowdOS-Workspace` headers.
- **Pluggable S3 / MinIO Object Storage (Pure-JDK AWS SigV4)**:
  - Zero-dependency `S3MediaStorageProvider` implements AWS Signature V4 (`AWS4-HMAC-SHA256`) `PUT`/`GET`/`DELETE` alongside `LocalDiskMediaStorageProvider`, configurable via `--crowdos.media.storage-type=S3` (or `CROWDOS_MEDIA_STORAGE_TYPE=S3`) and inspectable at `GET /api/v1/system/media-storage`.
  - Ships a ready-to-run `docker compose --profile minio up -d` profile (`minio:9000` API & `:9001` Console).
- **Conditional Form Skip Logic (`visibleWhen`)**:
  - `FormFieldSpec.visibleWhen` supports 7 reactive operators (`EQUALS`, `NOT_EQUALS`, `IN`, `CONTAINS`, `GT`, `LT`, `NON_EMPTY`) configured visually in `FormTemplateDrawer.vue`, evaluated live in `/worker` (`DynamicFormRenderer.vue`), and enforced server-side in `FormTemplateService` so hidden required fields are safely skipped while visible required fields remain validated.
- **Gold Standard / Honeypot Auto-Grading & `WorkerTier` Qualification Gate**:
  - Mark tasks as `goldStandard=true` with numeric tolerance (`goldExpectedNumeric` ± `goldNumericTolerance`) or categorical ground truth (`goldExpectedCategory`) for instant auto-grading (`+3`/`-8` credibility, `GOLD_STANDARD_EVALUATED` SSE, persisted audit scores).
  - Workers automatically promote or demote across **`TRAINEE` → `VERIFIED` → `EXPERT`** (`WORKER_TIER_CHANGED` SSE), and high-stakes tasks enforce `minWorkerTier` during dispatch (`WORKER_TIER_TOO_LOW` diagnostic) and open-hall claiming (HTTP `400`).
- **Decoupled Mobile Container Templates (`mobile/capacitor`, `mobile/wechat-miniprogram`)**:
  - Package `/worker` into native Android/iOS apps via **[Capacitor 6 (`mobile/capacitor`)](mobile/capacitor/README.md)** (`sync-web.{sh,ps1}`, camera/GPS/microphone permission guides) or onboard workers inside WeChat via **[WeChat Mini Program `<web-view>` (`mobile/wechat-miniprogram`)](mobile/wechat-miniprogram/README.md)** with workspace/invite-code forwarding.

---

## What's New in v1.5.0 (Paper OS Core)

**CrowdOS v1.5.0** brings the core OS subsystems of the *IEEE TMC 2022* CrowdOS paper into production field operations — backed by dual H2 / PostgreSQL **Schema v6** (`crowdos_task_groups`, `crowdos_task_schedules`, `crowdos_task_bundles`):

- **TRAF Complex Task Auto-Decomposition & Periodic Patrol Schedules**:
  - Repaired kernel `SpatioPolygon.ComputeSubPolygon` (exact axis-aligned 4-vertex sub-polygons, negative-coordinate & concave notch handling) and wired interactive WGS84 map drawing to **Polygon Area Decomposition** (`POST /api/v1/tasks/decompose/polygon`) and **Polyline Route Segmentation** (`POST /api/v1/tasks/decompose/polyline`).
  - Live **Task Group** coverage progress bars (`GET/DELETE /api/v1/task-groups`) and **Periodic Patrol Schedules** (`GET/POST/PATCH/DELETE /api/v1/schedules`, `POST /api/v1/schedules/{id}/trigger`, 60s `@Scheduled` auto-trigger) automatically spawn recurring inspection rounds.
- **IRM Cross-Task Data Reuse & TSP Route Bundling**:
  - **Cross-Task Data Reuse** (`GET /api/v1/tasks/{id}/reusable-data`, `POST /api/v1/tasks/{id}/reuse-data`) matches fresh, approved nearby submissions across tasks by spatial radius and recency to eliminate redundant field trips while preserving full provenance (`reusedFromSubmissionId`).
  - **TSP Task Bundling** (`POST /api/v1/bundles/auto`, `POST /api/v1/bundles/{id}/claim`) clusters nearby open tasks into greedy nearest-neighbor TSP routes rendered as map polylines, enabling 1-tap whole-bundle claiming and step-by-step navigation inside `/worker`.
- **Kernel `InterruptManager` SLA Watchdog & Auto-Reassignment**:
  - Activates `CrowdKernel.getInterruptManager()` for real-world task SLA deadlines (`slaMinutes` / `expiresAt`), running a 30s automated SLA watchdog plus on-demand sweep (`POST /api/v1/tasks/sla-sweep`) and manual interrupt-and-reassign (`POST /api/v1/tasks/{id}/interrupt`, bounded by `maxReassignCount`) when tasks expire or assigned workers drop offline / low battery, emitting `TASK_INTERRUPTED` and `TASK_REASSIGNED` SSE & Webhook notifications.
- **Worker Multimodal Sensing & TRO IDW Spatial Heatmap**:
  - Mobile Worker H5 (`/worker`) adds a collapsible **Multimodal Sensing Suite** — QR/Barcode scan (`BarcodeDetector` + manual fallback), up to 15s `MediaRecorder` field audio memo, live `DeviceOrientationEvent` compass bearing, and ambient noise dB meter — persisted in `TaskSubmission.sensorReadings` and offline IndexedDB drafts.
  - Operations map (`/`) adds a toggleable **TRO IDW Spatial Heatmap** (`GET /api/v1/analytics/heatmap`) interpolating numeric & sensor metrics (`ambientNoiseDb` / `noise_db`, `pm25`, `temperature`, `lux`, `numeric`) across a configurable spatial grid with live color legend.

---

## What's New in v1.3.0 (Practical Open-Source Edition)

**CrowdOS v1.3.0** turns CrowdOS into an out-of-the-box, self-hosted tool for real field collection teams while preserving 100% compatibility with the research engine:

- **Global Real-World WGS84 Map & Meter Geofencing**: Field tasks and workers are no longer confined to the 0–100 campus simulation box. Drop pins anywhere on Earth in standard **WGS84** with exact Haversine meter geofences, browser GPS locate, coordinate jump, and 1-click base-map switching (**OpenStreetMap / Carto Light & Dark / Amap Vector & Satellite with transparent WGS84 ↔ GCJ-02 display compensation**). The 0–100 simulation canvas remains cleanly isolated inside `/research`.
- **Custom Collection Form Builder + 3 Built-In Industry Templates**: Persisted in H2 Schema v4 (`crowdos_form_templates`) with 6 field types (`PHOTO` with multi-photo limits & camera-only enforcement, `SINGLE_SELECT`, `MULTI_SELECT`, `NUMBER`, `TEXT`, `LOCATION_CHECK`). Ships 3 ready-to-use templates (**AI Physical-World Dataset**, **Facility Inspection**, **Offline POI Audit**) that can be cloned or customized visually.
- **Bulk Point Import & 1-Click Standard Deliverables Export**:
  - **Import**: Upload CSV (UTF-8 BOM tolerant, English/Chinese headers) or RFC 7946 GeoJSON with `dryRun=true` map preview, row-level error highlighting, and downloadable sample templates (`/api/v1/tasks/import-csv`, `/import-geojson`).
  - **Export**: Stream a ready-to-use **Standard Dataset `.zip`** (`README.txt`, original images under `media/<taskId>/`, `manifest.jsonl` for Label Studio / HuggingFace / Python, UTF-8 BOM `submissions.csv` for Excel, and WGS84 `points.geojson` for QGIS/Kepler.gl) plus a **Worker Payout `.csv`** sheet (`/api/v1/campaigns/{id|current}/export/{dataset.zip,payout.csv}`).
- **3-Role Lightweight RBAC (`ADMIN` / `REVIEWER` / `WORKER`) & Anti-Cheat Forensics**:
  - Zero-friction local default (`crowdos.auth.enabled=false`); enable in production for salted PBKDF2 + HS256 JWT role separation, first-boot admin wizard, persistent worker identity binding across devices/browsers, and legacy `X-CrowdOS-Passcode` compatibility.
  - Pure-JDK `ImageAntiCheatAnalyzer` computes image **SHA-256** fingerprints for cross-task duplicate photo alerts (`DUPLICATE_IMAGE`), parses raw **JPEG APP1 EXIF** (`DateTimeOriginal`, camera `Make/Model`, GPS coordinates), and flags `OUT_OF_GEOFENCE` and `STALE_PHOTO` directly in the HITL review queue and exported `manifest.jsonl`.
- **1-Command Docker Compose + Automatic Caddy HTTPS**: Modern 3-stage `Dockerfile` (Node 20 → Maven JDK 17 → non-root JRE 17 Alpine), `docker-compose.yml` with `--profile https` Caddy 2 automatic HTTPS (`deploy/Caddyfile` + `.env.example`), `CROWDOS_RESEARCH_ENABLED` feature flag, updated `CONTRIBUTING.md`, and GitHub Issue/PR templates.

---

## Production Field Ops, CrowdBot & Deep Persistence (M9 Foundation)

**CrowdOS 2.1 (Milestone 9)** transforms CrowdOS into a production-ready dual-workspace platform engineered for both real-world campus field teams and academic MCS researchers:

- **Modernized Full Stack (Stage 9A)**: Upgraded end-to-end to **JDK 17 LTS**, **Spring Boot 3.3.6** (`jakarta.*` + `AutoConfiguration.imports`), and a decoupled **Vue 3 + TypeScript + Vite + Pinia + Naive UI + Tailwind CSS** SPA bundled directly inside `crowdos-server-1.3.0.jar`.
- **Clean Dual Workspaces (`/`, `/research`, `/worker`)**:
  - **`/` Real-World Ops Workbench**: Focused exclusively on real-human field operations (4-Step Ops Ribbon, interactive NWPU Leaflet map, task creation, diagnostics, manual assignment, photo review, worker leaderboard, and campaign archiving) with zero simulation/Geo-DP/sweep clutter.
  - **`/research` Research Experiment Platform**: Dedicated academic workbench for the 13 algorithms catalog, 6 presets & real datasets, multi-seed benchmarking, 7-dimension parameter sweeps, Geo-DP privacy tradeoffs, HMT/Stackelberg IR-IC audits, persisted **Experiment History**, and LaTeX / BibTeX / SVG / AI paper analysis exports.
  - **`/worker` Mobile-First Human H5**: Smartphone-ready workflow with persistent profile (default credibility `60`), **My Tasks** (`Accept` / `Decline`), **Open Task Hall** (`1-tap Claim`), Canvas JPEG camera capture, continuous GPS tracking, and live SSE review/earnings notifications.
- **Floating 3D `CrowdBot` AI Guide Drawer**:
  - Floats gently on `/` and `/research` (`/assets/crowdbot-avatar.png`) with collapsible right-edge docking (`»` / `«`), dynamic time greeting, route-aware (`FIELD_OPS` vs `RESEARCH`) quick prompts, collapsible tool-step cards, and live dispatch diagnosis.
  - **Zero-Config `crowdos-slm` RAG Bridge**: Point `--crowdos.agent.base-url=http://127.0.0.1:8000/v1` (or `CROWDOS_AGENT_BASE_URL`) at your local `crowdos-slm` proxy (`GET /api/v1/agent/status` shows `crowdos-slm RAG 已直连`), or use the zero-network built-in 11-tool mode with zero setup.
- **Unassigned Dispatch Diagnostics, Manual Assign & Open Hall Claim**:
  - Automatic dispatch returns structured per-task diagnostics (`UnassignedDiagnostic` across 9 reason codes + per-worker `CandidateCheckDetail` pinpointing missing skills, out-of-range distance, low battery, etc.) paired with 1-click **Manual Assign** (`POST /api/v1/tasks/{id}/assign-manual`) and **Ask CrowdBot**.
  - Tasks with `openForClaim=true` appear in the worker **Open Task Hall** (`GET /api/v1/tasks/open`, `POST /api/v1/tasks/{id}/claim`), and assigned workers explicitly **Accept** or **Decline** (`POST /api/v1/tasks/{id}/respond`).
- **3-Mode Task Verification & Human-in-the-Loop (HITL) Photo Review**:
  - **`MANUAL_REVIEW`** (default for photo/field tasks): Submissions enter `PENDING_REVIEW` with automatic distance calculation and red `distanceWarning` alerts for out-of-radius uploads. Admins review original photos inline, **Approve** or **Reject** (`POST /api/v1/tasks/{id}/submissions/{subId}/review` with exact reason & optional credibility delta, keeping the task open for resubmission), and explicitly **Settle & Pay Rewards** (`POST /api/v1/tasks/{id}/settle`) or **Close** (`POST /api/v1/tasks/{id}/close`).
  - **`TRO_CONSENSUS`**: Decoupled **Preview Truth** (`POST /api/v1/tasks/{id}/evaluate` with `previewOnly=true`) computes truth estimates and worker reliability weights without mutating or prematurely closing the task.
  - **`AUTO_RULE`**: Automatic acceptance for routine telemetry tasks.
- **Deep H2 v3 + Disk Media + Campaign Archiving**:
  - Default **H2 Schema v3** (`crowdos_campaigns`, `crowdos_worker_profiles`, `crowdos_submission_reviews`, `crowdos_experiment_runs`, `crowdos_media`, `crowdos_trajectories`, `crowdos_runtime_snapshot`) stores original photos physically on disk under `${crowdos.storage-dir}/media/` with path-traversal protection and seamless stop/restart recovery.
  - **`Archive & Start New Campaign`** (`POST /api/v1/campaigns/archive-and-new`) safely freezes completed campaigns (tasks, original disk photos, review audit logs, reward payouts) into permanent history while preserving human worker profiles, cumulative credibility, and earnings across campaigns.

---

## 15 Built-in & SPI Algorithms

CrowdOS ships **15 ready-to-run algorithms** discoverable at runtime via `kernel.getRegisteredAlgorithms()` and `GET /api/v1/algorithms`. Academic citations are strictly grounded: **only the 8 verified `@PaperReference` algorithms** carry paper metadata, while built-in kernel baselines and M5 SPI extensions are explicitly labeled without fabricated venues.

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
| 12 | `CCS_TA` | SPI · MCS Paper | Leye Wang, Daqing Zhang, Animesh Pathak, Chao Chen, Haoyi Xiong, Dingqi Yang, Yasha Wang (*ACM UbiComp 2015*) | Quality-guaranteed compressive crowdsensing task allocation minimizing sensing cost under spatial correlation recovery |
| 13 | `iCrowd` | SPI · MCS Paper | Haoyi Xiong, Daqing Zhang, Guanling Chen, Leye Wang, Vincent Gauthier, Laura E. Barnes (*IEEE TMC 2016*) | Near-optimal *k*-depth probabilistic piggyback crowdsensing task allocation under budget and worker capacity limits |
| 14 | `HeteroCollab` | SPI Extension (CrowdOS 2.0) | Non-paper SPI extension (M5) | Human-UAV-Vehicle collaborative scheduler optimizing travel time, battery safety margin, sensing coverage, reliability, and workload balance |
| 15 | `StackelbergIncentive` | SPI Extension (CrowdOS 2.0) | Non-paper SPI extension (M5) | Stackelberg budget-feasible posted-price & online dynamic budget incentive allocator paired with empirical IR/IC truthfulness auditing |

> **1-Click Paper Reproduction Kit (`scripts/paper/run_paper_experiments.{ps1,sh}`)**: Runs all 6 deterministic scenarios × 15 algorithms across 5 seeds (450 runs in ~6s) and emits LaTeX `booktabs` tables, verified BibTeX, Okabe-Ito SVG figures, and paired Student's *t*-test / Wilcoxon signed-rank / Cohen's *d* significance summaries. See **[docs/PAPER_REPRO_GUIDE.md](docs/PAPER_REPRO_GUIDE.md)**.
>
> **Real-Browser CDP E2E & Load Benchmarks**: Zero-dependency Chrome CDP suite (`scripts/e2e/browser_e2e_suite.mjs`, **21/21 PASS** across `/`, `/worker`, `/research`, and CrowdBot with 0 console/HTTP errors) and reproducible 500-worker + 200-task + 500 GPS + 20 SSE load suite (`scripts/perf/load_test_500w_200t.mjs`, `1,007.8` worker RPS, `177.1ms` 500×200 dispatch, `0` 5xx). See **[docs/PERFORMANCE_BENCHMARK.md](docs/PERFORMANCE_BENCHMARK.md)**.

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

`crowdos-mcp` (`java -jar crowdos-cli/target/crowdos-cli-1.8.2.jar mcp`) exposes **11 Stdio JSON-RPC 2.0 tools** — the 8 core research/simulation/quality/plugin tools plus **3 live server bridge tools**:

- `crowdos_live_snapshot` — query health or full live snapshot from a running `crowdos-server` (`CROWDOS_SERVER_URL` / `CROWDOS_SERVER_PASSCODE`).
- `crowdos_live_action` — invoke live actions (`load_preset`, `create_task`, `spawn_workers`, `select_algorithm`, `dispatch`, `step`, `reset`, `configure_privacy`, `evaluate_incentives`, `privacy_tradeoff`, `agent_chat`).
- `crowdos_analyze_experiment` — generate grounded CN/EN Markdown + LaTeX Discussion analysis via the live server (with deterministic offline fallback when `payload` is provided).

Installation for Antigravity, Claude Code, and Cursor: **[crowdos-plugin/README.md](crowdos-plugin/README.md)**.

### 4. Local Cross-Platform Release Packaging (`scripts/build-release.{ps1,sh}`)

Assemble a self-contained, checksum-verified release folder in `dist/crowdos-1.8/` (gitignored):

```powershell
# Windows PowerShell 5.1+ (use -NoCleanCli when crowdos-mcp locks crowdos-cli-1.8.2.jar)
powershell -ExecutionPolicy Bypass -File .\scripts\build-release.ps1 -NoCleanCli -SkipTests
```

```bash
# Linux / macOS (Bash 3.2+)
./scripts/build-release.sh --skip-tests
```

Produced bundle layout:

```text
dist/crowdos-1.8/
├── crowdos-server-1.8.2.jar      # All-in-one Spring Boot 3.3.6 live server + Vue 3 SPA
├── crowdos-cli-1.8.2.jar         # CLI + interactive agent + 11-tool MCP server
├── crowdos-plugin-1.8.zip        # Cross-platform Antigravity / MCP plugin archive
├── bin/                          # start-server.{cmd,sh}, start-server-https.{cmd,sh}, crowdos{,.cmd}
├── docs/                         # DATASETS_GUIDE.md, FIELD_DEPLOY_GUIDE.md, PLUGIN_GUIDE.md, PRODUCTION_DEPLOY_GUIDE.md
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

### `CrowdOS-VLM v2` Multimodal UI Guide, Plain-Language Task Dispatch & Remote VLM Pre-Review (`Qwen2-VL-7B-Instruct` + `bge-m3`, Single RTX 3090)

Building on `CrowdOS-SLM`, **`CrowdOS-VLM v2`** (`1,720` unified train / `148` val, `365`-doc `bge-m3` Hybrid RAG, BF16 ViT + 4-bit NF4 LLM, `peak VRAM 16.46 GiB`, `eval_loss 0.4057`, `perplexity 1.5003`) adds live `v1.7+` UI screenshot comprehension, native plain-language task dispatch + worker pre-check (`12`-tool CrowdBot), and strict-JSON `VlmVisualReviewService` field-photo pre-review ([`crowdos-slm/reports/crowdos_vlm_bench_report.md`](crowdos-slm/reports/crowdos_vlm_bench_report.md)):

| Evaluation Suite | Base (`Qwen2-VL-7B`) | `CrowdOS-VLM v2` | Key Highlights |
|---|---:|---:|---|
| **`CrowdOS-VLM-Bench`** (24 unseen `v1.7+` UI shots, 0 leaks) | 63.2% (9/24) | **90.3% (19/24, `sft`)** / 83.3% (`sft_rag`) | **100.0% anti-hallucination (4/4)**, **93.3%** full-page, **85.0%** red-box focus |
| **`CrowdOS-NL-Dispatch-Bench`** (10 unseen plain-language prompts, 0 leaks) | 75.7% (4/10) | **96.3% (10/10, `sft_rag`)** | **100.0% pass rate**, **100.0% tool-JSON valid**, **100.0% tool-name accuracy** |
| **Pure-Text `CrowdOS-Bench` Retention** (60 items, `sft_rag`) | — | **83.7% (50/60)** | **100.0% tool-JSON valid (12/12)**, strong academic/CLI/REST retention |
| **Live Full-Stack Tunnel E2E** (`crowdos-server` ↔ `rag_openai_proxy`) | — | **4/4 PASS** | `usedLlm=true` NL dispatch (`create_task → check_available_workers → dispatch_tasks`), **`usedRemoteVlm=true`** strict JSON pre-review (`5.77 s`), unseen modal Q&A & non-CrowdOS refusal |

Full setup, training, evaluation, and CrowdBot / VLM integration instructions: **[`crowdos-slm/README.md`](crowdos-slm/README.md)**.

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

If you use CrowdOS or any of its 8 verified paper-backed algorithms in your research, please cite the CrowdOS platform and the corresponding verified publication(s) below (identical to the output of `BibTexExporter`):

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

@inproceedings{wang2015_ccsta,
  author    = {Leye Wang and Daqing Zhang and Animesh Pathak and Chao Chen and Haoyi Xiong and Dingqi Yang and Yasha Wang},
  title     = {{CCS-TA: Quality-Guaranteed Online Task Allocation in Compressive Crowdsensing}},
  booktitle = {ACM UbiComp},
  year      = {2015},
  note      = {CrowdOS algorithm: CCS\_TA}
}

@article{xiong2016_icrowd,
  author    = {Haoyi Xiong and Daqing Zhang and Guanling Chen and Leye Wang and Vincent Gauthier and Laura E. Barnes},
  title     = {{iCrowd: Near-Optimal Task Allocation for Piggyback Crowdsensing}},
  journal   = {IEEE TMC},
  year      = {2016},
  note      = {CrowdOS algorithm: iCrowd}
}
```

---

## Documentation, Community & License

- **Guides**:
  - **[Compliant Worker Payouts, Campus Payroll & Pluggable Gateway SPI Guide (v1.8.3)](docs/PAYOUT_GATEWAY_GUIDE.md)**
  - **[Production 2C4G Cloud VPS Deployment & Ops Runbook (v1.7.0)](docs/PRODUCTION_DEPLOY_GUIDE.md)**
  - **[One-Click Paper Experiment Reproduction & Statistical Significance Guide](docs/PAPER_REPRO_GUIDE.md)**
  - **[Real-Browser CDP E2E & 500-Worker / 200-Task Load Benchmark Report](docs/PERFORMANCE_BENCHMARK.md)**
  - [Official Python SDK (`crowdos-sdk`)](sdk/python/README.md) · [Official TypeScript SDK (`@crowdos/sdk`)](sdk/typescript/README.md)
  - [Capacitor 6 Native Android/iOS Wrapper](mobile/capacitor/README.md) · [WeChat Mini Program Wrapper](mobile/wechat-miniprogram/README.md)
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
