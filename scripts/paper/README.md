# CrowdOS One-Click Paper Reproducibility Suite

Reproduce the full CrowdOS multi-seed benchmark suite across synthetic presets and real-world trajectory datasets in a single command, outputting publication-ready IEEE `booktabs` LaTeX tables, Okabe-Ito colorblind-safe vector SVG figures, verified runtime `@PaperReference` BibTeX, paired statistical significance reports, and SHA-256 checksum manifests.

## Prerequisites

- **JDK 17+** (`JAVA_HOME` or `java` on `PATH`)
- **Maven 3.9+** (`MAVEN_HOME` / `M2_HOME` or `mvn` on `PATH`)
- No Python, R, or Node.js runtime is required — all simulation, statistical tests, and SVG/LaTeX/BibTeX generation run in pure JDK 17 via `cn.crowdos.simsys.experiment.PaperReproRunner`.

## Quick Start

### Windows (PowerShell 5.1+)

```powershell
# Full 6-scenario x 5-seed publication reproducibility suite (all 15 algorithms)
powershell -ExecutionPolicy Bypass -File .\scripts\paper\run_paper_experiments.ps1

# Fast 2-seed smoke test on 2 scenarios (reusing already-compiled classes)
powershell -ExecutionPolicy Bypass -File .\scripts\paper\run_paper_experiments.ps1 `
  -OutDir .\paper-repro-smoke `
  -Seed 42 `
  -Seeds 2 `
  -Scenarios "CAMPUS_MCS,geolife_sample" `
  -SkipBuild
```

### Linux / macOS (Bash)

```bash
# Full 6-scenario x 5-seed publication reproducibility suite (all 15 algorithms)
./scripts/paper/run_paper_experiments.sh

# Fast 2-seed smoke test on 2 scenarios (offline / cached classes)
./scripts/paper/run_paper_experiments.sh \
  --out ./paper-repro-smoke \
  --seed 42 \
  --seeds 2 \
  --scenarios "CAMPUS_MCS,geolife_sample" \
  --skip-build
```

## CLI Parameters

| PowerShell Flag | Bash Flag | Default | Description |
| --- | --- | --- | --- |
| `-OutDir <path>` | `--out <path>` | `./paper-repro-out` | Destination directory for generated artifacts |
| `-Seed <int>` | `--seed <int>` | `42` | Base random seed (`Seed` .. `Seed + Seeds - 1`) |
| `-Seeds <int>` | `--seeds <int>` | `5` | Number of consecutive seeds per scenario |
| `-Scenarios <csv>` | `--scenarios <csv>` | `CAMPUS_MCS,CLUSTERED_HOTSPOTS,ROBUST_STRESS,HETERO_COLLAB,geolife_sample,foursquare_sample` | Comma-separated synthetic presets (`CAMPUS_MCS`, `CLUSTERED_HOTSPOTS`, `MULTI_SKILL`, `DAG_WORKFLOW`, `ROBUST_STRESS`, `HETERO_COLLAB`) and/or real dataset samples (`geolife_sample`, `foursquare_sample`) |
| `-SkipBuild` | `--skip-build` | *(off)* | Skip Maven compilation and reuse compiled `target/classes` and classpath cache |
| `-Offline` | `--offline` | *(off)* | Pass `-o` (offline mode) to Maven using local `~/.m2/repository` |

## 15-Algorithm Baseline Discovered Automatically

`PaperReproRunner` auto-discovers all 15 registered algorithms via `BenchmarkRunner.discoverAlgorithms()` and `ServiceLoader<AlgoFactoryProvider>`:

1. **5 Kernel Built-In Baselines**: `DefaultAlgo`, `T_Most`, `T_Random`, `PTMost`, `GGA_I`
2. **8 Verified `@PaperReference` Peer-Reviewed SPI Algorithms**:
   - `STCorrelatedMTA` (IEEE TMC 2019)
   - `CompactDAG` (IEEE TMC 2022)
   - `OnlineMultiSkill` (IEEE TMC 2022)
   - `RobustTA` (IEEE TMC 2023)
   - `TaskMe` (ACM UbiComp 2016)
   - `PrivacyTruthfulAuction` (IEEE TMC 2023)
   - `CCS_TA` (ACM UbiComp 2015 — compressive crowdsensing)
   - `iCrowd` (IEEE TMC 2016 — piggyback crowdsensing k-depth coverage)
3. **2 CrowdOS SPI Extensions (non-paper, no `@PaperReference`)**: `HeteroCollab`, `StackelbergIncentive`

> **Academic Integrity Guarantee**: `references.bib` is extracted strictly at runtime from `@PaperReference` annotations on the 8 peer-reviewed SPI algorithms (plus the CrowdOS platform entry). Non-paper SPI extensions (`HeteroCollab`, `StackelbergIncentive`) are never assigned fabricated citations.

## Generated Output Structure

```text
paper-repro-out/
├── SUMMARY.md                                  # Scenario/seed/algorithm overview & file index
├── references.bib                              # Runtime-extracted verified @PaperReference BibTeX
├── statistical_significance.md                 # Markdown paired significance tables vs. T_Most
├── statistical_significance.json               # Machine-readable significance test metrics
├── MANIFEST_SHA256.txt                         # SHA-256 checksums for every generated artifact
├── tables/
│   ├── CAMPUS_MCS.tex                          # IEEE booktabs multi-seed mean +/- SD LaTeX table
│   ├── CLUSTERED_HOTSPOTS.tex
│   ├── ROBUST_STRESS.tex
│   ├── HETERO_COLLAB.tex
│   ├── geolife_sample.tex
│   └── foursquare_sample.tex
└── figures/
    ├── CAMPUS_MCS_completionRate.svg           # Okabe-Ito colorblind-safe vector bar chart
    ├── CAMPUS_MCS_avgTravelDistance.svg
    ├── ...
    └── foursquare_sample_avgTravelDistance.svg
```

### Statistical Significance Report Details

`statistical_significance.md` and `statistical_significance.json` pair every algorithm against the `T_Most` baseline across the exact same seed sequence on `COMPLETION_RATE`, `AVG_TRAVEL_DISTANCE`, and `TOTAL_COST`:

- **Paired two-sided Student's *t*-test** (exact regularized incomplete beta *p*-value)
- **Two-sided Wilcoxon signed-rank test** (exact permutation enumeration for `m <= 16`, continuity-corrected normal approximation for `m > 16`)
- **Paired Cohen's *d*** effect size and **95% confidence interval** (`meanDiff +/- t_{0.975, df} * SE`)
- Significance flags at `p < 0.05` (`*`) and `p < 0.01` (`**`)

## Integrating Artifacts into an IEEE LaTeX Paper

1. Add `booktabs` (and `graphicx` / `svg` or converted PDF figures) to your LaTeX preamble:

   ```latex
   \usepackage{booktabs}
   \usepackage{graphicx}
   ```

2. Include any generated multi-seed table directly:

   ```latex
   \input{paper-repro-out/tables/CAMPUS_MCS.tex}
   ```

3. Cite the verified bibliography without manual edits:

   ```latex
   \bibliographystyle{IEEEtran}
   \bibliography{paper-repro-out/references}
   ```

4. Verify artifact integrity before archival or camera-ready submission:

   ```bash
   (cd paper-repro-out && sha256sum -c MANIFEST_SHA256.txt)
   ```
