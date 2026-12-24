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
import cn.crowdos.server.model.AgentChatResponse;
import cn.crowdos.server.model.AgentToolStep;
import cn.crowdos.server.model.CitedPaperInfo;
import cn.crowdos.server.model.ExperimentAnalysisResponse;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.PrivacyConfigResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end Milestone 7 server tests covering:
 * <ol>
 *   <li>Deterministic offline multi-step CN &amp; EN agent workflows manipulating live server state;</li>
 *   <li>Mock OpenAI-compatible 2-round function-calling loop (11 tools, live mutations, zero apiKey leakage);</li>
 *   <li>{@code POST /api/v1/agent/analyze-experiment} across all 5 {@code sourceType}s in both {@code zh} and {@code en},
 *       with exact numeric grounding, valid LaTeX, and strictly verified {@code @PaperReference} citations (zero fabricated citations).</li>
 * </ol>
 */
class M7ServerFeaturesTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ConfigurableApplicationContext activeContext;
    private HttpServer mockLlmServer;

    @BeforeEach
    void beforeEach() {
        Kernel.shutdown();
    }

    @AfterEach
    void afterEach() {
        stopMockLlm();
        closeContext();
        Kernel.shutdown();
    }

    private RunningServer bootServer(Path storageDir, Path memoFile) {
        SpringApplication app = new SpringApplication(CrowdOSServerApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        ConfigurableApplicationContext ctx = app.run(
                "--server.port=0",
                "--server.address=127.0.0.1",
                "--spring.jmx.enabled=false",
                "--crowdos.storage-type=JSON",
                "--crowdos.storage-dir=" + storageDir.toAbsolutePath().toString(),
                "--crowdos.server.memo-file=" + memoFile.toAbsolutePath().toString()
        );
        this.activeContext = ctx;
        int port = ((ServletWebServerApplicationContext) ctx).getWebServer().getPort();
        return new RunningServer(ctx, port);
    }

    private void closeContext() {
        if (activeContext != null) {
            activeContext.close();
            activeContext = null;
        }
    }

    private void stopMockLlm() {
        if (mockLlmServer != null) {
            mockLlmServer.stop(0);
            mockLlmServer = null;
        }
    }

    @Test
    void offlineMultiStepCompoundWorkflowsExecuteRealStateChangesInCnAndEn(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("state"), tempDir.resolve("memo.json"));

        // 1. Compound CN workflow: load HETERO_COLLAB + select HeteroCollab + dispatch + step 2 + evaluate incentives
        String cnWorkflowPayload = "{\"prompt\":\"加载异构场景并切换 HeteroCollab 派单推进 2 步并评估激励\",\"language\":\"zh\"}";
        HttpResult cnResp = request(server.port, "POST", "/api/v1/agent/chat", cnWorkflowPayload);
        assertEquals(200, cnResp.status, "Body: " + cnResp.body);
        AgentChatResponse cnChat = objectMapper.readValue(cnResp.body, AgentChatResponse.class);
        assertEquals("OFFLINE_WORKFLOW", cnChat.getMode());
        assertFalse(cnChat.isUsedLlm());
        assertTrue(cnChat.isStateChanged());
        assertEquals("HeteroCollab", cnChat.getRecommendedAlgorithm());
        assertTrue(cnChat.getToolSteps().size() >= 5, "Expected >=5 steps, got: " + cnChat.getToolSteps().size());
        assertEquals("load_preset", cnChat.getToolSteps().get(0).getToolName());
        assertEquals("select_algorithm", cnChat.getToolSteps().get(1).getToolName());
        assertEquals("dispatch_tasks", cnChat.getToolSteps().get(2).getToolName());
        assertEquals("hybrid_step", cnChat.getToolSteps().get(3).getToolName());
        assertEquals("evaluate_incentives", cnChat.getToolSteps().get(4).getToolName());
        for (AgentToolStep step : cnChat.getToolSteps()) {
            assertTrue(step.isSuccess(), "Step failed: " + step.getToolName() + " -> " + step.getSummary());
            assertTrue(step.getStepIndex() >= 1);
            assertNotNull(step.getSummary());
        }
        assertTrue(cnChat.getReply().contains("StackelbergIncentive"));

        // Verify live state truly changed on server
        SystemSnapshotResponse snap1 = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/system/snapshot", null).body,
                SystemSnapshotResponse.class
        );
        assertEquals("HeteroCollab", snap1.getHealth().getActiveAlgorithm());
        assertEquals(24, snap1.getHealth().getTotalParticipants());
        assertEquals(18, snap1.getHealth().getTotalTasks());
        assertTrue(snap1.getHealth().getNodeTypeCounts().get("UAV").intValue() > 0);
        assertTrue(snap1.getHealth().getNodeTypeCounts().get("VEHICLE").intValue() > 0);

        // 2. Compound CN workflow: enable Geo-DP epsilon=0.5 + create aerial UAV task + dispatch
        String privacyTaskPayload = "{\"prompt\":\"开启 Geo-DP ε=0.5 创建空中巡检任务并派单\",\"language\":\"zh\"}";
        HttpResult ptResp = request(server.port, "POST", "/api/v1/agent/chat", privacyTaskPayload);
        assertEquals(200, ptResp.status);
        AgentChatResponse ptChat = objectMapper.readValue(ptResp.body, AgentChatResponse.class);
        assertEquals("OFFLINE_WORKFLOW", ptChat.getMode());
        assertTrue(ptChat.isStateChanged());
        assertEquals(3, ptChat.getToolSteps().size());
        assertEquals("configure_privacy", ptChat.getToolSteps().get(0).getToolName());
        assertEquals("create_task", ptChat.getToolSteps().get(1).getToolName());
        assertEquals("dispatch_tasks", ptChat.getToolSteps().get(2).getToolName());

        PrivacyConfigResponse privacyCfg = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/privacy/config", null).body,
                PrivacyConfigResponse.class
        );
        assertTrue(privacyCfg.isEnabled());
        assertEquals(0.5, privacyCfg.getEpsilon(), 1e-6);

        List<LiveTaskView> tasksAfter = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/tasks", null).body,
                new TypeReference<List<LiveTaskView>>() {
                }
        );
        assertEquals(19, tasksAfter.size());
        boolean foundAerial = false;
        for (LiveTaskView t : tasksAfter) {
            if (t.getTitle().contains("空中巡检")) {
                foundAerial = true;
                assertTrue(t.getAllowedNodeTypes().contains("UAV"));
            }
        }
        assertTrue(foundAerial, "Newly created UAV task must exist on live server");

        // 3. Compound CN workflow: benchmark all algorithms + draft Chinese paper analysis (chained)
        String benchAnalyzePayload = "{\"prompt\":\"对比所有算法并生成论文中文分析\",\"language\":\"zh\"}";
        HttpResult baResp = request(server.port, "POST", "/api/v1/agent/chat", benchAnalyzePayload);
        assertEquals(200, baResp.status);
        AgentChatResponse baChat = objectMapper.readValue(baResp.body, AgentChatResponse.class);
        assertEquals("OFFLINE_WORKFLOW", baChat.getMode());
        assertFalse(baChat.isStateChanged());
        assertEquals(2, baChat.getToolSteps().size());
        assertEquals("run_benchmark", baChat.getToolSteps().get(0).getToolName());
        assertEquals("analyze_experiment", baChat.getToolSteps().get(1).getToolName());
        assertTrue(baChat.getReply().contains("LaTeX"));

        // 4. Compound EN workflow: load_preset + configure_privacy + spawn_workers + select + dispatch + step + incentives
        String enPayload = "{\"prompt\":\"Load HETERO_COLLAB preset, enable Geo-DP epsilon=0.4, spawn 3 UAV workers, select HeteroCollab, dispatch tasks, advance 2 steps, and evaluate incentives\",\"language\":\"en\",\"maxSteps\":7}";
        HttpResult enResp = request(server.port, "POST", "/api/v1/agent/chat", enPayload);
        assertEquals(200, enResp.status);
        AgentChatResponse enChat = objectMapper.readValue(enResp.body, AgentChatResponse.class);
        assertEquals("OFFLINE_WORKFLOW", enChat.getMode());
        assertTrue(enChat.isStateChanged());
        assertEquals(7, enChat.getToolSteps().size());
        assertEquals("load_preset", enChat.getToolSteps().get(0).getToolName());
        assertEquals("configure_privacy", enChat.getToolSteps().get(1).getToolName());
        assertEquals("spawn_workers", enChat.getToolSteps().get(2).getToolName());

        // Verify load_preset ran BEFORE configure_privacy so Geo-DP stayed enabled with epsilon=0.4
        PrivacyConfigResponse privacyAfterEn = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/privacy/config", null).body,
                PrivacyConfigResponse.class
        );
        assertTrue(privacyAfterEn.isEnabled());
        assertEquals(0.4, privacyAfterEn.getEpsilon(), 1e-6);

        SystemSnapshotResponse snapAfterEn = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/system/snapshot", null).body,
                SystemSnapshotResponse.class
        );
        assertEquals(27, snapAfterEn.getHealth().getTotalParticipants());
    }

    @Test
    void mockOpenAiTwoRoundToolCallingLoopExecutesLiveToolsAndNeverEchoesApiKey(@TempDir Path tempDir) throws Exception {
        final String secretApiKey = "sk-m7-super-secret-never-echo-9988";
        final AtomicInteger roundCounter = new AtomicInteger(0);
        final List<JsonNode> receivedBodies = new CopyOnWriteArrayList<>();
        final List<String> receivedAuthHeaders = new CopyOnWriteArrayList<>();

        mockLlmServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockLlmServer.createContext("/v1/chat/completions", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                String auth = exchange.getRequestHeaders().getFirst("Authorization");
                receivedAuthHeaders.add(auth == null ? "" : auth);
                String body = readStream(exchange.getRequestBody());
                receivedBodies.add(objectMapper.readTree(body));

                int callIdx = roundCounter.incrementAndGet();
                String respJson;
                if (callIdx == 1) {
                    respJson = "{"
                            + "\"id\":\"chatcmpl-m7-round1\","
                            + "\"choices\":[{"
                            + "\"index\":0,"
                            + "\"message\":{"
                            + "\"role\":\"assistant\","
                            + "\"content\":null,"
                            + "\"tool_calls\":["
                            + "{\"id\":\"call_1\",\"type\":\"function\",\"function\":{\"name\":\"load_preset\",\"arguments\":\"{\\\"preset\\\":\\\"HETERO_COLLAB\\\",\\\"seed\\\":42,\\\"clearExisting\\\":true}\"}},"
                            + "{\"id\":\"call_2\",\"type\":\"function\",\"function\":{\"name\":\"dispatch_tasks\",\"arguments\":\"{\\\"algorithm\\\":\\\"HeteroCollab\\\"}\"}}"
                            + "]"
                            + "},"
                            + "\"finish_reason\":\"tool_calls\""
                            + "}]}";
                } else {
                    respJson = "{"
                            + "\"id\":\"chatcmpl-m7-round2\","
                            + "\"choices\":[{"
                            + "\"index\":0,"
                            + "\"message\":{"
                            + "\"role\":\"assistant\","
                            + "\"content\":\"Loaded HETERO_COLLAB and dispatched tasks with HeteroCollab via live tool calls.\""
                            + "},"
                            + "\"finish_reason\":\"stop\""
                            + "}]}";
                }
                byte[] bytes = respJson.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            }
        });
        mockLlmServer.start();
        int llmPort = mockLlmServer.getAddress().getPort();

        RunningServer server = bootServer(tempDir.resolve("state"), tempDir.resolve("memo.json"));

        Map<String, Object> reqMap = new LinkedHashMap<>();
        reqMap.put("prompt", "Load HETERO_COLLAB and dispatch tasks using HeteroCollab");
        reqMap.put("baseUrl", "http://127.0.0.1:" + llmPort + "/v1");
        reqMap.put("apiKey", secretApiKey);
        reqMap.put("model", "mock-gpt-4o-mini");
        reqMap.put("language", "en");
        reqMap.put("maxSteps", Integer.valueOf(6));

        HttpResult chatHttp = request(server.port, "POST", "/api/v1/agent/chat", objectMapper.writeValueAsString(reqMap));
        assertEquals(200, chatHttp.status, "Body: " + chatHttp.body);
        assertFalse(chatHttp.body.contains(secretApiKey), "apiKey MUST NEVER be echoed anywhere in response body!");

        AgentChatResponse chatResp = objectMapper.readValue(chatHttp.body, AgentChatResponse.class);
        assertTrue(chatResp.isUsedLlm());
        assertEquals("LLM_TOOL_CALLING", chatResp.getMode());
        assertTrue(chatResp.isStateChanged());
        assertEquals(2, chatResp.getToolSteps().size());
        assertEquals("load_preset", chatResp.getToolSteps().get(0).getToolName());
        assertTrue(chatResp.getToolSteps().get(0).isSuccess());
        assertEquals("dispatch_tasks", chatResp.getToolSteps().get(1).getToolName());
        assertTrue(chatResp.getToolSteps().get(1).isSuccess());
        assertTrue(chatResp.getReply().contains("HETERO_COLLAB"));
        assertEquals("HeteroCollab", chatResp.getRecommendedAlgorithm());

        // Verify mock OpenAI received exactly 2 rounds with Bearer auth & all 12 tools
        assertEquals(2, roundCounter.get());
        assertEquals("Bearer " + secretApiKey, receivedAuthHeaders.get(0));
        JsonNode round1Body = receivedBodies.get(0);
        assertEquals("auto", round1Body.path("tool_choice").asText());
        assertEquals(12, round1Body.path("tools").size());
        Set<String> toolNames = new HashSet<>();
        for (JsonNode t : round1Body.path("tools")) {
            toolNames.add(t.path("function").path("name").asText());
        }
        assertEquals(new HashSet<>(Arrays.asList(
                "get_live_snapshot", "load_preset", "create_task", "check_available_workers", "spawn_workers",
                "select_algorithm", "dispatch_tasks", "hybrid_step", "configure_privacy",
                "evaluate_incentives", "run_benchmark", "analyze_experiment"
        )), toolNames);

        // Verify round 2 received role=tool messages for both calls
        JsonNode round2Msgs = receivedBodies.get(1).path("messages");
        int toolMsgCount = 0;
        for (JsonNode m : round2Msgs) {
            if ("tool".equals(m.path("role").asText())) {
                toolMsgCount++;
            }
        }
        assertEquals(2, toolMsgCount);

        // Verify real live server state reflects the tool calls
        SystemSnapshotResponse snap = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/system/snapshot", null).body,
                SystemSnapshotResponse.class
        );
        assertEquals(24, snap.getHealth().getTotalParticipants());
        assertEquals(18, snap.getHealth().getTotalTasks());
        assertTrue(snap.getAssignments().size() > 0);
    }

    @Test
    void analyzeExperimentCoversAllFiveSourcesInZhAndEnWithStrictZeroFakeCitations(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("state"), tempDir.resolve("memo.json"));

        // ---------------------------------------------------------------------
        // 1. BENCHMARK (mixed verified @PaperReference + non-paper SPI + baseline)
        // ---------------------------------------------------------------------
        HttpResult benchHttp = request(server.port, "POST", "/api/v1/benchmark/run",
                "{\"algorithms\":[\"RobustTA\",\"STCorrelatedMTA\",\"HeteroCollab\",\"T_Most\"],\"preset\":\"CAMPUS_MCS\",\"seed\":42,\"seedCount\":2,\"enableReliability\":true,\"enableNoise\":true}");
        assertEquals(200, benchHttp.status);
        Map<String, Object> benchPayload = objectMapper.readValue(
                benchHttp.body, new TypeReference<Map<String, Object>>() {
                }
        );
        String benchBibtex = String.valueOf(benchPayload.get("bibtex"));

        for (String lang : Arrays.asList("zh", "en")) {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("sourceType", "BENCHMARK");
            req.put("language", lang);
            req.put("focusMetric", "completionRate");
            req.put("payload", benchPayload);

            HttpResult respHttp = request(server.port, "POST", "/api/v1/agent/analyze-experiment",
                    objectMapper.writeValueAsString(req));
            assertEquals(200, respHttp.status, "Body: " + respHttp.body);
            ExperimentAnalysisResponse analysis = objectMapper.readValue(respHttp.body, ExperimentAnalysisResponse.class);
            assertEquals("BENCHMARK", analysis.getSourceType());
            assertEquals(lang, analysis.getLanguage());
            assertFalse(analysis.isUsedLlm());
            assertFalse(analysis.getExecutiveSummary().trim().isEmpty());
            assertTrue(analysis.getKeyFindings().size() >= 3);
            assertTrue(analysis.getLatexDiscussionSnippet().contains("\\pm"));
            assertTrue(analysis.getMarkdownReport().contains("# "));
            assertNotNull(analysis.getGroundedMetrics().get("topAlgorithm"));
            assertNotNull(analysis.getGroundedMetrics().get("topVsBaseline"));

            // Strict academic integrity: ONLY RobustTA and STCorrelatedMTA have @PaperReference!
            assertEquals(2, analysis.getCitedPapers().size());
            Set<String> citedAlgos = new HashSet<>();
            for (CitedPaperInfo cp : analysis.getCitedPapers()) {
                citedAlgos.add(cp.getAlgorithmName());
                assertTrue(benchBibtex.contains(cp.getCiteKey()),
                        "CiteKey " + cp.getCiteKey() + " must match BibTexExporter key in: " + benchBibtex);
            }
            assertEquals(new HashSet<>(Arrays.asList("RobustTA", "STCorrelatedMTA")), citedAlgos);
            assertFalse(citedAlgos.contains("HeteroCollab"));
            assertFalse(citedAlgos.contains("T_Most"));
        }

        // Strict academic integrity check: benchmark with ONLY non-paper algorithms -> ZERO citations & ZERO "IEEE TMC"
        HttpResult nonPaperBenchHttp = request(server.port, "POST", "/api/v1/benchmark/run",
                "{\"algorithms\":[\"HeteroCollab\",\"StackelbergIncentive\",\"T_Most\"],\"preset\":\"HETERO_COLLAB\",\"seed\":42,\"seedCount\":1}");
        assertEquals(200, nonPaperBenchHttp.status);
        Map<String, Object> nonPaperBenchPayload = objectMapper.readValue(
                nonPaperBenchHttp.body, new TypeReference<Map<String, Object>>() {
                }
        );
        Map<String, Object> nonPaperReq = new LinkedHashMap<>();
        nonPaperReq.put("sourceType", "BENCHMARK");
        nonPaperReq.put("language", "en");
        nonPaperReq.put("payload", nonPaperBenchPayload);
        HttpResult nonPaperRespHttp = request(server.port, "POST", "/api/v1/agent/analyze-experiment",
                objectMapper.writeValueAsString(nonPaperReq));
        assertEquals(200, nonPaperRespHttp.status);
        ExperimentAnalysisResponse nonPaperAnalysis = objectMapper.readValue(
                nonPaperRespHttp.body, ExperimentAnalysisResponse.class
        );
        assertEquals(0, nonPaperAnalysis.getCitedPapers().size(), "Non-paper algorithms must have ZERO citedPapers");
        assertFalse(nonPaperAnalysis.getLatexDiscussionSnippet().contains("\\cite{"),
                "LaTeX snippet for non-paper algorithms must contain ZERO \\cite{}");
        assertFalse(nonPaperAnalysis.getLatexDiscussionSnippet().contains("IEEE TMC"),
                "LaTeX snippet for HeteroCollab/StackelbergIncentive/T_Most must NEVER contain IEEE TMC");
        assertFalse(nonPaperAnalysis.getExecutiveSummary().contains("IEEE TMC"));

        // ---------------------------------------------------------------------
        // 2. SWEEP (MALICIOUS_RATIO across RobustTA + T_Most)
        // ---------------------------------------------------------------------
        HttpResult sweepHttp = request(server.port, "POST", "/api/v1/experiments/sweep",
                "{\"parameter\":\"MALICIOUS_RATIO\",\"values\":[0.0,0.3],\"algorithms\":[\"RobustTA\",\"T_Most\"],\"preset\":\"ROBUST_STRESS\",\"seed\":42,\"seedsPerPoint\":2,\"metric\":\"completionRate\"}");
        assertEquals(200, sweepHttp.status);
        Map<String, Object> sweepPayload = objectMapper.readValue(
                sweepHttp.body, new TypeReference<Map<String, Object>>() {
                }
        );
        for (String lang : Arrays.asList("zh", "en")) {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("sourceType", "SWEEP");
            req.put("language", lang);
            req.put("payload", sweepPayload);
            HttpResult respHttp = request(server.port, "POST", "/api/v1/agent/analyze-experiment",
                    objectMapper.writeValueAsString(req));
            assertEquals(200, respHttp.status);
            ExperimentAnalysisResponse analysis = objectMapper.readValue(respHttp.body, ExperimentAnalysisResponse.class);
            assertEquals("SWEEP", analysis.getSourceType());
            assertEquals(lang, analysis.getLanguage());
            assertFalse(analysis.getLatexDiscussionSnippet().trim().isEmpty());
            assertNotNull(analysis.getGroundedMetrics().get("algorithmTrends"));
            assertNotNull(analysis.getGroundedMetrics().get("bestAtExtreme"));
            assertEquals(1, analysis.getCitedPapers().size());
            assertEquals("RobustTA", analysis.getCitedPapers().get(0).getAlgorithmName());
        }

        // ---------------------------------------------------------------------
        // 3. INCENTIVE (StackelbergIncentive + PrivacyTruthfulAuction + FirstPriceBaseline)
        // ---------------------------------------------------------------------
        HttpResult incHttp = request(server.port, "POST", "/api/v1/incentives/evaluate",
                "{\"budgetLimit\":60.0,\"useCurrentParticipants\":false,\"participantCount\":12,\"seed\":42}");
        assertEquals(200, incHttp.status);
        Map<String, Object> incPayload = objectMapper.readValue(
                incHttp.body, new TypeReference<Map<String, Object>>() {
                }
        );
        for (String lang : Arrays.asList("zh", "en")) {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("sourceType", "INCENTIVE");
            req.put("language", lang);
            req.put("payload", incPayload);
            HttpResult respHttp = request(server.port, "POST", "/api/v1/agent/analyze-experiment",
                    objectMapper.writeValueAsString(req));
            assertEquals(200, respHttp.status);
            ExperimentAnalysisResponse analysis = objectMapper.readValue(respHttp.body, ExperimentAnalysisResponse.class);
            assertEquals("INCENTIVE", analysis.getSourceType());
            assertEquals(lang, analysis.getLanguage());
            assertTrue(analysis.getLatexDiscussionSnippet().contains("StackelbergIncentive"));
            assertTrue(analysis.getLatexDiscussionSnippet().contains("PrivacyTruthfulAuction"));
            assertTrue(analysis.getLatexDiscussionSnippet().contains("FirstPriceBaseline"));
            // ONLY PrivacyTruthfulAuction has @PaperReference!
            assertEquals(1, analysis.getCitedPapers().size());
            assertEquals("PrivacyTruthfulAuction", analysis.getCitedPapers().get(0).getAlgorithmName());
            assertFalse(analysis.getLatexDiscussionSnippet().contains("StackelbergIncentive~\\cite{"),
                    "StackelbergIncentive must NEVER receive a fabricated \\cite{}");
        }

        // ---------------------------------------------------------------------
        // 4. PRIVACY_TRADEOFF (HeteroCollab -> zero citedPapers, knee epsilon computed)
        // ---------------------------------------------------------------------
        HttpResult tradeoffHttp = request(server.port, "POST", "/api/v1/privacy/tradeoff",
                "{\"epsilons\":[0.2,0.5,1.0,2.0],\"algorithm\":\"HeteroCollab\",\"preset\":\"HETERO_COLLAB\",\"seed\":42,\"seedsPerPoint\":1}");
        assertEquals(200, tradeoffHttp.status);
        Map<String, Object> tradeoffPayload = objectMapper.readValue(
                tradeoffHttp.body, new TypeReference<Map<String, Object>>() {
                }
        );
        for (String lang : Arrays.asList("zh", "en")) {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("sourceType", "PRIVACY_TRADEOFF");
            req.put("language", lang);
            req.put("payload", tradeoffPayload);
            HttpResult respHttp = request(server.port, "POST", "/api/v1/agent/analyze-experiment",
                    objectMapper.writeValueAsString(req));
            assertEquals(200, respHttp.status);
            ExperimentAnalysisResponse analysis = objectMapper.readValue(respHttp.body, ExperimentAnalysisResponse.class);
            assertEquals("PRIVACY_TRADEOFF", analysis.getSourceType());
            assertEquals(lang, analysis.getLanguage());
            assertNotNull(analysis.getGroundedMetrics().get("kneeEpsilon"));
            assertNotNull(analysis.getGroundedMetrics().get("meanTheoryEmpiricalGap"));
            assertEquals(0, analysis.getCitedPapers().size());
            assertFalse(analysis.getLatexDiscussionSnippet().contains("\\cite{"));
            assertFalse(analysis.getLatexDiscussionSnippet().contains("IEEE TMC"));
        }

        // ---------------------------------------------------------------------
        // 5. LIVE_SNAPSHOT (reads directly from LiveCrowdService when payload omitted)
        // ---------------------------------------------------------------------
        assertEquals(200, request(server.port, "POST", "/api/v1/hybrid/preset",
                "{\"preset\":\"HETERO_COLLAB\",\"seed\":42,\"clearExisting\":true}").status);
        assertEquals(200, request(server.port, "PUT", "/api/v1/privacy/config",
                "{\"enabled\":true,\"epsilon\":0.5,\"seed\":42}").status);
        assertEquals(200, request(server.port, "POST", "/api/v1/hybrid/step",
                "{\"seed\":42,\"autoDispatch\":true,\"autoEvaluate\":true}").status);

        for (String lang : Arrays.asList("zh", "en")) {
            Map<String, Object> req = new LinkedHashMap<>();
            req.put("sourceType", "LIVE_SNAPSHOT");
            req.put("language", lang);
            HttpResult respHttp = request(server.port, "POST", "/api/v1/agent/analyze-experiment",
                    objectMapper.writeValueAsString(req));
            assertEquals(200, respHttp.status);
            ExperimentAnalysisResponse analysis = objectMapper.readValue(respHttp.body, ExperimentAnalysisResponse.class);
            assertEquals("LIVE_SNAPSHOT", analysis.getSourceType());
            assertEquals(lang, analysis.getLanguage());
            assertEquals(Boolean.TRUE, analysis.getGroundedMetrics().get("privacyEnabled"));
            assertEquals(Integer.valueOf(24), analysis.getGroundedMetrics().get("totalParticipants"));
            assertNotNull(analysis.getGroundedMetrics().get("fleetBreakdown"));
            assertNotNull(analysis.getGroundedMetrics().get("avgBatteryLevel"));
            assertFalse(analysis.getLatexDiscussionSnippet().trim().isEmpty());
        }

        // 6. Invalid sourceType returns 400 Bad Request
        HttpResult badSourceResp = request(server.port, "POST", "/api/v1/agent/analyze-experiment",
                "{\"sourceType\":\"BOGUS_TYPE\",\"language\":\"en\"}");
        assertEquals(400, badSourceResp.status);

        // 7. OpenAPI 3.0.3 documents /api/v1/agent/analyze-experiment and all M7 schemas
        HttpResult openApiResp = request(server.port, "GET", "/api/v1/openapi.json", null);
        assertEquals(200, openApiResp.status);
        JsonNode openApi = objectMapper.readTree(openApiResp.body);
        assertTrue(openApi.path("paths").has("/api/v1/agent/analyze-experiment"));
        JsonNode schemas = openApi.path("components").path("schemas");
        assertTrue(schemas.has("AgentToolStep"));
        assertTrue(schemas.has("CitedPaperInfo"));
        assertTrue(schemas.has("ExperimentAnalysisRequest"));
        assertTrue(schemas.has("ExperimentAnalysisResponse"));
    }

    @Test
    void analyzeExperimentRejectsHallucinatedCitationsDuringLlmPolishing(@TempDir Path tempDir) throws Exception {
        final String secretKey = "sk-m7-polish-secret-777";
        mockLlmServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockLlmServer.createContext("/v1/chat/completions", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                readStream(exchange.getRequestBody());
                // Deliberately return a fabricated \cite{fake2099_hetero} in LaTeX alongside clean summary
                Map<String, Object> inner = new LinkedHashMap<>();
                inner.put("executiveSummary", "Polished grounded live summary.");
                inner.put("keyFindings", Arrays.asList("Polished finding 1"));
                inner.put("latexDiscussionSnippet", "Hallucinated HeteroCollab~\\cite{fake2099_hetero} in IEEE TMC.");
                String contentStr = objectMapper.writeValueAsString(inner);

                Map<String, Object> message = new LinkedHashMap<>();
                message.put("role", "assistant");
                message.put("content", contentStr);
                Map<String, Object> choice = new LinkedHashMap<>();
                choice.put("message", message);
                Map<String, Object> envelope = new LinkedHashMap<>();
                envelope.put("choices", Arrays.asList(choice));
                byte[] bytes = objectMapper.writeValueAsBytes(envelope);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            }
        });
        mockLlmServer.start();
        int llmPort = mockLlmServer.getAddress().getPort();

        RunningServer server = bootServer(tempDir.resolve("state"), tempDir.resolve("memo.json"));
        assertEquals(200, request(server.port, "PUT", "/api/v1/algorithms/active",
                "{\"algorithm\":\"HeteroCollab\"}").status);

        Map<String, Object> req = new LinkedHashMap<>();
        req.put("sourceType", "LIVE_SNAPSHOT");
        req.put("language", "en");
        req.put("baseUrl", "http://127.0.0.1:" + llmPort + "/v1");
        req.put("apiKey", secretKey);
        req.put("model", "mock-polish");

        HttpResult respHttp = request(server.port, "POST", "/api/v1/agent/analyze-experiment",
                objectMapper.writeValueAsString(req));
        assertEquals(200, respHttp.status);
        assertFalse(respHttp.body.contains(secretKey), "apiKey must never appear in response");

        ExperimentAnalysisResponse analysis = objectMapper.readValue(respHttp.body, ExperimentAnalysisResponse.class);
        assertTrue(analysis.isUsedLlm());
        assertEquals("Polished grounded live summary.", analysis.getExecutiveSummary());
        assertFalse(analysis.getLatexDiscussionSnippet().contains("fake2099_hetero"),
                "Fabricated \\cite{} from LLM must be rejected");
        assertFalse(analysis.getLatexDiscussionSnippet().contains("IEEE TMC"),
                "Fabricated IEEE TMC from LLM must be rejected for non-paper HeteroCollab");
    }

    private HttpResult request(int port, String method, String path, String jsonBody) throws IOException {
        URL url = new URL("http://127.0.0.1:" + port + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(30000);
        if (jsonBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(bytes);
            }
        }
        int status = conn.getResponseCode();
        InputStream stream = (status >= 400) ? conn.getErrorStream() : conn.getInputStream();
        String body = readStream(stream);
        conn.disconnect();
        return new HttpResult(status, body);
    }

    private static String readStream(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[2048];
            int len;
            while ((len = in.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static final class RunningServer {
        private final ConfigurableApplicationContext context;
        private final int port;

        private RunningServer(ConfigurableApplicationContext context, int port) {
            this.context = context;
            this.port = port;
        }
    }

    private static final class HttpResult {
        private final int status;
        private final String body;

        private HttpResult(int status, String body) {
            this.status = status;
            this.body = body;
        }
    }
}
