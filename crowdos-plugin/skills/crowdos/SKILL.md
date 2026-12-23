---
name: crowdos
description: >-
  Run NWPU CrowdOS crowdsourcing and Mobile Crowd Sensing (MCS) workflows:
  inspect and recommend among 11 built-in and IEEE TMC / ACM UbiComp paper
  algorithms, generate deterministic seeded scenarios, import real-world
  GeoLife/Foursquare/Taxi datasets, execute task assignments, single- and
  multi-seed benchmarks, 6-dimension parameter sweeps, LaTeX/BibTeX/SVG
  publication exports, TRO truth discovery quality evaluation, and Java 8 SPI
  algorithm plugin scaffolding via crowdos-mcp or crowdos CLI.
---

# CrowdOS Operational Skill

Use this skill whenever the user wants to select or compare crowdsensing task
assignment algorithms, import real-world trajectory/POI datasets, generate or
benchmark MCS simulation scenarios (single-seed or multi-seed with Mean ± Std),
run parameter sensitivity sweeps, export paper-ready LaTeX/BibTeX/SVG artifacts,
evaluate Task Result Quality Optimization (TRO) submissions, or author a new
Java 8 SPI algorithm plugin for **CrowdOS 2.0**.

---

## 1. Registered Algorithms (11 Total) & Recommendation Guide

An initialized `CrowdKernel` with `crowdos-aaas` (`ALGO/`) on the classpath
registers **11 algorithms**: 5 built-in kernel algorithms and 6 top-venue paper
algorithms discovered automatically via Java SPI (`AlgoFactoryProvider`).

### 1.1 Built-in Kernel Algorithms (5)

| Algorithm | Supported Constraints | Core Strategy | Best Used For |
|---|---|---|---|
| `DefaultAlgo` | Any `Constraint` | Baseline eligibility filtering via `AbstractTask.canAssignTo(Participant)` | Sanity baseline on arbitrary custom constraints |
| `PTMost` | `POIConstraint` | Distance-matrix greedy matching prioritizing high-demand tasks and nearest workers | Spatial baseline (participant-task greedy) |
| `T_Most` | `POIConstraint` | Task-first distance-matrix greedy maximizing task coverage at minimal travel distance | Primary deterministic spatial baseline |
| `T_Random` | `POIConstraint` | Random start task + feasible distance-matrix greedy allocation | Statistical lower-bound baseline |
| `GGA_I` | `POIConstraint` | Grouping Genetic Algorithm optimizing multi-task routing distance over generations | Evolutionary spatial routing baseline (higher latency, strong distance optimization) |

### 1.2 NWPU Top-Venue Paper Algorithms via SPI (6)

All 6 paper algorithms carry verified `@PaperReference` metadata in `ALGO/`:

