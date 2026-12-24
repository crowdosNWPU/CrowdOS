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
package cn.crowdos.server;

import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.model.AgentChatResponse;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.DatasetImportResponse;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.HybridStepResponse;
import cn.crowdos.server.model.LeaderboardEntry;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ParameterSweepResponse;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.simsys.dataset.DatasetSummary;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Full-context end-to-end integration test booting the real {@link CrowdOSServerApplication}
 * on an ephemeral HTTP port ({@code --server.port=0}) with isolated temporary storage and
 * verifying static UI/ALGO coexistence, live task/TRO/credibility lifecycle, sensor pipeline,
 * hybrid simulation, 11-algorithm benchmark, MeCo agent chat, live SSE streaming, and full
 * restart persistence recovery.
 */
class CrowdOSServerIntegrationTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ConfigurableApplicationContext activeContext;

    @BeforeEach
    void beforeEach() {
        Kernel.shutdown();
    }

    @AfterEach
    void afterEach() {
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

    @Test
    void staticUiAndAlgoRoutesCoexistCleanly(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("state"), tempDir.resolve("memo.json"));

        // GET / -> 200 HTML admin console
        HttpResult indexResp = request(server.port, "GET", "/", null, "text/html");
        assertEquals(200, indexResp.status);
        assertNotNull(indexResp.contentType);
        assertTrue(indexResp.contentType.toLowerCase().contains("text/html"));
        assertTrue(indexResp.body.contains("CrowdOS"));

        // GET /worker -> 200 HTML forwarded to SPA index.html
        HttpResult workerResp = request(server.port, "GET", "/worker", null, "text/html");
        assertEquals(200, workerResp.status);
        assertNotNull(workerResp.contentType);
        assertTrue(workerResp.contentType.toLowerCase().contains("text/html"));
        assertTrue(workerResp.body.contains("worker.js") || workerResp.body.contains("CrowdOS"));

        // Spring MVC 6 explicit SPA routes (including trailing slashes and legacy /worker.html)
        for (String spaRoute : new String[]{"/ops", "/ops/", "/research", "/research/", "/worker/", "/worker.html"}) {
            HttpResult spaResp = request(server.port, "GET", spaRoute, null, "text/html");
            assertEquals(200, spaResp.status, "Expected 200 for SPA route " + spaRoute);
            assertNotNull(spaResp.contentType);
            assertTrue(spaResp.contentType.toLowerCase().contains("text/html"));
            assertTrue(spaResp.body.contains("CrowdOS"));
        }

        // GET /api/v1/openapi.json -> 200 OpenAPI 3.0.3
        HttpResult openApiResp = request(server.port, "GET", "/api/v1/openapi.json", null, null);
        assertEquals(200, openApiResp.status);
        JsonNode openApi = objectMapper.readTree(openApiResp.body);
        assertEquals("3.0.3", openApi.path("openapi").asText());
        assertTrue(openApi.path("paths").has("/api/v1/algorithms"));
        assertTrue(openApi.path("paths").has("/api/v1/tasks/dispatch"));
        assertTrue(openApi.path("paths").has("/api/v1/events/stream"));

        // GET /api/v1/algorithms -> 200 served by ALGO's AlgorithmController with all 11 algorithms
        HttpResult algoResp = request(server.port, "GET", "/api/v1/algorithms", null, null);
        assertEquals(200, algoResp.status);
        JsonNode algoJson = objectMapper.readTree(algoResp.body);
        assertTrue(algoJson.path("totalCount").asInt() >= 11,
                "Expected at least 11 registered algorithms, got: " + algoResp.body);
        assertTrue(algoJson.path("algorithms").isArray());
        assertTrue(algoJson.path("algorithms").size() >= 11);

        // GET /api/v1/system/health -> 200 UP
        HttpResult healthResp = request(server.port, "GET", "/api/v1/system/health", null, null);
        assertEquals(200, healthResp.status);
        SystemHealthResponse health = objectMapper.readValue(healthResp.body, SystemHealthResponse.class);
        assertEquals("UP", health.getStatus());
        assertTrue(health.getRegisteredAlgorithmCount() >= 11);
        assertEquals("JSON", health.getStorageType());
    }

    @Test
    void fullLiveLifecycleAutoTroAndRestartPersistenceRecovery(@TempDir Path tempDir) throws Exception {
        Path storageDir = tempDir.resolve("runtime-data");
        Path memoFile = tempDir.resolve("agent-memo.json");
        RunningServer server1 = bootServer(storageDir, memoFile);

        // 1. Register 3 workers (2 honest + 1 malicious)
        HttpResult w1Resp = request(server1.port, "POST", "/api/v1/participants",
                "{\"id\":\"w-honest-1\",\"name\":\"Alice\",\"x\":22.0,\"y\":24.0,"
                        + "\"skills\":[\"noise\",\"gps\"],\"reliability\":0.92,\"bidCost\":8.0,\"kind\":\"HUMAN\"}",
                null);
        assertEquals(201, w1Resp.status);
        LiveParticipantView w1 = objectMapper.readValue(w1Resp.body, LiveParticipantView.class);

        HttpResult w2Resp = request(server1.port, "POST", "/api/v1/participants",
                "{\"id\":\"w-honest-2\",\"name\":\"Bob\",\"x\":26.0,\"y\":25.0,"
                        + "\"skills\":[\"noise\",\"gps\"],\"reliability\":0.88,\"bidCost\":9.0,\"kind\":\"HUMAN\"}",
                null);
        assertEquals(201, w2Resp.status);
        LiveParticipantView w2 = objectMapper.readValue(w2Resp.body, LiveParticipantView.class);

        HttpResult w3Resp = request(server1.port, "POST", "/api/v1/participants",
                "{\"id\":\"w-malicious\",\"name\":\"Mallory\",\"x\":24.0,\"y\":26.0,"
                        + "\"skills\":[\"noise\",\"gps\"],\"reliability\":0.85,\"bidCost\":10.0,\"kind\":\"HUMAN\",\"malicious\":true}",
                null);
        assertEquals(201, w3Resp.status);
        LiveParticipantView w3 = objectMapper.readValue(w3Resp.body, LiveParticipantView.class);

        int initialHonestCred = w1.getCredibility();
        int initialMaliciousCred = w3.getCredibility();

        // 2. Create a numeric task (minSubmissions=3, trueValue=50.0)
        HttpResult taskResp = request(server1.port, "POST", "/api/v1/tasks",
                "{\"title\":\"Library Noise Survey\",\"description\":\"Measure dB near library\","
                        + "\"x\":25.0,\"y\":25.0,\"radius\":80.0,\"taskType\":\"NUMERIC\","
                        + "\"requiredSkills\":[\"noise\",\"gps\"],\"minReliability\":0.70,"
                        + "\"maxBudget\":30.0,\"rewardPool\":100.0,\"minSubmissions\":3,\"trueValue\":50.0}",
                null);
        assertEquals(201, taskResp.status);
        LiveTaskView createdTask = objectMapper.readValue(taskResp.body, LiveTaskView.class);
        String taskId = createdTask.getId();
        assertNotNull(taskId);
        assertEquals(3, createdTask.getMinSubmissions());
        assertEquals(Double.valueOf(50.0), createdTask.getTrueValue());

        // 3. Switch active algorithm to RobustTA and dispatch
        HttpResult robustSwitch = request(server1.port, "PUT", "/api/v1/algorithms/active",
                "{\"algorithm\":\"RobustTA\"}", null);
        assertEquals(200, robustSwitch.status);
        assertEquals("RobustTA", objectMapper.readTree(robustSwitch.body).path("activeAlgorithm").asText());

        HttpResult robustDispatchResp = request(server1.port, "POST", "/api/v1/tasks/dispatch", null, null);
        assertEquals(200, robustDispatchResp.status);
        DispatchResponse robustDispatch = objectMapper.readValue(robustDispatchResp.body, DispatchResponse.class);
        assertEquals("RobustTA", robustDispatch.getAlgorithm());
        assertTrue(robustDispatch.getDispatchedTaskCount() >= 1);
        assertFalse(robustDispatch.getEdges().isEmpty());

        // 4. Switch active algorithm to PrivacyTruthfulAuction and dispatch
        HttpResult auctionSwitch = request(server1.port, "PUT", "/api/v1/algorithms/active",
                "{\"algorithm\":\"PrivacyTruthfulAuction\"}", null);
        assertEquals(200, auctionSwitch.status);
        assertEquals("PrivacyTruthfulAuction",
                objectMapper.readTree(auctionSwitch.body).path("activeAlgorithm").asText());

        HttpResult auctionDispatchResp = request(server1.port, "POST", "/api/v1/tasks/dispatch",
                "{\"taskIds\":[\"" + taskId + "\"]}", null);
        assertEquals(200, auctionDispatchResp.status);
        DispatchResponse auctionDispatch = objectMapper.readValue(auctionDispatchResp.body, DispatchResponse.class);
        assertEquals("PrivacyTruthfulAuction", auctionDispatch.getAlgorithm());
        assertTrue(auctionDispatch.getDispatchedTaskCount() >= 1);
        assertFalse(auctionDispatch.getEdges().isEmpty());
        assertFalse(auctionDispatch.getAuctionPayments().isEmpty());

        // 5. Submit 2 honest values (50.0, 50.4) + 1 malicious value (95.0) -> triggers auto-TRO
        HttpResult sub1 = request(server1.port, "POST", "/api/v1/tasks/" + taskId + "/submissions",
                "{\"participantId\":\"" + w1.getId() + "\",\"numericValue\":50.0,\"autoEvaluate\":true}", null);
        assertEquals(201, sub1.status);
        SubmissionAckResponse ack1 = objectMapper.readValue(sub1.body, SubmissionAckResponse.class);
        assertEquals(1, ack1.getTaskSubmissionCount());
        assertFalse(ack1.isAutoEvaluated());

        HttpResult sub2 = request(server1.port, "POST", "/api/v1/tasks/" + taskId + "/submissions",
                "{\"participantId\":\"" + w2.getId() + "\",\"numericValue\":50.4,\"autoEvaluate\":true}", null);
        assertEquals(201, sub2.status);
        SubmissionAckResponse ack2 = objectMapper.readValue(sub2.body, SubmissionAckResponse.class);
        assertEquals(2, ack2.getTaskSubmissionCount());
        assertFalse(ack2.isAutoEvaluated());

        HttpResult sub3 = request(server1.port, "POST", "/api/v1/tasks/" + taskId + "/submissions",
                "{\"participantId\":\"" + w3.getId() + "\",\"numericValue\":95.0,\"autoEvaluate\":true}", null);
        assertEquals(201, sub3.status);
        SubmissionAckResponse ack3 = objectMapper.readValue(sub3.body, SubmissionAckResponse.class);
        assertEquals(3, ack3.getTaskSubmissionCount());
        assertTrue(ack3.isAutoEvaluated(), "Expected auto-TRO evaluation on 3rd submission");
        assertNotNull(ack3.getEvaluation());
        assertNotNull(ack3.getEvaluation().getQualityReport());
        assertTrue(ack3.getEvaluation().getQualityReport().getAnomalyParticipantIds().contains(w3.getId()),
                "Malicious worker should be flagged as anomaly");

        // 6. Verify TRO completion, rewards, and credibility updates in /api/v1/system/snapshot
        HttpResult snap1Resp = request(server1.port, "GET", "/api/v1/system/snapshot", null, null);
        assertEquals(200, snap1Resp.status);
        SystemSnapshotResponse snap1 = objectMapper.readValue(snap1Resp.body, SystemSnapshotResponse.class);
        assertSnapshotAfterTro(snap1, taskId, w1.getId(), w2.getId(), w3.getId(),
                initialHonestCred, initialMaliciousCred);

        // 7. Full restart persistence recovery: shut down server 1 + reset Kernel singleton, boot server 2
        closeContext();
        Kernel.shutdown();

        RunningServer server2 = bootServer(storageDir, memoFile);

        // Verify active algorithm survived restart
        HttpResult activeAfterRestart = request(server2.port, "GET", "/api/v1/algorithms/active", null, null);
        assertEquals(200, activeAfterRestart.status);
        assertEquals("PrivacyTruthfulAuction",
                objectMapper.readTree(activeAfterRestart.body).path("activeAlgorithm").asText());

        // Verify full state survived restart via /api/v1/system/snapshot
        HttpResult snap2Resp = request(server2.port, "GET", "/api/v1/system/snapshot", null, null);
        assertEquals(200, snap2Resp.status);
        SystemSnapshotResponse snap2 = objectMapper.readValue(snap2Resp.body, SystemSnapshotResponse.class);
        assertEquals("PrivacyTruthfulAuction", snap2.getHealth().getActiveAlgorithm());
        assertSnapshotAfterTro(snap2, taskId, w1.getId(), w2.getId(), w3.getId(),
                initialHonestCred, initialMaliciousCred);
    }

    @Test
    void sensorHybridBenchmarkAgentChatAndLiveSseEndToEnd(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("state"), tempDir.resolve("memo.json"));

        // 1. Open live SSE stream in background and verify connected handshake + live pushed event
        CountDownLatch connectedLatch = new CountDownLatch(1);
        CountDownLatch liveEventLatch = new CountDownLatch(1);
        AtomicReference<String> capturedLiveLine = new AtomicReference<>();
        AtomicReference<HttpURLConnection> sseConnRef = new AtomicReference<>();
        ExecutorService sseExecutor = Executors.newSingleThreadExecutor();
        try {
            sseExecutor.submit(new Runnable() {
                @Override
                public void run() {
                    HttpURLConnection conn = null;
                    try {
                        URL url = new URL("http://127.0.0.1:" + server.port + "/api/v1/events/stream");
                        conn = (HttpURLConnection) url.openConnection();
                        sseConnRef.set(conn);
                        conn.setRequestMethod("GET");
                        conn.setRequestProperty("Accept", "text/event-stream");
                        conn.setConnectTimeout(5000);
                        conn.setReadTimeout(10000);
                        if (conn.getResponseCode() != 200) {
                            return;
                        }
                        try (BufferedReader reader = new BufferedReader(
                                new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                            String line;
                            boolean sawConnectedEvent = false;
                            while ((line = reader.readLine()) != null) {
                                if (line.contains("event:connected")) {
                                    sawConnectedEvent = true;
                                } else if (sawConnectedEvent && line.startsWith("data:")
                                        && line.contains("\"connected\"")) {
                                    connectedLatch.countDown();
                                } else if (connectedLatch.getCount() == 0 && line.startsWith("data:")
                                        && line.contains("SENSOR_INGESTED")) {
                                    capturedLiveLine.set(line);
                                    liveEventLatch.countDown();
                                    break;
                                }
                            }
                        }
                    } catch (IOException ignored) {
                        // Expected if connection is closed after latches complete
                    } finally {
                        if (conn != null) {
                            conn.disconnect();
                        }
                    }
                }
            });

            assertTrue(connectedLatch.await(5, TimeUnit.SECONDS),
                    "SSE stream should deliver connected handshake event");

            // 2. Sensor ingest + summary (also triggers SENSOR_INGESTED live SSE push)
            HttpResult ingestResp = request(server.port, "POST", "/api/v1/sensors/ingest",
                    "{\"deviceId\":\"dev-campus-1\",\"sensorType\":\"temperature\",\"value\":23.5,\"timestamp\":1700000001000}",
                    null);
            assertEquals(200, ingestResp.status);
            JsonNode ingestJson = objectMapper.readTree(ingestResp.body);
            assertEquals("ACCEPTED", ingestJson.path("status").asText());
            assertTrue(ingestJson.path("accepted").asBoolean());

            assertTrue(liveEventLatch.await(5, TimeUnit.SECONDS),
                    "SSE stream should receive live SENSOR_INGESTED event");
            assertNotNull(capturedLiveLine.get());
            assertTrue(capturedLiveLine.get().contains("SENSOR_INGESTED"));

            HttpResult summaryResp = request(server.port, "GET",
                    "/api/v1/sensors/dev-campus-1/summary?sensorType=temperature", null, null);
            assertEquals(200, summaryResp.status);
            JsonNode summaryJson = objectMapper.readTree(summaryResp.body);
            assertEquals("dev-campus-1", summaryJson.path("deviceId").asText());
            assertEquals("temperature", summaryJson.path("sensorType").asText());
            assertEquals(1, summaryJson.path("count").asInt());
            assertEquals(23.5, summaryJson.path("latest").asDouble(), 1e-4);
        } finally {
            HttpURLConnection conn = sseConnRef.get();
            if (conn != null) {
                conn.disconnect();
            }
            sseExecutor.shutdownNow();
            sseExecutor.awaitTermination(3, TimeUnit.SECONDS);
        }

        // 3. Hybrid preset -> spawn -> step
        HttpResult presetResp = request(server.port, "POST", "/api/v1/hybrid/preset",
                "{\"preset\":\"CAMPUS_MCS\",\"seed\":42,\"tasks\":4,\"participants\":6,\"clearExisting\":true}", null);
        assertEquals(200, presetResp.status);
        SystemSnapshotResponse presetSnap = objectMapper.readValue(presetResp.body, SystemSnapshotResponse.class);
        assertEquals(4, presetSnap.getTasks().size());
        assertEquals(6, presetSnap.getParticipants().size());

        HttpResult spawnResp = request(server.port, "POST", "/api/v1/hybrid/spawn",
                "{\"count\":4,\"seed\":42,\"maliciousRatio\":0.25}", null);
        assertEquals(200, spawnResp.status);
        List<LiveParticipantView> spawned = objectMapper.readValue(
                spawnResp.body, new TypeReference<List<LiveParticipantView>>() {}
        );
        assertEquals(4, spawned.size());

        HttpResult stepResp = request(server.port, "POST", "/api/v1/hybrid/step",
                "{\"seed\":42,\"autoDispatch\":true,\"autoEvaluate\":true}", null);
        assertEquals(200, stepResp.status);
        HybridStepResponse step = objectMapper.readValue(stepResp.body, HybridStepResponse.class);
        assertEquals(1, step.getStepNumber());
        assertNotNull(step.getSnapshot());
        assertEquals(10, step.getSnapshot().getParticipants().size());

        // 4. 11-algorithm benchmark run (seed=42)
        HttpResult benchResp = request(server.port, "POST", "/api/v1/benchmark/run",
                "{\"preset\":\"CAMPUS_MCS\",\"seed\":42,\"timeSlots\":1,\"enableReliability\":true,\"enableNoise\":true}",
                null);
        assertEquals(200, benchResp.status);
        BenchmarkRunResponse bench = objectMapper.readValue(benchResp.body, BenchmarkRunResponse.class);
        assertEquals(42L, bench.getSeed());
        assertTrue(bench.getResults().size() >= 11,
                "Expected all 11 algorithms in benchmark results, got: " + bench.getResults().size());
        assertNotNull(bench.getMarkdown());
        assertFalse(bench.getMarkdown().trim().isEmpty());
        assertNotNull(bench.getCsv());
        assertFalse(bench.getCsv().trim().isEmpty());

        // 5. Web AI Agent chat twice -> second call triggers MeCo memoHit=true
        HttpResult chat1Resp = request(server.port, "POST", "/api/v1/agent/chat",
                "{\"prompt\":\"推荐适合工人容易爽约场景的鲁棒算法\",\"resetMemo\":true}", null);
        assertEquals(200, chat1Resp.status);
        AgentChatResponse chat1 = objectMapper.readValue(chat1Resp.body, AgentChatResponse.class);
        assertFalse(chat1.isMemoHit());
        assertEquals("RobustTA", chat1.getRecommendedAlgorithm());

        HttpResult chat2Resp = request(server.port, "POST", "/api/v1/agent/chat",
                "{\"prompt\":\"工人容易爽约应该推荐什么鲁棒算法\",\"resetMemo\":false}", null);
        assertEquals(200, chat2Resp.status);
        AgentChatResponse chat2 = objectMapper.readValue(chat2Resp.body, AgentChatResponse.class);
        assertTrue(chat2.isMemoHit(), "Second equivalent agent prompt should hit MeCo memoization");
        assertTrue(chat2.getMemoHits() >= 1);
        assertEquals("RobustTA", chat2.getRecommendedAlgorithm());
    }

    @Test
    void datasetsMultiSeedBenchmarkAndParameterSweepEndToEnd(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("state"), tempDir.resolve("memo.json"));

        // 1. OpenAPI documents new M4 endpoints
        HttpResult openApiResp = request(server.port, "GET", "/api/v1/openapi.json", null, null);
        assertEquals(200, openApiResp.status);
        JsonNode openApiPaths = objectMapper.readTree(openApiResp.body).path("paths");
        assertTrue(openApiPaths.has("/api/v1/datasets"));
        assertTrue(openApiPaths.has("/api/v1/datasets/import"));
        assertTrue(openApiPaths.has("/api/v1/experiments/sweep"));

        // 2. GET /api/v1/datasets returns built-in real-world samples
        HttpResult datasetsResp = request(server.port, "GET", "/api/v1/datasets", null, null);
        assertEquals(200, datasetsResp.status);
        List<DatasetSummary> datasets = objectMapper.readValue(
                datasetsResp.body, new TypeReference<List<DatasetSummary>>() {}
        );
        assertEquals(2, datasets.size());
        assertEquals("geolife_sample", datasets.get(0).getId());
        assertEquals("foursquare_sample", datasets.get(1).getId());

        // 3. POST /api/v1/datasets/import with built-in sample + loadToCanvas=true
        HttpResult importGeoResp = request(server.port, "POST", "/api/v1/datasets/import",
                "{\"sampleId\":\"geolife_sample\",\"loadToCanvas\":true,\"clearExisting\":true}", null);
        assertEquals(200, importGeoResp.status);
        DatasetImportResponse geoImported = objectMapper.readValue(importGeoResp.body, DatasetImportResponse.class);
        assertEquals("geolife_sample", geoImported.getDatasetId());
        assertEquals("GEOLIFE", geoImported.getFormat());
        assertTrue(geoImported.isLoadedToCanvas());
        assertNotNull(geoImported.getScenario());
        assertNotNull(geoImported.getSnapshot());
        assertEquals(12, geoImported.getSnapshot().getTasks().size());
        assertEquals(16, geoImported.getSnapshot().getParticipants().size());

        // Dispatch on the live canvas loaded from GeoLife
        HttpResult geoDispatchResp = request(server.port, "POST", "/api/v1/tasks/dispatch", null, null);
        assertEquals(200, geoDispatchResp.status);
        DispatchResponse geoDispatch = objectMapper.readValue(geoDispatchResp.body, DispatchResponse.class);
        assertTrue(geoDispatch.getDispatchedTaskCount() >= 1);

        // 4. POST /api/v1/datasets/import with raw text (loadToCanvas=false)
        String rawTaxiPayload = "{"
                + "\"format\":\"taxi\","
                + "\"scenarioName\":\"taxi-inline\","
                + "\"loadToCanvas\":false,"
                + "\"rawContent\":\"taxi_id,lat,lon,timestamp\\n"
                + "tx1,41.890,12.492,2024-01-01 08:00:00\\n"
                + "tx2,41.902,12.496,2024-01-01 08:10:00\\n"
                + "tx3,41.895,12.482,2024-01-01 08:20:00\\n\""
                + "}";
        HttpResult rawImportResp = request(server.port, "POST", "/api/v1/datasets/import", rawTaxiPayload, null);
        assertEquals(200, rawImportResp.status);
        DatasetImportResponse taxiImported = objectMapper.readValue(rawImportResp.body, DatasetImportResponse.class);
        assertEquals("taxi-inline", taxiImported.getDatasetId());
        assertEquals("TAXI", taxiImported.getFormat());
        assertFalse(taxiImported.isLoadedToCanvas());
        assertNull(taxiImported.getSnapshot());
        assertEquals(3, taxiImported.getScenario().getParticipants().size());

        // 5. POST /api/v1/hybrid/preset seamlessly loads built-in foursquare_sample
        HttpResult fsPresetResp = request(server.port, "POST", "/api/v1/hybrid/preset",
                "{\"preset\":\"foursquare_sample\",\"seed\":42,\"clearExisting\":true}", null);
        assertEquals(200, fsPresetResp.status);
        SystemSnapshotResponse fsSnap = objectMapper.readValue(fsPresetResp.body, SystemSnapshotResponse.class);
        assertEquals(14, fsSnap.getTasks().size());
        assertEquals(20, fsSnap.getParticipants().size());

        // 6. POST /api/v1/benchmark/run with dataset + multi-seed + LaTeX/BibTeX/SVG
        HttpResult benchResp = request(server.port, "POST", "/api/v1/benchmark/run",
                "{\"dataset\":\"geolife_sample\",\"algorithms\":[\"T_Most\",\"STCorrelatedMTA\",\"RobustTA\"],"
                        + "\"seed\":42,\"seedCount\":2,\"enableReliability\":true,\"enableNoise\":true,"
                        + "\"metric\":\"completionRate\"}",
                null);
        assertEquals(200, benchResp.status);
        BenchmarkRunResponse bench = objectMapper.readValue(benchResp.body, BenchmarkRunResponse.class);
        assertEquals("geolife_sample", bench.getScenarioName());
        assertEquals(42L, bench.getSeed());
        assertEquals(2, bench.getSeeds().size());
        assertEquals(3, bench.getResults().size());
        assertEquals(3, bench.getAggregatedResults().size());
        assertTrue(bench.getMarkdown().contains("±"));
        assertTrue(bench.getCsv().contains("completion_rate_mean"));
        assertTrue(bench.getLatex().contains("\\toprule"));
        assertTrue(bench.getBibtex().contains("@misc{crowdos_nwpu"));
        assertTrue(bench.getSvg().contains("<svg"));

        // 7. POST /api/v1/experiments/sweep with svgByMetric + latex + bibtex + markdown + csv
        HttpResult sweepResp = request(server.port, "POST", "/api/v1/experiments/sweep",
                "{\"parameter\":\"PARTICIPANT_COUNT\",\"values\":[10,20],"
                        + "\"algorithms\":[\"T_Most\",\"RobustTA\"],\"preset\":\"CAMPUS_MCS\","
                        + "\"seed\":42,\"seedsPerPoint\":2,\"enableNoise\":true,\"metric\":\"completionRate\"}",
                null);
        assertEquals(200, sweepResp.status);
        ParameterSweepResponse sweep = objectMapper.readValue(sweepResp.body, ParameterSweepResponse.class);
        assertNotNull(sweep.getReport());
        assertEquals(2, sweep.getReport().getPoints().size());
        assertEquals(2, sweep.getReport().getSeeds().size());
        assertEquals("completionRate", sweep.getMetric());
        assertTrue(sweep.getMarkdown().contains("RobustTA"));
        assertTrue(sweep.getCsv().contains("PARTICIPANT_COUNT"));
        assertTrue(sweep.getLatex().contains("\\begin{table*}"));
        assertTrue(sweep.getBibtex().contains("@misc{crowdos_nwpu"));
        assertTrue(sweep.getSvg().contains("<svg"));
        assertTrue(sweep.getSvgByMetric().containsKey("completionRate"));
        assertTrue(sweep.getSvgByMetric().containsKey("totalTravelDistance"));
        assertTrue(sweep.getSvgByMetric().containsKey("totalCost"));
        assertTrue(sweep.getSvgByMetric().containsKey("workloadGini"));
        assertTrue(sweep.getSvgByMetric().containsKey("truthMae"));
        assertTrue(sweep.getSvgByMetric().containsKey("runtimeMillis"));
        assertTrue(sweep.getSvgByMetric().get("truthMae").contains("<svg"));
    }

    private void assertSnapshotAfterTro(
            SystemSnapshotResponse snapshot,
            String taskId,
            String honest1Id,
            String honest2Id,
            String maliciousId,
            int initialHonestCred,
            int initialMaliciousCred) {
        LiveTaskView task = findTask(snapshot.getTasks(), taskId);
        assertNotNull(task, "Task should exist in snapshot");
        assertEquals("COMPLETED", task.getStatus());
        assertEquals(3, task.getSubmissionCount());
        assertNotNull(task.getQualityReport(), "TRO QualityReport must be populated");
        assertNotNull(task.getQualityReport().getAggregatedNumericTruth());
        assertTrue(Math.abs(task.getQualityReport().getAggregatedNumericTruth().doubleValue() - 50.2) < 2.0,
                "Aggregated numeric truth should converge near honest readings (~50.2), got: "
                        + task.getQualityReport().getAggregatedNumericTruth());
        assertTrue(task.getQualityReport().getAnomalyParticipantIds().contains(maliciousId),
                "Malicious participant should be marked as anomaly in TRO report");
        assertTrue(task.getRewardAllocations().containsKey(honest1Id));
        assertTrue(task.getRewardAllocations().containsKey(honest2Id));
        assertTrue(task.getRewardAllocations().get(honest1Id).doubleValue() > 0.0);
        assertTrue(task.getRewardAllocations().get(honest2Id).doubleValue() > 0.0);

        LiveParticipantView h1 = findParticipant(snapshot.getParticipants(), honest1Id);
        LiveParticipantView h2 = findParticipant(snapshot.getParticipants(), honest2Id);
        LiveParticipantView bad = findParticipant(snapshot.getParticipants(), maliciousId);
        assertNotNull(h1);
        assertNotNull(h2);
        assertNotNull(bad);
        assertTrue(h1.getCredibility() > initialHonestCred, "Honest worker 1 credibility should increase");
        assertTrue(h2.getCredibility() > initialHonestCred, "Honest worker 2 credibility should increase");
        assertTrue(bad.getCredibility() < initialMaliciousCred, "Malicious worker credibility should decrease");
        assertTrue(h1.isTrusted());
        assertFalse(bad.isTrusted());
        assertTrue(h1.getTotalRewards() > 0.0);
        assertTrue(h2.getTotalRewards() > 0.0);

        assertFalse(snapshot.getLeaderboard().isEmpty());
        LeaderboardEntry top = snapshot.getLeaderboard().get(0);
        assertTrue(honest1Id.equals(top.getParticipantId()) || honest2Id.equals(top.getParticipantId()),
                "An honest worker should lead the credibility leaderboard");
    }

    private LiveTaskView findTask(List<LiveTaskView> tasks, String taskId) {
        for (LiveTaskView task : tasks) {
            if (taskId.equals(task.getId())) {
                return task;
            }
        }
        return null;
    }

    private LiveParticipantView findParticipant(List<LiveParticipantView> participants, String id) {
        for (LiveParticipantView participant : participants) {
            if (id.equals(participant.getId())) {
                return participant;
            }
        }
        return null;
    }

    private HttpResult request(int port, String method, String path, String jsonBody, String accept) throws IOException {
        URL url = new URL("http://127.0.0.1:" + port + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(20000);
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
        private final String contentType;
        private final String body;

        private HttpResult(int status, String contentType, String body) {
            this.status = status;
            this.contentType = contentType;
            this.body = body;
        }
    }
}
