---
name: crowdos
description: >-
  Run NWPU CrowdOS v1.7.0 (JDK 17 LTS + Spring Boot 3.3.6 + Vue 3/TypeScript)
  crowdsourcing and Mobile Crowd Sensing (MCS) workflows: inspect and recommend
  among 13 registered algorithms (5 built-in, 6 verified IEEE TMC / ACM UbiComp
  @PaperReference papers, and 2 M5 HMT/Stackelberg SPI extensions), generate
  deterministic seeded scenarios (6 presets incl. HETERO_COLLAB), import
  real-world GeoLife/Foursquare/Taxi datasets, execute single- and multi-seed
  benchmarks, 7-dimension parameter sweeps (incl. PRIVACY_EPSILON),
  LaTeX/BibTeX/SVG exports, TRO truth discovery, Java 17 SPI plugin scaffolding,
  live crowdos-server control, and grounded AI experiment conclusion analysis
  via crowdos-mcp (11 tools) or crowdos CLI.
---

# CrowdOS Operational Skill

Use this skill whenever the user wants to select or compare crowdsensing task
assignment algorithms, import real-world trajectory/POI datasets, generate or
benchmark MCS simulation scenarios (single-seed or multi-seed with Mean ± Std),
run parameter sensitivity sweeps (including Geo-DP `PRIVACY_EPSILON`), export
paper-ready LaTeX/BibTeX/SVG artifacts, evaluate Task Result Quality Optimization
(TRO) submissions, control a live running `crowdos-server` instance, draft
grounded paper experiment conclusions, or author a new Java 17 SPI algorithm
plugin for **CrowdOS v1.7.0** (JDK 17 LTS + Spring Boot 3.3.6 + Vue 3 / TypeScript).

---

## 1. Registered Algorithms (13 Total) & Recommendation Guide

An initialized `CrowdKernel` with `crowdos-aaas` (`ALGO/`) on the classpath
registers **13 algorithms**: 5 built-in kernel algorithms, **6 verified top-venue
paper algorithms** annotated with `@PaperReference`, and **2 Milestone 5 SPI
extensions** (`HeteroCollab` and `StackelbergIncentive`, intentionally carrying
NO `@PaperReference` to uphold zero fabricated citations).

### 1.1 Built-in Kernel Algorithms (5)

| Algorithm | Supported Constraints | Core Strategy | Best Used For |
|---|---|---|---|
| `DefaultAlgo` | Any `Constraint` | Baseline eligibility filtering via `AbstractTask.canAssignTo(Participant)` | Sanity baseline on arbitrary custom constraints |
| `PTMost` | `POIConstraint` | Distance-matrix greedy matching prioritizing high-demand tasks and nearest workers | Spatial baseline (participant-task greedy) |
| `T_Most` | `POIConstraint` | Task-first distance-matrix greedy maximizing task coverage at minimal travel distance | Primary deterministic spatial baseline |
| `T_Random` | `POIConstraint` | Random start task + feasible distance-matrix greedy allocation | Statistical lower-bound baseline |
| `GGA_I` | `POIConstraint` | Grouping Genetic Algorithm optimizing multi-task routing distance over generations | Evolutionary spatial routing baseline (higher latency, strong distance optimization) |

### 1.2 Verified NWPU Top-Venue Paper Algorithms via SPI (6)

All **6** paper algorithms carry verified `@PaperReference` metadata in `ALGO/`
(`listPaperAlgorithms().size() == 6`):

