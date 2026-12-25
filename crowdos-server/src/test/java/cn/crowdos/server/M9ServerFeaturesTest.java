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
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.model.AgentChatResponse;
import cn.crowdos.server.model.AgentStatusResponse;
import cn.crowdos.server.model.ArchiveCampaignResponse;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.UnassignedDiagnostic;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.server.service.H2RuntimeDatabase;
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
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end Milestone 9 server test suite verifying all 18 production field-ops,
 * verification decoupling, H2/disk archival, CrowdBot, QR SVG, and backward-compatibility requirements.
 */
class M9ServerFeaturesTest {

    private static final byte[] SAMPLE_PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
    );

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ConfigurableApplicationContext activeContext;
    private HttpServer mockSlmServer;

    @BeforeEach
    void beforeEach() {
        Kernel.shutdown();
    }

    @AfterEach
    void afterEach() {
        stopMockSlm();
        closeContext();
        Kernel.shutdown();
    }

    private RunningServer bootServer(Path storageDir, Path memoFile, String storageType, String... extraArgs) {
        SpringApplication app = new SpringApplication(CrowdOSServerApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        List<String> args = new ArrayList<>();
        args.add("--server.port=0");
        args.add("--server.address=127.0.0.1");
        args.add("--spring.jmx.enabled=false");
        args.add("--crowdos.storage-type=" + storageType);
        args.add("--crowdos.storage-dir=" + storageDir.toAbsolutePath().toString());
        args.add("--crowdos.server.memo-file=" + memoFile.toAbsolutePath().toString());
        if (extraArgs != null) {
            Collections.addAll(args, extraArgs);
        }
        ConfigurableApplicationContext ctx = app.run(args.toArray(new String[0]));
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

    private void stopMockSlm() {
        if (mockSlmServer != null) {
            mockSlmServer.stop(0);
            mockSlmServer = null;
        }
    }

    @Test
    void test01UnassignedDispatchDiagnosticsCoverAllConstraintReasons(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");

        // Case A: NO_WORKERS_ONLINE
        LiveTaskView tNoWorkers = createTask(server.port,
                "{\"title\":\"Need Online Worker\",\"x\":50.0,\"y\":50.0,\"radius\":20.0,\"requiredSkills\":[\"camera\"]}");
        DispatchResponse respA = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/dispatch", "{}").bodyAsString(),
                DispatchResponse.class
        );
        assertEquals(0, respA.getDispatchedTaskCount());
        assertEquals(1, respA.getUnassignedDiagnostics().size());
        UnassignedDiagnostic diagA = respA.getUnassignedDiagnostics().get(0);
        assertEquals(tNoWorkers.getId(), diagA.getTaskId());
        assertEquals("NO_WORKERS_ONLINE", diagA.getReasonCode());
        assertTrue(diagA.getSummary().contains("NO_WORKERS_ONLINE") || diagA.getSummary().contains("在线"));

        // Register human worker with only "gps" skill at (10, 10), reliability=0.75, bidCost=15.0
        registerWorker(server.port,
                "{\"id\":\"w-diag\",\"name\":\"DiagStudent\",\"kind\":\"HUMAN\",\"x\":10.0,\"y\":10.0,"
                        + "\"skills\":[\"gps\"],\"reliability\":0.75,\"bidCost\":15.0}");

        // Case B: MISSING_SKILLS (task at (10,10) requiring "lidar")
        LiveTaskView tSkills = createTask(server.port,
                "{\"title\":\"Lidar Scan\",\"x\":10.0,\"y\":10.0,\"radius\":30.0,\"requiredSkills\":[\"lidar\"]}");
        DispatchResponse respB = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/dispatch",
                        "{\"taskIds\":[\"" + tSkills.getId() + "\"]}").bodyAsString(),
                DispatchResponse.class
        );
        assertEquals(0, respB.getDispatchedTaskCount());
        assertEquals(1, respB.getUnassignedDiagnostics().size());
        assertEquals("MISSING_SKILLS", respB.getUnassignedDiagnostics().get(0).getReasonCode());
        assertEquals(1, respB.getUnassignedDiagnostics().get(0).getCandidateDetails().size());
        assertFalse(respB.getUnassignedDiagnostics().get(0).getCandidateDetails().get(0).isEligible());

        // Case C: OUT_OF_RANGE (task at (95,95) radius 5 requiring only "gps")
        LiveTaskView tRange = createTask(server.port,
                "{\"title\":\"Far Task\",\"x\":95.0,\"y\":95.0,\"radius\":5.0,\"requiredSkills\":[\"gps\"]}");
        DispatchResponse respC = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/dispatch",
                        "{\"taskIds\":[\"" + tRange.getId() + "\"]}").bodyAsString(),
                DispatchResponse.class
        );
        assertEquals(0, respC.getDispatchedTaskCount());
        assertEquals("OUT_OF_RANGE", respC.getUnassignedDiagnostics().get(0).getReasonCode());

        // Case D: EXCEEDS_BUDGET, LOW_RELIABILITY, NODE_TYPE_MISMATCH, DEPENDENCY_UNMET
        LiveTaskView tBudget = createTask(server.port,
                "{\"title\":\"Low Budget\",\"x\":10.0,\"y\":10.0,\"radius\":30.0,\"maxBudget\":5.0}");
        DispatchResponse respBudget = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/dispatch",
                        "{\"taskIds\":[\"" + tBudget.getId() + "\"]}").bodyAsString(),
                DispatchResponse.class
        );
        assertEquals("EXCEEDS_BUDGET", respBudget.getUnassignedDiagnostics().get(0).getReasonCode());

        LiveTaskView tRel = createTask(server.port,
                "{\"title\":\"High Reliability\",\"x\":10.0,\"y\":10.0,\"radius\":30.0,\"minReliability\":0.95}");
        DispatchResponse respRel = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/dispatch",
                        "{\"taskIds\":[\"" + tRel.getId() + "\"]}").bodyAsString(),
                DispatchResponse.class
        );
        assertEquals("LOW_RELIABILITY", respRel.getUnassignedDiagnostics().get(0).getReasonCode());

        LiveTaskView tNode = createTask(server.port,
                "{\"title\":\"UAV Only\",\"x\":10.0,\"y\":10.0,\"radius\":30.0,\"allowedNodeTypes\":[\"UAV\"]}");
        DispatchResponse respNode = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/dispatch",
                        "{\"taskIds\":[\"" + tNode.getId() + "\"]}").bodyAsString(),
                DispatchResponse.class
        );
        assertEquals("NODE_TYPE_MISMATCH", respNode.getUnassignedDiagnostics().get(0).getReasonCode());

        LiveTaskView tDep = createTask(server.port,
                "{\"title\":\"Dependent\",\"x\":10.0,\"y\":10.0,\"radius\":30.0,\"dependencyTaskIds\":[\"" + tSkills.getId() + "\"]}");
        DispatchResponse respDep = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/dispatch",
                        "{\"taskIds\":[\"" + tDep.getId() + "\"]}").bodyAsString(),
                DispatchResponse.class
        );
        assertEquals("DEPENDENCY_UNMET", respDep.getUnassignedDiagnostics().get(0).getReasonCode());
    }

    @Test
    void test02ManualAssignAssignsSpecificHumanWorkerAndPersists(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        registerWorker(server.port,
                "{\"id\":\"human-alice\",\"name\":\"Alice\",\"kind\":\"HUMAN\",\"x\":10.0,\"y\":10.0,\"skills\":[\"camera\"]}");
        LiveTaskView task = createTask(server.port,
                "{\"title\":\"South Gate Photo\",\"x\":80.0,\"y\":80.0,\"radius\":5.0,\"requiredSkills\":[\"thermal\"]}");

        // Force=false rejects ineligible worker with 400
        HttpResult nonForceResp = request(server.port, "POST",
                "/api/v1/tasks/" + task.getId() + "/assign-manual",
                "{\"participantIds\":[\"human-alice\"],\"force\":false}");
        assertEquals(400, nonForceResp.status);

        // Force=true (default) assigns human-alice regardless of constraints
        HttpResult forceResp = request(server.port, "POST",
                "/api/v1/tasks/" + task.getId() + "/assign-manual",
                "{\"participantIds\":[\"human-alice\"],\"force\":true,\"note\":\"Urgent admin override\"}");
        assertEquals(200, forceResp.status);
        LiveTaskView assigned = objectMapper.readValue(forceResp.bodyAsString(), LiveTaskView.class);
        assertEquals("IN_PROGRESS", assigned.getStatus());
        assertEquals(Collections.singletonList("human-alice"), assigned.getAssignedParticipantIds());
        assertEquals("ASSIGNED", assigned.getAssignmentResponses().get("human-alice"));

        SystemSnapshotResponse snap = getSnapshot(server.port);
        assertTrue(snap.getRecentEvents().stream().anyMatch(e -> "TASK_MANUALLY_ASSIGNED".equals(e.getType())));
    }

    @Test
    void test03OpenTaskHallListingAndHumanSelfClaim(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        registerWorker(server.port,
                "{\"id\":\"human-bob\",\"name\":\"Bob\",\"kind\":\"HUMAN\",\"x\":40.0,\"y\":40.0,\"skills\":[\"camera\",\"gps\"]}");

        LiveTaskView openTask = createTask(server.port,
                "{\"title\":\"Open Campus Tree\",\"x\":45.0,\"y\":45.0,\"radius\":30.0,\"openForClaim\":true,\"verificationMode\":\"MANUAL_REVIEW\"}");
        LiveTaskView closedHallTask = createTask(server.port,
                "{\"title\":\"Private Admin Task\",\"x\":45.0,\"y\":45.0,\"radius\":30.0,\"openForClaim\":false}");

        // Open hall lists only openForClaim=true tasks
        List<LiveTaskView> openList = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/tasks/open?participantId=human-bob", null).bodyAsString(),
                new TypeReference<List<LiveTaskView>>() {
                }
        );
        assertEquals(1, openList.size());
        assertEquals(openTask.getId(), openList.get(0).getId());

        // Claiming private task fails with 409 Conflict
        assertEquals(409, request(server.port, "POST", "/api/v1/tasks/" + closedHallTask.getId() + "/claim",
                "{\"participantId\":\"human-bob\"}").status);

        // Claiming open task succeeds -> IN_PROGRESS + ACCEPTED
        HttpResult claimResp = request(server.port, "POST", "/api/v1/tasks/" + openTask.getId() + "/claim",
                "{\"participantId\":\"human-bob\"}");
        assertEquals(200, claimResp.status);
        LiveTaskView claimed = objectMapper.readValue(claimResp.bodyAsString(), LiveTaskView.class);
        assertEquals("IN_PROGRESS", claimed.getStatus());
        assertTrue(claimed.getAssignedParticipantIds().contains("human-bob"));
        assertEquals("ACCEPTED", claimed.getAssignmentResponses().get("human-bob"));

        // After claiming, task is no longer in Bob's unclaimed open task hall
        List<LiveTaskView> openAfter = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/tasks/open?participantId=human-bob", null).bodyAsString(),
                new TypeReference<List<LiveTaskView>>() {
                }
        );
        assertTrue(openAfter.isEmpty());
    }

    @Test
    void test04WorkerAcceptAndDeclineReleasesTaskBackToReady(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        registerWorker(server.port,
                "{\"id\":\"human-c1\",\"name\":\"Carol\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0,\"skills\":[\"camera\"]}");
        LiveTaskView task = createTask(server.port,
                "{\"title\":\"Library Check\",\"x\":50.0,\"y\":50.0,\"radius\":30.0}");

        // Manual assign first
        assertEquals(200, request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/assign-manual",
                "{\"participantIds\":[\"human-c1\"]}").status);

        // Accept
        HttpResult acceptResp = request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/respond",
                "{\"participantId\":\"human-c1\",\"action\":\"ACCEPT\"}");
        assertEquals(200, acceptResp.status);
        LiveTaskView accepted = objectMapper.readValue(acceptResp.bodyAsString(), LiveTaskView.class);
        assertEquals("ACCEPTED", accepted.getAssignmentResponses().get("human-c1"));
        assertEquals("IN_PROGRESS", accepted.getStatus());

        // Decline releases sole assignee and returns task to READY
        HttpResult declineResp = request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/respond",
                "{\"participantId\":\"human-c1\",\"action\":\"DECLINE\",\"reason\":\"Too far away\"}");
        assertEquals(200, declineResp.status);
        LiveTaskView declined = objectMapper.readValue(declineResp.bodyAsString(), LiveTaskView.class);
        assertEquals("DECLINED", declined.getAssignmentResponses().get("human-c1"));
        assertTrue(declined.getAssignedParticipantIds().isEmpty());
        assertEquals("READY", declined.getStatus());

        SystemSnapshotResponse snap = getSnapshot(server.port);
        assertTrue(snap.getRecentEvents().stream().anyMatch(e -> "ASSIGNMENT_ACCEPTED".equals(e.getType())));
        assertTrue(snap.getRecentEvents().stream().anyMatch(e -> "ASSIGNMENT_DECLINED".equals(e.getType())));
    }

    @Test
    void test05NewHumanInitialCredibilityIs60AndSyncsWorkerProfile(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        LiveParticipantView w = registerWorker(server.port,
                "{\"id\":\"human-new\",\"name\":\"Freshman\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0,\"skills\":[\"camera\",\"gps\"]}");
        assertEquals(60, w.getCredibility());
        assertTrue(w.isTrusted());

        List<WorkerProfileResponse> profiles = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/worker-profiles", null).bodyAsString(),
                new TypeReference<List<WorkerProfileResponse>>() {
                }
        );
        assertEquals(1, profiles.size());
        assertEquals("human-new", profiles.get(0).getParticipantId());
        assertEquals(60.0, profiles.get(0).getCumulativeCredibility(), 1e-6);
    }

    @Test
    void test06ManualReviewStaysPendingWithoutSettlingAndComputesDistanceWarning(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        registerWorker(server.port,
                "{\"id\":\"human-m1\",\"name\":\"PhotoWorker\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0,\"skills\":[\"camera\"]}");
        LiveTaskView task = createTask(server.port,
                "{\"title\":\"South Gate Sign\",\"x\":50.0,\"y\":50.0,\"radius\":10.0,\"minSubmissions\":1,"
                        + "\"rewardPool\":50.0,\"verificationMode\":\"MANUAL_REVIEW\"}");
        assertEquals("MANUAL_REVIEW", task.getVerificationMode());
        assertFalse(task.isAutoSettleOnMinSubmissions());

        // Submit from far away (x=80, y=50 -> distance 30 > radius 10)
        HttpResult subResp = request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                "{\"participantId\":\"human-m1\",\"payload\":\"photo-from-dorm\",\"submittedX\":80.0,\"submittedY\":50.0,\"autoEvaluate\":true}");
        assertEquals(201, subResp.status);
        SubmissionAckResponse ack = objectMapper.readValue(subResp.bodyAsString(), SubmissionAckResponse.class);
        assertFalse(ack.isAutoEvaluated());
        assertNull(ack.getEvaluation());
        TaskSubmission sub = ack.getSubmission();
        assertNotNull(sub.getSubmissionId());
        assertEquals("PENDING_REVIEW", sub.getReviewStatus());
        assertEquals(30.0, sub.getDistanceToTask().doubleValue(), 1e-3);
        assertEquals(Boolean.TRUE, sub.getDistanceWarning());

        // Verify task was NOT completed or settled and zero reward was paid
        LiveTaskView afterSub = getTask(server.port, task.getId());
        assertFalse("COMPLETED".equals(afterSub.getStatus()));
        assertFalse(afterSub.isSettled());
        assertEquals(1, afterSub.getPendingReviewCount());
        assertTrue(afterSub.getRewardAllocations().isEmpty());
        assertEquals(0.0, getParticipant(server.port, "human-m1").getTotalRewards(), 1e-6);
    }

    @Test
    void test07ReviewRejectDeductsCredibilityStoresReasonAndAllowsResubmission(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        registerWorker(server.port,
                "{\"id\":\"human-rej\",\"name\":\"RetryWorker\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0}");
        LiveTaskView task = createTask(server.port,
                "{\"title\":\"Campus Sculpture\",\"x\":50.0,\"y\":50.0,\"radius\":15.0,\"minSubmissions\":1,\"verificationMode\":\"MANUAL_REVIEW\"}");

        SubmissionAckResponse firstAck = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                        "{\"participantId\":\"human-rej\",\"payload\":\"blurry-lab-photo\",\"submittedX\":90.0,\"submittedY\":90.0}").bodyAsString(),
                SubmissionAckResponse.class
        );
        String firstSubId = firstAck.getSubmission().getSubmissionId();

        // Reject with default credibilityDelta (-5.0)
        HttpResult revResp = request(server.port, "POST",
                "/api/v1/tasks/" + task.getId() + "/submissions/" + firstSubId + "/review",
                "{\"decision\":\"REJECT\",\"reason\":\"室内拍照非目标点，请重新实地拍摄\",\"reviewer\":\"prof-zhang\"}");
        assertEquals(200, revResp.status);
        SubmissionReviewRecord rec = objectMapper.readValue(revResp.bodyAsString(), SubmissionReviewRecord.class);
        assertEquals("REJECT", rec.getDecision());
        assertEquals(-5.0, rec.getCredibilityDelta(), 1e-6);
        assertTrue(rec.isDistanceWarning());
        assertEquals("室内拍照非目标点，请重新实地拍摄", rec.getReason());

        // Credibility dropped from 60 to 55; task stays IN_PROGRESS; worker can resubmit cleanly
        LiveParticipantView afterRej = getParticipant(server.port, "human-rej");
        assertEquals(55, afterRej.getCredibility());
        assertFalse(afterRej.isTrusted());

        LiveTaskView taskAfterRej = getTask(server.port, task.getId());
        assertEquals("IN_PROGRESS", taskAfterRej.getStatus());
        assertEquals(1, taskAfterRej.getRejectedSubmissionCount());

        // Resubmit at real site (52, 51 -> within radius 15 -> distanceWarning=false)
        HttpResult secondSub = request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                "{\"participantId\":\"human-rej\",\"payload\":\"real-site-photo\",\"submittedX\":52.0,\"submittedY\":51.0}");
        assertEquals(201, secondSub.status);
        SubmissionAckResponse secondAck = objectMapper.readValue(secondSub.bodyAsString(), SubmissionAckResponse.class);
        assertEquals(Boolean.FALSE, secondAck.getSubmission().getDistanceWarning());
        assertEquals("PENDING_REVIEW", secondAck.getSubmission().getReviewStatus());
    }

    @Test
    void test08ReviewApproveAndExplicitSettleDistributesRewardsAndUpdatesProfile(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        registerWorker(server.port,
                "{\"id\":\"human-app1\",\"name\":\"ApprovedWorker\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0}");
        registerWorker(server.port,
                "{\"id\":\"human-bad1\",\"name\":\"RejectedWorker\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0}");
        LiveTaskView task = createTask(server.port,
                "{\"title\":\"Gym Entrance Photo\",\"x\":50.0,\"y\":50.0,\"radius\":20.0,\"rewardPool\":100.0,"
                        + "\"minSubmissions\":1,\"verificationMode\":\"MANUAL_REVIEW\"}");

        String subGoodId = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                        "{\"participantId\":\"human-app1\",\"payload\":\"clear-photo\",\"submittedX\":51.0,\"submittedY\":50.0}").bodyAsString(),
                SubmissionAckResponse.class
        ).getSubmission().getSubmissionId();
        String subBadId = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                        "{\"participantId\":\"human-bad1\",\"payload\":\"wrong-photo\",\"submittedX\":51.0,\"submittedY\":50.0}").bodyAsString(),
                SubmissionAckResponse.class
        ).getSubmission().getSubmissionId();

        // Approve good (+3 cred), reject bad (-5 cred) -> task STILL NOT settled!
        assertEquals(200, request(server.port, "POST",
                "/api/v1/tasks/" + task.getId() + "/submissions/" + subGoodId + "/review",
                "{\"decision\":\"APPROVE\",\"reason\":\"清晰达标\",\"credibilityDelta\":3.0}").status);
        assertEquals(200, request(server.port, "POST",
                "/api/v1/tasks/" + task.getId() + "/submissions/" + subBadId + "/review",
                "{\"decision\":\"REJECT\",\"reason\":\"模糊\"}").status);

        LiveTaskView beforeSettle = getTask(server.port, task.getId());
        assertFalse(beforeSettle.isSettled());
        assertEquals(1, beforeSettle.getApprovedSubmissionCount());
        assertEquals(1, beforeSettle.getRejectedSubmissionCount());
        assertEquals(0.0, getParticipant(server.port, "human-app1").getTotalRewards(), 1e-6);

        // Explicit settle distributes full 100.0 reward ONLY to approved contributor
        HttpResult settleResp = request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/settle",
                "{\"distributeRewards\":true,\"note\":\"Verified by ops admin\"}");
        assertEquals(200, settleResp.status);
        LiveTaskView settled = objectMapper.readValue(settleResp.bodyAsString(), LiveTaskView.class);
        assertTrue(settled.isSettled());
        assertNotNull(settled.getSettledAt());
        assertEquals("COMPLETED", settled.getStatus());
        assertEquals(100.0, settled.getRewardAllocations().get("human-app1").doubleValue(), 1e-4);
        assertFalse(settled.getRewardAllocations().containsKey("human-bad1"));

        // Verify worker profile persisted approved/rejected counts, credibility, and cumulative reward
        List<WorkerProfileResponse> profiles = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/worker-profiles", null).bodyAsString(),
                new TypeReference<List<WorkerProfileResponse>>() {
                }
        );
        WorkerProfileResponse appProf = profiles.stream()
                .filter(p -> "human-app1".equals(p.getParticipantId())).findFirst().orElse(null);
        assertNotNull(appProf);
        assertEquals(63.0, appProf.getCumulativeCredibility(), 1e-6);
        assertEquals(100.0, appProf.getCumulativeReward(), 1e-4);
        assertEquals(1, appProf.getTotalApprovedSubmissions());
        assertEquals(1, appProf.getTotalCompletedTasks());
    }

    @Test
    void test09TroConsensusPreviewOnlyDoesNotCloseOrPayUntilExplicitSettle(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        registerWorker(server.port, "{\"id\":\"tro-w1\",\"name\":\"T1\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0}");
        registerWorker(server.port, "{\"id\":\"tro-w2\",\"name\":\"T2\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0}");
        registerWorker(server.port, "{\"id\":\"tro-bad\",\"name\":\"TBad\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0}");

        LiveTaskView task = createTask(server.port,
                "{\"title\":\"Decoupled TRO Noise\",\"x\":50.0,\"y\":50.0,\"radius\":50.0,\"rewardPool\":90.0,"
                        + "\"minSubmissions\":3,\"verificationMode\":\"TRO_CONSENSUS\",\"autoSettleOnMinSubmissions\":false}");
        assertFalse(task.isAutoSettleOnMinSubmissions());

        // Submit 3 numeric readings (does NOT auto-settle because autoSettleOnMinSubmissions=false)
        assertEquals(201, request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                "{\"participantId\":\"tro-w1\",\"numericValue\":55.0}").status);
        assertEquals(201, request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                "{\"participantId\":\"tro-w2\",\"numericValue\":55.4}").status);
        SubmissionAckResponse thirdAck = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                        "{\"participantId\":\"tro-bad\",\"numericValue\":140.0}").bodyAsString(),
                SubmissionAckResponse.class
        );
        assertFalse(thirdAck.isAutoEvaluated());

        // Run TRO previewOnly=true -> returns truth estimate, saves lastTruthPreview, NEVER closes/pays/mutates!
        HttpResult previewHttp = request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/evaluate",
                "{\"method\":\"truth-discovery\",\"previewOnly\":true}");
        assertEquals(200, previewHttp.status);
        EvaluateTaskResponse preview = objectMapper.readValue(previewHttp.bodyAsString(), EvaluateTaskResponse.class);
        assertTrue(preview.isPreviewOnly());
        assertFalse(preview.isLeaderboardUpdated());
        assertNotNull(preview.getQualityReport().getAggregatedNumericTruth());
        assertEquals(55.2, preview.getQualityReport().getAggregatedNumericTruth().doubleValue(), 1.5);
        assertTrue(preview.getQualityReport().isAnomaly("tro-bad"));

        // Task MUST still be open (not COMPLETED, not settled), workers untouched!
        LiveTaskView taskAfterPreview = getTask(server.port, task.getId());
        assertFalse("COMPLETED".equals(taskAfterPreview.getStatus()));
        assertFalse(taskAfterPreview.isSettled());
        assertNotNull(taskAfterPreview.getLastTruthPreview());
        assertEquals(60, getParticipant(server.port, "tro-w1").getCredibility());
        assertEquals(60, getParticipant(server.port, "tro-bad").getCredibility());
        assertEquals(0.0, getParticipant(server.port, "tro-w1").getTotalRewards(), 1e-6);

        // Now explicit settle uses preview TRO weights to pay honest workers and close task
        LiveTaskView settled = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/settle",
                        "{\"distributeRewards\":true}").bodyAsString(),
                LiveTaskView.class
        );
        assertEquals("COMPLETED", settled.getStatus());
        assertTrue(settled.isSettled());
        assertTrue(settled.getRewardAllocations().containsKey("tro-w1"));
        assertTrue(settled.getRewardAllocations().containsKey("tro-w2"));
        assertFalse(settled.getRewardAllocations().containsKey("tro-bad"));
        assertTrue(getParticipant(server.port, "tro-w1").getTotalRewards() > 0.0);
    }

    @Test
    void test10ManualCloseMarksClosedWithoutRewardPayout(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        registerWorker(server.port, "{\"id\":\"human-cl\",\"name\":\"CloseWorker\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0}");
        LiveTaskView task = createTask(server.port,
                "{\"title\":\"Cancelled Survey\",\"x\":50.0,\"y\":50.0,\"radius\":30.0,\"rewardPool\":80.0,\"verificationMode\":\"MANUAL_REVIEW\"}");

        HttpResult closeResp = request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/close",
                "{\"reason\":\"Weather cancelled\"}");
        assertEquals(200, closeResp.status);
        LiveTaskView closed = objectMapper.readValue(closeResp.bodyAsString(), LiveTaskView.class);
        assertEquals("CLOSED", closed.getStatus());
        assertFalse(closed.isSettled());
        assertTrue(closed.getRewardAllocations().isEmpty());

        // Closed task cannot be claimed, settled, or submitted to
        assertEquals(409, request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/claim",
                "{\"participantId\":\"human-cl\"}").status);
        assertEquals(409, request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/settle", "{}").status);
        assertEquals(409, request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                "{\"participantId\":\"human-cl\",\"payload\":\"late\"}").status);
    }

    @Test
    void test11CampaignArchiveAndNewPreservesSnapshotAndRetainsHumanProfiles(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        registerWorker(server.port,
                "{\"id\":\"human-keep\",\"name\":\"PersistentAlice\",\"kind\":\"HUMAN\",\"x\":30.0,\"y\":40.0,\"skills\":[\"camera\",\"gps\"]}");
        registerWorker(server.port,
                "{\"id\":\"virt-drop\",\"name\":\"TempBot\",\"kind\":\"VIRTUAL\",\"x\":30.0,\"y\":40.0,\"skills\":[\"camera\"]}");

        LiveTaskView task = createTask(server.port,
                "{\"title\":\"Campaign 1 Capture\",\"x\":30.0,\"y\":40.0,\"radius\":30.0,\"rewardPool\":75.0,"
                        + "\"minSubmissions\":1,\"verificationMode\":\"MANUAL_REVIEW\"}");
        String subId = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                        "{\"participantId\":\"human-keep\",\"payload\":\"c1-ok\"}").bodyAsString(),
                SubmissionAckResponse.class
        ).getSubmission().getSubmissionId();
        assertEquals(200, request(server.port, "POST",
                "/api/v1/tasks/" + task.getId() + "/submissions/" + subId + "/review",
                "{\"decision\":\"APPROVE\",\"credibilityDelta\":8.0}").status);
        assertEquals(200, request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/settle",
                "{\"distributeRewards\":true}").status);

        // Archive current campaign & start fresh with keepHumanWorkers=true
        HttpResult archHttp = request(server.port, "POST", "/api/v1/campaigns/archive-and-new",
                "{\"name\":\"长安校区春季第一轮实采\",\"description\":\"Spring Field Round 1\",\"keepHumanWorkers\":true}");
        assertEquals(200, archHttp.status);
        ArchiveCampaignResponse archResp = objectMapper.readValue(archHttp.bodyAsString(), ArchiveCampaignResponse.class);
        assertEquals("ARCHIVED", archResp.getArchivedCampaign().getStatus());
        assertEquals("长安校区春季第一轮实采", archResp.getArchivedCampaign().getName());
        assertEquals(1, archResp.getArchivedCampaign().getTaskCount());
        assertEquals(1, archResp.getArchivedCampaign().getCompletedTaskCount());
        assertEquals(75.0, archResp.getArchivedCampaign().getTotalRewardPaid(), 1e-4);

        assertEquals("ACTIVE", archResp.getActiveCampaign().getStatus());
        assertEquals(0, archResp.getSnapshot().getTasks().size());
        // Virtual worker cleared; human worker retained with cumulative credibility=68 and reward=75.0!
        assertEquals(1, archResp.getSnapshot().getParticipants().size());
        LiveParticipantView kept = archResp.getSnapshot().getParticipants().get(0);
        assertEquals("human-keep", kept.getId());
        assertEquals(68, kept.getCredibility());
        assertEquals(75.0, kept.getTotalRewards(), 1e-4);

        // Retrieve full archived campaign detail (tasks, submissions, reviews intact)
        CampaignDetail detail = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/campaigns/" + archResp.getArchivedCampaign().getCampaignId(), null).bodyAsString(),
                CampaignDetail.class
        );
        assertNotNull(detail.getSnapshot());
        assertEquals(1, detail.getSnapshot().getTasks().size());
        assertEquals(1, detail.getReviews().size());
        assertEquals("APPROVE", detail.getReviews().get(0).getDecision());

        // List campaigns shows both ACTIVE and ARCHIVED
        List<CampaignSummary> allCampaigns = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/campaigns", null).bodyAsString(),
                new TypeReference<List<CampaignSummary>>() {
                }
        );
        assertEquals(2, allCampaigns.size());
    }

    @Test
    void test12H2PersistenceAndDiskMediaSurviveFullServerRestartAndArchive(@TempDir Path tempDir) throws Exception {
        Path h2Dir = tempDir.resolve("h2-m9-restart");
        Path memoFile = tempDir.resolve("memo.json");
        RunningServer server1 = bootServer(h2Dir, memoFile, "H2");

        registerWorker(server1.port,
                "{\"id\":\"h2-human\",\"name\":\"CampusPhotographer\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0,\"skills\":[\"camera\"]}");
        LiveTaskView task = createTask(server1.port,
                "{\"title\":\"South Gate Photo\",\"x\":50.0,\"y\":50.0,\"radius\":25.0,\"rewardPool\":60.0,\"verificationMode\":\"MANUAL_REVIEW\"}");

        String pngBase64 = Base64.getEncoder().encodeToString(SAMPLE_PNG_BYTES);
        MediaItemView uploaded = objectMapper.readValue(
                request(server1.port, "POST", "/api/v1/media/upload",
                        "{\"participantId\":\"h2-human\",\"fileName\":\"gate.png\",\"contentType\":\"image/png\",\"dataBase64\":\"" + pngBase64 + "\"}").bodyAsString(),
                MediaItemView.class
        );
        // Verify physical file exists under ${storageDir}/media/
        Path diskPhoto = h2Dir.resolve(H2RuntimeDatabase.MEDIA_DIR_NAME).resolve(uploaded.getId() + ".png");
        assertTrue(Files.exists(diskPhoto), "Expected disk media file at " + diskPhoto);

        String subId = objectMapper.readValue(
                request(server1.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                        "{\"participantId\":\"h2-human\",\"mediaId\":\"" + uploaded.getId() + "\",\"submittedX\":50.0,\"submittedY\":50.0}").bodyAsString(),
                SubmissionAckResponse.class
        ).getSubmission().getSubmissionId();
        assertEquals(200, request(server1.port, "POST",
                "/api/v1/tasks/" + task.getId() + "/submissions/" + subId + "/review",
                "{\"decision\":\"APPROVE\",\"credibilityDelta\":5.0}").status);
        assertEquals(200, request(server1.port, "POST", "/api/v1/tasks/" + task.getId() + "/settle",
                "{\"distributeRewards\":true}").status);

        // Archive campaign 1
        ArchiveCampaignResponse archived = objectMapper.readValue(
                request(server1.port, "POST", "/api/v1/campaigns/archive-and-new",
                        "{\"name\":\"Archived With Photo\",\"keepHumanWorkers\":true}").bodyAsString(),
                ArchiveCampaignResponse.class
        );
        String archivedId = archived.getArchivedCampaign().getCampaignId();

        // Create a fresh active task in campaign 2 before shutdown
        LiveTaskView c2Task = createTask(server1.port,
                "{\"title\":\"Campaign 2 Active Task\",\"x\":20.0,\"y\":20.0,\"radius\":30.0,\"verificationMode\":\"MANUAL_REVIEW\"}");

        // Full stop & restart
        closeContext();
        Kernel.shutdown();
        RunningServer server2 = bootServer(h2Dir, memoFile, "H2");

        // Verify campaign 2 active task & retained human worker recovered
        LiveTaskView recC2Task = getTask(server2.port, c2Task.getId());
        assertEquals("Campaign 2 Active Task", recC2Task.getTitle());
        assertEquals("MANUAL_REVIEW", recC2Task.getVerificationMode());

        LiveParticipantView recHuman = getParticipant(server2.port, "h2-human");
        assertEquals(65, recHuman.getCredibility());
        assertEquals(60.0, recHuman.getTotalRewards(), 1e-4);

        // Verify archived campaign 1 & its disk photo survived restart!
        CampaignDetail recArchived = objectMapper.readValue(
                request(server2.port, "GET", "/api/v1/campaigns/" + archivedId, null).bodyAsString(),
                CampaignDetail.class
        );
        assertEquals("Archived With Photo", recArchived.getName());
        assertEquals(1, recArchived.getMediaItems().size());
        assertEquals(uploaded.getId(), recArchived.getMediaItems().get(0).getId());
        assertEquals(1, recArchived.getReviews().size());

        HttpResult mediaBytes = request(server2.port, "GET", "/api/v1/media/" + uploaded.getId(), null);
        assertEquals(200, mediaBytes.status);
        assertArrayEquals(SAMPLE_PNG_BYTES, mediaBytes.bodyBytes);
    }

    @Test
    void test13ExperimentHistoryRecordsAndFiltersResearchRuns(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");

        assertEquals(200, request(server.port, "POST", "/api/v1/benchmark/run",
                "{\"algorithms\":[\"RobustTA\",\"T_Most\"],\"preset\":\"CAMPUS_MCS\",\"seed\":42,\"seedCount\":1}").status);
        assertEquals(200, request(server.port, "POST", "/api/v1/incentives/evaluate",
                "{\"budgetLimit\":60.0,\"useCurrentParticipants\":false,\"participantCount\":8,\"seed\":42}").status);
        assertEquals(200, request(server.port, "POST", "/api/v1/privacy/tradeoff",
                "{\"epsilons\":[0.5,2.0],\"algorithm\":\"HeteroCollab\",\"preset\":\"HETERO_COLLAB\",\"seed\":42,\"seedsPerPoint\":1}").status);

        List<ExperimentRunRecord> allRuns = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/experiments/history", null).bodyAsString(),
                new TypeReference<List<ExperimentRunRecord>>() {
                }
        );
        assertTrue(allRuns.size() >= 3, "Expected >= 3 recorded experiment runs, got: " + allRuns.size());

        List<ExperimentRunRecord> benchOnly = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/experiments/history?kind=BENCHMARK&limit=10", null).bodyAsString(),
                new TypeReference<List<ExperimentRunRecord>>() {
                }
        );
        assertEquals(1, benchOnly.size());
        assertEquals("BENCHMARK", benchOnly.get(0).getKind());
        assertNotNull(benchOnly.get(0).getCampaignId());
        assertFalse(benchOnly.get(0).getSummary().isEmpty());
    }

    @Test
    void test14CrowdBotStatusContextualChatDiagnosisResetAndSlmProxyBridge(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2-offline"), tempDir.resolve("memo1.json"), "H2");

        // 1. Offline status check
        AgentStatusResponse status = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/agent/status", null).bodyAsString(),
                AgentStatusResponse.class
        );
        assertFalse(status.isServerLlmConfigured());
        assertEquals("OFFLINE_BUILTIN", status.getDefaultMode());
        assertEquals(12, status.getTotalTools());

        // 2. Create task with zero workers and ask CrowdBot "为什么派不出单" in FIELD_OPS workspace
        LiveTaskView t = createTask(server.port,
                "{\"title\":\"South Gate Photo\",\"x\":50.0,\"y\":50.0,\"radius\":20.0,\"requiredSkills\":[\"camera\"]}");
        AgentChatResponse diagChat = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/agent/chat",
                        "{\"message\":\"为什么派不出单\",\"workspaceMode\":\"FIELD_OPS\",\"activeRoute\":\"/ops\",\"selectedTaskId\":\""
                                + t.getId() + "\"}").bodyAsString(),
                AgentChatResponse.class
        );
        assertEquals("diagnose_dispatch", diagChat.getToolUsed());
        assertTrue(diagChat.getReply().contains("NO_WORKERS_ONLINE"));
        assertTrue(diagChat.getReply().contains(t.getId()));

        // 3. Ask beginner guide & verification mode comparison
        AgentChatResponse guideChat = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/agent/chat",
                        "{\"prompt\":\"怎么给真人发任务\",\"workspaceMode\":\"FIELD_OPS\"}").bodyAsString(),
                AgentChatResponse.class
        );
        assertEquals("crowdbot_guide", guideChat.getToolUsed());
        assertTrue(guideChat.getReply().contains("/worker"));

        AgentChatResponse modeChat = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/agent/chat",
                        "{\"prompt\":\"人工审核和真值发现区别是什么\"}").bodyAsString(),
                AgentChatResponse.class
        );
        assertEquals("crowdbot_guide", modeChat.getToolUsed());
        assertTrue(modeChat.getReply().contains("MANUAL_REVIEW"));
        assertTrue(modeChat.getReply().contains("TRO_CONSENSUS"));

        // 4. Reset session
        AgentStatusResponse afterReset = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/agent/reset", "{\"sessionId\":\"s1\"}").bodyAsString(),
                AgentStatusResponse.class
        );
        assertEquals(0, afterReset.getMemoEntryCount());

        // 5. Server-default crowdos.agent.base-url zero-config bridge (simulating crowdos-slm proxy with empty apiKey)
        closeContext();
        Kernel.shutdown();

        final AtomicReference<String> capturedSystemPrompt = new AtomicReference<>();
        mockSlmServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockSlmServer.createContext("/v1/chat/completions", new HttpHandler() {
            @Override
            public void handle(HttpExchange exchange) throws IOException {
                JsonNode reqBody = objectMapper.readTree(readBytes(exchange.getRequestBody()));
                capturedSystemPrompt.set(reqBody.path("messages").get(0).path("content").asText(""));
                String respJson = "{\"id\":\"slm-1\",\"choices\":[{\"index\":0,\"message\":{\"role\":\"assistant\","
                        + "\"content\":\"CrowdBot via local crowdos-slm RAG proxy ready!\"},\"finish_reason\":\"stop\"}]}";
                byte[] bytes = respJson.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
                exchange.sendResponseHeaders(200, bytes.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(bytes);
                }
            }
        });
        mockSlmServer.start();
        int slmPort = mockSlmServer.getAddress().getPort();

        RunningServer slmBacked = bootServer(
                tempDir.resolve("h2-slm"),
                tempDir.resolve("memo2.json"),
                "H2",
                "--crowdos.agent.base-url=http://127.0.0.1:" + slmPort + "/v1",
                "--crowdos.agent.model=crowdos-qwen2.5-7b-lora",
                "--crowdos.agent.api-key="
        );
        AgentStatusResponse slmStatus = objectMapper.readValue(
                request(slmBacked.port, "GET", "/api/v1/agent/status", null).bodyAsString(),
                AgentStatusResponse.class
        );
        assertTrue(slmStatus.isServerLlmConfigured());
        assertTrue(slmStatus.isRagProxyConfigured());
        assertEquals("EXTERNAL_LLM", slmStatus.getDefaultMode());
        assertEquals("crowdos-qwen2.5-7b-lora", slmStatus.getConfiguredModel());

        AgentChatResponse slmReply = objectMapper.readValue(
                request(slmBacked.port, "POST", "/api/v1/agent/chat",
                        "{\"prompt\":\"你好 CrowdBot\",\"workspaceMode\":\"FIELD_OPS\",\"activeRoute\":\"/ops\"}").bodyAsString(),
                AgentChatResponse.class
        );
        assertTrue(slmReply.isUsedLlm());
        assertTrue(slmReply.getReply().contains("crowdos-slm"));
        assertNotNull(capturedSystemPrompt.get());
        assertTrue(capturedSystemPrompt.get().contains("workspaceMode=FIELD_OPS"));
    }

    @Test
    void test15OfflineQrSvgEndpointReturnsValidSvgXml(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        String encoded = URLEncoder.encode("http://192.168.1.42:8080/worker?passcode=NWPU2026", "UTF-8");
        HttpResult qrResp = request(server.port, "GET", "/api/v1/system/qr.svg?text=" + encoded + "&size=240", null);
        assertEquals(200, qrResp.status);
        assertNotNull(qrResp.contentType);
        assertTrue(qrResp.contentType.toLowerCase().contains("image/svg+xml"));
        String svg = qrResp.bodyAsString();
        assertTrue(svg.startsWith("<svg "));
        assertTrue(svg.contains("http://www.w3.org/2000/svg"));
        assertTrue(svg.contains("<path d=\"M"));
        assertTrue(svg.endsWith("</svg>"));

        // Blank text returns 400
        assertEquals(400, request(server.port, "GET", "/api/v1/system/qr.svg?text=%20%20", null).status);
    }

    @Test
    void test16LegacyBackwardCompatAutoSettlesWhenM9FieldsOmitted(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        registerWorker(server.port, "{\"id\":\"leg-1\",\"name\":\"L1\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0}");
        registerWorker(server.port, "{\"id\":\"leg-2\",\"name\":\"L2\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0}");
        registerWorker(server.port, "{\"id\":\"leg-3\",\"name\":\"L3\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0}");

        // Omit verificationMode & autoSettleOnMinSubmissions -> defaults to TRO_CONSENSUS + autoSettle=true
        LiveTaskView legacyTask = createTask(server.port,
                "{\"title\":\"Legacy Numeric\",\"x\":50.0,\"y\":50.0,\"radius\":40.0,\"minSubmissions\":3,\"rewardPool\":90.0}");
        assertEquals("TRO_CONSENSUS", legacyTask.getVerificationMode());
        assertTrue(legacyTask.isAutoSettleOnMinSubmissions());

        assertEquals(201, request(server.port, "POST", "/api/v1/tasks/" + legacyTask.getId() + "/submissions",
                "{\"participantId\":\"leg-1\",\"numericValue\":20.0}").status);
        assertEquals(201, request(server.port, "POST", "/api/v1/tasks/" + legacyTask.getId() + "/submissions",
                "{\"participantId\":\"leg-2\",\"numericValue\":20.2}").status);
        SubmissionAckResponse third = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/" + legacyTask.getId() + "/submissions",
                        "{\"participantId\":\"leg-3\",\"numericValue\":20.1}").bodyAsString(),
                SubmissionAckResponse.class
        );
        assertTrue(third.isAutoEvaluated());
        assertNotNull(third.getEvaluation());
        assertFalse(third.getEvaluation().isPreviewOnly());

        LiveTaskView done = getTask(server.port, legacyTask.getId());
        assertEquals("COMPLETED", done.getStatus());
        assertTrue(done.isSettled());
        assertTrue(getParticipant(server.port, "leg-1").getTotalRewards() > 0.0);
    }

    @Test
    void test17AutoRuleModeAutoAcceptsAndSettlesAtMinSubmissions(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        registerWorker(server.port, "{\"id\":\"ar-1\",\"name\":\"AutoW1\",\"kind\":\"HUMAN\",\"x\":50.0,\"y\":50.0}");
        LiveTaskView task = createTask(server.port,
                "{\"title\":\"Auto Rule Telemetry\",\"x\":50.0,\"y\":50.0,\"radius\":30.0,\"minSubmissions\":1,"
                        + "\"rewardPool\":40.0,\"verificationMode\":\"AUTO_RULE\",\"autoSettleOnMinSubmissions\":true}");
        assertEquals("AUTO_RULE", task.getVerificationMode());

        SubmissionAckResponse ack = objectMapper.readValue(
                request(server.port, "POST", "/api/v1/tasks/" + task.getId() + "/submissions",
                        "{\"participantId\":\"ar-1\",\"payload\":\"telemetry-ok\",\"submittedX\":52.0,\"submittedY\":50.0}").bodyAsString(),
                SubmissionAckResponse.class
        );
        assertEquals("AUTO_ACCEPTED", ack.getSubmission().getReviewStatus());
        LiveTaskView after = getTask(server.port, task.getId());
        assertEquals("COMPLETED", after.getStatus());
        assertTrue(after.isSettled());
        assertEquals(40.0, getParticipant(server.port, "ar-1").getTotalRewards(), 1e-4);
    }

    @Test
    void test18OpenApiDocumentsAllMilestone9EndpointsAndSchemas(@TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(tempDir.resolve("h2"), tempDir.resolve("memo.json"), "H2");
        HttpResult openApiResp = request(server.port, "GET", "/api/v1/openapi.json", null);
        assertEquals(200, openApiResp.status);
        JsonNode root = objectMapper.readTree(openApiResp.bodyAsString());
        assertEquals("1.8.0", root.path("info").path("version").asText());

        JsonNode paths = root.path("paths");
        for (String path : Arrays.asList(
                "/api/v1/system/qr.svg",
                "/api/v1/tasks/open",
                "/api/v1/tasks/{taskId}/assign-manual",
                "/api/v1/tasks/{taskId}/claim",
                "/api/v1/tasks/{taskId}/respond",
                "/api/v1/tasks/{taskId}/submissions/{submissionId}/review",
                "/api/v1/tasks/{taskId}/settle",
                "/api/v1/tasks/{taskId}/close",
                "/api/v1/campaigns",
                "/api/v1/campaigns/{campaignId}",
                "/api/v1/campaigns/archive-and-new",
                "/api/v1/worker-profiles",
                "/api/v1/experiments/history",
                "/api/v1/agent/status",
                "/api/v1/agent/reset"
        )) {
            assertTrue(paths.has(path), "OpenAPI missing M9 path: " + path);
        }

        JsonNode schemas = root.path("components").path("schemas");
        for (String schema : Arrays.asList(
                "UnassignedDiagnostic", "CandidateCheckDetail", "ManualAssignRequest",
                "SubmissionReviewRecord", "CampaignSummary", "CampaignDetail",
                "ArchiveCampaignResponse", "WorkerProfileResponse", "ExperimentRunRecord", "AgentStatusResponse"
        )) {
            assertTrue(schemas.has(schema), "OpenAPI missing M9 schema: " + schema);
        }
    }

    private LiveParticipantView registerWorker(int port, String json) throws IOException {
        HttpResult res = request(port, "POST", "/api/v1/participants", json);
        assertEquals(201, res.status, "Body: " + res.bodyAsString());
        return objectMapper.readValue(res.bodyAsString(), LiveParticipantView.class);
    }

    private LiveTaskView createTask(int port, String json) throws IOException {
        HttpResult res = request(port, "POST", "/api/v1/tasks", json);
        assertEquals(201, res.status, "Body: " + res.bodyAsString());
        return objectMapper.readValue(res.bodyAsString(), LiveTaskView.class);
    }

    private LiveTaskView getTask(int port, String taskId) throws IOException {
        HttpResult res = request(port, "GET", "/api/v1/tasks/" + taskId, null);
        assertEquals(200, res.status, "Body: " + res.bodyAsString());
        return objectMapper.readValue(res.bodyAsString(), LiveTaskView.class);
    }

    private LiveParticipantView getParticipant(int port, String id) throws IOException {
        HttpResult res = request(port, "GET", "/api/v1/participants/" + id, null);
        assertEquals(200, res.status, "Body: " + res.bodyAsString());
        return objectMapper.readValue(res.bodyAsString(), LiveParticipantView.class);
    }

    private SystemSnapshotResponse getSnapshot(int port) throws IOException {
        HttpResult res = request(port, "GET", "/api/v1/system/snapshot", null);
        assertEquals(200, res.status);
        return objectMapper.readValue(res.bodyAsString(), SystemSnapshotResponse.class);
    }

    private HttpResult request(int port, String method, String path, String jsonBody) throws IOException {
        URL url = new URL("http://127.0.0.1:" + port + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(20000);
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
        byte[] bodyBytes = readBytes(stream);
        conn.disconnect();
        return new HttpResult(status, contentType, bodyBytes);
    }

    private static byte[] readBytes(InputStream stream) throws IOException {
        if (stream == null) {
            return new byte[0];
        }
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[2048];
            int len;
            while ((len = in.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }
            return out.toByteArray();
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
        private final byte[] bodyBytes;

        private HttpResult(int status, String contentType, byte[] bodyBytes) {
            this.status = status;
            this.contentType = contentType;
            this.bodyBytes = bodyBytes;
        }

        private String bodyAsString() {
            return new String(bodyBytes, StandardCharsets.UTF_8);
        }
    }
}
