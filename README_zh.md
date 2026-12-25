[![License](https://img.shields.io/github/license/crowdosNWPU/CrowdOS)](https://www.apache.org/licenses/LICENSE-2.0)
[![Build](https://img.shields.io/github/actions/workflow/status/crowdosNWPU/CrowdOS/maven.yml?branch=main)](https://github.com/crowdosNWPU/CrowdOS/actions)
[![Issues](https://img.shields.io/github/issues/crowdosNWPU/CrowdOS)](https://github.com/crowdosNWPU/CrowdOS/issues)
[![Forks](https://img.shields.io/github/forks/crowdosNWPU/CrowdOS?style=social)](https://github.com/crowdosNWPU/CrowdOS/network/members)
[![Stars](https://img.shields.io/github/stars/crowdosNWPU/CrowdOS?style=social)](https://github.com/crowdosNWPU/CrowdOS/stargazers)

[English](README.md) | **简体中文**

<p align="center">
  <img src="https://raw.githubusercontent.com/crowdosNWPU/CrowdOS/main/src/site/resources/images/CrowdOSlogo.png" alt="CrowdOS Logo" width="420" />
</p>

# CrowdOS 1.8.3

**CrowdOS** 是由**西北工业大学（NWPU）CrowdOS 课题组**发起、已加入**开放原子开源基金会（OpenAtom Foundation）**的**开源自托管 AI 原生物理世界众包采集与实景数据集工厂（Field-to-Dataset）**及泛在移动群智感知（MCS）操作系统。

围绕 **「一核两用」** 定位打造（忠于 *IEEE TMC 2022* 原始操作系统分层架构）：
1. **开箱即用实景数据集工厂与开放生态层（主产品 `/`、`/worker`）**：1 分钟 `docker compose up` 或单 JAR 启动即可完成物理世界数据**双边发单 → 采集 → 2D 标注 → 双审质检 → 工人申诉 → 电子钱包提现 → 合规发钱/回执 → 一键导出可训练 AI 数据集**全闭环——内置 **4 角色双边开放众包 RBAC（`ADMIN` / `REVIEWER` / `MEMBER` / `WORKER`）与任务归属权/防自接单防线**、**防销毁保护与软删除回收站（Recycle Bin）**、**不可变全局操作审计日志（`crowdos_audit_logs` + UTF-8 BOM CSV）**、**公网访客自动隔离沙盒（`ws-guest-*`）**、**AES-256-GCM 静态加密工人收款档案与收款码**、**移动端 `/worker` 电子钱包与提现申请**、**结算与支付中心（3 套财务 CSV 模板 `STANDARD` / `CAMPUS_HR` / `ALIPAY_BATCH` + 打款凭证绑定 + 可插拔 `PayoutGatewayProvider` Java SPI 网关 `MANUAL_OFFLINE` / `MOCK_SANDBOX` / `ALIPAY_SANDBOX` + 4 重 `PayoutRiskGuard` 风控护栏）**、零依赖 **HTML5 Canvas 2D 框选标注器**、**双级复核质检（`PENDING_SECOND_REVIEW`）**、**外业工人驳回申诉与仲裁恢复闭环**、**5 格式训练就绪 AI 数据集导出（`STANDARD` / `YOLO` / `COCO` / `HUGGINGFACE` / `GEOPACKAGE`）**、**双 H2 / PostgreSQL 16 Schema v9（21 表）**、**官方零依赖 Python & TypeScript SDK（46 接口全对等）**、**模块化生产后端架构**（`LiveCrowdServiceImpl` 拆分为 10 个领域委托；`H2RuntimeDatabase` 拆分为独立 JDBC 仓储）、**Spring Boot Actuator + Prometheus（`/actuator/prometheus`）+ 11 面板 Grafana 看板（`--profile monitoring`）**、**令牌桶 API 限流与 HTTP 安全头**、**跨平台自动备份恢复脚本**、**多租户工作空间（`X-CrowdOS-Workspace`）与开放 API Key（`crdos_live_*`）**、**纯 JDK AWS SigV4 S3/MinIO 对象存储（`--profile minio`）**、**条件跳题表单（`visibleWhen`）**、**暗桩题自动评分与 `WorkerTier` 门槛准入**、**全球 WGS84 地图**（OSM / Carto / 高德自动纠偏）、**TRAF 多边形/路线自动拆单与周期巡检**、**IRM 跨任务复用与 TSP 顺路打包**、**内核 `InterruptManager` SLA 看门狗**、**离线 PWA 工人端（`/worker`）与多模态传感采集**、**VLM 视觉预审**、**多渠道 Webhook**、**Caddy 自动 HTTPS** 及 **12 工具悬浮 3D `CrowdBot`**（一句大白话建单预检工人并下发 + 截屏看图讲解）。
2. **开发者与科研引擎层（`crowdos-kernel`、`crowdos-spring-boot-starter`、`/research`）**：基于 **JDK 17 + Spring Boot 3.3.6** 的可嵌入任务调度与质检底座，提供 OpenAPI 3.0.3、**15 项内置与 Java SPI 算法**（含 **8 项已核验顶刊顶会 `@PaperReference` 论文算法**，新增 `CCS_TA` [ACM UbiComp 2015] 与 `iCrowd` [IEEE TMC 2016]）、一键**论文实验复现与统计显著性检验套件**（配对 *t* 检验 / Wilcoxon / Cohen's *d*，`scripts/paper/run_paper_experiments.{ps1,sh}`）、独立**科研实验平台（`/research`，生产可通过 `CROWDOS_RESEARCH_ENABLED=false` 隐藏）**、**11 工具 Stdio MCP Server**、**29 项真实浏览器 Chrome CDP 全链路 E2E** 与 **500 工人 / 200 任务并发压测套件**（`scripts/e2e`、`scripts/perf`），以及独立 Python 3.10 **[`crowdos-slm/`](crowdos-slm/README.md)**（**`CrowdOS-VLM v2`** 多模态小模型与 `bge-m3` 混合 RAG）。

---

## 实景界面一览

<table>
  <tr>
    <td width="50%" align="center">
      <a href="docs/images/ops-console-v18.png"><img src="docs/images/ops-console-v18.png" alt="CrowdOS v1.8.2 实景采集工作台" width="100%" /></a><br />
      <b>实景采集工作台（<code>/</code>）</b> — 地图与任务列表严格等高、非遮罩滑出式发单抽屉、地名搜索、任务编辑、运行时 RBAC 与 <code>中/EN</code>
    </td>
    <td width="50%" align="center">
      <a href="docs/images/field-to-dataset-v18.png"><img src="docs/images/field-to-dataset-v18.png" alt="CrowdOS v1.8.2 Scale AI 三栏质检与内联 2D 框选标注台" width="100%" /></a><br />
      <b>质检与内联 2D 标注台（<code>/</code>）</b> — Scale AI 风格三栏工作台、内联 HTML5 Canvas 2D 拉框、VLM 预审与 <code>A/R/J/K</code> 快捷键
    </td>
  </tr>
  <tr>
    <td width="50%" align="center">
      <a href="docs/images/research-15algos-v18.png"><img src="docs/images/research-15algos-v18.png" alt="CrowdOS v1.8.2 全球化科研实验平台" width="100%" /></a><br />
      <b>全球化科研实验平台（<code>/research</code>）</b> — 自动全球 WGS84 与自定义区域、通透 Geo-DP 矢量、可排序高亮横评表与 LaTeX/SVG
    </td>
    <td width="50%" align="center">
      <a href="docs/images/worker-mobile-v18.png"><img src="docs/images/worker-mobile-v18.png" alt="CrowdOS v1.8.2 独立移动端工人采集 PWA" width="52%" /></a><br />
      <b>独立移动端工人采集 PWA（<code>/worker</code>）</b> — 地图点选浮卡、高德/百度/Apple/Google 一键外部步行导航、双语技能与 <code>中/EN</code>
    </td>
  </tr>
</table>

---

## 目录导航

- [实景界面一览](#实景界面一览)
- [快速上手（1 分钟 Docker 或单 JAR）](#快速上手)
- [v1.8.3 双边开放众包治理、回收站/审计日志、工人电子钱包与可插拔支付网关 SPI](#v183-双边开放众包治理回收站审计日志工人电子钱包与可插拔支付网关-spi)
- [v1.8.2 参与者踢出、运行时 RBAC 中心、全球科研地图与全端细节精修](#v182-参与者踢出运行时-rbac-中心全球科研地图与全端细节精修)
- [v1.8.1 全端 UI/UX 体验焕新 v2（清爽留白、丝滑动效与行业对标工作台）](#v181-全端-uiux-体验焕新-v2清爽留白丝滑动效与行业对标工作台)
- [v1.8.0 Field-to-Dataset 数据集工厂、15 算法 OS 与 VLM v2](#v180-field-to-dataset-数据集工厂15-算法-os-与-vlm-v2)
- [v1.7.0 模块化架构瘦身、生产运维加固与全链路 CI/CD](#v170-模块化架构瘦身生产运维加固与全链路-cicd)
- [v1.6.0 开放多租户操作系统生态升级](#v160-开放多租户操作系统生态升级)
- [v1.5.0 论文级操作系统核心能力升级](#v150-论文级操作系统核心能力升级)
- [v1.3.0 核心实用化升级亮点](#v130-核心实用化升级亮点)
- [8 模块体系架构、Vue 3 前端与开放 SDK](#8-模块体系架构vue-3-前端与开放-sdk)
- [15 项内置与 SPI 算法总览](#15-项内置与-spi-算法总览)
- [科研实验与出版级导出套件（M4）](#科研实验与出版级导出套件m4)
- [人-机-物异构协同、Geo-DP 与博弈激励（M5）](#人-机-物异构协同geo-dp-与博弈激励m5)
- [校园外场真机多模态实采部署（M6）](#校园外场真机多模态实采部署m6)
- [全栈实时 AI Agent、11 工具 MCP 桥接与本地发版（M7）](#全栈实时-ai-agent11-工具-mcp-桥接与本地发版m7)
- [CrowdOS-SLM 领域小模型与群智顶刊混合 RAG（M8）](#crowdos-slm-领域小模型与群智顶刊混合-ragm8)
- [内核架构与 Spring Boot 集成](#内核架构与-spring-boot-集成)
- [学术引用](#学术引用)
- [文档索引、社区与开源协议](#文档索引社区与开源协议)

---

## 快速上手

### 方式 A：1 分钟 Docker Compose 自托管部署（推荐）

```bash
# 1. 启动 HTTP 服务（http://localhost:8080，内置 H2 Schema v9 与磁盘原图目录，无需外置数据库）
docker compose up -d

# 2. 或一键拉起 Caddy 2 自动 HTTPS（解决手机浏览器非 localhost 下调用真机 GPS 与摄像头限制）
cp .env.example .env   # 按需填写 CROWDOS_DOMAIN 与 CROWDOS_AUTH_ENABLED=true
docker compose --profile https up -d

# 3. 或启用外置 PostgreSQL 16 生产数据库
CROWDOS_STORAGE_TYPE=POSTGRES CROWDOS_DB_URL=jdbc:postgresql://postgres:5432/crowdos docker compose --profile postgres up -d

# 4. 或一键拉起 MinIO / S3 对象存储后端（9000 API / 9001 控制台）
CROWDOS_MEDIA_STORAGE_TYPE=S3 CROWDOS_MEDIA_S3_ENDPOINT=http://minio:9000 CROWDOS_MEDIA_S3_BUCKET=crowdos-media docker compose --profile minio up -d

# 5. 或一键拉起 Prometheus + 11 面板 Grafana 生产监控栈（9090 / 3000）
docker compose --profile monitoring up -d
# 完整 2C4G 云主机生产部署与备份恢复实战手册：docs/PRODUCTION_DEPLOY_GUIDE.md
```

### 方式 B：源码构建运行（JDK 17 LTS + Maven 3.9+）

- **JDK 17 LTS+**（推荐完整 JDK）
- **Maven 3.9+**（已基于 Maven 3.9.9 验证）
- **Node.js 20 LTS** *（仅需二次开发 `crowdos-web/` 前端时安装；生产静态资源已内嵌至 `crowdos-server`）*
- 无需外置 MySQL 或 Redis（默认开箱启用嵌入式 **H2 Schema v9** + 磁盘原图存储；亦支持通过 `CROWDOS_STORAGE_TYPE=POSTGRES` 切换至外置 PostgreSQL，以及通过 `--crowdos.media.storage-type=S3` 切换至 S3/MinIO 对象存储）

```bash
# （可选）重新构建 Vue 3 / TypeScript 生产前端至 crowdos-server 静态资源目录
cd crowdos-web && npm ci && npm run build && cd ..

# 在 JDK 17 下编译并测试全部 8 个 Maven 模块
mvn -B package

# 启动可执行 Fat JAR（默认启用 H2 Schema v9 + 磁盘原图存储）
java -jar crowdos-server/target/crowdos-server-1.8.3.jar

# 可选：生产业务模式（开启四角色双边 RBAC 鉴权 + 隐藏 /research 科研页签）
java -jar crowdos-server/target/crowdos-server-1.8.3.jar \
  --crowdos.auth.enabled=true \
  --crowdos.ui.research-enabled=false

# 可选：切换媒体原图存储至 S3 / MinIO（纯 JDK AWS SigV4 零依赖）
java -jar crowdos-server/target/crowdos-server-1.8.3.jar \
  --crowdos.media.storage-type=S3 \
  --crowdos.media.s3.endpoint=http://127.0.0.1:9000 \
  --crowdos.media.s3.bucket=crowdos-media \
  --crowdos.media.s3.access-key=crowdosminio \
  --crowdos.media.s3.secret-key=crowdos_minio_change_me

# 可选：接入 VLM 视觉预审（兼容本地 Qwen2.5-VL / OpenAI GPT-4o-mini）
java -jar crowdos-server/target/crowdos-server-1.8.3.jar \
  --crowdos.vlm.base-url=http://127.0.0.1:8000/v1 \
  --crowdos.vlm.model=Qwen2.5-VL-7B-Instruct
```

启动后（约 3 秒）打开浏览器访问：

- **实景采集工作台（`/`）**：`http://localhost:8080/` — 全球 WGS84 地图（OSM / Carto / 高德自动纠偏切换）、CSV/GeoJSON 批量导点、自定义表单模板库、派单诊断与手动指派、带防作弊风险标签的人工审图、场次归档、一键导出数据集 `.zip` 与劳务结算 `.csv`，以及悬浮 3D **`CrowdBot`**。
- **移动端真人采集 H5（`/worker`）**：`http://localhost:8080/worker` — 手机号/工号持久注册登录（换手机不丢任务与收益）、动态采集表单渲染与强制实拍、公开任务大厅一键抢单、真机 GPS 定位与 SSE 实时审核提醒。
- **科研实验平台（`/research`）**：`http://localhost:8080/research` — 独立学术工作台（**15 算法 / 8 篇核验顶刊顶会论文**、真实公开数据集、多种子横评、7 维扫参、Geo-DP 与博弈审计、统计显著性检验及 LaTeX/BibTeX/SVG 导出）。
- **OpenAPI 3.0.3 接口描述**：`http://localhost:8080/api/v1/openapi.json`
- **Actuator 健康检查与 Prometheus 指标**：`http://localhost:8080/actuator/health` · `http://localhost:8080/actuator/prometheus`
- **SSE 实时事件流**：`http://localhost:8080/api/v1/events/stream`

### 2. 一键启动校园外场实采模式（本地 HTTPS + 嵌入式 H2 + 外场口令）

现代移动浏览器在非 `localhost` 环境下必须使用 **HTTPS（Secure Context）** 才能调用真实 GPS 与相机 API。CrowdOS 内置一键 `keytool` HTTPS 启动脚本，自动探测局域网 IP 并签发含 SAN 扩展的自签名 PKCS12 证书：

```bash
# Windows
crowdos-server\bin\start-server-https.cmd --port 8443 --storage H2 --passcode NWPU2026

# Linux / macOS
./crowdos-server/bin/start-server-https.sh --port 8443 --storage H2 --passcode NWPU2026
```

随后在主机浏览器打开 `https://<LAN_IP>:8443/`，点击顶部 **「📷 扫码邀请真人」** 展示服务端原生离线 ISO/IEC 18004 SVG 二维码（`GET /api/v1/system/qr.svg`），采集手机接入同一 Wi-Fi 或个人热点扫码即可入网。完整指南见 [docs/FIELD_DEPLOY_GUIDE.md](docs/FIELD_DEPLOY_GUIDE.md)。

### 3. CLI 命令行、实时服务控制与 Stdio MCP Server

```bash
# 查看全部 15 项算法与已核验 @PaperReference 论文出处
./crowdos-cli/bin/crowdos algo list --papers --format md

# 一键复现 6 场景 x 15 算法论文实验包（自动生成 LaTeX / BibTeX / SVG 与 p 值显著性报告）
./scripts/paper/run_paper_experiments.sh --seeds 5 --seed 42

# 导入内置脱敏真实轨迹样本（GeoLife / Foursquare）
./crowdos-cli/bin/crowdos sim import --sample --format geolife --out geolife.json

# 执行多种子基准横评并一键导出 LaTeX booktabs 三线表
./crowdos-cli/bin/crowdos sim benchmark --algos all --dataset geolife_sample --seeds 5 --format latex --out table.tex

# 执行 Geo-DP 隐私预算 ε 敏感性扫描并导出 Okabe-Ito 误差棒 SVG 图
./crowdos-cli/bin/crowdos sim sweep --param PRIVACY_EPSILON --values 0.2,0.5,1.0,2.0 --algos T_Most,PrivacyTruthfulAuction,HeteroCollab --seeds 3 --format svg --out sweep.svg

# 通过 CLI 实时巡检与操控运行中的 crowdos-server
./crowdos-cli/bin/crowdos live status
./crowdos-cli/bin/crowdos live snapshot
./crowdos-cli/bin/crowdos live action --action load_preset --params '{"preset":"HETERO_COLLAB"}'

# 启动 11 工具 Stdio JSON-RPC 2.0 MCP Server（供 Antigravity / Claude Code / Cursor 调用）
java -jar crowdos-cli/target/crowdos-cli-1.8.3.jar mcp
```

### 4. Maven 依赖集成（嵌入式使用 `crowdos-kernel` / `crowdos-spring-boot-starter`）

`crowdos-kernel` 历史 Java 8 版本（`1.0.4`）已发布至 Maven Central；基于当前 JDK 17 多模块工程可本地安装使用 `1.8.3`：

```xml
<dependencies>
    <dependency>
        <groupId>cn.crowdos</groupId>
        <artifactId>crowdos-kernel</artifactId>
        <version>1.8.3</version>
    </dependency>
</dependencies>
```

在多模块源码工程中引入 `crowdos-spring-boot-starter` 即可通过 Spring Boot 3.3.x `AutoConfiguration.imports` 与 `crowdos.*` 属性零配置自动装配 `CrowdKernel`、`KernelEventBus`、可选 `ALGO` REST 服务、`DataService` 仓储（`MEMORY` / `JSON` / `H2`）及 `CrowdOSPluginSupport` 插件 SDK。

---

## 8 模块体系架构、Vue 3 前端与开放 SDK

项目由根聚合 POM（`pom.xml`）与 7 个 Java 17 子模块构成 **8 模块 Maven Reactor**，并配套 `crowdos-web/`（Vue 3 / TS 现代前端）、`sdk/`（官方 Python & TypeScript SDK）、`mobile/`（Capacitor & 微信小程序容器模板）、`crowdos-plugin/`（AI 插件包）、`crowdos-slm/`（领域小模型与混合 RAG）与 `scripts/`（跨平台本地发版打包脚本）：

![CrowdOS 系统框架](https://raw.githubusercontent.com/crowdosNWPU/CrowdOS/main/src/site/resources/images/FrameWork.png)

| 模块 / 目录 | Artifact ID | 核心定位与能力 |
|---|---|---|
| `pom.xml` | `cn.crowdos:CrowdOS` | 根多模块聚合 POM（Java 17 LTS、Spring Boot `3.3.6`、JUnit 5） |
| `kernel/` | `crowdos-kernel` | `CrowdKernel` 内核、Constraint/Condition 双分派、`@ability` 注解反射、`AlgoFactoryProvider` Java SPI、`@PaperReference`、`NodeType`/`NodeCapabilityCondition`/`HeterogeneousNodeConstraint`、`PrivacyLocationConstraint`（Geo-DP）、`TaskSubmission`（人工审核、多模态传感与暗桩题评分字段）、`KernelEventBus`、5 项内置内核算法 |
| `DataService/` | `crowdos-dataservice` | `Task`/`Participant`/`Submission` 仓储（内存 & 原子 JSON）、TRO 质量评估器（`majority` / `truth-discovery` / `outlier-mean`）、`QualityFeedbackService` 质量→信誉闭环、`SensorPipelineService` 传感器流水线 |
| `ALGO/` | `crowdos-aaas` | **8 项已核验 `@PaperReference` SPI 算法**（西工大团队 6 篇 + `CCS_TA` [UbiComp 2015] + `iCrowd` [IEEE TMC 2016]）+ 2 项 M5 SPI 扩展算法（`HeteroCollab`、`StackelbergIncentive`）、`AlgorithmCatalog`、`StackelbergIncentiveMechanism`、`IncentiveEvaluator`（IR/IC 真实性审计）与 AaaS REST 服务 |
| `SimulationSystem/` | `crowdos-simsys` | 6 套确定性合成预设（`CAMPUS_MCS`..`HETERO_COLLAB`）、GeoLife/Foursquare/Taxi 真实数据集适配器与内置样本、支持异构能耗/Geo-DP/博弈激励的 `SimulationEngine`、`MultiSeedBenchmarkRunner`、`StatisticalSignificanceAnalyzer`（配对 *t* 检验 / Wilcoxon / Cohen's *d*）、`PaperReproRunner`、7 维 `ParameterSweepRunner` 与 LaTeX/BibTeX/SVG 出版级导出 |
| `crowdos-spring-boot-starter/` | `crowdos-spring-boot-starter` | Spring Boot 3.3.x 零配置自动装配 Starter（`crowdos.*` 含 `MEMORY`/`JSON`/`H2`/`POSTGRES` 存储枚举）、可选 `ALGO`/`DataService` 条件装配与 `CrowdOSPluginSupport` SPI 校验工具 |
| `crowdos-cli/` | `crowdos-cli` | 可执行 Fat JAR（`crowdos-cli-1.8.3.jar`），提供确定性 CLI（`algo` / `sim` / `task` / `data` / `plugin` / `live`）、带任务记忆复用的交互式 `agent`、`LiveServerHttpClient` 与 **11 工具 Stdio MCP Server** |
| `crowdos-server/` | `crowdos-server` | 单 JAR 开箱即用实时服务端（`crowdos-server-1.8.3.jar`），含 10 领域委托模块化服务与独立 JDBC 仓储、**4 角色双边 `MEMBER` RBAC + `TaskOwnershipGuard` + 软删除回收站 + 全局操作审计日志 + 访客自动沙盒**、**AES-256-GCM 工人收款档案与电子钱包提现 + 3 套财务 CSV 模板（`STANDARD`/`CAMPUS_HR`/`ALIPAY_BATCH`）+ 付款回执 + 可插拔 `PayoutGatewayProvider` Java SPI（`MANUAL_OFFLINE`/`MOCK_SANDBOX`/`ALIPAY_SANDBOX`）与 4 重 `PayoutRiskGuard`**、Field-to-Dataset 五格式 AI 数据集导出、2D 框选标注 + 双审质检 + 工人申诉、参与者踢出、任务在线编辑与批量操作、运行时 RBAC 开关、内置示例场景灌入/清空、Spring Boot Actuator/Prometheus、令牌桶限流与安全头、PostgreSQL HikariCP / 嵌入式 H2 **Schema v9（21 表）**、多工作空间与 API Key、S3/MinIO 对象存储、暗桩题与条件表单、TRAF/IRM/SLA/IDW、HITL/VLM 审图、12 工具 `CrowdBot` 与内置 Vue 3 SPA |
| `crowdos-web/` | *(Vue 3 / TS SPA)* | 生产级 **Vue 3 + TypeScript + Vite 5 + Pinia + Naive UI + Tailwind CSS + Lucide Icons + Leaflet** 前端工程，构建直出至 `crowdos-server/src/main/resources/static/`（v1.8.3 回收站、审计日志、结算与支付中心、`/worker` 电子钱包与收款码上传、访客沙盒横幅、4 角色 RBAC 矩阵、等高地图/任务列表、全球科研地图与 `中 / EN` 双语） |
| `sdk/` | *(Python & TS SDK)* | 官方零依赖 **[Python SDK（`sdk/python`，`crowdos-sdk` 1.8.3）](sdk/python/README.md)**（纯 Python 3.9+ 标准库，13 项单测）与 **[TypeScript SDK（`sdk/typescript`，`@crowdos/sdk` 1.8.3）](sdk/typescript/README.md)**（通用 `fetch` ESM，Node 18+），全量覆盖 **46 项接口**（含 M15 回收站/审计/沙盒与 M16 钱包/收款档案/提现/SPI 网关/3 模板 CSV） |
| `mobile/` | *(原生移动容器模板)* | 独立解耦的移动端打包模板：**[Capacitor 6 Android / iOS 容器（`mobile/capacitor`）](mobile/capacitor/README.md)** 与 **[微信小程序 `<web-view>` 模板（`mobile/wechat-miniprogram`）](mobile/wechat-miniprogram/README.md)** |
| `crowdos-plugin/` | *(AI 插件包)* | 面向 Antigravity / Claude Code / Cursor 的标准 MCP 插件包（`plugin.json`、`mcp_config.json`、`SKILL.md`、`agents/crowdos-researcher.md`、`rules/AGENTS.md`、跨平台安装脚本），详见 [crowdos-plugin/README.md](crowdos-plugin/README.md) |
| `crowdos-slm/` | *(Python 3.10 SLM & RAG)* | 独立领域专属小模型、**`CrowdOS-VLM v2`** 多模态看图/审图微调与群智顶刊混合 RAG 模块（对 Java 17 主干零侵入），详见 [crowdos-slm/README.md](crowdos-slm/README.md) |
| `scripts/` & `deploy/` | *(发版、E2E、论文复现与监控)* | 跨平台发版打包器（`build-release.{ps1,sh}` → `dist/crowdos-1.8/`）、**29 项 Chrome CDP E2E**（`scripts/e2e`）、500w/200t 并发压测（`scripts/perf`）、一键论文复现包（`scripts/paper`）、自动备份恢复（`backup-crowdos.*` / `restore-crowdos.*`）、Caddy TLS、Prometheus 与 11 面板 Grafana 看板 |

---

## v1.8.3 双边开放众包治理、回收站/审计日志、工人电子钱包与可插拔支付网关 SPI

**CrowdOS v1.8.3** 合并交付 **Milestone 15（双边开放众包权限治理、回收站、审计日志与访客自动沙盒）** 与 **Milestone 16（合规收款闭环、工人电子钱包与可插拔支付网关 SPI）**，无损升级至双 H2 / PostgreSQL **Schema v9（21 表）**，双官方 SDK 同步扩充至 **46 项全对等接口**：

- **双边 4 角色开放众包 RBAC（`MEMBER`）、资源归属防线与防自接单（M15）**：
  - 角色体系由 3 角色平滑升级为 4 角色（`ADMIN` / `REVIEWER` / `MEMBER` / `WORKER`），`PUT /api/v1/auth/settings` 新增 `allowMemberSelfPublish` 一键开关，`AuthSecurityModal.vue` 呈现 4 列权限矩阵。
  - 任务自动写入 `creatorUserId` 与 `creatorDisplayName`，由 `TaskOwnershipGuard` 严格拦截非本人且非管理员的编辑/删除/派单/审核请求（返回 `HTTP 403 FORBIDDEN_NOT_OWNER`），并硬拦截发布者抢接本人任务（返回 `HTTP 400 SELF_CLAIM_FORBIDDEN`）。
- **防销毁保护、任务回收站与不可变全局操作审计日志（M15）**：
  - 已有提交或处于 `SUBMITTED` / `APPROVED` / `COMPLETED` 状态的任务默认 `DELETE` 返回 `HTTP 409 TASK_HAS_SUBMISSIONS`（仅 `ADMIN` 显式传 `?force=true` 可强删）；常规删除软删除入 `GET /api/v1/tasks/trash`，支持在 `TaskTrashModal.vue` 一键恢复（`POST /api/v1/tasks/{taskId}/restore` + `TASK_RESTORED` SSE）或由 `ADMIN` 彻底清空（`DELETE /api/v1/tasks/{taskId}/purge`）。
  - 新增 `crowdos_audit_logs` 表与非阻塞审计服务（零明文密码/Token/收款账号），提供 `ADMIN` 只读检索（`GET /api/v1/audit-logs`）与 UTF-8 BOM 防公式注入 CSV 导出（`GET /api/v1/audit-logs/export.csv`、`AuditLogModal.vue`）。
- **公网体验站访客自动隔离沙盒（`crowdos.demo.auto-sandbox`，M15）**：
  - 新增公开引导接口 `GET /api/v1/demo/sandbox-status` 与 `POST /api/v1/demo/sandbox-session`，自动为独立访客分配 `ws-guest-<8hex>` 隔离工作空间并按小时 TTL 清理；可选开启 `crowdos.demo.lock-auth-settings=true`（返回 `403 AUTH_SETTINGS_LOCKED`）防止公网演示环境被误锁。
- **合规零资金池收款闭环、电子钱包与可插拔支付网关 SPI（M16）**：
  - **AES-256-GCM 加密收款档案与收款码（`GET/PUT /api/v1/participants/{id}/payout-profile`）**：采集员可登记支付宝、微信收款码、高校学号/银行卡或自定义收款方式并上传客户端压缩收款码（`≤ 512 KB`），服务端纯 JDK **AES-256-GCM** 静态加密存库（`crowdos_worker_payout_profiles`），所有读取接口与日志严格脱敏掩码。
  - **移动端 `/worker` 电子钱包与提现（`WorkerWalletPanel.vue`）**：实时展示**可提现余额**、**审核中冻结**、**累计已到账**，支持一键发起提现申请（`POST/GET /api/v1/withdrawals`、`POST /api/v1/withdrawals/{id}/reject`）及点击放大查看管理员上传的转账回执图。
  - **管理端结算中心（`PayoutCenterModal.vue`）与 3 套财务 CSV 模板**：支持勾选待处理提现或未结算已通过提交冻结批次、查看采集员收款码、上传绑定打款回执凭证（`POST /api/v1/payout-batches/{batchId}/receipt`），以及导出 **`STANDARD`（标准对账）**、**`CAMPUS_HR`（高校劳务发放表）**、**`ALIPAY_BATCH`（支付宝企业批量付款模板）** 三套 UTF-8 BOM 财务 CSV（`GET /api/v1/payout-batches/{batchId}/export.csv?template=...`）。
  - **可插拔 `PayoutGatewayProvider` Java SPI 与 4 重 `PayoutRiskGuard` 风控护栏**：通过 `META-INF/services/cn.crowdos.server.payout.spi.PayoutGatewayProvider` 自动发现（`GET /api/v1/payout-gateways`），内置 `MANUAL_OFFLINE`、`MOCK_SANDBOX`（完整状态机 `LOCKED -> APPROVED_FOR_PAYOUT -> PROCESSING -> PAID` 与 `SBX-TX-*` 流水）及环境变量驱动的 `ALIPAY_SANDBOX`。强制执行 4 重风控护栏：① 真实资金通道必须开启 RBAC（`403 RBAC_REQUIRED_FOR_LIVE_PAYOUT`）、② 单笔/单日限额硬拦截（`400 PAYOUT_LIMIT_EXCEEDED`）、③ 双人复核审批（`POST .../approve`，`403 DUAL_APPROVAL_REQUIRED`）、④ `idempotencyKey` 全局幂等锁防重复打款（`POST .../execute`）。详见 **[docs/PAYOUT_GATEWAY_GUIDE.md](docs/PAYOUT_GATEWAY_GUIDE.md)**。
- **全量回归门禁**：8/8 Maven 模块（**406/406 JUnit 5 测试**，含 `V183GovernanceTest`、`V183PayoutWalletTest` 与 H2 Schema v8→v9 停机重启 100% 恢复）、Python SDK **13/13 单测** & TypeScript SDK **46/46 接口**、**29/29 真实浏览器 Chrome CDP E2E**（0 页面异常 / 0 控制台报错 / 0 本地 HTTP 错误 / 0 破图）。

---

## v1.8.2 参与者踢出、运行时 RBAC 中心、全球科研地图与全端细节精修

**CrowdOS v1.8.2** 围绕真实外业运维、管理员权限治理与全球科研数据集适配完成全栈打磨，双官方 SDK 同步扩充至 **27 项全对等接口**：

- **参与者踢出 / 删除与内置演示场景（`DELETE /api/v1/participants/{id}`、`POST /api/v1/demo/{seed,clear}`）**：
  - 管理员可在「采集员与榜单」直接移除任意在线真人或虚拟测试节点（支持勾选 `?purgeProfile=true` 同步清理历史档案），自动释放其名下未结单活跃任务回待派队列、清理实时轨迹、保全已结单财务审计记录，并通过 `PARTICIPANT_DELETED` SSE 通知 `/worker` 优雅退回入网页。
  - 首页空状态与 `高级工具` 内置一键 **「载入示例场景」** 与 **「清空演示/测试数据」**，既方便 3 秒演示全貌，也能一键还原干净现场。
- **Admin 账号菜单修复与运行时 RBAC 控制中心（`PUT /api/v1/auth/settings`、`AuthSecurityModal.vue`）**：
  - 重构顶栏为统一的 **账号与权限下拉菜单**：无论当前是开放演示模式还是 RBAC 保护模式，均清晰展示身份与安全状态，并始终开放 **账号与角色管理**、**安全与权限模式** 与 **退出登录**。
  - 新增 **`AuthSecurityModal.vue`**，支持管理员在页面内**免重启一键热开关三角色 RBAC（`ADMIN` / `REVIEWER` / `WORKER`）**（开启前自动校验已存在首位管理员防自锁）、配置工人邀请码，并直观展示三角色权限矩阵。
- **地图与任务列表严格等高、非遮罩抽屉发单、在线编辑、批量管理与地名搜索**：
  - 将地图（8 列）与纯任务列表（4 列）锁定为**左右严格等高**（`items-stretch` + 独立滚动），把「发布实景采集任务」拆入右侧**非遮罩滑出抽屉**（抽屉打开时仍可直接点击左侧地图实时拾取经纬度，同步修复经纬度 `:precision="6"` 横划线显示缺陷）。
  - 新增 **任务在线编辑（`PUT /api/v1/tasks/{id}`、`TaskEditModal.vue`）**、**批量管理（`POST /api/v1/tasks/batch`：批量派单/关闭/删除）**、**中英双语技能标签**（`拍照 photo`、`噪声 noise` 等）及 `RealWorldMap.vue` **地名/经纬度智能搜索**（内置全球/校园快搜 + Nominatim 在线地名检索与离线兜底）。
- **全球化科研实验地图与可排序高亮横评表（`/research`）**：
  - 清除工具栏与页签标题中冗余的固定 `15` 数字前缀（更名为 `多算法多种子横评`、`算法与论文目录`）。
  - 打破西工大单校区限制：`实景地理地图` 支持 **自动适配数据集全球 WGS84 坐标**、5 套全球城市/校园预设（西工大长安/友谊、北京海淀 GeoLife、纽约曼哈顿 Foursquare、东京）及 **自定义经纬度区域（中心点 + 跨度 km + 一键采用当前地图视野）**；非西工大区域下 2D 矢量图自动呈现干净的中性学术坐标网格；横评表新增 **点击表头排序 + 各列最优指标高亮 + 一键复制 Markdown / CSV**。
- **手机端地图点选浮卡、一键外部导航与全站 `中 / EN` 切换**：
  - `/worker`「我的任务」与「公开大厅」升级 Premise / 美团众包风格地图点选交互（点击地图标记滑出底部任务卡一键抢单/上报），并新增 **外部步行导航弹窗**（高德 GCJ-02 / 百度 / Apple Maps / Google Maps + 复制 WGS84）。
  - 桌面端与手机端顶栏均新增 **`中 / EN`** 双语实时切换（`useI18n()`）。
- **全量回归门禁**：8/8 Maven 模块（**398/398 JUnit 5 测试**，含 `V182UxAndRbacTest`）、Python SDK `11/11` 与 TypeScript SDK `27/27` 接口、**21/21 真实浏览器 Chrome CDP E2E**（0 页面异常 / 0 控制台报错 / 0 本地 HTTP 错误 / 0 破图）。

---

## v1.8.1 全端 UI/UX 体验焕新 v2（清爽留白、丝滑动效与行业对标工作台）

**CrowdOS v1.8.1** 对全部三大前端工作台（`/`、`/worker`、`/research`）进行面向清爽留白与丝滑交互的全面重构升级，借鉴国际一线众包与数据平台交互范式，**零破坏兼容**全部后端 REST/SSE 接口、双库 Schema v8 与 SDK 契约：

- **统一清爽设计体系与弹簧动效（`themeOverrides.ts`、`motion.css`、`GlidingSegmented.vue`）**：
  - 默认以高通透 **浅色模式（Light Mode）**（`#f6f7f9` 画布、`#ffffff` 卡片、`#2563eb` 钴蓝主色）首屏呈现，一键丝滑切换至同源调校的 **炭黑深色模式（Dark Mode）**（`#0b0d12` / `#13161f` / `#3b82f6`），彻底消除 Tailwind 与 Naive UI 主题割裂。
  - 全站 `.vue` 视图 100% 替换为线性矢量图标 **`lucide-vue-next`**（UI 零杂乱 Emoji），配备弹簧缓动曲线（`cubic-bezier(0.22, 1, 0.36, 1)`）、滑动胶囊切换器与 `prefers-reduced-motion` 无障碍适配。
- **可折叠左侧导航栏与侧栏固定 `Ask CrowdBot`（`AppShell.vue`）**：
  - 告别拥挤的多行顶栏，升级为可流畅折叠的左侧栏（`244px ↔ 72px`）+ 单行 56px 精简顶栏（工作空间切换、API Keys、实时 SSE 指示胶囊、扫码邀人、`+ 发布任务` 与明暗切换）。
  - 将原右下角易遮挡表单的悬浮入口迁移至左侧栏底部固定 **`Ask CrowdBot`** 入口，点击唤起全新设计的 12 工具多模态 `CrowdBotDrawer`。
- **Fulcrum 地图优先调度台 + Scale AI 三栏质检与内联 2D 标注台（`OpsView.vue`、`SubmissionReviewPanel.vue`、`ImageAnnotatorCanvas.vue`）**：
  - 将原地图顶部 11 个次级工具按钮聚合为结构化单入口 **`高级工具`** 下拉菜单，并重排 4 张顶部 KPI 卡片彻底杜绝文字截断。
  - 将人工审图升级为全宽 **Scale AI 风格三栏质检与内联 2D 框选标注台**（左侧待审队列、中间内联 HTML5 Canvas 实时拉框与 `Ctrl+Z` 撤销、右侧 VLM 评分 / 防作弊核验清单与裁决操作），支持 **`A` 通过 / `R` 驳回 / `J` / `K` 切换** 键盘快捷键。
- **借鉴 Premise 的独立移动端工人壳层（`/worker`）**：
  - 将 `/worker` 与 PC 端 `AppShell` 彻底解耦，呈现原生 App 级移动体验：56px 毛玻璃顶栏、收益/信誉 Hero 主卡片、丝滑分段滑块、完整接单任务卡与底部三栏固定导航（`我的任务` / `公开大厅` / `审核消息`）。
- **W&B + Kepler.gl 科研实验工作台（`/research`）**：
  - 根治 `CampusMap.vue` 多任务覆盖圈半透明叠加变橙的问题（密集态自动切换为通透虚线环 + 青色 Geo-DP 扰动矢量），配以清爽双行控制栏与带紧凑期刊徽标（`TMC'23`、`UbiComp'15`）的边框算法芯片。
- **全量回归门禁**：8/8 Maven 模块（**394/394 JUnit 5 测试**）、TypeScript SDK 21 接口冒烟测试与 **21/21 真实浏览器 Chrome CDP E2E 回归** 全部通过（`pageErrors=0`、`consoleErrors=0`、`localHttpErrors=0`、`brokenImages=0`）。

---

## v1.8.0 Field-to-Dataset 数据集工厂、15 算法 OS 与 VLM v2

**CrowdOS v1.8.0** 彻底打通 **外业实采 → 2D 框选标注 → 双级质检与申诉仲裁 → 冻结结算对账 → 一键导出可训练 AI 数据集（Field-to-Dataset）** 全生产闭环，并集成 M11–M14 四大工程与学术里程碑（`CrowdOS-VLM v2`、12 工具大白话 `CrowdBot`、15 算法 / 8 论文与一键论文复现包、21 项真浏览器 CDP E2E 与 500 工人压测），底层同步升级至双 H2 / PostgreSQL **Schema v8（18 表）**：

- **零依赖 HTML5 Canvas 2D 框选标注器（`ImageAnnotatorModal.vue`）**：
  - 在审图工作台直接对任意外业实景照片进行指针拖拽框选，记录归一化 `[0, 1]` 边界框（`x`、`y`、`width`、`height`），支持实时虚线预览、按类别确定性配色、任务级 `annotationLabels` 快捷类别、`Ctrl+Z` 撤销与逐框删除，持久化至 `PUT /api/v1/tasks/{taskId}/submissions/{submissionId}/annotations`（推送 `SUBMISSION_ANNOTATED` SSE）。
- **双级复核质检（`requireSecondReview`）与外业工人申诉仲裁闭环**：
  - 任务启用 `requireSecondReview=true` 后，首次审核通过流转至 **`PENDING_SECOND_REVIEW`**（记录 `firstReviewedBy`/`firstReviewedAt`，暂不计奖），须经二审终审通过方转为 `APPROVED` 并计入工人统计与等级。
  - 被驳回记录在手机端 `/worker` 显示 **「⚖️ 发起申诉」**（`POST /api/v1/tasks/{taskId}/submissions/{submissionId}/appeal`，推送 `SUBMISSION_APPEALED` SSE）；管理端支持 `POST .../appeal/resolve` 裁决（`UPHOLD` 改判通过并恢复 `+10` 信誉分与 `WorkerTier` 同步，或 `DENY` 维持驳回并记录仲裁备注，推送 `APPEAL_RESOLVED` SSE）。
- **可审计冻结结算批次（`crowdos_payout_batches`，Schema v8）**：
  - 一键将当前所有已过审未入批记录原子冻结为 `LOCKED` 结算批次（`POST /api/v1/payout-batches`，推送 `PAYOUT_BATCH_CREATED` SSE），自动回写每条提交的 `payoutBatchId` 从根源杜绝重复结算（无可冻结记录返回 HTTP `400`）。
  - 支持导出 Excel 直开无乱码的 UTF-8 BOM 财务对账单（`GET /api/v1/payout-batches/{batchId}/export.csv`）及标记已打款（`POST /api/v1/payout-batches/{batchId}/mark-paid`，状态 `LOCKED → PAID`，推送 `PAYOUT_BATCH_PAID` SSE）。
- **5 格式训练就绪 AI 数据集一键导出（`AiDatasetFormatExporter`）**：
  - `GET /api/v1/campaigns/{id|current}/export/dataset.zip?format=...&onlyApproved=true&workspaceId=...` 原生流式输出：
    - **`STANDARD`** — 标准全量审计归档包（`manifest.jsonl`、`submissions.csv`、`points.geojson`、`media/` 原图）；
    - **`YOLO`** — Ultralytics YOLOv8 / v11 解压即训包（`images/`、归一化 `labels/*.txt` 含无框全图兜底、`classes.txt`、`data.yaml`）；
    - **`COCO`** — 标准 COCO 1.0 实例标注包（`images/`、`annotations/instances.json` 像素级 bbox 与 categories）；
    - **`HUGGINGFACE`** — 兼容一行 `datasets.load_dataset("imagefolder", data_dir=...)`（`train/<images>`、`train/metadata.jsonl`、`README.md`）；
    - **`GEOPACKAGE`** — GIS 空间交付包（增强 RFC 7946 `crowdos_field_points.geojson` 含 2D 标注/AI 评分/批次号、`images/`、`metadata.json`）。
- **Python & TypeScript SDK 21 接口全对等 + Dependabot 策略收紧**：
  - **[`sdk/python`](sdk/python/README.md)**（`crowdos-sdk` 1.8.0）与 **[`sdk/typescript`](sdk/typescript/README.md)**（`@crowdos/sdk` 1.8.0）全面同步五格式数据集导出、2D 标注、申诉/裁决及结算批次 21 项接口；`.github/dependabot.yml` 屏蔽破坏性 semver-major 大版本 PR，仅自动跟踪兼容小版本与安全补丁。
- **内置 M11–M14 全量成果**：
  - **`CrowdOS-VLM v2`**（`CrowdOS-VLM-Bench` `90.3%`、`CrowdOS-NL-Dispatch-Bench` `96.3%` [10/10]、实机 `usedRemoteVlm=true` 严格 JSON 照片预审）、**12 工具大白话 `CrowdBot`**（自动串联建单 + 可用工人预检 + 派单）、**15 算法 / 8 篇核验 `@PaperReference` 论文**（新增 `CCS_TA` [ACM UbiComp 2015] 与 `iCrowd` [IEEE TMC 2016]）+ 一键论文复现包（`scripts/paper/run_paper_experiments.{ps1,sh}`），以及 **21 项 Chrome CDP E2E** 与 **500 工人 / 200 任务压测报告**（`scripts/e2e`、`scripts/perf`）。

---

## v1.7.0 模块化架构瘦身、生产运维加固与全链路 CI/CD

**CrowdOS v1.7.0** 面向长期开源社区演进与 24×7 公网云主机无人值守生产运维进行了系统性架构治理与运维加固——在 100% 保持 REST API、Schema v7 与前端零破坏兼容的前提下，将巨型核心类拆分为高内聚模块，并补齐生产监控、限流安全、数据库连接池、自动灾备与供应链 CI/CD 防线：

- **后端架构瘦身与高内聚拆分（零接口破坏）**：
  - `LiveCrowdServiceImpl` 由 **7,232 行精简至 718 行**（瘦身 `90%`），重构为清晰门面并委托给 `cn.crowdos.server.service.domain` 下 **10 个职责单一的领域组件**（`LiveRuntimeContext`、`TaskAndParticipantDelegate`、`DispatchOrchestrationDelegate`、`DispatchDiagnosticSupport`、`QualityAndReviewDelegate`、`SubmissionVerificationSupport`、`CampaignAndArchiveDelegate`、`ResearchSimulationDelegate`、`ResearchSvgSupport`、`ScenarioPresetSupport`）。
  - `H2RuntimeDatabase` 由 **3,416 行精简至 530 行**（瘦身 `84%`），拆分为 `cn.crowdos.server.persistence` 下 **7 个独立 JDBC 仓储与迁移组件**（`JdbcConnectionManager`、`JdbcHelper`、`JdbcSchemaMigrator`、`CoreStateMediaRepository`、`CampaignReviewRepository`、`AuthFormWebhookRepository`、`PaperOsTenantRepository`）。
- **PostgreSQL HikariCP 连接池与 H2 DDL 专用 `WRITE_DELAY=0`**：
  - `JdbcConnectionManager` 为外置 PostgreSQL 16 生产环境接入可调优的 **HikariCP** 连接池（`CROWDOS_DB_POOL_MAX_SIZE`、`CROWDOS_DB_POOL_MIN_IDLE`、`CROWDOS_DB_POOL_TIMEOUT_MS`）。
  - 嵌入式 H2 文件库仅在 Schema DDL 迁移连接启用 `WRITE_DELAY=0` 同步刷盘，既彻底根治跨版本升级丢表风险，又兼顾日常运行期吞吐性能。
- **Spring Boot Actuator、Micrometer Prometheus 与 11 面板 Grafana 看板**：
  - 开放 `/actuator/health`、`/actuator/info`、`/actuator/metrics` 与 `/actuator/prometheus`，通过 `CrowdOSMetricsBinder` 实时暴露业务与运维指标（`crowdos_tasks_total`、`crowdos_tasks_active`、`crowdos_participants_total`、`crowdos_participants_human`、`crowdos_submissions_total`、`crowdos_rate_limited_total`、`crowdos_uptime_seconds`）。
  - 内置 `docker compose --profile monitoring up -d` 编排、[`deploy/prometheus/prometheus.yml`](deploy/prometheus/prometheus.yml) 及开箱导入的 **11 面板 Grafana 生产看板**（[`deploy/grafana/crowdos-dashboard.json`](deploy/grafana/crowdos-dashboard.json)）。
- **令牌桶 API 限流与 HTTP 安全响应头加固**：
  - `ApiRateLimitFilter` 基于 `crowdos.ops.*` 配置按客户端 IP 对常规 API（`600 rpm`）、登录鉴权（`60 rpm`）与媒体上传（`120 rpm`）分桶限流，返回 `X-RateLimit-Limit`、`X-RateLimit-Remaining` 并在超限时返回 HTTP `429` + `Retry-After` 同时累加 `crowdos_rate_limited_total`。
  - `SecurityHeadersFilter` 为全站 UI、REST API 与 Actuator 响应统一附加安全加固头（`X-Content-Type-Options: nosniff`、`X-Frame-Options: SAMEORIGIN`、`Referrer-Policy`、`Permissions-Policy`）。
- **跨平台自动备份恢复脚本与 2C4G 云主机生产部署实战手册**：
  - 新增 [`scripts/backup-crowdos.sh`](scripts/backup-crowdos.sh) / [`scripts/backup-crowdos.ps1`](scripts/backup-crowdos.ps1)（支持 H2/媒体/状态快照与可选 `pg_dump`、生成 `BACKUP_MANIFEST.json` 与 `.sha256` 校验并按保留份数自动轮转清理）及 [`scripts/restore-crowdos.sh`](scripts/restore-crowdos.sh) / [`scripts/restore-crowdos.ps1`](scripts/restore-crowdos.ps1)（支持 `--dry-run` 演练与自动回滚留档）。
  - 发布面向低成本 2 核 4G 云主机的全链路生产部署与灾备运维手册：**[docs/PRODUCTION_DEPLOY_GUIDE.md](docs/PRODUCTION_DEPLOY_GUIDE.md)**。
- **全链路 CI/CD 门禁与供应链安全升级**：
  - 升级 `.github/workflows/maven.yml` 与 `release.yml`：自动执行 **Python SDK `unittest`**、**TypeScript SDK `tsc --noEmit` + `smoke.mjs`**、**8 模块 Maven 测试** 以及 **实机 Fat JAR 冒烟验收**（拉起可执行 JAR 验证 `/api/v1/system/health`、`/actuator/health` 与 `/actuator/prometheus`）。
  - 新增 GitHub **CodeQL** 静态安全扫描工作流（`.github/workflows/codeql.yml`，覆盖 Java 与 JS/TS）及每周自动依赖更新配置 **Dependabot**（`.github/dependabot.yml`，覆盖 Maven、npm 与 GitHub Actions）。

---

## v1.6.0 开放多租户操作系统生态升级

**CrowdOS v1.6.0** 将平台从单项目工具演进为面向团队与外部应用集成的**开放多租户群智操作系统生态**，底层同步升级至双 H2 / PostgreSQL **Schema v7**（新增 `crowdos_workspaces`、`crowdos_app_api_keys`，并在 `crowdos_worker_profiles` 与 `crowdos_campaigns` 幂等扩展 `worker_tier`、`gold_attempts`、`gold_passed` 与 `workspace_id` 字段）：

- **多租户项目工作空间隔离（`X-CrowdOS-Workspace`）**：
  - 提供完整工作空间 CRUD 接口（`GET/POST /api/v1/workspaces`、`PUT/DELETE /api/v1/workspaces/{id}`，内置不可删除的默认空间 `ws-default`）及顶部工作空间下拉切换器与管理弹窗（`🔑 工作空间 / API Keys`）。
  - 任务列表、快照、派单与场次归档严格按 `?workspaceId=` > `X-CrowdOS-Workspace` > API Key 绑定工作空间 > `ws-default` 隔离（支持 `workspaceId=all` 全局汇总视图）。
- **开放应用 API Key（`X-CrowdOS-Api-Key`）**：
  - 支持为第三方应用签发工作空间与角色受限的 `crdos_live_*` 密钥（`GET/POST /api/v1/api-keys`、`PATCH/PUT /api/v1/api-keys/{id}[/toggle]`、`DELETE /api/v1/api-keys/{id}`）。
  - 明文密钥仅在创建瞬间返回**一次**，服务端数据库仅持久化 SHA-256 哈希（`@JsonIgnore keyHash`）；`FieldPasscodeFilter` 对无效、停用或过期的 `X-CrowdOS-Api-Key` 始终返回 HTTP `401`。
- **官方零依赖 Python & TypeScript SDK（`sdk/python`、`sdk/typescript`）**：
  - **[`sdk/python/`](sdk/python/README.md)**（`crowdos-sdk` 1.6.0，纯 Python 3.9+ 标准库）与 **[`sdk/typescript/`](sdk/typescript/README.md)**（`@crowdos/sdk` 1.6.0，通用 `fetch` ESM）提供 14 项完全对等方法（`health`、`listWorkspaces`、`createTask`、`dispatch`、`registerParticipant`、`submitData`、`decomposePolygon`、`downloadDatasetZip`、`downloadPayoutCsv`、`getMediaStorageStatus` 等），10 行代码即可接入业务系统。
- **可插拔 S3 / MinIO 对象存储（纯 JDK AWS SigV4）**：
  - 零第三方依赖实现 `S3MediaStorageProvider`（AWS Signature V4 `AWS4-HMAC-SHA256` `PUT`/`GET`/`DELETE`），与本地磁盘存储 `LocalDiskMediaStorageProvider` 一键切换（`--crowdos.media.storage-type=S3` / `CROWDOS_MEDIA_STORAGE_TYPE=S3`），并提供 `GET /api/v1/system/media-storage` 状态自检接口与开箱即用的 `docker compose --profile minio up -d` 编排。
- **动态表单条件跳题逻辑（`visibleWhen`）**：
  - `FormFieldSpec.visibleWhen` 支持 7 种条件算子（`EQUALS`、`NOT_EQUALS`、`IN`、`CONTAINS`、`GT`、`LT`、`NON_EMPTY`），管理端 `FormTemplateDrawer.vue` 可视化配置，手机端 `/worker`（`DynamicFormRenderer.vue`）实时显隐，服务端 `FormTemplateService` 同步校验——被隐藏的必填字段自动放行，显示中的必填字段严格拦截。
- **黄金标准暗桩题自动评分与工人等级准入（`WorkerTier` & `minWorkerTier`）**：
  - 支持在任务中启用 `goldStandard=true`（数值容差 `goldExpectedNumeric` ± `goldNumericTolerance` 或分类标准答案 `goldExpectedCategory`），提交后自动判分并实时调整信誉（通过 `+3` / 未过 `-8`）、推送 `GOLD_STANDARD_EVALUATED` SSE。
  - 工人按通过率与暗桩表现自动在 **`TRAINEE`（新手）→ `VERIFIED`（认证）→ `EXPERT`（专家）** 之间晋升或降级（`WORKER_TIER_CHANGED` SSE），高价值任务可通过 `minWorkerTier` 门控派单（诊断码 `WORKER_TIER_TOO_LOW`）与大厅抢单（HTTP `400`）。
- **移动端原生容器打包模板（`mobile/capacitor`、`mobile/wechat-miniprogram`）**：
  - 提供独立解耦的 **[Capacitor 6 Android / iOS 打包模板（`mobile/capacitor`）](mobile/capacitor/README.md)**（含 `sync-web.{sh,ps1}` 与相机/定位/麦克风权限清单）与 **[微信小程序 `<web-view>` 模板（`mobile/wechat-miniprogram`）](mobile/wechat-miniprogram/README.md)**（支持工作空间与邀请码参数透传及 `业务域名` 指南）。

---

## v1.5.0 论文级操作系统核心能力升级

**CrowdOS v1.5.0** 将 *IEEE TMC 2022* CrowdOS 论文中的核心操作系统子系统全面落地到真实外业采集平台，底层同步升级至双 H2 / PostgreSQL **Schema v6**（新增 `crowdos_task_groups`、`crowdos_task_schedules`、`crowdos_task_bundles`）：

- **TRAF 复杂任务自动拆解与定时周期巡检**：
  - 修复内核 `SpatioPolygon.ComputeSubPolygon` 几何切分缺陷（精确 4 顶点矩形子块、负经纬度与凹多边形内点过滤），打通全球 WGS84 地图交互式画框 **多边形区域拆单**（`POST /api/v1/tasks/decompose/polygon`）与 **巡检路线沿线分段拆单**（`POST /api/v1/tasks/decompose/polyline`）；
  - 实时追踪 **任务组覆盖率进度条**（`GET/DELETE /api/v1/task-groups`），并支持 **定时周期巡检计划**（`GET/POST/PATCH/DELETE /api/v1/schedules`、`POST /api/v1/schedules/{id}/trigger` 与 60 秒自动触发调度器）。
- **IRM 跨任务数据复用与 TSP 顺路任务打包**：
  - **跨任务数据复用**（`GET /api/v1/tasks/{id}/reusable-data`、`POST /api/v1/tasks/{id}/reuse-data`）：基于空间距离与时效性自动匹配邻近任务的已过审数据，避免外业人员重复跑腿并完整保留溯源链路（`reusedFromSubmissionId`）；
  - **TSP 顺路任务打包**（`POST /api/v1/bundles/auto`、`POST /api/v1/bundles/{id}/claim`）：将邻近公开任务按贪心最近邻 TSP 路径聚类成顺路任务包并渲染路线折线，手机端 `/worker` 支持一键抢整包与逐站导航打卡。
- **内核 `InterruptManager` SLA 看门狗与自动回收重派**：
  - 盘活 `CrowdKernel.getInterruptManager()`，为任务提供 `slaMinutes` / `expiresAt` 超时期限、30 秒自动 SLA 看门狗与手动巡检（`POST /api/v1/tasks/sla-sweep`）以及管理员一键中断重派（`POST /api/v1/tasks/{id}/interrupt`，受 `maxReassignCount` 上限保护），当任务超时或执行人掉线/低电时自动回收重派，并推送 `TASK_INTERRUPTED` / `TASK_REASSIGNED` SSE 与 Webhook 告警。
- **外业端多模态传感采集与 TRO 空间 IDW 热力插值**：
  - 手机端 `/worker` 新增可折叠**多模态终端传感采集栏**——支持二维码/条码扫码（`BarcodeDetector` + 手工兜底）、最长 15 秒 `MediaRecorder` 现场语音备忘、实时 `DeviceOrientationEvent` 指南针朝向与环境噪声分贝仪，统一随 `TaskSubmission.sensorReadings` 上报并兼容 IndexedDB 离线草稿箱；
  - 管理大屏（`/`）新增可切换 **TRO 空间 IDW 热力插值面图**（`GET /api/v1/analytics/heatmap`），对数值与传感指标（`ambientNoiseDb` / `noise_db`、`pm25`、`temperature`、`lux`、`numeric`）执行反距离加权网格插值并附带实时色标图例。

---

## v1.3.0 核心实用化升级亮点

**CrowdOS v1.3.0** 面向真实外业采集团队与长期开源维护打通了全链路实用闭环（同时 100% 兼容科研实验引擎）：

- **全球真实经纬度地图（WGS84）与米级电子围栏**：彻底跳出西工大 `0–100` 模拟画布，在全球任意地点选点、定位、建单与按 Haversine 真实米数校验电子围栏；支持 **OpenStreetMap / Carto 浅深色 / 高德矢量与卫星图**一键切换（切高德底图时前端透明做 `WGS84 ↔ GCJ-02` 显示偏移补偿，数据库与导出文件始终严格存储国际标准 **WGS84**）。`0–100` 模拟画布完整保留给 `/research` 科研端。
- **自定义采集表单模板库 + 3 套内置行业模板**：H2 Schema v4 新增 `crowdos_form_templates` 表，支持 `PHOTO`（支持多图张数与强制调起实时相机防相册旧图）、`SINGLE_SELECT`、`MULTI_SELECT`、`NUMBER`、`TEXT` 与 `LOCATION_CHECK` 6 类字段；开箱内置 **AI 实景数据采集 / 园区设施巡检 / 线下点位与门店核查** 3 套标准模板，支持可视化克隆定制与新建。
- **批量导点与一键标准交付物导出**：
  - **批量导入**：支持上传 CSV（兼容 UTF-8 BOM 与中英文表头）与 RFC 7946 GeoJSON，提供 `dryRun=true` 落图预检、错误行高亮与示范模板下载（`/api/v1/tasks/import-csv`、`/import-geojson`）。
  - **交付导出**：一键流式下载**标准采集数据集 `.zip`**（内含 `README.txt`、原始照片 `media/<taskId>/`、可直接喂给 Label Studio / HuggingFace 的 `manifest.jsonl`、Excel 直开无乱码的 UTF-8 BOM `submissions.csv` 及 QGIS 直读的 `points.geojson`）以及 **UTF-8 BOM 外业劳务结算单 `payout.csv`**。
- **三角色轻量账号权限（RBAC）+ 外业采集防作弊**：
  - 默认 `crowdos.auth.enabled=false` 保持本地零门槛演示；生产环境开启后启用纯 JDK PBKDF2 + HS256 JWT 三角色分权（`ADMIN` / `REVIEWER` / `WORKER`）、首次启动管理员初始化向导、外业工人跨设备持久身份绑定，同时兼容旧版 `X-CrowdOS-Passcode` 头。
  - 纯 JDK `ImageAntiCheatAnalyzer` 自动计算图片 **SHA-256** 实现跨任务重复图片告警（`DUPLICATE_IMAGE`）、原生解析 **JPEG APP1 EXIF** 拍摄时间/设备型号/GPS，并将 `OUT_OF_GEOFENCE` 与 `STALE_PHOTO` 风险标签直接呈现在人工审图与导出清单中（同时在数据库预留了 v1.4.0 多模态 VLM 视觉预审扩展列）。
- **一键 `docker compose` + Caddy 自动 HTTPS + 开源社区治理**：升级 3 阶段现代 `Dockerfile`（Node 20 → Maven JDK 17 → 非 root JRE 17 Alpine），`docker-compose.yml` 配合 `--profile https` 一键启动 Caddy 2 自动 HTTPS（`deploy/Caddyfile` + `.env.example`），新增 `CROWDOS_RESEARCH_ENABLED` 开关与完善版 `CONTRIBUTING.md`、GitHub Issue/PR 模板。

---

## 生产级实景采集、CrowdBot 与深度持久化（M9 底座）

**CrowdOS 2.1（Milestone 9）**面向真实校园外场采集团队与学术科研双场景进行了全栈重构升级：

- **现代化全栈底座（Stage 9A）**：全仓升级至 **JDK 17 LTS** + **Spring Boot 3.3.6**（全面迁移 `jakarta.*` 与 `AutoConfiguration.imports`），并以 **Vue 3 + TypeScript + Vite + Pinia + Naive UI + Tailwind CSS** 重构前端 SPA，打包内嵌进单一 `crowdos-server-1.3.0.jar`。
- **彻底隔离的双工作空间（`/`、`/research`、`/worker`）**：
  - **`/` 实景采集工作台**：纯面向真人外场实采（4 步实景工作流、西工大 Leaflet 实景地图、任务发布、派单诊断、手动指派、逐份人工审图、真人榜单与场次归档），彻底剥离算法仿真、Geo-DP 与扫参杂项。
  - **`/research` 科研实验平台**：独立承载 13 算法目录、6 套合成预设与真实公开数据集导入、多种子统计横评、7 维参数敏感性扫描、Geo-DP 隐私权衡、异构能耗与 Stackelberg/Myerson IR-IC 审计、持久化**实验历史留档**，以及 LaTeX / BibTeX / SVG / AI 论文结论导出。
  - **`/worker` 手机优先真人采集端**：扫码免安装上手，支持跨场次永久档案（初始信誉 `60` 分与累计收益）、**我的任务**（确认接单 / 婉拒派单）、**公开任务大厅**（一键抢单）、相机 Canvas 压缩拍照与纯照片提交、连续 GPS 轨迹与 SSE 实时审核消息。
- **悬浮 3D `CrowdBot` 智能导游抽屉**：
  - 在 `/` 与 `/research` 右下角柔和悬浮（`/assets/crowdbot-avatar.png`），支持 `»`/`«` 边缘停靠收起、动态时段问候、按路由自适应（实景 vs 科研）新手引导卡片、可折叠工具步骤卡片与实时派单故障诊断。
  - **零配置直连 `crowdos-slm` 混合 RAG**：通过 `--crowdos.agent.base-url=http://127.0.0.1:8000/v1`（或环境变量 `CROWDOS_AGENT_BASE_URL`）即可在服务端一键直连本地 `crowdos-slm` 代理（`GET /api/v1/agent/status` 自动亮灯 `crowdos-slm RAG 已直连`）；无外网/未配 Key 时无缝运行内置 11 工具模式。
- **未派单原因诊断、手动指派与公开大厅抢单**：
  - 自动派单返回结构化 `UnassignedDiagnostic`（覆盖 9 类原因码及逐人 `CandidateCheckDetail`，精准指出缺少技能、超出覆盖半径、低电量等原因），并提供一键 **👤 手动指派**（`POST /api/v1/tasks/{id}/assign-manual`）与 **🤖 问问 CrowdBot**。
  - 开启 `openForClaim=true` 的任务同步进入工人手机端 **📢 公开大厅**（`GET /api/v1/tasks/open`、`POST /api/v1/tasks/{id}/claim`）；管理员派出的任务支持工人主动 **✅ 确认接单** 或 **🙅 婉拒派单**（`POST /api/v1/tasks/{id}/respond`）。
- **三档任务验收与人工审图闭环（HITL）**：
  - **`MANUAL_REVIEW`（实景拍照默认）**：提交进入 `PENDING_REVIEW` 状态并自动测算上报点距任务点距离（超覆盖半径标红 `distanceWarning`）；管理员在审图面板查看高清原图，逐份点击 **✅ 审核通过** 或 **❌ 驳回重采**（`POST /api/v1/tasks/{id}/submissions/{subId}/review`，附驳回原因并可选扣信誉分，任务保持开放待重采），确认完毕后再独立点击 **💰 确认结单并发放奖励**（`POST /api/v1/tasks/{id}/settle`）或 **🔒 手动关闭**（`POST /api/v1/tasks/{id}/close`）。
  - **`TRO_CONSENSUS`**：支持解耦式 **🔬 试算真值（仅预览，不关单）**（`POST /api/v1/tasks/{id}/evaluate` 传入 `previewOnly=true`），只展示估计真值与工人可靠度权重，绝不误关单。
  - **`AUTO_RULE`**：适合常规自动化遥测数据的规则直通模式。
- **深度 H2 v3 + 磁盘原图存储 + 场次历史归档**：
  - 默认启用 **H2 Schema v3**（`crowdos_campaigns`、`crowdos_worker_profiles`、`crowdos_submission_reviews`、`crowdos_experiment_runs`、`crowdos_media`、`crowdos_trajectories`、`crowdos_runtime_snapshot`），并将原图以物理文件安全落盘至 `${crowdos.storage-dir}/media/`（内置路径穿越校验），服务停机重启 100% 无损恢复。
  - 点击 **📦 归档当前场次，开启新场次**（`POST /api/v1/campaigns/archive-and-new`）可将本轮任务、磁盘原图、审核留痕与奖励记录安全封存至永久历史场次，同时默认跨场次保留真人档案、累计信誉分与累计收益。

---

## 15 项内置与 SPI 算法总览

CrowdOS 内置并自动注册 **15 项算法**，可通过 `kernel.getRegisteredAlgorithms()` 或 `GET /api/v1/algorithms` 动态查询与热切换。项目坚持严格学术诚信：**仅 8 项已核验顶刊顶会论文算法**标注 `@PaperReference` 并参与论文引用导出；内置基线与 M5 扩展算法均明确标为非论文实现，绝不虚构任何期刊/会议出处。

| # | 算法名称 | 类型 | 已核验论文出处 / 来源 | 核心能力 |
|---|---|---|---|---|
| 1 | `DefaultAlgo` | 内置内核算法 | 内核默认基线（`AlgoFactoryAdapter`） | 默认约束匹配的任务分配、推荐与参与者选择基线 |
| 2 | `PTMost` | 内置内核算法 | 内核经典基线（`PTMostFactory`） | 面向参与者的距离矩阵分配，最大化单人匹配任务数 |
| 3 | `T_Most` | 内置内核算法 | 内核经典基线（`T_MostFactory`） | 面向任务的贪心空间分配，最大化完成任务数量 |
| 4 | `T_Random` | 内置内核算法 | 内核随机基线（`T_RandomFactory`） | 可行域内随机分配基线，用于消融与公平对比 |
| 5 | `GGA_I` | 内置内核算法 | 内核进化基线（`GGA_IFactory`） | 分组遗传算法（GGA-I）多任务组合优化分配器 |
| 6 | `STCorrelatedMTA` | SPI · 西工大论文 | Liang Wang, Zhiwen Yu, Daqing Zhang, Bin Guo, Chi Harold Liu (*IEEE TMC 2019*) | 时空相关性两阶段异构多任务分配、质量-预算贪心求解与局部交换优化 |
| 7 | `CompactDAG` | SPI · 西工大论文 | Liang Wang, Zhiwen Yu, Qi Han, Dingqi Yang, Shirui Pan, Yuan Yao, Daqing Zhang (*IEEE TMC 2022*) | 基于 `DependenceConstraint` 的 DAG 任务图拓扑分层、关键路径优先与紧凑调度 |
| 8 | `OnlineMultiSkill` | SPI · 西工大论文 | Lei Han, Zhiwen Yu, Zhiyong Yu, Liang Wang, Houchun Yin, Bin Guo (*IEEE TMC 2023*) | 在线到达异构多技能任务匹配与最小协作团队组建 |
| 9 | `RobustTA` | SPI · 西工大论文 | Liang Wang, Zhiwen Yu, Kaishun Wu, Dingqi Yang, En Wang, Tian Wang, Yihan Mei, Bin Guo (*IEEE TMC 2023*) | 面向履约不确定性的次模联合成功率增益冗余鲁棒任务分配 |
| 10 | `TaskMe` | SPI · 西工大论文 | Yan Liu, Bin Guo, Yang Wang, Wenle Wu, Zhiwen Yu, Daqing Zhang (*ACM UbiComp 2016*) | 支持主动最小绕行（FPMT）与机会低开销（MPMT）双模式多任务分配与选人 |
| 11 | `PrivacyTruthfulAuction` | SPI · 西工大论文 | Zhibo Wang, Jingxin Li, Jiahui Hu, Ju Ren, Qian Wang, Zhetao Li, Yanjun Li (*IEEE TMC 2023*) | 面向不可信平台的平面 Laplace 隐私保护单调反向拍卖与 Myerson 临界值真实支付 |
| 12 | `CCS_TA` | SPI · 顶会论文 | Leye Wang, Daqing Zhang, Animesh Pathak, Chao Chen, Haoyi Xiong, Dingqi Yang, Yasha Wang (*ACM UbiComp 2015*) | 面向压缩群智感知的质量保障在线任务分配，结合空间相关性重建误差最小化感知成本 |
| 13 | `iCrowd` | SPI · 顶刊论文 | Haoyi Xiong, Daqing Zhang, Guanling Chen, Leye Wang, Vincent Gauthier, Laura E. Barnes (*IEEE TMC 2016*) | 面向搭便车群智感知的近最优 *k*-depth 概率覆盖任务分配，兼顾预算与工人容量约束 |
| 14 | `HeteroCollab` | SPI 扩展（CrowdOS 2.0） | M5 非论文 SPI 扩展 | 人-无人机-车载异构协同调度器，综合行程耗时、电量安全裕度、感知覆盖、可靠度与负载均衡 |
| 15 | `StackelbergIncentive` | SPI 扩展（CrowdOS 2.0） | M5 非论文 SPI 扩展 | Stackelberg 预算可行挂牌定价与在线动态预算激励分配器，配套经验 IR/IC 真实性审计 |

> **一键论文实验复现包（`scripts/paper/run_paper_experiments.{ps1,sh}`）**：一条命令执行 6 场景 × 15 算法 × 5 种子（450 轮次约 6 秒），自动产出 LaTeX `booktabs` 三线表、核验 BibTeX、Okabe-Ito 矢量 SVG 及配对 *t* 检验 / Wilcoxon 符号秩 / Cohen's *d* 显著性报告，详见 **[docs/PAPER_REPRO_GUIDE.md](docs/PAPER_REPRO_GUIDE.md)**。
>
> **真实浏览器 CDP E2E 与并发压测套件**：零依赖 Headless Chrome CDP 全链路回归（`scripts/e2e/browser_e2e_suite.mjs`，覆盖 `/`、`/worker`、`/research` 与 CrowdBot **21/21 全过**，0 控制台报错 / 0 异常 HTTP），以及 500 工人 + 200 任务 + 500 GPS + 20 SSE 可复现压测（`scripts/perf/load_test_500w_200t.mjs`，工人注册 `1,007.8 RPS`、500×200 派单 `177.1ms`、`0` 个 5xx），详见 **[docs/PERFORMANCE_BENCHMARK.md](docs/PERFORMANCE_BENCHMARK.md)**。

---

## 科研实验与出版级导出套件（M4）

面向 MCS 顶刊投稿、学位论文（如 IEEE TMC / `nwputhesis`）与课程实验的一站式可复现流水线：

- **真实公开数据集适配器与内置脱敏样本**：
  - 内置 `GeoLifeDatasetAdapter`（单文件 `.plt`、官方 `Data/` 目录递归读取或 CSV）、`FoursquareDatasetAdapter`（TSV/CSV 及确定性 POI → 多技能映射）与 `TaxiTraceDatasetAdapter`（Rome Taxi / T-Drive / DiDi）。
  - 仓库自带 2 套零下载脱敏样本（`geolife_sample`、`foursquare_sample`）与 6 套确定性合成预设（`CAMPUS_MCS`、`MULTI_SKILL`、`DAG_WORKFLOW`、`ROBUST_STRESS`、`CLUSTERED_HOTSPOTS`、`HETERO_COLLAB`）。
- **多种子统计基准评测（Mean ± Std）**：`MultiSeedBenchmarkRunner` 跨随机种子自动汇总任务完成率、行程距离、负载基尼系数、可靠度、能耗、隐私扰动距离与 TRO 真值 MAE 的均值、标准差与极值。
- **7 维参数敏感性扫描**：`ParameterSweepRunner` 支持对 `PARTICIPANT_COUNT`、`TASK_COUNT`、`MALICIOUS_RATIO`、`RELIABILITY_FLOOR`、`BUDGET_SCALE`、`TIME_SLOTS` 与 `PRIVACY_EPSILON` 进行多算法曲线扫描，支持 CLI（`crowdos sim sweep`）、REST（`POST /api/v1/experiments/sweep`）、MCP（`crowdos_run_sweep`）与 Web 科研工作台操作。
- **一键出版级导出**：
  - **LaTeX `booktabs` 三线表**（`LatexReportExporter`）：自动加粗最优指标并完成特殊字符转义；
  - **核验 BibTeX 文献库**（`BibTexExporter`）：严格仅从运行时 `@PaperReference` 与 `@misc{crowdos_nwpu}` 生成，杜绝虚构引用；
  - **Okabe-Ito 色盲友好 SVG 矢量图**（`SvgChartExporter`）：支持 `±1 SD` 误差棒柱状图与多标记折线图。

数据集下载方式、列格式规范与论文复现指南详见：**[docs/DATASETS_GUIDE.md](docs/DATASETS_GUIDE.md)**。

---

## 人-机-物异构协同、Geo-DP 与博弈激励（M5）

- **人-机-物（HMT）异构协同调度**：
  - 内核级建模 `HUMAN`、`UAV`、`VEHICLE` 三类节点（`NodeType`、`@ability NodeCapabilityCondition`、`HeterogeneousNodeConstraint`），刻画电量、续航里程、移动速度、感知半径、单位距离耗电与载重。
  - 管理大屏（2D 画布与 Leaflet 地图）差异化渲染行人/无人机/车辆图标、感知覆盖圈与实时电量条，支持跨时间片电量扣减、低电跳过与一键充电（`POST /api/v1/participants/{id}/recharge`）；移动端 `/worker` 同步支持节点类型配置与充电。
- **地理差分隐私（Geo-DP）实时可视化与权衡分析**：
  - 基于平面 Laplace 扰动（`PrivacyLocationConstraint`）提供大屏实时开关与隐私预算 $\varepsilon$ 滑块（`GET/PUT /api/v1/privacy/config`），同屏叠加真实坐标与扰动坐标偏移矢量，并一键生成 $\varepsilon$ 隐私-效用权衡曲线（`POST /api/v1/privacy/tradeoff` 与 `PRIVACY_EPSILON` 扫描维）。
- **博弈激励机制与经验 IR/IC 真实性审计**：
  - `StackelbergIncentiveMechanism` 支持 `STACKELBERG_POSTED_PRICE`、`ONLINE_DYNAMIC_BUDGET` 与 `FIRST_PRICE_BASELINE` 结算（`POST /api/v1/auction/stackelberg`）；
  - `IncentiveEvaluator`（`POST /api/v1/incentives/evaluate`）通过单边报价偏离扫描量化个体理性（IR）满足率与最大 DSIC 真实性遗憾度（`maxTruthfulnessRegret`），并在 Web 科研工作台直观绘制对比 SVG。

---

## 校园外场真机多模态实采部署（M6）

一台笔记本即可在校园或户外零 CDN 搭建完整外场群智实采基站：

- **离线 ISO/IEC 18004 SVG 二维码**：零外部依赖纯原生 ES6 二维码引擎（`qrcode-svg.js`），局域网无外网环境也能在大屏弹出高对比度扫码入网二维码。
- **一键本地 HTTPS 启动脚本（`start-server-https.{cmd,sh}`）**：自动跳过 WSL/Docker/VPN 虚拟网卡探测主局域网 IPv4，并调用 JDK `keytool` 在 `crowdos-runtime-data/certs/` 生成匹配 LAN IP SAN 的自签名 PKCS12 证书（IP 变动自动重签），解锁手机真机 GPS 与摄像头权限。
- **移动端多模态采集（`/worker`）与大屏可视化**：
  - 后置摄像头 Canvas 自适应 JPEG 压缩上传（`<= 512 KB`，`POST /api/v1/media/upload`，支持纯照片提交），管理大屏提供缩略图列表与全屏照片灯箱；
  - 连续 `watchPosition` GPS 轨迹流式上报（`POST /api/v1/participants/{id}/trajectory`，附一键「模拟校园漫步」兜底），大屏 2D 画布与 Leaflet 地图同步渲染轨迹折线与空间密度热力图。
- **嵌入式 H2 数据库持久化与可选外场口令**：
  - 通过 `--crowdos.storage-type=H2` 一键启用单 JAR 嵌入式 **H2（2.1.214）** 数据库存储运行态快照、媒体 BLOB 与索引轨迹（默认原子 `JSON`，亦支持 `MEMORY`）；
  - 通过 `--crowdos.auth.enabled=true --crowdos.auth.passcode=<secret>` 开启常量时间外场访问口令认证（支持 `X-CrowdOS-Passcode` 请求头与 `?passcode=` 参数）。

防火墙放行、热点组网、手机信任证书与外场实操详见：**[docs/FIELD_DEPLOY_GUIDE.md](docs/FIELD_DEPLOY_GUIDE.md)**。

---

## 全栈实时 AI Agent、11 工具 MCP 桥接与本地发版（M7）

### 1. Web AI Agent 11 工具多步 Tool-Calling 实景操控（`POST /api/v1/agent/chat`）

- 内置 **11 项实时编排工具**（`get_live_snapshot`、`load_preset`、`create_task`、`spawn_workers`、`select_algorithm`、`dispatch_tasks`、`hybrid_step`、`configure_privacy`、`evaluate_incentives`、`run_benchmark`、`analyze_experiment`），单轮支持最多 8 步自动串联执行。
- 双模式平滑衔接：
  - **OpenAI 兼容真实大模型多步调用**：可在控制台会话级抽屉临时配置 `baseUrl`、`apiKey`（严格仅驻留当前会话内存，绝不写入磁盘、`localStorage` 或日志）与 `model` 直接驱动活地图；
  - **零外网确定性多步复合编排 + 任务记忆复用**：无 API Key 或离线环境下同样可执行复合中英文实景指令，返回可折叠 `toolSteps` 步骤时间线卡片，并在 `stateChanged === true` 时自动刷新画布、隐私图层与轨迹。

### 2. AI 中/英文论文实验结论自动解读（`POST /api/v1/agent/analyze-experiment`）

- 支持 `BENCHMARK`、`SWEEP`、`INCENTIVE`、`PRIVACY_TRADEOFF` 与 `LIVE_SNAPSHOT` 五类实验数据源，自动生成结构化 `executiveSummary`、`keyFindings`、`groundedMetrics`、`markdownReport`、`citedPapers` 及可直接粘贴进论文的 **`latexDiscussionSnippet`**。
- 所有数值严格落地输入统计结果，`citedPapers` 仅来源于运行时已核验的 6 篇 `@PaperReference` 论文（零虚构引用）。可在科研工作台、隐私权衡弹窗、AI 助手页签及 MCP 工具中一键触发。

### 3. `crowdos-mcp` 11 工具实景桥接与 `crowdos live` CLI

`crowdos-mcp`（`java -jar crowdos-cli/target/crowdos-cli-1.8.2.jar mcp`）对外暴露 **11 个标准 Stdio JSON-RPC 2.0 MCP 工具**——在原有 8 个科研/仿真/质检/插件工具基础上新增 **3 个实时服务端联动工具**：

- `crowdos_live_snapshot` — 读取运行中 `crowdos-server` 的健康状态或全量快照（支持 `CROWDOS_SERVER_URL` 与 `CROWDOS_SERVER_PASSCODE`）；
- `crowdos_live_action` — 远程触发实时控制台动作（`load_preset`、`create_task`、`spawn_workers`、`select_algorithm`、`dispatch`、`step`、`reset`、`configure_privacy`、`evaluate_incentives`、`privacy_tradeoff`、`agent_chat`）；
- `crowdos_analyze_experiment` — 调用实时服务生成中/英文论文实验结论与 LaTeX Discussion 片段（离线提供 `payload` 时可本地确定性回退分析）。

Antigravity、Claude Code 与 Cursor 插件一键安装配置详见：**[crowdos-plugin/README.md](crowdos-plugin/README.md)**。

### 4. 跨平台本地发版打包（`scripts/build-release.{ps1,sh}`）

一条命令在 gitignored 的 `dist/crowdos-1.8/` 下生成带校验清单的完整本地发版包：

```powershell
# Windows PowerShell 5.1+（若本机 crowdos-mcp 占用 crowdos-cli-1.8.2.jar，建议加 -NoCleanCli）
powershell -ExecutionPolicy Bypass -File .\scripts\build-release.ps1 -NoCleanCli -SkipTests
```

```bash
# Linux / macOS（Bash 3.2+）
./scripts/build-release.sh --skip-tests
```

产物目录结构：

```text
dist/crowdos-1.8/
├── crowdos-server-1.8.2.jar      # 单 JAR 嵌入式 Spring Boot 3.3.6 实时服务端 + Vue 3 SPA
├── crowdos-cli-1.8.2.jar         # CLI + 交互式 Agent + 11 工具 MCP Server
├── crowdos-plugin-1.8.zip        # 跨平台 Antigravity / MCP 插件压缩包
├── bin/                          # start-server.{cmd,sh}, start-server-https.{cmd,sh}, crowdos{,.cmd}
├── docs/                         # DATASETS_GUIDE.md, FIELD_DEPLOY_GUIDE.md, PLUGIN_GUIDE.md, PRODUCTION_DEPLOY_GUIDE.md
├── README.md / README_zh.md / LICENSE
├── RELEASE_NOTES.txt
└── SHA256SUMS.txt                # 确定性排序 SHA-256 校验清单（打包末自动自检）
```

---

## CrowdOS-SLM 领域小模型与群智顶刊混合 RAG（M8）

**[`crowdos-slm/`](crowdos-slm/README.md)** 是 CrowdOS 2.0 的独立 Python 3.10 领域小模型与学术 RAG 配套模块（对 Java 8 八模块 Maven 主干零侵入），提供源码级领域问答蒸馏、真实可核验 MCS 顶刊论文检索、OpenAI 兼容 RAG 代理与单卡 QLoRA 微调评测流水线。

### 已核验实测产出与指标

| 核心能力 | 代码模块 / 脱敏报告 | 已核验真实产出 |
|---|---|---|
| **CrowdOS 2.0 仓库蒸馏器** | `distill_crowdos_qa.py`（[`distill_stats.json`](crowdos-slm/reports/distill_stats.json)） | 动态解析 8 个 Maven 模块、13 项算法（6 项 `@PaperReference`、5 项内置、2 项 M5 非论文 SPI 扩展）、11 个 MCP 工具、11 个 Web Agent 工具与 47 条 REST 路由 → **`913` 条中英 SFT 样本**（`441 EN / 472 ZH`）+ **`197` 篇 RAG 知识切片**（`160` 文档 + `37` 代码） |
| **arXiv 真实 MCS 论文采集器** | `collect_mcs_papers.py`（[`corpus_stats.json`](crowdos-slm/reports/corpus_stats.json)） | 共计 **`63` 篇已核验论文**（`9` 篇核验种子 + `54` 篇 `export.arxiv.org` 官方 API 实时抓取，含 **`18` 篇西工大团队论文**，覆盖 2012–2026；**零虚构引用**） |
| **防泄漏 SFT 与统一语料构建** | `build_sft_dataset.py`（[`dataset_stats.json`](crowdos-slm/reports/dataset_stats.json)） | **`1,016` 条清洗后 SFT 样本**（`935 train / 81 val`，`493 EN / 523 ZH`），针对 60 题 `CrowdOS-Bench` 完成严格去污染校验（**`0` 条评测泄漏**），并构建 **`260` 篇统一 RAG 知识库** |
| **`bge-m3` + BM25 混合 RAG** | `hybrid_index.py`、`retriever.py`（[`index_meta.json`](crowdos-slm/reports/index_meta.json)） | 基于 `BAAI/bge-m3`（1024 维）+ 双语 BM25 的 RRF 混合检索（`260` 篇文档），在留出 60 题 `CrowdOS-Bench` 上实测 **证据 Recall@5 达 92.76%**（`205/221` 证据组；Top-1 稠密余弦均值 `0.6889`），其中 `framework_usage` 维度达 **100.0%（`61/61`）** |
| **OpenAI 兼容 RAG 代理服务** | `rag_openai_proxy.py`（[`proxy_smoke_sample.json`](crowdos-slm/reports/proxy_smoke_sample.json)） | 提供 `/v1/chat/completions`、`/v1/models`、`/v1/retrieve` 与 `/health` 接口，可直接配置接入 **CrowdOS Web 控制台 Tab 4 AI 助手**（`http://127.0.0.1:8000/v1`）与 **`crowdos-cli agent`** |
| **模型无关 QLoRA 与 4 路实机评测** | `train_qlora.py`、`crowdos_bench.py`、`evaluate_models.py`（[`training_summary.json`](crowdos-slm/reports/training_summary.json)、[`crowdos_bench_report.md`](crowdos-slm/reports/crowdos_bench_report.md)、[`.tex`](crowdos-slm/reports/crowdos_bench_report.tex)） | 单张 RTX 3090 完成 `Qwen2.5-7B-Instruct` 4-bit NF4 QLoRA 微调（174 步、峰值显存 `13.61 GiB`、训练损失 `2.2556 → 0.7975`、验证损失 `0.6352` / 困惑度 `1.8874`）及 60 题 `CrowdOS-Bench` 四路对比实测 |

### `CrowdOS-Bench` 四路实机对比结果（`Qwen2.5-7B-Instruct`，单张 RTX 3090，60 题双语）

| 评测模式 | 框架使用 | 算法与引用 | 工具调用 | SPI 与内核 | MCS 文献 | 反引用幻觉 | 工具 JSON 合法 | 通过率 | **综合均分** | 平均延迟 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| **Base** | 24.1% | 33.0% | 12.7% | 42.6% | 83.3% | 25.0% (1/4) | 83.3% (10/12) | 25.0% (15/60) | **38.5%** | 13.46 s |
| **Base+RAG**（`bge-m3`+BM25） | 93.9% | 79.9% | 64.2% | 79.9% | **94.2%** | 50.0% (2/4) | 75.0% (9/12) | 83.3% (50/60) | **82.9%** | 14.21 s |
| **SFT**（4-bit QLoRA） | 75.5% | 75.5% | 85.3% | 66.8% | 73.3% | 25.0% (1/4) | **100.0% (12/12)** | 61.7% (37/60) | **75.6%** | 12.86 s |
| **SFT+RAG（`CrowdOS-SLM`）** | **98.6%** | **91.3%** | **97.5%** | **92.7%** | 79.6% | **100.0% (4/4)** | **100.0% (12/12)** | **91.7% (55/60)** | **92.1%** | **12.65 s** |

> 完整逐题评测明细、典型案例对比与可直接粘贴进论文的 LaTeX `booktabs` 三线表见 [`crowdos-slm/reports/crowdos_bench_report.md`](crowdos-slm/reports/crowdos_bench_report.md) 与 [`crowdos-slm/reports/crowdos_bench_report.tex`](crowdos-slm/reports/crowdos_bench_report.tex)。

### `CrowdOS-VLM v2` 多模态看图导游、大白话自动下发与 VLM 视觉预审（`Qwen2-VL-7B-Instruct` + `bge-m3`，单张 RTX 3090）

在 `CrowdOS-SLM` 基础上升级炼制的 **`CrowdOS-VLM v2`**（`1,720` 条统一训练样本 / `148` 验证样本、`365` 篇 `bge-m3` 混合 RAG 知识库、BF16 ViT + 4-bit NF4 LLM，峰值显存 `16.46 GiB`，验证损失 `0.4057` / 困惑度 `1.5003`），单模型同步打通 `v1.7+` 界面截图导游、12 工具大白话自动建单与可用工人预检，以及严格 JSON 格式的 `VlmVisualReviewService` 外场照片自动预审（详细报告见 [`crowdos-slm/reports/crowdos_vlm_bench_report.md`](crowdos-slm/reports/crowdos_vlm_bench_report.md)）：

| 评测维度 | 底座（`Qwen2-VL-7B`） | `CrowdOS-VLM v2` | 关键表现 |
|---|---:|---:|---|
| **`CrowdOS-VLM-Bench`**（24 题零泄漏 `v1.7+` UI 截图） | 63.2% (9/24) | **90.3% (19/24, `sft`)** / 83.3% (`sft_rag`) | **反幻觉 100.0%（4/4）**，整页 **93.3%**，红框局部 **85.0%** |
| **`CrowdOS-NL-Dispatch-Bench`**（10 题零泄漏大白话下发与查工人） | 75.7% (4/10) | **96.3% (10/10, `sft_rag`)** | **100.0% 通过率**，**100.0% 工具 JSON 合法**，**100.0% 工具名准确** |
| **纯文本 `CrowdOS-Bench` 保持率**（60 题，`sft_rag`） | — | **83.7% (50/60)** | **工具 JSON 合法率 100.0%（12/12）**，完整保持源码/算法/CLI/文献能力 |
| **实机全栈隧道联调**（`crowdos-server` ↔ `rag_openai_proxy`） | — | **4/4 全通过** | 大白话自动下发并报可用工人数（`usedLlm=true`）、严格 JSON 审图（**`usedRemoteVlm=true`**，`5.77 s`）、未见弹窗看图与非 CrowdOS 拒答 |

完整安装、数据蒸馏、单卡训练、评测及接入 CrowdBot / AI 视觉预审指南详见：**[`crowdos-slm/README.md`](crowdos-slm/README.md)**。

---

## 内核架构与 Spring Boot 集成

### 内核核心设计

CrowdOS Kernel 通过领域模型（`Task` + `Constraint`、`Participant` + `@ability Condition`）、受保护系统资源视图（`SystemResourceCollection` / `SystemResourceHandler<T>`）与可插拔调度引擎（`AlgoFactory` / `AlgoFactoryProvider` SPI + `KernelEventBus`）实现应用逻辑与调度算法彻底解耦：

![使用 CrowdOS Kernel 开发的群智应用架构](https://raw.githubusercontent.com/crowdosNWPU/CrowdOS/main/src/site/resources/images/img1-1.png)

- **Constraint / Condition 双分派**：`AbstractTask.canAssignTo(participant)` 执行严格双重校验——既检查参与者是否具备满足约束所需的全部能力（`AbstractParticipant` 通过带类级缓存的 `@ability` 反射自动暴露），也逐项调用 `Constraint.satisfy(condition)`。
- **动态算法注册与 Java SPI**：支持运行时调用 `kernel.registerAlgoFactory(name, factory)` 动态扩展，或通过外部 JAR 声明 `META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider` 自动发现；也可执行 `crowdos plugin scaffold --name MyAlgo --out ./my-algo` 一键生成独立 Java 8 SPI 插件工程。详见 [docs/PLUGIN_GUIDE.md](docs/PLUGIN_GUIDE.md)。

### 极简 Spring Boot 集成示例

```java
// 1. 继承 AbstractParticipant 并通过 @ability 声明参与者能力
public class CampusWorker extends AbstractParticipant {
    @ability
    private Coordinate location;

    @ability
    private SkillSetCondition skills;

    @ability
    private NodeCapabilityCondition capability;
}

// 2. 初始化内核、切换算法并提交任务与参与者
CrowdKernel kernel = Kernel.getKernel();
if (!kernel.isInitialed()) {
    kernel.initial();
}
kernel.algoSelect("HeteroCollab");
kernel.registerParticipant(worker);
kernel.submitTask(new SimpleTask(constraints, Task.TaskDistributionType.RECOMMENDATION));
```

另可参考经典 Spring Boot 示例工程：[CrowdOS-demo](https://github.com/loyx/CrowdOS-demo)。

---

## 学术引用

如果你在科研工作或论文中使用了 CrowdOS 平台或内置的 8 项已核验论文算法，请引用 CrowdOS 平台及对应的已核验论文（与 `BibTexExporter` 运行时导出内容完全一致）：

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

## 文档索引、社区与开源协议

- **专题文档**：
  - **[合规劳务发钱、高校财务模板与可插拔支付网关 SPI 接入指南（v1.8.3）](docs/PAYOUT_GATEWAY_GUIDE.md)**
  - **[2C4G 云主机生产级部署与灾备运维实战手册（v1.7.0）](docs/PRODUCTION_DEPLOY_GUIDE.md)**
  - **[一键论文实验复现与统计显著性检验指南](docs/PAPER_REPRO_GUIDE.md)**
  - **[真实浏览器 CDP E2E 与 500 工人 / 200 任务压测报告](docs/PERFORMANCE_BENCHMARK.md)**
  - [官方 Python SDK（`crowdos-sdk`）](sdk/python/README.md) · [官方 TypeScript SDK（`@crowdos/sdk`）](sdk/typescript/README.md)
  - [Capacitor 6 原生 Android / iOS 打包模板](mobile/capacitor/README.md) · [微信小程序容器模板](mobile/wechat-miniprogram/README.md)
  - [真实公开数据集与可复现科研实验指南](docs/DATASETS_GUIDE.md)
  - [校园外场真机多模态实采部署手册](docs/FIELD_DEPLOY_GUIDE.md)
  - [Java SPI 算法插件与扩展开发指南](docs/PLUGIN_GUIDE.md)
  - [AI Agent 与 11 工具 MCP 插件包说明](crowdos-plugin/README.md)
  - [CrowdOS-SLM 领域小模型与群智顶刊混合 RAG 指南](crowdos-slm/README.md)
  - [贡献指南](CONTRIBUTING.md)
- **官网与 API 参考**：[www.crowdos.cn](https://www.crowdos.cn/) · [Javadoc 参考文档](https://crowdos.cn/crowdos_doc/public/apidocs/)
- **联系与问题反馈**：发送邮件至 `crowdos_nwpu@163.com`，或在 [GitHub Issues](https://github.com/crowdosNWPU/CrowdOS/issues) 提交问题（建议附带 CrowdOS 版本、操作系统及 JDK 版本）。
- **开放原子开源基金会**：CrowdOS 已加入开放原子开源基金会，项目地址：[https://atomgit.com/transcend/CrowdOS](https://atomgit.com/transcend/CrowdOS)。
- **开源许可证**：基于 [Apache License 2.0](LICENSE) 发布。