| Algorithm (SPI Name) | Paper Reference | Supported Constraints | Core Strategy | Recommend When |
|---|---|---|---|---|
| `STCorrelatedMTA` | Liang Wang, **Zhiwen Yu**, Daqing Zhang, **Bin Guo**, Chi Harold Liu. *Heterogeneous Multi-Task Assignment in Mobile Crowdsensing Using Spatiotemporal Correlation*. **IEEE TMC 2019** | `POIConstraint`, `BudgetConstraint`, `SkillSetConstraint`, `ReliabilityThresholdConstraint` | Two-stage solver: builds symmetric task spatiotemporal correlation matrix → budget/capacity-constrained marginal quality-per-cost greedy + bounded local move/swap refinement | Tasks cluster spatially/temporally (e.g., `CLUSTERED_HOTSPOTS`, `CAMPUS_MCS`, `geolife_sample`) with heterogeneous budgets and capacity limits |
| `CompactDAG` | Liang Wang, **Zhiwen Yu**, Qi Han, Dingqi Yang, Shirui Pan, Yuan Yao, Daqing Zhang. *Compact Scheduling for Task Graph Oriented Mobile Crowdsourcing*. **IEEE TMC 2022** | `DependenceConstraint`, `POIConstraint`, `BudgetConstraint` | Builds task DAG from `DependenceConstraint`, computes topological layers and critical-path priority, and clusters chained dependent tasks onto spatially proximate workers | Tasks have precedence/workflow dependencies (`DAG_WORKFLOW`) and minimizing makespan / handoff overhead matters |
| `OnlineMultiSkill` | Lei Han, **Zhiwen Yu**, Zhiyong Yu, Liang Wang, Houchun Yin, **Bin Guo**. *Online Organizing Large-Scale Heterogeneous Tasks and Multi-Skilled Participants in Mobile Crowdsensing*. **IEEE TMC 2023** | `SkillSetConstraint`, `BudgetConstraint`, `POIConstraint` | Online greedy team organizer selecting a single qualified worker or minimal collaborative team maximizing marginal uncovered skill gain per unit cost | Heterogeneous tasks require multiple sensor/skill tags (`MULTI_SKILL`, `foursquare_sample`) and collaborative team formation under budget |
| `RobustTA` | Liang Wang, **Zhiwen Yu**, Kaishun Wu, Dingqi Yang, En Wang, Tian Wang, Yihan Mei, **Bin Guo**. *Towards Robust Task Assignment in Mobile Crowdsensing Systems*. **IEEE TMC 2023** | `ReliabilityThresholdConstraint`, `POIConstraint`, `BudgetConstraint` | Monotone submodular redundant recruitment: iteratively adds backup workers maximizing marginal joint-success gain per cost until $1 - \prod_{w \in S}(1 - r_w) \ge \theta_t$ (default $\theta_t = 0.9$) | Workers have non-trivial dropout risk (`ROBUST_STRESS` or `enableReliability: true`) and high real completion rate is critical |
| `TaskMe` | Yan Liu, **Bin Guo**, Yang Wang, Wenle Wu, **Zhiwen Yu**, Daqing Zhang. *TaskMe: Multi-Task Allocation in Mobile Crowd Sensing*. **ACM UbiComp 2016** | `POIConstraint`, `BudgetConstraint`, `ReliabilityThresholdConstraint` | Dual-mode allocator overriding both `ParticipantSelectionAlgo` and `TaskAssignmentAlgo`: intentional minimum-detour (`FPMT`) and opportunistic low-overhead (`MPMT`) | General spatial multi-task allocation balancing low travel detour against participant load distribution |
| `PrivacyTruthfulAuction` | Zhibo Wang, Jingxin Li, Jiahui Hu, Ju Ren, Qian Wang, Zhetao Li, Yanjun Li. *Towards Privacy-Driven Truthful Incentives for Mobile Crowdsensing Under Untrusted Platform*. **IEEE TMC 2023** | `PrivacyLocationConstraint`, `POIConstraint`, `BudgetConstraint`, `ReliabilityThresholdConstraint` | Privacy-preserving reverse auction combining planar Laplace Geo-Indistinguishability / bid perturbation with monotone winner selection and Myerson critical-value truthful pricing (IR + DSIC + budget feasibility) | Untrusted platform setting requiring location/bid privacy, truthful reverse-auction incentives, or strict budget settlement |

### 1.3 Milestone 5 SPI Extensions — Non-Paper (2)

These 2 SPI extensions intentionally carry **NO `@PaperReference` annotation** —
never fabricate journal citations (e.g., never attribute `IEEE TMC` to them):

