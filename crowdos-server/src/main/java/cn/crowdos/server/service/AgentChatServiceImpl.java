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
package cn.crowdos.server.service;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.server.model.AgentChatRequest;
import cn.crowdos.server.model.AgentChatResponse;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.HybridPresetRequest;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.simsys.engine.SimulationResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Self-contained Java 8 {@link AgentChatService} implementation with persistent MeCo-style
 * {@link ServerTaskMemoStore}, optional OpenAI-compatible LLM integration via
 * {@link HttpURLConnection} ({@code CROWDOS_LLM_API_KEY}), and deterministic CN/EN offline
 * intent planning + live tool orchestration over {@link LiveCrowdService} and {@link HybridCrowdService}.
 */
@Service
public class AgentChatServiceImpl implements AgentChatService {

    public static final String ENV_API_KEY = "CROWDOS_LLM_API_KEY";
    public static final String ENV_BASE_URL = "CROWDOS_LLM_BASE_URL";
    public static final String ENV_MODEL = "CROWDOS_LLM_MODEL";
    public static final String DEFAULT_LLM_BASE_URL = "https://api.openai.com/v1";
    public static final String DEFAULT_LLM_MODEL = "gpt-4o-mini";

    private static final double MEMO_RECALL_THRESHOLD = 0.50;
    private static final int LLM_CONNECT_TIMEOUT_MS = 10_000;
    private static final int LLM_READ_TIMEOUT_MS = 30_000;
    private static final Pattern SEED_PATTERN = Pattern.compile("(?:seed|种子)[=:\\s]+(\\d+)", Pattern.CASE_INSENSITIVE);

    private static final Logger LOGGER = LoggerFactory.getLogger(AgentChatServiceImpl.class);

    private final LiveCrowdService liveCrowdService;
    private final HybridCrowdService hybridCrowdService;
    private final AlgorithmCatalog algorithmCatalog;
    private final ServerTaskMemoStore memoStore;
    private final String llmApiKey;
    private final String llmBaseUrl;
    private final String llmModel;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public AgentChatServiceImpl(
            LiveCrowdService liveCrowdService,
            HybridCrowdService hybridCrowdService,
            AlgorithmCatalog algorithmCatalog,
            @Value("${crowdos.server.memo-file:./crowdos-runtime-data/agent-memo.json}") String memoFilePath) {
        this(
                liveCrowdService,
                hybridCrowdService,
                algorithmCatalog,
                Paths.get(memoFilePath),
                System.getenv(ENV_API_KEY),
                System.getenv(ENV_BASE_URL),
                System.getenv(ENV_MODEL)
        );
    }

    public AgentChatServiceImpl(
            LiveCrowdService liveCrowdService,
            HybridCrowdService hybridCrowdService,
            AlgorithmCatalog algorithmCatalog,
            Path memoFile,
            String llmApiKey,
            String llmBaseUrl,
            String llmModel) {
        if (liveCrowdService == null) {
            throw new IllegalArgumentException("LiveCrowdService must not be null");
        }
        if (hybridCrowdService == null) {
            throw new IllegalArgumentException("HybridCrowdService must not be null");
        }
        if (algorithmCatalog == null) {
            throw new IllegalArgumentException("AlgorithmCatalog must not be null");
        }
        if (memoFile == null) {
            throw new IllegalArgumentException("memoFile must not be null");
        }
        this.liveCrowdService = liveCrowdService;
        this.hybridCrowdService = hybridCrowdService;
        this.algorithmCatalog = algorithmCatalog;
        this.memoStore = new ServerTaskMemoStore(memoFile);
        this.llmApiKey = llmApiKey == null ? "" : llmApiKey.trim();
        this.llmBaseUrl = (llmBaseUrl == null || llmBaseUrl.trim().isEmpty())
                ? DEFAULT_LLM_BASE_URL
                : llmBaseUrl.trim();
        this.llmModel = (llmModel == null || llmModel.trim().isEmpty())
                ? DEFAULT_LLM_MODEL
                : llmModel.trim();
    }

    public ServerTaskMemoStore getMemoStore() {
        return memoStore;
    }

    public boolean isLlmConfigured() {
        return !llmApiKey.isEmpty();
    }