| Algorithm (SPI Name) | Paper Reference | Supported Constraints | Core Strategy | Recommend When |
|---|---|---|---|---|
| `STCorrelatedMTA` | Liang Wang, **Zhiwen Yu**, Daqing Zhang, **Bin Guo**, Chi Harold Liu. *Heterogeneous Multi-Task Assignment in Mobile Crowdsensing Using Spatiotemporal Correlation*. **IEEE TMC 2019** | `POIConstraint`, `BudgetConstraint`, `SkillSetConstraint`, `ReliabilityThresholdConstraint` | Two-stage solver: builds symmetric task spatiotemporal correlation matrix → budget/capacity-constrained marginal quality-per-cost greedy + bounded local move/swap refinement | Tasks cluster spatially/temporally (e.g., `CLUSTERED_HOTSPOTS`, `CAMPUS_MCS`, `geolife_sample`) with heterogeneous budgets and capacity limits |
| `CompactDAG` | Liang Wang, **Zhiwen Yu**, Qi Han, Dingqi Yang, Shirui Pan, Yuan Yao, Daqing Zhang. *Compact Scheduling for Task Graph Oriented Mobile Crowdsourcing*. **IEEE TMC 2022** | `DependenceConstraint`, `POIConstraint`, `BudgetConstraint` | Builds task DAG from `DependenceConstraint`, computes topological layers and critical-path priority, and clusters chained dependent tasks onto spatially proximate workers | Tasks have precedence/workflow dependencies (`DAG_WORKFLOW`) and minimizing makespan / handoff overhead matters |
| `OnlineMultiSkill` | Lei Han, **Zhiwen Yu**, Zhiyong Yu, Liang Wang, Houchun Yin, **Bin Guo**. *Online Organizing Large-Scale Heterogeneous Tasks and Multi-Skilled Participants in Mobile Crowdsensing*. **IEEE TMC 2023** | `SkillSetConstraint`, `BudgetConstraint`, `POIConstraint` | Online greedy team organizer selecting a single qualified worker or minimal collaborative team maximizing marginal uncovered skill gain per unit cost | Heterogeneous tasks require multiple sensor/skill tags (`MULTI_SKILL`, `foursquare_sample`) and collaborative team formation under budget |
| `RobustTA` | Liang Wang, **Zhiwen Yu**, Kaishun Wu, Dingqi Yang, En Wang, Tian Wang, Yihan Mei, **Bin Guo**. *Towards Robust Task Assignment in Mobile Crowdsensing Systems*. **IEEE TMC 2023** | `ReliabilityThresholdConstraint`, `POIConstraint`, `BudgetConstraint` | Monotone submodular redundant recruitment: iteratively adds backup workers maximizing marginal joint-success gain per cost until $1 - \prod_{w \in S}(1 - r_w) \ge \theta_t$ (default $\theta_t = 0.9$) | Workers have non-trivial dropout risk (`ROBUST_STRESS` or `enableReliability: true`) and high real completion rate is critical |
| `TaskMe` | Yan Liu, **Bin Guo**, Yang Wang, Wenle Wu, **Zhiwen Yu**, Daqing Zhang. *TaskMe: Multi-Task Allocation in Mobile Crowd Sensing*. **ACM UbiComp 2016** | `POIConstraint`, `BudgetConstraint`, `ReliabilityThresholdConstraint` | Dual-mode allocator overriding both `ParticipantSelectionAlgo` and `TaskAssignmentAlgo`: intentional minimum-detour (`FPMT`) and opportunistic low-overhead (`MPMT`) | General spatial multi-task allocation balancing low travel detour against participant load distribution |
| `PrivacyTruthfulAuction` | Zhibo Wang, Jingxin Li, Jiahui Hu, Ju Ren, Qian Wang, Zhetao Li, Yanjun Li. *Towards Privacy-Driven Truthful Incentives for Mobile Crowdsensing Under Untrusted Platform*. **IEEE TMC 2023** | `PrivacyLocationConstraint`, `POIConstraint`, `BudgetConstraint`, `ReliabilityThresholdConstraint` | Privacy-preserving reverse auction combining planar Laplace Geo-Indistinguishability / bid perturbation with monotone winner selection and Myerson critical-value truthful pricing (IR + DSIC + budget feasibility) | Untrusted platform setting requiring location/bid privacy, truthful reverse-auction incentives, or strict budget settlement |

### 1.3 Quick Recommendation Matrix

- **Budget + spatial correlation / hotspot reuse** → `STCorrelatedMTA` (compare against `T_Most`, `TaskMe`, `GGA_I`)
- **Precedence / task-graph dependencies (DAG)** → `CompactDAG` (compare against `DefaultAlgo`, `T_Most`)
- **Multi-skill heterogeneous sensing & team formation** → `OnlineMultiSkill` (compare against `STCorrelatedMTA`, `DefaultAlgo`)
- **Unreliable workers / dropout resilience** → `RobustTA` (compare against `T_Most`, `TaskMe`, `STCorrelatedMTA` with `enableReliability: true`)
- **Low-detour routing / opportunistic participation** → `TaskMe` (compare against `T_Most`, `PTMost`, `GGA_I`)
- **Location privacy + truthful reverse auction pricing** → `PrivacyTruthfulAuction` (compare against `STCorrelatedMTA`, `TaskMe`)

---

## 2. MCP Tools (`crowdos-mcp`, 8 Tools) & CLI Fallback