| Algorithm (SPI Name) | Source | Supported Constraints | Core Strategy | Recommend When |
|---|---|---|---|---|
| `HeteroCollab` | SPI Extension (no `@PaperReference`) | `HeterogeneousNodeConstraint`, `POIConstraint`, `BudgetConstraint`, `SkillSetConstraint` | Energy-, remaining-range-, speed-, and sensing-coverage-aware scheduler coordinating `HUMAN`, `UAV`, and `VEHICLE` nodes while filtering energy-depleted workers | Human-Machine-Thing (HMT) heterogeneous fleets (`HETERO_COLLAB`) requiring battery/range/node-type compliance |
| `StackelbergIncentive` | SPI Extension (no `@PaperReference`) | `POIConstraint`, `BudgetConstraint`, `ReliabilityThresholdConstraint` | Leader-follower Stackelberg posted-price and online dynamic budget incentive allocation with IR/DSIC game-theoretic guarantees | Evaluating posted-price / dynamic-budget platform utility vs. `PrivacyTruthfulAuction` and `FirstPriceBaseline` |

### 1.4 Quick Recommendation Matrix

- **Human-UAV-Vehicle heterogeneous collaboration & battery awareness** → `HeteroCollab` (compare against `STCorrelatedMTA`, `T_Most` on `HETERO_COLLAB`)
- **Stackelberg posted-price / dynamic budget incentives** → `StackelbergIncentive` (audit IR/IC alongside `PrivacyTruthfulAuction`)
- **Budget + spatial correlation / hotspot reuse** → `STCorrelatedMTA` (compare against `T_Most`, `TaskMe`, `GGA_I`)
- **Precedence / task-graph dependencies (DAG)** → `CompactDAG` (compare against `DefaultAlgo`, `T_Most`)
- **Multi-skill heterogeneous sensing & team formation** → `OnlineMultiSkill` (compare against `STCorrelatedMTA`, `DefaultAlgo`)
- **Unreliable workers / dropout resilience** → `RobustTA` (compare against `T_Most`, `TaskMe`, `STCorrelatedMTA` with `enableReliability: true`)
- **Low-detour routing / opportunistic participation** → `TaskMe` (compare against `T_Most`, `PTMost`, `GGA_I`)
- **Location privacy + truthful reverse auction pricing** → `PrivacyTruthfulAuction` (compare against `STCorrelatedMTA`, `StackelbergIncentive`)

---

## 2. MCP Tools (`crowdos-mcp`, 11 Tools) & CLI Fallback

Prefer calling `crowdos-mcp` tools directly when the MCP server is active. If
MCP tools are unavailable, run the identical command via the executable Fat JAR
(built with `mvn -B package -pl crowdos-cli -am` or bundled in `dist/crowdos-1.7/`):

```text
java -jar crowdos-cli/target/crowdos-cli-1.7.0.jar <subcommand> ...
```

### Tool-to-CLI Reference (11 MCP Tools)

