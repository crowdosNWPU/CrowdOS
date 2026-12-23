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
import cn.crowdos.cli.service.PluginScaffolder;
import cn.crowdos.cli.service.ScaffoldResult;
import cn.crowdos.dataservice.quality.QualityReport;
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
 * Defines the frozen 6 CrowdOS MCP tools, their JSON Schemas, OpenAI function-calling
 * schemas, and in-process execution dispatch backed by {@link CrowdOSFacade}.
 */
public class McpToolExecutor {

    public static final String TOOL_LIST_ALGORITHMS = "crowdos_list_algorithms";
    public static final String TOOL_GENERATE_SCENARIO = "crowdos_generate_scenario";
    public static final String TOOL_RUN_ASSIGNMENT = "crowdos_run_assignment";
    public static final String TOOL_RUN_BENCHMARK = "crowdos_run_benchmark";
    public static final String TOOL_EVALUATE_QUALITY = "crowdos_evaluate_quality";
    public static final String TOOL_SCAFFOLD_PLUGIN = "crowdos_scaffold_plugin";

    private static final List<String> PRESET_ENUM = Collections.unmodifiableList(Arrays.asList(
            "CAMPUS_MCS", "MULTI_SKILL", "DAG_WORKFLOW", "ROBUST_STRESS", "CLUSTERED_HOTSPOTS"
    ));

    private static final List<String> FORMAT_ENUM = Collections.unmodifiableList(Arrays.asList(
            "md", "csv", "json"
    ));

    private static final List<String> QUALITY_METHOD_ENUM = Collections.unmodifiableList(Arrays.asList(
            "truth-discovery", "majority", "outlier-mean"
    ));

    private static final Set<String> KNOWN_TOOLS = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            TOOL_LIST_ALGORITHMS,
            TOOL_GENERATE_SCENARIO,
            TOOL_RUN_ASSIGNMENT,
            TOOL_RUN_BENCHMARK,
            TOOL_EVALUATE_QUALITY,
            TOOL_SCAFFOLD_PLUGIN
    )));

    private final CrowdOSFacade facade;
    private final ObjectMapper mapper;

    public McpToolExecutor(CrowdOSFacade facade) {
        if (facade == null) {
            throw new IllegalArgumentException("CrowdOSFacade must not be null");
        }
        this.facade = facade;
        this.mapper = facade.getObjectMapper();
    }

    public boolean hasTool(String toolName) {
        return toolName != null && KNOWN_TOOLS.contains(toolName);
    }

    public Set<String> getToolNames() {
        return KNOWN_TOOLS;
    }

    /**
     * Builds the MCP {@code tools/list} array containing all 6 CrowdOS tool definitions.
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
                "Run a reproducible multi-algorithm CrowdOS benchmark comparison and export Markdown, CSV, or JSON results.",
                buildRunBenchmarkSchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_EVALUATE_QUALITY,
                "Evaluate crowdsourced task submissions via TRO quality optimization (truth-discovery, majority, or outlier-mean).",
                buildEvaluateQualitySchema()
        ));
        tools.add(buildToolDescriptor(
                TOOL_SCAFFOLD_PLUGIN,
                "Generate a standalone Java 8 Maven SPI algorithm plugin project with @PaperReference, SPI registration, and JUnit 5 tests.",
                buildScaffoldPluginSchema()
        ));
        return tools;
    }

    /**
     * Builds OpenAI Chat Completions {@code tools} array wrapping the exact same 6 tools.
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
     * @param toolName  one of the 6 canonical CrowdOS tool names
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
        long seed = readOptionalLong(args, "seed", 42L);
        int timeSlots = readOptionalIntValue(args, "timeSlots", 1);
        boolean enableReliability = readOptionalBoolean(args, "enableReliability", true);
        boolean enableNoise = readOptionalBoolean(args, "enableNoise", false);
        String format = readOptionalString(args, "format");
        if (format == null) {
            format = "md";
        }

        ScenarioSpec scenario;
        if (scenarioPathStr != null) {
            scenario = facade.loadScenario(Paths.get(scenarioPathStr), null);
        } else {
            String effectivePreset = (preset != null) ? preset : "CAMPUS_MCS";
            scenario = facade.generateScenario(effectivePreset, seed, null, null, null);
        }

        BenchmarkRunOutput output = facade.runBenchmark(
                algorithms, scenario, seed, timeSlots, enableReliability, enableNoise, format, null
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
                "Benchmark scenario preset (CAMPUS_MCS, MULTI_SKILL, DAG_WORKFLOW, ROBUST_STRESS, CLUSTERED_HOTSPOTS)."));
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
        props.set("preset", enumProp("string", PRESET_ENUM, "Scenario preset fallback when scenarioPath is omitted."));
        props.set("scenarioPath", prop("string", "Path to an existing scenario JSON file."));
        props.set("seed", prop("integer", "Deterministic random seed (default 42)."));
        props.set("timeSlots", prop("integer", "Number of discrete simulation time slots (default 1)."));
        props.set("enableReliability", prop("boolean", "Enable stochastic worker reliability dropout simulation."));
        props.set("enableNoise", prop("boolean", "Enable noisy/malicious sensing submission injection and TRO truth evaluation."));
        props.set("format", enumProp("string", FORMAT_ENUM, "Output report format: md, csv, or json (default md)."));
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
