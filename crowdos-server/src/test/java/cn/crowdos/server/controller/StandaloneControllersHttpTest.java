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
package cn.crowdos.server.controller;

import cn.crowdos.server.controller.StubServerServices.StubAgentChatService;
import cn.crowdos.server.controller.StubServerServices.StubHybridCrowdService;
import cn.crowdos.server.controller.StubServerServices.StubLiveCrowdService;
import cn.crowdos.server.controller.StubServerServices.StubSseEventHub;
import cn.crowdos.server.model.ActiveAlgorithmResponse;
import cn.crowdos.server.model.AgentChatResponse;
import cn.crowdos.server.model.BatchTaskActionResponse;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.DatasetImportResponse;
import cn.crowdos.server.model.DeleteParticipantResponse;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.ExperimentAnalysisResponse;
import cn.crowdos.server.model.HybridStepResponse;
import cn.crowdos.server.model.IncentiveEvaluateResponse;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ParameterSweepResponse;
import cn.crowdos.server.model.PrivacyConfigResponse;
import cn.crowdos.server.model.PrivacyTradeoffResponse;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.WorkerAssignmentsResponse;
import cn.crowdos.server.service.AgentChatService;
import cn.crowdos.server.service.HybridCrowdService;
import cn.crowdos.server.service.LiveCrowdService;
import cn.crowdos.server.service.SseEventHub;
import cn.crowdos.simsys.dataset.DatasetSummary;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.http.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.DispatcherServletAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.ServletWebServerFactoryAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Standalone Spring MVC HTTP test suite exercising all five {@code crowdos-server}
 * REST controllers and {@link GlobalExceptionHandler} against in-test stubs of the four
 * frozen service interfaces (zero dependency on {@code server-core} or {@code spring-test}).
 */
class StandaloneControllersHttpTest {

    private static ServletWebServerApplicationContext context;
    private static int port;
    private static ObjectMapper objectMapper;
    private static StubLiveCrowdService liveService;
    private static StubHybridCrowdService hybridService;
    private static StubSseEventHub sseHub;
    private static StubAgentChatService agentService;

    @BeforeAll
    static void startStandaloneServer() {
        SpringApplication app = new SpringApplication(StandaloneMvcTestConfig.class);
        app.setWebApplicationType(WebApplicationType.SERVLET);
        app.setBannerMode(Banner.Mode.OFF);
        context = (ServletWebServerApplicationContext) app.run(
                "--server.port=0",
                "--server.address=127.0.0.1",
                "--spring.jmx.enabled=false"
        );
        port = context.getWebServer().getPort();
        objectMapper = context.getBean(ObjectMapper.class);
        liveService = context.getBean(StubLiveCrowdService.class);
        hybridService = context.getBean(StubHybridCrowdService.class);
        sseHub = context.getBean(StubSseEventHub.class);
        agentService = context.getBean(StubAgentChatService.class);
    }

    @AfterAll
    static void stopStandaloneServer() {
        if (context != null) {
            context.close();
            context = null;
        }
    }

    @BeforeEach
    void resetStubs() {
        liveService.reset();
        hybridService.clearState();
        sseHub.reset();
        agentService.reset();
    }

    @Test
    void registeredRoutesMatchContractAndNeverDuplicateAlgoRoutes() {
        RequestMappingHandlerMapping mapping = context.getBean(
                "requestMappingHandlerMapping", RequestMappingHandlerMapping.class
        );
        Set<String> routes = new LinkedHashSet<>();
        for (RequestMappingInfo info : mapping.getHandlerMethods().keySet()) {
            Set<String> patterns = info.getPatternValues();
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            for (String pattern : patterns) {
                for (RequestMethod method : methods) {
                    routes.add(method.name() + " " + pattern);
                }
            }
        }

        // Verify ALGO routes are NOT mapped by crowdos-server controllers
        assertFalse(routes.contains("GET /api/v1/algorithms"));
        assertFalse(routes.contains("POST /api/v1/assign"));
        assertFalse(routes.contains("POST /api/v1/auction/settle"));
        assertFalse(routes.contains("POST /api/v1/auction/stackelberg"));

        // Verify all required crowdos-server routes are registered (M3 + M4 + M5)
        List<String> expectedRoutes = Arrays.asList(
                "GET /api/v1/system/health",
                "GET /api/v1/system/snapshot",
                "GET /api/v1/system/qr.svg",
                "GET /api/v1/events/stream",
                "GET /api/v1/openapi.json",
                "GET /api/v1/tasks",
                "GET /api/v1/tasks/open",
                "GET /api/v1/tasks/{taskId}",
                "POST /api/v1/tasks",
                "PUT /api/v1/tasks/{taskId}",
                "DELETE /api/v1/tasks/{taskId}",
                "POST /api/v1/tasks/batch",
                "POST /api/v1/tasks/dispatch",
                "POST /api/v1/tasks/{taskId}/assign-manual",
                "POST /api/v1/tasks/{taskId}/claim",
                "POST /api/v1/tasks/{taskId}/respond",
                "POST /api/v1/tasks/{taskId}/submissions/{submissionId}/review",
                "POST /api/v1/tasks/{taskId}/evaluate",
                "POST /api/v1/tasks/{taskId}/settle",
                "POST /api/v1/tasks/{taskId}/close",
                "POST /api/v1/tasks/{taskId}/submissions",
                "GET /api/v1/campaigns",
                "GET /api/v1/campaigns/{campaignId}",
                "POST /api/v1/campaigns/archive-and-new",
                "GET /api/v1/worker-profiles",
                "GET /api/v1/experiments/history",
                "GET /api/v1/participants",
                "GET /api/v1/participants/{id}",
                "POST /api/v1/participants",
                "PUT /api/v1/participants/{id}",
                "DELETE /api/v1/participants/{id}",
                "POST /api/v1/participants/{id}/recharge",
                "GET /api/v1/participants/{id}/assignments",
                "POST /api/v1/sensors/ingest",
                "GET /api/v1/sensors/{deviceId}/summary",
                "GET /api/v1/algorithms/active",
                "PUT /api/v1/algorithms/active",
                "GET /api/v1/privacy/config",
                "PUT /api/v1/privacy/config",
                "POST /api/v1/privacy/tradeoff",
                "POST /api/v1/incentives/evaluate",
                "POST /api/v1/hybrid/preset",
                "POST /api/v1/hybrid/spawn",
                "POST /api/v1/hybrid/step",
                "POST /api/v1/hybrid/reset",
                "POST /api/v1/benchmark/run",
                "GET /api/v1/datasets",
                "POST /api/v1/datasets/import",
                "POST /api/v1/experiments/sweep",
                "GET /api/v1/agent/status",
                "POST /api/v1/agent/reset",
                "POST /api/v1/agent/chat",
                "POST /api/v1/agent/analyze-experiment"
        );
        for (String expected : expectedRoutes) {
            assertTrue(routes.contains(expected), "Missing route: " + expected);
        }
    }