Prefer calling `crowdos-mcp` tools directly when the MCP server is active. If
MCP tools are unavailable, run the identical command via the executable Fat JAR
built with `mvn -B clean package`:

```text
java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar <subcommand> ...
```

### Tool-to-CLI Reference (8 MCP Tools)

| # | MCP Tool (`crowdos-mcp`) | Parameters | Equivalent CLI Command |
|---|---|---|---|
| 1 | `crowdos_list_algorithms` | `papersOnly` (boolean) | `crowdos algo list [--papers] [--format table\|md\|json]` |
| 2 | `crowdos_generate_scenario` | `preset` (`CAMPUS_MCS\|MULTI_SKILL\|DAG_WORKFLOW\|ROBUST_STRESS\|CLUSTERED_HOTSPOTS`), `seed`, `tasks`, `participants`, `outputPath` | `crowdos sim generate --preset <PRESET> [--seed 42] [--tasks N] [--participants N] [--out file.json]` |
| 3 | `crowdos_run_assignment` | `algorithm`, `scenarioPath`, `scenarioJson` | `crowdos task assign --algo <name> --scenario <file.json> [--out file.json]` |
| 4 | `crowdos_run_benchmark` | `algorithms`, `preset`, `dataset` (`geolife_sample\|foursquare_sample`), `scenarioPath`, `seed`, `seeds` (default 1; >1 runs Mean ± Std), `timeSlots`, `enableReliability`, `enableNoise`, `metric`, `format` (`md\|csv\|json\|latex\|bibtex\|svg`), `outPath` | `crowdos sim benchmark --algos <a,b\|all> [--scenario <file.json> \| --preset <name> \| --dataset geolife_sample\|foursquare_sample] [--seed 42] [--seeds 1] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md\|csv\|json\|latex\|bibtex\|svg] [--out file]` |
| 5 | `crowdos_evaluate_quality` | `taskId`, `method` (`truth-discovery\|majority\|outlier-mean`), `submissionsJson`, `inputPath` | `crowdos data quality --input <submissions.json> [--method truth-discovery\|majority\|outlier-mean] [--task-id t1] [--format json\|text]` |
| 6 | `crowdos_scaffold_plugin` | `name`, `packageName`, `outputDir` | `crowdos plugin scaffold --name <MyAlgo> [--package cn.example.crowdos] --out <dir>` |
| 7 | `crowdos_import_dataset` | `listSamples` (boolean), `sampleId` (`geolife_sample\|foursquare_sample`), `format` (`GEOLIFE\|FOURSQUARE\|TAXI`), `inputPath`, `rawContent`, `scenarioName`, `maxTasks`, `maxParticipants`, `timeSlots`, `taskRadius`, `seed`, `outPath` | `crowdos sim import --format geolife\|foursquare\|taxi [--input <file> \| --sample] [--tasks N] [--participants N] [--slots S] [--seed 42] [--out scenario.json]` and `crowdos sim import --list-samples [--format table\|md\|json]` |
| 8 | `crowdos_run_sweep` | `parameter` (`PARTICIPANT_COUNT\|TASK_COUNT\|MALICIOUS_RATIO\|RELIABILITY_FLOOR\|BUDGET_SCALE\|TIME_SLOTS`), `values` (number[]), `algorithms`, `preset`, `dataset`, `scenarioPath`, `seed`, `seeds` (default 3), `timeSlots`, `enableReliability`, `enableNoise`, `metric`, `format` (`md\|csv\|json\|latex\|bibtex\|svg`), `outPath` | `crowdos sim sweep --param <PARAM> --values <v1,v2,...> --algos <a,b\|all> [--preset <P> \| --dataset geolife_sample\|foursquare_sample \| --scenario <file.json>] [--seed 42] [--seeds 3] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md\|csv\|json\|latex\|svg\|bibtex] [--out <file>]` |

Additional CLI entrypoints:
- Interactive LLM Agent with MeCo (AAMAS 2026) task memoization:
  `crowdos agent [--prompt "..."] [--memo-file .crowdos/memo.json]`
- Stdio JSON-RPC 2.0 MCP server:
  `crowdos mcp`

---

## 3. Real-World Dataset Import (`sim import` / `crowdos_import_dataset`)

