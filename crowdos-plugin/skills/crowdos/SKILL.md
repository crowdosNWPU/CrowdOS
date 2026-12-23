---
name: crowdos
description: >-
  Run NWPU CrowdOS crowdsourcing and Mobile Crowd Sensing (MCS) workflows:
  inspect and recommend among 11 built-in and IEEE TMC / ACM UbiComp paper
  algorithms, generate deterministic seeded scenarios, execute task assignments
  and multi-algorithm benchmarks, evaluate TRO truth discovery quality, and
  scaffold verified Java 8 SPI algorithm plugins via crowdos-mcp or crowdos CLI.
---

# CrowdOS Operational Skill

Use this skill whenever the user wants to select or compare crowdsensing task
assignment algorithms, generate or benchmark MCS simulation scenarios, evaluate
Task Result Quality Optimization (TRO) submissions, or author a new Java 8 SPI
algorithm plugin for **CrowdOS 2.0**.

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
| `STCorrelatedMTA` | Liang Wang, **Zhiwen Yu**, Daqing Zhang, **Bin Guo**, Chi Harold Liu. *Heterogeneous Multi-Task Assignment in Mobile Crowdsensing Using Spatiotemporal Correlation*. **IEEE TMC 2019** | `POIConstraint`, `BudgetConstraint`, `SkillSetConstraint`, `ReliabilityThresholdConstraint` | Two-stage solver: builds symmetric task spatiotemporal correlation matrix → budget/capacity-constrained marginal quality-per-cost greedy + bounded local move/swap refinement | Tasks cluster spatially/temporally (e.g., `CLUSTERED_HOTSPOTS`, `CAMPUS_MCS`) with heterogeneous budgets and capacity limits |
| `CompactDAG` | Liang Wang, **Zhiwen Yu**, Qi Han, Dingqi Yang, Shirui Pan, Yuan Yao, Daqing Zhang. *Compact Scheduling for Task Graph Oriented Mobile Crowdsourcing*. **IEEE TMC 2022** | `DependenceConstraint`, `POIConstraint`, `BudgetConstraint` | Builds task DAG from `DependenceConstraint`, computes topological layers and critical-path priority, and clusters chained dependent tasks onto spatially proximate workers | Tasks have precedence/workflow dependencies (`DAG_WORKFLOW`) and minimizing makespan / handoff overhead matters |
| `OnlineMultiSkill` | Lei Han, **Zhiwen Yu**, Zhiyong Yu, Liang Wang, Houchun Yin, **Bin Guo**. *Online Organizing Large-Scale Heterogeneous Tasks and Multi-Skilled Participants in Mobile Crowdsensing*. **IEEE TMC 2023** | `SkillSetConstraint`, `BudgetConstraint`, `POIConstraint` | Online greedy team organizer selecting a single qualified worker or minimal collaborative team maximizing marginal uncovered skill gain per unit cost | Heterogeneous tasks require multiple sensor/skill tags (`MULTI_SKILL`) and collaborative team formation under budget |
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

## 2. MCP Tools (`crowdos-mcp`) & CLI Fallback

Prefer calling `crowdos-mcp` tools directly when the MCP server is active. If
MCP tools are unavailable, run the identical command via the executable Fat JAR
built with `mvn -B clean package`:

```text
java -jar crowdos-cli/target/crowdos-cli-1.0.4.jar <subcommand> ...
```

### Tool-to-CLI Reference

| # | MCP Tool (`crowdos-mcp`) | Parameters | Equivalent CLI Command |
|---|---|---|---|
| 1 | `crowdos_list_algorithms` | `papersOnly` (boolean) | `crowdos algo list [--papers] [--format table\|md\|json]` |
| 2 | `crowdos_generate_scenario` | `preset` (`CAMPUS_MCS\|MULTI_SKILL\|DAG_WORKFLOW\|ROBUST_STRESS\|CLUSTERED_HOTSPOTS`), `seed`, `tasks`, `participants`, `outputPath` | `crowdos sim generate --preset <PRESET> [--seed 42] [--tasks N] [--participants N] [--out file.json]` |
| 3 | `crowdos_run_assignment` | `algorithm`, `scenarioPath`, `scenarioJson` | `crowdos task assign --algo <name> --scenario <file.json> [--out file.json]` |
| 4 | `crowdos_run_benchmark` | `algorithms`, `preset`, `scenarioPath`, `seed`, `timeSlots`, `enableReliability`, `enableNoise`, `format` (`md\|csv\|json`) | `crowdos sim benchmark --algos <a,b\|all> --scenario <file.json> [--seed 42] [--slots 1] [--reliability] [--noise] [--format md\|csv\|json] [--out file]` |
| 5 | `crowdos_evaluate_quality` | `taskId`, `method` (`truth-discovery\|majority\|outlier-mean`), `submissionsJson`, `inputPath` | `crowdos data quality --input <submissions.json> [--method truth-discovery\|majority\|outlier-mean] [--task-id t1] [--format json\|text]` |
| 6 | `crowdos_scaffold_plugin` | `name`, `packageName`, `outputDir` | `crowdos plugin scaffold --name <MyAlgo> [--package cn.example.crowdos] --out <dir>` |