    @Override
    public AgentChatResponse chat(AgentChatRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("AgentChatRequest must not be null");
        }

        if (Boolean.TRUE.equals(request.getResetMemo())) {
            memoStore.clear();
        }

        String prompt = request.getPrompt() == null ? "" : request.getPrompt().trim();
        if (prompt.isEmpty()) {
            AgentChatResponse help = new AgentChatResponse();
            help.setReply(buildOfflineHelp());
            help.setToolUsed("help");
            help.setRecommendedAlgorithm(liveCrowdService.getActiveAlgorithm().getActiveAlgorithm());
            return help;
        }

        Optional<ServerTaskMemoStore.MemoMatch> recalled = memoStore.recallBest(prompt, MEMO_RECALL_THRESHOLD);
        boolean memoHit = recalled.isPresent();
        int memoHits = memoHit ? recalled.get().getEntry().getHitCount() : 0;

        AgentChatResponse response = executeOfflineIntent(prompt, recalled.orElse(null));
        response.setMemoHit(memoHit);
        response.setMemoHits(memoHits);

        if (isLlmConfigured()) {
            try {
                String llmReply = callOpenAiCompatibleLlm(prompt, response, recalled.orElse(null));
                if (llmReply != null && !llmReply.trim().isEmpty()) {
                    response.setReply(llmReply.trim());
                }
            } catch (IOException | RuntimeException ex) {
                LOGGER.warn("LLM endpoint unavailable ({}); falling back to deterministic offline planner", ex.getMessage());
            }
        }

        if (memoHit) {
            ServerTaskMemoStore.MemoEntry entry = recalled.get().getEntry();
            String banner = String.format(
                    Locale.US,
                    "[MeCo Memo Hit | similarity=%.0f%% | hits=%d | action=%s]%n",
                    recalled.get().getSimilarity() * 100.0,
                    memoHits,
                    entry.getActionType()
            );
            response.setReply(banner + response.getReply());
        } else {
            memoStore.record(
                    prompt,
                    response.getToolUsed(),
                    response.getRecommendedAlgorithm(),
                    detectPresetOrNull(prompt),
                    response.getToolUsed(),
                    abbreviate(response.getReply(), 240)
            );
        }

