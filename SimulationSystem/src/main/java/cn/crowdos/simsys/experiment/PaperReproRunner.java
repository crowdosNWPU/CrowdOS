/*
 * Copyright 2019-2025 CrowdOS Group, Northwestern Polytechnical University. <https://github.com/crowdosNWPU/CrowdOS>
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *   https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package cn.crowdos.simsys.experiment;

import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetImportOptions;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.export.BibTexExporter;
import cn.crowdos.simsys.export.LatexReportExporter;
import cn.crowdos.simsys.export.SvgChartExporter;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * One-click publication reproducibility runner that benchmarks all discovered CrowdOS algorithms
 * across synthetic presets and built-in real-world sample datasets, exporting publication-ready
 * LaTeX tables, SVG bar charts, verified runtime {@code @PaperReference} BibTeX citations,
 * paired statistical significance reports (Markdown + JSON), an overview summary, and a SHA-256
 * artifact manifest.
 */
public class PaperReproRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(PaperReproRunner.class);

    public static final String DEFAULT_OUT_DIR = "paper-repro-output";
    public static final long DEFAULT_BASE_SEED = 42L;
    public static final int DEFAULT_SEED_COUNT = 5;
    public static final String DEFAULT_BASELINE = StatisticalSignificanceAnalyzer.DEFAULT_BASELINE;

    public static final List<String> DEFAULT_SCENARIOS = Collections.unmodifiableList(Arrays.asList(
            "CAMPUS_MCS",
            "CLUSTERED_HOTSPOTS",
            "ROBUST_STRESS",
            "HETERO_COLLAB",
            DatasetRegistry.GEOLIFE_SAMPLE_ID,
            DatasetRegistry.FOURSQUARE_SAMPLE_ID
    ));

    private static final List<MetricKey> SIGNIFICANCE_METRICS = Collections.unmodifiableList(Arrays.asList(
            MetricKey.COMPLETION_RATE,
            MetricKey.AVG_TRAVEL_DISTANCE,
            MetricKey.TOTAL_COST
    ));

    private static final char[] HEX_CHARS = "0123456789abcdef".toCharArray();

    private final MultiSeedBenchmarkRunner multiSeedRunner;
    private final DatasetRegistry datasetRegistry;

    public PaperReproRunner() {
        this(new MultiSeedBenchmarkRunner(), new DatasetRegistry());
    }

    public PaperReproRunner(MultiSeedBenchmarkRunner multiSeedRunner, DatasetRegistry datasetRegistry) {
        this.multiSeedRunner = multiSeedRunner == null ? new MultiSeedBenchmarkRunner() : multiSeedRunner;
        this.datasetRegistry = datasetRegistry == null ? new DatasetRegistry() : datasetRegistry;
    }

    /**
     * CLI entry point supporting:
     * {@code --out <dir> --seed <42> --seeds <5> --scenarios <CAMPUS_MCS,CLUSTERED_HOTSPOTS,...>}.
     *
     * @param args command-line arguments
     * @throws IOException if writing artifacts fails
     */
    public static void main(String[] args) throws IOException {
        CliOptions options = parseArgs(args);
        if (options.helpRequested) {
            LOGGER.info("Usage: PaperReproRunner [--out <dir>] [--seed <long>] [--seeds <int>] [--scenarios <csv>]");
            return;
        }
        runSuite(options.outDir, options.baseSeed, options.seedCount, options.scenarios);
    }

    /**
     * Executes the complete one-click reproducibility benchmark suite using default runners and
     * writes all publication artifacts under {@code outDir}.
     *
     * @param outDir    output directory (normalized via {@code toAbsolutePath().normalize()})
     * @param baseSeed  starting deterministic random seed
     * @param seedCount number of seeds per scenario (must be {@code >= 1})
     * @param scenarios scenario identifiers (synthetic presets or built-in dataset samples);
     *                  uses {@link #DEFAULT_SCENARIOS} when null or empty
     * @return immutable {@link ReproResult} summarizing generated artifacts and statistics
     * @throws IOException if writing any artifact fails
     */
    public static ReproResult runSuite(
            Path outDir,
            long baseSeed,
            int seedCount,
            List<String> scenarios) throws IOException {
        return new PaperReproRunner().executeSuite(outDir, baseSeed, seedCount, scenarios);
    }

    /**
     * Instance method executing the full reproducibility suite with this runner's configured
     * {@link MultiSeedBenchmarkRunner} and {@link DatasetRegistry}.
     *
     * @param outDir    output directory
     * @param baseSeed  starting deterministic random seed
     * @param seedCount number of seeds per scenario
     * @param scenarios scenario identifiers (presets or built-in dataset samples)
     * @return immutable {@link ReproResult}
     * @throws IOException if writing any artifact fails
     */
    public ReproResult executeSuite(
            Path outDir,
            long baseSeed,
            int seedCount,
            List<String> scenarios) throws IOException {
        if (outDir == null) {
            throw new IllegalArgumentException("outDir must not be null");
        }
        if (seedCount < 1) {
            throw new IllegalArgumentException("seedCount must be >= 1, got: " + seedCount);
        }

        Path normalizedOut = outDir.toAbsolutePath().normalize();
        Path tablesDir = safeResolveUnder(normalizedOut, "tables");
        Path figuresDir = safeResolveUnder(normalizedOut, "figures");
        Files.createDirectories(tablesDir);
        Files.createDirectories(figuresDir);

        List<String> resolvedScenarios = resolveScenarios(scenarios);
        BenchmarkRunner benchmarkRunner = multiSeedRunner.getBenchmarkRunner();
        List<String> algorithms = benchmarkRunner.discoverAlgorithms();
        if (algorithms.isEmpty()) {
            throw new IllegalStateException("No algorithms discovered by BenchmarkRunner");
        }

        List<Long> seeds = MultiSeedBenchmarkRunner.deriveSeeds(baseSeed, seedCount);
        String baseline = algorithms.contains(DEFAULT_BASELINE) ? DEFAULT_BASELINE : algorithms.get(0);

        LOGGER.info(
                "Starting CrowdOS PaperReproRunner: outDir={}, baseSeed={}, seedCount={}, algorithms={}, scenarios={}",
                normalizedOut, baseSeed, seedCount, algorithms.size(), resolvedScenarios.size()
        );

        Map<String, AggregatedBenchmarkReport> reportsByScenario = new LinkedHashMap<>();
        Map<String, Map<String, List<SignificanceComparison>>> significanceByScenario = new LinkedHashMap<>();
        List<Path> generatedFiles = new ArrayList<>();

        for (String scenarioId : resolvedScenarios) {
            String safeStem = sanitizeFileStem(scenarioId);
            boolean enableNoise = "ROBUST_STRESS".equals(scenarioId) || "CAMPUS_MCS".equals(scenarioId);
            double maliciousRatio = enableNoise
                    ? ("ROBUST_STRESS".equals(scenarioId) ? 0.25 : 0.15)
                    : 0.0;

            SimulationConfig simConfig = SimulationConfig.builder()
                    .seed(baseSeed)
                    .timeSlots(0)
                    .enableReliabilitySimulation(true)
                    .enableNoiseInjection(enableNoise)
                    .maliciousWorkerRatio(maliciousRatio)
                    .noiseStdDev(1.0)
                    .maliciousBias(25.0)
                    .build();

            LOGGER.info(
                    "Running scenario {} (reliability=true, noise={}, seeds={})",
                    sanitizeForLog(scenarioId), enableNoise, seedCount
            );

            AggregatedBenchmarkReport report = runScenario(scenarioId, algorithms, simConfig, baseSeed, seedCount);
            reportsByScenario.put(scenarioId, report);

            Path texPath = safeResolveUnder(normalizedOut, "tables", safeStem + ".tex");
            LatexReportExporter.exportLatex(report, texPath);
            generatedFiles.add(texPath);

            Path completionSvgPath = safeResolveUnder(normalizedOut, "figures", safeStem + "_completionRate.svg");
            SvgChartExporter.exportBenchmarkBarChartSvg(report, MetricKey.COMPLETION_RATE, completionSvgPath);
            generatedFiles.add(completionSvgPath);

            Path travelSvgPath = safeResolveUnder(normalizedOut, "figures", safeStem + "_avgTravelDistance.svg");
            SvgChartExporter.exportBenchmarkBarChartSvg(report, MetricKey.AVG_TRAVEL_DISTANCE, travelSvgPath);
            generatedFiles.add(travelSvgPath);

            Map<String, List<SignificanceComparison>> metricComparisons = new LinkedHashMap<>();
            for (MetricKey metric : SIGNIFICANCE_METRICS) {
                List<SignificanceComparison> rows =
                        StatisticalSignificanceAnalyzer.analyzeReport(report, baseline, metric);
                metricComparisons.put(metric.getKey(), rows);
            }
            significanceByScenario.put(scenarioId, Collections.unmodifiableMap(metricComparisons));
        }

        // Export verified runtime @PaperReference BibTeX bibliography
        Path bibPath = safeResolveUnder(normalizedOut, "references.bib");
        BibTexExporter.exportBibTex(algorithms, bibPath);
        generatedFiles.add(bibPath);

        // Export statistical_significance.md and statistical_significance.json
        String sigMarkdown = buildSignificanceMarkdown(baseline, baseSeed, seedCount, seeds, significanceByScenario);
        Path sigMdPath = safeResolveUnder(normalizedOut, "statistical_significance.md");
        writeUtf8(sigMdPath, sigMarkdown);
        generatedFiles.add(sigMdPath);

        Map<String, Object> sigJsonPayload = new LinkedHashMap<>();
        sigJsonPayload.put("generatedAt", Instant.now().toString());
        sigJsonPayload.put("baseline", baseline);
        sigJsonPayload.put("baseSeed", Long.valueOf(baseSeed));
        sigJsonPayload.put("seedCount", Integer.valueOf(seedCount));
        sigJsonPayload.put("seeds", seeds);
        sigJsonPayload.put("algorithms", algorithms);
        List<String> metricKeys = new ArrayList<>(SIGNIFICANCE_METRICS.size());
        for (MetricKey metric : SIGNIFICANCE_METRICS) {
            metricKeys.add(metric.getKey());
        }
        sigJsonPayload.put("metrics", metricKeys);
        sigJsonPayload.put("scenarios", significanceByScenario);

        Path sigJsonPath = safeResolveUnder(normalizedOut, "statistical_significance.json");
        writeUtf8(sigJsonPath, StatisticalSignificanceAnalyzer.toJson(sigJsonPayload));
        generatedFiles.add(sigJsonPath);

        // Export SUMMARY.md
        Path summaryPath = safeResolveUnder(normalizedOut, "SUMMARY.md");
        List<Path> filesForSummary = new ArrayList<>(generatedFiles);
        filesForSummary.add(summaryPath);
        Path manifestPath = safeResolveUnder(normalizedOut, "MANIFEST_SHA256.txt");
        filesForSummary.add(manifestPath);

        String summaryMd = buildSummaryMarkdown(
                normalizedOut,
                baseSeed,
                seedCount,
                seeds,
                baseline,
                algorithms,
                reportsByScenario,
                filesForSummary
        );
        writeUtf8(summaryPath, summaryMd);
        generatedFiles.add(summaryPath);

        // Compute SHA-256 manifest of all generated files (excluding MANIFEST_SHA256.txt itself)
        String manifest = buildSha256Manifest(normalizedOut, generatedFiles);
        writeUtf8(manifestPath, manifest);
        generatedFiles.add(manifestPath);

        LOGGER.info(
                "PaperReproRunner finished successfully: {} files written under {}",
                generatedFiles.size(), normalizedOut
        );

        return new ReproResult(
                normalizedOut,
                baseSeed,
                seedCount,
                seeds,
                baseline,
                algorithms,
                resolvedScenarios,
                generatedFiles,
                reportsByScenario,
                significanceByScenario
        );
    }

    private AggregatedBenchmarkReport runScenario(
            String scenarioId,
            List<String> algorithms,
            SimulationConfig simConfig,
            long baseSeed,
            int seedCount) {
        if (datasetRegistry.hasBuiltInSample(scenarioId)) {
            ScenarioSpec sampleSpec = datasetRegistry.loadBuiltInSample(
                    scenarioId, DatasetImportOptions.defaultOptions()
            );
            return multiSeedRunner.run(sampleSpec, algorithms, simConfig, baseSeed, seedCount);
        }
        SyntheticScenarioGenerator.Preset preset = parsePreset(scenarioId);
        return multiSeedRunner.runPreset(preset, algorithms, simConfig, baseSeed, seedCount);
    }

    private static SyntheticScenarioGenerator.Preset parsePreset(String scenarioId) {
        String normalized = scenarioId.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        try {
            return SyntheticScenarioGenerator.Preset.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Unknown scenario '" + sanitizeForLog(scenarioId)
                            + "': not a built-in dataset sample or SyntheticScenarioGenerator.Preset",
                    e
            );
        }
    }

    private static List<String> resolveScenarios(List<String> scenarios) {
        if (scenarios == null || scenarios.isEmpty()) {
            return DEFAULT_SCENARIOS;
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String sc : scenarios) {
            if (sc == null || sc.trim().isEmpty()) {
                throw new IllegalArgumentException("Scenario list must not contain null or blank names");
            }
            unique.add(sc.trim());
        }
        return Collections.unmodifiableList(new ArrayList<>(unique));
    }

    private static String buildSignificanceMarkdown(
            String baseline,
            long baseSeed,
            int seedCount,
            List<Long> seeds,
            Map<String, Map<String, List<SignificanceComparison>>> significanceByScenario) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("# CrowdOS Statistical Significance Report\n\n");
        sb.append("- **Baseline Algorithm**: `").append(baseline).append("`\n");
        sb.append("- **Base Seed**: ").append(baseSeed).append(" | **Seed Count**: ").append(seedCount)
                .append(" | **Seeds**: ").append(seeds).append('\n');
        sb.append("- **Metrics**: `completionRate`, `avgTravelDistance`, `totalCost`\n");
        sb.append("- **Statistical Tests**: Paired two-sided Student's t-test, paired two-sided Wilcoxon signed-rank test, paired Cohen's d, 95% CI\n\n");

        for (Map.Entry<String, Map<String, List<SignificanceComparison>>> scenarioEntry : significanceByScenario.entrySet()) {
            String scenarioId = scenarioEntry.getKey();
            sb.append("## Scenario: ").append(scenarioId).append("\n\n");
            for (MetricKey metric : SIGNIFICANCE_METRICS) {
                List<SignificanceComparison> rows = scenarioEntry.getValue().get(metric.getKey());
                sb.append(StatisticalSignificanceAnalyzer.toMarkdownTable(
                        scenarioId + " — " + metric.getLabel() + " (vs. " + baseline + ")",
                        rows
                ));
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    private static String buildSummaryMarkdown(
            Path outDir,
            long baseSeed,
            int seedCount,
            List<Long> seeds,
            String baseline,
            List<String> algorithms,
            Map<String, AggregatedBenchmarkReport> reportsByScenario,
            List<Path> allFiles) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("# CrowdOS Paper Reproducibility Pack Summary\n\n");
        sb.append("- **Generated At**: ").append(Instant.now().toString()).append('\n');
        sb.append("- **Base Seed**: ").append(baseSeed)
                .append(" | **Seed Count**: ").append(seedCount)
                .append(" | **Seeds**: ").append(seeds).append('\n');
        sb.append("- **Statistical Baseline**: `").append(baseline).append("`\n");
        sb.append("- **Discovered Algorithms (").append(algorithms.size()).append(")**: ")
                .append(String.join(", ", algorithms)).append('\n');
        sb.append("- **Scenarios Evaluated**: ").append(reportsByScenario.size()).append("\n\n");

        sb.append("## Scenario Overview\n\n");
        sb.append("| Scenario | Participants | Tasks | Time Slots | Reliability | Noise Injection | Top Completion Rate |\n");
        sb.append("| --- | ---: | ---: | ---: | :---: | :---: | --- |\n");
        for (Map.Entry<String, AggregatedBenchmarkReport> entry : reportsByScenario.entrySet()) {
            String scenarioId = entry.getKey();
            AggregatedBenchmarkReport report = entry.getValue();
            String bestLabel = findTopCompletionLabel(report);
            sb.append("| ").append(scenarioId)
                    .append(" | ").append(report.getParticipantCount())
                    .append(" | ").append(report.getTaskCount())
                    .append(" | ").append(report.getTimeSlots())
                    .append(" | ").append(report.isReliabilitySimulationEnabled() ? "Yes" : "No")
                    .append(" | ").append(report.isNoiseInjectionEnabled() ? "Yes" : "No")
                    .append(" | ").append(bestLabel)
                    .append(" |\n");
        }

        sb.append("\n## Generated File Index\n\n");
        List<String> relativePaths = new ArrayList<>(allFiles.size());
        for (Path p : allFiles) {
            relativePaths.add(toRelativeUnixPath(outDir, p));
        }
        Collections.sort(relativePaths);
        for (String rel : relativePaths) {
            sb.append("- `").append(rel).append("`\n");
        }
        return sb.toString();
    }

    private static String findTopCompletionLabel(AggregatedBenchmarkReport report) {
        AggregatedAlgorithmMetrics best = null;
        double bestMean = Double.NEGATIVE_INFINITY;
        for (AggregatedAlgorithmMetrics m : report.getAggregatedResults()) {
            MetricSummary ms = m.getCompletionRate();
            if (ms != null && ms.getSampleCount() > 0 && ms.getMean() > bestMean) {
                bestMean = ms.getMean();
                best = m;
            }
        }
        if (best == null) {
            return "N/A";
        }
        return String.format(Locale.US, "%s (%.2f%%)", best.getAlgorithmName(), bestMean * 100.0);
    }

    private static String buildSha256Manifest(Path outDir, List<Path> files) throws IOException {
        Map<String, Path> sortedByRelPath = new TreeMap<>();
        for (Path p : files) {
            sortedByRelPath.put(toRelativeUnixPath(outDir, p), p);
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Path> entry : sortedByRelPath.entrySet()) {
            String hash = sha256Hex(entry.getValue());
            sb.append(hash).append("  ").append(entry.getKey()).append('\n');
        }
        return sb.toString();
    }

    /**
     * Computes the lowercase 64-character SHA-256 hex digest of a file.
     */
    static String sha256Hex(Path path) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable in JDK", e);
        }
        byte[] buffer = new byte[8192];
        try (InputStream in = Files.newInputStream(path)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                digest.update(buffer, 0, read);
            }
        }
        byte[] hashBytes = digest.digest();
        char[] hex = new char[hashBytes.length * 2];
        for (int i = 0; i < hashBytes.length; i++) {
            int v = hashBytes[i] & 0xFF;
            hex[i * 2] = HEX_CHARS[v >>> 4];
            hex[i * 2 + 1] = HEX_CHARS[v & 0x0F];
        }
        return new String(hex);
    }

    /**
     * Parses CLI arguments for {@link #main(String[])} and sanitizes the {@code --out} path
     * via {@code toAbsolutePath().normalize()}.
     */
    public static CliOptions parseArgs(String[] args) {
        String rawOut = DEFAULT_OUT_DIR;
        long baseSeed = DEFAULT_BASE_SEED;
        int seedCount = DEFAULT_SEED_COUNT;
        List<String> scenarios = DEFAULT_SCENARIOS;
        boolean helpRequested = false;

        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                if (arg == null || arg.trim().isEmpty()) {
                    continue;
                }
                if ("--help".equals(arg) || "-h".equals(arg)) {
                    helpRequested = true;
                    continue;
                }

                String key;
                String value;
                int eqIdx = arg.indexOf('=');
                if (eqIdx > 0 && arg.startsWith("--")) {
                    key = arg.substring(0, eqIdx);
                    value = arg.substring(eqIdx + 1);
                } else {
                    key = arg;
                    if (i + 1 >= args.length) {
                        throw new IllegalArgumentException("Missing value for option: " + sanitizeForLog(key));
                    }
                    value = args[++i];
                }

                switch (key) {
                    case "--out":
                        rawOut = validateRawOut(value);
                        break;
                    case "--seed":
                        baseSeed = parseLongArg("--seed", value);
                        break;
                    case "--seeds":
                        seedCount = parsePositiveIntArg("--seeds", value);
                        break;
                    case "--scenarios":
                        scenarios = parseScenariosCsv(value);
                        break;
                    default:
                        throw new IllegalArgumentException("Unknown CLI option: " + sanitizeForLog(key));
                }
            }
        }

        Path sanitizedOut = Paths.get(rawOut).toAbsolutePath().normalize();
        return new CliOptions(sanitizedOut, baseSeed, seedCount, scenarios, helpRequested);
    }

    private static String validateRawOut(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("--out path must not be blank");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\0' || c == '\r' || c == '\n') {
                throw new IllegalArgumentException("--out path contains illegal control characters");
            }
        }
        return value.trim();
    }

    private static long parseLongArg(String flag, String raw) {
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid integer value for " + flag + ": " + sanitizeForLog(raw), e);
        }
    }

    private static int parsePositiveIntArg(String flag, String raw) {
        int val;
        try {
            val = Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid integer value for " + flag + ": " + sanitizeForLog(raw), e);
        }
        if (val < 1) {
            throw new IllegalArgumentException(flag + " must be >= 1, got: " + val);
        }
        return val;
    }

    private static List<String> parseScenariosCsv(String csv) {
        if (csv == null || csv.trim().isEmpty()) {
            throw new IllegalArgumentException("--scenarios must not be empty");
        }
        String[] parts = csv.split(",");
        List<String> list = new ArrayList<>(parts.length);
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                list.add(trimmed);
            }
        }
        if (list.isEmpty()) {
            throw new IllegalArgumentException("--scenarios must contain at least one scenario name");
        }
        return Collections.unmodifiableList(list);
    }

    private static String sanitizeFileStem(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException("Scenario name must not be null or blank");
        }
        String trimmed = raw.trim();
        StringBuilder sb = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if ((c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '_'
                    || c == '-') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        String stem = sb.toString();
        if (stem.isEmpty() || ".".equals(stem) || "..".equals(stem)) {
            throw new IllegalArgumentException("Invalid scenario name for filename: " + sanitizeForLog(raw));
        }
        return stem;
    }

    private static Path safeResolveUnder(Path normalizedBaseDir, String... segments) {
        Path current = normalizedBaseDir;
        for (String segment : segments) {
            if (segment == null || segment.isEmpty() || segment.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("Invalid path segment");
            }
            current = current.resolve(segment);
        }
        Path resolved = current.toAbsolutePath().normalize();
        if (!resolved.startsWith(normalizedBaseDir)) {
            throw new IllegalArgumentException("Resolved path escapes target output directory");
        }
        return resolved;
    }

    private static String toRelativeUnixPath(Path baseDir, Path target) {
        return baseDir.relativize(target.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    private static String sanitizeForLog(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\r' || c == '\n' || c == '\t') {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static void writeUtf8(Path path, String content) throws IOException {
        Path parent = path.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Parsed and sanitized CLI options for {@link PaperReproRunner}.
     */
    public static final class CliOptions {
        private final Path outDir;
        private final long baseSeed;
        private final int seedCount;
        private final List<String> scenarios;
        private final boolean helpRequested;

        public CliOptions(
                Path outDir,
                long baseSeed,
                int seedCount,
                List<String> scenarios,
                boolean helpRequested) {
            this.outDir = outDir;
            this.baseSeed = baseSeed;
            this.seedCount = seedCount;
            this.scenarios = scenarios == null
                    ? Collections.<String>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(scenarios));
            this.helpRequested = helpRequested;
        }

        public Path getOutDir() {
            return outDir;
        }

        public long getBaseSeed() {
            return baseSeed;
        }

        public int getSeedCount() {
            return seedCount;
        }

        public List<String> getScenarios() {
            return scenarios;
        }

        public boolean isHelpRequested() {
            return helpRequested;
        }
    }

    /**
     * Immutable execution summary returned by {@link #runSuite} and {@link #executeSuite}.
     */
    public static final class ReproResult {
        private final Path outputDir;
        private final long baseSeed;
        private final int seedCount;
        private final List<Long> seeds;
        private final String baseline;
        private final List<String> algorithms;
        private final List<String> scenarios;
        private final List<Path> generatedFiles;
        private final Map<String, AggregatedBenchmarkReport> reportsByScenario;
        private final Map<String, Map<String, List<SignificanceComparison>>> significanceByScenario;

        public ReproResult(
                Path outputDir,
                long baseSeed,
                int seedCount,
                List<Long> seeds,
                String baseline,
                List<String> algorithms,
                List<String> scenarios,
                List<Path> generatedFiles,
                Map<String, AggregatedBenchmarkReport> reportsByScenario,
                Map<String, Map<String, List<SignificanceComparison>>> significanceByScenario) {
            this.outputDir = outputDir;
            this.baseSeed = baseSeed;
            this.seedCount = seedCount;
            this.seeds = Collections.unmodifiableList(new ArrayList<>(seeds));
            this.baseline = baseline;
            this.algorithms = Collections.unmodifiableList(new ArrayList<>(algorithms));
            this.scenarios = Collections.unmodifiableList(new ArrayList<>(scenarios));
            this.generatedFiles = Collections.unmodifiableList(new ArrayList<>(generatedFiles));
            this.reportsByScenario = Collections.unmodifiableMap(new LinkedHashMap<>(reportsByScenario));
            this.significanceByScenario = Collections.unmodifiableMap(new LinkedHashMap<>(significanceByScenario));
        }

        public Path getOutputDir() {
            return outputDir;
        }

        public long getBaseSeed() {
            return baseSeed;
        }

        public int getSeedCount() {
            return seedCount;
        }

        public List<Long> getSeeds() {
            return seeds;
        }

        public String getBaseline() {
            return baseline;
        }

        public List<String> getAlgorithms() {
            return algorithms;
        }

        public List<String> getScenarios() {
            return scenarios;
        }

        public List<Path> getGeneratedFiles() {
            return generatedFiles;
        }

        public Map<String, AggregatedBenchmarkReport> getReportsByScenario() {
            return reportsByScenario;
        }

        public Map<String, Map<String, List<SignificanceComparison>>> getSignificanceByScenario() {
            return significanceByScenario;
        }
    }
}
