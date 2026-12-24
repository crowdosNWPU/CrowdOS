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

import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.config.CrowdOSVlmProperties;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.VlmReviewModels;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Multimodal VLM visual pre-review engine (v1.4.0).
 *
 * <p>Calls any OpenAI-compatible Vision API (such as GPT-4o-mini or locally deployed Qwen2.5-VL
 * via vLLM / Ollama) when configured, and degrades gracefully to a deterministic built-in visual
 * quality &amp; anti-cheat forensics evaluator when offline or unconfigured.</p>
 */
@Service
public class VlmVisualReviewService {

    public static final String STATUS_RECOMMEND_APPROVE = "RECOMMEND_APPROVE";
    public static final String STATUS_NEEDS_HUMAN_REVIEW = "NEEDS_HUMAN_REVIEW";
    public static final String STATUS_RECOMMEND_REJECT = "RECOMMEND_REJECT";

    private static final Logger LOGGER = LoggerFactory.getLogger(VlmVisualReviewService.class);
    private static final Pattern JSON_BLOCK_PATTERN = Pattern.compile("\\{[\\s\\S]*\\}");

    private final RuntimeStateStore stateStore;
    private final SseEventHub sseEventHub;
    private final WebhookService webhookService;
    private final ObjectMapper objectMapper;

    private volatile boolean enabled;
    private volatile boolean autoReviewOnSubmit;
    private volatile String baseUrl;
    private volatile String model;
    private volatile String apiKey; // Ephemeral in memory only; never persisted to DB
    private volatile double minPassScore;
    private volatile int timeoutSeconds;
    private volatile String promptTemplate;
    private volatile long updatedAt;

    @Autowired
    public VlmVisualReviewService(
            CrowdOSVlmProperties properties,
            RuntimeStateStore stateStore,
            ObjectProvider<SseEventHub> sseEventHubProvider,
            ObjectProvider<WebhookService> webhookServiceProvider,
            ObjectProvider<ObjectMapper> objectMapperProvider) {
        this(
                properties,
                stateStore,
                sseEventHubProvider == null ? null : sseEventHubProvider.getIfAvailable(),
                webhookServiceProvider == null ? null : webhookServiceProvider.getIfAvailable(),
                objectMapperProvider == null ? null : objectMapperProvider.getIfAvailable()
        );
    }

    public VlmVisualReviewService(
            CrowdOSVlmProperties properties,
            RuntimeStateStore stateStore,
            SseEventHub sseEventHub,
            WebhookService webhookService,
            ObjectMapper objectMapper) {
        CrowdOSVlmProperties props = properties != null ? properties : new CrowdOSVlmProperties();
        this.stateStore = stateStore;
        this.sseEventHub = sseEventHub;
        this.webhookService = webhookService;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();

        this.enabled = props.isEnabled();
        this.autoReviewOnSubmit = props.isAutoReviewOnSubmit();
        this.baseUrl = props.getBaseUrl();
        this.model = props.getModel();
        this.apiKey = props.getApiKey();
        this.minPassScore = props.getMinPassScore();
        this.timeoutSeconds = props.getTimeoutSeconds();
        this.promptTemplate = props.getPromptTemplate();
        this.updatedAt = System.currentTimeMillis();

        // Overlay persisted non-secret config if present (env apiKey stays intact)
        if (this.stateStore != null) {
            try {
                Optional<VlmReviewModels.VlmConfigView> savedOpt = this.stateStore.loadVlmConfig();
                if (savedOpt.isPresent()) {
                    VlmReviewModels.VlmConfigView saved = savedOpt.get();
                    this.enabled = saved.isEnabled();
                    this.autoReviewOnSubmit = saved.isAutoReviewOnSubmit();
                    if (saved.getBaseUrl() != null && !saved.getBaseUrl().trim().isEmpty()) {
                        this.baseUrl = saved.getBaseUrl().trim();
                    }
                    if (saved.getModel() != null && !saved.getModel().trim().isEmpty()) {
                        this.model = saved.getModel().trim();
                    }
                    if (Double.isFinite(saved.getMinPassScore())) {
                        this.minPassScore = clampScore(saved.getMinPassScore());
                    }
                    if (saved.getPromptTemplate() != null && !saved.getPromptTemplate().trim().isEmpty()) {
                        this.promptTemplate = saved.getPromptTemplate().trim();
                    }
                    this.updatedAt = saved.getUpdatedAt() > 0L ? saved.getUpdatedAt() : this.updatedAt;
                }
            } catch (RuntimeException ex) {
                LOGGER.warn("Failed to restore persisted VLM config; using properties defaults: {}", ex.getMessage());
            }
        }
    }

