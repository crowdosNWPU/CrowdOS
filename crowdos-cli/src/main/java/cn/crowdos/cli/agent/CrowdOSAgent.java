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
package cn.crowdos.cli.agent;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.cli.mcp.McpToolExecutor;
import cn.crowdos.cli.service.BenchmarkRunOutput;
import cn.crowdos.cli.service.CrowdOSFacade;
import cn.crowdos.cli.service.PluginScaffolder;
import cn.crowdos.cli.service.ScaffoldResult;
import cn.crowdos.cli.service.SweepRunOutput;
import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.simsys.dataset.DatasetImportOptions;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.simsys.dataset.DatasetSummary;
import cn.crowdos.simsys.experiment.AggregatedBenchmarkReport;
import cn.crowdos.simsys.experiment.MetricKey;
import cn.crowdos.simsys.experiment.SweepConfig;
import cn.crowdos.simsys.experiment.SweepParameter;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Interactive CrowdOS Agent supporting both OpenAI-compatible LLM tool-calling mode
 * and deterministic offline CN/EN intent-planning mode, integrated with MeCo-inspired
 * {@link TaskMemoStore} task memoization (Wang et al., AAMAS 2026).
 */
public class CrowdOSAgent {

    private static final int MAX_LLM_TOOL_ROUNDS = 6;
    private static final double MEMO_HINT_THRESHOLD = 0.45;
    private static final double MEMO_OFFLINE_RECALL_THRESHOLD = 0.50;