CrowdOS supports importing three real-world spatiotemporal dataset formats into
normalized, reproducible `ScenarioSpec` JSON scenarios:

| Format (`--format`) | Source Data Type | Built-in Anonymized Sample (`sampleId`) | Key Extracted Properties |
|---|---|---|---|
| `GEOLIFE` (`geolife`, `plt`) | Microsoft Research GeoLife `.plt` GPS trajectories (single file, directory tree, or aggregated CSV) | `geolife_sample` (16 participants, 12 stay-point hotspot tasks, 3 time slots) | Equirectangular WGS84 → `[0, 100] × [0, 100]` projection, stay-point hotspot clustering, dynamic arrival slots |
| `FOURSQUARE` (`foursquare`, `gowalla`) | Urban POI check-in TSV/CSV traces (`user_id, venue_id, category, lat, lon, timestamp`) | `foursquare_sample` (20 participants, 14 multi-skill POI tasks, 3 time slots) | Deterministic POI category → multi-skill mapping (`noise, wifi`, `traffic, gps`, `air, temperature`, `photo, camera`) |
| `TAXI` (`taxi`, `rome-taxi`, `didi`) | Urban vehicle GPS trace CSV (`vehicle_id, timestamp, lat, lon`) | Local `--input <file>` or inline `rawContent` required | Corridor hotspot task extraction with `gps, traffic, camera` vehicle skills |

Quick CLI examples:

```bash
# List bundled anonymized research sample datasets
crowdos sim import --list-samples --format md

# Import built-in GeoLife sample to scenario JSON
crowdos sim import --format geolife --sample --tasks 12 --participants 16 --slots 3 --seed 42 --out geolife.json

# Import a custom local taxi GPS trace CSV
crowdos sim import --format taxi --input ./rome_taxi.csv --tasks 15 --participants 25 --slots 4 --out taxi.json
```

---

## 4. Reproducible Benchmarks, Parameter Sweeps & Publication Export

### 4.1 Built-in Scenario Presets (`SyntheticScenarioGenerator.Preset`)

| Preset | Default Scale | Key Characteristics | Best Paired Algorithms |
|---|---|---|---|
| `CAMPUS_MCS` | 20 workers, 15 tasks, 4 slots | Uniform spatial layout, dynamic arrivals, budget + single-skill constraints | `T_Most`, `STCorrelatedMTA`, `TaskMe`, `OnlineMultiSkill` |
| `MULTI_SKILL` | 24 workers, 16 tasks, 1 slot | 6-sensor skill pool, 1–3 required skills per task, reliability + budget | `OnlineMultiSkill`, `STCorrelatedMTA`, `DefaultAlgo` |
| `DAG_WORKFLOW` | 20 workers, 15 tasks, 6 slots | Acyclic layered task dependencies (`DependenceConstraint`) | `CompactDAG`, `T_Most`, `DefaultAlgo` |
| `ROBUST_STRESS` | 30 workers, 20 tasks, 1 slot | Low-to-moderate worker reliability ($r_w \in [0.35, 0.75]$) stressing dropout risk | `RobustTA`, `T_Most`, `TaskMe`, `STCorrelatedMTA` |
| `CLUSTERED_HOTSPOTS` | 30 workers, 24 tasks, 4 slots | 3 Gaussian spatial hotspots, dynamic arrivals, budget constraints | `STCorrelatedMTA`, `TaskMe`, `GGA_I`, `T_Most` |

### 4.2 Multi-Seed Benchmarks & Parameter Sweeps

1. **Multi-Seed Statistical Benchmarks (`--seeds N` / `seeds: N`)**:
   - Pass `--seeds 5` (or `seeds: 5` in `crowdos_run_benchmark`) to run `MultiSeedBenchmarkRunner` across consecutive deterministic seeds (`seed, seed+1, ..., seed+N-1`) and aggregate **Mean ± Std** (unbiased sample standard deviation).
   - Works seamlessly with `--preset <P>`, `--dataset geolife_sample|foursquare_sample`, or `--scenario <file.json>`.