| # | MCP Tool (`crowdos-mcp`) | Parameters | Equivalent CLI Command |
|---|---|---|---|
| 1 | `crowdos_list_algorithms` | `papersOnly` (boolean) | `crowdos algo list [--papers] [--format table\|md\|json]` |
| 2 | `crowdos_generate_scenario` | `preset` (`CAMPUS_MCS\|MULTI_SKILL\|DAG_WORKFLOW\|ROBUST_STRESS\|CLUSTERED_HOTSPOTS\|HETERO_COLLAB`), `seed`, `tasks`, `participants`, `outputPath` | `crowdos sim generate --preset <PRESET> [--seed 42] [--tasks N] [--participants N] [--out file.json]` |
| 3 | `crowdos_run_assignment` | `algorithm`, `scenarioPath`, `scenarioJson` | `crowdos task assign --algo <name> --scenario <file.json> [--out file.json]` |
| 4 | `crowdos_run_benchmark` | `algorithms`, `preset`, `dataset` (`geolife_sample\|foursquare_sample`), `scenarioPath`, `seed`, `seeds` (default 1; >1 runs Mean ± Std), `timeSlots`, `enableReliability`, `enableNoise`, `metric`, `format` (`md\|csv\|json\|latex\|bibtex\|svg`), `outPath` | `crowdos sim benchmark --algos <a,b\|all> [--scenario <file.json> \| --preset <name> \| --dataset geolife_sample\|foursquare_sample] [--seed 42] [--seeds 1] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md\|csv\|json\|latex\|bibtex\|svg] [--out file]` |
| 5 | `crowdos_evaluate_quality` | `taskId`, `method` (`truth-discovery\|majority\|outlier-mean`), `submissionsJson`, `inputPath` | `crowdos data quality --input <submissions.json> [--method truth-discovery\|majority\|outlier-mean] [--task-id t1] [--format json\|text]` |
| 6 | `crowdos_scaffold_plugin` | `name`, `packageName`, `outputDir` | `crowdos plugin scaffold --name <MyAlgo> [--package cn.example.crowdos] --out <dir>` |
| 7 | `crowdos_import_dataset` | `listSamples` (boolean), `sampleId` (`geolife_sample\|foursquare_sample`), `format` (`GEOLIFE\|FOURSQUARE\|TAXI`), `inputPath`, `rawContent`, `scenarioName`, `maxTasks`, `maxParticipants`, `timeSlots`, `taskRadius`, `seed`, `outPath` | `crowdos sim import --format geolife\|foursquare\|taxi [--input <file> \| --sample] [--tasks N] [--participants N] [--slots S] [--seed 42] [--out scenario.json]` and `crowdos sim import --list-samples [--format table\|md\|json]` |
| 8 | `crowdos_run_sweep` | `parameter` (`PARTICIPANT_COUNT\|TASK_COUNT\|MALICIOUS_RATIO\|RELIABILITY_FLOOR\|BUDGET_SCALE\|TIME_SLOTS\|PRIVACY_EPSILON`), `values` (number[]), `algorithms`, `preset`, `dataset`, `scenarioPath`, `seed`, `seeds` (default 3), `timeSlots`, `enableReliability`, `enableNoise`, `metric`, `format` (`md\|csv\|json\|latex\|bibtex\|svg`), `outPath` | `crowdos sim sweep --param <PARAM> --values <v1,v2,...> --algos <a,b\|all> [--preset <P> \| --dataset geolife_sample\|foursquare_sample \| --scenario <file.json>] [--seed 42] [--seeds 3] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md\|csv\|json\|latex\|svg\|bibtex] [--out <file>]` |
| 9 | `crowdos_live_snapshot` | `serverUrl`, `passcode`, `healthOnly` (boolean), `includeEvents` (boolean) | `crowdos live status [--server-url <url>] [--passcode <secret>] [--format json\|text]` and `crowdos live snapshot [--server-url <url>] [--passcode <secret>] [--format json\|text]` |
| 10 | `crowdos_live_action` | `action` (`load_preset\|create_task\|spawn_workers\|select_algorithm\|dispatch\|step\|reset\|configure_privacy\|evaluate_incentives\|privacy_tradeoff\|agent_chat`), `params` (object), `serverUrl`, `passcode` | `crowdos live action --action <name> [--params '<json>' \| --params-file <path>] [--server-url <url>] [--passcode <secret>]` |
| 11 | `crowdos_analyze_experiment` | `sourceType` (`BENCHMARK\|SWEEP\|INCENTIVE\|PRIVACY_TRADEOFF\|LIVE_SNAPSHOT`), `language` (`zh\|en`), `focusMetric`, `title`, `payload` (object), `serverUrl`, `passcode` | Calls `POST /api/v1/agent/analyze-experiment` on live `crowdos-server` (or deterministic local statistical fallback when offline with `payload`) |

Additional CLI entrypoints:
- Interactive LLM Agent with MeCo (AAMAS 2026) task memoization:
  `crowdos agent [--prompt "..."] [--memo-file .crowdos/memo.json]`
- Stdio JSON-RPC 2.0 MCP server:
  `crowdos mcp`

---

## 3. Live `crowdos-server` Bridge & Grounded Paper Conclusion Analysis

The 3 Milestone 7 live bridge tools connect your IDE / AI agent directly to a
running `crowdos-server` instance (default `http://127.0.0.1:8080`, override via
`serverUrl` / `--server-url` or `CROWDOS_SERVER_URL`; optional field passcode
via `passcode` / `--passcode` or `CROWDOS_SERVER_PASSCODE`, sent as
`X-CrowdOS-Passcode` header):