    public synchronized VlmReviewModels.VlmConfigView getConfig() {
        VlmReviewModels.VlmConfigView view = new VlmReviewModels.VlmConfigView();
        view.setEnabled(enabled);
        view.setAutoReviewOnSubmit(autoReviewOnSubmit);
        view.setBaseUrl(baseUrl == null ? "" : baseUrl);
        view.setModel(model == null ? "" : model);
        view.setHasApiKey(apiKey != null && !apiKey.trim().isEmpty());
        view.setMinPassScore(minPassScore);
        view.setPromptTemplate(promptTemplate);
        view.setMode(isRemoteVlmConfigured() ? "REMOTE_VLM" : "HEURISTIC_FALLBACK");
        view.setUpdatedAt(updatedAt);
        return view;
    }

    public synchronized VlmReviewModels.VlmConfigView updateConfig(VlmReviewModels.VlmConfigUpdateRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("VLM config request must not be null");
        }
        if (req.getEnabled() != null) {
            this.enabled = req.getEnabled().booleanValue();
        }
        if (req.getAutoReviewOnSubmit() != null) {
            this.autoReviewOnSubmit = req.getAutoReviewOnSubmit().booleanValue();
        }
        if (req.getBaseUrl() != null) {
            this.baseUrl = req.getBaseUrl().trim();
        }
        if (req.getModel() != null) {
            this.model = req.getModel().trim();
        }
        if (Boolean.TRUE.equals(req.getClearApiKey())) {
            this.apiKey = "";
        } else if (req.getApiKey() != null && !req.getApiKey().trim().isEmpty()) {
            this.apiKey = req.getApiKey().trim();
        }
        if (req.getMinPassScore() != null && Double.isFinite(req.getMinPassScore().doubleValue())) {
            this.minPassScore = clampScore(req.getMinPassScore().doubleValue());
        }
        if (req.getPromptTemplate() != null) {
            String trimmed = req.getPromptTemplate().trim();
            this.promptTemplate = trimmed.isEmpty() ? CrowdOSVlmProperties.DEFAULT_PROMPT_TEMPLATE : trimmed;
        }
        this.updatedAt = System.currentTimeMillis();
        VlmReviewModels.VlmConfigView view = getConfig();
        if (stateStore != null) {
            stateStore.saveVlmConfig(view);
        }
        return view;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isAutoReviewEnabled() {
        return enabled && autoReviewOnSubmit;
    }

    public boolean isRemoteVlmConfigured() {
        return baseUrl != null && !baseUrl.trim().isEmpty()
                && model != null && !model.trim().isEmpty();
    }