2. **6-Dimension Parameter Sensitivity Sweeps (`sim sweep` / `crowdos_run_sweep`)**:
   - `PARTICIPANT_COUNT`: scale worker supply (e.g., `10,20,30,40`)
   - `TASK_COUNT`: scale sensing demand (e.g., `8,16,24`)
   - `MALICIOUS_RATIO`: sweep adversarial sensing worker ratio in `[0.0, 1.0]` (automatically activates TRO noise evaluation for `truthMae`)
   - `RELIABILITY_FLOOR`: sweep minimum worker reliability in `[0.0, 1.0]` (automatically activates stochastic dropout simulation for `completionRate`)
   - `BUDGET_SCALE`: scale task budgets (e.g., `0.6,1.0,1.4`)
   - `TIME_SLOTS`: sweep temporal horizon slots (e.g., `1,3,6`)
3. **Publication-Ready Export Formats (`--format` / `format`)**:
   - `md`: Clean Markdown table (`Mean ± Std` for multi-seed/sweep)
   - `csv`: RFC-4180 CSV with full mean & std columns for Python/R/Excel plotting
   - `json`: Complete structured report JSON
   - `latex`: Camera-ready LaTeX `booktabs` `table*` with `mean $\pm$ std`, automatic `\textbf{...}` column-winner highlighting, and full LaTeX special-character escaping
   - `bibtex`: Verified BibTeX bibliography sourced **strictly** from runtime `@PaperReference` metadata in `AlgorithmCatalog` plus the CrowdOS platform `@misc{crowdos_nwpu}` entry (never fabricates references)
   - `svg`: Standalone vector publication figure (bar chart for benchmarks, multi-series line chart for sweeps) using the Okabe-Ito colorblind-safe palette, distinct markers, and ±1 SD error bars (select metric via `--metric` / `metric`)

Quick publication pipeline examples:

```bash
# Multi-seed benchmark on real GeoLife dataset -> camera-ready LaTeX table + BibTeX + SVG bar chart
crowdos sim benchmark --algos RobustTA,STCorrelatedMTA,TaskMe,T_Most --dataset geolife_sample --seed 42 --seeds 5 --reliability --format latex --out table_geolife.tex
crowdos sim benchmark --algos RobustTA,STCorrelatedMTA,TaskMe,T_Most --dataset geolife_sample --seed 42 --seeds 5 --reliability --format bibtex --out refs.bib
crowdos sim benchmark --algos RobustTA,STCorrelatedMTA,TaskMe,T_Most --dataset geolife_sample --seed 42 --seeds 5 --reliability --metric completionRate --format svg --out fig_geolife.svg

# Parameter sensitivity sweep -> standalone SVG line chart + LaTeX sensitivity table
crowdos sim sweep --param RELIABILITY_FLOOR --values 0.3,0.5,0.7,0.9 --algos RobustTA,STCorrelatedMTA,T_Most --preset ROBUST_STRESS --seed 42 --seeds 5 --metric completionRate --format svg --out fig_rel_sweep.svg
crowdos sim sweep --param MALICIOUS_RATIO --values 0.0,0.1,0.2,0.3 --algos RobustTA,STCorrelatedMTA,T_Most --dataset foursquare_sample --seed 42 --seeds 3 --metric truthMae --format latex --out tab_malicious.tex
```

### 4.3 Interpreting Benchmark Metrics (`MetricKey`)

