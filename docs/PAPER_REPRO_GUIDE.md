# CrowdOS One-Click Paper Experiment Reproducibility Guide

> **Algorithm Registry Baseline**: **15 registered algorithms** (`5` built-in baselines + **`8` verified peer-reviewed `@PaperReference` SPI algorithms** + `2` CrowdOS heterogeneous/game-theoretic SPI extensions).
> **One-Click Runners**: [`scripts/paper/run_paper_experiments.ps1`](../scripts/paper/run_paper_experiments.ps1) (Windows PowerShell) and [`scripts/paper/run_paper_experiments.sh`](../scripts/paper/run_paper_experiments.sh) (Linux / macOS Bash), backed by `cn.crowdos.simsys.experiment.PaperReproRunner` and `StatisticalSignificanceAnalyzer`.

---

## 1. Verified Peer-Reviewed SPI Algorithm Catalog (8 Papers)

Every paper-backed algorithm registered via `AlgoFactoryProvider` carries a runtime-verified `@PaperReference` annotation (automatically exported to `references.bib` with zero fabricated entries):

| Algorithm | Venue | Year | Category | Verified Reference |
| --- | --- | :---: | --- | --- |
| `STCorrelatedMTA` | IEEE TMC | 2019 | Multi-Task Assignment | Wang et al., *Heterogeneous Multi-Task Assignment in Mobile Crowdsensing Using Spatiotemporal Correlation* |
| `CompactDAG` | IEEE TMC | 2022 | DAG Task Scheduling | Wang et al., *Compact Scheduling for Task Graph Oriented Mobile Crowdsourcing* |
| `OnlineMultiSkill` | IEEE TMC | 2023 | Multi-Skill Team Assembly | Han et al., *Online Organizing Large-Scale Heterogeneous Tasks and Multi-Skilled Participants in Mobile Crowdsensing* |
| `RobustTA` | IEEE TMC | 2023 | Robust / Fault-Tolerant TA | Wang et al., *Towards Robust Task Assignment in Mobile Crowdsensing Systems* |
| `TaskMe` | ACM UbiComp | 2016 | Multi-Task Trajectory TA | Liu et al., *TaskMe: Multi-Task Allocation in Mobile Crowd Sensing* |
| `PrivacyTruthfulAuction` | IEEE TMC | 2023 | Privacy-Preserving Auction | Wang et al., *Towards Privacy-Driven Truthful Incentives for Mobile Crowdsensing Under Untrusted Platform* |
| **`CCS_TA`** *(new)* | **ACM UbiComp** | **2015** | **Compressive Crowdsensing** | **Wang et al., *CCS-TA: Quality-Guaranteed Online Task Allocation in Compressive Crowdsensing*** |
| **`iCrowd`** *(new)* | **IEEE TMC** | **2016** | **Piggyback Crowdsensing** | **Xiong et al., *iCrowd: Near-Optimal Task Allocation for Piggyback Crowdsensing*** |

Non-paper CrowdOS SPI extensions (intentionally without `@PaperReference`): `HeteroCollab` (HMT UAV/Vehicle/Human scheduler) and `StackelbergIncentive` (budget-feasible posted-price game-theoretic extension). Built-in baselines: `DefaultAlgo`, `PTMost`, `T_Most`, `T_Random`, `GGA_I`.

---

## 2. One-Click Reproduction Commands

### Linux / macOS

```bash
bash scripts/paper/run_paper_experiments.sh \
  --out ./paper-repro-out \
  --seed 42 \
  --seeds 5 \
  --scenarios CAMPUS_MCS,CLUSTERED_HOTSPOTS,ROBUST_STRESS,HETERO_COLLAB,geolife_sample,foursquare_sample
```

### Windows PowerShell

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/paper/run_paper_experiments.ps1 `
  -OutDir .\paper-repro-out `
  -Seed 42 `
  -Seeds 5
```

### Generated Publication Bundle (23 Artifacts for Default 6 Scenarios)

- `tables/<scenario>.tex` — IEEE `booktabs` three-line LaTeX tables (`mean ± std`, column-best in `\textbf{...}`)
- `figures/<scenario>_completionRate.svg` & `<scenario>_avgTravelDistance.svg` — Okabe-Ito colorblind-safe vector SVG bar charts with `±1 SD` error bars
- `references.bib` — Runtime-verified BibTeX entries sourced strictly from `@PaperReference`
- `statistical_significance.md` & `statistical_significance.json` — Paired two-sided **Student's t-test**, **Wilcoxon signed-rank test**, **Cohen's d**, and **95% CI** vs `T_Most` baseline
- `SUMMARY.md` & `MANIFEST_SHA256.txt` — Run metadata and cryptographic integrity manifest