    /**
     * Runs multimodal AI visual pre-review (remote OpenAI Vision API when configured, or built-in
     * deterministic forensics &amp; photo-quality heuristics otherwise) and writes the result onto
     * the submission object and persistent review tables.
     */
    public VlmReviewModels.AiReviewResult preReviewSubmission(
            LiveTaskView task,
            TaskSubmission submission,
            List<MediaItemView> mediaAttachments) {
        if (task == null || submission == null) {
            throw new IllegalArgumentException("task and submission must not be null");
        }
        long startedAt = System.currentTimeMillis();
        List<StoredMediaPayload> images = loadSubmissionImages(submission);

        VlmReviewModels.AiReviewResult result = null;
        if (isRemoteVlmConfigured() && !images.isEmpty()) {
            try {
                result = callRemoteVlm(task, submission, images, startedAt);
            } catch (Exception ex) {
                LOGGER.warn(
                        "Remote VLM pre-review failed for task={} sub={}; falling back to built-in heuristics: {}",
                        task.getId(), submission.getSubmissionId(), ex.getMessage()
                );
            }
        }
        if (result == null) {
            result = runDeterministicHeuristicReview(task, submission, mediaAttachments, images, startedAt);
        }

        // Attach AI result to submission & persistent review table
        submission.setAiReviewStatus(result.getAiReviewStatus());
        submission.setAiReviewScore(Double.valueOf(result.getAiReviewScore()));
        submission.setAiReviewSummary(result.getAiReviewSummary());
        submission.setAiReviewIssues(result.getIssues());

        if (stateStore != null && submission.getSubmissionId() != null) {
            stateStore.updateSubmissionAiReview(
                    task.getId(),
                    submission.getSubmissionId(),
                    result.getAiReviewStatus(),
                    Double.valueOf(result.getAiReviewScore()),
                    result.getAiReviewSummary()
            );
        }

        if (sseEventHub != null) {
            Map<String, Object> ev = new LinkedHashMap<>();
            ev.put("taskId", task.getId());
            ev.put("submissionId", submission.getSubmissionId());
            ev.put("aiReviewStatus", result.getAiReviewStatus());
            ev.put("aiReviewScore", Double.valueOf(result.getAiReviewScore()));
            ev.put("aiReviewSummary", result.getAiReviewSummary());
            ev.put("usedRemoteVlm", Boolean.valueOf(result.isUsedRemoteVlm()));
            sseEventHub.publish(LiveCrowdServiceImpl.buildEvent(
                    "AI_REVIEW_COMPLETED",
                    "AI pre-review completed for " + submission.getSubmissionId()
                            + " (" + result.getAiReviewStatus() + ", score=" + result.getAiReviewScore() + ")",
                    ev
            ));
        }

        if (webhookService != null
                && !STATUS_RECOMMEND_APPROVE.equals(result.getAiReviewStatus())) {
            Map<String, Object> whData = new LinkedHashMap<>();
            whData.put("taskId", task.getId());
            whData.put("taskTitle", task.getTitle());
            whData.put("submissionId", submission.getSubmissionId());
            whData.put("participantId", submission.getParticipantId());
            whData.put("aiReviewStatus", result.getAiReviewStatus());
            whData.put("aiReviewScore", Double.valueOf(result.getAiReviewScore()));
            whData.put("aiReviewSummary", result.getAiReviewSummary());
            webhookService.dispatchEvent(
                    "AI_REVIEW_FLAGGED",
                    "AI 预审预警：任务「" + task.getTitle() + "」提交评分 "
                            + Math.round(result.getAiReviewScore()) + " (" + result.getAiReviewStatus() + ")",
                    whData
            );
        }
        return result;
    }

    private VlmReviewModels.AiReviewResult callRemoteVlm(
            LiveTaskView task,
            TaskSubmission submission,
            List<StoredMediaPayload> images,
            long startedAt) throws IOException {
        String endpoint = buildChatCompletionsUrl(this.baseUrl);
        Map<String, Object> reqBody = new LinkedHashMap<>();
        reqBody.put("model", this.model);
        reqBody.put("temperature", Double.valueOf(0.1));
        reqBody.put("max_tokens", Integer.valueOf(512));

        List<Map<String, Object>> messages = new ArrayList<>();
        Map<String, Object> sysMsg = new LinkedHashMap<>();
        sysMsg.put("role", "system");
        sysMsg.put("content", this.promptTemplate);
        messages.add(sysMsg);

        List<Map<String, Object>> userContent = new ArrayList<>();
        Map<String, Object> textPart = new LinkedHashMap<>();
        textPart.put("type", "text");
        textPart.put("text", buildUserEvaluationPrompt(task, submission));
        userContent.add(textPart);

        int maxImages = Math.min(2, images.size());
        for (int i = 0; i < maxImages; i++) {
            StoredMediaPayload img = images.get(i);
            String mime = img.getMetadata() != null && img.getMetadata().getContentType() != null
                    ? img.getMetadata().getContentType()
                    : "image/jpeg";
            String b64 = Base64.getEncoder().encodeToString(img.getBytes());
            Map<String, Object> imagePart = new LinkedHashMap<>();
            imagePart.put("type", "image_url");
            Map<String, Object> imageUrlObj = new LinkedHashMap<>();
            imageUrlObj.put("url", "data:" + mime + ";base64," + b64);
            imagePart.put("image_url", imageUrlObj);
            userContent.add(imagePart);
        }

        Map<String, Object> userMsg = new LinkedHashMap<>();
        userMsg.put("role", "user");
        userMsg.put("content", userContent);
        messages.add(userMsg);
        reqBody.put("messages", messages);

        byte[] payloadBytes = objectMapper.writeValueAsBytes(reqBody);
        HttpURLConnection conn = null;
        try {
            URL url = URI.create(endpoint).toURL();
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(Math.min(10000, timeoutSeconds * 1000));
            conn.setReadTimeout(timeoutSeconds * 1000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            if (this.apiKey != null && !this.apiKey.trim().isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + this.apiKey.trim());
            }
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payloadBytes);
                os.flush();
            }