| Metric (`--metric` / `metric`) | Range / Direction | Interpretation |
|---|---|---|
| `assignmentRate` | `[0, 1]` (higher is better) | Fraction of total tasks that received at least one assigned participant (`assignedTasks / totalTasks`). Low values indicate tight skill/budget/radius infeasibility. |
| `completionRate` | `[0, 1]` (higher is better) | Fraction of total tasks actually completed (`completedTasks / totalTasks`). When `enableReliability: true`, the gap `assignmentRate - completionRate` directly measures worker dropout loss; `RobustTA` narrows this gap via redundant backup workers. |
| `totalTravelDistance` / `avgTravelDistance` | `>= 0` (lower is better) | Cumulative (and per-assigned-task) Euclidean travel distance via `Coordinate.distanceTo()`. Watch for distance vs. completion trade-offs. |
| `totalCost` | `>= 0` (lower is better) | Aggregate participant bid / incentive cost across assigned workers; critical when comparing budget-aware or auction mechanisms (`STCorrelatedMTA`, `PrivacyTruthfulAuction`). |
| `workloadGini` / `workloadStdDev` | `[0, 1]` / `>= 0` (lower is fairer) | Gini coefficient (`0.0` = perfectly uniform) and standard deviation of task assignments across participants. `TaskMe` (`MPMT`) and balanced allocators aim to reduce concentration. |
| `truthMae` | `>= 0` or `N/A` (lower is better) | Mean Absolute Error between TRO-aggregated numeric estimate and ground-truth `trueValue` when `enableNoise: true` (or `MALICIOUS_RATIO` sweep). |
| `runtimeMillis` | `>= 0` ms (lower is faster) | Wall-clock scheduling latency. Greedy/correlated algorithms run in sub-millisecond to low-millisecond ranges; `GGA_I` takes longer due to evolutionary generations. |

---

## 5. TRO Quality Evaluation Workflow (`DataService`)

Use `crowdos_evaluate_quality` (or `crowdos data quality`) to aggregate crowd
submissions (`TaskSubmission` JSON array) and flag anomalous or adversarial
participants:

- **`truth-discovery`** (`WeightedTruthDiscoveryEvaluator`): Iterative CRH-style weighted truth discovery alternating between truth estimates and worker reliability weights until convergence. Default choice for noisy continuous sensing or mixed-reliability workers.
- **`majority`** (`MajorityVotingEvaluator`): Discrete majority voting on `categoryValue` labels. Use for classification/annotation tasks.
- **`outlier-mean`** (`OutlierFilteredMeanEvaluator`): MAD/IQR outlier rejection followed by mean aggregation on `numericValue`. Use for continuous physical measurements (PM2.5, decibels, temperature) with extreme sensor glitches or malicious spikes.

Expected `TaskSubmission` JSON element fields:

```json
[
  {"taskId": "t1", "participantId": "w1", "numericValue": 42.1, "timestamp": 1700000001000},
  {"taskId": "t1", "participantId": "w2", "numericValue": 41.8, "timestamp": 1700000002000},
  {"taskId": "t1", "participantId": "w3", "numericValue": 999.0, "timestamp": 1700000003000}
]
```

(For `majority`, provide `"categoryValue": "sunny"` instead of `"numericValue"`.)

---

## 6. Scaffolding & Verifying a New Java 8 SPI Algorithm Plugin

1. **Generate the plugin skeleton**:
   - Call `crowdos_scaffold_plugin(name: "MyAlgo", packageName: "cn.example.crowdos", outputDir: "./my-crowdos-plugin")`
   - Or CLI: `crowdos plugin scaffold --name MyAlgo --package cn.example.crowdos --out ./my-crowdos-plugin`
2. **Implement the algorithm in strict Java 8**:
   - Extend `AlgoFactoryAdapter` (general constraints/multi-stage) or `AbstractDistanceMatrixAlgoFactory` (distance-matrix solvers implementing `solve(...)`).
   - Add the standard CrowdOS Apache-2.0 copyright header to every new `.java` file.
   - If the algorithm implements a published paper, annotate the factory/provider with verified `@PaperReference(title, authors, venue, year, category, summary)`. Never invent citations.
   - Handle edge cases cleanly: empty tasks/participants, `workerNum < taskNum`, missing optional constraints, zero distances, and `NaN`/divide-by-zero guards.
   - Avoid `System.out.print*` inside library classes.
3. **Verify SPI registration**:
   - Confirm `src/main/resources/META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider` lists the fully qualified `AlgoFactoryProvider` class name.
4. **Write JUnit 5 tests & build**:
   - Cover (a) SPI auto-discovery via `kernel.initial()` + `kernel.getRegisteredAlgorithms()` + `kernel.algoSelect("MyAlgo")`, (b) domain correctness assertions, and (c) empty/degenerate boundary cases.
   - Run `mvn -B test` (and `mvn -B clean package` for packaging verification) and confirm 0 failures and 0 skipped tests.
