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
package cn.crowdos.server.service;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.server.model.ActiveAlgorithmResponse;
import cn.crowdos.server.model.AgentChatRequest;
import cn.crowdos.server.model.AgentChatResponse;
import cn.crowdos.server.model.AgentStatusResponse;
import cn.crowdos.server.model.AgentToolStep;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.CandidateCheckDetail;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.ExperimentAnalysisRequest;
import cn.crowdos.server.model.ExperimentAnalysisResponse;
import cn.crowdos.server.model.HybridPresetRequest;
import cn.crowdos.server.model.HybridSpawnRequest;
import cn.crowdos.server.model.HybridStepRequest;
import cn.crowdos.server.model.HybridStepResponse;
import cn.crowdos.server.model.IncentiveEvaluateRequest;
import cn.crowdos.server.model.IncentiveEvaluateResponse;
import cn.crowdos.server.model.IncentiveMechanismSummary;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.PrivacyConfigRequest;
import cn.crowdos.server.model.PrivacyConfigResponse;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.UnassignedDiagnostic;
import cn.crowdos.simsys.engine.SimulationResult;
import com.fasterxml.jackson.core.type.TypeReference;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Self-contained JDK 17 {@link AgentChatService} implementation combining:
 * <ul>
 *   <li>Persistent MeCo-style {@link ServerTaskMemoStore} similarity recall;</li>
 *   <li>11-tool OpenAI-compatible multi-step function-calling loop (with per-request or env
 *       credentials, never logging/persisting/echoing {@code apiKey}) and graceful offline fallback;</li>
 *   <li>Deterministic CN/EN multi-step offline workflow orchestrator and backward-compatible
 *       single-step planner;</li>
 *   <li>Statistically grounded {@link ExperimentAnalysisEngine} for publication conclusion drafting.</li>
 * </ul>
 */
@Service
public class AgentChatServiceImpl implements AgentChatService {

    public static final String ENV_API_KEY = "CROWDOS_LLM_API_KEY";
    public static final String ENV_BASE_URL = "CROWDOS_LLM_BASE_URL";
    public static final String ENV_MODEL = "CROWDOS_LLM_MODEL";
    public static final String DEFAULT_LLM_BASE_URL = "https://api.openai.com/v1";
    public static final String DEFAULT_LLM_MODEL = "gpt-4o-mini";

    public static final String MODE_LLM_TOOL_CALLING = "LLM_TOOL_CALLING";
    public static final String MODE_OFFLINE_WORKFLOW = "OFFLINE_WORKFLOW";
    public static final String MODE_OFFLINE_SINGLE = "OFFLINE_SINGLE";

    private static final int DEFAULT_MAX_STEPS = 6;
    private static final int MAX_ALLOWED_STEPS = 8;
    private static final int MAX_HYBRID_STEPS = 5;
    private static final double MEMO_RECALL_THRESHOLD = 0.50;
    private static final int LLM_CONNECT_TIMEOUT_MS = 10_000;
    private static final int LLM_READ_TIMEOUT_MS = 30_000;
    private static final int LLM_VISION_READ_TIMEOUT_MS = 90_000;
    private static final int MAX_TOOL_JSON_CHARS = 6000;
    private static final int MAX_ATTACHED_IMAGES = 3;
    private static final int MAX_IMAGE_DATA_URL_CHARS = 4_000_000;
    private static final Pattern SAFE_IMAGE_DATA_URL_PATTERN = Pattern.compile(
            "^data:image/(?:png|jpeg|jpg|webp);base64,[A-Za-z0-9+/=\\s]+$",
            Pattern.CASE_INSENSITIVE
    );