            int status = conn.getResponseCode();
            String respText = readAll(status >= 400 ? conn.getErrorStream() : conn.getInputStream());
            if (status < 200 || status >= 300) {
                throw new IOException("VLM HTTP " + status + ": " + trimSnippet(respText, 300));
            }
            return parseRemoteVlmResponse(task, submission, respText, startedAt);
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private VlmReviewModels.AiReviewResult parseRemoteVlmResponse(
            LiveTaskView task,
            TaskSubmission submission,
            String respText,
            long startedAt) throws IOException {
        JsonNode root = objectMapper.readTree(respText);
        String content = root.path("choices").path(0).path("message").path("content").asText("");
        if (content.trim().isEmpty()) {
            throw new IOException("VLM returned empty message content");
        }
        Matcher matcher = JSON_BLOCK_PATTERN.matcher(content);
        if (!matcher.find()) {
            throw new IOException("VLM response did not contain JSON verdict");
        }
        JsonNode verdict = objectMapper.readTree(matcher.group(0));
        double score = verdict.has("score") && verdict.get("score").isNumber()
                ? clampScore(verdict.get("score").asDouble())
                : 75.0;
        String rawStatus = verdict.path("status").asText("").trim().toUpperCase(Locale.ROOT);
        String status = normalizeAiStatus(rawStatus, score);
        String summary = verdict.path("summary").asText("").trim();
        if (summary.isEmpty()) {
            summary = "VLM 视觉模型已完成图像与任务语义一致性评估";
        }
        List<String> issues = new ArrayList<>();
        if (verdict.has("issues") && verdict.get("issues").isArray()) {
            for (JsonNode n : verdict.get("issues")) {
                String txt = n.asText("").trim();
                if (!txt.isEmpty()) {
                    issues.add(txt);
                }
            }
        }

        // Cross-check hard anti-cheat flags so remote VLM cannot bypass duplicate/geofence forensics
        if (submission.getAntiCheatFlags() != null) {
            for (String flag : submission.getAntiCheatFlags()) {
                if ("DUPLICATE_IMAGE".equals(flag)) {
                    score = Math.min(score, 25.0);
                    status = STATUS_RECOMMEND_REJECT;
                    issues.add("检测到与历史提交完全重复的图片 (SHA-256 重复)");
                } else if ("OUT_OF_GEOFENCE".equals(flag)) {
                    score = Math.min(score, 45.0);
                    if (STATUS_RECOMMEND_APPROVE.equals(status)) {
                        status = STATUS_NEEDS_HUMAN_REVIEW;
                    }
                    issues.add("上报定位超出电子围栏范围");
                }
            }
        }

        VlmReviewModels.AiReviewResult res = new VlmReviewModels.AiReviewResult();
        res.setTaskId(task.getId());
        res.setSubmissionId(submission.getSubmissionId());
        res.setAiReviewStatus(status);
        res.setAiReviewScore(Math.round(score * 10.0) / 10.0);
        res.setAiReviewSummary(summary);
        res.setIssues(issues);
        res.setModelUsed(this.model);
        res.setUsedRemoteVlm(true);
        res.setLatencyMs(Math.max(1L, System.currentTimeMillis() - startedAt));
        res.setReviewedAt(System.currentTimeMillis());
        return res;
    }

