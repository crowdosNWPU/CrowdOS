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

import cn.crowdos.cli.service.CrowdOSFacade;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrowdOSAgentTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void shouldRouteOfflineBilingualIntentsAndRecallMemo(@TempDir Path tempDir) throws Exception {
        CrowdOSFacade facade = new CrowdOSFacade();
        Path memoPath = tempDir.resolve("offline-memo.json");
        TaskMemoStore memoStore = new TaskMemoStore(memoPath);
        CrowdOSAgent agent = new CrowdOSAgent(facade, memoStore, null);
        assertFalse(agent.isLlmModeEnabled());

        // Constraint-based recommendations (CN + EN)
        assertTrue(agent.handlePrompt("推荐支持任务依赖图DAG的调度算法").contains("CompactDAG"));
        assertTrue(agent.handlePrompt("which algorithm handles multi-skill team collaboration?").contains("OnlineMultiSkill"));
        assertTrue(agent.handlePrompt("工人经常爽约需要鲁棒冗余派单").contains("RobustTA"));
        assertTrue(agent.handlePrompt("privacy truthful reverse auction incentive").contains("PrivacyTruthfulAuction"));
        assertTrue(agent.handlePrompt("时空相关性多任务预算分配").contains("STCorrelatedMTA"));

        // Scenario generation & benchmark & scaffold in offline mode
        Path genOut = tempDir.resolve("gen.json");
        String genResp = agent.handlePrompt("generate ROBUST_STRESS scenario seed=9 tasks=5 participants=8 " + genOut);
        assertTrue(genResp.contains("ROBUST_STRESS"));
        assertTrue(Files.exists(genOut));

        String benchResp = agent.handlePrompt("benchmark RobustTA and T_Most on ROBUST_STRESS seed=9");
        assertTrue(benchResp.contains("| RobustTA |"));
        assertTrue(benchResp.contains("| T_Most |"));

        Path pluginDir = tempDir.resolve("agent-plugin");
        String scaffoldResp = agent.handlePrompt("scaffold plugin name=AgentAlgo package=cn.agent.spi out=" + pluginDir);
        assertTrue(scaffoldResp.contains("AgentAlgo"));
        assertTrue(Files.exists(pluginDir.resolve("pom.xml")));

        // Repeating a prompt triggers MeCo Memo Recall and increments hitCount cleanly
        String repeated = agent.handlePrompt("工人经常爽约需要鲁棒冗余派单");
        assertTrue(repeated.contains("[MeCo Memo Recall"));
        assertTrue(repeated.contains("hits=2"));
        assertTrue(repeated.contains("RobustTA"));
    }

    @Test
    void shouldHandleM4DatasetImportSweepAndPublicationExportsOffline(@TempDir Path tempDir) throws Exception {
        CrowdOSFacade facade = new CrowdOSFacade();
        TaskMemoStore memoStore = new TaskMemoStore(tempDir.resolve("m4-memo.json"));
        CrowdOSAgent agent = new CrowdOSAgent(facade, memoStore, null);

        String listDs = agent.handlePrompt("列出内置数据集");
        assertTrue(listDs.contains("geolife_sample"));
        assertTrue(listDs.contains("foursquare_sample"));

        Path importedOut = tempDir.resolve("agent-geolife.json");
        String importResp = agent.handlePrompt("import geolife sample dataset seed=42 " + importedOut);
        assertTrue(importResp.contains("geolife_sample"));
        assertTrue(Files.exists(importedOut));

        String sweepResp = agent.handlePrompt("sweep reliability floor for RobustTA and T_Most format latex");
        assertTrue(sweepResp.contains("\\begin{table*}"));
        assertTrue(sweepResp.contains("RobustTA"));

        String latexBench = agent.handlePrompt("benchmark RobustTA and T_Most on geolife_sample seeds=2 format latex");
        assertTrue(latexBench.contains("\\begin{table*}"));
        assertTrue(latexBench.contains("\\toprule"));

        String bibResp = agent.handlePrompt("export bibtex for RobustTA and CompactDAG");
        assertTrue(bibResp.contains("@misc{crowdos_nwpu"));
        assertTrue(bibResp.contains("RobustTA"));
        assertTrue(bibResp.contains("CompactDAG"));
    }

    @Test
    void shouldExecuteLlmToolCallingLoopAndPersistMemoWithMockHttpServer(@TempDir Path tempDir) throws Exception {
        final AtomicInteger callCounter = new AtomicInteger(0);
        final List<JsonNode> capturedRequests = new ArrayList<>();
        final List<String> capturedAuthHeaders = new ArrayList<>();

        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                String auth = exchange.getRequestHeaders().getFirst("Authorization");
                capturedAuthHeaders.add(auth);
                String body = readUtf8(exchange.getRequestBody());
                JsonNode reqJson = MAPPER.readTree(body);
                capturedRequests.add(reqJson);

                int step = callCounter.incrementAndGet();
                ObjectNode resp = MAPPER.createObjectNode();
                ArrayNode choices = MAPPER.createArrayNode();
                ObjectNode choice = MAPPER.createObjectNode();
                ObjectNode msg = MAPPER.createObjectNode();
                msg.put("role", "assistant");

                if (step == 1) {
                    msg.putNull("content");
                    ArrayNode toolCalls = MAPPER.createArrayNode();

                    ObjectNode tc1 = MAPPER.createObjectNode();
                    tc1.put("id", "call_1");
                    tc1.put("type", "function");
                    ObjectNode fn1 = MAPPER.createObjectNode();
                    fn1.put("name", "crowdos_list_algorithms");
                    fn1.put("arguments", "{\"papersOnly\":true}");
                    tc1.set("function", fn1);
                    toolCalls.add(tc1);

                    ObjectNode tc2 = MAPPER.createObjectNode();
                    tc2.put("id", "call_2");
                    tc2.put("type", "function");
                    ObjectNode fn2 = MAPPER.createObjectNode();
                    fn2.put("name", "crowdos_run_benchmark");
                    fn2.put("arguments",
                            "{\"algorithms\":[\"RobustTA\",\"T_Most\"],\"preset\":\"ROBUST_STRESS\",\"seed\":42,\"timeSlots\":1,\"enableReliability\":true,\"format\":\"md\"}");
                    tc2.set("function", fn2);
                    toolCalls.add(tc2);

                    msg.set("tool_calls", toolCalls);
                    choice.put("finish_reason", "tool_calls");
                } else if (step == 2) {
                    msg.put("content", "Benchmark complete: RobustTA outperformed T_Most on ROBUST_STRESS.");
                    choice.put("finish_reason", "stop");
                } else {
                    msg.put("content", "Reused verified MeCo memo: use RobustTA for ROBUST_STRESS.");
                    choice.put("finish_reason", "stop");
                }

                choice.set("message", msg);
                choices.add(choice);
                resp.set("choices", choices);

                byte[] bytes = MAPPER.writeValueAsBytes(resp);
                exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            }
        });
        server.start();

        try {
            int port = server.getAddress().getPort();
            String baseUrl = "http://127.0.0.1:" + port + "/v1";
            OpenAiCompatibleClient client = new OpenAiCompatibleClient(baseUrl, "test-api-key", "mock-gpt");

            Path memoFile = tempDir.resolve("llm-memo.json");
            TaskMemoStore memoStore = new TaskMemoStore(memoFile);
            CrowdOSAgent agent = new CrowdOSAgent(new CrowdOSFacade(), memoStore, client);
            assertTrue(agent.isLlmModeEnabled());

            String answer = agent.handlePrompt("Compare RobustTA and T_Most under worker dropout stress");
            assertEquals("Benchmark complete: RobustTA outperformed T_Most on ROBUST_STRESS.", answer);
            assertEquals(2, callCounter.get());
            assertEquals("Bearer test-api-key", capturedAuthHeaders.get(0));

            // Request 1 must send all 11 tools
            JsonNode req1 = capturedRequests.get(0);
            assertEquals("mock-gpt", req1.get("model").asText());
            assertEquals(11, req1.get("tools").size());
            boolean hasImportTool = false;
            boolean hasSweepTool = false;
            boolean hasLiveSnapshotTool = false;
            boolean hasLiveActionTool = false;
            boolean hasAnalyzeTool = false;
            for (JsonNode tool : req1.get("tools")) {
                String name = tool.at("/function/name").asText();
                if ("crowdos_import_dataset".equals(name)) {
                    hasImportTool = true;
                }
                if ("crowdos_run_sweep".equals(name)) {
                    hasSweepTool = true;
                }
                if ("crowdos_live_snapshot".equals(name)) {
                    hasLiveSnapshotTool = true;
                }
                if ("crowdos_live_action".equals(name)) {
                    hasLiveActionTool = true;
                }
                if ("crowdos_analyze_experiment".equals(name)) {
                    hasAnalyzeTool = true;
                }
            }
            assertTrue(hasImportTool);
            assertTrue(hasSweepTool);
            assertTrue(hasLiveSnapshotTool);
            assertTrue(hasLiveActionTool);
            assertTrue(hasAnalyzeTool);

            // Request 2 must carry the two real tool execution outputs
            JsonNode req2Messages = capturedRequests.get(1).get("messages");
            boolean foundAlgoToolResult = false;
            boolean foundBenchmarkToolResult = false;
            for (JsonNode m : req2Messages) {
                if ("tool".equals(m.path("role").asText())) {
                    String content = m.path("content").asText();
                    if ("call_1".equals(m.path("tool_call_id").asText()) && content.contains("RobustTA")) {
                        foundAlgoToolResult = true;
                    }
                    if ("call_2".equals(m.path("tool_call_id").asText()) && content.contains("| RobustTA |")) {
                        foundBenchmarkToolResult = true;
                    }
                }
            }
            assertTrue(foundAlgoToolResult);
            assertTrue(foundBenchmarkToolResult);

            // Verify MeCo memo was persisted with tool sequence
            TaskMemoStore reloaded = new TaskMemoStore(memoFile);
            assertEquals(1, reloaded.size());
            TaskMemoEntry saved = reloaded.listAll().get(0);
            assertEquals("llm_tool_plan", saved.getActionType());
            assertEquals(2, saved.getToolSequence().size());
            assertEquals("crowdos_list_algorithms", saved.getToolSequence().get(0));
            assertEquals("crowdos_run_benchmark", saved.getToolSequence().get(1));

            // Second similar prompt injects MeCo Memo Hint into system prompt and increments hitCount
            String secondAnswer = agent.handlePrompt("Compare RobustTA and T_Most under worker dropout stress");
            assertTrue(secondAnswer.contains("RobustTA"));
            assertEquals(3, callCounter.get());
            String systemPromptReq3 = capturedRequests.get(2).get("messages").get(0).get("content").asText();
            assertTrue(systemPromptReq3.contains("[MeCo Task Memoization Hint]"));
            assertEquals(2, memoStore.listAll().get(0).getHitCount());
        } finally {
            server.stop(0);
        }
    }

    private static String readUtf8(InputStream in) throws IOException {
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = stream.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