        return response;
    }

    private AgentChatResponse executeOfflineIntent(String prompt, ServerTaskMemoStore.MemoMatch recalled) {
        String lower = prompt.toLowerCase(Locale.ROOT);

        // 1. Load scenario preset into live server
        if (containsAny(lower, "load preset", "加载预设", "加载场景", "载入预设", "载入场景")
                || (containsAny(lower, "preset", "预设", "场景")
                && containsAny(lower, "load", "加载", "初始化", "导入"))) {
            return handleLoadPreset(prompt);
        }

        // 2. Trigger live task dispatch
        if (containsAny(lower, "dispatch", "派单", "一键派单", "分配任务", "调度任务", "开始调度")) {
            return handleDispatch(prompt);
        }

        // 3. Run multi-algorithm benchmark
        if (containsAny(lower, "benchmark", "对比", "基准", "评测", "compare", "跑个实验", "仿真对比")) {
            return handleBenchmark(prompt);
        }

        // 4. Summarize live system snapshot / status / health
        if (containsAny(lower, "snapshot", "status", "summary", "health", "总结", "当前状态", "系统状态", "概况", "健康")) {
            return handleSystemSnapshot();
        }

        // 5. List registered algorithms / paper references
        if (containsAny(lower, "list", "catalog", "列出", "算法列表", "论文列表", "有哪些算法", "查看算法")) {
            return handleListAlgorithms(lower);
        }

        // 6. Recommend algorithm with @PaperReference or honest SPI extension details
        if (containsAny(lower, "recommend", "suggest", "which", "推荐", "适合", "用什么算法", "选什么算法",
                "dag", "依赖", "工作流", "multi-skill", "multiskill", "多技能", "技能",
                "robust", "鲁棒", "爽约", "可靠", "冗余", "auction", "拍卖", "隐私", "激励", "差分隐私",
                "spatiotemporal", "时空", "预算", "热点", "trajectory", "轨迹", "顺路", "绕路", "taskme",
                "hetero", "uav", "drone", "vehicle", "battery", "energy", "异构", "无人机", "车载", "人机物", "电量", "能耗", "航程",
                "stackelberg", "posted price", "posted-price", "博弈", "标价", "动态预算")) {
            return handleRecommendAlgorithm(prompt, recalled);
        }

        // 7. If memo recalled a known recommendation, reuse its algorithm cleanly
        if (recalled != null && recalled.getEntry().getRecommendedAlgorithm() != null) {
            return handleRecommendAlgorithm(recalled.getEntry().getRecommendedAlgorithm(), recalled);
        }

        AgentChatResponse help = new AgentChatResponse();
        help.setReply(buildOfflineHelp());
        help.setToolUsed("help");
        help.setRecommendedAlgorithm(liveCrowdService.getActiveAlgorithm().getActiveAlgorithm());
        return help;
    }

    private AgentChatResponse handleLoadPreset(String prompt) {
        String preset = detectPresetOrDefault(prompt, "CAMPUS_MCS");
        long seed = extractSeed(prompt, 42L);

        HybridPresetRequest req = new HybridPresetRequest();
        req.setPreset(preset);
        req.setSeed(Long.valueOf(seed));
        req.setClearExisting(Boolean.TRUE);
        SystemSnapshotResponse snapshot = hybridCrowdService.loadPreset(req);

        String recommended = recommendForPreset(preset);
        AgentChatResponse response = new AgentChatResponse();
        response.setToolUsed("load_preset");
        response.setRecommendedAlgorithm(recommended);
        response.setActionResult(snapshot.getHealth());
        response.setReply(String.format(
                Locale.US,
                "Loaded preset %s (seed=%d): %d tasks, %d virtual workers. Recommended algorithm: %s.",
                preset,
                seed,
                snapshot.getHealth().getTotalTasks(),
                snapshot.getHealth().getVirtualParticipants(),
                recommended
        ));
        return response;
    }

    private AgentChatResponse handleDispatch(String prompt) {
        String mentionedAlgo = detectFirstMentionedAlgorithm(prompt);
        DispatchRequest req = new DispatchRequest();
        if (mentionedAlgo != null) {
            req.setAlgorithm(mentionedAlgo);
        }
        DispatchResponse dispatch = liveCrowdService.dispatch(req);

        AgentChatResponse response = new AgentChatResponse();
        response.setToolUsed("dispatch_tasks");
        response.setRecommendedAlgorithm(dispatch.getAlgorithm());
        response.setActionResult(dispatch);
        response.setReply(String.format(
                Locale.US,
                "Dispatched %d task(s) to %d worker(s) using %s (totalDistance=%.2f, totalCost=%.2f, edges=%d).",
                dispatch.getDispatchedTaskCount(),
                dispatch.getTotalAssignedWorkers(),
                dispatch.getAlgorithm(),
                dispatch.getTotalTravelDistance(),
                dispatch.getTotalEstimatedCost(),
                dispatch.getEdges().size()
        ));
        return response;
    }

    private AgentChatResponse handleBenchmark(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        boolean useCanvas = containsAny(lower, "canvas", "画布", "当前场景", "live");
        String preset = detectPresetOrDefault(prompt, "CAMPUS_MCS");
        long seed = extractSeed(prompt, 42L);
        List<String> algos = detectAllMentionedAlgorithms(prompt);
        if (algos.isEmpty()) {
            if ("ROBUST_STRESS".equals(preset)) {
                algos = Arrays.asList("RobustTA", "STCorrelatedMTA", "T_Most");
            } else if ("DAG_WORKFLOW".equals(preset)) {
                algos = Arrays.asList("CompactDAG", "STCorrelatedMTA", "T_Most");
            } else if ("MULTI_SKILL".equals(preset)) {
                algos = Arrays.asList("OnlineMultiSkill", "STCorrelatedMTA", "T_Most");
            } else if ("HETERO_COLLAB".equals(preset)) {
                algos = Arrays.asList("HeteroCollab", "STCorrelatedMTA", "T_Most");
            } else {
                algos = Arrays.asList("STCorrelatedMTA", "RobustTA", "TaskMe", "T_Most");
            }
        }

        BenchmarkRunRequest req = new BenchmarkRunRequest();
        req.setAlgorithms(algos);
        req.setPreset(preset);
        req.setUseCurrentCanvas(Boolean.valueOf(useCanvas));
        req.setSeed(Long.valueOf(seed));
        req.setTimeSlots(Integer.valueOf(1));
        req.setEnableReliability(Boolean.TRUE);
        req.setEnableNoise(Boolean.valueOf(containsAny(lower, "noise", "tro", "malicious", "噪声", "恶意")));

        BenchmarkRunResponse bench = liveCrowdService.runBenchmark(req);
        String winner = selectTopAlgorithm(bench.getResults(), algos.get(0));

        AgentChatResponse response = new AgentChatResponse();
        response.setToolUsed("run_benchmark");
        response.setRecommendedAlgorithm(winner);
        response.setActionResult(bench);
        response.setReply("Benchmark complete on " + bench.getScenarioName()
                + " (seed=" + bench.getSeed() + "). Top performer: " + winner + ".\n\n"
                + bench.getMarkdown());
        return response;
    }

    private AgentChatResponse handleSystemSnapshot() {
        SystemSnapshotResponse snapshot = liveCrowdService.getSnapshot();
        SystemHealthResponse h = snapshot.getHealth();

        StringBuilder sb = new StringBuilder();
        sb.append("CrowdOS Live System Summary:\n");
        sb.append("- Status: ").append(h.getStatus())
                .append(" | Active Algorithm: ").append(h.getActiveAlgorithm())
                .append(" (").append(h.getRegisteredAlgorithmCount()).append(" registered)\n");
        sb.append("- Tasks: ").append(h.getTotalTasks())
                .append(" total (").append(h.getActiveTasks()).append(" active, ")
                .append(h.getCompletedTasks()).append(" completed)\n");
        sb.append("- Workers: ").append(h.getTotalParticipants())
                .append(" total (").append(h.getOnlineParticipants()).append(" online | ")
                .append(h.getHumanParticipants()).append(" human, ")
                .append(h.getVirtualParticipants()).append(" virtual)\n");
        sb.append("- Assignments: ").append(snapshot.getAssignments().size())
                .append(" active edge(s) | SSE subscribers: ").append(h.getSseSubscribers())
                .append(" | Storage: ").append(h.getStorageType());

        AgentChatResponse response = new AgentChatResponse();
        response.setToolUsed("system_snapshot");
        response.setRecommendedAlgorithm(h.getActiveAlgorithm());
        response.setActionResult(h);
        response.setReply(sb.toString());
        return response;
    }

    private AgentChatResponse handleListAlgorithms(String lower) {
        boolean papersOnly = containsAny(lower, "paper", "论文", "顶刊", "academic");
        List<AlgorithmCatalog.AlgorithmEntry> entries = papersOnly
                ? algorithmCatalog.listPaperAlgorithms()
                : algorithmCatalog.listAll();

        List<Map<String, Object>> summaryList = new ArrayList<>(entries.size());
        StringBuilder sb = new StringBuilder();
        sb.append("Registered CrowdOS Algorithms (").append(entries.size()).append("):\n");
        for (AlgorithmCatalog.AlgorithmEntry e : entries) {
            sb.append("- ").append(e.getName());
            if (e.hasPaperReference()) {
                sb.append(" [").append(e.getVenue()).append(" ").append(e.getYear()).append("] ")
                        .append(e.getPaperTitle());
            } else if (e.isBuiltIn()) {
                sb.append(" [Built-in Baseline]");
            } else {
                sb.append(" [CrowdOS SPI Extension]");
            }
            sb.append('\n');

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", e.getName());
            item.put("builtIn", Boolean.valueOf(e.isBuiltIn()));
            item.put("hasPaperReference", Boolean.valueOf(e.hasPaperReference()));
            item.put("venue", e.getVenue());
            item.put("year", Integer.valueOf(e.getYear()));
            item.put("paperTitle", e.getPaperTitle());
            summaryList.add(item);
        }

        AgentChatResponse response = new AgentChatResponse();
        response.setToolUsed("list_algorithms");
        response.setRecommendedAlgorithm(liveCrowdService.getActiveAlgorithm().getActiveAlgorithm());
        response.setActionResult(summaryList);
        response.setReply(sb.toString().trim());
        return response;
    }

    private AgentChatResponse handleRecommendAlgorithm(String prompt, ServerTaskMemoStore.MemoMatch recalled) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        String recommended;
        String preset;
        String rationale;

        if (containsAny(lower, "hetero", "uav", "drone", "vehicle", "battery", "energy",
                "异构", "无人机", "车载", "人机物", "电量", "能耗", "航程")) {
            recommended = "HeteroCollab";
            preset = "HETERO_COLLAB";
            rationale = "CrowdOS SPI extension for Human-Machine-Thing (HMT) heterogeneous scheduling across HUMAN/UAV/VEHICLE nodes, optimizing travel time, battery consumption, sensing coverage, and capability constraints.";
        } else if (containsAny(lower, "stackelberg", "posted price", "posted-price", "dynamic budget",
                "博弈", "标价", "动态预算")) {
            recommended = "StackelbergIncentive";
            preset = "CAMPUS_MCS";
            rationale = "CrowdOS SPI extension inspired by Stackelberg posted-price game-theoretic incentives, providing budget-feasible selection and critical posted pricing with verified IR and DSIC truthfulness.";
        } else if (containsAny(lower, "dag", "depend", "workflow", "依赖", "工作流", "任务图", "前置")) {
            recommended = "CompactDAG";
            preset = "DAG_WORKFLOW";
            rationale = "Topological layered scheduling for DAG task dependencies minimizing makespan and worker handoff overhead.";
        } else if (containsAny(lower, "multi-skill", "multiskill", "skill", "多技能", "技能", "协作团队")) {
            recommended = "OnlineMultiSkill";
            preset = "MULTI_SKILL";
            rationale = "Online greedy collaborative team assembly maximizing marginal uncovered skill gain per unit cost.";
        } else if (containsAny(lower, "robust", "dropout", "reliab", "冗余", "鲁棒", "爽约", "可靠", "容错")) {
            recommended = "RobustTA";
            preset = "ROBUST_STRESS";
            rationale = "Submodular redundant task assignment recruiting backup workers until joint completion probability 1 - prod(1 - r_w) >= theta_t.";
        } else if (containsAny(lower, "auction", "privacy", "truthful", "incentive", "拍卖", "隐私", "激励", "差分隐私", "真实性")) {
            recommended = "PrivacyTruthfulAuction";
            preset = "CAMPUS_MCS";
            rationale = "Privacy-preserving truthful reverse auction with planar Laplace Geo-Indistinguishability and Myerson critical-value payments.";
        } else if (containsAny(lower, "trajectory", "opportunistic", "detour", "taskme", "轨迹", "顺路", "绕路", "主动移动")) {
            recommended = "TaskMe";
            preset = "CLUSTERED_HOTSPOTS";
            rationale = "Dual-mode FPMT (intentional tour detour minimization) and MPMT (opportunistic low-overhead allocation).";
        } else if (containsAny(lower, "spatiotemporal", "correlat", "budget", "hotspot", "时空", "相关", "预算", "热点")) {
            recommended = "STCorrelatedMTA";
            preset = "CLUSTERED_HOTSPOTS";
            rationale = "Two-stage spatiotemporal correlation multi-task assignment combining correlation modeling with budget-constrained refinement.";
        } else if (recalled != null && recalled.getEntry().getRecommendedAlgorithm() != null) {
            recommended = recalled.getEntry().getRecommendedAlgorithm();
            preset = recalled.getEntry().getPreset() != null ? recalled.getEntry().getPreset() : "CAMPUS_MCS";
            rationale = "Recalled verified algorithm recommendation from MeCo task memory.";
        } else {
            recommended = "STCorrelatedMTA";
            preset = "CAMPUS_MCS";
            rationale = "General-purpose spatiotemporal correlation multi-task assignment balancing quality, travel distance, and budget.";
        }

        AlgorithmCatalog.AlgorithmEntry entry = algorithmCatalog.get(recommended);
        StringBuilder sb = new StringBuilder();
        sb.append("Recommended Algorithm: ").append(recommended).append('\n');
        Map<String, Object> metaMap = new LinkedHashMap<>();
        metaMap.put("algorithm", recommended);
        metaMap.put("suggestedPreset", preset);
        metaMap.put("rationale", rationale);
        if (entry != null && entry.hasPaperReference()) {
            sb.append("Paper: ").append(entry.getPaperTitle()).append('\n');
            sb.append("Authors: ").append(entry.getAuthors()).append('\n');
            sb.append("Venue: ").append(entry.getVenue()).append(" (").append(entry.getYear()).append(")\n");
            sb.append("Category: ").append(entry.getCategory()).append('\n');
            metaMap.put("paperTitle", entry.getPaperTitle());
            metaMap.put("authors", entry.getAuthors());
            metaMap.put("venue", entry.getVenue());
            metaMap.put("year", Integer.valueOf(entry.getYear()));
            metaMap.put("category", entry.getCategory());
            metaMap.put("summary", entry.getSummary());
        } else if (entry != null && !entry.isBuiltIn()) {
            sb.append("Classification: CrowdOS SPI Extension (non-paper extension)\n");
            metaMap.put("extensionType", "CROWDOS_SPI_EXTENSION");
        }
        sb.append("Rationale: ").append(rationale).append('\n');
        sb.append("Suggested Preset: ").append(preset);

        AgentChatResponse response = new AgentChatResponse();
        response.setToolUsed("recommend_algorithm");
        response.setRecommendedAlgorithm(recommended);
        response.setActionResult(metaMap);
        response.setReply(sb.toString());
        return response;
    }

    private String callOpenAiCompatibleLlm(
            String prompt,
            AgentChatResponse localPlan,
            ServerTaskMemoStore.MemoMatch recalled) throws IOException {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("model", llmModel);

        ArrayNode messages = objectMapper.createArrayNode();
        ObjectNode sysMsg = objectMapper.createObjectNode();
        sysMsg.put("role", "system");
        StringBuilder sysPrompt = new StringBuilder();
        sysPrompt.append("You are CrowdOS 2.0 Embedded AI Assistant (NWPU). ")
                .append("Summarize the verified CrowdOS tool output clearly and accurately in the user's language, ")
                .append("preserving exact algorithm names, @PaperReference venues/years, and numerical metrics.\n");
        if (recalled != null) {
            sysPrompt.append("MeCo memo recall matched previous task: action=")
                    .append(recalled.getEntry().getActionType())
                    .append(", algo=").append(recalled.getEntry().getRecommendedAlgorithm()).append('\n');
        }
        sysPrompt.append("Verified local tool execution (").append(localPlan.getToolUsed()).append("):\n")
                .append(localPlan.getReply());
        sysMsg.put("content", sysPrompt.toString());
        messages.add(sysMsg);

        ObjectNode userMsg = objectMapper.createObjectNode();
        userMsg.put("role", "user");
        userMsg.put("content", prompt);
        messages.add(userMsg);

        payload.set("messages", messages);

        String endpoint = resolveChatCompletionsUrl(llmBaseUrl);
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(LLM_CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(LLM_READ_TIMEOUT_MS);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Authorization", "Bearer " + llmApiKey);

        byte[] body = objectMapper.writeValueAsBytes(payload);
        try {
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body);
                os.flush();
            }
            int status = conn.getResponseCode();
            InputStream stream = (status >= 200 && status < 300) ? conn.getInputStream() : conn.getErrorStream();
            String respText = stream == null ? "" : readUtf8(stream);
            if (status < 200 || status >= 300) {
                throw new IOException("HTTP " + status + ": " + respText);
            }
            JsonNode root = objectMapper.readTree(respText);
            JsonNode choices = root.get("choices");
            if (choices != null && choices.isArray() && choices.size() > 0) {
                JsonNode msg = choices.get(0).get("message");
                if (msg != null && msg.hasNonNull("content")) {
                    return msg.get("content").asText();
                }
            }
            return null;
        } finally {
            conn.disconnect();
        }
    }

    private String buildOfflineHelp() {
        String activeAlgo = liveCrowdService.getActiveAlgorithm().getActiveAlgorithm();
        AlgorithmMetadata meta = liveCrowdService.getActiveAlgorithm().getMetadata();
        return "CrowdOS 2.0 AI Assistant (Active Algorithm: " + activeAlgo
                + (meta != null && meta.hasPaperReference() ? (" [" + meta.getVenue() + " " + meta.getYear() + "]") : "")
                + ")\nSupported commands (EN/CN):\n"
                + "  - Recommend algorithm: \"推荐抗工人爽约的顶刊算法\" / \"推荐人机物异构无人机调度算法\" / \"recommend Stackelberg posted-price incentive\"\n"
                + "  - Run benchmark: \"运行多算法基准对比\" / \"benchmark HeteroCollab and T_Most on HETERO_COLLAB\"\n"
                + "  - Load preset: \"加载 HETERO_COLLAB 预设场景\" / \"load preset CAMPUS_MCS\"\n"
                + "  - Dispatch tasks: \"一键派单\" / \"dispatch tasks using PrivacyTruthfulAuction\"\n"
                + "  - System summary: \"总结当前系统状态\" / \"show system snapshot\"";
    }

    private List<String> detectAllMentionedAlgorithms(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        List<String> matched = new ArrayList<>();
        for (AlgorithmCatalog.AlgorithmEntry e : algorithmCatalog.listAll()) {
            if (lower.contains(e.getName().toLowerCase(Locale.ROOT))) {
                matched.add(e.getName());
            }
        }
        return matched;
    }

    private String detectFirstMentionedAlgorithm(String prompt) {
        List<String> found = detectAllMentionedAlgorithms(prompt);
        return found.isEmpty() ? null : found.get(0);
    }

    private static String selectTopAlgorithm(List<SimulationResult> results, String fallback) {
        if (results == null || results.isEmpty()) {
            return fallback;
        }
        SimulationResult best = results.get(0);
        for (int i = 1; i < results.size(); i++) {
            SimulationResult candidate = results.get(i);
            if (candidate.getCompletionRate() > best.getCompletionRate() + 1e-9
                    || (Math.abs(candidate.getCompletionRate() - best.getCompletionRate()) <= 1e-9
                    && candidate.getTotalTravelDistance() < best.getTotalTravelDistance())) {
                best = candidate;
            }
        }
        return best.getAlgorithmName();
    }

    private static String recommendForPreset(String preset) {
        if ("HETERO_COLLAB".equals(preset)) {
            return "HeteroCollab";
        }
        if ("ROBUST_STRESS".equals(preset)) {
            return "RobustTA";
        }
        if ("DAG_WORKFLOW".equals(preset)) {
            return "CompactDAG";
        }
        if ("MULTI_SKILL".equals(preset)) {
            return "OnlineMultiSkill";
        }
        if ("CLUSTERED_HOTSPOTS".equals(preset)) {
            return "TaskMe";
        }
        return "STCorrelatedMTA";
    }

    private static String detectPresetOrNull(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "hetero_collab", "hetero-collab", "hetero", "异构", "无人机", "人机物")) {
            return "HETERO_COLLAB";
        }
        if (containsAny(lower, "robust_stress", "robust-stress", "robust", "鲁棒", "爽约")) {
            return "ROBUST_STRESS";
        }
        if (containsAny(lower, "dag_workflow", "dag-workflow", "dag", "依赖", "工作流")) {
            return "DAG_WORKFLOW";
        }
        if (containsAny(lower, "multi_skill", "multi-skill", "multiskill", "多技能", "技能")) {
            return "MULTI_SKILL";
        }
        if (containsAny(lower, "clustered_hotspots", "clustered-hotspots", "hotspot", "热点")) {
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

    private static long extractSeed(String prompt, long defaultSeed) {
        Matcher m = SEED_PATTERN.matcher(prompt);
        if (m.find()) {
            try {
                return Long.parseLong(m.group(1));
            } catch (NumberFormatException ignored) {
                return defaultSeed;
            }
        }
        return defaultSeed;
    }

    private static String resolveChatCompletionsUrl(String baseUrl) {
        String normalized = baseUrl;
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.endsWith("/chat/completions")) {
            return normalized;
        }
        return normalized + "/chat/completions";
    }

    private static String readUtf8(InputStream in) throws IOException {
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int read;
            while ((read = stream.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) {
                return true;
            }
        }
        return false;
    }

    private static String abbreviate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        String clean = text.replace('\r', ' ').replace('\n', ' ').trim();
        return clean.length() <= maxLen ? clean : (clean.substring(0, maxLen - 3) + "...");
    }
}