    private static final Set<String> MUTATING_TOOLS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "load_preset",
            "create_task",
            "spawn_workers",
            "select_algorithm",
            "dispatch_tasks",
            "hybrid_step",
            "configure_privacy"
    )));

    private static final Pattern SEED_PATTERN = Pattern.compile("(?:seed|种子)\\s*[=:：]?\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern EPSILON_PATTERN = Pattern.compile("(?:epsilon|eps|ε)\\s*[=:：]?\\s*([0-9]+(?:\\.[0-9]+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern STEPS_PATTERN_1 = Pattern.compile("(?:推进|步进|运行|执行|step|advance)\\s*(\\d+)\\s*(?:步|次|steps?|times?)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern STEPS_PATTERN_2 = Pattern.compile("(\\d+)\\s*(?:步|steps?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SPAWN_COUNT_PATTERN = Pattern.compile("(?:spawn|注入|生成|添加|新增|投放|增派|add)\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BUDGET_PATTERN = Pattern.compile("(?:budget|预算)\\s*[=:：]?\\s*([0-9]+(?:\\.[0-9]+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern COORD_XY_PATTERN = Pattern.compile("x\\s*[=:：]\\s*([0-9]+(?:\\.[0-9]+)?)[,\\s]+y\\s*[=:：]\\s*([0-9]+(?:\\.[0-9]+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern COORD_PAIR_PATTERN = Pattern.compile("\\(\\s*([0-9]+(?:\\.[0-9]+)?)\\s*[,，]\\s*([0-9]+(?:\\.[0-9]+)?)\\s*\\)");
    private static final Pattern QUOTED_TITLE_PATTERN = Pattern.compile("[\"'「《]([^\"'」》]{2,60})[\"'」》]");
    private static final Pattern CN_TASK_TITLE_PATTERN = Pattern.compile("(?:创建|新建|发布|添加)(?:一个|一项)?([^，。,.;；\\s]{2,24}任务)");
    private static final Pattern CN_PLAIN_TASK_TITLE_PATTERN = Pattern.compile(
            "(?:下发|发|发布|布置|发起|安排|创建|新建)(?:一个|一项|个)?([^，。,.;；!?！？]{2,36})(?:的任务|任务)"
    );
    private static final Pattern LAT_LNG_LABELED_PATTERN = Pattern.compile(
            "(?:lat|latitude)[=:\\s：]{0,4}(-?[0-9]{1,3}\\.[0-9]{1,8})[,\\s]{1,4}(?:lng|lon|longitude)[=:\\s：]{0,4}(-?[0-9]{1,3}\\.[0-9]{1,8})",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern CN_LAT_LNG_PATTERN = Pattern.compile(
            "纬度[=:\\s：]{0,4}(-?[0-9]{1,3}\\.[0-9]{1,8})[,，\\s]{0,4}经度[=:\\s：]{0,4}(-?[0-9]{1,3}\\.[0-9]{1,8})"
    );
    private static final Pattern REWARD_LABELED_PATTERN = Pattern.compile(
            "(?:奖励|赏金|报酬|悬赏|补贴|reward|bounty|prize)[=:\\s：¥￥\\$]{0,4}([0-9]{1,7}(?:\\.[0-9]{1,2})?)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern REWARD_CNY_PATTERN = Pattern.compile(
            "(?<![0-9.])([0-9]{1,7}(?:\\.[0-9]{1,2})?)\\s{0,2}(?:元|块钱|块|rmb|cny)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern GEOFENCE_METERS_PATTERN = Pattern.compile(
            "(?<![0-9.])([0-9]{1,5}(?:\\.[0-9]{1,2})?)\\s{0,2}(?:米|meters?|m\\b)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern GEOFENCE_KM_PATTERN = Pattern.compile(
            "(?<![0-9.])([0-9]{1,3}(?:\\.[0-9]{1,2})?)\\s{0,2}(?:公里|千米|km\\b)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern MIN_SUBMISSIONS_PATTERN = Pattern.compile(
            "(?:需要|招|找|收集|至少|minSubmissions)[=:\\s：]{0,4}([0-9]{1,2})(?:人|位|名|份|张|个工人|workers?|submissions?)?",
            Pattern.CASE_INSENSITIVE
    );

    private static final List<CampusLandmark> CAMPUS_LANDMARKS = Collections.unmodifiableList(Arrays.asList(
            new CampusLandmark("西北工业大学长安校区图书馆", "NWPU Chang'an Campus Library", 34.0325, 108.7648,
                    Arrays.asList("长安校区图书馆", "西工大图书馆", "图书馆", "library")),
            new CampusLandmark("西工大启翔湖", "NWPU Qixiang Lake", 34.0338, 108.7662,
                    Arrays.asList("启翔湖", "qixiang lake", "qixiang")),
            new CampusLandmark("西工大星天苑", "NWPU Xingtianyuan", 34.0286, 108.7615,
                    Arrays.asList("星天苑食堂", "星天苑", "xingtianyuan")),
            new CampusLandmark("西工大云天苑", "NWPU Yuntianyuan", 34.0352, 108.7695,
                    Arrays.asList("云天苑食堂", "云天苑", "yuntianyuan")),
            new CampusLandmark("西工大海天苑", "NWPU Haitianyuan", 34.0298, 108.7705,
                    Arrays.asList("海天苑", "haitianyuan")),
            new CampusLandmark("西工大计算机学院", "NWPU School of Computer Science", 34.0315, 108.7685,
                    Arrays.asList("计算机学院", "school of computer", "cs building")),
            new CampusLandmark("长安校区教学东楼", "Chang'an East Teaching Building", 34.0322, 108.7672,
                    Arrays.asList("教学东楼", "东教学楼", "教东")),
            new CampusLandmark("长安校区教学西楼", "Chang'an West Teaching Building", 34.0318, 108.7625,
                    Arrays.asList("教学西楼", "西教学楼", "教西")),
            new CampusLandmark("翱翔体育馆", "AoXiang Gymnasium", 34.0345, 108.7612,
                    Arrays.asList("翱翔体育馆", "体育馆", "gym")),
            new CampusLandmark("长安校区东门", "Chang'an Campus East Gate", 34.0320, 108.7745,
                    Arrays.asList("东门", "east gate")),
            new CampusLandmark("长安校区南门", "Chang'an Campus South Gate", 34.0268, 108.7650,
                    Arrays.asList("南门", "south gate")),
            new CampusLandmark("西工大友谊校区", "NWPU Youyi Campus", 34.2435, 108.9125,
                    Arrays.asList("友谊校区", "youyi campus", "youyi")),
            new CampusLandmark("西工大长安校区", "NWPU Chang'an Campus", GeoUtils.DEFAULT_ANCHOR_LAT, GeoUtils.DEFAULT_ANCHOR_LNG,
                    Arrays.asList("长安校区", "西工大长安", "nwpu changan", "nwpu"))
    ));

    private static final Logger LOGGER = LoggerFactory.getLogger(AgentChatServiceImpl.class);

    private final LiveCrowdService liveCrowdService;
    private final HybridCrowdService hybridCrowdService;
    private final AlgorithmCatalog algorithmCatalog;
    private final ServerTaskMemoStore memoStore;
    private final ExperimentAnalysisEngine analysisEngine;
    private final String llmApiKey;
    private final String llmBaseUrl;
    private final String llmModel;
    private final boolean customBaseUrlConfigured;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    public AgentChatServiceImpl(
            LiveCrowdService liveCrowdService,
            HybridCrowdService hybridCrowdService,
            AlgorithmCatalog algorithmCatalog,
            @Value("${crowdos.server.memo-file:./crowdos-runtime-data/agent-memo.json}") String memoFilePath,
            @Value("${crowdos.agent.api-key:}") String configuredApiKey,
            @Value("${crowdos.agent.base-url:}") String configuredBaseUrl,
            @Value("${crowdos.agent.model:}") String configuredModel) {
        this(
                liveCrowdService,
                hybridCrowdService,
                algorithmCatalog,
                Paths.get(memoFilePath),
                firstNonBlankStatic(configuredApiKey, System.getenv(ENV_API_KEY)),
                firstNonBlankStatic(configuredBaseUrl, System.getenv(ENV_BASE_URL)),
                firstNonBlankStatic(configuredModel, System.getenv(ENV_MODEL))
        );
    }

    private static String firstNonBlankStatic(String primary, String fallback) {
        if (primary != null && !primary.trim().isEmpty()) {
            return primary.trim();
        }
        return fallback == null ? "" : fallback.trim();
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
        this.customBaseUrlConfigured = llmBaseUrl != null && !llmBaseUrl.trim().isEmpty();
        this.llmBaseUrl = this.customBaseUrlConfigured
                ? llmBaseUrl.trim()
                : DEFAULT_LLM_BASE_URL;
        this.llmModel = (llmModel == null || llmModel.trim().isEmpty())
                ? DEFAULT_LLM_MODEL
                : llmModel.trim();
        this.analysisEngine = new ExperimentAnalysisEngine(
                liveCrowdService, algorithmCatalog, this.llmApiKey, this.llmBaseUrl, this.llmModel
        );
    }

    public ServerTaskMemoStore getMemoStore() {
        return memoStore;
    }

    public boolean isLlmConfigured() {
        return !llmApiKey.isEmpty() || customBaseUrlConfigured;
    }

    @Override
    public AgentStatusResponse getStatus() {
        AgentStatusResponse status = new AgentStatusResponse();
        boolean configured = isLlmConfigured();
        boolean customProxy = customBaseUrlConfigured && !DEFAULT_LLM_BASE_URL.equalsIgnoreCase(llmBaseUrl);
        status.setServerLlmConfigured(configured);
        status.setRagProxyConfigured(customProxy);
        status.setConfiguredModel(configured ? llmModel : "");
        status.setConfiguredBaseUrl(configured ? llmBaseUrl : "");
        status.setDefaultMode(configured ? "EXTERNAL_LLM" : "OFFLINE_BUILTIN");
        status.setMemoEntryCount(memoStore.size());
        status.setTotalTools(12);
        status.setMultimodalSupported(true);
        return status;
    }

    @Override
    public AgentStatusResponse resetSession(String sessionId) {
        memoStore.clear();
        return getStatus();
    }

    @Override
    public ExperimentAnalysisResponse analyzeExperiment(ExperimentAnalysisRequest request) {
        return analysisEngine.analyze(request);
    }

    @Override
    public AgentChatResponse chat(AgentChatRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("AgentChatRequest must not be null");
        }

        if (Boolean.TRUE.equals(request.getResetMemo())) {
            memoStore.clear();
        }

        String workspaceMode = normalizeWorkspaceMode(request.getWorkspaceMode());
        String activeRoute = request.getActiveRoute() == null ? "" : request.getActiveRoute().trim();
        String selectedTaskId = request.getSelectedTaskId() == null ? "" : request.getSelectedTaskId().trim();

        List<String> attachedImages = sanitizeImageAttachments(request.getImages());
        String prompt = request.getPrompt() == null ? "" : request.getPrompt().trim();
        if (prompt.isEmpty() && !attachedImages.isEmpty()) {
            prompt = "请帮我看看这张 CrowdOS 网站截图，各个区域和按钮分别都是干嘛的？";
        }
        if (prompt.isEmpty()) {
            AgentChatResponse help = new AgentChatResponse();
            help.setReply(buildWorkspaceWelcome(workspaceMode));
            help.setToolUsed("help");
            help.setRecommendedAlgorithm(liveCrowdService.getActiveAlgorithm().getActiveAlgorithm());
            help.setMode(MODE_OFFLINE_SINGLE);
            help.setUsedLlm(false);
            help.setStateChanged(false);
            return help;
        }

        int maxSteps = clampMaxSteps(request.getMaxSteps());
        String language = resolveLanguage(request.getLanguage(), prompt);

        String effectiveApiKey = firstNonBlank(request.getApiKey(), llmApiKey);
        String effectiveBaseUrl = firstNonBlank(request.getBaseUrl(), llmBaseUrl);
        String effectiveModel = firstNonBlank(request.getModel(), llmModel);
        boolean requestCustomBaseUrl = request.getBaseUrl() != null && !request.getBaseUrl().trim().isEmpty();

        // 1. OpenAI-compatible Multi-Step Tool-Calling / Multimodal Vision Loop
        if (!effectiveApiKey.isEmpty() || requestCustomBaseUrl || customBaseUrlConfigured) {
            AgentChatResponse llmResponse = tryRunLlmToolCallingLoop(
                    prompt, attachedImages, language, maxSteps, effectiveApiKey, effectiveBaseUrl, effectiveModel,
                    workspaceMode, activeRoute, selectedTaskId
            );
            if (llmResponse != null) {
                return llmResponse;
            }
            // Round 0 unreachable/failed -> fall through cleanly to deterministic offline mode
        }

        // 1.2 Offline multimodal screenshot fallback when no VLM endpoint is connected/reachable
        if (!attachedImages.isEmpty()) {
            return buildOfflineScreenshotGuide(workspaceMode, activeRoute, language, attachedImages.size());
        }

        // 1.5 CrowdBot contextual dispatch diagnosis & onboarding guides (M9)
        String lower = prompt.toLowerCase(Locale.ROOT);
        if (matchesDiagnoseDispatch(lower)) {
            return handleDiagnoseDispatch(selectedTaskId, language);
        }
        if (isCrowdBotGuideQuestion(lower)) {
            AgentChatResponse guide = tryHandleCrowdBotGuide(lower, workspaceMode, language);
            if (guide != null) {
                return guide;
            }
        }

        // 2. Deterministic Offline Multi-Step Workflow detection (2+ distinct tool actions)
        List<PlannedAction> plannedActions = planOfflineWorkflow(prompt, language);
        if (plannedActions.size() >= 2) {
            return executeOfflineWorkflow(prompt, language, plannedActions, maxSteps);
        }

        // 3. New M7 Single-Step Actions (e.g. configure_privacy, create_task, spawn_workers,
        //    select_algorithm, hybrid_step, evaluate_incentives, analyze_experiment)
        if (plannedActions.size() == 1 && !isLegacySingleAction(plannedActions.get(0).toolName)) {
            return executeSingleM7Tool(prompt, language, plannedActions.get(0));
        }

        // 3.5 CrowdBot workspace-aware beginner / verification / archival guides
        if (plannedActions.isEmpty()) {
            AgentChatResponse guide = tryHandleCrowdBotGuide(lower, workspaceMode, language);
            if (guide != null) {
                return guide;
            }
        }

        // 4. Backward-Compatible Single-Step Offline Planner with MeCo Memo Recall
        return executeLegacySingleStep(prompt);
    }

    // -------------------------------------------------------------------------
    // OpenAI-Compatible Multi-Step Tool-Calling Loop
    // -------------------------------------------------------------------------

    private List<String> sanitizeImageAttachments(List<String> rawImages) {
        if (rawImages == null || rawImages.isEmpty()) {
            return Collections.emptyList();
        }
        List<String> cleaned = new ArrayList<>();
        for (String item : rawImages) {
            if (cleaned.size() >= MAX_ATTACHED_IMAGES) {
                break;
            }
            if (item == null) {
                continue;
            }
            String trimmed = item.trim();
            if (trimmed.isEmpty() || trimmed.length() > MAX_IMAGE_DATA_URL_CHARS) {
                continue;
            }
            if (SAFE_IMAGE_DATA_URL_PATTERN.matcher(trimmed).matches()) {
                cleaned.add(trimmed);
            }
        }
        return cleaned;
    }

    private AgentChatResponse buildOfflineScreenshotGuide(
            String workspaceMode,
            String activeRoute,
            String language,
            int imageCount) {
        StringBuilder sb = new StringBuilder();
        if ("zh".equals(language)) {
            sb.append("已收到你附带的 **").append(imageCount).append(" 张界面截图**！");
            sb.append("当前 CrowdBot 处于**离线内置模式**（尚未连接视觉模型端点），我先按你当前所在的页面为你梳理核心区域功能：\n\n");
            if ("RESEARCH".equals(workspaceMode) || "/research".equalsIgnoreCase(activeRoute)) {
                sb.append("### 🔬 科研实验平台（`/research`）界面导览\n")
                        .append("1. **顶部仿真工具栏**：选择预设场景（如 `HETERO_COLLAB`）或导入 GeoLife/Foursquare/Taxi 真实轨迹、固定随机种子 `Seed`、注入虚拟异构节点、切换 15 种调度算法、一键派单/推演仿真与试算 TRO 真值。\n")
                        .append("2. **中部异构与 Geo-DP 隐私地图**：查看行人/无人机/车载节点电量与派单连线，开启 Geo-DP 并拖动 `ε` 滑块实时对比真实位置与加噪位置。\n")
                        .append("3. **下方 5 大科研标签页**：`15 算法多种子横评`（导出 LaTeX/BibTeX/SVG）、`多维参数扫描`、`异构协同与激励审计`（IR/IC）、`实验历史留档`、`15 算法与论文目录`。\n\n");
            } else if ("WORKER".equals(workspaceMode) || "/worker".equalsIgnoreCase(activeRoute)) {
                sb.append("### 📱 手机工人采集端（`/worker`）界面导览\n")
                        .append("1. **身份与 GPS 顶栏**：显示昵称、累计信誉分、收益、真实 GPS / 连续定位 / 校园漫步开关。\n")
                        .append("2. **底部三大标签**：`我的任务`（接单/婉拒/拍照填表提交）、`公开大厅`（自主抢单）、`审核消息`（实时查看通过或驳回原因）。\n\n");
            } else {
                sb.append("### 📍 实景采集工作台（`/`）界面导览\n")
                        .append("1. **顶部 4 步闭环条**：`1 发布任务/扫码邀人` → `2 自动派单/手动指派` → `3 追踪真人采集` → `4 逐份审核/结单发奖`。\n")
                        .append("2. **左侧全球实景地图（WGS84）**：单击选点发单；上方 5 个快捷按钮依次为 `批量导入点位`、`采集表单库`、`导出数据集/结算单`、`AI 视觉预审 (VLM)`、`Webhook 推送`。\n")
                        .append("3. **右侧 4 大标签页**：`任务发布与派单`、`人工审核与结单`、`真人档案与榜单`、`场次历史归档`。\n\n");
            }
            sb.append("💡 **解锁像素级看图 & 红框圈选识别**：点击本抽屉右上角 `⚙️` 图标，将 Base URL 指向本地运行的 **`CrowdOS-VLM`** 代理（例如 `http://127.0.0.1:8000/v1`，模型填 `crowdos-vlm-qwen2-vl-7b`）或任意 OpenAI Vision 端点即可直接逐像素识别截图细节！");
        } else {
            sb.append("Received **").append(imageCount).append(" screenshot(s)**. CrowdBot is currently in **offline built-in mode** (no VLM endpoint connected). ")
                    .append("Based on your active workspace (`").append(workspaceMode).append("`), connect CrowdBot `⚙️` to your local `CrowdOS-VLM` proxy (`http://127.0.0.1:8000/v1`) or an OpenAI Vision API for pixel-level screenshot and red-box region analysis.");
        }
        AgentChatResponse resp = new AgentChatResponse();
        resp.setReply(sb.toString());
        resp.setToolUsed("ui_screenshot_guide_offline");
        resp.setMode(MODE_OFFLINE_SINGLE);
        resp.setUsedLlm(false);
        resp.setStateChanged(false);
        resp.setRecommendedAlgorithm(liveCrowdService.getActiveAlgorithm().getActiveAlgorithm());
        return resp;
    }

    private AgentChatResponse tryRunLlmToolCallingLoop(
            String prompt,
            List<String> attachedImages,
            String language,
            int maxSteps,
            String apiKey,
            String baseUrl,
            String model,
            String workspaceMode,
            String activeRoute,
            String selectedTaskId) {
        boolean hasImages = attachedImages != null && !attachedImages.isEmpty();
        ArrayNode messages = objectMapper.createArrayNode();
        ObjectNode sysMsg = objectMapper.createObjectNode();
        sysMsg.put("role", "system");
        sysMsg.put("content", buildLlmSystemPrompt(language, workspaceMode, activeRoute, selectedTaskId, hasImages));
        messages.add(sysMsg);

        ObjectNode userMsg = objectMapper.createObjectNode();
        userMsg.put("role", "user");
        if (hasImages) {
            ArrayNode contentParts = objectMapper.createArrayNode();
            ObjectNode textPart = objectMapper.createObjectNode();
            textPart.put("type", "text");
            textPart.put("text", prompt);
            contentParts.add(textPart);
            for (String imgUrl : attachedImages) {
                ObjectNode imgPart = objectMapper.createObjectNode();
                imgPart.put("type", "image_url");
                ObjectNode urlObj = objectMapper.createObjectNode();
                urlObj.put("url", imgUrl);
                imgPart.set("image_url", urlObj);
                contentParts.add(imgPart);
            }
            userMsg.set("content", contentParts);
        } else {
            userMsg.put("content", prompt);
        }
        messages.add(userMsg);

        boolean sendTools = !hasImages || !planOfflineWorkflow(prompt, language).isEmpty();
        ArrayNode tools = sendTools ? buildOpenAiToolSchemas() : null;
        ToolExecutionContext ctx = new ToolExecutionContext(language);
        List<AgentToolStep> executedSteps = new ArrayList<>();
        boolean stateChanged = false;
        Object lastActionResult = null;
        String lastToolUsed = null;
        String recommendedAlgo = null;

        int executedCount = 0;
        int maxRounds = maxSteps + 2;

        for (int round = 0; round < maxRounds; round++) {
            boolean allowTools = sendTools && executedCount < maxSteps;
            JsonNode assistantMsg;
            try {
                assistantMsg = invokeChatCompletions(
                        baseUrl, apiKey, model, messages, allowTools ? tools : null, hasImages
                );
            } catch (IOException | RuntimeException ex) {
                LOGGER.warn("LLM endpoint unavailable on round {} ({}); {}",
                        Integer.valueOf(round),
                        sanitizeErrorMessage(ex.getMessage(), apiKey),
                        executedSteps.isEmpty()
                                ? "falling back to deterministic offline planner"
                                : "summarizing already-executed tool steps");
                if (executedSteps.isEmpty()) {
                    return null;
                }
                AgentChatResponse partial = new AgentChatResponse();
                partial.setMode(MODE_LLM_TOOL_CALLING);
                partial.setUsedLlm(true);
                partial.setToolSteps(executedSteps);
                partial.setStateChanged(stateChanged);
                partial.setToolUsed(executedSteps.size() == 1 ? lastToolUsed : "llm_tool_calling");
                partial.setRecommendedAlgorithm(recommendedAlgo != null
                        ? recommendedAlgo
                        : liveCrowdService.getActiveAlgorithm().getActiveAlgorithm());
                partial.setActionResult(lastActionResult);
                partial.setReply(buildWorkflowSummaryReply(language, executedSteps, ctx, stateChanged));
                return partial;
            }

            if (assistantMsg == null || !assistantMsg.isObject()) {
                if (executedSteps.isEmpty()) {
                    return null;
                }
                break;
            }

            JsonNode toolCallsNode = assistantMsg.get("tool_calls");
            if (toolCallsNode != null && toolCallsNode.isArray() && toolCallsNode.size() > 0 && allowTools) {
                messages.add(assistantMsg.deepCopy());

                for (JsonNode call : toolCallsNode) {
                    if (executedCount >= maxSteps) {
                        break;
                    }
                    String callId = call.path("id").asText("call_" + (executedCount + 1));
                    JsonNode fn = call.path("function");
                    String toolName = fn.path("name").asText("").trim();
                    Map<String, Object> parsedArgs = parseToolArgumentsJson(fn.path("arguments"));

                    executedCount++;
                    ToolRunOutcome outcome = executeLiveTool(executedCount, toolName, parsedArgs, ctx);
                    executedSteps.add(outcome.step);
                    if (outcome.step.isSuccess() && MUTATING_TOOLS.contains(toolName)) {
                        stateChanged = true;
                    }
                    if (outcome.rawResult != null) {
                        lastActionResult = outcome.rawResult;
                    }
                    lastToolUsed = toolName;
                    if (outcome.recommendedAlgorithm != null) {
                        recommendedAlgo = outcome.recommendedAlgorithm;
                    }

                    ObjectNode toolMsg = objectMapper.createObjectNode();
                    toolMsg.put("role", "tool");
                    toolMsg.put("tool_call_id", callId);
                    toolMsg.put("name", toolName);
                    toolMsg.put("content", serializeToolResultForLlm(outcome));
                    messages.add(toolMsg);
                }
                continue;
            }

            // Final assistant reply
            String finalContent = assistantMsg.path("content").asText("").trim();
            if (finalContent.isEmpty()) {
                finalContent = executedSteps.isEmpty()
                        ? buildOfflineHelp()
                        : buildWorkflowSummaryReply(language, executedSteps, ctx, stateChanged);
            }
            // Extra safety: ensure apiKey never appears in reply
            finalContent = stripSecret(finalContent, apiKey);

            AgentChatResponse resp = new AgentChatResponse();
            resp.setReply(finalContent);
            resp.setUsedLlm(true);
            resp.setMode(MODE_LLM_TOOL_CALLING);
            resp.setToolSteps(executedSteps);
            resp.setStateChanged(stateChanged);
            resp.setToolUsed(executedSteps.isEmpty()
                    ? "llm_chat"
                    : (executedSteps.size() == 1 ? lastToolUsed : "llm_tool_calling"));
            resp.setRecommendedAlgorithm(recommendedAlgo != null
                    ? recommendedAlgo
                    : liveCrowdService.getActiveAlgorithm().getActiveAlgorithm());
            resp.setActionResult(lastActionResult);
            return resp;
        }

        AgentChatResponse resp = new AgentChatResponse();
        resp.setReply(buildWorkflowSummaryReply(language, executedSteps, ctx, stateChanged));
        resp.setUsedLlm(true);
        resp.setMode(MODE_LLM_TOOL_CALLING);
        resp.setToolSteps(executedSteps);
        resp.setStateChanged(stateChanged);
        resp.setToolUsed(executedSteps.size() == 1 ? lastToolUsed : "llm_tool_calling");
        resp.setRecommendedAlgorithm(recommendedAlgo != null
                ? recommendedAlgo
                : liveCrowdService.getActiveAlgorithm().getActiveAlgorithm());
        resp.setActionResult(lastActionResult);
        return resp;
    }

    private JsonNode invokeChatCompletions(
            String baseUrl,
            String apiKey,
            String model,
            ArrayNode messages,
            ArrayNode tools,
            boolean multimodal) throws IOException {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("model", model);
        payload.set("messages", messages);
        if (tools != null && tools.size() > 0) {
            payload.set("tools", tools);
            payload.put("tool_choice", "auto");
        }

        String endpoint = resolveChatCompletionsUrl(baseUrl);
        HttpURLConnection conn = (HttpURLConnection) new URL(endpoint).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(LLM_CONNECT_TIMEOUT_MS);
        conn.setReadTimeout(multimodal ? LLM_VISION_READ_TIMEOUT_MS : LLM_READ_TIMEOUT_MS);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        conn.setRequestProperty("Accept", "application/json");
        if (apiKey != null && !apiKey.isEmpty()) {
            conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        }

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
                throw new IOException("HTTP " + status);
            }
            JsonNode root = objectMapper.readTree(respText);
            JsonNode choices = root.get("choices");
            if (choices != null && choices.isArray() && choices.size() > 0) {
                return choices.get(0).get("message");
            }
            return null;
        } finally {
            conn.disconnect();
        }
    }

    private String buildLlmSystemPrompt(
            String language,
            String workspaceMode,
            String activeRoute,
            String selectedTaskId,
            boolean hasImages) {
        SystemHealthResponse h = liveCrowdService.getHealth();
        StringBuilder sb = new StringBuilder();
        sb.append("You are CrowdBot, the CrowdOS 2.1 Live Operations & Research AI Guide (Northwestern Polytechnical University).\n")
                .append("You can directly control the live CrowdOS server using the 12 provided tools.\n")
                .append("When the user describes a real-world field task in plain language to issue/dispatch or asks how many workers are available, ")
                .append("call create_task (filling description, landmark or latitude/longitude, geofenceMeters, rewardPool, verificationMode, requiredSkills, openForClaim, requireWatermark), ")
                .append("call check_available_workers with the created taskId to verify online and eligible worker counts/names/reasons, ")
                .append("and call dispatch_tasks if they asked to dispatch/issue it, reporting all numbers clearly.\n")
                .append("Current workspace context: workspaceMode=").append(workspaceMode);
        if (activeRoute != null && !activeRoute.isEmpty()) {
            sb.append(", activeRoute=").append(activeRoute);
        }
        if (selectedTaskId != null && !selectedTaskId.isEmpty()) {
            sb.append(", selectedTaskId=").append(selectedTaskId);
            try {
                LiveTaskView selected = liveCrowdService.getTask(selectedTaskId);
                sb.append(" (title=").append(selected.getTitle())
                        .append(", status=").append(selected.getStatus())
                        .append(", mode=").append(selected.getVerificationMode())
                        .append(", submissions=").append(selected.getSubmissionCount()).append(")");
            } catch (RuntimeException ignored) {
                // Ignore missing task id
            }
        }
        sb.append(".\n")
                .append("Current live status: activeAlgorithm=").append(h.getActiveAlgorithm())
                .append(", tasks=").append(h.getTotalTasks())
                .append(" (completed=").append(h.getCompletedTasks()).append(")")
                .append(", participants=").append(h.getTotalParticipants())
                .append(" (human=").append(h.getHumanParticipants())
                .append(", virtual=").append(h.getVirtualParticipants())
                .append(", nodeTypes=").append(h.getNodeTypeCounts()).append(").\n")
                .append("Academic integrity guardrail: ONLY the 8 @PaperReference SPI algorithms ")
                .append("(STCorrelatedMTA, CompactDAG, OnlineMultiSkill, RobustTA, TaskMe, PrivacyTruthfulAuction, CCS_TA, iCrowd) ")
                .append("have peer-reviewed citations. HeteroCollab and StackelbergIncentive are CrowdOS SPI extensions ")
                .append("WITHOUT @PaperReference — NEVER attribute 'IEEE TMC' or fabricate papers for them.\n")
                .append("Respond clearly in ")
                .append("zh".equals(language) ? "Chinese" : "English")
                .append(" with grounded metrics from your tool executions.");
        if (hasImages) {
            sb.append("\nThe user has attached CrowdOS UI screenshot(s). Inspect the actual visible panels, ")
                    .append("tabs, buttons, maps, badges, and any red-boxed highlights in the screenshot, and ")
                    .append("explain each visible region clearly. Never fabricate buttons or features not present in the image.");
        }
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // Deterministic Offline Multi-Step Workflow Planner & Executor
    // -------------------------------------------------------------------------

    private List<PlannedAction> planOfflineWorkflow(String prompt, String language) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        List<PlannedAction> actions = new ArrayList<>();

        boolean wantsLoadPreset = matchesLoadPreset(lower);
        boolean wantsPrivacy = matchesConfigurePrivacy(lower);
        boolean wantsSpawn = matchesSpawnWorkers(lower);
        boolean plainIssueTask = matchesPlainLanguageIssueTask(lower);
        boolean wantsCreateTask = matchesCreateTask(lower) || plainIssueTask;
        boolean wantsCheckWorkers = matchesCheckAvailableWorkers(lower) || plainIssueTask;
        String mentionedAlgo = detectFirstMentionedAlgorithm(prompt);
        boolean wantsSelectAlgo = mentionedAlgo != null && matchesSelectAlgorithm(lower);
        boolean wantsDispatch = matchesDispatch(lower)
                || (plainIssueTask && containsAny(lower, "下发", "派单", "派给", "自动派", "直接派", "派出去", "dispatch", "send to", "issue"));
        boolean wantsStep = matchesHybridStep(lower);
        boolean wantsIncentives = matchesEvaluateIncentives(lower);
        boolean wantsBenchmark = matchesBenchmark(lower);
        boolean wantsAnalyze = matchesAnalyzeExperiment(lower);

        Double parsedEpsilon = extractEpsilon(prompt);

        // Safe dependency order:
        // load_preset -> configure_privacy -> spawn_workers -> create_task
        // -> select_algorithm -> dispatch_tasks -> hybrid_step
        // -> evaluate_incentives -> run_benchmark -> analyze_experiment
        // Note: load_preset runs BEFORE configure_privacy because clearExisting=true resets runtime privacy state.
        if (wantsLoadPreset) {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("preset", detectPresetOrDefault(prompt, "CAMPUS_MCS"));
            args.put("seed", Long.valueOf(extractSeed(prompt, 42L)));
            args.put("clearExisting", Boolean.TRUE);
            actions.add(new PlannedAction("load_preset", args));
        }

        if (wantsPrivacy) {
            Map<String, Object> args = new LinkedHashMap<>();
            boolean disable = containsAny(lower, "关闭", "禁用", "取消隐私", "disable", "turn off");
            args.put("enabled", Boolean.valueOf(!disable));
            args.put("epsilon", Double.valueOf(parsedEpsilon != null ? parsedEpsilon.doubleValue() : 0.5));
            args.put("seed", Long.valueOf(extractSeed(prompt, 42L)));
            actions.add(new PlannedAction("configure_privacy", args));
        }

        if (wantsSpawn) {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("count", Integer.valueOf(extractSpawnCount(prompt, 5)));
            if (containsAny(lower, "uav", "drone", "无人机", "空中")) {
                args.put("nodeType", "UAV");
            } else if (containsAny(lower, "vehicle", "car", "车载", "车辆")) {
                args.put("nodeType", "VEHICLE");
            } else if (containsAny(lower, "mixed", "异构", "混合")) {
                args.put("nodeType", "MIXED");
            } else {
                args.put("nodeType", "HUMAN");
            }
            actions.add(new PlannedAction("spawn_workers", args));
        }

        if (wantsCreateTask) {
            actions.add(new PlannedAction("create_task", buildCreateTaskArgsFromPrompt(prompt, language)));
        }

        if (wantsCheckWorkers) {
            actions.add(new PlannedAction("check_available_workers",
                    wantsCreateTask ? new LinkedHashMap<String, Object>() : buildCheckWorkersArgsFromPrompt(prompt)));
        }

        if (wantsSelectAlgo) {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("algorithm", mentionedAlgo);
            actions.add(new PlannedAction("select_algorithm", args));
        }

        if (wantsDispatch) {
            Map<String, Object> args = new LinkedHashMap<>();
            if (mentionedAlgo != null) {
                args.put("algorithm", mentionedAlgo);
            }
            if (wantsPrivacy && parsedEpsilon != null
                    && !containsAny(lower, "关闭", "禁用", "disable", "turn off")) {
                args.put("privacyEpsilon", parsedEpsilon);
            }
            actions.add(new PlannedAction("dispatch_tasks", args));
        }

        if (wantsStep) {
            Map<String, Object> args = new LinkedHashMap<>();
            args.put("steps", Integer.valueOf(extractHybridSteps(prompt, 1)));
            args.put("autoDispatch", Boolean.TRUE);
            args.put("autoEvaluate", Boolean.TRUE);
            actions.add(new PlannedAction("hybrid_step", args));
        }

        if (wantsIncentives) {
            Map<String, Object> args = new LinkedHashMap<>();
            Double budget = extractBudget(prompt);
            if (budget != null) {
                args.put("budgetLimit", budget);
            } else {
                args.put("budgetLimit", Double.valueOf(60.0));
            }
            boolean willHaveLive = wantsLoadPreset || wantsSpawn || !liveCrowdService.listParticipants().isEmpty();
            args.put("useCurrentParticipants", Boolean.valueOf(willHaveLive));
            actions.add(new PlannedAction("evaluate_incentives", args));
        }

        if (wantsBenchmark) {
            Map<String, Object> args = new LinkedHashMap<>();
            List<String> algos = detectAllMentionedAlgorithms(prompt);
            if (algos.isEmpty()) {
                if (containsAny(lower, "所有算法", "全部算法", "all algorithms", "all algos")) {
                    args.put("algorithms", Collections.singletonList("all"));
                } else {
                    String preset = detectPresetOrDefault(prompt, "CAMPUS_MCS");
                    args.put("algorithms", defaultBenchmarkAlgosForPreset(preset));
                }
            } else {
                args.put("algorithms", algos);
            }
            args.put("preset", detectPresetOrDefault(prompt, "CAMPUS_MCS"));
            args.put("useCurrentCanvas", Boolean.valueOf(containsAny(lower, "canvas", "画布", "当前场景", "live")));
            args.put("seed", Long.valueOf(extractSeed(prompt, 42L)));
            args.put("enableReliability", Boolean.TRUE);
            args.put("enableNoise", Boolean.valueOf(containsAny(lower, "noise", "tro", "malicious", "噪声", "恶意")));
            actions.add(new PlannedAction("run_benchmark", args));
        }

        if (wantsAnalyze) {
            Map<String, Object> args = new LinkedHashMap<>();
            String explicitLang = language;
            if (containsAny(lower, "英文", "english")) {
                explicitLang = "en";
            } else if (containsAny(lower, "中文", "chinese")) {
                explicitLang = "zh";
            }
            args.put("language", explicitLang);
            if (wantsBenchmark) {
                args.put("sourceType", ExperimentAnalysisEngine.SOURCE_BENCHMARK);
            } else if (wantsIncentives) {
                args.put("sourceType", ExperimentAnalysisEngine.SOURCE_INCENTIVE);
            } else {
                args.put("sourceType", ExperimentAnalysisEngine.SOURCE_LIVE_SNAPSHOT);
            }
            actions.add(new PlannedAction("analyze_experiment", args));
        }

        return actions;
    }

    private AgentChatResponse executeOfflineWorkflow(
            String prompt,
            String language,
            List<PlannedAction> plannedActions,
            int maxSteps) {
        int limit = Math.min(plannedActions.size(), maxSteps);
        ToolExecutionContext ctx = new ToolExecutionContext(language);
        List<AgentToolStep> steps = new ArrayList<>(limit);
        boolean stateChanged = false;
        Object lastResult = null;
        String recommendedAlgo = null;

        for (int i = 0; i < limit; i++) {
            PlannedAction action = plannedActions.get(i);
            ToolRunOutcome outcome = executeLiveTool(i + 1, action.toolName, action.arguments, ctx);
            steps.add(outcome.step);
            if (outcome.step.isSuccess() && MUTATING_TOOLS.contains(action.toolName)) {
                stateChanged = true;
            }
            if (outcome.rawResult != null) {
                lastResult = outcome.rawResult;
            }
            if (outcome.recommendedAlgorithm != null) {
                recommendedAlgo = outcome.recommendedAlgorithm;
            }
        }

        String finalAlgo = recommendedAlgo != null
                ? recommendedAlgo
                : liveCrowdService.getActiveAlgorithm().getActiveAlgorithm();
        String reply = buildWorkflowSummaryReply(language, steps, ctx, stateChanged);

        AgentChatResponse response = new AgentChatResponse();
        response.setReply(reply);
        response.setRecommendedAlgorithm(finalAlgo);
        response.setToolUsed("offline_workflow");
        response.setActionResult(lastResult);
        response.setToolSteps(steps);
        response.setStateChanged(stateChanged);
        response.setUsedLlm(false);
        response.setMode(MODE_OFFLINE_WORKFLOW);
        response.setMemoHit(false);
        response.setMemoHits(0);

        memoStore.record(
                prompt,
                "offline_workflow",
                finalAlgo,
                detectPresetOrNull(prompt),
                "offline_workflow",
                abbreviate(reply, 240)
        );
        return response;
    }

    private AgentChatResponse executeSingleM7Tool(String prompt, String language, PlannedAction action) {
        ToolExecutionContext ctx = new ToolExecutionContext(language);
        ToolRunOutcome outcome = executeLiveTool(1, action.toolName, action.arguments, ctx);
        boolean stateChanged = outcome.step.isSuccess() && MUTATING_TOOLS.contains(action.toolName);
        String finalAlgo = outcome.recommendedAlgorithm != null
                ? outcome.recommendedAlgorithm
                : liveCrowdService.getActiveAlgorithm().getActiveAlgorithm();

        String reply;
        if ("analyze_experiment".equals(action.toolName) && outcome.rawResult instanceof ExperimentAnalysisResponse) {
            ExperimentAnalysisResponse analysis = (ExperimentAnalysisResponse) outcome.rawResult;
            reply = formatAnalysisReply(analysis);
        } else {
            reply = outcome.step.getSummary();
        }

        AgentChatResponse response = new AgentChatResponse();
        response.setReply(reply);
        response.setRecommendedAlgorithm(finalAlgo);
        response.setToolUsed(action.toolName);
        response.setActionResult(outcome.rawResult);
        response.setToolSteps(Collections.singletonList(outcome.step));
        response.setStateChanged(stateChanged);
        response.setUsedLlm(false);
        response.setMode(MODE_OFFLINE_SINGLE);
        response.setMemoHit(false);
        response.setMemoHits(0);
        return response;
    }

    // -------------------------------------------------------------------------
    // Backward-Compatible Single-Step Offline Planner (M3/M5 Contracts)
    // -------------------------------------------------------------------------

    private AgentChatResponse executeLegacySingleStep(String prompt) {
        Optional<ServerTaskMemoStore.MemoMatch> recalled = memoStore.recallBest(prompt, MEMO_RECALL_THRESHOLD);
        boolean memoHit = recalled.isPresent();
        int memoHits = memoHit ? recalled.get().getEntry().getHitCount() : 0;

        long startMs = System.currentTimeMillis();
        AgentChatResponse response = executeOfflineIntent(prompt, recalled.orElse(null));
        long durationMs = Math.max(0L, System.currentTimeMillis() - startMs);

        response.setMemoHit(memoHit);
        response.setMemoHits(memoHits);
        response.setUsedLlm(false);
        response.setMode(MODE_OFFLINE_SINGLE);

        String stepToolName = mapLegacyToolToStepName(response.getToolUsed());
        boolean changed = MUTATING_TOOLS.contains(stepToolName);
        response.setStateChanged(changed);
        if (response.getToolSteps().isEmpty()) {
            Map<String, Object> stepArgs = new LinkedHashMap<>();
            stepArgs.put("prompt", abbreviate(prompt, 120));
            AgentToolStep step = new AgentToolStep(
                    1,
                    stepToolName,
                    stepArgs,
                    true,
                    abbreviate(response.getReply(), 180),
                    durationMs
            );
            response.setToolSteps(Collections.singletonList(step));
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
        if (matchesLoadPreset(lower)) {
            return handleLoadPreset(prompt);
        }

        // 2. Trigger live task dispatch
        if (matchesDispatch(lower)) {
            return handleDispatch(prompt);
        }

        // 3. Run multi-algorithm benchmark
        if (matchesBenchmark(lower)) {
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
                "compressive", "sparse", "压缩感知", "稀疏感知", "ccs-ta", "ccs_ta",
                "piggyback", "k-depth", "便车", "icrowd",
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

    // -------------------------------------------------------------------------
    // 11 Live Tool Dispatcher
    // -------------------------------------------------------------------------

    private ToolRunOutcome executeLiveTool(
            int stepIndex,
            String toolName,
            Map<String, Object> rawArgs,
            ToolExecutionContext ctx) {
        Map<String, Object> args = rawArgs == null ? new LinkedHashMap<String, Object>() : sanitizeArgsMap(rawArgs);
        long startNs = System.nanoTime();
        try {
            if ("get_live_snapshot".equals(toolName)) {
                SystemSnapshotResponse snap = liveCrowdService.getSnapshot();
                PrivacyConfigResponse privacy = liveCrowdService.getPrivacyConfig();
                ctx.lastSnapshot = snap;
                SystemHealthResponse h = snap.getHealth();
                String summary = String.format(
                        Locale.US,
                        "Snapshot: algo=%s, tasks=%d (%d completed), workers=%d (%s), edges=%d, Geo-DP=%s",
                        h.getActiveAlgorithm(),
                        h.getTotalTasks(),
                        h.getCompletedTasks(),
                        h.getTotalParticipants(),
                        h.getNodeTypeCounts(),
                        snap.getAssignments().size(),
                        privacy.isEnabled() ? String.format(Locale.US, "ON(ε=%.2f)", privacy.getEpsilon()) : "OFF"
                );
                return ok(stepIndex, toolName, args, startNs, summary, snap, h.getActiveAlgorithm());
            }

            if ("load_preset".equals(toolName)) {
                HybridPresetRequest req = new HybridPresetRequest();
                String preset = stringArg(args, "preset", "CAMPUS_MCS");
                req.setPreset(preset);
                req.setSeed(Long.valueOf(longArg(args, "seed", 42L)));
                Integer tasks = intArgOrNull(args, "tasks");
                Integer participants = intArgOrNull(args, "participants");
                if (tasks != null) req.setTasks(tasks);
                if (participants != null) req.setParticipants(participants);
                req.setClearExisting(Boolean.valueOf(boolArg(args, "clearExisting", true)));

                SystemSnapshotResponse snap = hybridCrowdService.loadPreset(req);
                ctx.lastSnapshot = snap;
                ctx.loadedPresetInWorkflow = true;
                SystemHealthResponse h = snap.getHealth();
                String rec = recommendForPreset(preset.toUpperCase(Locale.ROOT));
                String summary = String.format(
                        Locale.US,
                        "Loaded preset %s (seed=%d): %d tasks, %d workers (%s)",
                        preset, req.getSeed(), h.getTotalTasks(), h.getTotalParticipants(), h.getNodeTypeCounts()
                );
                return ok(stepIndex, toolName, args, startNs, summary, snap.getHealth(), rec);
            }

            if ("create_task".equals(toolName)) {
                CreateTaskRequest req = new CreateTaskRequest();
                String title = stringArg(args, "title", "Agent Live Task");
                req.setTitle(title);
                String description = stringArg(args, "description", "");
                if (!description.isEmpty()) {
                    req.setDescription(description);
                }

                Double lat = doubleArgOrNull(args, "latitude");
                Double lng = doubleArgOrNull(args, "longitude");
                String landmarkText = stringArg(args, "landmark", stringArg(args, "location", ""));
                CampusLandmark resolvedLandmark = null;
                if (!GeoUtils.isValidLatLng(lat, lng)) {
                    resolvedLandmark = resolveLandmark(!landmarkText.isEmpty() ? landmarkText : (title + " " + description));
                    if (resolvedLandmark != null) {
                        lat = Double.valueOf(resolvedLandmark.latitude);
                        lng = Double.valueOf(resolvedLandmark.longitude);
                    }
                }

                boolean hasGeo = GeoUtils.isValidLatLng(lat, lng);
                Double x = doubleArgOrNull(args, "x");
                Double y = doubleArgOrNull(args, "y");
                Double radius = doubleArgOrNull(args, "radius");
                Double geofenceMeters = doubleArgOrNull(args, "geofenceMeters");

                if (hasGeo) {
                    req.setLatitude(lat);
                    req.setLongitude(lng);
                    req.setCoordinateMode(stringArg(args, "coordinateMode", "GEO"));
                    req.setGeofenceMeters(geofenceMeters != null ? geofenceMeters : Double.valueOf(250.0));
                    if (x != null && y != null) {
                        req.setX(x);
                        req.setY(y);
                    }
                    if (radius != null) {
                        req.setRadius(radius);
                    }
                } else {
                    req.setX(x != null ? x : Double.valueOf(50.0));
                    req.setY(y != null ? y : Double.valueOf(50.0));
                    req.setRadius(radius != null ? radius : Double.valueOf(30.0));
                    String coordMode = stringArg(args, "coordinateMode", "");
                    if (!coordMode.isEmpty()) {
                        req.setCoordinateMode(coordMode);
                    }
                    if (geofenceMeters != null) {
                        req.setGeofenceMeters(geofenceMeters);
                    }
                }

                req.setTaskType(stringArg(args, "taskType", "NUMERIC"));
                List<String> skills = stringListArg(args, "requiredSkills");
                if (!skills.isEmpty()) req.setRequiredSkills(skills);
                List<String> nodeTypes = stringListArg(args, "allowedNodeTypes");
                if (!nodeTypes.isEmpty()) req.setAllowedNodeTypes(nodeTypes);
                Double minBattery = doubleArgOrNull(args, "minBatteryLevel");
                if (minBattery != null) req.setMinBatteryLevel(minBattery);
                Double minSpeed = doubleArgOrNull(args, "minSpeed");
                if (minSpeed != null) req.setMinSpeed(minSpeed);
                Double reqRange = doubleArgOrNull(args, "requiredRange");
                if (reqRange != null) req.setRequiredRange(reqRange);
                Double minRel = doubleArgOrNull(args, "minReliability");
                if (minRel != null) req.setMinReliability(minRel);
                Double maxBudget = doubleArgOrNull(args, "maxBudget");
                if (maxBudget != null) req.setMaxBudget(maxBudget);
                Double rewardPool = doubleArgOrNull(args, "rewardPool");
                req.setRewardPool(rewardPool != null ? rewardPool : Double.valueOf(80.0));
                Integer minSubs = intArgOrNull(args, "minSubmissions");
                req.setMinSubmissions(minSubs != null ? minSubs : Integer.valueOf(2));
                Double trueVal = doubleArgOrNull(args, "trueValue");
                if (trueVal != null) req.setTrueValue(trueVal);

                String verificationMode = stringArg(args, "verificationMode", "");
                if (!verificationMode.isEmpty()) {
                    req.setVerificationMode(verificationMode);
                }
                if (args.containsKey("openForClaim")) {
                    req.setOpenForClaim(Boolean.valueOf(boolArg(args, "openForClaim", true)));
                }
                String formTemplateId = stringArg(args, "formTemplateId", "");
                if (!formTemplateId.isEmpty()) {
                    req.setFormTemplateId(formTemplateId);
                }
                if (args.containsKey("requireWatermark")) {
                    req.setRequireWatermark(Boolean.valueOf(boolArg(args, "requireWatermark", false)));
                }

                LiveTaskView created = liveCrowdService.createTask(req);
                ctx.lastCreatedTask = created;
                String locText = GeoUtils.isValidLatLng(created.getLatitude(), created.getLongitude())
                        ? String.format(Locale.US, "GEO(%.4f, %.4f, fence=%.0fm)",
                        created.getLatitude().doubleValue(), created.getLongitude().doubleValue(),
                        created.getGeofenceMeters() != null ? created.getGeofenceMeters().doubleValue() : GeoUtils.DEFAULT_GEOFENCE_METERS)
                        : String.format(Locale.US, "(%.1f, %.1f)", created.getX(), created.getY());
                String summary = String.format(
                        Locale.US,
                        "Created task %s '%s' at %s, reward=%.1f, mode=%s, skills=%s, allowedNodes=%s",
                        created.getId(), created.getTitle(), locText,
                        created.getRewardPool(),
                        created.getVerificationMode(),
                        created.getRequiredSkills().isEmpty() ? "NONE" : created.getRequiredSkills(),
                        created.getAllowedNodeTypes().isEmpty() ? "ALL" : created.getAllowedNodeTypes()
                );
                return ok(stepIndex, toolName, args, startNs, summary, created, null);
            }

            if ("check_available_workers".equals(toolName)) {
                return executeCheckAvailableWorkers(stepIndex, args, ctx, startNs);
            }

            if ("spawn_workers".equals(toolName)) {
                HybridSpawnRequest req = new HybridSpawnRequest();
                req.setCount(Integer.valueOf(Math.max(1, Math.min(100, (int) longArg(args, "count", 5L)))));
                String nodeType = stringArg(args, "nodeType", "");
                if (!nodeType.isEmpty()) req.setNodeType(nodeType);
                Double mal = doubleArgOrNull(args, "maliciousRatio");
                if (mal != null) req.setMaliciousRatio(mal);
                Double minRel = doubleArgOrNull(args, "minReliability");
                if (minRel != null) req.setMinReliability(minRel);
                Double maxRel = doubleArgOrNull(args, "maxReliability");
                if (maxRel != null) req.setMaxReliability(maxRel);
                Long seed = longArgOrNull(args, "seed");
                if (seed != null) req.setSeed(seed);

                List<LiveParticipantView> spawned = hybridCrowdService.spawnVirtualWorkers(req);
                String summary = String.format(
                        Locale.US,
                        "Spawned %d virtual worker(s) (nodeType=%s)",
                        spawned.size(),
                        nodeType.isEmpty() ? "HUMAN" : nodeType
                );
                return ok(stepIndex, toolName, args, startNs, summary, spawned, null);
            }

            if ("select_algorithm".equals(toolName)) {
                String algo = stringArg(args, "algorithm", "");
                if (algo.isEmpty()) {
                    throw new IllegalArgumentException("algorithm parameter is required");
                }
                ActiveAlgorithmResponse active = liveCrowdService.setActiveAlgorithm(algo);
                String summary = "Selected active algorithm: " + active.getActiveAlgorithm();
                return ok(stepIndex, toolName, args, startNs, summary, active, active.getActiveAlgorithm());
            }

            if ("dispatch_tasks".equals(toolName)) {
                DispatchRequest req = new DispatchRequest();
                String algo = stringArg(args, "algorithm", "");
                if (!algo.isEmpty()) req.setAlgorithm(algo);
                List<String> taskIds = stringListArg(args, "taskIds");
                if (!taskIds.isEmpty()) {
                    req.setTaskIds(taskIds);
                } else if (ctx.lastCreatedTask != null && !ctx.loadedPresetInWorkflow) {
                    req.setTaskIds(Collections.singletonList(ctx.lastCreatedTask.getId()));
                }
                Double eps = doubleArgOrNull(args, "privacyEpsilon");
                if (eps != null) req.setPrivacyEpsilon(eps);

                DispatchResponse dispatch = liveCrowdService.dispatch(req);
                ctx.lastDispatch = dispatch;
                String summary = String.format(
                        Locale.US,
                        "Dispatched %d task(s) to %d worker(s) via %s (dist=%.2f, cost=%.2f, edges=%d)",
                        dispatch.getDispatchedTaskCount(),
                        dispatch.getTotalAssignedWorkers(),
                        dispatch.getAlgorithm(),
                        dispatch.getTotalTravelDistance(),
                        dispatch.getTotalEstimatedCost(),
                        dispatch.getEdges().size()
                );
                return ok(stepIndex, toolName, args, startNs, summary, dispatch, dispatch.getAlgorithm());
            }

            if ("hybrid_step".equals(toolName)) {
                int steps = Math.max(1, Math.min(MAX_HYBRID_STEPS, (int) longArg(args, "steps", 1L)));
                Long baseSeed = longArgOrNull(args, "seed");
                Boolean autoDispatch = Boolean.valueOf(boolArg(args, "autoDispatch", true));
                Boolean autoEvaluate = Boolean.valueOf(boolArg(args, "autoEvaluate", true));
                String evalMethod = stringArg(args, "evaluationMethod", "truth-discovery");

                int totalMoved = 0;
                int totalSubs = 0;
                int totalDropouts = 0;
                int totalEvaluated = 0;
                HybridStepResponse lastStep = null;
                for (int s = 0; s < steps; s++) {
                    HybridStepRequest req = new HybridStepRequest();
                    if (baseSeed != null) {
                        req.setSeed(Long.valueOf(baseSeed.longValue() + s));
                    }
                    req.setAutoDispatch(autoDispatch);
                    req.setAutoEvaluate(autoEvaluate);
                    req.setEvaluationMethod(evalMethod);
                    lastStep = hybridCrowdService.step(req);
                    totalMoved += lastStep.getMovedWorkers();
                    totalSubs += lastStep.getNewSubmissions();
                    totalDropouts += lastStep.getDropouts();
                    totalEvaluated += lastStep.getEvaluatedTasks();
                }
                if (lastStep != null && lastStep.getSnapshot() != null) {
                    ctx.lastSnapshot = lastStep.getSnapshot();
                }
                String summary = String.format(
                        Locale.US,
                        "Advanced %d hybrid step(s) (now step #%d): moved=%d, submissions=%d, dropouts=%d, evaluated=%d",
                        steps,
                        lastStep == null ? 0 : lastStep.getStepNumber(),
                        totalMoved, totalSubs, totalDropouts, totalEvaluated
                );
                return ok(stepIndex, toolName, args, startNs, summary, lastStep, null);
            }

            if ("configure_privacy".equals(toolName)) {
                PrivacyConfigRequest req = new PrivacyConfigRequest();
                req.setEnabled(Boolean.valueOf(boolArg(args, "enabled", true)));
                Double eps = doubleArgOrNull(args, "epsilon");
                req.setEpsilon(eps != null ? eps : Double.valueOf(0.5));
                Long seed = longArgOrNull(args, "seed");
                if (seed != null) req.setSeed(seed);

                PrivacyConfigResponse cfg = liveCrowdService.updatePrivacyConfig(req);
                String summary = String.format(
                        Locale.US,
                        "Configured Geo-DP privacy: enabled=%s, ε=%.2f, theoretical 2/ε=%.2f, empirical mean=%.2f (%d overlays)",
                        cfg.isEnabled(),
                        cfg.getEpsilon(),
                        cfg.getExpectedPerturbationDistance(),
                        cfg.getMeanPerturbationDistance(),
                        cfg.getOverlays().size()
                );
                return ok(stepIndex, toolName, args, startNs, summary, cfg, null);
            }

            if ("evaluate_incentives".equals(toolName)) {
                IncentiveEvaluateRequest req = new IncentiveEvaluateRequest();
                Double budget = doubleArgOrNull(args, "budgetLimit");
                req.setBudgetLimit(budget != null ? budget : Double.valueOf(60.0));
                if (args.containsKey("useCurrentParticipants")) {
                    req.setUseCurrentParticipants(Boolean.valueOf(boolArg(args, "useCurrentParticipants", true)));
                } else {
                    req.setUseCurrentParticipants(Boolean.valueOf(!liveCrowdService.listParticipants().isEmpty()));
                }
                Integer pCount = intArgOrNull(args, "participantCount");
                if (pCount != null) req.setParticipantCount(pCount);
                Long seed = longArgOrNull(args, "seed");
                if (seed != null) req.setSeed(seed);

                IncentiveEvaluateResponse eval = liveCrowdService.evaluateIncentives(req);
                ctx.lastIncentive = eval;
                int dsicCount = 0;
                for (IncentiveMechanismSummary m : eval.getMechanisms()) {
                    if (m.isIncentiveCompatible()) {
                        dsicCount++;
                    }
                }
                String summary = String.format(
                        Locale.US,
                        "Audited %d incentive mechanisms (%d bidders, budget=%.1f, source=%s): %d/%d DSIC-verified",
                        eval.getMechanisms().size(), eval.getBidderCount(),
                        eval.getBudgetLimit(), eval.getSource(), dsicCount, eval.getMechanisms().size()
                );
                return ok(stepIndex, toolName, args, startNs, summary, eval, null);
            }

            if ("run_benchmark".equals(toolName)) {
                BenchmarkRunRequest req = new BenchmarkRunRequest();
                List<String> algos = stringListArg(args, "algorithms");
                if (!algos.isEmpty()) {
                    req.setAlgorithms(algos);
                }
                String preset = stringArg(args, "preset", "");
                if (!preset.isEmpty()) req.setPreset(preset);
                String dataset = stringArg(args, "dataset", "");
                if (!dataset.isEmpty()) req.setDataset(dataset);
                req.setUseCurrentCanvas(Boolean.valueOf(boolArg(args, "useCurrentCanvas", false)));
                req.setSeed(Long.valueOf(longArg(args, "seed", 42L)));
                Integer seedCount = intArgOrNull(args, "seedCount");
                if (seedCount != null) {
                    req.setSeedCount(Integer.valueOf(Math.max(1, Math.min(5, seedCount.intValue()))));
                }
                req.setEnableReliability(Boolean.valueOf(boolArg(args, "enableReliability", true)));
                req.setEnableNoise(Boolean.valueOf(boolArg(args, "enableNoise", false)));

                BenchmarkRunResponse bench = liveCrowdService.runBenchmark(req);
                ctx.lastBenchmark = bench;
                String winner = selectTopAlgorithm(bench.getResults(),
                        algos.isEmpty() ? "STCorrelatedMTA" : algos.get(0));
                String summary = String.format(
                        Locale.US,
                        "Benchmark on %s (%d algorithm(s), %d seed(s)): top performer = %s",
                        bench.getScenarioName(), bench.getResults().size(),
                        Math.max(1, bench.getSeeds().size()), winner
                );
                return ok(stepIndex, toolName, args, startNs, summary, bench, winner);
            }

            if ("analyze_experiment".equals(toolName)) {
                ExperimentAnalysisRequest req = new ExperimentAnalysisRequest();
                String requestedSource = stringArg(args, "sourceType", "");
                String lang = stringArg(args, "language", ctx.language);
                req.setLanguage(lang);
                String focusMetric = stringArg(args, "focusMetric", "");
                if (!focusMetric.isEmpty()) req.setFocusMetric(focusMetric);
                String title = stringArg(args, "title", "");
                if (!title.isEmpty()) req.setTitle(title);

                Map<String, Object> explicitPayload = mapArgOrNull(args, "payload");
                if (explicitPayload != null && !explicitPayload.isEmpty()) {
                    req.setSourceType(requestedSource);
                    req.setPayload(explicitPayload);
                } else {
                    // Auto-chain prior step output when payload omitted
                    if ((requestedSource.isEmpty() || ExperimentAnalysisEngine.SOURCE_BENCHMARK.equalsIgnoreCase(requestedSource))
                            && ctx.lastBenchmark != null) {
                        req.setSourceType(ExperimentAnalysisEngine.SOURCE_BENCHMARK);
                        req.setPayload(toMap(ctx.lastBenchmark));
                    } else if ((requestedSource.isEmpty() || ExperimentAnalysisEngine.SOURCE_INCENTIVE.equalsIgnoreCase(requestedSource))
                            && ctx.lastIncentive != null) {
                        req.setSourceType(ExperimentAnalysisEngine.SOURCE_INCENTIVE);
                        req.setPayload(toMap(ctx.lastIncentive));
                    } else if (!requestedSource.isEmpty()) {
                        req.setSourceType(requestedSource);
                    } else if (ctx.lastSnapshot != null) {
                        req.setSourceType(ExperimentAnalysisEngine.SOURCE_LIVE_SNAPSHOT);
                        req.setPayload(toMap(ctx.lastSnapshot));
                    } else {
                        req.setSourceType(ExperimentAnalysisEngine.SOURCE_LIVE_SNAPSHOT);
                    }
                }

                ExperimentAnalysisResponse analysis = analysisEngine.analyze(req, false);
                ctx.lastAnalysis = analysis;
                String summary = String.format(
                        Locale.US,
                        "Drafted %s %s paper analysis (%d key findings, %d verified citations)",
                        analysis.getSourceType(),
                        analysis.getLanguage().toUpperCase(Locale.ROOT),
                        analysis.getKeyFindings().size(),
                        analysis.getCitedPapers().size()
                );
                return ok(stepIndex, toolName, args, startNs, summary, analysis, null);
            }

            throw new IllegalArgumentException("Unknown CrowdOS live tool: " + toolName);
        } catch (RuntimeException ex) {
            long durationMs = elapsedMillis(startNs);
            AgentToolStep failedStep = new AgentToolStep(
                    stepIndex, toolName, args, false, "Error: " + ex.getMessage(), durationMs
            );
            return new ToolRunOutcome(failedStep, null, null);
        }
    }

    private ToolRunOutcome ok(
            int stepIndex,
            String toolName,
            Map<String, Object> args,
            long startNs,
            String summary,
            Object rawResult,
            String recommendedAlgo) {
        AgentToolStep step = new AgentToolStep(
                stepIndex, toolName, args, true, summary, elapsedMillis(startNs)
        );
        return new ToolRunOutcome(step, rawResult, recommendedAlgo);
    }

    // -------------------------------------------------------------------------
    // Legacy Single-Step Handlers (100% Backward Compatible)
    // -------------------------------------------------------------------------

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
            if (containsAny(lower, "所有算法", "全部算法", "all algorithms", "all algos")) {
                algos = Collections.singletonList("all");
            } else {
                algos = defaultBenchmarkAlgosForPreset(preset);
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
        } else if (containsAny(lower, "compressive", "sparse", "压缩感知", "稀疏感知", "ccs-ta", "ccs_ta")) {
            recommended = "CCS_TA";
            preset = "CLUSTERED_HOTSPOTS";
            rationale = "Compressive crowdsensing online task allocation (ACM UbiComp 2015) using radial spatial correlation and residual uncertainty to prioritize spatially informative sub-areas under budget constraints.";
        } else if (containsAny(lower, "piggyback", "k-depth", "便车", "icrowd")) {
            recommended = "iCrowd";
            preset = "CAMPUS_MCS";
            rationale = "Near-optimal piggyback crowdsensing task allocation (IEEE TMC 2016) maximizing submodular k-depth probabilistic coverage quality under budget and worker capacity limits.";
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

    // -------------------------------------------------------------------------
    // OpenAI Tool Schemas (11 Tools)
    // -------------------------------------------------------------------------

    private ArrayNode buildOpenAiToolSchemas() {
        ArrayNode tools = objectMapper.createArrayNode();

        tools.add(toolSchema("get_live_snapshot",
                "Read current live CrowdOS system snapshot, fleet counts, tasks, assignments, and privacy state.",
                objectSchema(), Collections.<String>emptyList()));

        tools.add(toolSchema("load_preset",
                "Load a synthetic preset (CAMPUS_MCS, CLUSTERED_HOTSPOTS, MULTI_SKILL, DAG_WORKFLOW, ROBUST_STRESS, HETERO_COLLAB) or dataset sample into the live canvas.",
                propsSchema(
                        propDef("preset", "string", "Scenario preset or built-in dataset ID"),
                        propDef("seed", "integer", "Random seed (default 42)"),
                        propDef("tasks", "integer", "Optional task count override"),
                        propDef("participants", "integer", "Optional participant count override"),
                        propDef("clearExisting", "boolean", "Whether to clear existing live state first (default true)")
                ), Collections.<String>emptyList()));

        tools.add(toolSchema("create_task",
                "Create a new live crowdsensing task (2D grid or real-world WGS84 GPS/campus landmark) with field-ops verification, geofence, form template, watermark, and heterogeneous node constraints.",
                propsSchema(
                        propDef("title", "string", "Task title"),
                        propDef("description", "string", "Detailed natural-language task description for workers"),
                        propDef("landmark", "string", "Optional NWPU campus landmark name (e.g., 长安校区图书馆, 启翔湖, 星天苑, 计算机学院) automatically geocoded to WGS84"),
                        propDef("latitude", "number", "WGS84 latitude in degrees [-90, 90]"),
                        propDef("longitude", "number", "WGS84 longitude in degrees [-180, 180]"),
                        propDef("coordinateMode", "string", "GEO or SIM_GRID"),
                        propDef("geofenceMeters", "number", "Real-world geofence radius in meters (e.g., 250)"),
                        propDef("x", "number", "Logical X coordinate (0..100) for SIM_GRID tasks"),
                        propDef("y", "number", "Logical Y coordinate (0..100) for SIM_GRID tasks"),
                        propDef("radius", "number", "Logical sensing radius for SIM_GRID tasks"),
                        propDef("taskType", "string", "NUMERIC or CATEGORICAL"),
                        propDef("verificationMode", "string", "MANUAL_REVIEW (default for photo/field tasks), TRO_CONSENSUS, or AUTO_RULE"),
                        propDef("openForClaim", "boolean", "Whether workers can self-claim in the public task hall (default true)"),
                        propDef("formTemplateId", "string", "Optional structured collection form template ID"),
                        propDef("requireWatermark", "boolean", "Require GPS/timestamp watermark on submitted photos"),
                        propArrayDef("requiredSkills", "string", "Required skills list (e.g., camera, gps, noise)"),
                        propArrayDef("allowedNodeTypes", "string", "Allowed node types: HUMAN, UAV, VEHICLE"),
                        propDef("minBatteryLevel", "number", "Minimum battery %"),
                        propDef("minSpeed", "number", "Minimum worker speed"),
                        propDef("requiredRange", "number", "Minimum remaining range"),
                        propDef("minReliability", "number", "Minimum reliability (0..1)"),
                        propDef("maxBudget", "number", "Maximum task budget"),
                        propDef("rewardPool", "number", "Task reward pool / bounty"),
                        propDef("minSubmissions", "integer", "Minimum submissions required"),
                        propDef("trueValue", "number", "Optional ground truth value")
                ), Collections.singletonList("title")));

        tools.add(toolSchema("check_available_workers",
                "Check live online workers (human vs virtual) and compute exact eligible worker count, names, distances, and ineligible reasons for a given taskId or ad-hoc skills/location filters.",
                propsSchema(
                        propDef("taskId", "string", "Optional task ID to evaluate exact worker eligibility against"),
                        propArrayDef("requiredSkills", "string", "Optional ad-hoc required skills filter when taskId is omitted"),
                        propArrayDef("allowedNodeTypes", "string", "Optional ad-hoc allowed node types (HUMAN, UAV, VEHICLE)"),
                        propDef("landmark", "string", "Optional campus landmark for ad-hoc proximity check"),
                        propDef("latitude", "number", "Optional WGS84 latitude for ad-hoc proximity check"),
                        propDef("longitude", "number", "Optional WGS84 longitude for ad-hoc proximity check"),
                        propDef("geofenceMeters", "number", "Optional geofence meters for ad-hoc proximity check"),
                        propDef("includeVirtual", "boolean", "Whether to include virtual workers in eligible count (default true)")
                ), Collections.<String>emptyList()));

        tools.add(toolSchema("spawn_workers",
                "Spawn virtual crowd workers (HUMAN, UAV, VEHICLE, or MIXED) onto the live canvas.",
                propsSchema(
                        propDef("count", "integer", "Number of virtual workers to spawn (1..100)"),
                        propDef("nodeType", "string", "HUMAN, UAV, VEHICLE, or MIXED"),
                        propDef("maliciousRatio", "number", "Fraction of malicious workers (0..1)"),
                        propDef("minReliability", "number", "Minimum worker reliability"),
                        propDef("maxReliability", "number", "Maximum worker reliability"),
                        propDef("seed", "integer", "Optional random seed")
                ), Collections.<String>emptyList()));

        tools.add(toolSchema("select_algorithm",
                "Switch the active CrowdKernel scheduling algorithm.",
                propsSchema(
                        propDef("algorithm", "string", "Registered algorithm name (e.g., HeteroCollab, RobustTA, STCorrelatedMTA, CCS_TA, iCrowd, PrivacyTruthfulAuction, StackelbergIncentive)")
                ), Collections.singletonList("algorithm")));

        tools.add(toolSchema("dispatch_tasks",
                "Dispatch ready or selected live tasks to available workers using the active or specified algorithm.",
                propsSchema(
                        propDef("algorithm", "string", "Optional algorithm override"),
                        propArrayDef("taskIds", "string", "Optional list of specific task IDs"),
                        propDef("privacyEpsilon", "number", "Optional Geo-DP epsilon override for this dispatch")
                ), Collections.<String>emptyList()));

        tools.add(toolSchema("hybrid_step",
                "Advance the hybrid crowd simulation by 1..5 discrete steps (mobility, submissions, TRO evaluation).",
                propsSchema(
                        propDef("steps", "integer", "Number of steps to advance (1..5, default 1)"),
                        propDef("seed", "integer", "Optional base seed"),
                        propDef("autoDispatch", "boolean", "Auto-dispatch ready tasks each step"),
                        propDef("autoEvaluate", "boolean", "Auto-run TRO evaluation when submissions suffice"),
                        propDef("evaluationMethod", "string", "truth-discovery, majority, or outlier-mean")
                ), Collections.<String>emptyList()));

        tools.add(toolSchema("configure_privacy",
                "Enable, disable, or tune live Geo-Indistinguishability (Geo-DP) location privacy.",
                propsSchema(
                        propDef("enabled", "boolean", "Whether Geo-DP perturbation is enabled"),
                        propDef("epsilon", "number", "Privacy budget epsilon > 0 (smaller = stronger privacy)"),
                        propDef("seed", "integer", "Optional deterministic noise seed")
                ), Collections.<String>emptyList()));

        tools.add(toolSchema("evaluate_incentives",
                "Run game-theoretic IR and DSIC truthfulness audit comparing StackelbergIncentive, PrivacyTruthfulAuction, and FirstPriceBaseline.",
                propsSchema(
                        propDef("budgetLimit", "number", "Platform budget limit (default 60.0)"),
                        propDef("useCurrentParticipants", "boolean", "Use live participants when available"),
                        propDef("participantCount", "integer", "Synthetic bidder count when not using live participants"),
                        propDef("seed", "integer", "Optional random seed")
                ), Collections.<String>emptyList()));

        tools.add(toolSchema("run_benchmark",
                "Run multi-algorithm benchmark on a preset, built-in dataset sample, or current live canvas.",
                propsSchema(
                        propArrayDef("algorithms", "string", "Algorithm names (or ['all'])"),
                        propDef("preset", "string", "Scenario preset"),
                        propDef("dataset", "string", "Optional built-in dataset sample ID"),
                        propDef("useCurrentCanvas", "boolean", "Benchmark current live canvas"),
                        propDef("seed", "integer", "Base seed"),
                        propDef("seedCount", "integer", "Number of seeds (1..5)"),
                        propDef("enableReliability", "boolean", "Enable worker dropout reliability simulation"),
                        propDef("enableNoise", "boolean", "Enable malicious noise & TRO truth evaluation")
                ), Collections.<String>emptyList()));

        tools.add(toolSchema("analyze_experiment",
                "Draft publication-ready CN/EN paper conclusions, LaTeX discussion snippet, and verified @PaperReference citations from a prior step or live state.",
                propsSchema(
                        propDef("sourceType", "string", "BENCHMARK, SWEEP, INCENTIVE, PRIVACY_TRADEOFF, or LIVE_SNAPSHOT"),
                        propDef("language", "string", "zh or en"),
                        propDef("focusMetric", "string", "Optional primary metric (e.g. completionRate, totalTravelDistance)"),
                        propDef("title", "string", "Optional custom report title")
                ), Collections.<String>emptyList()));

        return tools;
    }

    private ObjectNode toolSchema(String name, String description, ObjectNode properties, List<String> required) {
        ObjectNode tool = objectMapper.createObjectNode();
        tool.put("type", "function");
        ObjectNode fn = objectMapper.createObjectNode();
        fn.put("name", name);
        fn.put("description", description);
        ObjectNode params = objectMapper.createObjectNode();
        params.put("type", "object");
        params.set("properties", properties);
        if (required != null && !required.isEmpty()) {
            ArrayNode reqArr = objectMapper.createArrayNode();
            for (String r : required) {
                reqArr.add(r);
            }
            params.set("required", reqArr);
        }
        fn.set("parameters", params);
        tool.set("function", fn);
        return tool;
    }

    private ObjectNode objectSchema() {
        return objectMapper.createObjectNode();
    }

    private ObjectNode propsSchema(PropEntry... entries) {
        ObjectNode props = objectMapper.createObjectNode();
        for (PropEntry e : entries) {
            props.set(e.name, e.schema);
        }
        return props;
    }

    private PropEntry propDef(String name, String type, String desc) {
        ObjectNode s = objectMapper.createObjectNode();
        s.put("type", type);
        s.put("description", desc);
        return new PropEntry(name, s);
    }

    private PropEntry propArrayDef(String name, String itemType, String desc) {
        ObjectNode s = objectMapper.createObjectNode();
        s.put("type", "array");
        ObjectNode items = objectMapper.createObjectNode();
        items.put("type", itemType);
        s.set("items", items);
        s.put("description", desc);
        return new PropEntry(name, s);
    }

    // -------------------------------------------------------------------------
    // Summary & Result Sanitization Helpers
    // -------------------------------------------------------------------------

    private String serializeToolResultForLlm(ToolRunOutcome outcome) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("toolName", outcome.step.getToolName());
        envelope.put("success", Boolean.valueOf(outcome.step.isSuccess()));
        envelope.put("summary", outcome.step.getSummary());
        if (outcome.rawResult != null) {
            envelope.put("data", sanitizeResultForLlm(outcome.rawResult));
        }
        try {
            String json = objectMapper.writeValueAsString(envelope);
            if (json.length() > MAX_TOOL_JSON_CHARS) {
                return json.substring(0, MAX_TOOL_JSON_CHARS) + "...(truncated)";
            }
            return json;
        } catch (IOException ex) {
            return "{\"success\":" + outcome.step.isSuccess() + ",\"summary\":" + quoteJson(outcome.step.getSummary()) + "}";
        }
    }

    private Object sanitizeResultForLlm(Object raw) {
        JsonNode node = objectMapper.valueToTree(raw);
        return stripBulkyFields(node);
    }

    private JsonNode stripBulkyFields(JsonNode node) {
        if (node == null || node.isNull()) {
            return node;
        }
        if (node.isObject()) {
            ObjectNode copy = objectMapper.createObjectNode();
            java.util.Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> e = fields.next();
                String key = e.getKey();
                if ("svg".equals(key) || "svgByMetric".equals(key) || "latexByMetric".equals(key)
                        || "csv".equals(key) || "bibtex".equals(key) || "dataBase64".equals(key)) {
                    copy.put(key, "[omitted for brevity]");
                    continue;
                }
                if ("markdown".equals(key) || "latex".equals(key) || "markdownReport".equals(key)) {
                    String txt = e.getValue().asText("");
                    copy.put(key, txt.length() > 800 ? (txt.substring(0, 800) + "...[truncated]") : txt);
                    continue;
                }
                copy.set(key, stripBulkyFields(e.getValue()));
            }
            return copy;
        }
        if (node.isArray()) {
            ArrayNode arr = objectMapper.createArrayNode();
            int limit = Math.min(node.size(), 25);
            for (int i = 0; i < limit; i++) {
                arr.add(stripBulkyFields(node.get(i)));
            }
            if (node.size() > limit) {
                arr.add("...(" + (node.size() - limit) + " more items)");
            }
            return arr;
        }
        return node;
    }

    private String buildWorkflowSummaryReply(
            String language,
            List<AgentToolStep> steps,
            ToolExecutionContext ctx,
            boolean stateChanged) {
        boolean zh = "zh".equals(language);
        StringBuilder sb = new StringBuilder();
        if (zh) {
            sb.append("已完成 ").append(steps.size()).append(" 步实景工作流");
            if (stateChanged) {
                sb.append("（已实时更新画布状态）");
            }
            sb.append("：\n");
        } else {
            sb.append("Completed ").append(steps.size()).append("-step live workflow");
            if (stateChanged) {
                sb.append(" (live canvas updated)");
            }
            sb.append(":\n");
        }

        for (AgentToolStep step : steps) {
            sb.append(step.getStepIndex()).append(". [")
                    .append(step.getToolName()).append("] ")
                    .append(step.isSuccess() ? "OK" : "FAILED")
                    .append(" (").append(step.getDurationMs()).append("ms) - ")
                    .append(step.getSummary()).append('\n');
        }

        if (ctx.lastWorkerAvailability != null) {
            sb.append('\n').append(formatWorkerAvailabilityBlock(language, ctx));
        }
        if (ctx.lastAnalysis != null) {
            sb.append('\n').append(formatAnalysisReply(ctx.lastAnalysis));
        } else if (ctx.lastIncentive != null && !ctx.lastIncentive.getMechanisms().isEmpty()) {
            sb.append('\n').append(zh ? "激励审计摘要：" : "Incentive Audit Summary: ");
            for (IncentiveMechanismSummary m : ctx.lastIncentive.getMechanisms()) {
                sb.append(String.format(
                        Locale.US,
                        "\n- %s: IR=%.0f%%, maxRegret=%.4f, DSIC=%s, platformUtil=%.2f",
                        m.getMechanismName(),
                        m.getIrSatisfactionRate() * 100.0,
                        m.getMaxTruthfulnessRegret(),
                        m.isIncentiveCompatible(),
                        m.getPlatformUtility()
                ));
            }
        }
        return sb.toString().trim();
    }

    private String formatAnalysisReply(ExperimentAnalysisResponse analysis) {
        boolean zh = "zh".equals(analysis.getLanguage());
        StringBuilder sb = new StringBuilder();
        sb.append(zh ? "【实验结论摘要】" : "[Executive Summary] ").append(analysis.getExecutiveSummary());
        if (!analysis.getKeyFindings().isEmpty()) {
            sb.append('\n').append(zh ? "【关键发现】" : "[Key Findings]");
            for (int i = 0; i < analysis.getKeyFindings().size(); i++) {
                sb.append('\n').append(i + 1).append(". ").append(analysis.getKeyFindings().get(i));
            }
        }
        if (analysis.getLatexDiscussionSnippet() != null && !analysis.getLatexDiscussionSnippet().isEmpty()) {
            sb.append('\n').append(zh ? "【LaTeX 讨论片段】\n" : "[LaTeX Discussion Snippet]\n")
                    .append(analysis.getLatexDiscussionSnippet());
        }
        return sb.toString();
    }

    private String buildOfflineHelp() {
        String activeAlgo = liveCrowdService.getActiveAlgorithm().getActiveAlgorithm();
        AlgorithmMetadata meta = liveCrowdService.getActiveAlgorithm().getMetadata();
        return "CrowdOS 2.0 AI Assistant (Active Algorithm: " + activeAlgo
                + (meta != null && meta.hasPaperReference() ? (" [" + meta.getVenue() + " " + meta.getYear() + "]") : "")
                + ")\nSupported commands (EN/CN, single-step & multi-step workflows):\n"
                + "  - Multi-step HMT workflow: \"加载异构场景并切换 HeteroCollab 派单推进 2 步并评估激励\"\n"
                + "  - Privacy + Task + Dispatch: \"开启 Geo-DP ε=0.5 创建空中巡检任务并派单\"\n"
                + "  - Benchmark + Paper Analysis: \"对比所有算法并生成论文中文分析\"\n"
                + "  - Recommend algorithm: \"推荐抗工人爽约的顶刊算法\" / \"推荐人机物异构无人机调度算法\"\n"
                + "  - System summary: \"总结当前系统状态\" / \"show system snapshot\"";
    }

    // -------------------------------------------------------------------------
    // Intent Detection & Parameter Extraction Helpers
    // -------------------------------------------------------------------------

    private static boolean matchesLoadPreset(String lower) {
        if (containsAny(lower, "load preset", "加载预设", "加载场景", "载入预设", "载入场景",
                "加载异构", "载入异构", "加载校园", "载入校园", "加载鲁棒", "加载多技能", "加载热点",
                "load hetero", "load campus", "load robust", "load dag", "load multi-skill", "load hotspot")) {
            return true;
        }
        return containsAny(lower, "preset", "预设", "场景")
                && containsAny(lower, "load", "加载", "初始化", "导入", "载入");
    }

    private static boolean matchesConfigurePrivacy(String lower) {
        if (containsAny(lower, "开启 geo-dp", "开启geo-dp", "启用 geo-dp", "启用geo-dp", "打开 geo-dp",
                "关闭 geo-dp", "关闭geo-dp", "禁用geo-dp", "开启隐私", "启用隐私", "开启差分隐私", "关闭隐私", "配置隐私",
                "enable geo-dp", "disable geo-dp", "configure privacy", "set privacy", "enable privacy",
                "disable privacy", "turn on geo-dp", "turn off geo-dp", "geo-dp ε", "geo-dp epsilon", "geodp")) {
            return true;
        }
        return containsAny(lower, "geo-dp", "差分隐私", "隐私保护", "位置隐私")
                && containsAny(lower, "开启", "启用", "打开", "关闭", "禁用", "设置", "配置",
                "enable", "disable", "set", "configure", "ε", "epsilon");
    }

    private static boolean matchesSpawnWorkers(String lower) {
        return containsAny(lower, "spawn", "注入工人", "注入虚拟", "生成工人", "生成虚拟",
                "添加工人", "新增工人", "投放工人", "增派工人", "投放无人机", "生成无人机", "添加无人机", "注入无人机",
                "add workers", "add uav", "add vehicle");
    }

    private static boolean matchesCreateTask(String lower) {
        if (containsAny(lower, "create task", "create a task", "create an", "new task", "publish task", "add task",
                "创建任务", "新建任务", "发布任务", "添加任务", "创建一个", "新建一个", "创建空中", "创建无人机",
                "创建车载", "创建巡检", "创建感知", "建空中任务", "建任务", "发布空中", "发布巡检")) {
            return true;
        }
        return containsAny(lower, "创建", "新建", "发布") && containsAny(lower, "任务", "task");
    }

    private static boolean matchesPlainLanguageIssueTask(String lower) {
        if (matchesDiagnoseDispatch(lower) || isCrowdBotGuideQuestion(lower)) {
            return false;
        }
        boolean hasIssueVerb = containsAny(lower,
                "下发一个", "下发一项", "下发个", "发一个", "发一项", "发个", "发起一个", "布置一个", "安排一个",
                "帮我发", "给我发", "我想发", "帮我下发", "给我下发", "自动下发",
                "issue a task", "post a task", "send a task", "create and dispatch", "dispatch a task");
        if (!hasIssueVerb) {
            return false;
        }
        return containsAny(lower, "任务", "拍照", "照片", "采集", "巡检", "检测", "监测", "调查", "积水", "噪音",
                "奖励", "赏金", "元", "图书馆", "启翔湖", "星天苑", "云天苑", "海天苑", "计算机学院", "教学", "东门", "南门", "长安校区",
                "task", "photo", "collect", "inspect", "reward", "campus");
    }

    private static boolean matchesCheckAvailableWorkers(String lower) {
        if (matchesDiagnoseDispatch(lower)) {
            return false;
        }
        return containsAny(lower,
                "可用工人", "可用人数", "工人数", "几个工人", "多少工人", "哪些工人", "有多少工人", "有几个工人",
                "谁能接", "有人能接", "可接单工人", "在线工人", "查工人", "查询工人",
                "check_available_workers", "available worker", "eligible worker", "how many worker", "who can take");
    }

    private static boolean matchesSelectAlgorithm(String lower) {
        return containsAny(lower, "切换", "选择算法", "改用", "设为", "select_algorithm",
                "select algorithm", "select ", "switch to", "switch algorithm", "set algorithm", "use algorithm");
    }

    private static boolean matchesDiagnoseDispatch(String lower) {
        return containsAny(lower,
                "为什么派不出单", "派不出单", "诊断派单", "派单失败", "为什么没派", "派单诊断",
                "why unassigned", "diagnose dispatch", "dispatch diagnostic", "cannot dispatch", "why not assigned");
    }

    private AgentChatResponse handleDiagnoseDispatch(String selectedTaskId, String language) {
        long startNs = System.nanoTime();
        List<UnassignedDiagnostic> diagnostics;
        if (liveCrowdService instanceof LiveCrowdServiceImpl) {
            diagnostics = ((LiveCrowdServiceImpl) liveCrowdService).diagnoseUnassignedTasks(selectedTaskId);
        } else {
            diagnostics = Collections.emptyList();
        }
        SystemHealthResponse h = liveCrowdService.getHealth();
        boolean zh = "zh".equals(language);

        StringBuilder sb = new StringBuilder();
        if (diagnostics.isEmpty()) {
            if (h.getTotalTasks() == 0) {
                sb.append(zh
                        ? "当前画布还没有待派发的任务。请先在实景工作台第 1 步点击地图「发布任务」，再让真人扫码上线或点击「一键派单」。"
                        : "There are currently no pending tasks on the canvas. Create a task first, ensure workers are online, and then dispatch.");
            } else {
                sb.append(zh
                        ? "当前所有任务均已处于派发中或已完成状态（总任务 " + h.getTotalTasks() + "，在线工人 "
                        + h.getOnlineParticipants() + "）。如需补充指定真人，可使用任务卡片上的「手动指定派单」。"
                        : "All current tasks are already assigned or completed (tasks=" + h.getTotalTasks()
                        + ", onlineWorkers=" + h.getOnlineParticipants() + ").");
            }
        } else {
            sb.append(zh
                    ? "🔍 CrowdBot 实时派单诊断（当前待派任务 " + diagnostics.size() + " 项，在线工人 "
                    + h.getOnlineParticipants() + " 人）：\n"
                    : "CrowdBot Live Dispatch Diagnostics (" + diagnostics.size() + " pending task(s), "
                    + h.getOnlineParticipants() + " online worker(s)):\n");
            for (UnassignedDiagnostic d : diagnostics) {
                sb.append("\n• 任务 ").append(d.getTaskId()).append("「").append(d.getTaskTitle()).append("」 -> [")
                        .append(d.getReasonCode()).append("]\n  ").append(d.getSummary());
                int shown = 0;
                for (CandidateCheckDetail cd : d.getCandidateDetails()) {
                    if (!cd.isEligible() && shown < 4) {
                        sb.append("\n  - ").append(cd.getParticipantName()).append(" (").append(cd.getParticipantId())
                                .append("): ").append(String.join("; ", cd.getReasons()));
                        shown++;
                    }
                }
                sb.append("\n  👉 ").append(actionableFixHint(d.getReasonCode(), zh));
            }
        }

        Map<String, Object> args = new LinkedHashMap<>();
        if (selectedTaskId != null && !selectedTaskId.isEmpty()) {
            args.put("selectedTaskId", selectedTaskId);
        }
        AgentToolStep step = new AgentToolStep(
                1, "diagnose_dispatch", args, true,
                "Diagnosed " + diagnostics.size() + " pending task(s)",
                elapsedMillis(startNs)
        );
        AgentChatResponse response = new AgentChatResponse();
        response.setReply(sb.toString());
        response.setToolUsed("diagnose_dispatch");
        response.setRecommendedAlgorithm(h.getActiveAlgorithm());
        response.setActionResult(diagnostics);
        response.setToolSteps(Collections.singletonList(step));
        response.setStateChanged(false);
        response.setUsedLlm(false);
        response.setMode(MODE_OFFLINE_SINGLE);
        return response;
    }

    private static String actionableFixHint(String reasonCode, boolean zh) {
        if ("NO_WORKERS_ONLINE".equals(reasonCode)) {
            return zh
                    ? "建议：让真人用手机扫描右侧「采集端二维码」打开 /worker 上线，或在科研工作区投放虚拟工人。"
                    : "Fix: Have human workers scan the /worker QR code to come online, or spawn virtual workers.";
        }
        if ("MISSING_SKILLS".equals(reasonCode)) {
            return zh
                    ? "建议：检查工人技能标签是否涵盖任务要求（如 camera/gps），或使用「👤 手动指定派单」强制指派给指定真人。"
                    : "Fix: Update worker skills to match requiredSkills, or use Manual Assign (force=true).";
        }
        if ("OUT_OF_RANGE".equals(reasonCode)) {
            return zh
                    ? "建议：增大任务采集半径，或让真人移动到任务附近 / 使用「👤 手动指定派单」。"
                    : "Fix: Increase task radius, move workers closer, or use Manual Assign.";
        }
        if ("LOW_RELIABILITY".equals(reasonCode)) {
            return zh
                    ? "建议：降低任务 minReliability 门槛，或让工人先完成简单任务提升信誉/可靠度。"
                    : "Fix: Lower task minReliability or use Manual Assign.";
        }
        if ("EXCEEDS_BUDGET".equals(reasonCode)) {
            return zh
                    ? "建议：提高任务 maxBudget 预算上限，或降低工人报价。"
                    : "Fix: Increase task maxBudget or lower worker bidCost.";
        }
        if ("NODE_TYPE_MISMATCH".equals(reasonCode)) {
            return zh
                    ? "建议：确认任务 allowedNodeTypes（HUMAN/UAV/VEHICLE）与在线节点类型一致。"
                    : "Fix: Align task allowedNodeTypes with online participant node types.";
        }
        if ("LOW_BATTERY".equals(reasonCode)) {
            return zh
                    ? "建议：对低电量 UAV/车载节点执行「充电」接口 (/recharge) 后重新派单。"
                    : "Fix: Recharge depleted UAV/VEHICLE nodes via /recharge and re-dispatch.";
        }
        if ("DEPENDENCY_UNMET".equals(reasonCode)) {
            return zh
                    ? "建议：先完成前置依赖任务的采集与结单，再派发本任务。"
                    : "Fix: Complete and settle predecessor dependency tasks first.";
        }
        return zh
                ? "建议：可使用「👤 手动指定派单」直接指派，或开放「任务大厅」让真人主动抢单。"
                : "Fix: Use Manual Assign or leave openForClaim=true so workers can self-claim.";
    }

    private static boolean isCrowdBotGuideQuestion(String lower) {
        return containsAny(lower, "怎么", "如何", "区别", "怎么选", "是什么", "还在吗", "新手", "指南",
                "常见问题", "3步", "3 步", "how to", "difference", "getting started", "onboarding", "guide");
    }

    private AgentChatResponse tryHandleCrowdBotGuide(String lower, String workspaceMode, String language) {
        boolean zh = "zh".equals(language);
        String reply = null;

        if (containsAny(lower, "人工审核", "真值发现", "验收模式", "verification mode", "manual review")
                && containsAny(lower, "区别", "怎么选", "对比", "说明", "介绍", "哪个", "difference", "vs", "mode")) {
            reply = zh
                    ? "📋 CrowdOS 2.1 三档验收模式对比：\n"
                    + "1. 【人工审核 MANUAL_REVIEW】（实景拍照/巡检默认）：工人提交后进入「待审核 PENDING_REVIEW」，绝不自动关单发奖；系统自动标注上报点距任务点距离（超半径标红），管理员逐份点 ✅通过 或 ❌驳回（附原因+扣信誉+退回重采），审完后单独点击「结单发奖」。\n"
                    + "2. 【群体真值发现 TRO_CONSENSUS】（多人数值/分类采集）：收集多人读数后，点击「🔬 试算真值 (previewOnly=true)」仅预览估计真值与异常工人，不强行关单；确认无误后再点「结单发奖」。\n"
                    + "3. 【规则自动通过 AUTO_RULE】：达标自动接收，适合无需人工复核的常规遥测。"
                    : "CrowdOS 2.1 offers 3 verification modes: MANUAL_REVIEW (pending human review, approve/reject with reasons & distance warnings, explicit settle), TRO_CONSENSUS (multi-worker truth discovery with safe previewOnly=true dry-run before settle), and AUTO_RULE.";
        } else if (containsAny(lower, "怎么归档", "场次归档", "归档", "历史记录", "重置会丢", "照片还在", "信誉还在", "archive campaign")) {
            reply = zh
                    ? "📦 场次归档与持久存储指南：\n"
                    + "1. 默认采用嵌入式 H2 文件库（Schema v3）+ 独立磁盘目录 ${storageDir}/media/ 落盘保存原图，服务重启自动恢复。\n"
                    + "2. 切勿误用「科研清空重置」来结束一轮实采——请点击实景工作台顶部的「📦 归档当前场次，开启新场次」：\n"
                    + "   • 当前所有任务、现场照片、逐份审核记录与科研实验结果都会永久封存到历史场次列表，随时可回看；\n"
                    + "   • 默认勾选「保留真人档案」，真人采集员的累计信誉分、累计收益与技能标签会跨场次永久继承！"
                    : "Use 'Archive & Start New Campaign' (POST /api/v1/campaigns/archive-and-new): all tasks, disk photos, review records, and experiment runs are permanently archived in H2 while human worker profiles, cumulative credibility, and rewards carry over across campaigns.";
        } else if (containsAny(lower, "手动指派", "指派给", "直接派给") && containsAny(lower, "怎么", "如何", "真人")) {
            reply = zh
                    ? "👤 手动指派真人操作步骤：\n"
                    + "1. 先让采集员通过右上角「📷 扫码邀请真人」或打开 `/worker` 注册上线；\n"
                    + "2. 在「📋 任务发布与派单」列表中找到目标任务，或在自动派单诊断卡片中点击「👤 仍手动指派给指定真人」；\n"
                    + "3. 勾选一位或多位在线真人（默认开启「强制指派」，可跳过技能/半径严格限制），点击「✅ 确认指派」即可实时推送到对方手机端「📋 我的任务」待确认列表！"
                    : "Click 'Manual Assign' on any task card or inside the Unassigned Diagnostics banner, select online human worker(s) (with Force Assign enabled if bypassing skill/radius constraints), and confirm to push directly to their /worker inbox.";
        } else if (containsAny(lower, "拍照", "真人", "发任务", "新手", "3步", "3 步", "怎么用", "操作指南", "快速上手", "常见问题",
                "how to assign", "getting started", "onboarding", "guide")) {
            reply = buildWorkspaceWelcome(workspaceMode);
        }

        if (reply == null) {
            return null;
        }
        AgentToolStep step = new AgentToolStep(1, "crowdbot_guide",
                Collections.<String, Object>singletonMap("workspaceMode", workspaceMode),
                true, "Provided contextual CrowdBot guidance for " + workspaceMode, 0L);
        AgentChatResponse resp = new AgentChatResponse();
        resp.setReply(reply);
        resp.setToolUsed("crowdbot_guide");
        resp.setRecommendedAlgorithm(liveCrowdService.getActiveAlgorithm().getActiveAlgorithm());
        resp.setToolSteps(Collections.singletonList(step));
        resp.setStateChanged(false);
        resp.setUsedLlm(false);
        resp.setMode(MODE_OFFLINE_SINGLE);
        return resp;
    }

    private String buildWorkspaceWelcome(String workspaceMode) {
        if ("RESEARCH".equals(workspaceMode)) {
            return "🔬 欢迎来到【科研实验平台】！快速指引：\n"
                    + "1. 在左侧加载 6 种合成预设或导入 GeoLife/Foursquare/Taxi 真实数据集；\n"
                    + "2. 运行 15 算法多种子横评与 6 维参数扫参，一键导出 IEEE LaTeX / BibTeX / SVG；\n"
                    + "3. 可体验 Geo-DP 位置隐私权衡与 Stackelberg IR/DSIC 博弈审计；\n"
                    + "4. 所有实验自动留档至「实验历史」并可随时让我生成论文中英文结论分析！";
        }
        if ("WORKER".equals(workspaceMode)) {
            return "📱 欢迎使用【真人采集端 /worker】！三步完成实采：\n"
                    + "1. 填写昵称并选择技能（如拍照、GPS）点击上线，初始信誉 60 分且跨场次永久保留；\n"
                    + "2. 在「📢 公开任务大厅」主动抢单，或对管理员指派的任务点击「确认接单 / 拒单」；\n"
                    + "3. 拍照/录入数值并提交，实时查看管理员审核结果（通过/驳回原因）与累计收益！";
        }
        return "📍 欢迎来到【实景采集工作台】！给真人发任务只需 4 步：\n"
                + "1. 【发任务 & 扫码接入】：在地图点击选点发布任务（拍照类默认「人工审核」），让真人扫码打开 /worker 上线；\n"
                + "2. 【派单或手动指派】：点「一键派单」（未派出会自动显示原因诊断），或点「👤 手动指派」直接派给指定真人，也可开放「公开任务大厅」让真人主动抢单；\n"
                + "3. 【实时追踪与审核】：查看原图与异地距离提示，逐份点 ✅通过 或 ❌驳回（附原因退回重采），审完点「结单发奖」；\n"
                + "4. 【场次归档】：结束本轮采集点「📦 归档当前场次，开启新场次」，历史照片与真人累计信誉永久保留！";
    }

    private static String normalizeWorkspaceMode(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "FIELD_OPS";
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if ("RESEARCH".equals(upper) || "WORKER".equals(upper) || "FIELD_OPS".equals(upper)) {
            return upper;
        }
        return "FIELD_OPS";
    }

    private static boolean matchesDispatch(String lower) {
        if (matchesDiagnoseDispatch(lower)) {
            return false;
        }
        return containsAny(lower, "dispatch", "派单", "一键派单", "分配任务", "调度任务", "开始调度", "执行派单",
                "并派单", "再派单", "直接下发", "自动下发", "并下发", "下发任务", "派出去");
    }

    private static boolean matchesHybridStep(String lower) {
        return containsAny(lower, "hybrid_step", "hybrid step", "推进", "步进", "仿真步", "模拟运行",
                "advance ", "step simulation", "run step", "steps")
                || STEPS_PATTERN_1.matcher(lower).find()
                || STEPS_PATTERN_2.matcher(lower).find();
    }

    private static boolean matchesEvaluateIncentives(String lower) {
        return containsAny(lower, "evaluate_incentives", "evaluate incentive", "audit incentive",
                "incentive audit", "incentive evaluation", "评估激励", "激励评估", "审计激励", "激励审计",
                "真实性审计", "博弈审计", "博弈激励审计", "检查激励", "核验激励");
    }

    private static boolean matchesBenchmark(String lower) {
        return containsAny(lower, "benchmark", "run_benchmark", "对比", "横评", "基准", "评测", "compare", "跑个实验", "仿真对比");
    }

    private static boolean matchesAnalyzeExperiment(String lower) {
        return containsAny(lower, "analyze_experiment", "analyze experiment", "paper analysis", "paper conclusion",
                "draft conclusion", "latex discussion", "生成论文", "生成中文论文", "生成英文论文", "论文分析",
                "论文结论", "论文解读", "论文中文分析", "论文英文分析", "解读实验", "实验结论", "解读当前",
                "解读运行状态", "解读状态", "生成分析报告", "生成中文分析", "生成英文分析",
                "generate analysis", "analyze results", "write discussion", "summarize experiment", "中文分析", "英文分析");
    }

    private static boolean isLegacySingleAction(String toolName) {
        return "load_preset".equals(toolName)
                || "dispatch_tasks".equals(toolName)
                || "run_benchmark".equals(toolName);
    }

    private static String mapLegacyToolToStepName(String legacyTool) {
        if ("system_snapshot".equals(legacyTool)) {
            return "get_live_snapshot";
        }
        return legacyTool == null ? "help" : legacyTool;
    }

    private Map<String, Object> buildCreateTaskArgsFromPrompt(String prompt, String language) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        Map<String, Object> args = new LinkedHashMap<>();

        CampusLandmark landmark = resolveLandmark(prompt);
        String title = null;
        Matcher qm = QUOTED_TITLE_PATTERN.matcher(prompt);
        if (qm.find()) {
            title = qm.group(1).trim();
        } else {
            Matcher plainM = CN_PLAIN_TASK_TITLE_PATTERN.matcher(prompt);
            if (plainM.find()) {
                title = cleanExtractedTitle(plainM.group(1));
            }
            if (title == null || title.isEmpty()) {
                Matcher cnm = CN_TASK_TITLE_PATTERN.matcher(prompt);
                if (cnm.find()) {
                    title = cnm.group(1).trim();
                }
            }
        }
        if (title == null || title.isEmpty()) {
            if (containsAny(lower, "空中", "无人机", "uav", "drone", "aerial")) {
                title = "zh".equals(language) ? "空中巡检任务" : "Aerial UAV Inspection Task";
            } else if (containsAny(lower, "车载", "车辆", "vehicle", "car")) {
                title = "zh".equals(language) ? "车载道路巡检任务" : "Vehicular Road Sensing Task";
            } else if (landmark != null) {
                String actionLabel = containsAny(lower, "拍照", "照片", "实拍", "photo", "camera")
                        ? ("zh".equals(language) ? "实景拍照采集任务" : "Field Photo Task")
                        : ("zh".equals(language) ? "现场感知采集任务" : "Field Sensing Task");
                title = ("zh".equals(language) ? landmark.cnName : landmark.enName) + " " + actionLabel;
            } else {
                title = "zh".equals(language) ? "实时群智感知任务" : "Live Crowdsensing Task";
            }
        }
        args.put("title", title);
        args.put("description", abbreviate(prompt, 240));

        // 1. Parse coordinates: explicit lat/lng > NWPU landmark > explicit (x, y) > default (50, 50)
        double[] explicitLatLng = extractLatLng(prompt);
        if (explicitLatLng != null) {
            args.put("latitude", Double.valueOf(explicitLatLng[0]));
            args.put("longitude", Double.valueOf(explicitLatLng[1]));
            args.put("coordinateMode", "GEO");
            Double fence = extractGeofenceMeters(prompt);
            args.put("geofenceMeters", fence != null ? fence : Double.valueOf(250.0));
        } else if (landmark != null) {
            args.put("landmark", landmark.cnName);
            args.put("latitude", Double.valueOf(landmark.latitude));
            args.put("longitude", Double.valueOf(landmark.longitude));
            args.put("coordinateMode", "GEO");
            Double fence = extractGeofenceMeters(prompt);
            args.put("geofenceMeters", fence != null ? fence : Double.valueOf(250.0));
        } else {
            double x = 50.0;
            double y = 50.0;
            Matcher xy = COORD_XY_PATTERN.matcher(prompt);
            if (xy.find()) {
                x = parseDoubleSafe(xy.group(1), 50.0);
                y = parseDoubleSafe(xy.group(2), 50.0);
            } else {
                Matcher pair = COORD_PAIR_PATTERN.matcher(prompt);
                if (pair.find()) {
                    x = parseDoubleSafe(pair.group(1), 50.0);
                    y = parseDoubleSafe(pair.group(2), 50.0);
                }
            }
            args.put("x", Double.valueOf(x));
            args.put("y", Double.valueOf(y));
            args.put("radius", Double.valueOf(30.0));
        }

        // 2. Reward & submission count
        Double parsedReward = extractReward(prompt);
        args.put("rewardPool", parsedReward != null ? parsedReward : Double.valueOf(80.0));
        Integer parsedMinSubs = extractMinSubmissions(prompt);

        // 3. Skills, node types, task type, verification mode, watermark, openForClaim
        Set<String> skills = new HashSet<>();
        boolean isPhotoTask = containsAny(lower, "拍照", "照片", "图片", "实拍", "积水", "photo", "camera", "image", "picture");
        boolean isNumericTask = containsAny(lower, "噪音", "分贝", "温度", "空气", "pm2.5", "亮度", "信号", "数值", "读数",
                "noise", "temperature", "numeric", "decibel");

        if (containsAny(lower, "空中", "无人机", "uav", "drone", "aerial")) {
            args.put("allowedNodeTypes", Collections.singletonList("UAV"));
            skills.add("camera");
            skills.add("gps");
            args.put("minBatteryLevel", Double.valueOf(20.0));
        } else if (containsAny(lower, "车载", "车辆", "vehicle", "car")) {
            args.put("allowedNodeTypes", Collections.singletonList("VEHICLE"));
            skills.add("lidar");
            skills.add("gps");
            args.put("minBatteryLevel", Double.valueOf(20.0));
        } else if (isPhotoTask) {
            skills.add(resolveLivePhotoSkillTag(lower));
        }
        if (containsAny(lower, "gps", "定位", "轨迹")) {
            skills.add("gps");
        }
        if (containsAny(lower, "噪音", "分贝", "noise")) {
            skills.add("noise");
        }
        if (!skills.isEmpty()) {
            args.put("requiredSkills", new ArrayList<>(skills));
        }

        if (containsAny(lower, "人工审核", "手动审核", "manual review")) {
            args.put("verificationMode", "MANUAL_REVIEW");
        } else if (containsAny(lower, "真值发现", "tro", "共识", "tro_consensus")) {
            args.put("verificationMode", "TRO_CONSENSUS");
        } else if (containsAny(lower, "自动通过", "自动审核", "auto_rule", "auto rule")) {
            args.put("verificationMode", "AUTO_RULE");
        } else if (isPhotoTask && !isNumericTask) {
            args.put("verificationMode", "MANUAL_REVIEW");
        }

        if (isPhotoTask && !isNumericTask) {
            args.put("taskType", "CATEGORICAL");
            args.put("minSubmissions", parsedMinSubs != null ? parsedMinSubs : Integer.valueOf(1));
        } else {
            args.put("taskType", "NUMERIC");
            args.put("minSubmissions", parsedMinSubs != null ? parsedMinSubs : Integer.valueOf(2));
            args.put("trueValue", Double.valueOf(42.0));
        }

        if (containsAny(lower, "水印", "watermark")) {
            args.put("requireWatermark", Boolean.TRUE);
        }
        if (containsAny(lower, "不开放抢单", "关闭大厅", "禁止抢单", "定向派单", "closed claim")) {
            args.put("openForClaim", Boolean.FALSE);
        } else {
            args.put("openForClaim", Boolean.TRUE);
        }
        return args;
    }

    private Map<String, Object> buildCheckWorkersArgsFromPrompt(String prompt) {
        String lower = prompt.toLowerCase(Locale.ROOT);
        Map<String, Object> args = new LinkedHashMap<>();
        List<String> skills = new ArrayList<>();
        if (containsAny(lower, "拍照", "照片", "photo", "camera")) {
            skills.add(resolveLivePhotoSkillTag(lower));
        }
        if (containsAny(lower, "gps", "定位")) {
            skills.add("gps");
        }
        if (containsAny(lower, "噪音", "分贝", "noise")) {
            skills.add("noise");
        }
        if (!skills.isEmpty()) {
            args.put("requiredSkills", skills);
        }
        if (containsAny(lower, "无人机", "uav", "drone")) {
            args.put("allowedNodeTypes", Collections.singletonList("UAV"));
        } else if (containsAny(lower, "车载", "vehicle", "car")) {
            args.put("allowedNodeTypes", Collections.singletonList("VEHICLE"));
        } else if (containsAny(lower, "真人", "行人", "human")) {
            args.put("allowedNodeTypes", Collections.singletonList("HUMAN"));
        }
        CampusLandmark lm = resolveLandmark(prompt);
        if (lm != null) {
            args.put("landmark", lm.cnName);
            args.put("latitude", Double.valueOf(lm.latitude));
            args.put("longitude", Double.valueOf(lm.longitude));
            Double fence = extractGeofenceMeters(prompt);
            args.put("geofenceMeters", fence != null ? fence : Double.valueOf(250.0));
        }
        return args;
    }

    private ToolRunOutcome executeCheckAvailableWorkers(
            int stepIndex,
            Map<String, Object> args,
            ToolExecutionContext ctx,
            long startNs) {
        String taskId = stringArg(args, "taskId", ctx.lastCreatedTask != null ? ctx.lastCreatedTask.getId() : "");
        boolean includeVirtual = boolArg(args, "includeVirtual", true);

        List<LiveParticipantView> allWorkers = liveCrowdService.listParticipants();
        Map<String, LiveParticipantView> workerById = new LinkedHashMap<>();
        int onlineWorkers = 0;
        int availableWorkers = 0;
        int humanOnline = 0;
        int virtualOnline = 0;
        Map<String, Integer> nodeTypeCounts = new LinkedHashMap<>();
        for (LiveParticipantView w : allWorkers) {
            workerById.put(w.getId(), w);
            boolean online = !"DISABLED".equalsIgnoreCase(w.getStatus());
            if (online) {
                onlineWorkers++;
                if ("HUMAN".equalsIgnoreCase(w.getKind())) {
                    humanOnline++;
                } else {
                    virtualOnline++;
                }
                if ("AVAILABLE".equalsIgnoreCase(w.getStatus()) && w.getBatteryLevel() > 1e-6) {
                    availableWorkers++;
                }
            }
            String nt = w.getNodeType() == null ? "HUMAN" : w.getNodeType();
            Integer prev = nodeTypeCounts.get(nt);
            nodeTypeCounts.put(nt, Integer.valueOf(prev == null ? 1 : prev.intValue() + 1));
        }

        LiveTaskView targetTask = null;
        if (!taskId.isEmpty()) {
            try {
                targetTask = liveCrowdService.getTask(taskId);
            } catch (RuntimeException ignored) {
                targetTask = ctx.lastCreatedTask;
            }
        }

        List<Map<String, Object>> eligibleList = new ArrayList<>();
        List<Map<String, Object>> ineligibleList = new ArrayList<>();
        int eligibleHuman = 0;
        int eligibleVirtual = 0;

        if (targetTask != null && liveCrowdService instanceof LiveCrowdServiceImpl) {
            List<UnassignedDiagnostic> diags = ((LiveCrowdServiceImpl) liveCrowdService).diagnoseUnassignedTasks(targetTask.getId());
            List<CandidateCheckDetail> details = diags.isEmpty()
                    ? Collections.<CandidateCheckDetail>emptyList()
                    : diags.get(0).getCandidateDetails();
            for (CandidateCheckDetail cd : details) {
                LiveParticipantView w = workerById.get(cd.getParticipantId());
                if (w == null) {
                    continue;
                }
                if (!includeVirtual && !"HUMAN".equalsIgnoreCase(w.getKind())) {
                    continue;
                }
                Map<String, Object> item = buildWorkerCheckEntry(w, targetTask.getLatitude(), targetTask.getLongitude(),
                        targetTask.getX(), targetTask.getY(), cd.isEligible(), cd.getReasons());
                if (cd.isEligible()) {
                    eligibleList.add(item);
                    if ("HUMAN".equalsIgnoreCase(w.getKind())) eligibleHuman++;
                    else eligibleVirtual++;
                } else {
                    ineligibleList.add(item);
                }
            }
        } else {
            List<String> reqSkills = stringListArg(args, "requiredSkills");
            List<String> allowedNodes = stringListArg(args, "allowedNodeTypes");
            Double lat = doubleArgOrNull(args, "latitude");
            Double lng = doubleArgOrNull(args, "longitude");
            String lmText = stringArg(args, "landmark", "");
            if (!GeoUtils.isValidLatLng(lat, lng) && !lmText.isEmpty()) {
                CampusLandmark lm = resolveLandmark(lmText);
                if (lm != null) {
                    lat = Double.valueOf(lm.latitude);
                    lng = Double.valueOf(lm.longitude);
                }
            }
            Double fenceMeters = doubleArgOrNull(args, "geofenceMeters");
            double effectiveFence = fenceMeters != null ? fenceMeters.doubleValue() : 250.0;

            for (LiveParticipantView w : allWorkers) {
                if (!includeVirtual && !"HUMAN".equalsIgnoreCase(w.getKind())) {
                    continue;
                }
                List<String> reasons = new ArrayList<>();
                if (!"AVAILABLE".equalsIgnoreCase(w.getStatus())) {
                    reasons.add("WORKER_NOT_AVAILABLE: status=" + w.getStatus());
                }
                if (w.getBatteryLevel() <= 1e-6) {
                    reasons.add("LOW_BATTERY: battery=0%");
                }
                if (!allowedNodes.isEmpty() && !allowedNodes.contains(w.getNodeType())) {
                    reasons.add("NODE_TYPE_MISMATCH: requires " + allowedNodes);
                }
                if (!reqSkills.isEmpty()) {
                    Set<String> ws = new HashSet<>(w.getSkills());
                    List<String> missing = new ArrayList<>();
                    for (String rs : reqSkills) {
                        if (!ws.contains(rs)) missing.add(rs);
                    }
                    if (!missing.isEmpty()) {
                        reasons.add("MISSING_SKILLS: " + missing);
                    }
                }
                if (GeoUtils.isValidLatLng(lat, lng) && GeoUtils.isValidLatLng(w.getLatitude(), w.getLongitude())) {
                    double distM = GeoUtils.haversineMeters(
                            lat.doubleValue(), lng.doubleValue(),
                            w.getLatitude().doubleValue(), w.getLongitude().doubleValue());
                    if (distM > effectiveFence + 1e-6) {
                        reasons.add(String.format(Locale.US, "OUT_OF_RANGE: %.0fm > %.0fm", distM, effectiveFence));
                    }
                }
                boolean okFlag = reasons.isEmpty();
                Map<String, Object> item = buildWorkerCheckEntry(w, lat, lng, 50.0, 50.0, okFlag, reasons);
                if (okFlag) {
                    eligibleList.add(item);
                    if ("HUMAN".equalsIgnoreCase(w.getKind())) eligibleHuman++;
                    else eligibleVirtual++;
                } else {
                    ineligibleList.add(item);
                }
            }
        }

        Collections.sort(eligibleList, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                double da = a.get("distanceMeters") instanceof Number
                        ? ((Number) a.get("distanceMeters")).doubleValue()
                        : (a.get("distanceGrid") instanceof Number ? ((Number) a.get("distanceGrid")).doubleValue() : 0.0);
                double db = b.get("distanceMeters") instanceof Number
                        ? ((Number) b.get("distanceMeters")).doubleValue()
                        : (b.get("distanceGrid") instanceof Number ? ((Number) b.get("distanceGrid")).doubleValue() : 0.0);
                return Double.compare(da, db);
            }
        });

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("totalWorkers", Integer.valueOf(allWorkers.size()));
        report.put("onlineWorkers", Integer.valueOf(onlineWorkers));
        report.put("availableWorkers", Integer.valueOf(availableWorkers));
        report.put("humanOnlineWorkers", Integer.valueOf(humanOnline));
        report.put("virtualOnlineWorkers", Integer.valueOf(virtualOnline));
        report.put("nodeTypeCounts", nodeTypeCounts);
        if (targetTask != null) {
            report.put("taskId", targetTask.getId());
            report.put("taskTitle", targetTask.getTitle());
        }
        report.put("eligibleCount", Integer.valueOf(eligibleList.size()));
        report.put("eligibleHumanCount", Integer.valueOf(eligibleHuman));
        report.put("eligibleVirtualCount", Integer.valueOf(eligibleVirtual));
        report.put("eligibleWorkers", eligibleList);
        report.put("ineligibleCount", Integer.valueOf(ineligibleList.size()));
        report.put("ineligibleWorkers", ineligibleList.size() > 10 ? ineligibleList.subList(0, 10) : ineligibleList);
        ctx.lastWorkerAvailability = report;

        boolean zh = "zh".equals(ctx.language);
        StringBuilder summary = new StringBuilder();
        if (zh) {
            summary.append("可用工人预检");
            if (targetTask != null) {
                summary.append("（任务 ").append(targetTask.getId()).append("「").append(targetTask.getTitle()).append("」）");
            }
            summary.append("：总在线工人 ").append(onlineWorkers)
                    .append(" 人（真人 ").append(humanOnline).append(" / 虚拟 ").append(virtualOnline)
                    .append("），满足条件可用工人 ").append(eligibleList.size()).append(" 人");
            if (!eligibleList.isEmpty()) {
                summary.append("（");
                int show = Math.min(5, eligibleList.size());
                for (int i = 0; i < show; i++) {
                    if (i > 0) summary.append("、");
                    Map<String, Object> ew = eligibleList.get(i);
                    summary.append(ew.get("name"));
                    if (ew.get("distanceMeters") instanceof Number) {
                        summary.append(String.format(Locale.US, " %.0fm", ((Number) ew.get("distanceMeters")).doubleValue()));
                    }
                }
                if (eligibleList.size() > show) {
                    summary.append(" 等");
                }
                summary.append("）");
            } else if (!ineligibleList.isEmpty()) {
                Map<String, Object> first = ineligibleList.get(0);
                summary.append("；主要原因：").append(first.get("name")).append(" -> ").append(first.get("reasons"));
            }
        } else {
            summary.append("Available worker check");
            if (targetTask != null) {
                summary.append(" for ").append(targetTask.getId()).append(" ('").append(targetTask.getTitle()).append("')");
            }
            summary.append(": ").append(onlineWorkers).append(" online (")
                    .append(humanOnline).append(" human / ").append(virtualOnline)
                    .append(" virtual), ").append(eligibleList.size()).append(" eligible");
            if (!eligibleList.isEmpty()) {
                summary.append(" (");
                int show = Math.min(5, eligibleList.size());
                for (int i = 0; i < show; i++) {
                    if (i > 0) summary.append(", ");
                    summary.append(eligibleList.get(i).get("name"));
                }
                summary.append(")");
            }
        }

        return ok(stepIndex, "check_available_workers", args, startNs, summary.toString(), report, null);
    }

    private static Map<String, Object> buildWorkerCheckEntry(
            LiveParticipantView w,
            Double targetLat,
            Double targetLng,
            double targetX,
            double targetY,
            boolean eligible,
            List<String> reasons) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("id", w.getId());
        entry.put("name", w.getName());
        entry.put("kind", w.getKind());
        entry.put("nodeType", w.getNodeType());
        entry.put("status", w.getStatus());
        entry.put("skills", w.getSkills());
        entry.put("batteryLevel", Double.valueOf(w.getBatteryLevel()));
        entry.put("credibility", Integer.valueOf(w.getCredibility()));
        entry.put("eligible", Boolean.valueOf(eligible));
        if (GeoUtils.isValidLatLng(targetLat, targetLng) && GeoUtils.isValidLatLng(w.getLatitude(), w.getLongitude())) {
            double distM = GeoUtils.haversineMeters(
                    targetLat.doubleValue(), targetLng.doubleValue(),
                    w.getLatitude().doubleValue(), w.getLongitude().doubleValue());
            entry.put("distanceMeters", Double.valueOf(GeoUtils.round2(distM)));
        }
        double distGrid = Math.hypot(w.getX() - targetX, w.getY() - targetY);
        entry.put("distanceGrid", Double.valueOf(GeoUtils.round2(distGrid)));
        if (!eligible && reasons != null && !reasons.isEmpty()) {
            entry.put("reasons", reasons);
        }
        return entry;
    }

    @SuppressWarnings("unchecked")
    private String formatWorkerAvailabilityBlock(String language, ToolExecutionContext ctx) {
        Map<String, Object> avail = ctx.lastWorkerAvailability;
        boolean zh = "zh".equals(language);
        int online = ((Number) avail.get("onlineWorkers")).intValue();
        int humanOnline = ((Number) avail.get("humanOnlineWorkers")).intValue();
        int virtualOnline = ((Number) avail.get("virtualOnlineWorkers")).intValue();
        int eligible = ((Number) avail.get("eligibleCount")).intValue();
        int eligibleHuman = ((Number) avail.get("eligibleHumanCount")).intValue();
        int eligibleVirtual = ((Number) avail.get("eligibleVirtualCount")).intValue();
        List<Map<String, Object>> eligibleWorkers = (List<Map<String, Object>>) avail.get("eligibleWorkers");
        List<Map<String, Object>> ineligibleWorkers = (List<Map<String, Object>>) avail.get("ineligibleWorkers");

        StringBuilder sb = new StringBuilder();
        sb.append(zh ? "【可用工人与任务下发回执】\n" : "[Worker Availability & Task Dispatch Receipt]\n");
        if (ctx.lastCreatedTask != null) {
            LiveTaskView t = ctx.lastCreatedTask;
            sb.append(zh ? "- 新建任务：" : "- Created Task: ")
                    .append(t.getId()).append("「").append(t.getTitle()).append("」");
            if (GeoUtils.isValidLatLng(t.getLatitude(), t.getLongitude())) {
                sb.append(String.format(Locale.US, " | GPS (%.4f, %.4f) 围栏 %.0fm",
                        t.getLatitude().doubleValue(), t.getLongitude().doubleValue(),
                        t.getGeofenceMeters() != null ? t.getGeofenceMeters().doubleValue() : GeoUtils.DEFAULT_GEOFENCE_METERS));
            }
            sb.append(String.format(Locale.US, " | 赏金 %.1f | 验收 %s\n",
                    t.getRewardPool(), t.getVerificationMode()));
        }
        if (zh) {
            sb.append("- 在线工人总数：").append(online).append(" 人（真人 ").append(humanOnline)
                    .append(" / 虚拟 ").append(virtualOnline).append("）\n");
            sb.append("- 满足本任务条件的可用工人数：").append(eligible).append(" 人（真人 ")
                    .append(eligibleHuman).append(" / 虚拟 ").append(eligibleVirtual).append("）");
        } else {
            sb.append("- Total Online Workers: ").append(online).append(" (")
                    .append(humanOnline).append(" human / ").append(virtualOnline).append(" virtual)\n");
            sb.append("- Eligible Available Workers: ").append(eligible).append(" (")
                    .append(eligibleHuman).append(" human / ").append(eligibleVirtual).append(" virtual)");
        }
        if (eligibleWorkers != null && !eligibleWorkers.isEmpty()) {
            sb.append(zh ? "\n- 可用工人名单：" : "\n- Eligible Workers: ");
            int limit = Math.min(8, eligibleWorkers.size());
            for (int i = 0; i < limit; i++) {
                if (i > 0) sb.append(zh ? "、" : ", ");
                Map<String, Object> ew = eligibleWorkers.get(i);
                sb.append(ew.get("name")).append("[").append(ew.get("kind")).append("]");
                if (ew.get("distanceMeters") instanceof Number) {
                    sb.append(String.format(Locale.US, "(%.0fm)", ((Number) ew.get("distanceMeters")).doubleValue()));
                }
            }
        }
        if (eligible == 0 && ineligibleWorkers != null && !ineligibleWorkers.isEmpty()) {
            sb.append(zh ? "\n- 未满足原因提示：" : "\n- Ineligible Reasons: ");
            int limit = Math.min(3, ineligibleWorkers.size());
            for (int i = 0; i < limit; i++) {
                if (i > 0) sb.append("；");
                Map<String, Object> iw = ineligibleWorkers.get(i);
                sb.append(iw.get("name")).append(": ").append(iw.get("reasons"));
            }
        }
        if (ctx.lastDispatch != null) {
            if (zh) {
                sb.append("\n- 派单结果：已成功派发 ").append(ctx.lastDispatch.getDispatchedTaskCount())
                        .append(" 项任务给 ").append(ctx.lastDispatch.getTotalAssignedWorkers())
                        .append(" 位工人（算法：").append(ctx.lastDispatch.getAlgorithm()).append("）");
                if (ctx.lastDispatch.getTotalAssignedWorkers() == 0 && ctx.lastCreatedTask != null && ctx.lastCreatedTask.isOpenForClaim()) {
                    sb.append("；任务已同步挂入 /worker「公开任务大厅」，工人扫码上线后可直接抢单或由管理员手动指派。");
                }
            } else {
                sb.append("\n- Dispatch Result: dispatched ").append(ctx.lastDispatch.getDispatchedTaskCount())
                        .append(" task(s) to ").append(ctx.lastDispatch.getTotalAssignedWorkers())
                        .append(" worker(s) via ").append(ctx.lastDispatch.getAlgorithm());
            }
        }
        return sb.toString();
    }

    private static CampusLandmark resolveLandmark(String text) {
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        for (CampusLandmark lm : CAMPUS_LANDMARKS) {
            for (String alias : lm.aliases) {
                if (lower.contains(alias.toLowerCase(Locale.ROOT))) {
                    return lm;
                }
            }
        }
        return null;
    }

    private static double[] extractLatLng(String prompt) {
        if (prompt == null) return null;
        String bounded = prompt.length() > 512 ? prompt.substring(0, 512) : prompt;
        Matcher m1 = LAT_LNG_LABELED_PATTERN.matcher(bounded);
        if (m1.find()) {
            double lat = parseDoubleSafe(m1.group(1), Double.NaN);
            double lng = parseDoubleSafe(m1.group(2), Double.NaN);
            if (GeoUtils.isValidLatLng(Double.valueOf(lat), Double.valueOf(lng))) {
                return new double[]{lat, lng};
            }
        }
        Matcher m2 = CN_LAT_LNG_PATTERN.matcher(bounded);
        if (m2.find()) {
            double lat = parseDoubleSafe(m2.group(1), Double.NaN);
            double lng = parseDoubleSafe(m2.group(2), Double.NaN);
            if (GeoUtils.isValidLatLng(Double.valueOf(lat), Double.valueOf(lng))) {
                return new double[]{lat, lng};
            }
        }
        return null;
    }

    private static Double extractReward(String prompt) {
        if (prompt == null) return null;
        String bounded = prompt.length() > 512 ? prompt.substring(0, 512) : prompt;
        Matcher m1 = REWARD_LABELED_PATTERN.matcher(bounded);
        if (m1.find()) {
            double v = parseDoubleSafe(m1.group(1), -1.0);
            if (v >= 0.0 && v <= 1_000_000.0) return Double.valueOf(v);
        }
        Matcher m2 = REWARD_CNY_PATTERN.matcher(bounded);
        if (m2.find()) {
            double v = parseDoubleSafe(m2.group(1), -1.0);
            if (v >= 0.0 && v <= 1_000_000.0) return Double.valueOf(v);
        }
        return null;
    }

    private static Double extractGeofenceMeters(String prompt) {
        if (prompt == null) return null;
        String bounded = prompt.length() > 512 ? prompt.substring(0, 512) : prompt;
        Matcher km = GEOFENCE_KM_PATTERN.matcher(bounded);
        if (km.find()) {
            double v = parseDoubleSafe(km.group(1), -1.0);
            if (v > 0.0 && v <= 50.0) {
                double clampedKm = Math.max(0.005, Math.min(50.0, v));
                return Double.valueOf(clampedKm * 1000.0);
            }
        }
        Matcher m = GEOFENCE_METERS_PATTERN.matcher(bounded);
        if (m.find()) {
            double v = parseDoubleSafe(m.group(1), -1.0);
            if (v >= 5.0 && v <= 50_000.0) return Double.valueOf(v);
        }
        return null;
    }

    private static Integer extractMinSubmissions(String prompt) {
        if (prompt == null) return null;
        String bounded = prompt.length() > 512 ? prompt.substring(0, 512) : prompt;
        Matcher m = MIN_SUBMISSIONS_PATTERN.matcher(bounded);
        if (m.find()) {
            int v = parseIntSafe(m.group(1), -1);
            if (v >= 1 && v <= 50) return Integer.valueOf(v);
        }
        return null;
    }

    private String resolveLivePhotoSkillTag(String lowerPrompt) {
        if (lowerPrompt != null && lowerPrompt.contains("camera")) {
            return "camera";
        }
        if (lowerPrompt != null && lowerPrompt.contains("photo")) {
            return "photo";
        }
        boolean hasPhotoWorker = false;
        boolean hasCameraWorker = false;
        for (LiveParticipantView w : liveCrowdService.listParticipants()) {
            if ("DISABLED".equalsIgnoreCase(w.getStatus())) {
                continue;
            }
            if (w.getSkills().contains("photo")) {
                hasPhotoWorker = true;
            }
            if (w.getSkills().contains("camera")) {
                hasCameraWorker = true;
            }
        }
        if (hasPhotoWorker && !hasCameraWorker) {
            return "photo";
        }
        if (hasCameraWorker && !hasPhotoWorker) {
            return "camera";
        }
        return hasPhotoWorker ? "photo" : "camera";
    }

    private static String cleanExtractedTitle(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        t = t.replaceFirst("^[：:、\\s]+", "");
        t = t.replaceFirst("^(?:去|到|在)", "");
        while (t.endsWith("的")) {
            t = t.substring(0, t.length() - 1);
        }
        t = t.trim();
        if (t.length() < 2) return null;
        return t.length() > 36 ? t.substring(0, 36) : t;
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

    private static List<String> defaultBenchmarkAlgosForPreset(String preset) {
        if ("ROBUST_STRESS".equals(preset)) {
            return Arrays.asList("RobustTA", "STCorrelatedMTA", "T_Most");
        }
        if ("DAG_WORKFLOW".equals(preset)) {
            return Arrays.asList("CompactDAG", "STCorrelatedMTA", "T_Most");
        }
        if ("MULTI_SKILL".equals(preset)) {
            return Arrays.asList("OnlineMultiSkill", "STCorrelatedMTA", "T_Most");
        }
        if ("HETERO_COLLAB".equals(preset)) {
            return Arrays.asList("HeteroCollab", "STCorrelatedMTA", "T_Most");
        }
        return Arrays.asList("STCorrelatedMTA", "RobustTA", "TaskMe", "T_Most");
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
        if (containsAny(lower, "geolife_sample", "geolife")) {
            return "geolife_sample";
        }
        if (containsAny(lower, "foursquare_sample", "foursquare")) {
            return "foursquare_sample";
        }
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

    private static Double extractEpsilon(String prompt) {
        Matcher m = EPSILON_PATTERN.matcher(prompt);
        if (m.find()) {
            double v = parseDoubleSafe(m.group(1), -1.0);
            if (v > 0.0) {
                return Double.valueOf(v);
            }
        }
        return null;
    }

    private static int extractHybridSteps(String prompt, int defaultSteps) {
        Matcher m1 = STEPS_PATTERN_1.matcher(prompt);
        if (m1.find()) {
            int v = parseIntSafe(m1.group(1), defaultSteps);
            return Math.max(1, Math.min(MAX_HYBRID_STEPS, v));
        }
        Matcher m2 = STEPS_PATTERN_2.matcher(prompt);
        if (m2.find()) {
            int v = parseIntSafe(m2.group(1), defaultSteps);
            return Math.max(1, Math.min(MAX_HYBRID_STEPS, v));
        }
        return defaultSteps;
    }

    private static int extractSpawnCount(String prompt, int defaultCount) {
        Matcher m = SPAWN_COUNT_PATTERN.matcher(prompt);
        if (m.find()) {
            int v = parseIntSafe(m.group(1), defaultCount);
            return Math.max(1, Math.min(100, v));
        }
        return defaultCount;
    }

    private static Double extractBudget(String prompt) {
        Matcher m = BUDGET_PATTERN.matcher(prompt);
        if (m.find()) {
            double v = parseDoubleSafe(m.group(1), -1.0);
            if (v > 0.0) {
                return Double.valueOf(v);
            }
        }
        return null;
    }

    private Map<String, Object> parseToolArgumentsJson(JsonNode argsNode) {
        if (argsNode == null || argsNode.isNull()) {
            return new LinkedHashMap<>();
        }
        try {
            if (argsNode.isTextual()) {
                String raw = argsNode.asText("").trim();
                if (raw.isEmpty()) {
                    return new LinkedHashMap<>();
                }
                Map<String, Object> parsed = objectMapper.readValue(raw, new TypeReference<Map<String, Object>>() {
                });
                return parsed == null ? new LinkedHashMap<String, Object>() : sanitizeArgsMap(parsed);
            }
            if (argsNode.isObject()) {
                Map<String, Object> parsed = objectMapper.convertValue(
                        argsNode, new TypeReference<Map<String, Object>>() {
                        }
                );
                return parsed == null ? new LinkedHashMap<String, Object>() : sanitizeArgsMap(parsed);
            }
        } catch (IOException | RuntimeException ignored) {
            return new LinkedHashMap<>();
        }
        return new LinkedHashMap<>();
    }

    private Map<String, Object> toMap(Object obj) {
        return objectMapper.convertValue(obj, new TypeReference<Map<String, Object>>() {
        });
    }

    private static Map<String, Object> sanitizeArgsMap(Map<String, Object> raw) {
        Map<String, Object> clean = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            if (e.getKey() == null) {
                continue;
            }
            String lowerKey = e.getKey().toLowerCase(Locale.ROOT);
            if (lowerKey.contains("apikey") || lowerKey.contains("api_key") || lowerKey.contains("authorization")) {
                continue;
            }
            clean.put(e.getKey(), e.getValue());
        }
        return clean;
    }

    private static int clampMaxSteps(Integer requested) {
        if (requested == null) {
            return DEFAULT_MAX_STEPS;
        }
        return Math.max(1, Math.min(MAX_ALLOWED_STEPS, requested.intValue()));
    }

    private static String resolveLanguage(String requested, String prompt) {
        if (requested != null && !requested.trim().isEmpty()) {
            String lower = requested.trim().toLowerCase(Locale.ROOT);
            if (lower.startsWith("zh") || "cn".equals(lower)) {
                return "zh";
            }
            if (lower.startsWith("en")) {
                return "en";
            }
        }
        return containsCjk(prompt) ? "zh" : "en";
    }

    private static boolean containsCjk(String text) {
        if (text == null) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '\u4e00' && c <= '\u9fff') {
                return true;
            }
        }
        return false;
    }

    private static String stringArg(Map<String, Object> args, String key, String fallback) {
        Object v = args.get(key);
        if (v == null) return fallback;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? fallback : s;
    }

    private static long longArg(Map<String, Object> args, String key, long fallback) {
        Long v = longArgOrNull(args, key);
        return v == null ? fallback : v.longValue();
    }

    private static Long longArgOrNull(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return null;
        if (v instanceof Number) return Long.valueOf(((Number) v).longValue());
        try {
            return Long.valueOf(Long.parseLong(String.valueOf(v).trim()));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Integer intArgOrNull(Map<String, Object> args, String key) {
        Long v = longArgOrNull(args, key);
        return v == null ? null : Integer.valueOf(v.intValue());
    }

    private static Double doubleArgOrNull(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return null;
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            return Double.isFinite(d) ? Double.valueOf(d) : null;
        }
        try {
            double d = Double.parseDouble(String.valueOf(v).trim());
            return Double.isFinite(d) ? Double.valueOf(d) : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static boolean boolArg(Map<String, Object> args, String key, boolean fallback) {
        Object v = args.get(key);
        if (v == null) return fallback;
        if (v instanceof Boolean) return ((Boolean) v).booleanValue();
        String s = String.valueOf(v).trim().toLowerCase(Locale.ROOT);
        if ("true".equals(s) || "1".equals(s) || "yes".equals(s)) return true;
        if ("false".equals(s) || "0".equals(s) || "no".equals(s)) return false;
        return fallback;
    }

    @SuppressWarnings("unchecked")
    private static List<String> stringListArg(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v == null) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        if (v instanceof List) {
            for (Object item : (List<Object>) v) {
                if (item != null && !String.valueOf(item).trim().isEmpty()) {
                    out.add(String.valueOf(item).trim());
                }
            }
        } else if (v instanceof String) {
            String[] parts = ((String) v).split(",");
            for (String p : parts) {
                if (!p.trim().isEmpty()) {
                    out.add(p.trim());
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mapArgOrNull(Map<String, Object> args, String key) {
        Object v = args.get(key);
        if (v instanceof Map) {
            return new LinkedHashMap<>((Map<String, Object>) v);
        }
        return null;
    }

    private static double parseDoubleSafe(String raw, double fallback) {
        try {
            double v = Double.parseDouble(raw);
            return Double.isFinite(v) ? v : fallback;
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static int parseIntSafe(String raw, int fallback) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static long elapsedMillis(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }

    private static String firstNonBlank(String preferred, String fallback) {
        if (preferred != null && !preferred.trim().isEmpty()) {
            return preferred.trim();
        }
        return fallback == null ? "" : fallback.trim();
    }

    private static String sanitizeErrorMessage(String msg, String secret) {
        if (msg == null) {
            return "unknown error";
        }
        return stripSecret(msg, secret);
    }

    private static String stripSecret(String text, String secret) {
        if (text == null || secret == null || secret.isEmpty()) {
            return text;
        }
        return text.replace(secret, "[REDACTED]");
    }

    private static String quoteJson(String text) {
        if (text == null) return "\"\"";
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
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

    private static final class PlannedAction {
        final String toolName;
        final Map<String, Object> arguments;

        PlannedAction(String toolName, Map<String, Object> arguments) {
            this.toolName = toolName;
            this.arguments = arguments;
        }
    }

    private static final class ToolExecutionContext {
        final String language;
        BenchmarkRunResponse lastBenchmark;
        IncentiveEvaluateResponse lastIncentive;
        SystemSnapshotResponse lastSnapshot;
        ExperimentAnalysisResponse lastAnalysis;
        LiveTaskView lastCreatedTask;
        Map<String, Object> lastWorkerAvailability;
        DispatchResponse lastDispatch;
        boolean loadedPresetInWorkflow;

        ToolExecutionContext(String language) {
            this.language = language;
        }
    }

    private static final class CampusLandmark {
        final String cnName;
        final String enName;
        final double latitude;
        final double longitude;
        final List<String> aliases;

        CampusLandmark(String cnName, String enName, double latitude, double longitude, List<String> aliases) {
            this.cnName = cnName;
            this.enName = enName;
            this.latitude = latitude;
            this.longitude = longitude;
            this.aliases = aliases;
        }
    }

    private static final class ToolRunOutcome {
        final AgentToolStep step;
        final Object rawResult;
        final String recommendedAlgorithm;

        ToolRunOutcome(AgentToolStep step, Object rawResult, String recommendedAlgorithm) {
            this.step = step;
            this.rawResult = rawResult;
            this.recommendedAlgorithm = recommendedAlgorithm;
        }
    }

    private static final class PropEntry {
        final String name;
        final ObjectNode schema;

        PropEntry(String name, ObjectNode schema) {
            this.name = name;
            this.schema = schema;
        }
    }
}