1. **Inspect live server state (`crowdos_live_snapshot` / `crowdos live status|snapshot`)**:
   - Pass `healthOnly: true` for lightweight telemetry (`GET /api/v1/system/health`), or omit it for full tasks, participants, assignments, leaderboard, and optional `recentEvents` (`GET /api/v1/system/snapshot`).
2. **Drive live map & experiments (`crowdos_live_action` / `crowdos live action`)**:
   - `load_preset` → `POST /api/v1/hybrid/preset` (e.g., `{"preset":"HETERO_COLLAB","seed":42,"clearExisting":true}`)
   - `create_task` → `POST /api/v1/tasks`
   - `spawn_workers` → `POST /api/v1/hybrid/spawn`
   - `select_algorithm` → `PUT /api/v1/algorithms/active` (e.g., `{"algorithm":"HeteroCollab"}`)
   - `dispatch` → `POST /api/v1/tasks/dispatch`
   - `step` → `POST /api/v1/hybrid/step`
   - `reset` → `POST /api/v1/hybrid/reset`
   - `configure_privacy` → `PUT /api/v1/privacy/config` (e.g., `{"enabled":true,"epsilon":0.5,"seed":42}`)
   - `evaluate_incentives` → `POST /api/v1/incentives/evaluate`
   - `privacy_tradeoff` → `POST /api/v1/privacy/tradeoff`
   - `agent_chat` → `POST /api/v1/agent/chat` (triggers server-side multi-step Web AI Agent workflow)
3. **Draft grounded paper conclusions (`crowdos_analyze_experiment`)**:
   - Calls `POST /api/v1/agent/analyze-experiment` when `crowdos-server` is reachable.
   - If `crowdos-server` is unreachable and `payload` is provided, automatically falls back to CrowdOS CLI's deterministic local statistical analyzer — generating CN/EN `executiveSummary`, `keyFindings`, `latexDiscussionSnippet`, `markdownReport`, `groundedMetrics`, and `citedPapers` strictly filtered to verified `@PaperReference` algorithms (zero fabricated citations!).

Quick CLI examples:

```bash
# Check live server health and full snapshot
crowdos live status --server-url http://127.0.0.1:8080 --format text
crowdos live snapshot --server-url http://127.0.0.1:8080 --format json

# Load HETERO_COLLAB preset, switch algorithm, enable Geo-DP, and dispatch
crowdos live action --action load_preset --params '{"preset":"HETERO_COLLAB","seed":42,"clearExisting":true}'
crowdos live action --action select_algorithm --params '{"algorithm":"HeteroCollab"}'
crowdos live action --action configure_privacy --params '{"enabled":true,"epsilon":0.5}'
crowdos live action --action dispatch --params '{}'
```

---

## 4. Real-World Dataset Import (`sim import` / `crowdos_import_dataset`)

CrowdOS supports importing three real-world spatiotemporal dataset formats into
normalized, reproducible `ScenarioSpec` JSON scenarios:

| Format (`--format`) | Source Data Type | Built-in Anonymized Sample (`sampleId`) | Key Extracted Properties |
|---|---|---|---|
| `GEOLIFE` (`geolife`, `plt`) | Microsoft Research GeoLife `.plt` GPS trajectories (single file, directory tree, or aggregated CSV) | `geolife_sample` (16 participants, 12 stay-point hotspot tasks, 3 time slots) | Equirectangular WGS84 → `[0, 100] × [0, 100]` projection, stay-point hotspot clustering, dynamic arrival slots |
| `FOURSQUARE` (`foursquare`, `gowalla`) | Urban POI check-in TSV/CSV traces (`user_id, venue_id, category, lat, lon, timestamp`) | `foursquare_sample` (20 participants, 14 multi-skill POI tasks, 3 time slots) | Deterministic POI category → multi-skill mapping (`noise, wifi`, `traffic, gps`, `air, temperature`, `photo, camera`) |
| `TAXI` (`taxi`, `rome-taxi`, `didi`) | Urban vehicle GPS trace CSV (`vehicle_id, timestamp, lat, lon`) | Local `--input <file>` or inline `rawContent` required | Corridor hotspot task extraction with `gps, traffic, camera` vehicle skills |