    private VlmReviewModels.AiReviewResult runDeterministicHeuristicReview(
            LiveTaskView task,
            TaskSubmission submission,
            List<MediaItemView> mediaAttachments,
            List<StoredMediaPayload> images,
            long startedAt) {
        double score = 92.0;
        List<String> issues = new ArrayList<>();
        List<String> flags = submission.getAntiCheatFlags() == null
                ? new ArrayList<>()
                : submission.getAntiCheatFlags();

        if (flags.contains("DUPLICATE_IMAGE")) {
            score -= 65.0;
            issues.add("图片 SHA-256 与历史提交重复，疑似重复刷单");
        }
        if (flags.contains("OUT_OF_GEOFENCE") || Boolean.TRUE.equals(submission.getDistanceWarning())) {
            score -= 35.0;
            String distHint = submission.getDistanceMeters() != null
                    ? String.format(Locale.ROOT, "（实测 %.1f m）", submission.getDistanceMeters())
                    : "";
            issues.add("定位超出电子围栏范围" + distHint);
        }
        if (flags.contains("STALE_PHOTO") || Boolean.TRUE.equals(submission.getStalePhotoWarning())) {
            score -= 22.0;
            issues.add("照片拍摄时间早于任务发布，疑似旧图重传");
        }

        boolean requiresPhoto = "PHOTO".equalsIgnoreCase(task.getTaskType())
                || (task.getFormSchema() != null && task.getFormSchema().getFields().stream()
                .anyMatch(f -> "PHOTO".equalsIgnoreCase(f.getType()) && f.isRequired()));

        if (images.isEmpty()) {
            if (requiresPhoto) {
                score -= 55.0;
                issues.add("任务要求现场拍照，但未检测到有效照片附件");
            } else {
                score -= 6.0;
            }
        } else {
            for (StoredMediaPayload img : images) {
                MediaItemView meta = img.getMetadata();
                int bytes = img.getBytes() != null ? img.getBytes().length : 0;
                if (bytes < 4096) {
                    score -= 28.0;
                    issues.add("照片体积过小（" + bytes + " B），疑似纯色/低质量截屏或模糊图");
                }
                if (meta != null && meta.getWidth() != null && meta.getHeight() != null) {
                    int minSide = Math.min(meta.getWidth().intValue(), meta.getHeight().intValue());
                    if (minSide > 0 && minSide < 240) {
                        score -= 20.0;
                        issues.add("照片分辨率偏低（" + meta.getWidth() + "x" + meta.getHeight() + "）");
                    }
                }
            }
            if ("NO_EXIF".equalsIgnoreCase(submission.getExifSource())) {
                score -= 8.0;
                issues.add("照片未携带 EXIF 拍摄元信息（建议人工确认现场真实性）");
            }
        }

        // Check basic content completeness
        boolean hasAnyAnswer = submission.getNumericValue() != null
                || (submission.getCategoryValue() != null && !submission.getCategoryValue().trim().isEmpty())
                || (submission.getPayload() != null && !submission.getPayload().trim().isEmpty())
                || (submission.getFormAnswers() != null && !submission.getFormAnswers().isEmpty())
                || !images.isEmpty();
        if (!hasAnyAnswer) {
            score -= 60.0;
            issues.add("提交内容为空，缺少观测数据或说明");
        }

        score = clampScore(score);
        String status = normalizeAiStatus("", score);
        String summary;
        if (issues.isEmpty()) {
            summary = "预审通过：照片清晰度、地理围栏与防作弊留痕均正常（离线启发式预审，接入 VLM 后可进一步识别画面语义）";
        } else {
            summary = "发现 " + issues.size() + " 项风险：" + String.join("；", issues);
        }

        VlmReviewModels.AiReviewResult res = new VlmReviewModels.AiReviewResult();
        res.setTaskId(task.getId());
        res.setSubmissionId(submission.getSubmissionId());
        res.setAiReviewStatus(status);
        res.setAiReviewScore(Math.round(score * 10.0) / 10.0);
        res.setAiReviewSummary(summary);
        res.setIssues(issues);
        res.setModelUsed("crowdos-forensics-heuristic-v1.4");
        res.setUsedRemoteVlm(false);
        res.setLatencyMs(Math.max(1L, System.currentTimeMillis() - startedAt));
        res.setReviewedAt(System.currentTimeMillis());
        return res;
    }

