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

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.model.AgentChatResponse;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.HybridStepResponse;
import cn.crowdos.server.model.IncentiveEvaluateResponse;
import cn.crowdos.server.model.IncentiveMechanismSummary;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ParameterSweepResponse;
import cn.crowdos.server.model.PrivacyConfigResponse;
import cn.crowdos.server.model.PrivacyTradeoffPoint;
import cn.crowdos.server.model.PrivacyTradeoffResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.service.LiveCrowdServiceImpl;
import cn.crowdos.server.service.RuntimeStateStore;
import cn.crowdos.server.service.SseEventHubImpl;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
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
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end Milestone 5 server feature tests covering Human-Machine-Thing (HMT) heterogeneous
 * nodes (`HETERO_COLLAB`, battery drain, `/recharge`), Geo-Indistinguishability (Geo-DP)
 * configuration/overlays/tradeoff SVG & `PRIVACY_EPSILON` sweep, game-theoretic IR/IC incentive
 * evaluation & `StackelbergIncentive` settlement, Agent CN/EN intents, OpenAPI 3.0.3 coverage,
 * and M5 + legacy state persistence recovery.
 */
class M5ServerFeaturesTest {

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
    void heterogeneousPresetMixedSpawnBatteryDrainAndRechargeWorkEndToEnd(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("state"), tempDir.resolve("memo.json"));

        // 1. Load HETERO_COLLAB preset -> verify nodeTypeCounts (HUMAN / UAV / VEHICLE) & orthogonal kind
        HttpResult presetResp = request(server.port, "POST", "/api/v1/hybrid/preset",
                "{\"preset\":\"HETERO_COLLAB\",\"seed\":42,\"clearExisting\":true}", null);
        assertEquals(200, presetResp.status);
        SystemSnapshotResponse snap = objectMapper.readValue(presetResp.body, SystemSnapshotResponse.class);
        assertEquals(24, snap.getParticipants().size());
        assertEquals(18, snap.getTasks().size());
        assertEquals(0, snap.getHealth().getHumanParticipants());
        assertEquals(24, snap.getHealth().getVirtualParticipants());

        Map<String, Integer> ntCounts = snap.getHealth().getNodeTypeCounts();
        assertNotNull(ntCounts);
        assertEquals(Integer.valueOf(12), ntCounts.get("HUMAN"));
        assertEquals(Integer.valueOf(6), ntCounts.get("UAV"));
        assertEquals(Integer.valueOf(6), ntCounts.get("VEHICLE"));

        // 2. Spawn 8 MIXED virtual workers -> deterministic 50% HUMAN (4), 25% UAV (2), 25% VEHICLE (2)
        HttpResult spawnResp = request(server.port, "POST", "/api/v1/hybrid/spawn",
                "{\"count\":8,\"seed\":99,\"maliciousRatio\":0.0,\"nodeType\":\"MIXED\"}", null);
        assertEquals(200, spawnResp.status);
        List<LiveParticipantView> spawned = objectMapper.readValue(
                spawnResp.body, new TypeReference<List<LiveParticipantView>>() {}
        );
        assertEquals(8, spawned.size());
        int spawnedHuman = 0;
        int spawnedUav = 0;
        int spawnedVehicle = 0;
        for (LiveParticipantView p : spawned) {
            assertEquals("VIRTUAL", p.getKind());
            if ("HUMAN".equals(p.getNodeType())) {
                spawnedHuman++;
                assertEquals(15.0, p.getSpeed(), 1e-6);
            } else if ("UAV".equals(p.getNodeType())) {
                spawnedUav++;
                assertEquals(40.0, p.getSpeed(), 1e-6);
            } else if ("VEHICLE".equals(p.getNodeType())) {
                spawnedVehicle++;
                assertEquals(30.0, p.getSpeed(), 1e-6);
            }
        }
        assertEquals(4, spawnedHuman);
        assertEquals(2, spawnedUav);
        assertEquals(2, spawnedVehicle);

        // 3. Reset & test strict UAV constraint + battery drain on step + depleted skip + /recharge recovery
        assertEquals(200, request(server.port, "POST", "/api/v1/hybrid/reset", null, null).status);

