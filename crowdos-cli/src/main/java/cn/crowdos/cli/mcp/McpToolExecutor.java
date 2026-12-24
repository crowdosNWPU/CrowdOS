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
package cn.crowdos.cli.mcp;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.cli.service.AssignmentRunResult;
import cn.crowdos.cli.service.BenchmarkRunOutput;
import cn.crowdos.cli.service.CrowdOSFacade;
import cn.crowdos.cli.service.LiveServerHttpClient;
import cn.crowdos.cli.service.LocalExperimentAnalyzer;
import cn.crowdos.cli.service.PluginScaffolder;
import cn.crowdos.cli.service.ScaffoldResult;
import cn.crowdos.cli.service.SweepRunOutput;
import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.simsys.dataset.DatasetFormat;
import cn.crowdos.simsys.dataset.DatasetImportOptions;
import cn.crowdos.simsys.experiment.AggregatedBenchmarkReport;
import cn.crowdos.simsys.experiment.MetricKey;
import cn.crowdos.simsys.experiment.ParameterSweepReport;
import cn.crowdos.simsys.experiment.SweepConfig;
import cn.crowdos.simsys.experiment.SweepParameter;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Defines the 11 CrowdOS MCP tools, their JSON Schemas, OpenAI function-calling
 * schemas, in-process execution dispatch backed by {@link CrowdOSFacade}, and
 * live {@code crowdos-server} bridge tools backed by {@link LiveServerHttpClient}.
 */
public class McpToolExecutor {

    public static final String TOOL_LIST_ALGORITHMS = "crowdos_list_algorithms";
    public static final String TOOL_GENERATE_SCENARIO = "crowdos_generate_scenario";
    public static final String TOOL_RUN_ASSIGNMENT = "crowdos_run_assignment";
    public static final String TOOL_RUN_BENCHMARK = "crowdos_run_benchmark";
    public static final String TOOL_EVALUATE_QUALITY = "crowdos_evaluate_quality";
    public static final String TOOL_SCAFFOLD_PLUGIN = "crowdos_scaffold_plugin";
    public static final String TOOL_IMPORT_DATASET = "crowdos_import_dataset";
    public static final String TOOL_RUN_SWEEP = "crowdos_run_sweep";
    public static final String TOOL_LIVE_SNAPSHOT = "crowdos_live_snapshot";
    public static final String TOOL_LIVE_ACTION = "crowdos_live_action";
    public static final String TOOL_ANALYZE_EXPERIMENT = "crowdos_analyze_experiment";

    private static final List<String> PRESET_ENUM = Collections.unmodifiableList(Arrays.asList(
            "CAMPUS_MCS", "MULTI_SKILL", "DAG_WORKFLOW", "ROBUST_STRESS", "CLUSTERED_HOTSPOTS", "HETERO_COLLAB"
    ));

    private static final List<String> FORMAT_ENUM = Collections.unmodifiableList(Arrays.asList(
            "md", "csv", "json", "latex", "bibtex", "svg"
    ));

    private static final List<String> QUALITY_METHOD_ENUM = Collections.unmodifiableList(Arrays.asList(
            "truth-discovery", "majority", "outlier-mean"
    ));

    private static final List<String> DATASET_FORMAT_ENUM = Collections.unmodifiableList(Arrays.asList(
            "GEOLIFE", "FOURSQUARE", "TAXI"
    ));

    private static final List<String> SAMPLE_DATASET_ENUM = Collections.unmodifiableList(Arrays.asList(
            "geolife_sample", "foursquare_sample"
    ));

    private static final List<String> SWEEP_PARAMETER_ENUM = Collections.unmodifiableList(Arrays.asList(
            "PARTICIPANT_COUNT", "TASK_COUNT", "MALICIOUS_RATIO",
            "RELIABILITY_FLOOR", "BUDGET_SCALE", "TIME_SLOTS", "PRIVACY_EPSILON"
    ));

    private static final List<String> METRIC_ENUM = Collections.unmodifiableList(Arrays.asList(
            "assignmentRate", "completionRate", "totalTravelDistance", "avgTravelDistance",
            "totalCost", "runtimeMillis", "workloadStdDev", "workloadGini", "truthMae",
            "meanPerturbationDistance", "totalEnergyConsumed", "avgWorkerUtility",
            "platformUtility", "budgetUtilization", "irSatisfactionRate", "maxTruthfulnessRegret"
    ));

    private static final List<String> ANALYSIS_LANGUAGE_ENUM = Collections.unmodifiableList(Arrays.asList(
            "zh", "en"
    ));

