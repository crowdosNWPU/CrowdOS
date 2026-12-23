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
 * imitations under the License.
 */
package cn.crowdos.cli.service;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.simsys.benchmark.BenchmarkReport;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.benchmark.ReportExporter;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.engine.SimulationEngine;
import cn.crowdos.simsys.scenario.CsvScenarioLoader;
import cn.crowdos.simsys.scenario.JsonScenarioIO;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SimParticipant;
import cn.crowdos.simsys.scenario.SimTask;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * In-process service facade unifying CrowdOS kernel, paper-backed algorithm catalog,
 * synthetic/CSV/JSON scenario I/O, simulation &amp; benchmark runner, TRO quality evaluation,
 * and SPI plugin scaffolding for the CLI, Agent, and MCP server.
 */
public class CrowdOSFacade {

    private static final Object KERNEL_EXEC_LOCK = new Object();
    private static final Set<String> BUILT_IN_ALGORITHMS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("DefaultAlgo", "PTMost", "T_Most", "T_Random", "GGA_I"))
    );

    private final SyntheticScenarioGenerator scenarioGenerator;
    private final SimulationEngine simulationEngine;
    private final BenchmarkRunner benchmarkRunner;
    private final QualityEvaluatorRegistry qualityEvaluatorRegistry;
    private final PluginScaffolder pluginScaffolder;
    private final ObjectMapper objectMapper;

    public CrowdOSFacade() {
        this(
                new SyntheticScenarioGenerator(),
                new SimulationEngine(),
                new QualityEvaluatorRegistry(),
                new PluginScaffolder()
        );
    }

    public CrowdOSFacade(
            SyntheticScenarioGenerator scenarioGenerator,
            SimulationEngine simulationEngine,
            QualityEvaluatorRegistry qualityEvaluatorRegistry,
            PluginScaffolder pluginScaffolder) {
        this.scenarioGenerator = scenarioGenerator == null ? new SyntheticScenarioGenerator() : scenarioGenerator;
        this.simulationEngine = simulationEngine == null ? new SimulationEngine() : simulationEngine;
        this.benchmarkRunner = new BenchmarkRunner(this.simulationEngine);
        this.qualityEvaluatorRegistry = qualityEvaluatorRegistry == null
                ? new QualityEvaluatorRegistry()
                : qualityEvaluatorRegistry;
        this.pluginScaffolder = pluginScaffolder == null ? new PluginScaffolder() : pluginScaffolder;
        this.objectMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    }

    public ObjectMapper getObjectMapper() {
        return objectMapper;
    }

    public QualityEvaluatorRegistry getQualityEvaluatorRegistry() {
        return qualityEvaluatorRegistry;
    }

    /**
     * Lists registered CrowdOS algorithms from an initialized {@link CrowdKernel} via {@link AlgorithmCatalog}.
     *
     * @param papersOnly when {@code true}, returns only algorithms annotated with {@code @PaperReference}
     * @return immutable list of {@link AlgorithmCatalog.AlgorithmEntry}
     */
    public List<AlgorithmCatalog.AlgorithmEntry> listAlgorithms(boolean papersOnly) {
        synchronized (KERNEL_EXEC_LOCK) {
            try {
                Kernel.shutdown();
                CrowdKernel kernel = Kernel.getKernel();
                kernel.initial();
                AlgorithmCatalog catalog = AlgorithmCatalog.fromKernel(kernel);
                return papersOnly ? catalog.listPaperAlgorithms() : catalog.listAll();
            } finally {
                Kernel.shutdown();
            }
        }
    }

    /**
     * Parses a preset string flexibly (accepting e.g. {@code CAMPUS_MCS} or {@code campus-mcs}).
     *
     * @param presetName preset identifier
     * @return matching {@link SyntheticScenarioGenerator.Preset}
     */
    public static SyntheticScenarioGenerator.Preset parsePreset(String presetName) {
        if (presetName == null || presetName.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Preset must not be null or blank. Valid presets: "
                            + Arrays.toString(SyntheticScenarioGenerator.Preset.values())
            );
        }
        String normalized = presetName.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        try {
            return SyntheticScenarioGenerator.Preset.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Unknown preset '" + presetName + "'. Valid presets: "
                            + Arrays.toString(SyntheticScenarioGenerator.Preset.values()),
                    e
            );
        }
    }

    /**
     * Generates a deterministic synthetic scenario from a preset and optionally writes it to disk.
     *
     * @param presetName       preset identifier
     * @param seed             random seed
     * @param taskCount        optional override for task count
     * @param participantCount optional override for participant count
     * @param outputPath       optional JSON output file path
     * @return generated {@link ScenarioSpec}
     * @throws IOException if writing {@code outputPath} fails
     */
    public ScenarioSpec generateScenario(
            String presetName,
            long seed,
            Integer taskCount,
            Integer participantCount,
            Path outputPath) throws IOException {
        SyntheticScenarioGenerator.Preset preset = parsePreset(presetName);
        SyntheticScenarioGenerator.GeneratorConfig config = SyntheticScenarioGenerator.presetConfig(preset, seed);
        if (taskCount != null) {
            config.taskCount(taskCount.intValue());
        }
        if (participantCount != null) {
            config.participantCount(participantCount.intValue());
        }
        ScenarioSpec spec = scenarioGenerator.generate(config);
        if (outputPath != null) {
            JsonScenarioIO.writeToFile(spec, outputPath);
        }
        return spec;
    }

    /**
     * Loads a {@link ScenarioSpec} from either a JSON file path or raw JSON string.
     *
     * @param scenarioPath optional JSON scenario path
     * @param scenarioJson optional inline JSON scenario string
     * @return validated {@link ScenarioSpec}
     * @throws IOException if reading {@code scenarioPath} fails
     */
    public ScenarioSpec loadScenario(Path scenarioPath, String scenarioJson) throws IOException {
        if (scenarioPath != null) {
            return JsonScenarioIO.readFromFile(scenarioPath);
        }
        if (scenarioJson != null && !scenarioJson.trim().isEmpty()) {
            return JsonScenarioIO.fromJson(scenarioJson);
        }
        throw new IllegalArgumentException("Either scenarioPath or scenarioJson must be provided");
    }

    /**
     * Loads a {@link ScenarioSpec} from participants and tasks CSV files via {@link CsvScenarioLoader}.
     *
     * @param participantsCsv participants CSV path
     * @param tasksCsv        tasks CSV path
     * @param scenarioName    name assigned to loaded scenario
     * @return validated {@link ScenarioSpec}
     * @throws IOException if reading fails
     */
    public ScenarioSpec loadScenarioFromCsv(Path participantsCsv, Path tasksCsv, String scenarioName)
            throws IOException {
        if (scenarioName == null || scenarioName.trim().isEmpty()) {
            return CsvScenarioLoader.load(participantsCsv, tasksCsv);
        }
        return CsvScenarioLoader.load(participantsCsv, tasksCsv, scenarioName);
    }

    /**
     * Serializes a {@link ScenarioSpec} to formatted JSON via {@link JsonScenarioIO}.
     *
     * @param spec scenario specification
     * @return formatted JSON string
     */
    public String scenarioToJson(ScenarioSpec spec) {
        return JsonScenarioIO.toJson(spec);
    }

    /**
     * Runs task assignment for a single algorithm on a scenario and optionally saves JSON output.
     *
     * @param algorithmName registered CrowdOS algorithm name
     * @param scenario      validated scenario specification
     * @param outputPath    optional output path for JSON result
     * @return {@link AssignmentRunResult}
     * @throws IOException if writing {@code outputPath} fails
     */
    public AssignmentRunResult runAssignment(String algorithmName, ScenarioSpec scenario, Path outputPath)
            throws IOException {
        if (algorithmName == null || algorithmName.trim().isEmpty()) {
            throw new IllegalArgumentException("Algorithm name must not be null or blank");
        }
        if (scenario == null) {
            throw new IllegalArgumentException("ScenarioSpec must not be null");
        }
        scenario.validate();
        String trimmedAlgo = algorithmName.trim();

        AssignmentRunResult result;
        synchronized (KERNEL_EXEC_LOCK) {
            try {
                Kernel.shutdown();
                CrowdKernel kernel = Kernel.getKernel();
                kernel.initial();
                kernel.algoSelect(trimmedAlgo);

                String paperVenue = resolveVenue(trimmedAlgo, kernel.getAlgorithmMetadata(trimmedAlgo));

                List<SimParticipant> participants = scenario.instantiateParticipants();
                List<SimTask> tasks = scenario.instantiateTasks();
                for (SimParticipant p : participants) {
                    kernel.registerParticipant(p);
                }
                for (SimTask t : tasks) {
                    kernel.submitTask(t);
                }

                long startNanos = System.nanoTime();
                List<List<Participant>> scheme = tasks.isEmpty()
                        ? Collections.<List<Participant>>emptyList()
                        : kernel.getTaskAssignmentScheme(new ArrayList<Task>(tasks));
                double runtimeMillis = (System.nanoTime() - startNanos) / 1_000_000.0;

                Map<String, List<String>> assignments = new LinkedHashMap<>();
                Map<String, Coordinate> workerPositions = new LinkedHashMap<>();
                for (SimParticipant p : participants) {
                    workerPositions.put(p.getId(), p.getLocation());
                }

                int assignedTasks = 0;
                double totalTravelDistance = 0.0;
                double totalCost = 0.0;

                for (int i = 0; i < tasks.size(); i++) {
                    SimTask task = tasks.get(i);
                    List<Participant> assigned = (scheme != null && i < scheme.size() && scheme.get(i) != null)
                            ? scheme.get(i)
                            : Collections.<Participant>emptyList();
                    Set<String> workerIds = new LinkedHashSet<>();
                    for (Participant p : assigned) {
                        if (p == null) {
                            continue;
                        }
                        String workerId = (p instanceof SimParticipant)
                                ? ((SimParticipant) p).getId()
                                : ("P@" + System.identityHashCode(p));
                        if (!workerIds.add(workerId)) {
                            continue;
                        }
                        Coordinate current = workerPositions.get(workerId);
                        if (current != null && task.getLocation() != null) {
                            totalTravelDistance += current.distanceTo(task.getLocation());
                            workerPositions.put(workerId, task.getLocation());
                        }
                        if (p instanceof SimParticipant) {
                            totalCost += ((SimParticipant) p).getBidCost();
                        }
                    }
                    if (!workerIds.isEmpty()) {
                        assignedTasks++;
                    }
                    assignments.put(task.getId(), new ArrayList<>(workerIds));
                }

                double assignmentRate = tasks.isEmpty() ? 0.0 : ((double) assignedTasks / (double) tasks.size());
                result = new AssignmentRunResult(
                        trimmedAlgo,
                        paperVenue,
                        scenario.getName(),
                        participants.size(),
                        tasks.size(),
                        assignedTasks,
                        assignmentRate,
                        totalTravelDistance,
                        totalCost,
                        runtimeMillis,
                        assignments
                );
            } finally {
                Kernel.shutdown();
            }
        }

        if (outputPath != null) {
            writeUtf8(outputPath, objectMapper.writeValueAsString(result));
        }
        return result;
    }

    /**
     * Runs a multi-algorithm benchmark comparison on a scenario and renders it as Markdown, CSV, or JSON.
     *
     * @param algorithms        algorithm names (empty or containing {@code "all"} runs all discovered algorithms)
     * @param scenario          validated scenario specification
     * @param seed              simulation seed
     * @param timeSlots         number of discrete simulation slots ({@code <= 0} uses scenario's timeSlots)
     * @param enableReliability whether to simulate stochastic worker reliability dropouts
     * @param enableNoise       whether to inject sensing noise &amp; malicious workers for TRO evaluation
     * @param format            output format: {@code md} (default), {@code csv}, or {@code json}
     * @param outputPath        optional file path to write the exported report
     * @return {@link BenchmarkRunOutput}
     * @throws IOException if writing {@code outputPath} fails
     */
    public BenchmarkRunOutput runBenchmark(
            List<String> algorithms,
            ScenarioSpec scenario,
            long seed,
            int timeSlots,
            boolean enableReliability,
            boolean enableNoise,
            String format,
            Path outputPath) throws IOException {
        if (scenario == null) {
            throw new IllegalArgumentException("ScenarioSpec must not be null");
        }
        scenario.validate();
        String normalizedFormat = normalizeReportFormat(format);

        SimulationConfig.Builder cfgBuilder = SimulationConfig.builder()
                .seed(seed)
                .timeSlots(Math.max(0, timeSlots))
                .enableReliabilitySimulation(enableReliability)
                .enableNoiseInjection(enableNoise);
        if (enableNoise) {
            cfgBuilder.maliciousWorkerRatio(0.20).noiseStdDev(1.0).maliciousBias(25.0);
        }
        SimulationConfig config = cfgBuilder.build();

        BenchmarkReport report;
        synchronized (KERNEL_EXEC_LOCK) {
            if (isAllAlgorithms(algorithms)) {
                report = benchmarkRunner.runAll(scenario, config);
            } else {
                List<String> cleaned = new ArrayList<>();
                for (String algo : algorithms) {
                    if (algo != null && !algo.trim().isEmpty()) {
                        cleaned.add(algo.trim());
                    }
                }
                if (cleaned.isEmpty()) {
                    report = benchmarkRunner.runAll(scenario, config);
                } else {
                    report = benchmarkRunner.run(scenario, cleaned, config);
                }
            }
        }

        String formatted;
        if ("csv".equals(normalizedFormat)) {
            formatted = ReportExporter.toCsv(report);
            if (outputPath != null) {
                ReportExporter.exportCsv(report, outputPath);
            }
        } else if ("json".equals(normalizedFormat)) {
            formatted = ReportExporter.toJson(report);
            if (outputPath != null) {
                ReportExporter.exportJson(report, outputPath);
            }
        } else {
            formatted = ReportExporter.toMarkdown(report);
            if (outputPath != null) {
                ReportExporter.exportMarkdown(report, outputPath);
            }
        }

        return new BenchmarkRunOutput(
                report,
                normalizedFormat,
                formatted,
                outputPath == null ? null : outputPath.toAbsolutePath().normalize().toString()
        );
    }

    /**
     * Evaluates task submission quality via {@link QualityEvaluatorRegistry}.
     *
     * @param taskId          task identifier (optional if inferable from submissions)
     * @param method          evaluator method ({@code truth-discovery}, {@code majority}, {@code outlier-mean})
     * @param inputPath       optional JSON file containing submissions
     * @param submissionsJson optional inline JSON string containing submissions
     * @return immutable {@link QualityReport}
     * @throws IOException if reading or parsing fails
     */
    public QualityReport evaluateQuality(
            String taskId,
            String method,
            Path inputPath,
            String submissionsJson) throws IOException {
        String rawJson;
        if (inputPath != null) {
            rawJson = new String(Files.readAllBytes(inputPath), StandardCharsets.UTF_8);
        } else if (submissionsJson != null && !submissionsJson.trim().isEmpty()) {
            rawJson = submissionsJson;
        } else {
            throw new IllegalArgumentException("Either inputPath or submissionsJson must be provided");
        }

        String resolvedMethod = (method == null || method.trim().isEmpty()) ? "truth-discovery" : method.trim();
        ParsedSubmissions parsed = parseSubmissionsJson(rawJson, taskId);
        return qualityEvaluatorRegistry.evaluate(resolvedMethod, parsed.taskId, parsed.submissions);
    }

    /**
     * Evaluates already-constructed {@link TaskSubmission} objects.
     *
     * @param taskId      task identifier
     * @param method      evaluator method name
     * @param submissions submission list
     * @return {@link QualityReport}
     */
    public QualityReport evaluateQuality(String taskId, String method, List<TaskSubmission> submissions) {
        String resolvedMethod = (method == null || method.trim().isEmpty()) ? "truth-discovery" : method.trim();
        String resolvedTaskId = (taskId == null || taskId.trim().isEmpty()) ? "t1" : taskId.trim();
        return qualityEvaluatorRegistry.evaluate(resolvedMethod, resolvedTaskId, submissions);
    }

    /**
     * Scaffolds a standalone CrowdOS SPI algorithm plugin Maven project.
     *
     * @param name        algorithm/plugin name
     * @param packageName Java package name (defaults to {@link PluginScaffolder#DEFAULT_PACKAGE})
     * @param outputDir   target directory
     * @return {@link ScaffoldResult}
     * @throws IOException if file creation fails
     */
    public ScaffoldResult scaffoldPlugin(String name, String packageName, Path outputDir) throws IOException {
        return pluginScaffolder.scaffold(name, packageName, outputDir);
    }

    /**
     * Formats an algorithm list as a human-readable table, Markdown table, or JSON string.
     *
     * @param entries algorithm entries
     * @param format  {@code table}, {@code md}, or {@code json}
     * @return rendered string
     * @throws IOException if JSON serialization fails
     */
    public String formatAlgorithms(List<AlgorithmCatalog.AlgorithmEntry> entries, String format) throws IOException {
        String norm = (format == null || format.trim().isEmpty()) ? "table" : format.trim().toLowerCase(Locale.ROOT);
        if ("json".equals(norm)) {
            return objectMapper.writeValueAsString(entries);
        }
        if ("md".equals(norm) || "markdown".equals(norm)) {
            StringBuilder sb = new StringBuilder();
            sb.append("| Algorithm | Source | Venue | Year | Category | Paper Title |\n");
            sb.append("|---|---|---|---|---|---|\n");
            for (AlgorithmCatalog.AlgorithmEntry e : entries) {
                sb.append("| ").append(e.getName())
                        .append(" | ").append(e.isBuiltIn() ? "Built-in" : "SPI")
                        .append(" | ").append(e.getVenue().isEmpty() ? "-" : e.getVenue())
                        .append(" | ").append(e.getYear() > 0 ? e.getYear() : "-")
                        .append(" | ").append(e.getCategory().isEmpty() ? "-" : e.getCategory())
                        .append(" | ").append(e.getPaperTitle().isEmpty() ? "-" : e.getPaperTitle())
                        .append(" |\n");
            }
            return sb.toString();
        }
        if (!"table".equals(norm)) {
            throw new IllegalArgumentException("Unsupported format '" + format + "'. Expected: table, md, or json");
        }
        int nameW = "Algorithm".length();
        int srcW = "Source".length();
        int venueW = "Venue".length();
        int yearW = "Year".length();
        int catW = "Category".length();
        for (AlgorithmCatalog.AlgorithmEntry e : entries) {
            nameW = Math.max(nameW, e.getName().length());
            srcW = Math.max(srcW, (e.isBuiltIn() ? "Built-in" : "SPI").length());
            venueW = Math.max(venueW, (e.getVenue().isEmpty() ? "-" : e.getVenue()).length());
            yearW = Math.max(yearW, (e.getYear() > 0 ? String.valueOf(e.getYear()) : "-").length());
            catW = Math.max(catW, (e.getCategory().isEmpty() ? "-" : e.getCategory()).length());
        }
        String rowFmt = "%-" + nameW + "s  %-" + srcW + "s  %-" + venueW + "s  %-" + yearW + "s  %-" + catW + "s  %s%n";
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, rowFmt, "Algorithm", "Source", "Venue", "Year", "Category", "Paper Title"));
        sb.append(String.format(Locale.US, rowFmt,
                repeat('-', nameW), repeat('-', srcW), repeat('-', venueW),
                repeat('-', yearW), repeat('-', catW), repeat('-', 11)));
        for (AlgorithmCatalog.AlgorithmEntry e : entries) {
            sb.append(String.format(Locale.US, rowFmt,
                    e.getName(),
                    e.isBuiltIn() ? "Built-in" : "SPI",
                    e.getVenue().isEmpty() ? "-" : e.getVenue(),
                    e.getYear() > 0 ? String.valueOf(e.getYear()) : "-",
                    e.getCategory().isEmpty() ? "-" : e.getCategory(),
                    e.getPaperTitle().isEmpty() ? "-" : e.getPaperTitle()));
        }
        return sb.toString();
    }

    private ParsedSubmissions parseSubmissionsJson(String rawJson, String requestedTaskId) throws IOException {
        JsonNode root;
        try {
            root = objectMapper.readTree(rawJson);
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid submissions JSON: " + e.getMessage(), e);
        }
        if (root == null) {
            throw new IllegalArgumentException("Submissions JSON must not be empty");
        }

        String wrapperTaskId = null;
        JsonNode arrayNode;
        if (root.isArray()) {
            arrayNode = root;
        } else if (root.isObject() && root.has("submissions") && root.get("submissions").isArray()) {
            arrayNode = root.get("submissions");
            if (root.hasNonNull("taskId")) {
                wrapperTaskId = root.get("taskId").asText();
            }
        } else {
            throw new IllegalArgumentException(
                    "Submissions JSON must be a JSON array or an object with a 'submissions' array"
            );
        }

        String explicitTaskId = (requestedTaskId != null && !requestedTaskId.trim().isEmpty())
                ? requestedTaskId.trim()
                : (wrapperTaskId != null && !wrapperTaskId.trim().isEmpty() ? wrapperTaskId.trim() : null);

        List<TaskSubmission> all = new ArrayList<>();
        String inferredTaskId = explicitTaskId;
        int idx = 0;
        for (JsonNode item : arrayNode) {
            idx++;
            if (!item.isObject()) {
                throw new IllegalArgumentException("Submission item #" + idx + " must be a JSON object");
            }
            String itemTaskId = textOrNull(item, "taskId");
            if (itemTaskId == null || itemTaskId.trim().isEmpty()) {
                itemTaskId = (inferredTaskId != null) ? inferredTaskId : "t1";
            } else {
                itemTaskId = itemTaskId.trim();
                if (inferredTaskId == null) {
                    inferredTaskId = itemTaskId;
                }
            }
            String participantId = textOrNull(item, "participantId");
            if (participantId == null || participantId.trim().isEmpty()) {
                participantId = textOrNull(item, "workerId");
            }
            if (participantId == null || participantId.trim().isEmpty()) {
                throw new IllegalArgumentException("Submission item #" + idx + " is missing 'participantId'");
            }
            Double numericValue = null;
            if (item.hasNonNull("numericValue")) {
                numericValue = Double.valueOf(item.get("numericValue").asDouble());
            } else if (item.hasNonNull("value") && item.get("value").isNumber()) {
                numericValue = Double.valueOf(item.get("value").asDouble());
            }
            String categoryValue = textOrNull(item, "categoryValue");
            if (categoryValue == null && item.hasNonNull("label")) {
                categoryValue = item.get("label").asText();
            } else if (categoryValue == null && item.hasNonNull("value") && item.get("value").isTextual()) {
                categoryValue = item.get("value").asText();
            }
            String payload = textOrNull(item, "payload");
            long timestamp = item.hasNonNull("timestamp") ? item.get("timestamp").asLong() : System.currentTimeMillis();

            all.add(new TaskSubmission(itemTaskId, participantId.trim(), numericValue, categoryValue, payload, timestamp));
        }

        String finalTaskId = (inferredTaskId != null) ? inferredTaskId : "t1";
        if (explicitTaskId != null && !all.isEmpty()) {
            List<TaskSubmission> filtered = new ArrayList<>();
            for (TaskSubmission s : all) {
                if (explicitTaskId.equals(s.getTaskId())) {
                    filtered.add(s);
                }
            }
            if (!filtered.isEmpty()) {
                return new ParsedSubmissions(explicitTaskId, filtered);
            }
        }
        return new ParsedSubmissions(finalTaskId, all);
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) {
            return null;
        }
        return node.get(field).asText();
    }

    private static boolean isAllAlgorithms(List<String> algorithms) {
        if (algorithms == null || algorithms.isEmpty()) {
            return true;
        }
        for (String algo : algorithms) {
            if (algo != null && "all".equalsIgnoreCase(algo.trim())) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeReportFormat(String format) {
        if (format == null || format.trim().isEmpty()) {
            return "md";
        }
        String norm = format.trim().toLowerCase(Locale.ROOT);
        if ("markdown".equals(norm) || "md".equals(norm)) {
            return "md";
        }
        if ("csv".equals(norm) || "json".equals(norm)) {
            return norm;
        }
        throw new IllegalArgumentException("Unsupported benchmark format '" + format + "'. Expected: md, csv, or json");
    }

    private static String resolveVenue(String algorithmName, AlgorithmMetadata metadata) {
        if (metadata != null && metadata.hasPaperReference()) {
            String venue = metadata.getVenue() == null ? "" : metadata.getVenue().trim();
            int year = metadata.getYear();
            if (!venue.isEmpty() && year > 0) {
                String y = String.valueOf(year);
                return venue.contains(y) ? venue : (venue + " " + y);
            }
            if (!venue.isEmpty()) {
                return venue;
            }
            if (year > 0) {
                return String.valueOf(year);
            }
        }
        return BUILT_IN_ALGORITHMS.contains(algorithmName) ? "Built-in" : "Custom";
    }

    private static void writeUtf8(Path path, String content) throws IOException {
        Path parent = path.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static String repeat(char c, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    private static final class ParsedSubmissions {
        final String taskId;
        final List<TaskSubmission> submissions;

        ParsedSubmissions(String taskId, List<TaskSubmission> submissions) {
            this.taskId = taskId;
            this.submissions = submissions;
        }
    }
}