        // Register 1 HUMAN, 1 charged VIRTUAL UAV far from task, and 1 depleted VIRTUAL UAV near task
        assertEquals(201, request(server.port, "POST", "/api/v1/participants",
                "{\"id\":\"h-1\",\"name\":\"Pedestrian\",\"kind\":\"VIRTUAL\",\"nodeType\":\"HUMAN\","
                        + "\"x\":50.0,\"y\":50.0,\"skills\":[\"camera\"],\"reliability\":0.95,\"bidCost\":5.0}",
                null).status);
        assertEquals(201, request(server.port, "POST", "/api/v1/participants",
                "{\"id\":\"uav-ok\",\"name\":\"Drone-1\",\"kind\":\"VIRTUAL\",\"nodeType\":\"UAV\","
                        + "\"batteryLevel\":100.0,\"x\":10.0,\"y\":50.0,\"skills\":[\"camera\"],\"reliability\":0.95,\"bidCost\":8.0}",
                null).status);
        assertEquals(201, request(server.port, "POST", "/api/v1/participants",
                "{\"id\":\"uav-low\",\"name\":\"Drone-Empty\",\"kind\":\"VIRTUAL\",\"nodeType\":\"UAV\","
                        + "\"batteryLevel\":0.0,\"x\":48.0,\"y\":50.0,\"skills\":[\"camera\"],\"reliability\":0.95,\"bidCost\":4.0}",
                null).status);

        HttpResult taskResp = request(server.port, "POST", "/api/v1/tasks",
                "{\"title\":\"Aerial Inspection\",\"x\":60.0,\"y\":50.0,\"radius\":90.0,"
                        + "\"requiredSkills\":[\"camera\"],\"allowedNodeTypes\":[\"UAV\"],"
                        + "\"minBatteryLevel\":20.0,\"minSpeed\":35.0,\"requiredRange\":50.0,\"minSubmissions\":1}",
                null);
        assertEquals(201, taskResp.status);
        LiveTaskView uavTask = objectMapper.readValue(taskResp.body, LiveTaskView.class);
        assertEquals(1, uavTask.getAllowedNodeTypes().size());
        assertEquals("UAV", uavTask.getAllowedNodeTypes().get(0));
        assertEquals(Double.valueOf(20.0), uavTask.getMinBatteryLevel());

        // Switch to HeteroCollab and dispatch -> ONLY uav-ok should be assigned
        assertEquals(200, request(server.port, "PUT", "/api/v1/algorithms/active",
                "{\"algorithm\":\"HeteroCollab\"}", null).status);
        HttpResult dispResp = request(server.port, "POST", "/api/v1/tasks/dispatch", null, null);
        assertEquals(200, dispResp.status);
        DispatchResponse dispatched = objectMapper.readValue(dispResp.body, DispatchResponse.class);
        assertEquals("HeteroCollab", dispatched.getAlgorithm());
        assertEquals(1, dispatched.getDispatchedTaskCount());
        assertEquals(1, dispatched.getEdges().size());
        assertEquals("uav-ok", dispatched.getEdges().get(0).getParticipantId());

        // Step once: uav-ok moves by speed=40 (10 -> 50) and drains 40 * 0.85 = 34% battery -> 66%
        HttpResult stepResp = request(server.port, "POST", "/api/v1/hybrid/step",
                "{\"seed\":7,\"autoDispatch\":false,\"autoEvaluate\":false}", null);
        assertEquals(200, stepResp.status);
        HybridStepResponse step = objectMapper.readValue(stepResp.body, HybridStepResponse.class);
        assertEquals(1, step.getMovedWorkers());