    private static final Set<String> KNOWN_TOOLS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            TOOL_LIST_ALGORITHMS,
            TOOL_GENERATE_SCENARIO,
            TOOL_RUN_ASSIGNMENT,
            TOOL_RUN_BENCHMARK,
            TOOL_EVALUATE_QUALITY,
            TOOL_SCAFFOLD_PLUGIN,
            TOOL_IMPORT_DATASET,
            TOOL_RUN_SWEEP,
            TOOL_LIVE_SNAPSHOT,
            TOOL_LIVE_ACTION,
            TOOL_ANALYZE_EXPERIMENT
    )));

    private final CrowdOSFacade facade;
    private final ObjectMapper mapper;
    private final LiveServerHttpClient liveClient;
    private final LocalExperimentAnalyzer localAnalyzer;

    public McpToolExecutor(CrowdOSFacade facade) {
        this(facade, null);
    }

    public McpToolExecutor(CrowdOSFacade facade, LiveServerHttpClient liveClient) {
        if (facade == null) {
            throw new IllegalArgumentException("CrowdOSFacade must not be null");
        }
        this.facade = facade;
        this.mapper = facade.getObjectMapper();
        this.liveClient = liveClient == null ? new LiveServerHttpClient(this.mapper) : liveClient;
        this.localAnalyzer = new LocalExperimentAnalyzer(facade);
    }

    public boolean hasTool(String toolName) {
        return toolName != null && KNOWN_TOOLS.contains(toolName);
    }

    public Set<String> getToolNames() {
        return KNOWN_TOOLS;
    }

    /**
     * Builds the MCP {@code tools/list} array containing all 11 CrowdOS tool definitions.
     *
     * @return Jackson {@link ArrayNode} of MCP tool descriptors
     */
    public ArrayNode buildMcpToolsArray() {
        ArrayNode tools = mapper.createArrayNode();
        tools.add(buildToolDescriptor(
                TOOL_LIST_ALGORITHMS,
                "List registered CrowdOS built-in and SPI paper-backed scheduling algorithms with academic metadata.",
                buildListAlgorithmsSchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_GENERATE_SCENARIO,
                "Generate a deterministic synthetic crowdsensing scenario from a benchmark preset and optionally save it to JSON.",
                buildGenerateScenarioSchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_RUN_ASSIGNMENT,
                "Execute a registered CrowdOS task assignment algorithm on a JSON scenario file or inline scenario JSON.",
                buildRunAssignmentSchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_RUN_BENCHMARK,
                "Run a reproducible single-seed or multi-seed multi-algorithm CrowdOS benchmark comparison on a preset, JSON scenario, or real dataset sample, exporting Markdown, CSV, JSON, LaTeX, BibTeX, or SVG.",
                buildRunBenchmarkSchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_EVALUATE_QUALITY,
                "Evaluate crowdsourced task submissions via TRO quality optimization (truth-discovery, majority, or outlier-mean).",
                buildEvaluateQualitySchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_SCAFFOLD_PLUGIN,
                "Generate a standalone Java 17 Maven SPI algorithm plugin project with @PaperReference, SPI registration, and JUnit 5 tests.",
                buildScaffoldPluginSchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_IMPORT_DATASET,
                "Import a real-world spatiotemporal dataset (GeoLife, Foursquare/Gowalla, or Taxi trace) from a built-in sample, local file, or inline text into a validated CrowdOS ScenarioSpec JSON.",
                buildImportDatasetSchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_RUN_SWEEP,
                "Run a multi-seed 1D parameter sensitivity sweep across CrowdOS algorithms on a preset, real dataset sample, or scenario, returning formatted Markdown/CSV/JSON/LaTeX/BibTeX/SVG output and structured summary.",
                buildRunSweepSchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_LIVE_SNAPSHOT,
                "Query live health metrics or the full real-time state snapshot (tasks, participants, assignments, leaderboard, recent events) from a running crowdos-server instance.",
                buildLiveSnapshotSchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_LIVE_ACTION,
                "Execute a live operational action on a running crowdos-server instance (load_preset, create_task, spawn_workers, select_algorithm, dispatch, step, reset, configure_privacy, evaluate_incentives, privacy_tradeoff, or agent_chat).",
                buildLiveActionSchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_ANALYZE_EXPERIMENT,
                "Draft grounded paper-ready CN/EN experiment conclusions and LaTeX discussion snippets (with strictly verified @PaperReference citations) via live crowdos-server or deterministic offline local fallback when payload is provided.",
                buildAnalyzeExperimentSchema()
        ));
        return tools;
    }

    /**
     * Builds OpenAI Chat Completions {@code tools} array wrapping the exact same 11 tools.
     *
     * @return Jackson {@link ArrayNode} in OpenAI function-calling schema
     */
    public ArrayNode buildOpenAiToolsArray() {
        ArrayNode openAiTools = mapper.createArrayNode();
        ArrayNode mcpTools = buildMcpToolsArray();
        for (JsonNode mcpTool : mcpTools) {
            ObjectNode wrapper = mapper.createObjectNode();
            wrapper.put("type", "function");
            ObjectNode fn = mapper.createObjectNode();
            fn.put("name", mcpTool.get("name").asText());
            fn.put("description", mcpTool.get("description").asText());
            fn.set("parameters", mcpTool.get("inputSchema"));
            wrapper.set("function", fn);
            openAiTools.add(wrapper);
        }
        return openAiTools;
    }

    /**
     * Executes a named CrowdOS tool with JSON arguments and returns the text/JSON result payload.
     *
     * @param toolName  one of the 11 canonical CrowdOS tool names
     * @param arguments JSON object node of tool arguments (may be null)
     * @return formatted text or JSON result
     * @throws IOException if file I/O fails
     */
    public String execute(String toolName, JsonNode arguments) throws IOException {
        if (toolName == null || toolName.trim().isEmpty()) {
            throw new IllegalArgumentException("Tool name must not be null or blank");
        }
        JsonNode args = (arguments == null || arguments.isNull()) ? mapper.createObjectNode() : arguments;
        if (!args.isObject()) {
            throw new IllegalArgumentException("Tool arguments must be a JSON object");
        }

        switch (toolName.trim()) {
            case TOOL_LIST_ALGORITHMS:
                return executeListAlgorithms(args);
            case TOOL_GENERATE_SCENARIO:
                return executeGenerateScenario(args);
            case TOOL_RUN_ASSIGNMENT:
                return executeRunAssignment(args);
            case TOOL_RUN_BENCHMARK:
                return executeRunBenchmark(args);
            case TOOL_EVALUATE_QUALITY:
                return executeEvaluateQuality(args);
            case TOOL_SCAFFOLD_PLUGIN:
                return executeScaffoldPlugin(args);
            case TOOL_IMPORT_DATASET:
                return executeImportDataset(args);
            case TOOL_RUN_SWEEP:
                return executeRunSweep(args);
            case TOOL_LIVE_SNAPSHOT:
                return executeLiveSnapshot(args);
            case TOOL_LIVE_ACTION:
                return executeLiveAction(args);
            case TOOL_ANALYZE_EXPERIMENT:
                return executeAnalyzeExperiment(args);
            default:
                throw new IllegalArgumentException("Unknown tool: " + toolName);
        }
    }

    private String executeListAlgorithms(JsonNode args) throws IOException {
        boolean papersOnly = readOptionalBoolean(args, "papersOnly", false);
        List<AlgorithmCatalog.AlgorithmEntry> entries = facade.listAlgorithms(papersOnly);
        return mapper.writeValueAsString(entries);
    }

    private String executeGenerateScenario(JsonNode args) throws IOException {
        String preset = readRequiredString(args, "preset");
        long seed = readOptionalLong(args, "seed", 42L);
        Integer tasks = readOptionalInt(args, "tasks");
        Integer participants = readOptionalInt(args, "participants");
        String outputPathStr = readOptionalString(args, "outputPath");
        Path outputPath = outputPathStr == null ? null : Paths.get(outputPathStr);

        ScenarioSpec spec = facade.generateScenario(preset, seed, tasks, participants, outputPath);
        if (outputPath != null) {
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("scenarioName", spec.getName());
            summary.put("preset", CrowdOSFacade.parsePreset(preset).name());
            summary.put("seed", Long.valueOf(spec.getSeed()));
            summary.put("tasks", Integer.valueOf(spec.getTasks().size()));
            summary.put("participants", Integer.valueOf(spec.getParticipants().size()));
            summary.put("timeSlots", Integer.valueOf(spec.getTimeSlots()));
            summary.put("outputPath", outputPath.toAbsolutePath().normalize().toString());
            return mapper.writeValueAsString(summary);
        }
        return facade.scenarioToJson(spec);
    }

    private String executeRunAssignment(JsonNode args) throws IOException {
        String algorithm = readRequiredString(args, "algorithm");
        String scenarioPathStr = readOptionalString(args, "scenarioPath");
        String scenarioJson = readOptionalString(args, "scenarioJson");
        if (scenarioPathStr == null && scenarioJson == null) {
            throw new IllegalArgumentException(
                    "crowdos_run_assignment requires either 'scenarioPath' or 'scenarioJson'"
            );
        }
        Path scenarioPath = scenarioPathStr == null ? null : Paths.get(scenarioPathStr);
        ScenarioSpec scenario = facade.loadScenario(scenarioPath, scenarioJson);
        AssignmentRunResult result = facade.runAssignment(algorithm, scenario, null);
        return mapper.writeValueAsString(result);
    }

    private String executeRunBenchmark(JsonNode args) throws IOException {
        List<String> algorithms = readOptionalStringList(args, "algorithms");
        String scenarioPathStr = readOptionalString(args, "scenarioPath");
        String preset = readOptionalString(args, "preset");
        String dataset = readOptionalString(args, "dataset");
        long seed = readOptionalLong(args, "seed", 42L);
        int seeds = readOptionalIntValue(args, "seeds", 1);
        if (seeds < 1) {
            throw new IllegalArgumentException("Parameter 'seeds' must be >= 1, got: " + seeds);
        }
        int timeSlots = readOptionalIntValue(args, "timeSlots", 1);
        boolean enableReliability = readOptionalBoolean(args, "enableReliability", true);
        boolean enableNoise = readOptionalBoolean(args, "enableNoise", false);
        String metricRaw = readOptionalString(args, "metric");
        MetricKey metric = metricRaw == null ? MetricKey.COMPLETION_RATE : MetricKey.fromString(metricRaw);
        String format = readOptionalString(args, "format");
        if (format == null) {
            format = "md";
        }
        String outPathStr = readOptionalString(args, "outPath");
        if (outPathStr == null) {
            outPathStr = readOptionalString(args, "outputPath");
        }
        Path outPath = outPathStr == null ? null : Paths.get(outPathStr);

        if (seeds > 1) {
            AggregatedBenchmarkReport report;
            if (scenarioPathStr != null) {
                ScenarioSpec scenario = facade.loadScenario(Paths.get(scenarioPathStr), null);
                report = facade.runMultiSeedBenchmark(
                        algorithms, scenario, seed, seeds, timeSlots, enableReliability, enableNoise
                );
            } else if (dataset != null) {
                ScenarioSpec scenario = facade.importDataset(null, null, dataset, null, null);
                report = facade.runMultiSeedBenchmark(
                        algorithms, scenario, seed, seeds, timeSlots, enableReliability, enableNoise
                );
            } else {
                String effectivePreset = (preset != null) ? preset : "CAMPUS_MCS";
                report = facade.runMultiSeedPresetBenchmark(
                        algorithms, effectivePreset, seed, seeds, timeSlots, enableReliability, enableNoise
                );
            }
            return facade.exportAggregatedBenchmark(report, format, metric, outPath);
        }

        ScenarioSpec scenario;
        if (scenarioPathStr != null) {
            scenario = facade.loadScenario(Paths.get(scenarioPathStr), null);
        } else if (dataset != null) {
            scenario = facade.importDataset(null, null, dataset, null, null);
        } else {
            String effectivePreset = (preset != null) ? preset : "CAMPUS_MCS";
            scenario = facade.generateScenario(effectivePreset, seed, null, null, null);
        }

        BenchmarkRunOutput output = facade.runBenchmark(
                algorithms, scenario, seed, timeSlots, enableReliability, enableNoise, format, metric, outPath
        );
        return output.getFormattedContent();
    }

    private String executeEvaluateQuality(JsonNode args) throws IOException {
        String taskId = readOptionalString(args, "taskId");
        String method = readOptionalString(args, "method");
        String submissionsJson = readOptionalString(args, "submissionsJson");
        String inputPathStr = readOptionalString(args, "inputPath");
        if (submissionsJson == null && inputPathStr == null) {
            throw new IllegalArgumentException(
                    "crowdos_evaluate_quality requires either 'submissionsJson' or 'inputPath'"
            );
        }
        Path inputPath = inputPathStr == null ? null : Paths.get(inputPathStr);
        QualityReport report = facade.evaluateQuality(taskId, method, inputPath, submissionsJson);
        return mapper.writeValueAsString(report);
    }

    private String executeScaffoldPlugin(JsonNode args) throws IOException {
        String name = readRequiredString(args, "name");
        String packageName = readOptionalString(args, "packageName");
        if (packageName == null) {
            packageName = PluginScaffolder.DEFAULT_PACKAGE;
        }
        String outputDir = readRequiredString(args, "outputDir");
        ScaffoldResult result = facade.scaffoldPlugin(name, packageName, Paths.get(outputDir));
        return mapper.writeValueAsString(result);
    }

    private String executeImportDataset(JsonNode args) throws IOException {
        if (readOptionalBoolean(args, "listSamples", false)) {
            return mapper.writeValueAsString(facade.listBuiltInDatasets());
        }
        String sampleId = readOptionalString(args, "sampleId");
        String formatStr = readOptionalString(args, "format");
        DatasetFormat format = formatStr == null ? null : DatasetFormat.fromString(formatStr);
        String inputPathStr = readOptionalString(args, "inputPath");
        Path inputPath = inputPathStr == null ? null : Paths.get(inputPathStr);
        String rawContent = readOptionalString(args, "rawContent");

        String outPathStr = readOptionalString(args, "outPath");
        if (outPathStr == null) {
            outPathStr = readOptionalString(args, "outputPath");
        }
        Path outPath = outPathStr == null ? null : Paths.get(outPathStr);

        DatasetImportOptions.Builder optBuilder = DatasetImportOptions.builder();
        String scenarioName = readOptionalString(args, "scenarioName");
        if (scenarioName != null) {
            optBuilder.scenarioName(scenarioName);
        }
        Integer maxTasks = readOptionalInt(args, "maxTasks");
        if (maxTasks == null) {
            maxTasks = readOptionalInt(args, "tasks");
        }
        if (maxTasks != null) {
            optBuilder.maxTasks(maxTasks.intValue());
        }
        Integer maxParticipants = readOptionalInt(args, "maxParticipants");
        if (maxParticipants == null) {
            maxParticipants = readOptionalInt(args, "participants");
        }
        if (maxParticipants != null) {
            optBuilder.maxParticipants(maxParticipants.intValue());
        }
        Integer timeSlots = readOptionalInt(args, "timeSlots");
        if (timeSlots != null) {
            optBuilder.timeSlots(timeSlots.intValue());
        }
        Double taskRadius = readOptionalDouble(args, "taskRadius");
        if (taskRadius != null) {
            optBuilder.taskRadius(taskRadius.doubleValue());
        }
        if (args.hasNonNull("seed")) {
            optBuilder.seed(readOptionalLong(args, "seed", 42L));
        }

        ScenarioSpec spec = facade.importDataset(
                format, inputPath, sampleId, rawContent, optBuilder.build(), outPath
        );

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("scenarioName", spec.getName());
        summary.put("description", spec.getDescription());
        summary.put("seed", Long.valueOf(spec.getSeed()));
        summary.put("participants", Integer.valueOf(spec.getParticipants().size()));
        summary.put("tasks", Integer.valueOf(spec.getTasks().size()));
        summary.put("timeSlots", Integer.valueOf(spec.getTimeSlots()));
        summary.put("areaWidth", Double.valueOf(spec.getAreaWidth()));
        summary.put("areaHeight", Double.valueOf(spec.getAreaHeight()));
        if (outPath != null) {
            summary.put("outPath", outPath.toAbsolutePath().normalize().toString());
        }
        summary.put("metadata", spec.getMetadata());
        return mapper.writeValueAsString(summary);
    }

    private String executeRunSweep(JsonNode args) throws IOException {
        SweepParameter parameter = SweepParameter.fromString(readRequiredString(args, "parameter"));
        List<Double> values = readRequiredDoubleList(args, "values");
        List<String> algorithms = readOptionalStringList(args, "algorithms");

        String preset = readOptionalString(args, "preset");
        if (preset == null) {
            preset = readOptionalString(args, "basePreset");
        }
        String dataset = readOptionalString(args, "dataset");
        if (dataset == null) {
            dataset = readOptionalString(args, "baseDataset");
        }
        String scenarioPathStr = readOptionalString(args, "scenarioPath");

        long baseSeed = args.hasNonNull("seed")
                ? readOptionalLong(args, "seed", 42L)
                : readOptionalLong(args, "baseSeed", 42L);
        int seedsPerPoint = args.hasNonNull("seeds")
                ? readOptionalIntValue(args, "seeds", 3)
                : readOptionalIntValue(args, "seedsPerPoint", 3);
        int timeSlots = readOptionalIntValue(args, "timeSlots", 1);
        boolean enableReliability = readOptionalBoolean(args, "enableReliability", true);
        boolean enableNoise = readOptionalBoolean(args, "enableNoise", false);

        String metricRaw = readOptionalString(args, "metric");
        MetricKey metric = metricRaw == null ? MetricKey.COMPLETION_RATE : MetricKey.fromString(metricRaw);
        String format = readOptionalString(args, "format");
        if (format == null) {
            format = "md";
        }
        String outPathStr = readOptionalString(args, "outPath");
        if (outPathStr == null) {
            outPathStr = readOptionalString(args, "outputPath");
        }
        Path outPath = outPathStr == null ? null : Paths.get(outPathStr);

        SweepConfig.Builder builder = SweepConfig.builder()
                .parameter(parameter)
                .values(values)
                .algorithms(algorithms)
                .baseSeed(baseSeed)
                .seedsPerPoint(seedsPerPoint)
                .timeSlots(timeSlots)
                .enableReliability(enableReliability)
                .enableNoise(enableNoise);

        if (scenarioPathStr != null) {
            builder.baseScenario(facade.loadScenario(Paths.get(scenarioPathStr), null));
        } else if (dataset != null) {
            builder.baseDataset(dataset);
        } else if (preset != null) {
            builder.basePreset(CrowdOSFacade.parsePreset(preset).name());
        } else {
            builder.basePreset("CAMPUS_MCS");
        }

        SweepRunOutput output = facade.runParameterSweep(builder.build(), metric, format, outPath);
        ParameterSweepReport report = output.getReport();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("parameter", report.getParameter().name());
        payload.put("parameterLabel", report.getParameterLabel());
        payload.put("parameterUnit", report.getParameterUnit());
        payload.put("metric", output.getMetric().getKey());
        payload.put("scenarioSource", report.getScenarioSource());
        payload.put("seeds", report.getSeeds());
        payload.put("algorithms", report.getAlgorithms());
        payload.put("pointCount", Integer.valueOf(report.getPoints().size()));
        payload.put("format", output.getFormat());
        if (output.getOutputPath() != null) {
            payload.put("outPath", output.getOutputPath());
        }
        payload.put("formattedReport", output.getFormattedText());
        return mapper.writeValueAsString(payload);
    }

    private String executeLiveSnapshot(JsonNode args) throws IOException {
        String serverUrl = readOptionalString(args, "serverUrl");
        String passcode = readOptionalString(args, "passcode");
        boolean healthOnly = readOptionalBoolean(args, "healthOnly", false);
        boolean includeEvents = readOptionalBoolean(args, "includeEvents", true);

        JsonNode result = healthOnly
                ? liveClient.fetchHealth(serverUrl, passcode)
                : liveClient.fetchSnapshot(serverUrl, passcode, includeEvents);
        return mapper.writeValueAsString(result);
    }

    private String executeLiveAction(JsonNode args) throws IOException {
        String action = readRequiredString(args, "action");
        String serverUrl = readOptionalString(args, "serverUrl");
        String passcode = readOptionalString(args, "passcode");
        JsonNode paramsNode = readOptionalJsonObject(args, "params");

        JsonNode result = liveClient.executeAction(action, paramsNode, serverUrl, passcode);
        return mapper.writeValueAsString(result);
    }

    private String executeAnalyzeExperiment(JsonNode args) throws IOException {
        String sourceType = LocalExperimentAnalyzer.normalizeSourceType(readRequiredString(args, "sourceType"));
        String language = LocalExperimentAnalyzer.normalizeLanguage(readOptionalString(args, "language"));
        String focusMetric = readOptionalString(args, "focusMetric");
        String title = readOptionalString(args, "title");
        JsonNode payloadNode = readOptionalJsonObject(args, "payload");
        String serverUrl = readOptionalString(args, "serverUrl");
        String passcode = readOptionalString(args, "passcode");

        try {
            JsonNode liveResult = liveClient.analyzeExperiment(
                    sourceType, language, focusMetric, title, payloadNode, serverUrl, passcode
            );
            return mapper.writeValueAsString(liveResult);
        } catch (LiveServerHttpClient.ServerUnreachableException unreachable) {
            if (payloadNode != null && payloadNode.isObject() && payloadNode.size() > 0) {
                ObjectNode fallback = localAnalyzer.analyze(sourceType, language, focusMetric, title, payloadNode);
                return mapper.writeValueAsString(fallback);
            }
            throw unreachable;
        }
    }

    private ObjectNode buildToolDescriptor(String name, String description, ObjectNode inputSchema) {
        ObjectNode node = mapper.createObjectNode();
        node.put("name", name);
        node.put("description", description);
        node.set("inputSchema", inputSchema);
        return node;
    }

    private ObjectNode buildListAlgorithmsSchema() {
        ObjectNode schema = newObjectSchema();
        ObjectNode props = (ObjectNode) schema.get("properties");
        props.set("papersOnly", prop("boolean", "If true, return only algorithms annotated with @PaperReference."));
        return schema;
    }

    private ObjectNode buildGenerateScenarioSchema() {
        ObjectNode schema = newObjectSchema();
        ObjectNode props = (ObjectNode) schema.get("properties");
        props.set("preset", enumProp("string", PRESET_ENUM,
                "Benchmark scenario preset (CAMPUS_MCS, MULTI_SKILL, DAG_WORKFLOW, ROBUST_STRESS, CLUSTERED_HOTSPOTS, HETERO_COLLAB)."));
        props.set("seed", prop("integer", "Deterministic random seed (default 42)."));
        props.set("tasks", prop("integer", "Optional override for number of tasks."));
        props.set("participants", prop("integer", "Optional override for number of participants."));
        props.set("outputPath", prop("string", "Optional file path where scenario JSON will be written."));
        addRequired(schema, "preset");
        return schema;
    }

    private ObjectNode buildRunAssignmentSchema() {
        ObjectNode schema = newObjectSchema();
        ObjectNode props = (ObjectNode) schema.get("properties");
        props.set("algorithm", prop("string", "Registered CrowdOS algorithm name (e.g., RobustTA, CompactDAG, STCorrelatedMTA, T_Most)."));
        props.set("scenarioPath", prop("string", "Path to a CrowdOS scenario JSON file."));
        props.set("scenarioJson", prop("string", "Inline CrowdOS scenario JSON string."));
        addRequired(schema, "algorithm");
        return schema;
    }

    private ObjectNode buildRunBenchmarkSchema() {
        ObjectNode schema = newObjectSchema();
        ObjectNode props = (ObjectNode) schema.get("properties");
        ObjectNode algosProp = mapper.createObjectNode();
        algosProp.put("type", "array");
        algosProp.put("description", "List of registered algorithm names to compare (omit or pass ['all'] for all algorithms).");
        ObjectNode items = mapper.createObjectNode();
        items.put("type", "string");
        algosProp.set("items", items);
        props.set("algorithms", algosProp);
        props.set("preset", enumProp("string", PRESET_ENUM, "Scenario preset fallback when scenarioPath and dataset are omitted."));
        props.set("dataset", enumProp("string", SAMPLE_DATASET_ENUM, "Optional built-in real dataset sample (geolife_sample or foursquare_sample)."));
        props.set("scenarioPath", prop("string", "Path to an existing scenario JSON file."));
        props.set("seed", prop("integer", "Deterministic random seed (default 42)."));
        props.set("seeds", prop("integer", "Number of deterministic seeds to aggregate (default 1; >1 runs MultiSeedBenchmarkRunner with mean +/- std)."));
        props.set("timeSlots", prop("integer", "Number of discrete simulation time slots (default 1)."));
        props.set("enableReliability", prop("boolean", "Enable stochastic worker reliability dropout simulation."));
        props.set("enableNoise", prop("boolean", "Enable noisy/malicious sensing submission injection and TRO truth evaluation."));
        props.set("metric", enumProp("string", METRIC_ENUM, "Target evaluation metric for SVG bar chart export (default completionRate)."));
        props.set("format", enumProp("string", FORMAT_ENUM, "Output report format: md, csv, json, latex, bibtex, or svg (default md)."));
        props.set("outPath", prop("string", "Optional file path where the formatted report will be written."));
        return schema;
    }

    private ObjectNode buildEvaluateQualitySchema() {
        ObjectNode schema = newObjectSchema();
        ObjectNode props = (ObjectNode) schema.get("properties");
        props.set("taskId", prop("string", "Task identifier to evaluate (optional if embedded in submissions)."));
        props.set("method", enumProp("string", QUALITY_METHOD_ENUM, "TRO evaluation method (default truth-discovery)."));
        props.set("submissionsJson", prop("string", "Inline JSON array or wrapper object containing TaskSubmission entries."));
        props.set("inputPath", prop("string", "Path to JSON file containing TaskSubmission entries."));
        return schema;
    }

    private ObjectNode buildScaffoldPluginSchema() {
        ObjectNode schema = newObjectSchema();
        ObjectNode props = (ObjectNode) schema.get("properties");
        props.set("name", prop("string", "Custom algorithm / plugin name (must be a valid Java identifier prefix)."));
        props.set("packageName", prop("string", "Java package name (default cn.example.crowdos)."));
        props.set("outputDir", prop("string", "Directory path where the standalone Maven SPI plugin project will be created."));
        addRequired(schema, "name", "outputDir");
        return schema;
    }

    private ObjectNode buildImportDatasetSchema() {
        ObjectNode schema = newObjectSchema();
        ObjectNode props = (ObjectNode) schema.get("properties");
        props.set("listSamples", prop("boolean", "If true, list built-in sample datasets instead of importing."));
        props.set("sampleId", enumProp("string", SAMPLE_DATASET_ENUM,
                "Built-in anonymized sample dataset ID (geolife_sample or foursquare_sample)."));
        props.set("format", enumProp("string", DATASET_FORMAT_ENUM,
                "Real-world dataset format (GEOLIFE, FOURSQUARE, or TAXI). Required for inputPath or rawContent."));
        props.set("inputPath", prop("string", "Local file or directory path for raw trajectory/check-in data."));
        props.set("rawContent", prop("string", "Inline UTF-8 dataset text content in the specified format."));
        props.set("scenarioName", prop("string", "Optional custom name assigned to the imported scenario."));
        props.set("maxTasks", prop("integer", "Maximum number of hotspot/POI tasks to extract (default 15)."));
        props.set("maxParticipants", prop("integer", "Maximum number of participants to extract (default 25)."));
        props.set("timeSlots", prop("integer", "Number of discrete simulation time slots (default 3)."));
        props.set("taskRadius", prop("number", "Task spatial coverage radius in projected units (default 22.0)."));
        props.set("seed", prop("integer", "Deterministic random seed for attribute synthesis (default 42)."));
        props.set("outPath", prop("string", "Optional output file path where the imported ScenarioSpec JSON is saved."));
        return schema;
    }

    private ObjectNode buildRunSweepSchema() {
        ObjectNode schema = newObjectSchema();
        ObjectNode props = (ObjectNode) schema.get("properties");
        props.set("parameter", enumProp("string", SWEEP_PARAMETER_ENUM,
                "Parameter dimension to sweep (PARTICIPANT_COUNT, TASK_COUNT, MALICIOUS_RATIO, RELIABILITY_FLOOR, BUDGET_SCALE, TIME_SLOTS, PRIVACY_EPSILON)."));
        ObjectNode valuesProp = mapper.createObjectNode();
        valuesProp.put("type", "array");
        valuesProp.put("description", "Ordered numeric values for the swept parameter (e.g. [10, 20, 30]).");
        ObjectNode valItems = mapper.createObjectNode();
        valItems.put("type", "number");
        valuesProp.set("items", valItems);
        props.set("values", valuesProp);
        ObjectNode algosProp = mapper.createObjectNode();
        algosProp.put("type", "array");
        algosProp.put("description", "Registered algorithm names to evaluate (omit or pass ['all'] for all algorithms).");
        ObjectNode algoItems = mapper.createObjectNode();
        algoItems.put("type", "string");
        algosProp.set("items", algoItems);
        props.set("algorithms", algosProp);
        props.set("preset", enumProp("string", PRESET_ENUM, "Synthetic preset used when dataset and scenarioPath are omitted (default CAMPUS_MCS)."));
        props.set("dataset", enumProp("string", SAMPLE_DATASET_ENUM, "Optional built-in real dataset sample (geolife_sample or foursquare_sample)."));
        props.set("scenarioPath", prop("string", "Optional path to a CrowdOS scenario JSON file."));
        props.set("seed", prop("integer", "Base deterministic random seed (default 42)."));
        props.set("seeds", prop("integer", "Number of deterministic seeds per sweep point (default 3)."));
        props.set("timeSlots", prop("integer", "Simulation time slots per point (default 1; 0 uses scenario default)."));
        props.set("enableReliability", prop("boolean", "Enable stochastic worker reliability dropout simulation (default true)."));
        props.set("enableNoise", prop("boolean", "Enable noisy/malicious sensing injection and TRO evaluation (default false)."));
        props.set("metric", enumProp("string", METRIC_ENUM, "Target metric for Markdown, LaTeX, and SVG line chart output (default completionRate)."));
        props.set("format", enumProp("string", FORMAT_ENUM, "Output format: md, csv, json, latex, bibtex, or svg (default md)."));
        props.set("outPath", prop("string", "Optional file path where the formatted sweep report is saved."));
        addRequired(schema, "parameter", "values");
        return schema;
    }

    private ObjectNode buildLiveSnapshotSchema() {
        ObjectNode schema = newObjectSchema();
        ObjectNode props = (ObjectNode) schema.get("properties");
        props.set("serverUrl", prop("string",
                "Optional crowdos-server base URL (defaults to CROWDOS_SERVER_URL env or http://127.0.0.1:8080)."));
        props.set("passcode", prop("string",
                "Optional field passcode sent via X-CrowdOS-Passcode header (defaults to CROWDOS_SERVER_PASSCODE env)."));
        props.set("healthOnly", prop("boolean",
                "If true, query GET /api/v1/system/health; otherwise query GET /api/v1/system/snapshot (default false)."));
        props.set("includeEvents", prop("boolean",
                "When healthOnly is false, whether to include recentEvents in the snapshot (default true)."));
        return schema;
    }

    private ObjectNode buildLiveActionSchema() {
        ObjectNode schema = newObjectSchema();
        ObjectNode props = (ObjectNode) schema.get("properties");
        props.set("action", enumProp("string", LiveServerHttpClient.SUPPORTED_ACTIONS,
                "Live server operational action to invoke on crowdos-server."));
        props.set("params", prop("object",
                "Optional JSON object payload forwarded to the corresponding crowdos-server REST endpoint."));
        props.set("serverUrl", prop("string",
                "Optional crowdos-server base URL (defaults to CROWDOS_SERVER_URL env or http://127.0.0.1:8080)."));
        props.set("passcode", prop("string",
                "Optional field passcode sent via X-CrowdOS-Passcode header (defaults to CROWDOS_SERVER_PASSCODE env)."));
        addRequired(schema, "action");
        return schema;
    }

    private ObjectNode buildAnalyzeExperimentSchema() {
        ObjectNode schema = newObjectSchema();
        ObjectNode props = (ObjectNode) schema.get("properties");
        props.set("sourceType", enumProp("string", LocalExperimentAnalyzer.SUPPORTED_SOURCE_TYPES,
                "Experiment source category: BENCHMARK, SWEEP, INCENTIVE, PRIVACY_TRADEOFF, or LIVE_SNAPSHOT."));
        props.set("language", enumProp("string", ANALYSIS_LANGUAGE_ENUM,
                "Output analysis language: zh (Chinese, default) or en (English)."));
        props.set("focusMetric", prop("string",
                "Optional target metric to emphasize (e.g., completionRate, totalTravelDistance, truthMae, irSatisfactionRate)."));
        props.set("title", prop("string",
                "Optional custom title for the generated paper conclusion report."));
        props.set("payload", prop("object",
                "Optional structured experiment output JSON; required for deterministic local offline fallback if crowdos-server is unreachable."));
        props.set("serverUrl", prop("string",
                "Optional crowdos-server base URL (defaults to CROWDOS_SERVER_URL env or http://127.0.0.1:8080)."));
        props.set("passcode", prop("string",
                "Optional field passcode sent via X-CrowdOS-Passcode header (defaults to CROWDOS_SERVER_PASSCODE env)."));
        addRequired(schema, "sourceType");
        return schema;
    }

    private JsonNode readOptionalJsonObject(JsonNode args, String field) throws IOException {
        if (args == null || !args.has(field) || args.get(field).isNull()) {
            return null;
        }
        JsonNode node = args.get(field);
        if (node.isObject()) {
            return node;
        }
        if (node.isTextual()) {
            String raw = node.asText().trim();
            if (raw.isEmpty()) {
                return null;
            }
            try {
                JsonNode parsed = mapper.readTree(raw);
                if (parsed != null && parsed.isObject()) {
                    return parsed;
                }
            } catch (IOException e) {
                throw new IllegalArgumentException("Parameter '" + field + "' must be a valid JSON object", e);
            }
        }
        throw new IllegalArgumentException("Parameter '" + field + "' must be a JSON object");
    }

    private ObjectNode newObjectSchema() {
        ObjectNode schema = mapper.createObjectNode();
        schema.put("type", "object");
        schema.set("properties", mapper.createObjectNode());
        return schema;
    }

    private ObjectNode prop(String type, String description) {
        ObjectNode p = mapper.createObjectNode();
        p.put("type", type);
        p.put("description", description);
        return p;
    }

    private ObjectNode enumProp(String type, List<String> values, String description) {
        ObjectNode p = prop(type, description);
        ArrayNode arr = mapper.createArrayNode();
        for (String v : values) {
            arr.add(v);
        }
        p.set("enum", arr);
        return p;
    }

    private void addRequired(ObjectNode schema, String... fields) {
        ArrayNode req = mapper.createArrayNode();
        for (String f : fields) {
            req.add(f);
        }
        schema.set("required", req);
    }

    private static String readRequiredString(JsonNode args, String field) {
        String value = readOptionalString(args, field);
        if (value == null) {
            throw new IllegalArgumentException("Missing required parameter: '" + field + "'");
        }
        return value;
    }

    private static String readOptionalString(JsonNode args, String field) {
        if (args == null || !args.has(field) || args.get(field).isNull()) {
            return null;
        }
        JsonNode node = args.get(field);
        if (!node.isTextual()) {
            throw new IllegalArgumentException("Parameter '" + field + "' must be a string");
        }
        String text = node.asText().trim();
        return text.isEmpty() ? null : text;
    }

    private static boolean readOptionalBoolean(JsonNode args, String field, boolean defaultValue) {
        if (args == null || !args.has(field) || args.get(field).isNull()) {
            return defaultValue;
        }
        JsonNode node = args.get(field);
        if (node.isBoolean()) {
            return node.asBoolean();
        }
        if (node.isTextual()) {
            String text = node.asText().trim();
            if ("true".equalsIgnoreCase(text)) {
                return true;
            }
            if ("false".equalsIgnoreCase(text)) {
                return false;
            }
        }
        throw new IllegalArgumentException("Parameter '" + field + "' must be a boolean");
    }

    private static long readOptionalLong(JsonNode args, String field, long defaultValue) {
        if (args == null || !args.has(field) || args.get(field).isNull()) {
            return defaultValue;
        }
        JsonNode node = args.get(field);
        if (node.isIntegralNumber()) {
            return node.asLong();
        }
        if (node.isTextual()) {
            try {
                return Long.parseLong(node.asText().trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Parameter '" + field + "' must be an integer", e);
            }
        }
        throw new IllegalArgumentException("Parameter '" + field + "' must be an integer");
    }

    private static Integer readOptionalInt(JsonNode args, String field) {
        if (args == null || !args.has(field) || args.get(field).isNull()) {
            return null;
        }
        JsonNode node = args.get(field);
        if (node.isIntegralNumber()) {
            return Integer.valueOf(node.asInt());
        }
        if (node.isTextual()) {
            try {
                return Integer.valueOf(Integer.parseInt(node.asText().trim()));
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Parameter '" + field + "' must be an integer", e);
            }
        }
        throw new IllegalArgumentException("Parameter '" + field + "' must be an integer");
    }

    private static int readOptionalIntValue(JsonNode args, String field, int defaultValue) {
        Integer value = readOptionalInt(args, field);
        return value == null ? defaultValue : value.intValue();
    }

    private static Double readOptionalDouble(JsonNode args, String field) {
        if (args == null || !args.has(field) || args.get(field).isNull()) {
            return null;
        }
        JsonNode node = args.get(field);
        double value;
        if (node.isNumber()) {
            value = node.asDouble();
        } else if (node.isTextual()) {
            try {
                value = Double.parseDouble(node.asText().trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Parameter '" + field + "' must be a number", e);
            }
        } else {
            throw new IllegalArgumentException("Parameter '" + field + "' must be a number");
        }
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Parameter '" + field + "' must be finite");
        }
        return Double.valueOf(value);
    }

    private static List<Double> readRequiredDoubleList(JsonNode args, String field) {
        if (args == null || !args.has(field) || args.get(field).isNull()) {
            throw new IllegalArgumentException("Missing required parameter: '" + field + "'");
        }
        JsonNode node = args.get(field);
        List<Double> values = new ArrayList<>();
        if (node.isTextual()) {
            for (String part : node.asText().split(",")) {
                String trimmed = part.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                try {
                    double v = Double.parseDouble(trimmed);
                    if (!Double.isFinite(v)) {
                        throw new IllegalArgumentException("Parameter '" + field + "' contains non-finite value: " + trimmed);
                    }
                    values.add(Double.valueOf(v));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Parameter '" + field + "' contains invalid number: " + trimmed, e);
                }
            }
        } else if (node.isArray()) {
            for (JsonNode item : node) {
                double v;
                if (item.isNumber()) {
                    v = item.asDouble();
                } else if (item.isTextual()) {
                    try {
                        v = Double.parseDouble(item.asText().trim());
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("Parameter '" + field + "' elements must be numbers", e);
                    }
                } else {
                    throw new IllegalArgumentException("Parameter '" + field + "' elements must be numbers");
                }
                if (!Double.isFinite(v)) {
                    throw new IllegalArgumentException("Parameter '" + field + "' elements must be finite numbers");
                }
                values.add(Double.valueOf(v));
            }
        } else {
            throw new IllegalArgumentException("Parameter '" + field + "' must be an array of numbers");
        }
        if (values.isEmpty()) {
            throw new IllegalArgumentException("Parameter '" + field + "' must not be empty");
        }
        return values;
    }

    private static List<String> readOptionalStringList(JsonNode args, String field) {
        if (args == null || !args.has(field) || args.get(field).isNull()) {
            return Collections.emptyList();
        }
        JsonNode node = args.get(field);
        if (node.isTextual()) {
            String raw = node.asText().trim();
            if (raw.isEmpty()) {
                return Collections.emptyList();
            }
            List<String> list = new ArrayList<>();
            for (String part : raw.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    list.add(trimmed);
                }
            }
            return list;
        }
        if (!node.isArray()) {
            throw new IllegalArgumentException("Parameter '" + field + "' must be an array of strings");
        }
        List<String> list = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isTextual()) {
                throw new IllegalArgumentException("Parameter '" + field + "' elements must be strings");
            }
            String trimmed = item.asText().trim();
            if (!trimmed.isEmpty()) {
                list.add(trimmed);
            }
        }
        return list;
    }
}