---

## 5. Reproducible Benchmarks, 7D Sweeps & Publication Export

### 5.1 Built-in Scenario Presets (6 Presets)

| Preset | Default Scale | Key Characteristics | Best Paired Algorithms |
|---|---|---|---|
| `CAMPUS_MCS` | 20 workers, 15 tasks, 4 slots | Uniform spatial layout, dynamic arrivals, budget + single-skill constraints | `T_Most`, `STCorrelatedMTA`, `TaskMe`, `OnlineMultiSkill` |
| `MULTI_SKILL` | 24 workers, 16 tasks, 1 slot | 6-sensor skill pool, 1–3 required skills per task, reliability + budget | `OnlineMultiSkill`, `STCorrelatedMTA`, `DefaultAlgo` |
| `DAG_WORKFLOW` | 20 workers, 15 tasks, 6 slots | Acyclic layered task dependencies (`DependenceConstraint`) | `CompactDAG`, `T_Most`, `DefaultAlgo` |
| `ROBUST_STRESS` | 30 workers, 20 tasks, 1 slot | Low-to-moderate worker reliability ($r_w \in [0.35, 0.75]$) stressing dropout risk | `RobustTA`, `T_Most`, `TaskMe`, `STCorrelatedMTA` |
| `CLUSTERED_HOTSPOTS` | 30 workers, 24 tasks, 4 slots | 3 Gaussian spatial hotspots, dynamic arrivals, budget constraints | `STCorrelatedMTA`, `TaskMe`, `GGA_I`, `T_Most` |
| `HETERO_COLLAB` | 24 workers (12 HUMAN / 6 UAV / 6 VEHICLE), 18 tasks | Human-Machine-Thing heterogeneous capabilities, battery/range/speed constraints | `HeteroCollab`, `STCorrelatedMTA`, `T_Most` |

### 5.2 Multi-Seed Benchmarks & 7-Dimension Parameter Sweeps

1. **Multi-Seed Statistical Benchmarks (`--seeds N` / `seeds: N`)**:
   - Pass `--seeds 5` (or `seeds: 5`) to aggregate **Mean ± Std** across deterministic consecutive seeds (`seed, seed+1, ..., seed+N-1`).
2. **7-Dimension Parameter Sensitivity Sweeps (`sim sweep` / `crowdos_run_sweep`)**:
   - `PARTICIPANT_COUNT`, `TASK_COUNT`, `MALICIOUS_RATIO`, `RELIABILITY_FLOOR`, `BUDGET_SCALE`, `TIME_SLOTS`, and **`PRIVACY_EPSILON`** (Geo-DP planar Laplace privacy budget sweep).
3. **Publication-Ready Export Formats (`--format` / `format`)**:
   - `md`, `csv`, `json`, `latex` (`booktabs` `table*` with bold winners), `bibtex` (strictly sourced from runtime `@PaperReference` + `@misc{crowdos_nwpu}`), and `svg` (Okabe-Ito colorblind-safe vector charts with ±1 SD error bars).

---

## 6. TRO Quality Evaluation & SPI Plugin Scaffolding

- **TRO Evaluators (`crowdos_evaluate_quality` / `crowdos data quality`)**:
  - `truth-discovery` (iterative weighted CRH truth discovery), `majority` (categorical voting), `outlier-mean` (MAD/IQR filtered mean).
- **Java 17 SPI Plugin Scaffolding (`crowdos_scaffold_plugin` / `crowdos plugin scaffold`)**:
  - Generates a standalone Java 17 Maven SPI project (`<maven.compiler.release>17</maven.compiler.release>`, CrowdOS `1.7.0`, `AlgoFactoryProvider` + `META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider` + JUnit 5 tests).
  - Follow JDK 17 LTS compatibility, Apache-2.0 headers, zero `System.out/err.print*` in library code, and verified-only `@PaperReference` metadata.