        LiveParticipantView uavAfterStep = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/participants/uav-ok", null, null).body,
                LiveParticipantView.class
        );
        assertEquals(50.0, uavAfterStep.getX(), 1e-3);
        assertEquals(66.0, uavAfterStep.getBatteryLevel(), 1e-2);

        // uav-low was skipped (still 0% battery at x=48)
        LiveParticipantView uavLowBefore = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/participants/uav-low", null, null).body,
                LiveParticipantView.class
        );
        assertEquals(0.0, uavLowBefore.getBatteryLevel(), 1e-6);
        assertEquals(48.0, uavLowBefore.getX(), 1e-6);

        // Recharge uav-low to 100% via POST /api/v1/participants/{id}/recharge
        HttpResult rechargeResp = request(server.port, "POST", "/api/v1/participants/uav-low/recharge",
                "{\"targetBattery\":100.0}", null);
        assertEquals(200, rechargeResp.status);
        LiveParticipantView uavRecharged = objectMapper.readValue(rechargeResp.body, LiveParticipantView.class);
        assertEquals(100.0, uavRecharged.getBatteryLevel(), 1e-6);

        // Verify PARTICIPANT_RECHARGED SSE event recorded in snapshot
        SystemSnapshotResponse afterRechargeSnap = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/system/snapshot", null, null).body,
                SystemSnapshotResponse.class
        );
        assertTrue(afterRechargeSnap.getRecentEvents().stream()
                .anyMatch(e -> "PARTICIPANT_RECHARGED".equals(e.getType())));
    }

    @Test
    void geoDpConfigPrivacyDispatchTradeoffSvgAndPrivacySweepWorkEndToEnd(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("state"), tempDir.resolve("memo.json"));

        // Load HETERO_COLLAB preset for rich participant set
        assertEquals(200, request(server.port, "POST", "/api/v1/hybrid/preset",
                "{\"preset\":\"HETERO_COLLAB\",\"seed\":42,\"clearExisting\":true}", null).status);

        // 1. Initially privacy is disabled -> perturbed fields null
        HttpResult initCfgResp = request(server.port, "GET", "/api/v1/privacy/config", null, null);
        assertEquals(200, initCfgResp.status);
        PrivacyConfigResponse initCfg = objectMapper.readValue(initCfgResp.body, PrivacyConfigResponse.class);
        assertFalse(initCfg.isEnabled());
        assertTrue(initCfg.getOverlays().isEmpty());

        List<LiveParticipantView> initParticipants = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/participants", null, null).body,
                new TypeReference<List<LiveParticipantView>>() {}
        );
        assertNull(initParticipants.get(0).getPerturbedX());
        double savedTrueX0 = initParticipants.get(0).getX();
        double savedTrueY0 = initParticipants.get(0).getY();

        // 2. Enable Geo-DP with small epsilon=0.2
        HttpResult smallEpsResp = request(server.port, "PUT", "/api/v1/privacy/config",
                "{\"enabled\":true,\"epsilon\":0.2,\"seed\":42}", null);
        assertEquals(200, smallEpsResp.status);
        PrivacyConfigResponse smallCfg = objectMapper.readValue(smallEpsResp.body, PrivacyConfigResponse.class);
        assertTrue(smallCfg.isEnabled());
        assertEquals(0.2, smallCfg.getEpsilon(), 1e-6);
        assertEquals(10.0, smallCfg.getExpectedPerturbationDistance(), 1e-4);
        assertEquals(24, smallCfg.getOverlays().size());
        assertTrue(smallCfg.getMeanPerturbationDistance() > 0.0);

        // LiveParticipantView now exposes perturbed coordinates while preserving true coordinates
        List<LiveParticipantView> pertParticipants = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/participants", null, null).body,
                new TypeReference<List<LiveParticipantView>>() {}
        );
        assertNotNull(pertParticipants.get(0).getPerturbedX());
        assertNotNull(pertParticipants.get(0).getPerturbedY());
        assertNotNull(pertParticipants.get(0).getPerturbationDistance());
        assertTrue(pertParticipants.get(0).getPerturbationDistance().doubleValue() > 0.0);

        // 3. Switch to large epsilon=2.0 -> mean perturbation strictly smaller than epsilon=0.2
        HttpResult largeEpsResp = request(server.port, "PUT", "/api/v1/privacy/config",
                "{\"enabled\":true,\"epsilon\":2.0,\"seed\":42}", null);
        assertEquals(200, largeEpsResp.status);
        PrivacyConfigResponse largeCfg = objectMapper.readValue(largeEpsResp.body, PrivacyConfigResponse.class);
        assertEquals(1.0, largeCfg.getExpectedPerturbationDistance(), 1e-4);
        assertTrue(smallCfg.getMeanPerturbationDistance() > largeCfg.getMeanPerturbationDistance(),
                "Small epsilon must produce strictly larger mean perturbation than large epsilon");

        // 4. Privacy-aware dispatch populates meanPerturbationDistance & travelOverheadRatio without mutating true coords
        HttpResult dispResp = request(server.port, "POST", "/api/v1/tasks/dispatch",
                "{\"algorithm\":\"HeteroCollab\"}", null);
        assertEquals(200, dispResp.status);
        DispatchResponse dispatched = objectMapper.readValue(dispResp.body, DispatchResponse.class);
        assertNotNull(dispatched.getMeanPerturbationDistance());
        assertNotNull(dispatched.getTravelOverheadRatio());
        assertTrue(Double.isFinite(dispatched.getMeanPerturbationDistance().doubleValue()));
        assertTrue(Double.isFinite(dispatched.getTravelOverheadRatio().doubleValue()));

        List<LiveParticipantView> afterDispatchParticipants = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/participants", null, null).body,
                new TypeReference<List<LiveParticipantView>>() {}
        );
        assertEquals(savedTrueX0, afterDispatchParticipants.get(0).getX(), 1e-6);
        assertEquals(savedTrueY0, afterDispatchParticipants.get(0).getY(), 1e-6);

        // 5. POST /api/v1/privacy/tradeoff returns monotonic perturbation & valid XML SVG
        HttpResult tradeoffResp = request(server.port, "POST", "/api/v1/privacy/tradeoff",
                "{\"epsilons\":[0.1,0.5,2.0,5.0],\"algorithm\":\"HeteroCollab\","
                        + "\"preset\":\"HETERO_COLLAB\",\"seed\":42,\"seedsPerPoint\":2}", null);
        assertEquals(200, tradeoffResp.status);
        PrivacyTradeoffResponse tradeoff = objectMapper.readValue(tradeoffResp.body, PrivacyTradeoffResponse.class);
        assertEquals("HeteroCollab", tradeoff.getAlgorithm());
        assertEquals("HETERO_COLLAB", tradeoff.getPreset());
        assertEquals(4, tradeoff.getPoints().size());
        PrivacyTradeoffPoint ptSmall = tradeoff.getPoints().get(0);
        PrivacyTradeoffPoint ptLarge = tradeoff.getPoints().get(3);
        assertEquals(0.1, ptSmall.getEpsilon(), 1e-6);
        assertEquals(5.0, ptLarge.getEpsilon(), 1e-6);
        assertTrue(ptSmall.getMeanPerturbationDistance() > ptLarge.getMeanPerturbationDistance(),
                "Small epsilon tradeoff perturbation must exceed large epsilon perturbation");
        assertValidStandaloneSvg(tradeoff.getSvg());

        // 6. POST /api/v1/experiments/sweep with PRIVACY_EPSILON
        HttpResult sweepResp = request(server.port, "POST", "/api/v1/experiments/sweep",
                "{\"parameter\":\"PRIVACY_EPSILON\",\"values\":[0.2,1.0,4.0],"
                        + "\"algorithms\":[\"HeteroCollab\",\"T_Most\"],\"preset\":\"HETERO_COLLAB\","
                        + "\"seed\":42,\"seedsPerPoint\":1,\"metric\":\"meanPerturbationDistance\"}", null);
        assertEquals(200, sweepResp.status);
        ParameterSweepResponse sweep = objectMapper.readValue(sweepResp.body, ParameterSweepResponse.class);
        assertEquals(3, sweep.getReport().getPoints().size());
        assertValidStandaloneSvg(sweep.getSvg());
    }

    @Test
    void incentiveAuditStackelbergDispatchAgentIntentsAndOpenApiWorkEndToEnd(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("state"), tempDir.resolve("memo.json"));

        // 1. POST /api/v1/incentives/evaluate on SYNTHETIC_POOL
        HttpResult synthResp = request(server.port, "POST", "/api/v1/incentives/evaluate",
                "{\"budgetLimit\":60.0,\"useCurrentParticipants\":false,\"participantCount\":12,\"seed\":42}", null);
        assertEquals(200, synthResp.status);
        IncentiveEvaluateResponse synthEval = objectMapper.readValue(synthResp.body, IncentiveEvaluateResponse.class);
        assertEquals("SYNTHETIC_POOL", synthEval.getSource());
        assertEquals(12, synthEval.getBidderCount());
        assertEquals(3, synthEval.getMechanisms().size());
        assertValidStandaloneSvg(synthEval.getSvg());

        IncentiveMechanismSummary stackelberg = findMechanism(synthEval.getMechanisms(), "StackelbergIncentive");
        IncentiveMechanismSummary auction = findMechanism(synthEval.getMechanisms(), "PrivacyTruthfulAuction");
        IncentiveMechanismSummary firstPrice = findMechanism(synthEval.getMechanisms(), "FirstPriceBaseline");
        assertNotNull(stackelberg);
        assertNotNull(auction);
        assertNotNull(firstPrice);

        assertEquals(1.0, stackelberg.getIrSatisfactionRate(), 1e-6);
        assertTrue(stackelberg.isIncentiveCompatible());
        assertTrue(stackelberg.getMaxTruthfulnessRegret() <= 1e-6);
        assertTrue(stackelberg.isBudgetFeasible());
        assertTrue(stackelberg.getWinnerCount() >= 1);

        assertEquals(1.0, auction.getIrSatisfactionRate(), 1e-6);
        assertTrue(auction.isIncentiveCompatible());
        assertTrue(auction.getMaxTruthfulnessRegret() <= 1e-6);
        assertTrue(auction.isBudgetFeasible());
        assertTrue(auction.getWinnerCount() >= 1);

        assertFalse(firstPrice.isIncentiveCompatible(),
                "FirstPriceBaseline must be detected as non-truthful (incentiveCompatible == false)");
        assertTrue(firstPrice.getMaxTruthfulnessRegret() > 1e-6,
                "FirstPriceBaseline must exhibit positive unilateral bid-deviation regret");

        // 2. Load HETERO_COLLAB and evaluate on LIVE_PARTICIPANTS + dispatch with StackelbergIncentive
        assertEquals(200, request(server.port, "POST", "/api/v1/hybrid/preset",
                "{\"preset\":\"HETERO_COLLAB\",\"seed\":42,\"clearExisting\":true}", null).status);

        HttpResult liveIncResp = request(server.port, "POST", "/api/v1/incentives/evaluate",
                "{\"budgetLimit\":60.0,\"useCurrentParticipants\":true}", null);
        assertEquals(200, liveIncResp.status);
        IncentiveEvaluateResponse liveEval = objectMapper.readValue(liveIncResp.body, IncentiveEvaluateResponse.class);
        assertEquals("LIVE_PARTICIPANTS", liveEval.getSource());
        assertEquals(24, liveEval.getBidderCount());

        HttpResult stackDispatchResp = request(server.port, "POST", "/api/v1/tasks/dispatch",
                "{\"algorithm\":\"StackelbergIncentive\"}", null);
        assertEquals(200, stackDispatchResp.status);
        DispatchResponse stackDispatch = objectMapper.readValue(stackDispatchResp.body, DispatchResponse.class);
        assertEquals("StackelbergIncentive", stackDispatch.getAlgorithm());
        assertTrue(stackDispatch.getDispatchedTaskCount() >= 1);
        assertFalse(stackDispatch.getAuctionPayments().isEmpty());
        assertNotNull(stackDispatch.getIncentiveSummary());
        assertEquals("StackelbergIncentive", stackDispatch.getIncentiveSummary().getMechanismName());
        assertEquals(1.0, stackDispatch.getIncentiveSummary().getIrSatisfactionRate(), 1e-6);
        assertTrue(stackDispatch.getIncentiveSummary().isIncentiveCompatible());
        for (AssignmentEdge edge : stackDispatch.getEdges()) {
            assertNotNull(edge.getPayment());
        }

        // 3. Agent CN/EN intents for HeteroCollab & StackelbergIncentive (honest SPI extension, zero fake papers)
        HttpResult heteroChatResp = request(server.port, "POST", "/api/v1/agent/chat",
                "{\"prompt\":\"推荐人机物异构无人机调度算法\",\"resetMemo\":true}", null);
        assertEquals(200, heteroChatResp.status);
        AgentChatResponse heteroChat = objectMapper.readValue(heteroChatResp.body, AgentChatResponse.class);
        assertEquals("HeteroCollab", heteroChat.getRecommendedAlgorithm());
        assertFalse(heteroChat.getReply().contains("IEEE TMC"),
                "SPI extension HeteroCollab must not fabricate an NWPU @PaperReference");

        HttpResult stackChatResp = request(server.port, "POST", "/api/v1/agent/chat",
                "{\"prompt\":\"recommend Stackelberg posted-price game incentive\",\"resetMemo\":true}", null);
        assertEquals(200, stackChatResp.status);
        AgentChatResponse stackChat = objectMapper.readValue(stackChatResp.body, AgentChatResponse.class);
        assertEquals("StackelbergIncentive", stackChat.getRecommendedAlgorithm());
        assertFalse(stackChat.getReply().contains("IEEE TMC"),
                "SPI extension StackelbergIncentive must not fabricate an NWPU @PaperReference");

        // 4. OpenAPI 3.0.3 documents all 5 new server routes + ALGO's /api/v1/auction/stackelberg
        HttpResult openApiResp = request(server.port, "GET", "/api/v1/openapi.json", null, null);
        assertEquals(200, openApiResp.status);
        JsonNode openApi = objectMapper.readTree(openApiResp.body);
        JsonNode paths = openApi.path("paths");
        assertTrue(paths.has("/api/v1/privacy/config"));
        assertTrue(paths.has("/api/v1/privacy/tradeoff"));
        assertTrue(paths.has("/api/v1/incentives/evaluate"));
        assertTrue(paths.has("/api/v1/participants/{id}/recharge"));
        assertTrue(paths.has("/api/v1/auction/stackelberg"));
        JsonNode schemas = openApi.path("components").path("schemas");
        assertTrue(schemas.has("PrivacyConfigResponse"));
        assertTrue(schemas.has("PrivacyTradeoffResponse"));
        assertTrue(schemas.has("IncentiveEvaluateResponse"));
        assertTrue(schemas.has("RechargeParticipantRequest"));

        // 5. ALGO's stateless POST /api/v1/auction/stackelberg coexists with zero route collision
        HttpResult algoStackResp = request(server.port, "POST", "/api/v1/auction/stackelberg",
                "{\"mode\":\"STACKELBERG_POSTED_PRICE\",\"budgetLimit\":30.0,\"includeAudit\":true,"
                        + "\"bidders\":["
                        + "{\"bidderId\":\"b1\",\"trueCost\":6.0,\"qualityValue\":1.2},"
                        + "{\"bidderId\":\"b2\",\"trueCost\":10.0,\"qualityValue\":1.1},"
                        + "{\"bidderId\":\"b3\",\"trueCost\":14.0,\"qualityValue\":1.0}"
                        + "]}", null);
        assertEquals(200, algoStackResp.status);
        JsonNode algoStackJson = objectMapper.readTree(algoStackResp.body);
        assertEquals("STACKELBERG_POSTED_PRICE", algoStackJson.path("mode").asText());
        assertTrue(algoStackJson.path("irSatisfactionRate").asDouble() >= 0.999);
    }

    @Test
    void m5StatePersistenceRestartRecoveryAndLegacyStateCompatibility(@TempDir Path tempDir) throws Exception {
        Path storageDir = tempDir.resolve("m5-state");
        Path memoFile = tempDir.resolve("memo.json");
        RunningServer server1 = bootServer(storageDir, memoFile);

        // Register heterogeneous UAV with custom battery & capabilities
        assertEquals(201, request(server1.port, "POST", "/api/v1/participants",
                "{\"id\":\"uav-persist\",\"name\":\"SkyHawk\",\"kind\":\"HUMAN\",\"nodeType\":\"UAV\","
                        + "\"batteryLevel\":63.5,\"maxRange\":160.0,\"speed\":45.0,\"sensingRadius\":32.0,"
                        + "\"energyPerDistance\":0.75,\"payloadCapacity\":7.5,"
                        + "\"x\":30.0,\"y\":40.0,\"skills\":[\"camera\",\"thermal\"],\"reliability\":0.92,\"bidCost\":9.5}",
                null).status);

        // Create task with heterogeneous constraints
        HttpResult taskResp = request(server1.port, "POST", "/api/v1/tasks",
                "{\"title\":\"Thermal Patrol\",\"x\":35.0,\"y\":42.0,\"radius\":60.0,"
                        + "\"requiredSkills\":[\"thermal\"],\"allowedNodeTypes\":[\"UAV\",\"VEHICLE\"],"
                        + "\"minBatteryLevel\":30.0,\"minSpeed\":25.0,\"minSensingRadius\":18.0,"
                        + "\"minPayloadCapacity\":4.0,\"requiredRange\":50.0,\"minSubmissions\":1}",
                null);
        assertEquals(201, taskResp.status);
        LiveTaskView createdTask = objectMapper.readValue(taskResp.body, LiveTaskView.class);

        // Enable Geo-DP with custom epsilon & seed
        assertEquals(200, request(server1.port, "PUT", "/api/v1/privacy/config",
                "{\"enabled\":true,\"epsilon\":0.35,\"seed\":777}", null).status);
        assertEquals(200, request(server1.port, "PUT", "/api/v1/algorithms/active",
                "{\"algorithm\":\"HeteroCollab\"}", null).status);

        // Restart server on the same storageDir
        closeContext();
        Kernel.shutdown();
        RunningServer server2 = bootServer(storageDir, memoFile);

        PrivacyConfigResponse recoveredPrivacy = objectMapper.readValue(
                request(server2.port, "GET", "/api/v1/privacy/config", null, null).body,
                PrivacyConfigResponse.class
        );
        assertTrue(recoveredPrivacy.isEnabled());
        assertEquals(0.35, recoveredPrivacy.getEpsilon(), 1e-6);
        assertEquals(777L, recoveredPrivacy.getSeed());
        assertEquals(1, recoveredPrivacy.getOverlays().size());

        LiveParticipantView recoveredUav = objectMapper.readValue(
                request(server2.port, "GET", "/api/v1/participants/uav-persist", null, null).body,
                LiveParticipantView.class
        );
        assertEquals("UAV", recoveredUav.getNodeType());
        assertEquals(63.5, recoveredUav.getBatteryLevel(), 1e-4);
        assertEquals(160.0, recoveredUav.getMaxRange(), 1e-4);
        assertEquals(45.0, recoveredUav.getSpeed(), 1e-4);
        assertEquals(32.0, recoveredUav.getSensingRadius(), 1e-4);
        assertEquals(0.75, recoveredUav.getEnergyPerDistance(), 1e-4);
        assertEquals(7.5, recoveredUav.getPayloadCapacity(), 1e-4);
        assertNotNull(recoveredUav.getPerturbedX());

        LiveTaskView recoveredTask = objectMapper.readValue(
                request(server2.port, "GET", "/api/v1/tasks/" + createdTask.getId(), null, null).body,
                LiveTaskView.class
        );
        assertEquals(2, recoveredTask.getAllowedNodeTypes().size());
        assertTrue(recoveredTask.getAllowedNodeTypes().contains("UAV"));
        assertTrue(recoveredTask.getAllowedNodeTypes().contains("VEHICLE"));
        assertEquals(Double.valueOf(30.0), recoveredTask.getMinBatteryLevel());
        assertEquals(Double.valueOf(25.0), recoveredTask.getMinSpeed());
        assertEquals(Double.valueOf(18.0), recoveredTask.getMinSensingRadius());
        assertEquals(Double.valueOf(4.0), recoveredTask.getMinPayloadCapacity());
        assertEquals(Double.valueOf(50.0), recoveredTask.getRequiredRange());

        // Dispatch after restart still works with recovered HeterogeneousNodeConstraint & Geo-DP
        HttpResult postRestartDisp = request(server2.port, "POST", "/api/v1/tasks/dispatch", null, null);
        assertEquals(200, postRestartDisp.status);
        DispatchResponse postResp = objectMapper.readValue(postRestartDisp.body, DispatchResponse.class);
        assertEquals(1, postResp.getDispatchedTaskCount());
        assertEquals("uav-persist", postResp.getEdges().get(0).getParticipantId());

        // Verify legacy M3/M4 server-state.json (without M5 fields) loads cleanly without errors
        closeContext();
        Kernel.shutdown();
        Path legacyDir = tempDir.resolve("legacy-state");
        Files.createDirectories(legacyDir);
        String legacyJson = "{\n"
                + "  \"schemaVersion\": 1,\n"
                + "  \"activeAlgorithm\": \"RobustTA\",\n"
                + "  \"stepNumber\": 3,\n"
                + "  \"taskSequence\": 1,\n"
                + "  \"participantSequence\": 1,\n"
                + "  \"unknownFutureField\": \"ignored\",\n"
                + "  \"tasks\": [{\n"
                + "    \"id\": \"T-1\", \"title\": \"Legacy Task\", \"x\": 20.0, \"y\": 30.0, \"radius\": 50.0,\n"
                + "    \"taskType\": \"NUMERIC\", \"status\": \"READY\", \"requiredSkills\": [\"gps\"],\n"
                + "    \"rewardPool\": 100.0, \"minSubmissions\": 3\n"
                + "  }],\n"
                + "  \"participants\": [{\n"
                + "    \"id\": \"W-1\", \"name\": \"Legacy Worker\", \"x\": 22.0, \"y\": 31.0,\n"
                + "    \"status\": \"AVAILABLE\", \"kind\": \"HUMAN\", \"skills\": [\"gps\"],\n"
                + "    \"reliability\": 0.9, \"bidCost\": 10.0, \"credibility\": 65, \"trusted\": true\n"
                + "  }]\n"
                + "}\n";
        Files.write(legacyDir.resolve(RuntimeStateStore.STATE_FILE_NAME), legacyJson.getBytes(StandardCharsets.UTF_8));

        CrowdKernel kernel = Kernel.getKernel();
        kernel.initial();
        LiveCrowdServiceImpl legacyService = new LiveCrowdServiceImpl(
                kernel,
                AlgorithmCatalog.fromKernel(kernel),
                new QualityEvaluatorRegistry(),
                null,
                new SensorPipelineService(),
                new BenchmarkRunner(),
                new SseEventHubImpl(),
                new RuntimeStateStore(legacyDir),
                null
        );
        PrivacyConfigResponse legacyPrivacy = legacyService.getPrivacyConfig();
        assertFalse(legacyPrivacy.isEnabled());
        assertEquals(0.5, legacyPrivacy.getEpsilon(), 1e-6);
        assertEquals(42L, legacyPrivacy.getSeed());

        LiveParticipantView legacyWorker = legacyService.getParticipant("W-1");
        assertEquals("HUMAN", legacyWorker.getNodeType());
        assertEquals(100.0, legacyWorker.getBatteryLevel(), 1e-6);
        assertEquals(15.0, legacyWorker.getSpeed(), 1e-6);
        assertNull(legacyWorker.getPerturbedX());
    }

    private static IncentiveMechanismSummary findMechanism(List<IncentiveMechanismSummary> list, String name) {
        for (IncentiveMechanismSummary m : list) {
            if (name.equals(m.getMechanismName())) {
                return m;
            }
        }
        return null;
    }

    private static void assertValidStandaloneSvg(String svg) throws Exception {
        assertNotNull(svg);
        assertTrue(svg.contains("<svg"), "SVG must contain <svg root element");
        assertTrue(svg.contains("</svg>"), "SVG must close </svg>");
        assertFalse(svg.toLowerCase(Locale.ROOT).contains("<script"), "SVG must never contain <script>");
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document doc = factory.newDocumentBuilder().parse(new InputSource(new StringReader(svg)));
        assertEquals("svg", doc.getDocumentElement().getLocalName());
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
