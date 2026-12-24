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
package cn.crowdos.server;

import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.model.AgentChatRequest;
import cn.crowdos.server.model.AgentChatResponse;
import cn.crowdos.server.model.AgentStatusResponse;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.service.AgentChatService;
import cn.crowdos.server.service.LiveCrowdService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end tests verifying multimodal OpenAI Vision screenshot forwarding,
 * attachment sanitization, and offline workspace UI fallback in {@link AgentChatService}.
 */
class CrowdOSVlmAgentChatTest {

    private static final String SAMPLE_PNG_DATA_URL =
            "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";

    private final ObjectMapper mapper = new ObjectMapper();
    private ConfigurableApplicationContext ctx;
    private HttpServer mockVlm;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
    }

    @AfterEach
    void tearDown() {
        if (mockVlm != null) {
            mockVlm.stop(0);
            mockVlm = null;
        }
        if (ctx != null) {
            ctx.close();
            ctx = null;
        }
        Kernel.shutdown();
    }

    private AgentChatService bootAgentService(Path tempDir, String baseUrl, String model) {
        SpringApplication app = new SpringApplication(CrowdOSServerApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        ctx = app.run(
                "--server.port=0",
                "--server.address=127.0.0.1",
                "--spring.jmx.enabled=false",
                "--crowdos.storage-type=JSON",
                "--crowdos.storage-dir=" + tempDir.resolve("data").toAbsolutePath(),
                "--crowdos.server.memo-file=" + tempDir.resolve("memo.json").toAbsolutePath(),
                "--crowdos.auth.enabled=false",
                "--crowdos.agent.base-url=" + baseUrl,
                "--crowdos.agent.model=" + model
        );
        return ctx.getBean(AgentChatService.class);
    }

    @Test
    void testMultimodalOpenAiVisionPayloadForwardingAndSanitization(@TempDir Path tempDir) throws Exception {
        AtomicReference<JsonNode> capturedPayload = new AtomicReference<>();

        mockVlm = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockVlm.createContext("/v1/chat/completions", exchange -> {
            byte[] reqBytes;
            try (InputStream is = exchange.getRequestBody()) {
                reqBytes = is.readAllBytes();
            }
            capturedPayload.set(mapper.readTree(reqBytes));
            byte[] resp = ("{\"id\":\"chatcmpl-vlm-1\",\"choices\":[{\"index\":0,"
                    + "\"message\":{\"role\":\"assistant\",\"content\":\"这是 CrowdOS 实景采集工作台截图，左侧为全球实景地图。\"},"
                    + "\"finish_reason\":\"stop\"}]}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        mockVlm.start();

        String baseUrl = "http://127.0.0.1:" + mockVlm.getAddress().getPort() + "/v1";
        AgentChatService agent = bootAgentService(tempDir, baseUrl, "crowdos-vlm-qwen2-vl-7b");

        AgentStatusResponse status = agent.getStatus();
        assertTrue(status.isMultimodalSupported());
        assertTrue(status.isRagProxyConfigured());

        AgentChatRequest req = new AgentChatRequest();
        req.setPrompt("看看这张截图左边是干嘛的？");
        req.setWorkspaceMode("FIELD_OPS");
        req.setActiveRoute("/");
        req.setImages(Arrays.asList(SAMPLE_PNG_DATA_URL, "javascript:alert(1)", "http://evil.example/a.png"));

        AgentChatResponse resp = agent.chat(req);
        assertTrue(resp.isUsedLlm());
        assertTrue(resp.getReply().contains("实景采集工作台"));

        JsonNode sent = capturedPayload.get();
        assertNotNull(sent);
        JsonNode messages = sent.get("messages");
        assertEquals(2, messages.size());
        JsonNode userContent = messages.get(1).get("content");
        assertTrue(userContent.isArray());
        // Exactly 1 text part + 1 sanitized data:image/png part (unsafe URLs rejected)
        assertEquals(2, userContent.size());
        assertEquals("text", userContent.get(0).get("type").asText());
        assertEquals("image_url", userContent.get(1).get("type").asText());
        assertEquals(SAMPLE_PNG_DATA_URL, userContent.get(1).get("image_url").get("url").asText());
    }

    @Test
    void testOfflineScreenshotFallbackProvidesWorkspaceGuide(@TempDir Path tempDir) {
        AgentChatService agent = bootAgentService(tempDir, "", "");

        AgentChatRequest req = new AgentChatRequest();
        req.setWorkspaceMode("RESEARCH");
        req.setActiveRoute("/research");
        req.setImages(Collections.singletonList(SAMPLE_PNG_DATA_URL));

        AgentChatResponse resp = agent.chat(req);
        assertFalse(resp.isUsedLlm());
        assertEquals("ui_screenshot_guide_offline", resp.getToolUsed());
        assertTrue(resp.getReply().contains("科研实验平台"));
        assertTrue(resp.getReply().contains("CrowdOS-VLM"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void testPlainLanguageFieldTaskDispatchAndWorkerAvailabilityOffline(@TempDir Path tempDir) {
        AgentChatService agent = bootAgentService(tempDir, "", "");
        LiveCrowdService live = ctx.getBean(LiveCrowdService.class);

        // Register 2 eligible camera workers near NWPU Chang'an Library and 1 ineligible noise worker far away
        RegisterParticipantRequest w1 = new RegisterParticipantRequest();
        w1.setName("小王");
        w1.setKind("HUMAN");
        w1.setLatitude(34.0326);
        w1.setLongitude(108.7649);
        w1.setSkills(Arrays.asList("camera", "gps"));
        live.registerParticipant(w1);

        RegisterParticipantRequest w2 = new RegisterParticipantRequest();
        w2.setName("小李");
        w2.setKind("HUMAN");
        w2.setLatitude(34.0329);
        w2.setLongitude(108.7652);
        w2.setSkills(Collections.singletonList("camera"));
        live.registerParticipant(w2);

        RegisterParticipantRequest w3 = new RegisterParticipantRequest();
        w3.setName("小赵");
        w3.setKind("HUMAN");
        w3.setLatitude(34.0390);
        w3.setLongitude(108.7760);
        w3.setSkills(Collections.singletonList("noise"));
        live.registerParticipant(w3);

        // 1. Standalone worker availability query
        AgentChatRequest checkReq = new AgentChatRequest();
        checkReq.setPrompt("现在有几个可用工人可以接长安校区图书馆的拍照任务？");
        checkReq.setWorkspaceMode("FIELD_OPS");
        AgentChatResponse checkResp = agent.chat(checkReq);
        assertFalse(checkResp.isStateChanged());
        assertEquals("check_available_workers", checkResp.getToolUsed());
        Map<String, Object> availMap = (Map<String, Object>) checkResp.getActionResult();
        assertNotNull(availMap);
        assertEquals(3, ((Number) availMap.get("onlineWorkers")).intValue());
        assertEquals(2, ((Number) availMap.get("eligibleCount")).intValue());
        assertEquals(1, ((Number) availMap.get("ineligibleCount")).intValue());

        // 2. Plain-language create + check available workers + auto-dispatch
        AgentChatRequest issueReq = new AgentChatRequest();
        issueReq.setPrompt("帮我发一个长安校区图书馆门口拍积水照片的任务，奖励50元，半径300米，要求水印，顺便告诉我现在有几个可用工人并直接下发");
        issueReq.setWorkspaceMode("FIELD_OPS");
        AgentChatResponse issueResp = agent.chat(issueReq);
        assertEquals("OFFLINE_WORKFLOW", issueResp.getMode());
        assertTrue(issueResp.isStateChanged());
        assertEquals(3, issueResp.getToolSteps().size());
        assertEquals("create_task", issueResp.getToolSteps().get(0).getToolName());
        assertEquals("check_available_workers", issueResp.getToolSteps().get(1).getToolName());
        assertEquals("dispatch_tasks", issueResp.getToolSteps().get(2).getToolName());
        assertTrue(issueResp.getToolSteps().get(0).isSuccess());
        assertTrue(issueResp.getToolSteps().get(1).isSuccess());
        assertTrue(issueResp.getToolSteps().get(2).isSuccess());

        List<LiveTaskView> tasks = live.listTasks();
        assertEquals(1, tasks.size());
        LiveTaskView created = tasks.get(0);
        assertEquals("长安校区图书馆门口拍积水照片", created.getTitle());
        assertEquals("GEO", created.getCoordinateMode());
        assertEquals(34.0325, created.getLatitude(), 1e-4);
        assertEquals(108.7648, created.getLongitude(), 1e-4);
        assertEquals(300.0, created.getGeofenceMeters(), 1e-4);
        assertEquals(50.0, created.getRewardPool(), 1e-4);
        assertEquals("MANUAL_REVIEW", created.getVerificationMode());
        assertTrue(created.isRequireWatermark());
        assertTrue(created.isOpenForClaim());
        assertTrue(created.getRequiredSkills().contains("camera"));
        assertFalse(created.getAssignedParticipantIds().isEmpty());

        assertTrue(issueResp.getReply().contains("在线工人总数：3"));
        assertTrue(issueResp.getReply().contains("可用工人数：2"));
        assertTrue(issueResp.getReply().contains("小王"));
        assertTrue(issueResp.getReply().contains("小李"));
    }

    @Test
    void testPlainLanguagePhotoTaskMatchesMobileWorkerPhotoSkillCatalog(@TempDir Path tempDir) {
        AgentChatService agent = bootAgentService(tempDir, "", "");
        LiveCrowdService live = ctx.getBean(LiveCrowdService.class);

        // Mobile /worker onboarding registers with ["photo", "gps", "noise", "air"]
        RegisterParticipantRequest mobileWorker = new RegisterParticipantRequest();
        mobileWorker.setName("手机采集员");
        mobileWorker.setKind("HUMAN");
        mobileWorker.setLatitude(34.0325);
        mobileWorker.setLongitude(108.7649);
        mobileWorker.setSkills(Arrays.asList("photo", "gps", "noise", "air"));
        live.registerParticipant(mobileWorker);

        AgentChatRequest req = new AgentChatRequest();
        req.setPrompt("帮我发一个长安校区图书馆门口拍积水照片的任务，奖励40元，直接下发");
        req.setWorkspaceMode("FIELD_OPS");
        AgentChatResponse resp = agent.chat(req);

        assertTrue(resp.isStateChanged());
        assertEquals(3, resp.getToolSteps().size());
        LiveTaskView task = live.listTasks().get(0);
        assertEquals("长安校区图书馆门口拍积水照片", task.getTitle());
        assertTrue(task.getRequiredSkills().contains("photo"));
        assertEquals(1, task.getAssignedParticipantIds().size());
        assertTrue(resp.getReply().contains("可用工人数：1"));
        assertTrue(resp.getReply().contains("手机采集员"));
    }

    @Test
    void testLlmToolCallingPlainLanguageFieldTaskDispatchAndWorkerCheck(@TempDir Path tempDir) throws Exception {
        AtomicInteger callSeq = new AtomicInteger(0);
        AtomicReference<String> createdTaskIdRef = new AtomicReference<>("");

        mockVlm = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockVlm.createContext("/v1/chat/completions", exchange -> {
            byte[] reqBytes;
            try (InputStream is = exchange.getRequestBody()) {
                reqBytes = is.readAllBytes();
            }
            JsonNode reqJson = mapper.readTree(reqBytes);
            int round = callSeq.incrementAndGet();
            String respJson;
            if (round == 1) {
                respJson = "{\"id\":\"cmpl-1\",\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":null,"
                        + "\"tool_calls\":[{\"id\":\"tc1\",\"type\":\"function\",\"function\":{\"name\":\"create_task\","
                        + "\"arguments\":\"{\\\"title\\\":\\\"启翔湖水面拍照巡检\\\",\\\"landmark\\\":\\\"启翔湖\\\",\\\"geofenceMeters\\\":280,\\\"rewardPool\\\":60,\\\"verificationMode\\\":\\\"MANUAL_REVIEW\\\",\\\"requiredSkills\\\":[\\\"camera\\\"],\\\"openForClaim\\\":true}\"}}]},"
                        + "\"finish_reason\":\"tool_calls\"}]}";
            } else if (round == 2) {
                // Extract created taskId from tool result message
                JsonNode msgs = reqJson.path("messages");
                String lastToolContent = msgs.get(msgs.size() - 1).path("content").asText();
                JsonNode toolEnv = mapper.readTree(lastToolContent);
                String tid = toolEnv.path("data").path("id").asText();
                createdTaskIdRef.set(tid);
                respJson = "{\"id\":\"cmpl-2\",\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\",\"content\":null,"
                        + "\"tool_calls\":[{\"id\":\"tc2\",\"type\":\"function\",\"function\":{\"name\":\"check_available_workers\","
                        + "\"arguments\":\"{\\\"taskId\\\":\\\"" + tid + "\\\"}\"}},"
                        + "{\"id\":\"tc3\",\"type\":\"function\",\"function\":{\"name\":\"dispatch_tasks\","
                        + "\"arguments\":\"{\\\"taskIds\\\":[\\\"" + tid + "\\\"]}\"}}]},"
                        + "\"finish_reason\":\"tool_calls\"}]}";
            } else {
                respJson = "{\"id\":\"cmpl-3\",\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\","
                        + "\"content\":\"已创建启翔湖拍照任务，当前在线 1 名可用工人（陈同学）并已自动下发。\"},"
                        + "\"finish_reason\":\"stop\"}]}";
            }
            byte[] resp = respJson.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        mockVlm.start();

        String baseUrl = "http://127.0.0.1:" + mockVlm.getAddress().getPort() + "/v1";
        AgentChatService agent = bootAgentService(tempDir, baseUrl, "crowdos-vlm-qwen2-vl-7b");
        LiveCrowdService live = ctx.getBean(LiveCrowdService.class);

        RegisterParticipantRequest w = new RegisterParticipantRequest();
        w.setName("陈同学");
        w.setKind("HUMAN");
        w.setLatitude(34.0339);
        w.setLongitude(108.7663);
        w.setSkills(Collections.singletonList("camera"));
        live.registerParticipant(w);

        AgentChatRequest req = new AgentChatRequest();
        req.setPrompt("帮我发一个启翔湖水面拍照巡检任务，奖励60元，看看有几个可用工人并直接派出去");
        req.setWorkspaceMode("FIELD_OPS");
        AgentChatResponse resp = agent.chat(req);

        assertTrue(resp.isUsedLlm());
        assertTrue(resp.isStateChanged());
        assertEquals(3, resp.getToolSteps().size());
        assertEquals("create_task", resp.getToolSteps().get(0).getToolName());
        assertEquals("check_available_workers", resp.getToolSteps().get(1).getToolName());
        assertEquals("dispatch_tasks", resp.getToolSteps().get(2).getToolName());
        assertFalse(createdTaskIdRef.get().isEmpty());
        LiveTaskView task = live.getTask(createdTaskIdRef.get());
        assertEquals("GEO", task.getCoordinateMode());
        assertEquals(34.0338, task.getLatitude(), 1e-4);
        assertEquals(1, task.getAssignedParticipantIds().size());
    }
}
