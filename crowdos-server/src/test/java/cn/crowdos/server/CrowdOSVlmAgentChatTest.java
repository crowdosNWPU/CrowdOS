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
import cn.crowdos.server.service.AgentChatService;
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
                "--crowdos.server.data-dir=" + tempDir.resolve("data").toAbsolutePath(),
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
}
