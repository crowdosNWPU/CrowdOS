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
package cn.crowdos.cli.command;

import cn.crowdos.cli.CrowdOSCliMain;
import cn.crowdos.cli.mcp.McpStdioServer;
import cn.crowdos.cli.service.CrowdOSFacade;
import cn.crowdos.cli.service.LiveServerHttpClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Milestone 7 verification suite for {@link LiveServerHttpClient}, the 3 new live-bridge
 * MCP tools ({@code crowdos_live_snapshot}, {@code crowdos_live_action},
 * {@code crowdos_analyze_experiment}), offline statistical analysis fallback with strict
 * zero-fabricated-citations enforcement, and the {@code crowdos live} CLI subcommands.
 */
class CrowdOSM7LiveBridgeTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TEST_PASSCODE = "NWPU26";

    private static final class CapturedCall {
        final String method;
        final String path;
        final String passcodeHeader;
        final JsonNode body;

        CapturedCall(String method, String path, String passcodeHeader, JsonNode body) {
            this.method = method;
            this.path = path;
            this.passcodeHeader = passcodeHeader;
            this.body = body;
        }
    }

    private static final class StubLiveServer implements AutoCloseable {
        final HttpServer server;
        final String baseUrl;
        final List<CapturedCall> calls = Collections.synchronizedList(new ArrayList<CapturedCall>());

        StubLiveServer(final String requiredPasscode) throws IOException {
            this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            this.server.createContext("/api/v1/", new HttpHandler() {
                @Override
                public void handle(HttpExchange exchange) throws IOException {
                    String method = exchange.getRequestMethod();
                    String path = exchange.getRequestURI().getPath();
                    String passcode = exchange.getRequestHeaders().getFirst(LiveServerHttpClient.HEADER_PASSCODE);
                    String rawBody = readUtf8(exchange.getRequestBody());
                    JsonNode parsedBody = (rawBody == null || rawBody.trim().isEmpty())
                            ? MAPPER.createObjectNode()
                            : MAPPER.readTree(rawBody);
                    calls.add(new CapturedCall(method, path, passcode, parsedBody));

                    if (requiredPasscode != null && !requiredPasscode.equals(passcode)) {
                        ObjectNode err = MAPPER.createObjectNode();
                        err.put("error", "UNAUTHORIZED");
                        err.put("message", "Invalid or missing X-CrowdOS-Passcode");
                        sendJson(exchange, 401, err);
                        return;
                    }

                    if ("/api/v1/system/health".equals(path) && "GET".equals(method)) {
                        ObjectNode health = buildHealthNode("HeteroCollab");
                        sendJson(exchange, 200, health);
                        return;
                    }
                    if ("/api/v1/system/snapshot".equals(path) && "GET".equals(method)) {
                        ObjectNode snapshot = MAPPER.createObjectNode();
                        snapshot.set("health", buildHealthNode("HeteroCollab"));
                        ArrayNode tasks = MAPPER.createArrayNode();
                        ObjectNode t1 = MAPPER.createObjectNode();
                        t1.put("id", "t-uav-1");
                        t1.put("title", "Aerial Inspection");
                        t1.put("status", "ASSIGNED");
                        tasks.add(t1);
                        snapshot.set("tasks", tasks);
                        ArrayNode participants = MAPPER.createArrayNode();
                        ObjectNode p1 = MAPPER.createObjectNode();
                        p1.put("id", "uav-1");
                        p1.put("nodeType", "UAV");
                        p1.put("batteryLevel", 87.5);
                        participants.add(p1);
                        snapshot.set("participants", participants);
                        snapshot.set("assignments", MAPPER.createArrayNode());
                        snapshot.set("leaderboard", MAPPER.createArrayNode());
                        ArrayNode events = MAPPER.createArrayNode();
                        ObjectNode ev = MAPPER.createObjectNode();
                        ev.put("type", "PRESET_LOADED");
                        ev.put("message", "Loaded HETERO_COLLAB");
                        events.add(ev);
                        snapshot.set("recentEvents", events);
                        sendJson(exchange, 200, snapshot);
                        return;
                    }
                    if ("/api/v1/agent/analyze-experiment".equals(path) && "POST".equals(method)) {
                        ObjectNode resp = MAPPER.createObjectNode();
                        resp.put("sourceType", parsedBody.path("sourceType").asText("BENCHMARK"));
                        resp.put("language", parsedBody.path("language").asText("zh"));
                        resp.put("title", "Live Server Analysis");
                        resp.put("executiveSummary", "Live server grounded analysis summary.");
                        ArrayNode findings = MAPPER.createArrayNode();
                        findings.add("RobustTA outperformed baseline T_Most on completionRate.");
                        resp.set("keyFindings", findings);
                        resp.put("latexDiscussionSnippet", "\\texttt{RobustTA}~\\cite{wang2023_robustta} achieved 95\\%.");
                        resp.put("markdownReport", "# Live Server Analysis\n");
                        resp.set("citedPapers", MAPPER.createArrayNode());
                        resp.put("usedLlm", false);
                        resp.set("groundedMetrics", MAPPER.createObjectNode().put("source", "live-server"));
                        sendJson(exchange, 200, resp);
                        return;
                    }
                    if ("/api/v1/tasks".equals(path) && "POST".equals(method)
                            && parsedBody.has("triggerBadRequest")) {
                        ObjectNode err = MAPPER.createObjectNode();
                        err.put("error", "BAD_REQUEST");
                        err.put("message", "Missing required task coordinates");
                        sendJson(exchange, 400, err);
                        return;
                    }

                    ObjectNode echo = MAPPER.createObjectNode();
                    echo.put("ok", true);
                    echo.put("method", method);
                    echo.put("path", path);
                    echo.set("received", parsedBody);
                    sendJson(exchange, 200, echo);
                }
            });
            this.server.start();
            this.baseUrl = "http://127.0.0.1:" + this.server.getAddress().getPort();
        }

        private static ObjectNode buildHealthNode(String activeAlgo) {
            ObjectNode health = MAPPER.createObjectNode();
            health.put("status", "UP");
            health.put("version", "2.0.0");
            health.put("activeAlgorithm", activeAlgo);
            health.put("registeredAlgorithmCount", 13);
            health.put("totalTasks", 18);
            health.put("activeTasks", 12);
            health.put("completedTasks", 6);
            health.put("totalParticipants", 24);
            health.put("onlineParticipants", 24);
            health.put("humanParticipants", 2);
            health.put("virtualParticipants", 22);
            health.put("storageType", "H2");
            health.put("uptimeMillis", 12345L);
            ObjectNode nodeTypes = MAPPER.createObjectNode();
            nodeTypes.put("HUMAN", 12);
            nodeTypes.put("UAV", 6);
            nodeTypes.put("VEHICLE", 6);
            health.set("nodeTypeCounts", nodeTypes);
            return health;
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private static final class CliResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        CliResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    private static CliResult runCli(String... args) throws Exception {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int code = CrowdOSCliMain.execute(
                args,
                new ByteArrayInputStream(new byte[0]),
                new PrintStream(outBuf, true, "UTF-8"),
                new PrintStream(errBuf, true, "UTF-8")
        );
        return new CliResult(
                code,
                new String(outBuf.toByteArray(), StandardCharsets.UTF_8),
                new String(errBuf.toByteArray(), StandardCharsets.UTF_8)
        );
    }

    private static List<JsonNode> runMcpSession(List<String> lines, StringWriter errOut) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            sb.append(line).append('\n');
        }
        StringWriter outWriter = new StringWriter();
        McpStdioServer server = new McpStdioServer(
                new CrowdOSFacade(),
                new BufferedReader(new StringReader(sb.toString())),
                new PrintWriter(outWriter, true),
                new PrintWriter(errOut, true)
        );
        server.run();

        List<JsonNode> responses = new ArrayList<>();
        for (String line : outWriter.toString().split("\\r?\\n")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                responses.add(MAPPER.readTree(trimmed));
            }
        }
        return responses;
    }

    private static String mcpToolCall(int id, String toolName, ObjectNode arguments) throws Exception {
        ObjectNode req = MAPPER.createObjectNode();
        req.put("jsonrpc", "2.0");
        req.put("id", id);
        req.put("method", "tools/call");
        ObjectNode params = MAPPER.createObjectNode();
        params.put("name", toolName);
        params.set("arguments", arguments);
        req.set("params", params);
        return MAPPER.writeValueAsString(req);
    }

    private static int findClosedLocalPort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    @Test
    void shouldResolveUrlsSendPasscodeAndInvokeAllElevenLiveActions() throws Exception {
        assertEquals("http://127.0.0.1:9090", LiveServerHttpClient.resolveServerUrl("http://127.0.0.1:9090///"));
        assertThrows(IllegalArgumentException.class, () -> LiveServerHttpClient.resolveServerUrl("ftp://invalid"));

        try (StubLiveServer stub = new StubLiveServer(TEST_PASSCODE)) {
            LiveServerHttpClient client = new LiveServerHttpClient();
            String urlWithSlash = stub.baseUrl + "/";

            JsonNode health = client.fetchHealth(urlWithSlash, TEST_PASSCODE);
            assertEquals("UP", health.get("status").asText());
            assertEquals(13, health.get("registeredAlgorithmCount").asInt());

            JsonNode fullSnapshot = client.fetchSnapshot(urlWithSlash, TEST_PASSCODE, true);
            assertTrue(fullSnapshot.has("recentEvents"));
            assertEquals(1, fullSnapshot.get("recentEvents").size());

            JsonNode compactSnapshot = client.fetchSnapshot(urlWithSlash, TEST_PASSCODE, false);
            assertFalse(compactSnapshot.has("recentEvents"));
            assertEquals(1, compactSnapshot.get("tasks").size());

            Map<String, String[]> expectedRoutes = new LinkedHashMap<>();
            expectedRoutes.put("load_preset", new String[]{"POST", "/api/v1/hybrid/preset"});
            expectedRoutes.put("create_task", new String[]{"POST", "/api/v1/tasks"});
            expectedRoutes.put("spawn_workers", new String[]{"POST", "/api/v1/hybrid/spawn"});
            expectedRoutes.put("select_algorithm", new String[]{"PUT", "/api/v1/algorithms/active"});
            expectedRoutes.put("dispatch", new String[]{"POST", "/api/v1/tasks/dispatch"});
            expectedRoutes.put("step", new String[]{"POST", "/api/v1/hybrid/step"});
            expectedRoutes.put("reset", new String[]{"POST", "/api/v1/hybrid/reset"});
            expectedRoutes.put("configure_privacy", new String[]{"PUT", "/api/v1/privacy/config"});
            expectedRoutes.put("evaluate_incentives", new String[]{"POST", "/api/v1/incentives/evaluate"});
            expectedRoutes.put("privacy_tradeoff", new String[]{"POST", "/api/v1/privacy/tradeoff"});
            expectedRoutes.put("agent_chat", new String[]{"POST", "/api/v1/agent/chat"});

            assertEquals(11, expectedRoutes.size());
            assertEquals(11, LiveServerHttpClient.SUPPORTED_ACTIONS.size());

            for (Map.Entry<String, String[]> entry : expectedRoutes.entrySet()) {
                ObjectNode payload = MAPPER.createObjectNode();
                payload.put("actionMarker", entry.getKey());
                JsonNode resp = client.executeAction(entry.getKey(), payload, urlWithSlash, TEST_PASSCODE);
                assertTrue(resp.get("ok").asBoolean());
                assertEquals(entry.getValue()[0], resp.get("method").asText());
                assertEquals(entry.getValue()[1], resp.get("path").asText());
                assertEquals(entry.getKey(), resp.at("/received/actionMarker").asText());

                CapturedCall last = stub.calls.get(stub.calls.size() - 1);
                assertEquals(TEST_PASSCODE, last.passcodeHeader);
            }
        }
    }

    @Test
    void shouldSurfaceActionableErrorsFor401BadRequestAndUnreachableServer() throws Exception {
        try (StubLiveServer stub = new StubLiveServer(TEST_PASSCODE)) {
            LiveServerHttpClient client = new LiveServerHttpClient();

            IllegalStateException noPasscodeEx = assertThrows(
                    IllegalStateException.class,
                    () -> client.fetchHealth(stub.baseUrl, null)
            );
            assertTrue(noPasscodeEx.getMessage().contains("Unauthorized (401)"));
            assertTrue(noPasscodeEx.getMessage().contains("CROWDOS_SERVER_PASSCODE"));
            assertFalse(noPasscodeEx.getMessage().contains(TEST_PASSCODE));

            IllegalStateException wrongPasscodeEx = assertThrows(
                    IllegalStateException.class,
                    () -> client.fetchSnapshot(stub.baseUrl, "WRONG_SECRET", true)
            );
            assertTrue(wrongPasscodeEx.getMessage().contains("Unauthorized (401)"));
            assertFalse(wrongPasscodeEx.getMessage().contains("WRONG_SECRET"));

            ObjectNode badTask = MAPPER.createObjectNode().put("triggerBadRequest", true);
            IllegalStateException badReqEx = assertThrows(
                    IllegalStateException.class,
                    () -> client.executeAction("create_task", badTask, stub.baseUrl, TEST_PASSCODE)
            );
            assertTrue(badReqEx.getMessage().contains("HTTP 400"));
            assertTrue(badReqEx.getMessage().contains("Missing required task coordinates"));
        }

        int closedPort = findClosedLocalPort();
        String deadUrl = "http://127.0.0.1:" + closedPort;
        LiveServerHttpClient fastClient = new LiveServerHttpClient(MAPPER, 1_500, 2_000);
        IllegalStateException unreachableEx = assertThrows(
                IllegalStateException.class,
                () -> fastClient.fetchHealth(deadUrl, null)
        );
        assertTrue(unreachableEx instanceof LiveServerHttpClient.ServerUnreachableException);
        assertTrue(unreachableEx.getMessage().contains("Unable to reach CrowdOS server at " + deadUrl));
        assertTrue(unreachableEx.getMessage().contains("Start crowdos-server first"));
    }

    @Test
    void shouldExposeAndExecuteThreeNewMcpLiveToolsWithPureJsonRpcOutput() throws Exception {
        try (StubLiveServer stub = new StubLiveServer(TEST_PASSCODE)) {
            ObjectNode healthArgs = MAPPER.createObjectNode();
            healthArgs.put("serverUrl", stub.baseUrl);
            healthArgs.put("passcode", TEST_PASSCODE);
            healthArgs.put("healthOnly", true);

            ObjectNode snapArgs = MAPPER.createObjectNode();
            snapArgs.put("serverUrl", stub.baseUrl);
            snapArgs.put("passcode", TEST_PASSCODE);
            snapArgs.put("includeEvents", false);

            ObjectNode actionArgs = MAPPER.createObjectNode();
            actionArgs.put("action", "configure_privacy");
            actionArgs.put("serverUrl", stub.baseUrl);
            actionArgs.put("passcode", TEST_PASSCODE);
            actionArgs.set("params", MAPPER.createObjectNode().put("enabled", true).put("epsilon", 0.5));

            ObjectNode analyzeArgs = MAPPER.createObjectNode();
            analyzeArgs.put("sourceType", "BENCHMARK");
            analyzeArgs.put("language", "zh");
            analyzeArgs.put("focusMetric", "completionRate");
            analyzeArgs.put("serverUrl", stub.baseUrl);
            analyzeArgs.put("passcode", TEST_PASSCODE);

            ObjectNode unauthArgs = MAPPER.createObjectNode();
            unauthArgs.put("serverUrl", stub.baseUrl);
            unauthArgs.put("passcode", "BAD");
            unauthArgs.put("healthOnly", true);

            StringWriter errOut = new StringWriter();
            List<JsonNode> responses = runMcpSession(Arrays.asList(
                    mcpToolCall(101, "crowdos_live_snapshot", healthArgs),
                    mcpToolCall(102, "crowdos_live_snapshot", snapArgs),
                    mcpToolCall(103, "crowdos_live_action", actionArgs),
                    mcpToolCall(104, "crowdos_analyze_experiment", analyzeArgs),
                    mcpToolCall(105, "crowdos_live_snapshot", unauthArgs)
            ), errOut);

            assertEquals(5, responses.size());
            assertTrue(errOut.toString().trim().isEmpty(), "Unexpected stderr: " + errOut);

            // 101: healthOnly
            assertFalse(responses.get(0).at("/result/isError").asBoolean());
            JsonNode healthPayload = MAPPER.readTree(responses.get(0).at("/result/content/0/text").asText());
            assertEquals("UP", healthPayload.get("status").asText());
            assertEquals("HeteroCollab", healthPayload.get("activeAlgorithm").asText());

            // 102: snapshot without events
            assertFalse(responses.get(1).at("/result/isError").asBoolean());
            JsonNode snapPayload = MAPPER.readTree(responses.get(1).at("/result/content/0/text").asText());
            assertFalse(snapPayload.has("recentEvents"));
            assertEquals("t-uav-1", snapPayload.at("/tasks/0/id").asText());

            // 103: configure_privacy action
            assertFalse(responses.get(2).at("/result/isError").asBoolean());
            JsonNode actionPayload = MAPPER.readTree(responses.get(2).at("/result/content/0/text").asText());
            assertEquals("PUT", actionPayload.get("method").asText());
            assertEquals("/api/v1/privacy/config", actionPayload.get("path").asText());
            assertEquals(0.5, actionPayload.at("/received/epsilon").asDouble(), 1e-9);

            // 104: live analyze-experiment
            assertFalse(responses.get(3).at("/result/isError").asBoolean());
            JsonNode analyzePayload = MAPPER.readTree(responses.get(3).at("/result/content/0/text").asText());
            assertEquals("Live Server Analysis", analyzePayload.get("title").asText());
            assertEquals("live-server", analyzePayload.at("/groundedMetrics/source").asText());

            // 105: unauthorized returns clean MCP isError=true with actionable 401 guidance
            assertTrue(responses.get(4).at("/result/isError").asBoolean());
            String errText = responses.get(4).at("/result/content/0/text").asText();
            assertTrue(errText.contains("Unauthorized (401)"));
        }
    }

    @Test
    void shouldFallbackLocallyOnOfflineAnalyzeExperimentWithZeroFabricatedCitations() throws Exception {
        int closedPort = findClosedLocalPort();
        String offlineUrl = "http://127.0.0.1:" + closedPort;

        // 1. BENCHMARK mixing verified paper algorithm (RobustTA) + non-paper SPI (HeteroCollab) + built-in (T_Most)
        ObjectNode benchMixedPayload = MAPPER.createObjectNode();
        ArrayNode mixedResults = MAPPER.createArrayNode();
        mixedResults.add(MAPPER.createObjectNode()
                .put("algorithmName", "RobustTA")
                .put("completionRate", 0.94)
                .put("totalTravelDistance", 320.5)
                .put("totalCost", 140.0)
                .put("workloadGini", 0.18));
        mixedResults.add(MAPPER.createObjectNode()
                .put("algorithmName", "HeteroCollab")
                .put("completionRate", 0.89)
                .put("totalTravelDistance", 295.0)
                .put("totalCost", 132.0)
                .put("workloadGini", 0.21));
        mixedResults.add(MAPPER.createObjectNode()
                .put("algorithmName", "T_Most")
                .put("completionRate", 0.72)
                .put("totalTravelDistance", 350.0)
                .put("totalCost", 150.0)
                .put("workloadGini", 0.34));
        benchMixedPayload.set("results", mixedResults);

        ObjectNode mixedArgs = MAPPER.createObjectNode();
        mixedArgs.put("sourceType", "BENCHMARK");
        mixedArgs.put("language", "zh");
        mixedArgs.put("focusMetric", "completionRate");
        mixedArgs.put("serverUrl", offlineUrl);
        mixedArgs.set("payload", benchMixedPayload);

        // 2. BENCHMARK with ONLY non-paper algorithms (HeteroCollab, StackelbergIncentive, T_Most) -> ZERO citations!
        ObjectNode nonPaperPayload = MAPPER.createObjectNode();
        ArrayNode nonPaperResults = MAPPER.createArrayNode();
        nonPaperResults.add(MAPPER.createObjectNode().put("algorithmName", "HeteroCollab").put("completionRate", 0.91));
        nonPaperResults.add(MAPPER.createObjectNode().put("algorithmName", "StackelbergIncentive").put("completionRate", 0.85));
        nonPaperResults.add(MAPPER.createObjectNode().put("algorithmName", "T_Most").put("completionRate", 0.75));
        nonPaperPayload.set("results", nonPaperResults);

        ObjectNode nonPaperArgs = MAPPER.createObjectNode();
        nonPaperArgs.put("sourceType", "BENCHMARK");
        nonPaperArgs.put("language", "en");
        nonPaperArgs.put("serverUrl", offlineUrl);
        nonPaperArgs.set("payload", nonPaperPayload);

        // 3. SWEEP (PRIVACY_EPSILON)
        ObjectNode sweepPayload = MAPPER.createObjectNode();
        sweepPayload.put("parameter", "PRIVACY_EPSILON");
        ArrayNode sweepPoints = MAPPER.createArrayNode();
        ObjectNode pt1 = MAPPER.createObjectNode().put("parameterValue", 0.2);
        pt1.set("algorithmMetrics", MAPPER.createArrayNode()
                .add(MAPPER.createObjectNode().put("algorithmName", "PrivacyTruthfulAuction")
                        .set("completionRate", MAPPER.createObjectNode().put("mean", 0.82).put("stdDev", 0.03)))
                .add(MAPPER.createObjectNode().put("algorithmName", "T_Most")
                        .set("completionRate", MAPPER.createObjectNode().put("mean", 0.70).put("stdDev", 0.05))));
        ObjectNode pt2 = MAPPER.createObjectNode().put("parameterValue", 2.0);
        pt2.set("algorithmMetrics", MAPPER.createArrayNode()
                .add(MAPPER.createObjectNode().put("algorithmName", "PrivacyTruthfulAuction")
                        .set("completionRate", MAPPER.createObjectNode().put("mean", 0.93).put("stdDev", 0.02)))
                .add(MAPPER.createObjectNode().put("algorithmName", "T_Most")
                        .set("completionRate", MAPPER.createObjectNode().put("mean", 0.84).put("stdDev", 0.04))));
        sweepPoints.add(pt1).add(pt2);
        sweepPayload.set("points", sweepPoints);

        ObjectNode sweepArgs = MAPPER.createObjectNode();
        sweepArgs.put("sourceType", "SWEEP");
        sweepArgs.put("language", "en");
        sweepArgs.put("focusMetric", "completionRate");
        sweepArgs.put("serverUrl", offlineUrl);
        sweepArgs.set("payload", sweepPayload);

        // 4. INCENTIVE
        ObjectNode incentivePayload = MAPPER.createObjectNode();
        ArrayNode mechanisms = MAPPER.createArrayNode();
        mechanisms.add(MAPPER.createObjectNode()
                .put("mechanismName", "StackelbergIncentive")
                .put("irSatisfactionRate", 1.0)
                .put("maxTruthfulnessRegret", 0.0)
                .put("incentiveCompatible", true)
                .put("platformUtility", 118.5)
                .put("avgWorkerUtility", 12.4)
                .put("budgetUtilization", 0.88));
        mechanisms.add(MAPPER.createObjectNode()
                .put("mechanismName", "PrivacyTruthfulAuction")
                .put("irSatisfactionRate", 1.0)
                .put("maxTruthfulnessRegret", 0.0)
                .put("incentiveCompatible", true)
                .put("platformUtility", 104.2)
                .put("avgWorkerUtility", 15.1)
                .put("budgetUtilization", 0.91));
        mechanisms.add(MAPPER.createObjectNode()
                .put("mechanismName", "FirstPriceBaseline")
                .put("irSatisfactionRate", 1.0)
                .put("maxTruthfulnessRegret", 3.45)
                .put("incentiveCompatible", false)
                .put("platformUtility", 95.0)
                .put("avgWorkerUtility", 9.0)
                .put("budgetUtilization", 0.80));
        incentivePayload.set("mechanisms", mechanisms);

        ObjectNode incentiveArgs = MAPPER.createObjectNode();
        incentiveArgs.put("sourceType", "INCENTIVE");
        incentiveArgs.put("language", "zh");
        incentiveArgs.put("serverUrl", offlineUrl);
        incentiveArgs.set("payload", incentivePayload);

        // 5. PRIVACY_TRADEOFF
        ObjectNode privacyPayload = MAPPER.createObjectNode();
        privacyPayload.put("algorithm", "HeteroCollab");
        ArrayNode privPts = MAPPER.createArrayNode();
        privPts.add(MAPPER.createObjectNode().put("epsilon", 0.2).put("meanPerturbationDistance", 9.8).put("travelOverheadRatio", 0.24));
        privPts.add(MAPPER.createObjectNode().put("epsilon", 1.0).put("meanPerturbationDistance", 2.1).put("travelOverheadRatio", 0.06));
        privPts.add(MAPPER.createObjectNode().put("epsilon", 3.0).put("meanPerturbationDistance", 0.65).put("travelOverheadRatio", 0.01));
        privacyPayload.set("points", privPts);

        ObjectNode privacyArgs = MAPPER.createObjectNode();
        privacyArgs.put("sourceType", "PRIVACY_TRADEOFF");
        privacyArgs.put("language", "en");
        privacyArgs.put("serverUrl", offlineUrl);
        privacyArgs.set("payload", privacyPayload);

        // 6. LIVE_SNAPSHOT
        ObjectNode liveSnapPayload = MAPPER.createObjectNode();
        liveSnapPayload.set("health", MAPPER.createObjectNode()
                .put("activeAlgorithm", "HeteroCollab")
                .put("totalTasks", 18)
                .put("completedTasks", 15)
                .put("totalParticipants", 24));
        liveSnapPayload.set("participants", MAPPER.createArrayNode()
                .add(MAPPER.createObjectNode().put("id", "uav-1").put("batteryLevel", 80.0))
                .add(MAPPER.createObjectNode().put("id", "veh-1").put("batteryLevel", 92.0)));

        ObjectNode liveSnapArgs = MAPPER.createObjectNode();
        liveSnapArgs.put("sourceType", "LIVE_SNAPSHOT");
        liveSnapArgs.put("language", "zh");
        liveSnapArgs.put("serverUrl", offlineUrl);
        liveSnapArgs.set("payload", liveSnapPayload);

        // 7. Offline WITHOUT payload -> actionable error
        ObjectNode noPayloadArgs = MAPPER.createObjectNode();
        noPayloadArgs.put("sourceType", "LIVE_SNAPSHOT");
        noPayloadArgs.put("serverUrl", offlineUrl);

        StringWriter errOut = new StringWriter();
        List<JsonNode> responses = runMcpSession(Arrays.asList(
                mcpToolCall(201, "crowdos_analyze_experiment", mixedArgs),
                mcpToolCall(202, "crowdos_analyze_experiment", nonPaperArgs),
                mcpToolCall(203, "crowdos_analyze_experiment", sweepArgs),
                mcpToolCall(204, "crowdos_analyze_experiment", incentiveArgs),
                mcpToolCall(205, "crowdos_analyze_experiment", privacyArgs),
                mcpToolCall(206, "crowdos_analyze_experiment", liveSnapArgs),
                mcpToolCall(207, "crowdos_analyze_experiment", noPayloadArgs)
        ), errOut);

        assertEquals(7, responses.size());
        assertTrue(errOut.toString().trim().isEmpty(), "Unexpected stderr: " + errOut);

        // 201: Mixed benchmark -> only RobustTA cited
        assertFalse(responses.get(0).at("/result/isError").asBoolean());
        JsonNode mixedOut = MAPPER.readTree(responses.get(0).at("/result/content/0/text").asText());
        assertTrue(mixedOut.get("offlineFallback").asBoolean());
        assertFalse(mixedOut.get("usedLlm").asBoolean());
        assertEquals("RobustTA", mixedOut.at("/groundedMetrics/bestAlgorithm").asText());
        assertEquals(1, mixedOut.get("citedPapers").size());
        assertEquals("RobustTA", mixedOut.at("/citedPapers/0/algorithmName").asText());
        assertTrue(mixedOut.at("/citedPapers/0/venue").asText().contains("IEEE TMC"));
        assertTrue(mixedOut.get("latexDiscussionSnippet").asText().contains("\\cite{wang2023_robustta}"));

        // 202: Non-paper algorithms only -> ZERO citations, ZERO "IEEE TMC"
        assertFalse(responses.get(1).at("/result/isError").asBoolean());
        JsonNode nonPaperOut = MAPPER.readTree(responses.get(1).at("/result/content/0/text").asText());
        assertEquals(0, nonPaperOut.get("citedPapers").size());
        assertFalse(nonPaperOut.get("latexDiscussionSnippet").asText().contains("\\cite{"));
        assertFalse(nonPaperOut.get("latexDiscussionSnippet").asText().contains("IEEE TMC"));
        assertFalse(nonPaperOut.get("markdownReport").asText().contains("IEEE TMC"));
        assertEquals("HeteroCollab", nonPaperOut.at("/groundedMetrics/bestAlgorithm").asText());

        // 203: Sweep -> only PrivacyTruthfulAuction cited
        assertFalse(responses.get(2).at("/result/isError").asBoolean());
        JsonNode sweepOut = MAPPER.readTree(responses.get(2).at("/result/content/0/text").asText());
        assertEquals("PRIVACY_EPSILON", sweepOut.at("/groundedMetrics/parameter").asText());
        assertEquals(1, sweepOut.get("citedPapers").size());
        assertEquals("PrivacyTruthfulAuction", sweepOut.at("/citedPapers/0/algorithmName").asText());

        // 204: Incentive -> StackelbergIncentive is highest utility, ONLY PrivacyTruthfulAuction cited
        assertFalse(responses.get(3).at("/result/isError").asBoolean());
        JsonNode incOut = MAPPER.readTree(responses.get(3).at("/result/content/0/text").asText());
        assertEquals(2, incOut.at("/groundedMetrics/truthfulMechanismCount").asInt());
        assertEquals("StackelbergIncentive", incOut.at("/groundedMetrics/highestPlatformUtilityMechanism").asText());
        assertEquals(1, incOut.get("citedPapers").size());
        assertEquals("PrivacyTruthfulAuction", incOut.at("/citedPapers/0/algorithmName").asText());

        // 205: Privacy tradeoff for HeteroCollab -> zero fabricated citations
        assertFalse(responses.get(4).at("/result/isError").asBoolean());
        JsonNode privOut = MAPPER.readTree(responses.get(4).at("/result/content/0/text").asText());
        assertEquals(0, privOut.get("citedPapers").size());
        assertFalse(privOut.get("latexDiscussionSnippet").asText().contains("IEEE TMC"));
        assertTrue(privOut.at("/groundedMetrics/recommendedKneeEpsilon").asDouble() > 0.0);

        // 206: Live snapshot for HeteroCollab -> avgBatteryLevel grounded, zero fabricated citations
        assertFalse(responses.get(5).at("/result/isError").asBoolean());
        JsonNode snapOut = MAPPER.readTree(responses.get(5).at("/result/content/0/text").asText());
        assertEquals(0, snapOut.get("citedPapers").size());
        assertEquals(86.0, snapOut.at("/groundedMetrics/avgBatteryLevel").asDouble(), 0.01);

        // 207: No payload when server unreachable -> MCP isError=true
        assertTrue(responses.get(6).at("/result/isError").asBoolean());
        assertTrue(responses.get(6).at("/result/content/0/text").asText()
                .contains("Unable to reach CrowdOS server at " + offlineUrl));
    }

    @Test
    void shouldExecuteCliLiveStatusSnapshotAndActionCommands(@TempDir Path tempDir) throws Exception {
        CliResult help = runCli("--help");
        assertEquals(0, help.exitCode);
        assertTrue(help.stdout.contains("crowdos live status"));
        assertTrue(help.stdout.contains("crowdos live snapshot"));
        assertTrue(help.stdout.contains("crowdos live action"));
        assertTrue(help.stdout.contains("HETERO_COLLAB"));
        assertTrue(help.stdout.contains("PRIVACY_EPSILON"));

        try (StubLiveServer stub = new StubLiveServer(TEST_PASSCODE)) {
            CliResult statusText = runCli(
                    "live", "status",
                    "--server-url", stub.baseUrl,
                    "--passcode", TEST_PASSCODE,
                    "--format", "text"
            );
            assertEquals(0, statusText.exitCode, statusText.stderr);
            assertTrue(statusText.stdout.contains("CrowdOS Live Server Status"));
            assertTrue(statusText.stdout.contains("UP"));
            assertTrue(statusText.stdout.contains("HeteroCollab"));

            CliResult statusJson = runCli(
                    "live", "status",
                    "--server-url", stub.baseUrl,
                    "--passcode", TEST_PASSCODE,
                    "--format", "json"
            );
            assertEquals(0, statusJson.exitCode, statusJson.stderr);
            JsonNode healthNode = MAPPER.readTree(statusJson.stdout);
            assertEquals("UP", healthNode.get("status").asText());

            CliResult snapText = runCli(
                    "live", "snapshot",
                    "--server-url", stub.baseUrl,
                    "--passcode", TEST_PASSCODE,
                    "--format", "text"
            );
            assertEquals(0, snapText.exitCode, snapText.stderr);
            assertTrue(snapText.stdout.contains("Aerial Inspection"));

            CliResult snapJson = runCli(
                    "live", "snapshot",
                    "--server-url", stub.baseUrl,
                    "--passcode", TEST_PASSCODE,
                    "--format", "json"
            );
            assertEquals(0, snapJson.exitCode, snapJson.stderr);
            JsonNode snapNode = MAPPER.readTree(snapJson.stdout);
            assertEquals("t-uav-1", snapNode.at("/tasks/0/id").asText());

            CliResult actionInline = runCli(
                    "live", "action",
                    "--action", "select_algorithm",
                    "--params", "{\"algorithm\":\"HeteroCollab\"}",
                    "--server-url", stub.baseUrl,
                    "--passcode", TEST_PASSCODE
            );
            assertEquals(0, actionInline.exitCode, actionInline.stderr);
            JsonNode actionResp = MAPPER.readTree(actionInline.stdout);
            assertEquals("PUT", actionResp.get("method").asText());
            assertEquals("/api/v1/algorithms/active", actionResp.get("path").asText());
            assertEquals("HeteroCollab", actionResp.at("/received/algorithm").asText());

            Path paramsFile = tempDir.resolve("preset-params.json");
            Files.write(paramsFile, "{\"preset\":\"HETERO_COLLAB\",\"seed\":42}".getBytes(StandardCharsets.UTF_8));
            CliResult actionFile = runCli(
                    "live", "action",
                    "--action", "load_preset",
                    "--params-file", paramsFile.toString(),
                    "--server-url", stub.baseUrl,
                    "--passcode", TEST_PASSCODE
            );
            assertEquals(0, actionFile.exitCode, actionFile.stderr);
            JsonNode presetResp = MAPPER.readTree(actionFile.stdout);
            assertEquals("POST", presetResp.get("method").asText());
            assertEquals("/api/v1/hybrid/preset", presetResp.get("path").asText());
            assertEquals("HETERO_COLLAB", presetResp.at("/received/preset").asText());

            // 401 unauthorized via CLI
            CliResult unauth = runCli("live", "status", "--server-url", stub.baseUrl);
            assertNotEquals(0, unauth.exitCode);
            assertTrue(unauth.stderr.contains("Unauthorized (401)"));

            // Conflicting --params and --params-file -> exit code 2
            CliResult conflict = runCli(
                    "live", "action",
                    "--action", "dispatch",
                    "--params", "{}",
                    "--params-file", paramsFile.toString(),
                    "--server-url", stub.baseUrl
            );
            assertEquals(2, conflict.exitCode);
            assertTrue(conflict.stderr.contains("mutually exclusive"));
        }

        // Unreachable server via CLI
        int closedPort = findClosedLocalPort();
        CliResult unreachable = runCli("live", "status", "--server-url", "http://127.0.0.1:" + closedPort);
        assertNotEquals(0, unreachable.exitCode);
        assertTrue(unreachable.stderr.contains("Unable to reach CrowdOS server at"));
    }

    private static void sendJson(HttpExchange exchange, int status, JsonNode body) throws IOException {
        byte[] bytes = MAPPER.writeValueAsBytes(body);
        exchange.getResponseHeaders().add("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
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