    @Test
    void systemHealthAndSnapshotEndpointsSerializeAllFrozenFields() throws Exception {
        HttpResult healthResp = request("GET", "/api/v1/system/health", null, null);
        assertEquals(200, healthResp.status);
        SystemHealthResponse health = objectMapper.readValue(healthResp.body, SystemHealthResponse.class);
        assertEquals("UP", health.getStatus());
        assertEquals("1.8.3", health.getVersion());
        assertEquals("DefaultAlgo", health.getActiveAlgorithm());
        assertEquals(11, health.getRegisteredAlgorithmCount());
        assertEquals(4, health.getTotalTasks());
        assertEquals(3, health.getActiveTasks());
        assertEquals(1, health.getCompletedTasks());
        assertEquals(8, health.getTotalParticipants());
        assertEquals(7, health.getOnlineParticipants());
        assertEquals(3, health.getHumanParticipants());
        assertEquals(5, health.getVirtualParticipants());
        assertEquals("JSON", health.getStorageType());
        assertEquals("./crowdos-runtime-data", health.getStorageDir());
        assertEquals(2, health.getSseSubscribers());
        assertEquals(12345L, health.getUptimeMillis());

        HttpResult snapResp = request("GET", "/api/v1/system/snapshot", null, null);
        assertEquals(200, snapResp.status);
        SystemSnapshotResponse snapshot = objectMapper.readValue(snapResp.body, SystemSnapshotResponse.class);
        assertNotNull(snapshot.getHealth());
        assertEquals(1, snapshot.getTasks().size());
        assertEquals("task-1", snapshot.getTasks().get(0).getId());
        assertEquals(1, snapshot.getParticipants().size());
        assertEquals("w-1", snapshot.getParticipants().get(0).getId());
        assertEquals(1, snapshot.getAssignments().size());
        assertEquals(1.42, snapshot.getAssignments().get(0).getDistance(), 1e-9);
        assertEquals(1, snapshot.getLeaderboard().size());
        assertEquals(85, snapshot.getLeaderboard().get(0).getCredibility());
        assertEquals(1, snapshot.getRecentEvents().size());
        assertEquals("TASK_DISPATCHED", snapshot.getRecentEvents().get(0).getType());
    }

    @Test
    void eventsStreamEndpointStreamsSseEvents() throws Exception {
        HttpResult sseResp = request("GET", "/api/v1/events/stream", null, "text/event-stream");
        assertEquals(200, sseResp.status);
        assertNotNull(sseResp.contentType);
        assertTrue(sseResp.contentType.contains("text/event-stream"),
                "Expected text/event-stream, got: " + sseResp.contentType);
        assertEquals(1, sseHub.subscribeCalls);
        assertTrue(sseResp.body.contains("event:CONNECTED"));
        assertTrue(sseResp.body.contains("Connected to CrowdOS SSE stream"));
    }