Additional CLI entrypoints:
- Interactive LLM Agent with MeCo (AAMAS 2026) task memoization:
  `crowdos agent [--prompt "..."] [--memo-file .crowdos/memo.json]`
- Stdio JSON-RPC 2.0 MCP server:
  `crowdos mcp`

---

## 3. Running Reproducible Seeded Benchmarks

### 3.1 Built-in Scenario Presets (`SyntheticScenarioGenerator.Preset`)

| Preset | Default Scale | Key Characteristics | Best Paired Algorithms |
|---|---|---|---|
| `CAMPUS_MCS` | 20 workers, 15 tasks, 4 slots | Uniform spatial layout, dynamic arrivals, budget + single-skill constraints | `T_Most`, `STCorrelatedMTA`, `TaskMe`, `OnlineMultiSkill` |
| `MULTI_SKILL` | 24 workers, 16 tasks, 1 slot | 6-sensor skill pool, 1–3 required skills per task, reliability + budget | `OnlineMultiSkill`, `STCorrelatedMTA`, `DefaultAlgo` |
| `DAG_WORKFLOW` | 20 workers, 15 tasks, 6 slots | Acyclic layered task dependencies (`DependenceConstraint`) | `CompactDAG`, `T_Most`, `DefaultAlgo` |
| `ROBUST_STRESS` | 30 workers, 20 tasks, 1 slot | Low-to-moderate worker reliability ($r_w \in [0.35, 0.75]$) stressing dropout risk | `RobustTA`, `T_Most`, `TaskMe`, `STCorrelatedMTA` |
| `CLUSTERED_HOTSPOTS` | 30 workers, 24 tasks, 4 slots | 3 Gaussian spatial hotspots, dynamic arrivals, budget constraints | `STCorrelatedMTA`, `TaskMe`, `GGA_I`, `T_Most` |

### 3.2 Benchmark Execution Workflow

1. **Confirm available algorithms** with `crowdos_list_algorithms(papersOnly: false)` if comparing custom SPI plugins alongside built-ins.
2. **Generate or select a deterministic scenario**:
   - Use `crowdos_generate_scenario` with an explicit `seed` (e.g., `seed: 42`) and save to an `outputPath` if multiple runs must share the exact JSON input, **or** pass `preset` + `seed` directly into `crowdos_run_benchmark`.
3. **Run `crowdos_run_benchmark`** comparing baselines + paper algorithms:
   - Set `enableReliability: true` whenever evaluating worker completion under dropout uncertainty (essential on `ROBUST_STRESS` to observe why redundant recruitment in `RobustTA` lifts `completionRate`).
   - Set `enableNoise: true` whenever evaluating end-to-end TRO sensing accuracy (`truthMae`).
   - Use `format: "md"` for paper-ready Markdown tables, `format: "csv"` for Python/Excel plotting, or `format: "json"` for programmatic analysis.
4. **Always report experimental parameters** (`preset`/`scenarioPath`, `seed`, `timeSlots`, `enableReliability`, `enableNoise`) with the results table so any teammate can reproduce identical numbers.

### 3.3 Interpreting Benchmark Metrics (`SimulationResult`)

| Metric | Range / Direction | Interpretation |
|---|---|---|
| `assignmentRate` | `[0, 1]` (higher is better) | Fraction of total tasks that received at least one assigned participant (`assignedTasks / totalTasks`). Low values indicate tight skill/budget/radius infeasibility. |
| `completionRate` | `[0, 1]` (higher is better) | Fraction of total tasks actually completed (`completedTasks / totalTasks`). When `enableReliability: true`, the gap `assignmentRate - completionRate` directly measures worker dropout loss; `RobustTA` narrows this gap via redundant backup workers. |
| `totalTravelDistance` (and `avgTravelDistance`) | `>= 0` (lower is better) | Cumulative (and per-assigned-task) Euclidean travel distance via `Coordinate.distanceTo()`. Watch for distance vs. completion trade-offs (redundant assignment increases travel distance to gain completion reliability). |
| `totalCost` | `>= 0` (lower is better) | Aggregate participant bid / incentive cost across assigned workers; critical when comparing budget-aware or auction mechanisms (`STCorrelatedMTA`, `PrivacyTruthfulAuction`). |
| `workloadGini` (and `workloadStdDev`) | `[0, 1]` (lower is fairer) | Gini coefficient of task assignments across participants (`0.0` = perfectly uniform workload; closer to `1.0` = heavy concentration on a few "super-workers"). `TaskMe` (`MPMT`) and balanced allocators aim to reduce concentration. |
| `truthMae` | `>= 0` or `N/A` (lower is better) | Mean Absolute Error between TRO-aggregated numeric estimate and ground-truth `trueValue` when `enableNoise: true` (`null`/`N/A` if noise evaluation is off). Multiple redundant readings typically reduce `truthMae`. |
| `runtimeMillis` | `>= 0` ms (lower is faster) | Wall-clock scheduling latency. Greedy/correlated algorithms typically run in sub-millisecond to low-millisecond ranges; `GGA_I` takes longer due to evolutionary generations. |

---

## 4. TRO Quality Evaluation Workflow (`DataService`)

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

## 5. Scaffolding & Verifying a New Java 8 SPI Algorithm Plugin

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