    private String normalizeAiStatus(String rawStatus, double score) {
        if (STATUS_RECOMMEND_APPROVE.equals(rawStatus)
                || STATUS_NEEDS_HUMAN_REVIEW.equals(rawStatus)
                || STATUS_RECOMMEND_REJECT.equals(rawStatus)) {
            return rawStatus;
        }
        if (score >= this.minPassScore) {
            return STATUS_RECOMMEND_APPROVE;
        }
        if (score >= 45.0) {
            return STATUS_NEEDS_HUMAN_REVIEW;
        }
        return STATUS_RECOMMEND_REJECT;
    }

    private List<StoredMediaPayload> loadSubmissionImages(TaskSubmission submission) {
        List<StoredMediaPayload> out = new ArrayList<>();
        if (stateStore == null || submission == null) {
            return out;
        }
        List<String> ids = new ArrayList<>();
        if (submission.getMediaIds() != null && !submission.getMediaIds().isEmpty()) {
            ids.addAll(submission.getMediaIds());
        } else if (submission.getMediaId() != null && !submission.getMediaId().trim().isEmpty()) {
            ids.add(submission.getMediaId().trim());
        }
        for (String id : ids) {
            Optional<StoredMediaPayload> loaded = stateStore.loadMediaFromDb(id);
            if (loaded.isPresent()) {
                out.add(loaded.get());
            } else {
                stateStore.loadMediaBytes(id).ifPresent(bytes -> {
                    MediaItemView meta = new MediaItemView();
                    meta.setId(id);
                    meta.setContentType("image/jpeg");
                    meta.setSizeBytes(bytes.length);
                    out.add(new StoredMediaPayload(meta, bytes));
                });
            }
        }
        return out;
    }

    private static String buildUserEvaluationPrompt(LiveTaskView task, TaskSubmission submission) {
        StringBuilder sb = new StringBuilder();
        sb.append("Task Title: ").append(task.getTitle()).append('\n');
        if (task.getDescription() != null && !task.getDescription().trim().isEmpty()) {
            sb.append("Task Description: ").append(task.getDescription()).append('\n');
        }
        if (submission.getCategoryValue() != null) {
            sb.append("Submitted Label: ").append(submission.getCategoryValue()).append('\n');
        }
        if (submission.getNumericValue() != null) {
            sb.append("Submitted Numeric Value: ").append(submission.getNumericValue()).append('\n');
        }
        if (submission.getPayload() != null && !submission.getPayload().trim().isEmpty()) {
            sb.append("Submitted Note: ").append(submission.getPayload()).append('\n');
        }
        if (submission.getFormAnswers() != null && !submission.getFormAnswers().isEmpty()) {
            sb.append("Structured Form Answers: ").append(submission.getFormAnswers()).append('\n');
        }
        if (submission.getAntiCheatFlags() != null && !submission.getAntiCheatFlags().isEmpty()) {
            sb.append("Forensics Flags: ").append(submission.getAntiCheatFlags()).append('\n');
        }
        sb.append("Please evaluate image relevance, clarity, and authenticity according to the task instructions.");
        return sb.toString();
    }

    private static String buildChatCompletionsUrl(String rawBaseUrl) {
        String clean = rawBaseUrl.trim();
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        if (clean.endsWith("/chat/completions")) {
            return clean;
        }
        if (clean.endsWith("/v1")) {
            return clean + "/chat/completions";
        }
        return clean + "/v1/chat/completions";
    }

    private static double clampScore(double score) {
        if (!Double.isFinite(score)) {
            return 70.0;
        }
        return Math.max(0.0, Math.min(100.0, score));
    }

    private static String readAll(InputStream is) throws IOException {
        if (is == null) {
            return "";
        }
        try (InputStream in = is; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String trimSnippet(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        String t = text.trim();
        return t.length() <= maxLen ? t : t.substring(0, maxLen);
    }
}