    @Test
    void openApiJsonEndpointReturnsValidCompleteOpenApi303Spec() throws Exception {
        HttpResult resp = request("GET", "/api/v1/openapi.json", null, null);
        assertEquals(200, resp.status);
        assertNotNull(resp.contentType);
        assertTrue(resp.contentType.contains("application/json"));

        JsonNode root = objectMapper.readTree(resp.body);
        assertEquals("3.0.3", root.path("openapi").asText());
        assertFalse(root.path("info").path("title").asText().isEmpty());
        assertEquals("1.8.3", root.path("info").path("version").asText());
        assertTrue(root.path("components").path("schemas").has("ErrorResponse"));
        assertTrue(root.path("components").path("schemas").has("LiveTaskView"));
        assertTrue(root.path("components").path("schemas").has("LiveParticipantView"));

        JsonNode paths = root.path("paths");
        assertTrue(paths.isObject());

        Map<String, List<String>> expectedOperations = new LinkedHashMap<>();
        expectedOperations.put("/api/v1/system/health", Collections.singletonList("get"));
        expectedOperations.put("/api/v1/system/snapshot", Collections.singletonList("get"));
        expectedOperations.put("/api/v1/events/stream", Collections.singletonList("get"));
        expectedOperations.put("/api/v1/openapi.json", Collections.singletonList("get"));
        expectedOperations.put("/api/v1/tasks", Arrays.asList("get", "post"));
        expectedOperations.put("/api/v1/tasks/{taskId}", Arrays.asList("get", "put", "delete"));
        expectedOperations.put("/api/v1/tasks/batch", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/tasks/dispatch", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/tasks/{taskId}/evaluate", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/tasks/{taskId}/submissions", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/participants", Arrays.asList("get", "post"));
        expectedOperations.put("/api/v1/participants/{id}", Arrays.asList("get", "put", "delete"));
        expectedOperations.put("/api/v1/auth/settings", Collections.singletonList("put"));
        expectedOperations.put("/api/v1/demo/seed", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/demo/clear", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/participants/{id}/recharge", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/participants/{id}/assignments", Collections.singletonList("get"));
        expectedOperations.put("/api/v1/sensors/ingest", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/sensors/{deviceId}/summary", Collections.singletonList("get"));
        expectedOperations.put("/api/v1/algorithms", Collections.singletonList("get"));
        expectedOperations.put("/api/v1/algorithms/active", Arrays.asList("get", "put"));
        expectedOperations.put("/api/v1/assign", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/auction/settle", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/auction/stackelberg", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/privacy/config", Arrays.asList("get", "put"));
        expectedOperations.put("/api/v1/privacy/tradeoff", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/incentives/evaluate", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/hybrid/preset", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/hybrid/spawn", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/hybrid/step", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/hybrid/reset", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/benchmark/run", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/datasets", Collections.singletonList("get"));
        expectedOperations.put("/api/v1/datasets/import", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/experiments/sweep", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/agent/chat", Collections.singletonList("post"));
        expectedOperations.put("/api/v1/agent/analyze-experiment", Collections.singletonList("post"));

        assertTrue(root.path("components").path("schemas").has("AgentToolStep"));
        assertTrue(root.path("components").path("schemas").has("CitedPaperInfo"));
        assertTrue(root.path("components").path("schemas").has("ExperimentAnalysisRequest"));
        assertTrue(root.path("components").path("schemas").has("ExperimentAnalysisResponse"));

        for (Map.Entry<String, List<String>> entry : expectedOperations.entrySet()) {
            assertTrue(paths.has(entry.getKey()), "OpenAPI missing path: " + entry.getKey());
            JsonNode pathNode = paths.get(entry.getKey());
            for (String method : entry.getValue()) {
                assertTrue(pathNode.has(method),
                        "OpenAPI path " + entry.getKey() + " missing HTTP method: " + method);
                assertTrue(pathNode.get(method).has("responses"),
                        "OpenAPI operation missing responses: " + method + " " + entry.getKey());
            }
        }
    }

    @Test
    void taskCrudDispatchEvaluateAndSubmissionEndpoints() throws Exception {
        // GET /api/v1/tasks
        HttpResult listResp = request("GET", "/api/v1/tasks", null, null);
        assertEquals(200, listResp.status);
        List<LiveTaskView> tasks = objectMapper.readValue(
                listResp.body, new TypeReference<List<LiveTaskView>>() {}
        );
        assertEquals(2, tasks.size());

        // GET /api/v1/tasks/{taskId}
        HttpResult getResp = request("GET", "/api/v1/tasks/task-42", null, null);
        assertEquals(200, getResp.status);
        LiveTaskView fetched = objectMapper.readValue(getResp.body, LiveTaskView.class);
        assertEquals("task-42", fetched.getId());
        assertNotNull(fetched.getQualityReport());

        // GET /api/v1/tasks/missing -> 404
        HttpResult getMissing = request("GET", "/api/v1/tasks/missing", null, null);
        assertErrorJson(getMissing, 404, "Not Found", "missing");

        // POST /api/v1/tasks -> 201 Created
        String createPayload = "{"
                + "\"title\":\"Noise Sampling\","
                + "\"description\":\"Measure dB near stadium\","
                + "\"x\":10.5,\"y\":20.5,\"radius\":15.0,"
                + "\"taskType\":\"NUMERIC\","
                + "\"requiredSkills\":[\"mic\",\"gps\"],"
                + "\"minReliability\":0.85,\"maxBudget\":30.0,\"rewardPool\":80.0,"
                + "\"dependencyTaskIds\":[\"task-0\"],"
                + "\"minSubmissions\":4,\"trueValue\":62.5"
                + "}";
        HttpResult createResp = request("POST", "/api/v1/tasks", createPayload, null);
        assertEquals(201, createResp.status);
        LiveTaskView created = objectMapper.readValue(createResp.body, LiveTaskView.class);
        assertEquals("Noise Sampling", created.getTitle());
        assertEquals(10.5, created.getX(), 1e-9);
        assertEquals(4, created.getMinSubmissions());
        assertEquals(Double.valueOf(62.5), created.getTrueValue());
        assertEquals(Arrays.asList("mic", "gps"), liveService.lastCreateTaskRequest.getRequiredSkills());

        // DELETE /api/v1/tasks/{taskId} -> 200 {taskId, deleted: true}
        HttpResult deleteResp = request("DELETE", "/api/v1/tasks/task-42", null, null);
        assertEquals(200, deleteResp.status);
        JsonNode deleteJson = objectMapper.readTree(deleteResp.body);
        assertEquals("task-42", deleteJson.get("taskId").asText());
        assertTrue(deleteJson.get("deleted").asBoolean());

        // DELETE /api/v1/tasks/missing -> 404 via NoSuchElementException
        HttpResult deleteMissing = request("DELETE", "/api/v1/tasks/missing", null, null);
        assertErrorJson(deleteMissing, 404, "Not Found", "missing");

        // PUT /api/v1/tasks/{taskId} -> 200 updated task
        HttpResult updateTaskResp = request(
                "PUT",
                "/api/v1/tasks/task-42",
                "{\"title\":\"Edited Title\",\"rewardPool\":150.0,\"slaMinutes\":60,\"openForClaim\":false}",
                null
        );
        assertEquals(200, updateTaskResp.status);
        LiveTaskView updatedTask = objectMapper.readValue(updateTaskResp.body, LiveTaskView.class);
        assertEquals("Edited Title", updatedTask.getTitle());
        assertEquals(150.0, updatedTask.getRewardPool(), 1e-6);
        assertEquals("task-42", liveService.lastUpdatedTaskId);

        // PUT /api/v1/tasks/settled -> 409 Conflict
        HttpResult updateSettled = request("PUT", "/api/v1/tasks/settled", "{\"title\":\"Blocked\"}", null);
        assertErrorJson(updateSettled, 409, "Conflict", "settled");

        // POST /api/v1/tasks/batch -> 200 partial success summary
        HttpResult batchResp = request(
                "POST",
                "/api/v1/tasks/batch",
                "{\"action\":\"CLOSE\",\"taskIds\":[\"task-1\",\"missing\"],\"closeReason\":\"Batch done\"}",
                null
        );
        assertEquals(200, batchResp.status);
        BatchTaskActionResponse batchBody = objectMapper.readValue(batchResp.body, BatchTaskActionResponse.class);
        assertEquals("CLOSE", batchBody.getAction());
        assertEquals(2, batchBody.getRequestedCount());
        assertEquals(1, batchBody.getSucceededCount());
        assertEquals(Collections.singletonList("missing"), batchBody.getFailedTaskIds());

        // DELETE /api/v1/participants/{id}?purgeProfile=true -> 200 DeleteParticipantResponse
        HttpResult delPartResp = request("DELETE", "/api/v1/participants/w-1?purgeProfile=true", null, null);
        assertEquals(200, delPartResp.status);
        DeleteParticipantResponse delPartBody = objectMapper.readValue(delPartResp.body, DeleteParticipantResponse.class);
        assertTrue(delPartBody.isDeleted());
        assertEquals("w-1", delPartBody.getParticipantId());
        assertTrue(delPartBody.isPurgedProfile());
        assertEquals("w-1", liveService.lastDeletedParticipantId);
        assertTrue(liveService.lastDeletePurgeProfile);

        // DELETE /api/v1/participants/missing -> 404
        HttpResult delMissingPart = request("DELETE", "/api/v1/participants/missing", null, null);
        assertErrorJson(delMissingPart, 404, "Not Found", "missing");

        // POST /api/v1/tasks/dispatch (omitted body -> defaults to empty DispatchRequest)
        HttpResult dispatchDefaultResp = request("POST", "/api/v1/tasks/dispatch", null, null);
        assertEquals(200, dispatchDefaultResp.status);
        assertNotNull(liveService.lastDispatchRequest);
        assertNull(liveService.lastDispatchRequest.getTaskIds());
        assertNull(liveService.lastDispatchRequest.getAlgorithm());
        DispatchResponse dispatchDefault = objectMapper.readValue(dispatchDefaultResp.body, DispatchResponse.class);
        assertEquals(2, dispatchDefault.getDispatchedTaskCount());
        assertEquals(2, dispatchDefault.getEdges().size());

        // POST /api/v1/tasks/dispatch (explicit JSON body)
        String dispatchPayload = "{\"taskIds\":[\"task-1\",\"task-2\"],\"algorithm\":\"RobustTA\"}";
        HttpResult dispatchResp = request("POST", "/api/v1/tasks/dispatch", dispatchPayload, null);
        assertEquals(200, dispatchResp.status);
        DispatchResponse dispatchBody = objectMapper.readValue(dispatchResp.body, DispatchResponse.class);
        assertEquals("RobustTA", dispatchBody.getAlgorithm());
        assertEquals(Arrays.asList("task-1", "task-2"), liveService.lastDispatchRequest.getTaskIds());

        // POST /api/v1/tasks/{taskId}/evaluate (omitted body -> defaults to method="truth-discovery")
        HttpResult evalDefaultResp = request("POST", "/api/v1/tasks/task-1/evaluate", null, null);
        assertEquals(200, evalDefaultResp.status);
        assertNotNull(liveService.lastEvaluateTaskRequest);
        assertEquals("truth-discovery", liveService.lastEvaluateTaskRequest.getMethod());
        EvaluateTaskResponse evalDefault = objectMapper.readValue(evalDefaultResp.body, EvaluateTaskResponse.class);
        assertEquals("task-1", evalDefault.getTaskId());
        assertEquals("truth-discovery", evalDefault.getMethod());
        assertTrue(evalDefault.isLeaderboardUpdated());

        // POST /api/v1/tasks/{taskId}/evaluate (explicit JSON body)
        HttpResult evalCustomResp = request("POST", "/api/v1/tasks/task-1/evaluate", "{\"method\":\"majority\"}", null);
        assertEquals(200, evalCustomResp.status);
        EvaluateTaskResponse evalCustom = objectMapper.readValue(evalCustomResp.body, EvaluateTaskResponse.class);
        assertEquals("majority", evalCustom.getMethod());

        // POST /api/v1/tasks/{taskId}/evaluate (missing task -> 404)
        HttpResult evalMissingResp = request("POST", "/api/v1/tasks/missing/evaluate", null, null);
        assertErrorJson(evalMissingResp, 404, "Not Found", "missing");

        // POST /api/v1/tasks/{taskId}/submissions -> 201 Created (autoEvaluate=true)
        String submissionPayload = "{"
                + "\"participantId\":\"w-1\","
                + "\"numericValue\":24.9,"
                + "\"payload\":\"sensor-ok\","
                + "\"autoEvaluate\":true,"
                + "\"evaluationMethod\":\"outlier-mean\""
                + "}";
        HttpResult subResp = request("POST", "/api/v1/tasks/task-1/submissions", submissionPayload, null);
        assertEquals(201, subResp.status);
        SubmissionAckResponse ack = objectMapper.readValue(subResp.body, SubmissionAckResponse.class);
        assertEquals("task-1", ack.getSubmission().getTaskId());
        assertEquals("w-1", ack.getSubmission().getParticipantId());
        assertEquals(Double.valueOf(24.9), ack.getSubmission().getNumericValue());
        assertEquals(3, ack.getTaskSubmissionCount());
        assertTrue(ack.isAutoEvaluated());
        assertNotNull(ack.getEvaluation());
        assertEquals("outlier-mean", ack.getEvaluation().getMethod());

        // POST /api/v1/tasks/{taskId}/submissions -> 201 Created (autoEvaluate=false)
        String manualSubPayload = "{"
                + "\"participantId\":\"w-2\","
                + "\"categoryValue\":\"sunny\","
                + "\"autoEvaluate\":false"
                + "}";
        HttpResult manualSubResp = request("POST", "/api/v1/tasks/task-1/submissions", manualSubPayload, null);
        assertEquals(201, manualSubResp.status);
        SubmissionAckResponse manualAck = objectMapper.readValue(manualSubResp.body, SubmissionAckResponse.class);
        assertEquals("sunny", manualAck.getSubmission().getCategoryValue());
        assertFalse(manualAck.isAutoEvaluated());
        assertNull(manualAck.getEvaluation());

        // POST /api/v1/tasks/missing/submissions -> 404
        HttpResult subMissingResp = request("POST", "/api/v1/tasks/missing/submissions", manualSubPayload, null);
        assertErrorJson(subMissingResp, 404, "Not Found", "missing");
    }

    @Test
    void participantAndSensorEndpoints() throws Exception {
        // GET /api/v1/participants
        HttpResult listResp = request("GET", "/api/v1/participants", null, null);
        assertEquals(200, listResp.status);
        List<LiveParticipantView> participants = objectMapper.readValue(
                listResp.body, new TypeReference<List<LiveParticipantView>>() {}
        );
        assertEquals(2, participants.size());

        // GET /api/v1/participants/{id}
        HttpResult getResp = request("GET", "/api/v1/participants/w-7", null, null);
        assertEquals(200, getResp.status);
        LiveParticipantView fetched = objectMapper.readValue(getResp.body, LiveParticipantView.class);
        assertEquals("w-7", fetched.getId());

        // GET /api/v1/participants/missing -> 404
        HttpResult getMissing = request("GET", "/api/v1/participants/missing", null, null);
        assertErrorJson(getMissing, 404, "Not Found", "missing");

        // POST /api/v1/participants -> 201 Created
        String registerPayload = "{"
                + "\"id\":\"human-9\","
                + "\"name\":\"Alice\","
                + "\"x\":5.0,\"y\":6.0,"
                + "\"skills\":[\"camera\",\"gps\"],"
                + "\"reliability\":0.95,\"bidCost\":4.5,"
                + "\"kind\":\"HUMAN\",\"malicious\":false"
                + "}";
        HttpResult createResp = request("POST", "/api/v1/participants", registerPayload, null);
        assertEquals(201, createResp.status);
        LiveParticipantView registered = objectMapper.readValue(createResp.body, LiveParticipantView.class);
        assertEquals("human-9", registered.getId());
        assertEquals("Alice", registered.getName());
        assertEquals(0.95, registered.getReliability(), 1e-9);
        assertEquals(Arrays.asList("camera", "gps"), registered.getSkills());

        // PUT /api/v1/participants/{id} -> partial update (skills omitted -> null)
        String updatePayload = "{\"status\":\"BUSY\",\"x\":9.5,\"y\":10.5}";
        HttpResult updateResp = request("PUT", "/api/v1/participants/human-9", updatePayload, null);
        assertEquals(200, updateResp.status);
        LiveParticipantView updated = objectMapper.readValue(updateResp.body, LiveParticipantView.class);
        assertEquals("BUSY", updated.getStatus());
        assertEquals(9.5, updated.getX(), 1e-9);
        assertEquals("human-9", liveService.lastUpdatedParticipantId);
        assertNull(liveService.lastUpdateParticipantRequest.getSkills());

        // PUT /api/v1/participants/missing -> 404
        HttpResult updateMissing = request("PUT", "/api/v1/participants/missing", updatePayload, null);
        assertErrorJson(updateMissing, 404, "Not Found", "missing");

        // GET /api/v1/participants/{id}/assignments
        HttpResult assignResp = request("GET", "/api/v1/participants/w-1/assignments", null, null);
        assertEquals(200, assignResp.status);
        WorkerAssignmentsResponse assignments = objectMapper.readValue(
                assignResp.body, WorkerAssignmentsResponse.class
        );
        assertEquals("w-1", assignments.getParticipant().getId());
        assertEquals(1, assignments.getAssignedTasks().size());
        assertEquals(1, assignments.getRecentSubmissions().size());

        // GET /api/v1/participants/missing/assignments -> 404
        HttpResult assignMissing = request("GET", "/api/v1/participants/missing/assignments", null, null);
        assertErrorJson(assignMissing, 404, "Not Found", "missing");

        // POST /api/v1/sensors/ingest
        String ingestPayload = "{"
                + "\"deviceId\":\"dev-1\","
                + "\"sensorType\":\"temperature\","
                + "\"value\":23.5,"
                + "\"timestamp\":1700000008000,"
                + "\"taskId\":\"task-1\""
                + "}";
        HttpResult ingestResp = request("POST", "/api/v1/sensors/ingest", ingestPayload, null);
        assertEquals(200, ingestResp.status);
        JsonNode ingestJson = objectMapper.readTree(ingestResp.body);
        assertEquals("ACCEPTED", ingestJson.get("status").asText());
        assertTrue(ingestJson.get("accepted").asBoolean());
        assertEquals("dev-1", ingestJson.get("data").get("deviceId").asText());
        assertEquals("task-1", liveService.lastSensorIngestRequest.getTaskId());

        // GET /api/v1/sensors/{deviceId}/summary (required sensorType + optional from/to)
        HttpResult summaryResp = request(
                "GET", "/api/v1/sensors/dev-1/summary?sensorType=temperature&from=1000&to=2000", null, null
        );
        assertEquals(200, summaryResp.status);
        JsonNode summaryJson = objectMapper.readTree(summaryResp.body);
        assertEquals("dev-1", summaryJson.get("deviceId").asText());
        assertEquals("temperature", summaryJson.get("sensorType").asText());
        assertEquals(1000L, summaryJson.get("windowStart").asLong());
        assertEquals(2000L, summaryJson.get("windowEnd").asLong());
        assertEquals(3, summaryJson.get("count").asInt());
        assertEquals(Long.valueOf(1000L), liveService.lastSensorFrom);
        assertEquals(Long.valueOf(2000L), liveService.lastSensorTo);

        // GET /api/v1/sensors/{deviceId}/summary (without from/to)
        HttpResult summaryNoWindowResp = request(
                "GET", "/api/v1/sensors/dev-1/summary?sensorType=humidity", null, null
        );
        assertEquals(200, summaryNoWindowResp.status);
        assertEquals("humidity", liveService.lastSensorType);
        assertNull(liveService.lastSensorFrom);
        assertNull(liveService.lastSensorTo);

        // Missing required sensorType -> 400
        HttpResult missingParamResp = request("GET", "/api/v1/sensors/dev-1/summary", null, null);
        assertErrorJson(missingParamResp, 400, "Bad Request", "sensorType");

        // Blank sensorType -> 400
        HttpResult blankParamResp = request("GET", "/api/v1/sensors/dev-1/summary?sensorType=%20%20", null, null);
        assertErrorJson(blankParamResp, 400, "Bad Request", "sensorType");

        // Invalid numeric query param -> 400
        HttpResult badTypeResp = request(
                "GET", "/api/v1/sensors/dev-1/summary?sensorType=temp&from=not-a-number", null, null
        );
        assertErrorJson(badTypeResp, 400, "Bad Request", "from");
    }

    @Test
    void activeAlgorithmEndpoints() throws Exception {
        // GET /api/v1/algorithms/active
        HttpResult getResp = request("GET", "/api/v1/algorithms/active", null, null);
        assertEquals(200, getResp.status);
        JsonNode getJson = objectMapper.readTree(getResp.body);
        assertEquals("DefaultAlgo", getJson.get("activeAlgorithm").asText());
        assertEquals("IEEE TMC", getJson.get("metadata").get("venue").asText());

        // PUT /api/v1/algorithms/active
        HttpResult putResp = request(
                "PUT", "/api/v1/algorithms/active", "{\"algorithm\":\"STCorrelatedMTA\"}", null
        );
        assertEquals(200, putResp.status);
        JsonNode putJson = objectMapper.readTree(putResp.body);
        assertEquals("STCorrelatedMTA", putJson.get("activeAlgorithm").asText());

        // PUT /api/v1/algorithms/active with blank algorithm -> 400
        HttpResult blankResp = request("PUT", "/api/v1/algorithms/active", "{\"algorithm\":\"   \"}", null);
        assertErrorJson(blankResp, 400, "Bad Request", "algorithm");

        // PUT /api/v1/algorithms/active with unknown algorithm -> 400
        HttpResult unknownResp = request(
                "PUT", "/api/v1/algorithms/active", "{\"algorithm\":\"UnknownAlgo\"}", null
        );
        assertErrorJson(unknownResp, 400, "Bad Request", "UnknownAlgo");
    }

    @Test
    void hybridBenchmarkAndAgentEndpoints() throws Exception {
        // POST /api/v1/hybrid/preset (no body -> default HybridPresetRequest)
        HttpResult presetDefault = request("POST", "/api/v1/hybrid/preset", null, null);
        assertEquals(200, presetDefault.status);
        assertNotNull(hybridService.lastPresetRequest);
        assertEquals(Long.valueOf(42L), hybridService.lastPresetRequest.getSeed());
        assertEquals(Boolean.TRUE, hybridService.lastPresetRequest.getClearExisting());

        // POST /api/v1/hybrid/preset (with body)
        HttpResult presetCustom = request(
                "POST", "/api/v1/hybrid/preset",
                "{\"preset\":\"DISASTER_RESCUE\",\"seed\":99,\"tasks\":8,\"participants\":16,\"clearExisting\":false}",
                null
        );
        assertEquals(200, presetCustom.status);
        assertEquals("DISASTER_RESCUE", hybridService.lastPresetRequest.getPreset());
        assertEquals(Integer.valueOf(8), hybridService.lastPresetRequest.getTasks());
        assertEquals(Boolean.FALSE, hybridService.lastPresetRequest.getClearExisting());

        // POST /api/v1/hybrid/spawn (no body -> default HybridSpawnRequest)
        HttpResult spawnDefault = request("POST", "/api/v1/hybrid/spawn", null, null);
        assertEquals(200, spawnDefault.status);
        assertEquals(Integer.valueOf(5), hybridService.lastSpawnRequest.getCount());
        List<LiveParticipantView> spawned = objectMapper.readValue(
                spawnDefault.body, new TypeReference<List<LiveParticipantView>>() {}
        );
        assertEquals(1, spawned.size());
        assertEquals("VIRTUAL", spawned.get(0).getKind());

        // POST /api/v1/hybrid/spawn (with body)
        HttpResult spawnCustom = request(
                "POST", "/api/v1/hybrid/spawn",
                "{\"count\":12,\"seed\":7,\"maliciousRatio\":0.25,\"minReliability\":0.6,\"maxReliability\":0.95}",
                null
        );
        assertEquals(200, spawnCustom.status);
        assertEquals(Integer.valueOf(12), hybridService.lastSpawnRequest.getCount());
        assertEquals(Double.valueOf(0.25), hybridService.lastSpawnRequest.getMaliciousRatio());

        // POST /api/v1/hybrid/step (no body -> default HybridStepRequest)
        HttpResult stepDefault = request("POST", "/api/v1/hybrid/step", null, null);
        assertEquals(200, stepDefault.status);
        assertEquals(Boolean.TRUE, hybridService.lastStepRequest.getAutoDispatch());
        assertEquals(Boolean.TRUE, hybridService.lastStepRequest.getAutoEvaluate());
        assertEquals("truth-discovery", hybridService.lastStepRequest.getEvaluationMethod());
        HybridStepResponse stepBody = objectMapper.readValue(stepDefault.body, HybridStepResponse.class);
        assertEquals(1, stepBody.getStepNumber());
        assertEquals(5, stepBody.getMovedWorkers());
        assertNotNull(stepBody.getSnapshot());

        // POST /api/v1/hybrid/reset
        HttpResult resetResp = request("POST", "/api/v1/hybrid/reset", null, null);
        assertEquals(200, resetResp.status);
        assertEquals(1, hybridService.resetCallCount);

        // POST /api/v1/benchmark/run (no body -> default BenchmarkRunRequest)
        HttpResult benchDefault = request("POST", "/api/v1/benchmark/run", null, null);
        assertEquals(200, benchDefault.status);
        assertEquals("CAMPUS_MCS", liveService.lastBenchmarkRunRequest.getPreset());
        BenchmarkRunResponse benchBody = objectMapper.readValue(benchDefault.body, BenchmarkRunResponse.class);
        assertEquals("CAMPUS_MCS", benchBody.getScenarioName());
        assertEquals(1, benchBody.getResults().size());
        assertTrue(benchBody.getMarkdown().contains("STCorrelatedMTA"));
        assertTrue(benchBody.getCsv().contains("STCorrelatedMTA"));

        // POST /api/v1/benchmark/run (with body)
        String benchPayload = "{"
                + "\"algorithms\":[\"DefaultAlgo\",\"STCorrelatedMTA\"],"
                + "\"useCurrentCanvas\":true,\"seed\":123,\"timeSlots\":3,"
                + "\"enableReliability\":true,\"enableNoise\":true"
                + "}";
        HttpResult benchCustom = request("POST", "/api/v1/benchmark/run", benchPayload, null);
        assertEquals(200, benchCustom.status);
        BenchmarkRunResponse benchCustomBody = objectMapper.readValue(benchCustom.body, BenchmarkRunResponse.class);
        assertEquals("CURRENT_CANVAS", benchCustomBody.getScenarioName());
        assertEquals(123L, benchCustomBody.getSeed());
        assertEquals(Arrays.asList("DefaultAlgo", "STCorrelatedMTA"),
                liveService.lastBenchmarkRunRequest.getAlgorithms());

        // POST /api/v1/agent/chat
        String chatPayload = "{\"prompt\":\"Recommend algorithm for correlated tasks\",\"resetMemo\":false,\"language\":\"en\",\"maxSteps\":6}";
        HttpResult chatResp = request("POST", "/api/v1/agent/chat", chatPayload, null);
        assertEquals(200, chatResp.status);
        AgentChatResponse chatBody = objectMapper.readValue(chatResp.body, AgentChatResponse.class);
        assertEquals("STCorrelatedMTA", chatBody.getRecommendedAlgorithm());
        assertTrue(chatBody.isMemoHit());
        assertEquals(3, chatBody.getMemoHits());
        assertEquals("recommend_algorithm", chatBody.getToolUsed());
        assertEquals("OFFLINE_SINGLE", chatBody.getMode());
        assertFalse(chatBody.isUsedLlm());
        assertEquals(1, chatBody.getToolSteps().size());
        assertNotNull(chatBody.getActionResult());
        assertEquals("Recommend algorithm for correlated tasks", agentService.lastChatRequest.getPrompt());

        // POST /api/v1/agent/analyze-experiment (explicit body)
        String analyzePayload = "{\"sourceType\":\"BENCHMARK\",\"language\":\"en\",\"focusMetric\":\"completionRate\",\"title\":\"Benchmark Discussion\"}";
        HttpResult analyzeResp = request("POST", "/api/v1/agent/analyze-experiment", analyzePayload, null);
        assertEquals(200, analyzeResp.status);
        ExperimentAnalysisResponse analysisBody = objectMapper.readValue(analyzeResp.body, ExperimentAnalysisResponse.class);
        assertEquals("BENCHMARK", analysisBody.getSourceType());
        assertEquals("en", analysisBody.getLanguage());
        assertEquals("Benchmark Discussion", analysisBody.getTitle());
        assertFalse(analysisBody.getKeyFindings().isEmpty());
        assertTrue(analysisBody.getLatexDiscussionSnippet().contains("\\cite{"));
        assertEquals(1, analysisBody.getCitedPapers().size());
        assertEquals("BENCHMARK", agentService.lastAnalysisRequest.getSourceType());

        // POST /api/v1/agent/analyze-experiment (omitted body -> defaults cleanly)
        HttpResult analyzeDefaultResp = request("POST", "/api/v1/agent/analyze-experiment", null, null);
        assertEquals(200, analyzeDefaultResp.status);
        ExperimentAnalysisResponse defaultAnalysis = objectMapper.readValue(analyzeDefaultResp.body, ExperimentAnalysisResponse.class);
        assertEquals("LIVE_SNAPSHOT", defaultAnalysis.getSourceType());
        assertEquals("zh", defaultAnalysis.getLanguage());
    }

    @Test
    void datasetsMultiSeedBenchmarkAndParameterSweepEndpoints() throws Exception {
        // GET /api/v1/datasets
        HttpResult listResp = request("GET", "/api/v1/datasets", null, null);
        assertEquals(200, listResp.status);
        List<DatasetSummary> datasets = objectMapper.readValue(
                listResp.body, new TypeReference<List<DatasetSummary>>() {}
        );
        assertEquals(2, datasets.size());
        assertEquals("geolife_sample", datasets.get(0).getId());
        assertEquals("foursquare_sample", datasets.get(1).getId());

        // POST /api/v1/datasets/import (built-in sample + loadToCanvas=true)
        String sampleImportPayload = "{"
                + "\"sampleId\":\"geolife_sample\","
                + "\"maxTasks\":12,\"maxParticipants\":16,\"timeSlots\":3,"
                + "\"loadToCanvas\":true,\"clearExisting\":true"
                + "}";
        HttpResult sampleImportResp = request("POST", "/api/v1/datasets/import", sampleImportPayload, null);
        assertEquals(200, sampleImportResp.status);
        DatasetImportResponse importedSample = objectMapper.readValue(
                sampleImportResp.body, DatasetImportResponse.class
        );
        assertEquals("geolife_sample", importedSample.getDatasetId());
        assertEquals("GEOLIFE", importedSample.getFormat());
        assertNotNull(importedSample.getScenario());
        assertTrue(importedSample.isLoadedToCanvas());
        assertNotNull(importedSample.getSnapshot());
        assertEquals("geolife_sample", liveService.lastDatasetImportRequest.getSampleId());

        // POST /api/v1/datasets/import (raw text + loadToCanvas=false)
        String rawImportPayload = "{"
                + "\"format\":\"taxi\","
                + "\"rawContent\":\"taxi_id,lat,lon,timestamp\\nt1,41.9,12.5,2024-01-01 08:00:00\\n\","
                + "\"scenarioName\":\"rome-custom\","
                + "\"loadToCanvas\":false"
                + "}";
        HttpResult rawImportResp = request("POST", "/api/v1/datasets/import", rawImportPayload, null);
        assertEquals(200, rawImportResp.status);
        DatasetImportResponse importedRaw = objectMapper.readValue(
                rawImportResp.body, DatasetImportResponse.class
        );
        assertEquals("rome-custom", importedRaw.getDatasetId());
        assertEquals("TAXI", importedRaw.getFormat());
        assertFalse(importedRaw.isLoadedToCanvas());
        assertNull(importedRaw.getSnapshot());

        // POST /api/v1/datasets/import (empty body -> 400 Bad Request)
        HttpResult invalidImportResp = request("POST", "/api/v1/datasets/import", "{}", null);
        assertErrorJson(invalidImportResp, 400, "Bad Request", "sampleId");

        // POST /api/v1/benchmark/run (multi-seed + dataset + metric + publication exports)
        String multiSeedBenchPayload = "{"
                + "\"dataset\":\"geolife_sample\","
                + "\"algorithms\":[\"STCorrelatedMTA\"],"
                + "\"seed\":100,\"seedCount\":3,\"metric\":\"completionRate\","
                + "\"enableReliability\":true,\"enableNoise\":true"
                + "}";
        HttpResult benchResp = request("POST", "/api/v1/benchmark/run", multiSeedBenchPayload, null);
        assertEquals(200, benchResp.status);
        BenchmarkRunResponse benchBody = objectMapper.readValue(benchResp.body, BenchmarkRunResponse.class);
        assertEquals("geolife_sample", benchBody.getScenarioName());
        assertEquals(100L, benchBody.getSeed());
        assertEquals(Arrays.asList(Long.valueOf(100L), Long.valueOf(101L), Long.valueOf(102L)), benchBody.getSeeds());
        assertEquals(1, benchBody.getAggregatedResults().size());
        assertTrue(benchBody.getLatex().contains("\\toprule"));
        assertTrue(benchBody.getBibtex().contains("crowdos_nwpu"));
        assertTrue(benchBody.getSvg().contains("<svg"));
        assertEquals("geolife_sample", liveService.lastBenchmarkRunRequest.getDataset());
        assertEquals(Integer.valueOf(3), liveService.lastBenchmarkRunRequest.getSeedCount());
        assertEquals("completionRate", liveService.lastBenchmarkRunRequest.getMetric());

        // POST /api/v1/experiments/sweep
        String sweepPayload = "{"
                + "\"parameter\":\"PARTICIPANT_COUNT\","
                + "\"values\":[10,20,30],"
                + "\"algorithms\":[\"RobustTA\",\"T_Most\"],"
                + "\"preset\":\"CAMPUS_MCS\","
                + "\"seed\":42,\"seedsPerPoint\":2,\"metric\":\"completionRate\""
                + "}";
        HttpResult sweepResp = request("POST", "/api/v1/experiments/sweep", sweepPayload, null);
        assertEquals(200, sweepResp.status);
        ParameterSweepResponse sweepBody = objectMapper.readValue(
                sweepResp.body, ParameterSweepResponse.class
        );
        assertNotNull(sweepBody.getReport());
        assertEquals("completionRate", sweepBody.getMetric());
        assertTrue(sweepBody.getMarkdown().contains("Sweep Report"));
        assertTrue(sweepBody.getCsv().contains("PARTICIPANT_COUNT"));
        assertTrue(sweepBody.getLatex().contains("\\begin{table*}"));
        assertTrue(sweepBody.getBibtex().contains("crowdos_nwpu"));
        assertTrue(sweepBody.getSvg().contains("<svg"));
        assertTrue(sweepBody.getSvgByMetric().containsKey("completionRate"));
        assertTrue(sweepBody.getSvgByMetric().containsKey("totalTravelDistance"));
        assertTrue(sweepBody.getSvgByMetric().containsKey("totalCost"));
        assertTrue(sweepBody.getSvgByMetric().containsKey("workloadGini"));
        assertTrue(sweepBody.getSvgByMetric().containsKey("truthMae"));
        assertTrue(sweepBody.getSvgByMetric().containsKey("runtimeMillis"));
        assertTrue(sweepBody.getLatexByMetric().containsKey("completionRate"));
        assertEquals("PARTICIPANT_COUNT", liveService.lastParameterSweepRequest.getParameter());

        // POST /api/v1/experiments/sweep (missing parameter -> 400 Bad Request)
        HttpResult invalidSweepResp = request("POST", "/api/v1/experiments/sweep", "{}", null);
        assertErrorJson(invalidSweepResp, 400, "Bad Request", "parameter");
    }

    @Test
    void privacyIncentiveAndRechargeEndpoints() throws Exception {
        // POST /api/v1/participants/{id}/recharge
        HttpResult rechargeResp = request("POST", "/api/v1/participants/w-1/recharge", "{\"targetBattery\":85.0}", null);
        assertEquals(200, rechargeResp.status);
        LiveParticipantView recharged = objectMapper.readValue(rechargeResp.body, LiveParticipantView.class);
        assertEquals(85.0, recharged.getBatteryLevel(), 1e-6);
        assertEquals("w-1", liveService.lastRechargedParticipantId);

        HttpResult rechargeMissing = request("POST", "/api/v1/participants/missing/recharge", null, null);
        assertErrorJson(rechargeMissing, 404, "Not Found", "missing");

        // GET /api/v1/privacy/config
        HttpResult getPrivacyResp = request("GET", "/api/v1/privacy/config", null, null);
        assertEquals(200, getPrivacyResp.status);
        PrivacyConfigResponse cfg = objectMapper.readValue(getPrivacyResp.body, PrivacyConfigResponse.class);
        assertFalse(cfg.isEnabled());
        assertEquals(0.5, cfg.getEpsilon(), 1e-6);

        // PUT /api/v1/privacy/config
        HttpResult putPrivacyResp = request(
                "PUT", "/api/v1/privacy/config", "{\"enabled\":true,\"epsilon\":0.25,\"seed\":99}", null
        );
        assertEquals(200, putPrivacyResp.status);
        PrivacyConfigResponse updatedCfg = objectMapper.readValue(putPrivacyResp.body, PrivacyConfigResponse.class);
        assertTrue(updatedCfg.isEnabled());
        assertEquals(0.25, updatedCfg.getEpsilon(), 1e-6);
        assertEquals(99L, updatedCfg.getSeed());
        assertEquals(8.0, updatedCfg.getExpectedPerturbationDistance(), 1e-6);
        assertEquals(1, updatedCfg.getOverlays().size());

        // Invalid epsilon -> 400
        HttpResult badEpsResp = request("PUT", "/api/v1/privacy/config", "{\"epsilon\":-1.0}", null);
        assertErrorJson(badEpsResp, 400, "Bad Request", "epsilon");

        // POST /api/v1/privacy/tradeoff
        HttpResult tradeoffResp = request(
                "POST", "/api/v1/privacy/tradeoff",
                "{\"epsilons\":[0.2,2.0],\"algorithm\":\"HeteroCollab\",\"preset\":\"HETERO_COLLAB\",\"seedsPerPoint\":2}",
                null
        );
        assertEquals(200, tradeoffResp.status);
        PrivacyTradeoffResponse tradeoff = objectMapper.readValue(tradeoffResp.body, PrivacyTradeoffResponse.class);
        assertEquals("HeteroCollab", tradeoff.getAlgorithm());
        assertEquals(2, tradeoff.getPoints().size());
        assertTrue(tradeoff.getSvg().contains("<svg"));

        // POST /api/v1/incentives/evaluate
        HttpResult incResp = request(
                "POST", "/api/v1/incentives/evaluate",
                "{\"budgetLimit\":60.0,\"useCurrentParticipants\":false,\"participantCount\":12,\"seed\":42}",
                null
        );
        assertEquals(200, incResp.status);
        IncentiveEvaluateResponse inc = objectMapper.readValue(incResp.body, IncentiveEvaluateResponse.class);
        assertEquals(60.0, inc.getBudgetLimit(), 1e-6);
        assertEquals(12, inc.getBidderCount());
        assertEquals("SYNTHETIC_POOL", inc.getSource());
        assertEquals(1, inc.getMechanisms().size());
        assertTrue(inc.getMechanisms().get(0).isIncentiveCompatible());
        assertTrue(inc.getSvg().contains("<svg"));

        // Invalid budget -> 400
        HttpResult badBudgetResp = request("POST", "/api/v1/incentives/evaluate", "{\"budgetLimit\":0}", null);
        assertErrorJson(badBudgetResp, 400, "Bad Request", "budgetLimit");
    }

    @Test
    void globalExceptionHandlerMaps400404409And500ToConsistentJson() throws Exception {
        // 400: Malformed JSON -> HttpMessageNotReadableException
        HttpResult malformedResp = request("POST", "/api/v1/tasks", "{not-valid-json", null);
        assertErrorJson(malformedResp, 400, "Bad Request", null);

        // 400: IllegalArgumentException from service
        liveService.nextException = new IllegalArgumentException("Reward pool must be positive");
        HttpResult badArgResp = request("POST", "/api/v1/tasks", "{\"title\":\"Bad\"}", null);
        assertErrorJson(badArgResp, 400, "Bad Request", "Reward pool must be positive");

        // 409: IllegalStateException from service
        liveService.nextException = new IllegalStateException("Task has no submissions to evaluate");
        HttpResult conflictResp = request("POST", "/api/v1/tasks/task-1/evaluate", null, null);
        assertErrorJson(conflictResp, 409, "Conflict", "Task has no submissions to evaluate");

        // 405: Unsupported HTTP method on valid path
        HttpResult methodNotAllowedResp = request("DELETE", "/api/v1/system/health", null, null);
        assertErrorJson(methodNotAllowedResp, 405, "Method Not Allowed", null);

        // 500: Unexpected RuntimeException from service
        agentService.nextException = new RuntimeException("Unexpected storage failure");
        HttpResult serverErrorResp = request("POST", "/api/v1/agent/chat", "{\"prompt\":\"hi\"}", null);
        assertErrorJson(serverErrorResp, 500, "Internal Server Error", "Unexpected storage failure");
    }

    private void assertErrorJson(HttpResult result, int expectedStatus, String expectedError, String expectedMsgSub)
            throws Exception {
        assertEquals(expectedStatus, result.status, "Unexpected HTTP status; body=" + result.body);
        JsonNode json = objectMapper.readTree(result.body);
        assertTrue(json.has("timestamp") && json.get("timestamp").asLong() > 0L);
        assertEquals(expectedStatus, json.get("status").asInt());
        assertEquals(expectedError, json.get("error").asText());
        assertTrue(json.has("message") && !json.get("message").asText().trim().isEmpty());
        if (expectedMsgSub != null) {
            assertTrue(json.get("message").asText().contains(expectedMsgSub),
                    "Expected message to contain '" + expectedMsgSub + "', got: " + json.get("message").asText());
        }
    }

    private HttpResult request(String method, String path, String jsonBody, String accept) throws IOException {
        URL url = new URL("http://127.0.0.1:" + port + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        if (accept != null) {
            conn.setRequestProperty("Accept", accept);
        }
        if (jsonBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(bytes);
            }
        }
        int status = conn.getResponseCode();
        String contentType = conn.getContentType();
        InputStream stream = (status >= 400) ? conn.getErrorStream() : conn.getInputStream();
        String body = readStream(stream);
        conn.disconnect();
        return new HttpResult(status, contentType, body);
    }

    private static String readStream(InputStream stream) throws IOException {
        if (stream == null) {
            return "";
        }
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int len;
            while ((len = in.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static final class HttpResult {
        private final int status;
        private final String contentType;
        private final String body;

        private HttpResult(int status, String contentType, String body) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
        }
    }

    @Import({
            ServletWebServerFactoryAutoConfiguration.class,
            DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class,
            JacksonAutoConfiguration.class
    })
    static class StandaloneMvcTestConfig {

        @Bean
        StubLiveCrowdService liveCrowdService() {
            return new StubLiveCrowdService();
        }

        @Bean
        StubHybridCrowdService hybridCrowdService() {
            return new StubHybridCrowdService();
        }

        @Bean
        StubSseEventHub sseEventHub() {
            return new StubSseEventHub();
        }

        @Bean
        StubAgentChatService agentChatService() {
            return new StubAgentChatService();
        }

        @Bean
        SystemController systemController(LiveCrowdService live, SseEventHub hub) {
            return new SystemController(live, hub);
        }

        @Bean
        TaskController taskController(LiveCrowdService live) {
            return new TaskController(live);
        }

        @Bean
        ParticipantController participantController(LiveCrowdService live) {
            return new ParticipantController(live);
        }

        @Bean
        ActiveAlgorithmController activeAlgorithmController(LiveCrowdService live) {
            return new ActiveAlgorithmController(live);
        }

        @Bean
        HybridAndBenchmarkController hybridAndBenchmarkController(
                HybridCrowdService hybrid, LiveCrowdService live, AgentChatService agent) {
            return new HybridAndBenchmarkController(hybrid, live, agent);
        }

        @Bean
        PrivacyAndIncentiveController privacyAndIncentiveController(LiveCrowdService live) {
            return new PrivacyAndIncentiveController(live);
        }

        @Bean
        CampaignController campaignController(LiveCrowdService live) {
            return new CampaignController(live);
        }

        @Bean
        GlobalExceptionHandler globalExceptionHandler() {
            return new GlobalExceptionHandler();
        }
    }
}