    private static final Pattern SEED_PATTERN = Pattern.compile("(?:seed|种子)[=:\\s]+(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEEDS_COUNT_PATTERN = Pattern.compile("(?:seeds|种子数)[=:\\s]+(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern TASKS_PATTERN = Pattern.compile("(?:tasks|任务数?)[=:\\s]+(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern WORKERS_PATTERN = Pattern.compile("(?:participants|workers|工人数?|参与者数?)[=:\\s]+(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PATH_JSON_PATTERN = Pattern.compile("([A-Za-z0-9_./\\\\:-]+\\.json)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NAME_PATTERN = Pattern.compile("(?:name|named|名为|名称)[=:\\s]+([A-Za-z][A-Za-z0-9_]*)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PKG_PATTERN = Pattern.compile("(?:package|包名?)[=:\\s]+([a-zA-Z_][a-zA-Z0-9_.]*)", Pattern.CASE_INSENSITIVE);
    private static final Pattern OUT_DIR_PATTERN = Pattern.compile("(?:out|output|dir|目录)[=:\\s]+([^\\s,;]+)", Pattern.CASE_INSENSITIVE);

    private static final String SYSTEM_PROMPT =
            "You are CrowdOS Agent, an expert assistant for Crowdsourcing and Mobile Crowdsensing (CrowdOS 2.0, NWPU). "
                    + "Use the provided CrowdOS tools to list algorithms, generate synthetic scenarios, import real-world datasets "
                    + "(GeoLife, Foursquare, Taxi traces), run assignments, run single-seed or multi-seed benchmarks, run parameter "
                    + "sensitivity sweeps, export publication-ready LaTeX/BibTeX/SVG artifacts, evaluate TRO data quality, or scaffold SPI plugins. "
                    + "Always cite accurate @PaperReference metadata and concrete benchmark metrics.";

    private final CrowdOSFacade facade;
    private final TaskMemoStore memoStore;
    private final OpenAiCompatibleClient llmClient;
    private final McpToolExecutor toolExecutor;
    private final ObjectMapper mapper = new ObjectMapper();

    public CrowdOSAgent(CrowdOSFacade facade, TaskMemoStore memoStore, OpenAiCompatibleClient llmClient) {
        if (facade == null) {
            throw new IllegalArgumentException("CrowdOSFacade must not be null");
        }
        if (memoStore == null) {
            throw new IllegalArgumentException("TaskMemoStore must not be null");
        }
        this.facade = facade;
        this.memoStore = memoStore;
        this.llmClient = llmClient;
        this.toolExecutor = new McpToolExecutor(facade);
    }

    public boolean isLlmModeEnabled() {
        return llmClient != null && llmClient.isConfigured();
    }

    public TaskMemoStore getMemoStore() {
        return memoStore;
    }

    /**
     * Handles a single prompt in either LLM tool-calling mode or offline local intent-planning mode.
     *
     * @param prompt natural-language prompt (EN or CN)
     * @return agent response text
     * @throws IOException if tool execution or LLM HTTP request fails
     */
    public String handlePrompt(String prompt) throws IOException {
        if (prompt == null || prompt.trim().isEmpty()) {
            return buildOfflineHelp();
        }
        String trimmed = prompt.trim();
        if (isLlmModeEnabled()) {
            return runLlmToolLoop(trimmed);
        }
        return runOfflinePlanner(trimmed);
    }

    /**
     * Runs an interactive REPL session until EOF or {@code exit}/{@code quit}.
     *
     * @param in  line reader
     * @param out output print stream
     * @throws IOException if reading fails
     */
    public void runInteractive(BufferedReader in, PrintStream out) throws IOException {
        out.println("CrowdOS Interactive Agent v2.0 ["
                + (isLlmModeEnabled() ? ("LLM Mode: " + llmClient.getModel()) : "Offline Intent Planner Mode")
                + "]");
        out.println("MeCo Task Memoization: " + memoStore.getMemoFile()
                + " (" + memoStore.size() + " entries loaded)");
        out.println("Type a request in English or Chinese, '/memo' to inspect memory, or 'exit'/'quit' to leave.");

        String line;
        while (true) {
            out.print("crowdos> ");
            out.flush();
            line = in.readLine();
            if (line == null) {
                break;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if ("exit".equalsIgnoreCase(trimmed)
                    || "quit".equalsIgnoreCase(trimmed)
                    || "/exit".equalsIgnoreCase(trimmed)
                    || "/quit".equalsIgnoreCase(trimmed)) {
                out.println("Bye.");
                break;
            }
            if ("/memo".equalsIgnoreCase(trimmed)) {
                out.println(formatMemoSummary());
                continue;
            }
            if ("/help".equalsIgnoreCase(trimmed)) {
                out.println(buildOfflineHelp());
                continue;
            }
            try {
                String answer = handlePrompt(trimmed);
                out.println(answer);
            } catch (Exception e) {
                out.println("Error: " + e.getMessage());
            }
        }
    }

    private String runLlmToolLoop(String prompt) throws IOException {
        Optional<TaskMemoStore.MemoMatch> recalled = memoStore.recallBest(prompt, MEMO_HINT_THRESHOLD);

        ArrayNode messages = mapper.createArrayNode();
        StringBuilder systemBuilder = new StringBuilder(SYSTEM_PROMPT);
        if (recalled.isPresent()) {
            TaskMemoEntry e = recalled.get().getEntry();
            systemBuilder.append("\n\n[MeCo Task Memoization Hint] Similar verified task recalled (similarity=")
                    .append(String.format(Locale.US, "%.2f", recalled.get().getSimilarity()))
                    .append(", hits=").append(e.getHitCount()).append("): ")
                    .append("action=").append(e.getActionType());
            if (e.getRecommendedAlgorithm() != null) {
                systemBuilder.append(", algorithm=").append(e.getRecommendedAlgorithm());
            }
            if (e.getPreset() != null) {
                systemBuilder.append(", preset=").append(e.getPreset());
            }
            systemBuilder.append(", summary=").append(e.getSummary());
        }
        messages.add(buildMessage("system", systemBuilder.toString()));
        messages.add(buildMessage("user", prompt));

        ArrayNode tools = toolExecutor.buildOpenAiToolsArray();
        List<String> executedTools = new ArrayList<>();
        String detectedPreset = detectPresetOrNull(prompt);
        String detectedAlgo = detectMentionedAlgorithm(prompt);

        String finalAnswer = null;
        for (int round = 0; round < MAX_LLM_TOOL_ROUNDS; round++) {
            OpenAiCompatibleClient.ChatResponse response = llmClient.chat(messages, tools);
            if (!response.hasToolCalls()) {
                finalAnswer = response.getContent() == null ? "" : response.getContent().trim();
                break;
            }

            // Append assistant tool-call message verbatim
            messages.add(response.getRawAssistantMessage());

            for (OpenAiCompatibleClient.ToolCall call : response.getToolCalls()) {
                executedTools.add(call.getName());
                String toolOutput;
                try {
                    JsonNode argNode = mapper.readTree(call.getArgumentsJson());
                    if (argNode != null && argNode.isObject()) {
                        if (argNode.hasNonNull("preset")) {
                            detectedPreset = argNode.get("preset").asText();
                        }
                        if (argNode.hasNonNull("algorithm")) {
                            detectedAlgo = argNode.get("algorithm").asText();
                        }
                    }
                    toolOutput = toolExecutor.execute(call.getName(), argNode);
                } catch (Exception ex) {
                    toolOutput = "{\"error\": \"" + escapeJson(ex.getMessage()) + "\"}";
                }
                ObjectNode toolMsg = mapper.createObjectNode();
                toolMsg.put("role", "tool");
                toolMsg.put("tool_call_id", call.getId());
                toolMsg.put("name", call.getName());
                toolMsg.put("content", toolOutput);
                messages.add(toolMsg);
            }
        }

        if (finalAnswer == null) {
            finalAnswer = "Reached maximum tool-calling iterations (" + MAX_LLM_TOOL_ROUNDS + ") without a final response.";
        }

        if (!recalled.isPresent() || recalled.get().getSimilarity() < 0.85) {
            Set<String> extraTags = new LinkedHashSet<>();
            extraTags.add("llm");
            for (String t : executedTools) {
                extraTags.add(t);
            }
            memoStore.record(
                    prompt,
                    "llm_tool_plan",
                    extraTags,
                    detectedPreset,
                    detectedAlgo,
                    executedTools,
                    abbreviate(finalAnswer, 240)
            );
        }
        return finalAnswer;
    }

    private String runOfflinePlanner(String prompt) throws IOException {
        Optional<TaskMemoStore.MemoMatch> recalled = memoStore.recallBest(prompt, MEMO_OFFLINE_RECALL_THRESHOLD);
        boolean shouldRecord = !recalled.isPresent() || recalled.get().getSimilarity() < 0.85;
        String memoBanner = "";
        if (recalled.isPresent()) {
            TaskMemoEntry hit = recalled.get().getEntry();
            memoBanner = String.format(
                    Locale.US,
                    "[MeCo Memo Recall | similarity=%.0f%% | hits=%d | action=%s%s]%n",
                    recalled.get().getSimilarity() * 100.0,
                    hit.getHitCount(),
                    hit.getActionType(),
                    hit.getRecommendedAlgorithm() != null ? (" | algo=" + hit.getRecommendedAlgorithm()) : ""
            );
        }

        String lower = prompt.toLowerCase(Locale.ROOT);

        // 1. Scaffold SPI plugin
        if (containsAny(lower, "scaffold", "脚手架")
                || (containsAny(lower, "plugin", "spi", "插件") && containsAny(lower, "create", "generate", "init", "创建", "生成", "新建"))) {
            return memoBanner + handleOfflineScaffold(prompt, shouldRecord);
        }

        // 2. TRO Data Quality evaluation
        if (containsAny(lower, "quality", "truth-discovery", "outlier-mean", "majority", "tro", "真值", "质量评估", "质量评测", "异常检测")) {
            return memoBanner + handleOfflineQuality(prompt, shouldRecord);
        }

        // 3. Parameter sensitivity sweep
        if (containsAny(lower, "sweep", "sensitivity", "敏感性", "参数扫描", "灵敏度", "参数变化")) {
            return memoBanner + handleOfflineSweep(prompt, shouldRecord);
        }

        // 4. Publication export (LaTeX / BibTeX / SVG) or Benchmark execution
        if (containsAny(lower, "benchmark", "对比", "基准", "评测", "compare", "跑个实验", "仿真对比",
                "latex", "booktabs", "bibtex", "参考文献", "论文引用", "论文表格", "svg", "柱状图", "折线图", "矢量图")) {
            return memoBanner + handleOfflineBenchmarkOrExport(prompt, shouldRecord);
        }

        // 5. Real-world dataset import or listing
        if (containsAny(lower, "geolife", "foursquare", "gowalla", "taxi", "dataset", "数据集", "真实数据", "导入数据")) {
            return memoBanner + handleOfflineDatasetImport(prompt, shouldRecord);
        }

        // 6. Scenario generation
        if (containsAny(lower, "generate", "合成", "生成") && containsAny(lower, "scenario", "preset", "场景", "campus", "dag", "skill", "robust", "hotspot")) {
            return memoBanner + handleOfflineGenerate(prompt, shouldRecord);
        }

        // 7. List algorithms
        if (containsAny(lower, "list", "catalog", "列出", "算法列表", "论文列表", "有哪些算法", "查看算法", "show algorithm")) {
            return memoBanner + handleOfflineList(prompt, shouldRecord);
        }

        // 8. Algorithm recommendation (explicit request or domain constraint keywords)
        if (containsAny(lower, "recommend", "suggest", "which", "推荐", "适合", "用什么算法", "选什么算法",
                "dag", "依赖", "工作流", "multi-skill", "multiskill", "多技能", "技能",
                "robust", "鲁棒", "爽约", "可靠", "auction", "拍卖", "隐私", "激励", "差分隐私",
                "spatiotemporal", "时空", "预算", "trajectory", "轨迹", "顺路", "绕路")) {
            return memoBanner + handleOfflineRecommend(prompt, shouldRecord);
        }

        return memoBanner + buildOfflineHelp();
    }

    private String handleOfflineList(String prompt, boolean shouldRecord) throws IOException {
        String lower = prompt.toLowerCase(Locale.ROOT);
        boolean papersOnly = containsAny(lower, "paper", "论文", "顶刊", "academic");
        List<AlgorithmCatalog.AlgorithmEntry> entries = facade.listAlgorithms(papersOnly);
        String table = facade.formatAlgorithms(entries, "md");
        if (shouldRecord) {
            memoStore.record(
                    prompt,
                    "list_algorithms",
                    Collections.singleton(papersOnly ? "papers" : "all"),
                    null,
                    null,
                    Collections.singletonList(McpToolExecutor.TOOL_LIST_ALGORITHMS),
                    "Listed " + entries.size() + (papersOnly ? " paper-backed" : " registered") + " CrowdOS algorithms."
            );
        }
        return "CrowdOS Algorithms (" + entries.size() + "):\n\n" + table;
    }

    private String handleOfflineRecommend(String prompt, boolean shouldRecord) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        List<AlgorithmCatalog.AlgorithmEntry> all = facade.listAlgorithms(false);

        String recommended;
        String preset;
        String rationale;

        if (containsAny(lower, "dag", "depend", "workflow", "依赖", "工作流", "任务图", "前置")) {
            recommended = "CompactDAG";
            preset = "DAG_WORKFLOW";
            rationale = "Topological layered scheduling for DAG task dependencies minimizing makespan and handoff cost.";
        } else if (containsAny(lower, "multi-skill", "multiskill", "skill", "多技能", "技能", "协作团队")) {
            recommended = "OnlineMultiSkill";
            preset = "MULTI_SKILL";
            rationale = "Marginal coverage-per-cost greedy team formation for online heterogeneous multi-skill tasks.";
        } else if (containsAny(lower, "robust", "dropout", "reliab", "冗余", "鲁棒", "爽约", "可靠", "容错")) {
            recommended = "RobustTA";
            preset = "ROBUST_STRESS";
            rationale = "Submodular redundant worker recruitment maximizing joint reliability 1 - prod(1 - r_w) >= theta_t.";
        } else if (containsAny(lower, "auction", "privacy", "truthful", "incentive", "拍卖", "隐私", "激励", "差分隐私", "真实性")) {
            recommended = "PrivacyTruthfulAuction";
            preset = "CAMPUS_MCS";
            rationale = "Differential-privacy-aware reverse auction with critical payment guaranteeing IR and truthfulness.";
        } else if (containsAny(lower, "trajectory", "opportunistic", "detour", "taskme", "轨迹", "顺路", "绕路", "主动移动")) {
            recommended = "TaskMe";
            preset = "CLUSTERED_HOTSPOTS";
            rationale = "Dual-mode FPMT (active movement) and MPMT (opportunistic trajectory detour) multi-task allocation.";
        } else if (containsAny(lower, "spatiotemporal", "correlat", "budget", "hotspot", "时空", "相关", "预算", "热点")) {
            recommended = "STCorrelatedMTA";
            preset = "CLUSTERED_HOTSPOTS";
            rationale = "Two-stage spatiotemporal correlation matrix + budget-constrained marginal utility optimization.";
        } else {
            recommended = "STCorrelatedMTA";
            preset = "CAMPUS_MCS";
            rationale = "General-purpose spatiotemporal correlation multi-task assignment balancing quality, travel distance, and budget.";
        }

        AlgorithmCatalog.AlgorithmEntry entry = findEntry(all, recommended);
        StringBuilder sb = new StringBuilder();
        sb.append("Recommended Algorithm: ").append(recommended).append('\n');
        if (entry != null && entry.hasPaperReference()) {
            sb.append("Paper: ").append(entry.getPaperTitle()).append('\n');
            sb.append("Authors: ").append(entry.getAuthors()).append('\n');
            sb.append("Venue: ").append(entry.getVenue()).append(" (").append(entry.getYear()).append(")\n");
            sb.append("Category: ").append(entry.getCategory()).append('\n');
        }
        sb.append("Rationale: ").append(rationale).append('\n');
        sb.append("Suggested Preset: ").append(preset).append('\n');
        sb.append("Quick Command: crowdos sim benchmark --algos ")
                .append(recommended).append(",T_Most --preset ").append(preset)
                .append(" --seed 42 --reliability --format md");

        if (shouldRecord) {
            memoStore.record(
                    prompt,
                    "recommend_algorithm",
                    Collections.singleton(recommended.toLowerCase(Locale.ROOT)),
                    preset,
                    recommended,
                    Collections.singletonList(McpToolExecutor.TOOL_LIST_ALGORITHMS),
                    "Recommended " + recommended + " with preset " + preset + ": " + rationale
            );
        }
        return sb.toString();
    }

    private String handleOfflineGenerate(String prompt, boolean shouldRecord) throws IOException {
        String preset = detectPresetOrDefault(prompt, "CAMPUS_MCS");
        long seed = extractLong(SEED_PATTERN, prompt, 42L);
        Integer tasks = extractOptionalInt(TASKS_PATTERN, prompt);
        Integer participants = extractOptionalInt(WORKERS_PATTERN, prompt);
        String jsonPath = extractFirstGroup(PATH_JSON_PATTERN, prompt);
        Path outPath = jsonPath == null ? null : Paths.get(jsonPath);

        ScenarioSpec spec = facade.generateScenario(preset, seed, tasks, participants, outPath);
        String summary = "Generated scenario '" + spec.getName() + "' (preset=" + preset
                + ", seed=" + spec.getSeed()
                + ", tasks=" + spec.getTasks().size()
                + ", participants=" + spec.getParticipants().size()
                + (outPath != null ? (", saved to " + outPath.toAbsolutePath().normalize()) : "") + ").";

        if (shouldRecord) {
            memoStore.record(
                    prompt,
                    "generate_scenario",
                    Collections.singleton("scenario"),
                    preset,
                    null,
                    Collections.singletonList(McpToolExecutor.TOOL_GENERATE_SCENARIO),
                    summary
            );
        }
        return summary;
    }

    private String handleOfflineBenchmarkOrExport(String prompt, boolean shouldRecord) throws IOException {
        String lower = prompt.toLowerCase(Locale.ROOT);
        List<String> mentionedAlgos = detectAllMentionedAlgorithms(prompt);

        // Standalone BibTeX request without explicit benchmark/comparison
        if (containsAny(lower, "bibtex", "参考文献", "论文引用")
                && !containsAny(lower, "benchmark", "对比", "基准", "评测", "compare", "latex", "svg")) {
            String bibtex = facade.toBibTex(mentionedAlgos.isEmpty() ? null : mentionedAlgos);
            if (shouldRecord) {
                memoStore.record(
                        prompt,
                        "export_bibtex",
                        Collections.singleton("bibtex"),
                        null,
                        mentionedAlgos.isEmpty() ? null : mentionedAlgos.get(0),
                        Collections.singletonList(McpToolExecutor.TOOL_RUN_BENCHMARK),
                        "Exported verified BibTeX citations for CrowdOS paper algorithms."
                );
            }
            return bibtex;
        }

        String datasetId = detectDatasetOrNull(prompt);
        String preset = detectPresetOrDefault(prompt, "CAMPUS_MCS");
        long seed = extractLong(SEED_PATTERN, prompt, 42L);
        Integer seedsCount = extractOptionalInt(SEEDS_COUNT_PATTERN, prompt);
        String format = detectPublicationFormat(prompt, "md");
        MetricKey metric = detectMetricKey(prompt, MetricKey.COMPLETION_RATE);

        if (mentionedAlgos.isEmpty()) {
            if ("ROBUST_STRESS".equals(preset)) {
                mentionedAlgos = Arrays.asList("RobustTA", "T_Most", "STCorrelatedMTA");
            } else if ("DAG_WORKFLOW".equals(preset)) {
                mentionedAlgos = Arrays.asList("CompactDAG", "T_Most", "STCorrelatedMTA");
            } else if ("MULTI_SKILL".equals(preset)) {
                mentionedAlgos = Arrays.asList("OnlineMultiSkill", "T_Most", "STCorrelatedMTA");
            } else {
                mentionedAlgos = Arrays.asList("STCorrelatedMTA", "RobustTA", "TaskMe", "T_Most");
            }
        }
        boolean noise = containsAny(lower, "noise", "tro", "malicious", "噪声", "恶意", "真值");

        int effectiveSeeds = seedsCount != null ? Math.max(1, seedsCount.intValue())
                : (("latex".equals(format) || "svg".equals(format)) ? 2 : 1);

        String formatted;
        if (effectiveSeeds > 1) {
            AggregatedBenchmarkReport report;
            if (datasetId != null) {
                ScenarioSpec scenario = facade.importDataset(null, null, datasetId, null, null);
                report = facade.runMultiSeedBenchmark(
                        mentionedAlgos, scenario, seed, effectiveSeeds, 1, true, noise
                );
            } else {
                report = facade.runMultiSeedPresetBenchmark(
                        mentionedAlgos, preset, seed, effectiveSeeds, 1, true, noise
                );
            }
            formatted = facade.formatAggregatedBenchmark(report, format, metric);
        } else {
            ScenarioSpec scenario = datasetId != null
                    ? facade.importDataset(null, null, datasetId, null, null)
                    : facade.generateScenario(preset, seed, null, null, null);
            BenchmarkRunOutput output = facade.runBenchmark(
                    mentionedAlgos, scenario, seed, 1, true, noise, format, metric, null
            );
            formatted = output.getFormattedContent();
        }

        if (shouldRecord) {
            Set<String> tags = new LinkedHashSet<>(Arrays.asList("benchmark", format));
            tags.add(datasetId != null ? datasetId : preset.toLowerCase(Locale.ROOT));
            memoStore.record(
                    prompt,
                    "run_benchmark",
                    tags,
                    datasetId != null ? datasetId : preset,
                    mentionedAlgos.get(0),
                    Arrays.asList(McpToolExecutor.TOOL_GENERATE_SCENARIO, McpToolExecutor.TOOL_RUN_BENCHMARK),
                    "Benchmarked " + mentionedAlgos + " on " + (datasetId != null ? datasetId : preset)
                            + " (seed=" + seed + ", seeds=" + effectiveSeeds + ", format=" + format + ")."
            );
        }
        return formatted;
    }

    private String handleOfflineDatasetImport(String prompt, boolean shouldRecord) throws IOException {
        String lower = prompt.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "list", "列出", "有哪些", "查看", "show")) {
            List<DatasetSummary> samples = facade.listBuiltInDatasets();
            String md = facade.formatDatasets(samples, "md");
            if (shouldRecord) {
                memoStore.record(
                        prompt,
                        "list_datasets",
                        Collections.singleton("dataset"),
                        null,
                        null,
                        Collections.singletonList(McpToolExecutor.TOOL_IMPORT_DATASET),
                        "Listed " + samples.size() + " built-in real-world sample datasets."
                );
            }
            return "Built-in CrowdOS Real-World Sample Datasets (" + samples.size() + "):\n\n" + md;
        }

        if (containsAny(lower, "taxi", "出租车", "didi", "rome")) {
            String guide = "Taxi GPS traces require a local CSV file (no bundled taxi sample):\n"
                    + "  crowdos sim import --format taxi --input <taxi_trace.csv> --tasks 12 --participants 20 --slots 3 --out taxi_scenario.json\n"
                    + "Built-in samples ready immediately: geolife_sample, foursquare_sample.";
            if (shouldRecord) {
                memoStore.record(
                        prompt,
                        "import_dataset",
                        Collections.singleton("taxi"),
                        null,
                        null,
                        Collections.singletonList(McpToolExecutor.TOOL_IMPORT_DATASET),
                        "Provided TAXI dataset import CLI command."
                );
            }
            return guide;
        }

        String sampleId = containsAny(lower, "foursquare", "gowalla", "签到", "poi")
                ? DatasetRegistry.FOURSQUARE_SAMPLE_ID
                : DatasetRegistry.GEOLIFE_SAMPLE_ID;
        long seed = extractLong(SEED_PATTERN, prompt, 42L);
        Integer tasks = extractOptionalInt(TASKS_PATTERN, prompt);
        Integer participants = extractOptionalInt(WORKERS_PATTERN, prompt);
        String jsonPath = extractFirstGroup(PATH_JSON_PATTERN, prompt);
        Path outPath = jsonPath == null ? null : Paths.get(jsonPath);

        DatasetImportOptions.Builder optBuilder = DatasetImportOptions.builder().seed(seed);
        if (tasks != null) {
            optBuilder.maxTasks(tasks.intValue());
        }
        if (participants != null) {
            optBuilder.maxParticipants(participants.intValue());
        }
        ScenarioSpec spec = facade.importDataset(null, null, sampleId, null, optBuilder.build(), outPath);
        String summary = "Imported real-world dataset sample '" + sampleId + "' as scenario '" + spec.getName()
                + "' (participants=" + spec.getParticipants().size()
                + ", tasks=" + spec.getTasks().size()
                + ", slots=" + spec.getTimeSlots()
                + ", seed=" + spec.getSeed()
                + (outPath != null ? (", saved to " + outPath.toAbsolutePath().normalize()) : "")
                + ").\nMetadata: " + spec.getMetadata()
                + "\nQuick Command: crowdos sim benchmark --algos RobustTA,STCorrelatedMTA,T_Most --dataset "
                + sampleId + " --seeds 3 --reliability --format latex";

        if (shouldRecord) {
            memoStore.record(
                    prompt,
                    "import_dataset",
                    new LinkedHashSet<>(Arrays.asList("dataset", sampleId)),
                    sampleId,
                    null,
                    Collections.singletonList(McpToolExecutor.TOOL_IMPORT_DATASET),
                    "Imported built-in dataset " + sampleId + " (" + spec.getParticipants().size()
                            + " participants, " + spec.getTasks().size() + " tasks)."
            );
        }
        return summary;
    }

    private String handleOfflineSweep(String prompt, boolean shouldRecord) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        SweepParameter parameter = detectSweepParameter(lower);
        List<Double> values = defaultSweepValues(parameter);
        MetricKey metric = detectMetricKey(prompt,
                parameter == SweepParameter.MALICIOUS_RATIO ? MetricKey.TRUTH_MAE : MetricKey.COMPLETION_RATE);
        String format = detectPublicationFormat(prompt, "md");
        long seed = extractLong(SEED_PATTERN, prompt, 42L);
        Integer seedsCount = extractOptionalInt(SEEDS_COUNT_PATTERN, prompt);
        int seedsPerPoint = seedsCount != null ? Math.max(1, seedsCount.intValue()) : 2;
        String datasetId = detectDatasetOrNull(prompt);
        String preset = detectPresetOrDefault(prompt,
                parameter == SweepParameter.RELIABILITY_FLOOR ? "ROBUST_STRESS" : "CAMPUS_MCS");
        List<String> algos = detectAllMentionedAlgorithms(prompt);
        if (algos.isEmpty()) {
            algos = Arrays.asList("RobustTA", "T_Most");
        }

        SweepConfig.Builder builder = SweepConfig.builder()
                .parameter(parameter)
                .values(values)
                .algorithms(algos)
                .baseSeed(seed)
                .seedsPerPoint(seedsPerPoint)
                .timeSlots(1)
                .enableReliability(true)
                .enableNoise(parameter == SweepParameter.MALICIOUS_RATIO
                        || containsAny(lower, "noise", "malicious", "噪声", "恶意"));
        if (datasetId != null) {
            builder.baseDataset(datasetId);
        } else {
            builder.basePreset(preset);
        }

        SweepRunOutput output = facade.runParameterSweep(builder.build(), metric, format);
        if (shouldRecord) {
            memoStore.record(
                    prompt,
                    "run_sweep",
                    new LinkedHashSet<>(Arrays.asList("sweep", parameter.name().toLowerCase(Locale.ROOT), format)),
                    datasetId != null ? datasetId : preset,
                    algos.get(0),
                    Collections.singletonList(McpToolExecutor.TOOL_RUN_SWEEP),
                    "Ran " + parameter.name() + " sweep (" + values + ") for " + algos + " in " + format + " format."
            );
        }
        return output.getFormattedText();
    }

    private String handleOfflineQuality(String prompt, boolean shouldRecord) throws IOException {
        String lower = prompt.toLowerCase(Locale.ROOT);
        String method = "truth-discovery";
        if (containsAny(lower, "majority", "投票")) {
            method = "majority";
        } else if (containsAny(lower, "outlier", "离群", "均值")) {
            method = "outlier-mean";
        }
        String jsonPath = extractFirstGroup(PATH_JSON_PATTERN, prompt);
        if (jsonPath != null) {
            QualityReport report = facade.evaluateQuality(null, method, Paths.get(jsonPath), null);
            String json = facade.getObjectMapper().writeValueAsString(report);
            if (shouldRecord) {
                memoStore.record(
                        prompt,
                        "evaluate_quality",
                        Collections.singleton(method),
                        null,
                        method,
                        Collections.singletonList(McpToolExecutor.TOOL_EVALUATE_QUALITY),
                        "Evaluated TRO quality for task " + report.getTaskId() + " with " + method
                );
            }
            return json;
        }
        String hint = "TRO Quality Evaluators available: truth-discovery (CRH iterative weighted), "
                + "majority (categorical voting), outlier-mean (MAD/IQR filtered mean).\n"
                + "Run: crowdos data quality --input <submissions.json> --method " + method + " --format json";
        if (shouldRecord) {
            memoStore.record(
                    prompt,
                    "evaluate_quality",
                    Collections.singleton(method),
                    null,
                    method,
                    Collections.singletonList(McpToolExecutor.TOOL_EVALUATE_QUALITY),
                    "Provided TRO quality evaluation guidance for method " + method
            );
        }
        return hint;
    }

    private String handleOfflineScaffold(String prompt, boolean shouldRecord) throws IOException {
        String name = extractFirstGroup(NAME_PATTERN, prompt);
        if (name == null) {
            name = "CustomAlgo";
        }
        String pkg = extractFirstGroup(PKG_PATTERN, prompt);
        if (pkg == null) {
            pkg = PluginScaffolder.DEFAULT_PACKAGE;
        }
        String outDir = extractFirstGroup(OUT_DIR_PATTERN, prompt);
        if (outDir != null) {
            ScaffoldResult result = facade.scaffoldPlugin(name, pkg, Paths.get(outDir));
            String summary = "Scaffolded CrowdOS SPI plugin '" + result.getAlgorithmName()
                    + "' (" + result.getPackageName() + ") at " + result.getOutputDir()
                    + " (" + result.getGeneratedFiles().size() + " files).";
            if (shouldRecord) {
                memoStore.record(
                        prompt,
                        "scaffold_plugin",
                        Collections.singleton("plugin"),
                        null,
                        result.getAlgorithmName(),
                        Collections.singletonList(McpToolExecutor.TOOL_SCAFFOLD_PLUGIN),
                        summary
                );
            }
            return summary;
        }
        String guide = "To generate a standalone Java 17 SPI algorithm plugin:\n"
                + "  crowdos plugin scaffold --name " + name + " --package " + pkg + " --out ./my-crowdos-plugin";
        if (shouldRecord) {
            memoStore.record(
                    prompt,
                    "scaffold_plugin",
                    Collections.singleton("plugin"),
                    null,
                    name,
                    Collections.singletonList(McpToolExecutor.TOOL_SCAFFOLD_PLUGIN),
                    "Provided SPI plugin scaffolding command for " + name
            );
        }
        return guide;
    }

    private String formatMemoSummary() {
        List<TaskMemoEntry> all = memoStore.listAll();
        if (all.isEmpty()) {
            return "MeCo TaskMemoStore is currently empty (" + memoStore.getMemoFile() + ").";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("MeCo TaskMemoStore (").append(all.size()).append(" entries):\n");
        for (int i = 0; i < all.size(); i++) {
            TaskMemoEntry e = all.get(i);
            sb.append(i + 1).append(". [").append(e.getActionType())
                    .append(" | hits=").append(e.getHitCount())
                    .append(e.getRecommendedAlgorithm() != null ? (" | algo=" + e.getRecommendedAlgorithm()) : "")
                    .append(e.getPreset() != null ? (" | preset=" + e.getPreset()) : "")
                    .append("] ").append(abbreviate(e.getIntent(), 80)).append('\n');
        }
        return sb.toString();
    }

    private String buildOfflineHelp() {
        return "CrowdOS Agent (Offline Local Intent Planner) can help with:\n"
                + "  - List algorithms/papers: \"list paper algorithms\" / \"列出论文算法\"\n"
                + "  - Recommend algorithm: \"推荐适合工人容易爽约场景的鲁棒算法\" / \"recommend algorithm for DAG workflow\"\n"
                + "  - Generate scenario: \"generate ROBUST_STRESS scenario seed=42\"\n"
                + "  - Import real dataset: \"import geolife sample dataset\" / \"列出内置数据集\"\n"
                + "  - Run benchmark & LaTeX/BibTeX/SVG export: \"benchmark RobustTA and T_Most on ROBUST_STRESS format latex\"\n"
                + "  - Run parameter sweep: \"sweep reliability floor for RobustTA and T_Most format latex\"\n"
                + "  - Evaluate TRO quality: \"evaluate quality submissions.json using truth-discovery\"\n"
                + "  - Scaffold SPI plugin: \"scaffold plugin name=MyAlgo out=./my-plugin\"\n"
                + "Tip: Set CROWDOS_LLM_API_KEY (and optional CROWDOS_LLM_BASE_URL, CROWDOS_LLM_MODEL) to enable LLM tool-calling mode.";
    }

    private static String detectDatasetOrNull(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "geolife_sample", "geolife")) {
            return DatasetRegistry.GEOLIFE_SAMPLE_ID;
        }
        if (containsAny(lower, "foursquare_sample", "foursquare", "gowalla")) {
            return DatasetRegistry.FOURSQUARE_SAMPLE_ID;
        }
        return null;
    }

    private static String detectPublicationFormat(String prompt, String defaultFormat) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "bibtex", "参考文献", "论文引用")) {
            return "bibtex";
        }
        if (containsAny(lower, "latex", "booktabs", "论文表格")) {
            return "latex";
        }
        if (containsAny(lower, "svg", "柱状图", "折线图", "矢量图")) {
            return "svg";
        }
        if (lower.contains("csv")) {
            return "csv";
        }
        if (lower.contains("json")) {
            return "json";
        }
        return defaultFormat;
    }

    private static MetricKey detectMetricKey(String prompt, MetricKey defaultMetric) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "truthmae", "truth_mae", "mae", "真值误差")) {
            return MetricKey.TRUTH_MAE;
        }
        if (containsAny(lower, "gini", "基尼")) {
            return MetricKey.WORKLOAD_GINI;
        }
        if (containsAny(lower, "cost", "成本", "开销")) {
            return MetricKey.TOTAL_COST;
        }
        if (containsAny(lower, "avgdistance", "avg_travel", "平均距离")) {
            return MetricKey.AVG_TRAVEL_DISTANCE;
        }
        if (containsAny(lower, "distance", "距离")) {
            return MetricKey.TOTAL_TRAVEL_DISTANCE;
        }
        if (containsAny(lower, "runtime", "latency", "耗时")) {
            return MetricKey.RUNTIME_MILLIS;
        }
        if (containsAny(lower, "assignment", "分配率")) {
            return MetricKey.ASSIGNMENT_RATE;
        }
        if (containsAny(lower, "completion", "完成率")) {
            return MetricKey.COMPLETION_RATE;
        }
        return defaultMetric;
    }

    private static SweepParameter detectSweepParameter(String lower) {
        if (containsAny(lower, "malicious", "恶意")) {
            return SweepParameter.MALICIOUS_RATIO;
        }
        if (containsAny(lower, "reliability", "可靠", "爽约")) {
            return SweepParameter.RELIABILITY_FLOOR;
        }
        if (containsAny(lower, "budget", "预算")) {
            return SweepParameter.BUDGET_SCALE;
        }
        if (containsAny(lower, "slot", "时间片")) {
            return SweepParameter.TIME_SLOTS;
        }
        if (containsAny(lower, "task_count", "tasks", "任务数")) {
            return SweepParameter.TASK_COUNT;
        }
        return SweepParameter.PARTICIPANT_COUNT;
    }

    private static List<Double> defaultSweepValues(SweepParameter parameter) {
        switch (parameter) {
            case TASK_COUNT:
                return Arrays.asList(Double.valueOf(8.0), Double.valueOf(14.0));
            case MALICIOUS_RATIO:
                return Arrays.asList(Double.valueOf(0.0), Double.valueOf(0.3));
            case RELIABILITY_FLOOR:
                return Arrays.asList(Double.valueOf(0.4), Double.valueOf(0.8));
            case BUDGET_SCALE:
                return Arrays.asList(Double.valueOf(0.8), Double.valueOf(1.4));
            case TIME_SLOTS:
                return Arrays.asList(Double.valueOf(1.0), Double.valueOf(3.0));
            case PARTICIPANT_COUNT:
            default:
                return Arrays.asList(Double.valueOf(10.0), Double.valueOf(20.0));
        }
    }

    private AlgorithmCatalog.AlgorithmEntry findEntry(List<AlgorithmCatalog.AlgorithmEntry> entries, String name) {
        for (AlgorithmCatalog.AlgorithmEntry e : entries) {
            if (e.getName().equalsIgnoreCase(name)) {
                return e;
            }
        }
        return null;
    }

    private List<String> detectAllMentionedAlgorithms(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        List<String> matched = new ArrayList<>();
        for (AlgorithmCatalog.AlgorithmEntry e : facade.listAlgorithms(false)) {
            if (lower.contains(e.getName().toLowerCase(Locale.ROOT))) {
                matched.add(e.getName());
            }
        }
        return matched;
    }

    private String detectMentionedAlgorithm(String prompt) {
        List<String> found = detectAllMentionedAlgorithms(prompt);
        return found.isEmpty() ? null : found.get(0);
    }

    private static String detectPresetOrNull(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "robust_stress", "robust-stress", "robust", "鲁棒", "爽约")) {
            return "ROBUST_STRESS";
        }
        if (containsAny(lower, "dag_workflow", "dag-workflow", "dag", "依赖", "工作流")) {
            return "DAG_WORKFLOW";
        }
        if (containsAny(lower, "multi_skill", "multi-skill", "multiskill", "多技能", "技能")) {
            return "MULTI_SKILL";
        }
        if (containsAny(lower, "clustered_hotspots", "clustered-hotspots", "hotspot", "cluster", "热点")) {
            return "CLUSTERED_HOTSPOTS";
        }
        if (containsAny(lower, "campus_mcs", "campus-mcs", "campus", "校园")) {
            return "CAMPUS_MCS";
        }
        return null;
    }

    private static String detectPresetOrDefault(String prompt, String defaultPreset) {
        String detected = detectPresetOrNull(prompt);
        return detected == null ? defaultPreset : detected;
    }

    private ObjectNode buildMessage(String role, String content) {
        ObjectNode node = mapper.createObjectNode();
        node.put("role", role);
        node.put("content", content);
        return node;
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) {
                return true;
            }
        }
        return false;
    }

    private static long extractLong(Pattern pattern, String text, long defaultValue) {
        String g = extractFirstGroup(pattern, text);
        if (g == null) {
            return defaultValue;
        }
        try {
            return Long.parseLong(g);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static Integer extractOptionalInt(Pattern pattern, String text) {
        String g = extractFirstGroup(pattern, text);
        if (g == null) {
            return null;
        }
        try {
            return Integer.valueOf(Integer.parseInt(g));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String extractFirstGroup(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        return m.find() ? m.group(1) : null;
    }

    private static String abbreviate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        String singleLine = text.replace('\r', ' ').replace('\n', ' ').trim();
        if (singleLine.length() <= maxLen) {
            return singleLine;
        }
        return singleLine.substring(0, maxLen - 3) + "...";
    }

    private static String escapeJson(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ");
    }
}