---

## 3. Verified Reference Results (`seed=42`, `seeds=5` `[42..46]`, `15` Algorithms)

Executed across all 6 default scenarios (`CAMPUS_MCS`, `CLUSTERED_HOTSPOTS`, `ROBUST_STRESS`, `HETERO_COLLAB`, `geolife_sample`, `foursquare_sample`; `enableReliability=true`, `enableNoise=true` on `CAMPUS_MCS` & `ROBUST_STRESS`, runtime ~`6.1s`):

### Highlights on `CAMPUS_MCS` (`20` participants, `15` tasks, `4` slots, `5` seeds)

| Algorithm | Venue | Completion Rate (%) ↑ | Total Cost ↓ | Avg Travel Dist ↓ | Runtime (ms) ↓ | Paired t-test vs `T_Most` (Cost / Comp.) |
| --- | --- | ---: | ---: | ---: | ---: | --- |
| **`CCS_TA`** | ACM UbiComp 2015 | `81.33 ± 12.82` | **`105.97 ± 20.11`** | `45.72 ± 5.23` | **`0.36 ± 0.16`** | Cost `-80.93` (`t=-8.182, p=0.0012 **, d=-3.659`) |
| **`iCrowd`** | IEEE TMC 2016 | **`100.00 ± 0.00`** | `266.11 ± 36.31` | `60.10 ± 8.85` | `0.68 ± 0.38` | Comp. `+13.33%` (`t=+2.828, p=0.0474 *, d=+1.265`) |
| `RobustTA` | IEEE TMC 2023 | `93.33 ± 4.71` | `235.04 ± 38.63` | `33.54 ± 4.67` | `0.36 ± 0.18` | Comp. `+6.67%` (`p=0.2302`) |
| `STCorrelatedMTA` | IEEE TMC 2019 | `82.67 ± 11.16` | `154.91 ± 26.17` | `19.86 ± 3.13` | `1.10 ± 0.56` | Cost `-31.99` (`t=-2.816, p=0.0480 *, d=-1.259`) |
| `PrivacyTruthfulAuction` | IEEE TMC 2023 | `85.33 ± 8.69` | `150.66 ± 30.54` | `19.54 ± 5.01` | `0.47 ± 0.42` | Cost `-36.23` (`p=0.0515`) |
| `HeteroCollab` | SPI Extension | `88.00 ± 7.30` | `163.23 ± 19.79` | `19.48 ± 4.22` | `0.61 ± 0.78` | Cost `-23.67` (`p=0.0571`) |
| `T_Most` *(baseline)* | Built-in | `86.67 ± 10.54` | `186.90 ± 6.49` | `17.17 ± 4.43` | `0.77 ± 0.51` | Baseline |

### Cross-Scenario Highlights

- **`CLUSTERED_HOTSPOTS` (`30` participants, `24` tasks, `4` slots)**: `iCrowd` achieves `97.50 ± 3.73%` completion (`+15.83%` vs `T_Most`, `t=6.517, p=0.0029 **, d=2.914`), while `RobustTA` & `StackelbergIncentive` achieve `93.33%` (`p=0.0086 **`).
- **`HETERO_COLLAB` (`24` HUMAN/UAV/VEHICLE nodes, `18` tasks, `3` slots)**: `iCrowd` achieves the #1 overall completion rate (`90.00%`).
- **Real Trace Datasets (`geolife_sample`, `foursquare_sample`)**: All 15 algorithms run deterministically across `seeds=[42..46]` with full `booktabs` tables, vector SVG charts, and paired statistical significance reports.

---

## 4. Integrating into IEEEtran / `nwputhesis` LaTeX Papers

```latex
\usepackage{booktabs}
% Include generated table directly:
\input{paper-repro-out/tables/CAMPUS_MCS.tex}

% Cite verified algorithms using keys from references.bib:
We benchmarked CCS-TA~\cite{wang2015_ccsta}, iCrowd~\cite{xiong2016_icrowd},
STCorrelatedMTA~\cite{wang2019_stcorrelatedmta}, and RobustTA~\cite{wang2023_robustta}
on CrowdOS~\cite{crowdos_nwpu}.
```
