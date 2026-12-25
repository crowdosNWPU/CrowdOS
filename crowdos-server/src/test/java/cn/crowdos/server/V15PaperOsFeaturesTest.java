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

import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ManualAssignRequest;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmissionReviewRequest;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.UpdateParticipantRequest;
import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.model.WebhookModels;
import cn.crowdos.server.service.ComplexTaskResolutionService;
import cn.crowdos.server.service.FieldDeploymentServiceImpl;
import cn.crowdos.server.service.H2RuntimeDatabase;
import cn.crowdos.server.service.LiveCrowdServiceImpl;
import cn.crowdos.server.service.RuntimeStateStore;
import cn.crowdos.server.service.SpatialInterpolationService;
import cn.crowdos.server.service.SseEventHubImpl;
import cn.crowdos.server.service.TaskBundlingAndReuseService;
import cn.crowdos.server.service.TaskSlaWatchdogService;
import cn.crowdos.server.service.WebhookService;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.starter.CrowdOSProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end verification of all CrowdOS v1.5.0 IEEE TMC Paper OS backend pillars:
 * <ol>
 *   <li>TRAF polygon &amp; polyline decomposition, live coverage calculation, and periodic patrol schedules;</li>
 *   <li>IRM cross-task reusable data discovery/application and greedy TSP spatial task bundling + 1-tap claim;</li>
 *   <li>OS Kernel {@code InterruptManager} manual interrupt, SLA watchdog sweep, auto-redispatch, and webhook alerts;</li>
 *   <li>TRO Inverse Distance Weighting (IDW) spatial heatmap interpolation with exact zero-distance guard;</li>
 *   <li>Full Spring Boot wiring (zero circular dependencies), OpenAPI spec, 3-role RBAC, and H2 Schema v6 persistence.</li>
 * </ol>
 */
class V15PaperOsFeaturesTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private ConfigurableApplicationContext activeContext;

    @BeforeEach
    void resetBefore() {
        Kernel.shutdown();
    }

    @AfterEach
    void resetAfter() {
        if (activeContext != null) {
            try {
                activeContext.close();
            } finally {
                activeContext = null;
            }
        }
        Kernel.shutdown();
    }

    @Test
    void trafPolygonPolylineDecompositionCoverageAndSchedules(@TempDir Path tempDir) {
        TestHarness h = new TestHarness(tempDir);
        try {
            // 1. Concave L-shape polygon decomposition via kernel SpatioPolygon (4x4 grid -> top-right 2x2 notch excluded => 12 cells)
            V15Models.PolygonDecomposeRequest polyReq = new V15Models.PolygonDecomposeRequest();
            polyReq.setTitle("NWPU L-Campus Survey");
            polyReq.setDescription("Grid survey over L-shaped sector");
            polyReq.setGridCols(Integer.valueOf(4));
            polyReq.setGridRows(Integer.valueOf(4));
            polyReq.setRewardPerTask(Double.valueOf(15.0));
            polyReq.setMinSubmissions(Integer.valueOf(1));
            polyReq.setSlaMinutes(Integer.valueOf(45));
            polyReq.setVertices(Arrays.asList(
                    new V15Models.GeoPointDto(34.0300, 108.7600),
                    new V15Models.GeoPointDto(34.0300, 108.7640),
                    new V15Models.GeoPointDto(34.0320, 108.7640),
                    new V15Models.GeoPointDto(34.0320, 108.7620),
                    new V15Models.GeoPointDto(34.0340, 108.7620),
                    new V15Models.GeoPointDto(34.0340, 108.7600)
            ));

            V15Models.DecomposeTaskResponse polyRes = h.resolution.decomposePolygon(polyReq);
            assertNotNull(polyRes.getGroup());
            assertEquals("POLYGON_AREA", polyRes.getGroup().getGroupType());
            assertEquals(12, polyRes.getCreatedTasks().size());
            assertEquals(12, polyRes.getGroup().getTotalTasks());
            assertEquals(0, polyRes.getGroup().getCompletedTasks());
            assertEquals(0.0, polyRes.getGroup().getCoverageRate(), 1e-6);

            LiveTaskView firstChild = polyRes.getCreatedTasks().get(0);
            assertEquals(polyRes.getGroup().getGroupId(), firstChild.getGroupId());
            assertEquals(polyRes.getGroup().getGroupId(), firstChild.getParentTaskId());
            assertEquals("POLYGON_AREA", firstChild.getGroupType());
            assertEquals(Integer.valueOf(45), firstChild.getSlaMinutes());
            assertNotNull(firstChild.getExpiresAt());
            assertTrue(firstChild.getExpiresAt().longValue() > firstChild.getCreatedAt());
            assertEquals(Integer.valueOf(3), firstChild.getMaxReassignCount());

            // Verify no child task center falls inside the excluded top-right concave notch (lat > 34.0320 && lng > 108.7620)
            for (LiveTaskView t : polyRes.getCreatedTasks()) {
                assertFalse(
                        t.getLatitude().doubleValue() > 34.0320 && t.getLongitude().doubleValue() > 108.7620,
                        "Child cell must not lie inside concave notch: " + t.getLatitude() + "," + t.getLongitude()
                );
            }

            // Complete 3 child tasks -> coverageRate dynamically recomputes to 3/12 = 0.25
            RegisterParticipantRequest reg = new RegisterParticipantRequest();
            reg.setName("PatrolWorker");
            reg.setLatitude(Double.valueOf(34.0310));
            reg.setLongitude(Double.valueOf(108.7610));
            LiveParticipantView worker = h.live.registerParticipant(reg);

            for (int i = 0; i < 3; i++) {
                LiveTaskView child = polyRes.getCreatedTasks().get(i);
                SubmitDataRequest sub = new SubmitDataRequest();
                sub.setParticipantId(worker.getId());
                sub.setNumericValue(Double.valueOf(42.0 + i));
                sub.setSubmittedLat(child.getLatitude());
                sub.setSubmittedLng(child.getLongitude());
                h.live.submitData(child.getId(), sub);
            }

            V15Models.TaskGroupRecord refreshedGroup = h.resolution.getTaskGroup(polyRes.getGroup().getGroupId());
            assertEquals(12, refreshedGroup.getTotalTasks());
            assertEquals(3, refreshedGroup.getCompletedTasks());
            assertEquals(0.25, refreshedGroup.getCoverageRate(), 1e-4);

            // 2. Polyline route decomposition (~1000m route with 250m segments -> 4 child tasks)
            V15Models.PolylineDecomposeRequest lineReq = new V15Models.PolylineDecomposeRequest();
            lineReq.setTitle("South Avenue Noise Patrol");
            lineReq.setSegmentLengthMeters(Double.valueOf(250.0));
            lineReq.setMaxSegments(Integer.valueOf(16));
            lineReq.setWaypoints(Arrays.asList(
                    new V15Models.GeoPointDto(34.0300, 108.7600),
                    new V15Models.GeoPointDto(34.0345, 108.7600),
                    new V15Models.GeoPointDto(34.0390, 108.7600)
            ));
            V15Models.DecomposeTaskResponse lineRes = h.resolution.decomposePolyline(lineReq);
            assertEquals("POLYLINE_ROUTE", lineRes.getGroup().getGroupType());
            assertTrue(lineRes.getCreatedTasks().size() >= 4 && lineRes.getCreatedTasks().size() <= 5);
            assertEquals(lineRes.getCreatedTasks().size(), lineRes.getGroup().getTotalTasks());

            // 3. Invalid geometry validation (<3 polygon vertices, <2 polyline waypoints)
            V15Models.PolygonDecomposeRequest badPoly = new V15Models.PolygonDecomposeRequest();
            badPoly.setVertices(Arrays.asList(
                    new V15Models.GeoPointDto(34.03, 108.76),
                    new V15Models.GeoPointDto(34.04, 108.77)
            ));
            assertThrows(IllegalArgumentException.class, () -> h.resolution.decomposePolygon(badPoly));

            V15Models.PolylineDecomposeRequest badLine = new V15Models.PolylineDecomposeRequest();
            badLine.setWaypoints(Collections.singletonList(new V15Models.GeoPointDto(34.03, 108.76)));
            assertThrows(IllegalArgumentException.class, () -> h.resolution.decomposePolyline(badLine));

            // 4. Periodic patrol schedule creation, update, manual trigger & SSE events
            CreateTaskRequest tpl = new CreateTaskRequest();
            tpl.setTitle("Hourly Air Quality Check");
            tpl.setLatitude(Double.valueOf(34.0320));
            tpl.setLongitude(Double.valueOf(108.7650));
            tpl.setRewardPool(Double.valueOf(12.0));
            tpl.setMinSubmissions(Integer.valueOf(1));

            V15Models.CreateScheduleRequest schedReq = new V15Models.CreateScheduleRequest();
            schedReq.setName("Air Quality Patrol");
            schedReq.setIntervalMinutes(Integer.valueOf(30));
            schedReq.setEnabled(Boolean.TRUE);
            schedReq.setTaskTemplate(tpl);

            V15Models.TaskScheduleRecord sched = h.resolution.createSchedule(schedReq);
            assertNotNull(sched.getScheduleId());
            assertEquals(0, sched.getRunCount());
            assertNotNull(sched.getNextRunAt());

            V15Models.DecomposeTaskResponse triggered = h.resolution.triggerSchedule(sched.getScheduleId());
            assertEquals(1, triggered.getCreatedTasks().size());
            assertEquals("SCHEDULED", triggered.getGroup().getGroupType());

            List<V15Models.TaskScheduleRecord> allScheds = h.resolution.listSchedules(null);
            assertEquals(1, allScheds.size());
            assertEquals(1, allScheds.get(0).getRunCount());
            assertNotNull(allScheds.get(0).getLastTriggeredAt());

            assertTrue(hasEventType(h.sse.getRecentEvents(50), "TASK_GROUP_CREATED"));
            assertTrue(hasEventType(h.sse.getRecentEvents(50), "SCHEDULE_TRIGGERED"));

            assertTrue(h.resolution.deleteSchedule(sched.getScheduleId()));
            assertTrue(h.resolution.deleteTaskGroup(lineRes.getGroup().getGroupId()));
        } finally {
            h.close();
        }
    }

    @Test
    void irmCrossTaskDataReuseAndSpatialTspTaskBundling(@TempDir Path tempDir) {
        TestHarness h = new TestHarness(tempDir);
        try {
            RegisterParticipantRequest reg = new RegisterParticipantRequest();
            reg.setName("FieldCollector");
            reg.setLatitude(Double.valueOf(34.0320));
            reg.setLongitude(Double.valueOf(108.7650));
            LiveParticipantView worker = h.live.registerParticipant(reg);

            // Create 2 nearby tasks (~55m apart) + 1 rejected-submission nearby task + 1 distant task (~2.2km away)
            LiveTaskView sourceTask = createGeoTask(h.live, "Source Noise Point", 34.0320, 108.7650, 25.0, "MANUAL_REVIEW");
            LiveTaskView targetTask = createGeoTask(h.live, "Target Nearby Point", 34.0325, 108.7650, 25.0, "MANUAL_REVIEW");
            LiveTaskView badSourceTask = createGeoTask(h.live, "Rejected Nearby Point", 34.0322, 108.7650, 20.0, "MANUAL_REVIEW");
            LiveTaskView farTask = createGeoTask(h.live, "Far Distant Point", 34.0520, 108.7650, 30.0, "TRO_CONSENSUS");

            // Approved submission on sourceTask with sensorReadings & formAnswers
            SubmitDataRequest goodSub = new SubmitDataRequest();
            goodSub.setParticipantId(worker.getId());
            goodSub.setNumericValue(Double.valueOf(61.5));
            goodSub.setSubmittedLat(Double.valueOf(34.0320));
            goodSub.setSubmittedLng(Double.valueOf(108.7650));
            goodSub.setPayload("Ambient street reading");
            Map<String, Object> sensors = new LinkedHashMap<>();
            sensors.put("ambientDb", Double.valueOf(61.5));
            sensors.put("temperature", Double.valueOf(23.4));
            goodSub.setSensorReadings(sensors);
            Map<String, Object> answers = new LinkedHashMap<>();
            answers.put("trafficLevel", "MODERATE");
            goodSub.setFormAnswers(answers);
            SubmissionAckResponse goodAck = h.live.submitData(sourceTask.getId(), goodSub);

            SubmissionReviewRequest approveReq = new SubmissionReviewRequest();
            approveReq.setDecision("APPROVE");
            approveReq.setReviewer("QA-Admin");
            h.live.reviewSubmission(sourceTask.getId(), goodAck.getSubmission().getSubmissionId(), approveReq);

            // Rejected submission on badSourceTask (must NOT appear as reusable)
            SubmitDataRequest rejSub = new SubmitDataRequest();
            rejSub.setParticipantId(worker.getId());
            rejSub.setNumericValue(Double.valueOf(99.9));
            rejSub.setSubmittedLat(Double.valueOf(34.0322));
            rejSub.setSubmittedLng(Double.valueOf(108.7650));
            SubmissionAckResponse rejAck = h.live.submitData(badSourceTask.getId(), rejSub);
            SubmissionReviewRequest rejectReq = new SubmissionReviewRequest();
            rejectReq.setDecision("REJECT");
            rejectReq.setReason("Noisy reading");
            h.live.reviewSubmission(badSourceTask.getId(), rejAck.getSubmission().getSubmissionId(), rejectReq);

            // Distant auto-accepted submission on farTask (must NOT appear within 200m)
            SubmitDataRequest farSub = new SubmitDataRequest();
            farSub.setParticipantId(worker.getId());
            farSub.setNumericValue(Double.valueOf(50.0));
            farSub.setSubmittedLat(Double.valueOf(34.0520));
            farSub.setSubmittedLng(Double.valueOf(108.7650));
            h.live.submitData(farTask.getId(), farSub);

            List<V15Models.ReusableDataCandidate> candidates =
                    h.bundling.findReusableData(targetTask.getId(), Double.valueOf(200.0), Double.valueOf(180.0));
            assertEquals(1, candidates.size());
            V15Models.ReusableDataCandidate cand = candidates.get(0);
            assertEquals(sourceTask.getId(), cand.getSourceTaskId());
            assertEquals(goodAck.getSubmission().getSubmissionId(), cand.getSourceSubmissionId());
            assertTrue(cand.getDistanceMeters() > 30.0 && cand.getDistanceMeters() < 80.0);
            assertEquals(Double.valueOf(61.5), cand.getSensorReadings().get("ambientDb"));

            // Apply cross-task reuse onto targetTask
            V15Models.ReuseDataRequest reuseReq = new V15Models.ReuseDataRequest();
            reuseReq.setSourceTaskId(sourceTask.getId());
            reuseReq.setSourceSubmissionId(goodAck.getSubmission().getSubmissionId());
            reuseReq.setNote("Within 60m temporal-spatial reuse window");
            SubmissionAckResponse reuseAck = h.bundling.reuseData(targetTask.getId(), reuseReq);

            assertEquals("AUTO_ACCEPTED", reuseAck.getSubmission().getReviewStatus());
            assertEquals(goodAck.getSubmission().getSubmissionId(), reuseAck.getSubmission().getReusedFromSubmissionId());
            assertEquals(Double.valueOf(61.5), reuseAck.getSubmission().getSensorReadings().get("ambientDb"));
            assertEquals("MODERATE", reuseAck.getSubmission().getFormAnswers().get("trafficLevel"));

            LiveTaskView updatedTarget = h.live.getTask(targetTask.getId());
            assertEquals("COMPLETED", updatedTarget.getStatus());
            assertEquals(goodAck.getSubmission().getSubmissionId(), updatedTarget.getReusedFromSubmissionId());
            assertTrue(hasEventType(h.sse.getRecentEvents(50), "DATA_REUSED"));

            // Now test auto TSP spatial bundling + 1-tap atomic claim
            LiveTaskView b1 = createGeoTask(h.live, "Stop A", 34.0400, 108.7700, 10.0, "MANUAL_REVIEW");
            LiveTaskView b3 = createGeoTask(h.live, "Stop C", 34.0430, 108.7700, 15.0, "MANUAL_REVIEW");
            LiveTaskView b2 = createGeoTask(h.live, "Stop B", 34.0415, 108.7700, 12.0, "MANUAL_REVIEW");
            LiveTaskView isolated = createGeoTask(h.live, "Isolated Far", 34.0900, 108.8500, 50.0, "MANUAL_REVIEW");

            V15Models.AutoBundleRequest bundleReq = new V15Models.AutoBundleRequest();
            bundleReq.setMaxBundleSize(Integer.valueOf(5));
            bundleReq.setMaxDistanceMeters(Double.valueOf(600.0));
            bundleReq.setNamePrefix("Campus Loop");

            List<V15Models.TaskBundleRecord> bundles = h.bundling.autoGenerateBundles(bundleReq);
            assertFalse(bundles.isEmpty());

            // Locate the bundle containing Stop A, B, C
            V15Models.TaskBundleRecord loopBundle = null;
            for (V15Models.TaskBundleRecord b : bundles) {
                if (b.getTaskIds().contains(b1.getId())) {
                    loopBundle = b;
                    break;
                }
            }
            assertNotNull(loopBundle);
            assertEquals(3, loopBundle.getTaskIds().size());
            // Greedy nearest-neighbor from Stop A (34.0400) visits Stop B (34.0415) before Stop C (34.0430)!
            assertEquals(Arrays.asList(b1.getId(), b2.getId(), b3.getId()), loopBundle.getTaskIds());
            assertEquals(37.0, loopBundle.getTotalReward(), 0.01);
            assertTrue(loopBundle.getEstimatedRouteMeters() > 250.0 && loopBundle.getEstimatedRouteMeters() < 450.0);
            assertEquals(loopBundle.getBundleId(), h.live.getTask(b2.getId()).getBundleId());
            assertNull(h.live.getTask(isolated.getId()).getBundleId());

            // 1-tap atomic claim of the bundle
            V15Models.TaskBundleRecord claimed = h.bundling.claimBundle(
                    loopBundle.getBundleId(),
                    new V15Models.ClaimBundleRequest(worker.getId())
            );
            assertEquals("CLAIMED", claimed.getStatus());
            assertEquals(worker.getId(), claimed.getClaimedByParticipantId());
            assertNotNull(claimed.getClaimedAt());
            for (String tid : loopBundle.getTaskIds()) {
                LiveTaskView tv = h.live.getTask(tid);
                assertEquals("IN_PROGRESS", tv.getStatus());
                assertTrue(tv.getAssignedParticipantIds().contains(worker.getId()));
            }
            assertTrue(hasEventType(h.sse.getRecentEvents(50), "BUNDLE_CREATED"));
            assertTrue(hasEventType(h.sse.getRecentEvents(50), "BUNDLE_CLAIMED"));

            // Delete bundle clears bundleId tags on child tasks
            assertTrue(h.bundling.deleteBundle(loopBundle.getBundleId()));
            assertNull(h.live.getTask(b1.getId()).getBundleId());
        } finally {
            h.close();
        }
    }

    @Test
    void kernelInterruptManagerSlaSweepAutoRedispatchAndWebhookForwarding(@TempDir Path tempDir) throws Exception {
        List<String> receivedWebhookEvents = new CopyOnWriteArrayList<>();
        HttpServer mockHook = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockHook.createContext("/v15-hook", exchange -> {
            String evt = exchange.getRequestHeaders().getFirst("X-CrowdOS-Event");
            if (evt != null) {
                receivedWebhookEvents.add(evt);
            }
            byte[] resp = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        mockHook.start();

        TestHarness h = new TestHarness(tempDir);
        try {
            assertTrue(WebhookModels.SUPPORTED_EVENTS.contains("TASK_INTERRUPTED"));
            assertTrue(WebhookModels.SUPPORTED_EVENTS.contains("TASK_REASSIGNED"));

            WebhookModels.WebhookUpsertRequest whReq = new WebhookModels.WebhookUpsertRequest();
            whReq.setName("SLA Alert Hook");
            whReq.setUrl("http://127.0.0.1:" + mockHook.getAddress().getPort() + "/v15-hook");
            whReq.setChannelType("GENERIC");
            whReq.setEvents(Arrays.asList("TASK_INTERRUPTED", "TASK_REASSIGNED"));
            h.webhook.createWebhook(whReq);

            // Register 2 healthy workers near (50, 50)
            RegisterParticipantRequest r1 = new RegisterParticipantRequest();
            r1.setName("Worker-Alpha");
            r1.setX(Double.valueOf(50.0));
            r1.setY(Double.valueOf(50.0));
            r1.setBatteryLevel(Double.valueOf(90.0));
            LiveParticipantView w1 = h.live.registerParticipant(r1);

            RegisterParticipantRequest r2 = new RegisterParticipantRequest();
            r2.setName("Worker-Beta");
            r2.setX(Double.valueOf(51.0));
            r2.setY(Double.valueOf(51.0));
            r2.setBatteryLevel(Double.valueOf(85.0));
            LiveParticipantView w2 = h.live.registerParticipant(r2);

            // 1. Manual interrupt via kernel InterruptManager -> releases W1 and auto-redispatches to W2
            CreateTaskRequest t1Req = new CreateTaskRequest();
            t1Req.setTitle("Manual Interrupt Task");
            t1Req.setX(Double.valueOf(50.0));
            t1Req.setY(Double.valueOf(50.0));
            t1Req.setRadius(Double.valueOf(40.0));
            t1Req.setSlaMinutes(Integer.valueOf(15));
            t1Req.setMaxReassignCount(Integer.valueOf(3));
            LiveTaskView t1 = h.live.createTask(t1Req);
            h.live.manualAssign(t1.getId(), new ManualAssignRequest(Collections.singletonList(w1.getId()), Boolean.TRUE, "init"));

            V15Models.InterruptTaskRequest intReq = new V15Models.InterruptTaskRequest();
            intReq.setReason("OPERATOR_REASSIGN");
            intReq.setRequeue(Boolean.TRUE);
            intReq.setAutoRedispatch(Boolean.TRUE);
            V15Models.InterruptTaskResponse intRes = h.watchdog.interruptTask(t1.getId(), intReq);

            assertTrue(intRes.isInterrupted());
            assertTrue(intRes.isRequeued());
            assertTrue(intRes.isRedispatched());
            assertEquals(1, intRes.getReassignCount());
            assertEquals(Collections.singletonList(w1.getId()), intRes.getPreviousAssignees());
            assertEquals(Collections.singletonList(w2.getId()), intRes.getNewAssignees());
            // Interrupt flag must be cleared cleanly after interrupt handling completes
            assertFalse(h.watchdog.getInterruptManager().isInterrupted(t1.getId()));

            LiveTaskView t1After = h.live.getTask(t1.getId());
            assertEquals("OPERATOR_REASSIGN", t1After.getInterruptReason());
            assertNotNull(t1After.getInterruptedAt());
            assertEquals(1, t1After.getReassignCount());

            // 2. SLA sweep detects: (a) expired deadline, (b) OFFLINE assignee, (c) battery <= 5%
            CreateTaskRequest expReq = new CreateTaskRequest();
            expReq.setTitle("Expired SLA Task");
            expReq.setX(Double.valueOf(50.0));
            expReq.setY(Double.valueOf(50.0));
            expReq.setRadius(Double.valueOf(40.0));
            expReq.setExpiresAt(Long.valueOf(System.currentTimeMillis() - 60_000L));
            LiveTaskView expTask = h.live.createTask(expReq);
            h.live.manualAssign(expTask.getId(), new ManualAssignRequest(Collections.singletonList(w1.getId()), Boolean.TRUE, "expired"));

            // Create a 3rd worker with critically low battery (3%)
            RegisterParticipantRequest r3 = new RegisterParticipantRequest();
            r3.setName("Worker-LowBatt");
            r3.setX(Double.valueOf(50.5));
            r3.setY(Double.valueOf(50.5));
            r3.setBatteryLevel(Double.valueOf(3.0));
            LiveParticipantView wLowBatt = h.live.registerParticipant(r3);

            CreateTaskRequest battTaskReq = new CreateTaskRequest();
            battTaskReq.setTitle("Low Battery Task");
            battTaskReq.setX(Double.valueOf(50.0));
            battTaskReq.setY(Double.valueOf(50.0));
            battTaskReq.setRadius(Double.valueOf(40.0));
            LiveTaskView battTask = h.live.createTask(battTaskReq);
            h.live.manualAssign(battTask.getId(), new ManualAssignRequest(Collections.singletonList(wLowBatt.getId()), Boolean.TRUE, "batt"));

            // Create a 4th worker and mark OFFLINE
            RegisterParticipantRequest r4 = new RegisterParticipantRequest();
            r4.setName("Worker-Offline");
            r4.setX(Double.valueOf(50.5));
            r4.setY(Double.valueOf(50.5));
            LiveParticipantView wOffline = h.live.registerParticipant(r4);
            CreateTaskRequest offTaskReq = new CreateTaskRequest();
            offTaskReq.setTitle("Offline Assignee Task");
            offTaskReq.setX(Double.valueOf(50.0));
            offTaskReq.setY(Double.valueOf(50.0));
            offTaskReq.setRadius(Double.valueOf(40.0));
            LiveTaskView offTask = h.live.createTask(offTaskReq);
            h.live.manualAssign(offTask.getId(), new ManualAssignRequest(Collections.singletonList(wOffline.getId()), Boolean.TRUE, "off"));
            UpdateParticipantRequest setOff = new UpdateParticipantRequest();
            setOff.setStatus("OFFLINE");
            h.live.updateParticipant(wOffline.getId(), setOff);

            // Create a task already at maxReassignCount=0 -> sweep must respect limit and skip it
            CreateTaskRequest cappedReq = new CreateTaskRequest();
            cappedReq.setTitle("Capped Reassign Task");
            cappedReq.setX(Double.valueOf(50.0));
            cappedReq.setY(Double.valueOf(50.0));
            cappedReq.setExpiresAt(Long.valueOf(System.currentTimeMillis() - 60_000L));
            cappedReq.setMaxReassignCount(Integer.valueOf(0));
            LiveTaskView cappedTask = h.live.createTask(cappedReq);
            h.live.manualAssign(cappedTask.getId(), new ManualAssignRequest(Collections.singletonList(w1.getId()), Boolean.TRUE, "cap"));

            V15Models.SlaSweepResponse sweep = h.watchdog.runSlaSweep();
            assertEquals(5, sweep.getCheckedTasks());
            assertEquals(3, sweep.getInterruptedCount());
            assertEquals(3, sweep.getRedispatchedCount());
            assertEquals(0, h.live.getTask(cappedTask.getId()).getReassignCount());

            // Wait briefly for all async webhook deliveries (2 manual + 6 SLA = 8) to flush before H2 teardown
            long deadline = System.currentTimeMillis() + 4000L;
            while (System.currentTimeMillis() < deadline && receivedWebhookEvents.size() < 8) {
                Thread.sleep(50L);
            }
            assertTrue(receivedWebhookEvents.contains("TASK_INTERRUPTED"));
            assertTrue(receivedWebhookEvents.contains("TASK_REASSIGNED"));
        } finally {
            h.close();
            mockHook.stop(0);
        }
    }

    @Test
    void troSpatialIdwHeatmapInterpolationExactHitGuardAndEmptyEdgeCase(@TempDir Path tempDir) {
        TestHarness h = new TestHarness(tempDir);
        try {
            // 1. Empty-sample edge case -> graceful zero response, no NaN
            V15Models.SpatialHeatmapResponse empty = h.spatial.computeIdwHeatmap("ambientDb", Integer.valueOf(8), Double.valueOf(2.0), null);
            assertEquals("ambientDb", empty.getMetric());
            assertEquals(0, empty.getSampleCount());
            assertEquals(8, empty.getGridSize());
            assertTrue(empty.getCells().isEmpty());
            assertEquals(0.0, empty.getMeanValue(), 1e-6);

            // 2. Pure IDW exact zero-distance sample guard
            List<double[]> pts = Arrays.asList(
                    new double[]{34.0300, 108.7600, 40.0},
                    new double[]{34.0400, 108.7700, 80.0}
            );
            double exactHit = SpatialInterpolationService.interpolatePoint(34.0300, 108.7600, pts, 2.0);
            assertEquals(40.0, exactHit, 1e-6);
            double midpoint = SpatialInterpolationService.interpolatePoint(34.0350, 108.7650, pts, 2.0);
            assertTrue(Double.isFinite(midpoint) && midpoint > 55.0 && midpoint < 65.0);

            // 3. Submit WGS84 readings with sensorReadings + 1 REJECTED outlier (must be ignored)
            RegisterParticipantRequest reg = new RegisterParticipantRequest();
            reg.setName("AcousticWorker");
            reg.setLatitude(Double.valueOf(34.0320));
            reg.setLongitude(Double.valueOf(108.7650));
            LiveParticipantView worker = h.live.registerParticipant(reg);

            LiveTaskView tLow = createGeoTask(h.live, "Quiet Library", 34.0300, 108.7600, 10.0, "MANUAL_REVIEW");
            LiveTaskView tHigh = createGeoTask(h.live, "Busy Gate", 34.0360, 108.7680, 10.0, "MANUAL_REVIEW");
            LiveTaskView tOutlier = createGeoTask(h.live, "Rejected Outlier", 34.0330, 108.7640, 10.0, "MANUAL_REVIEW");

            SubmitDataRequest s1 = new SubmitDataRequest();
            s1.setParticipantId(worker.getId());
            s1.setSubmittedLat(Double.valueOf(34.0300));
            s1.setSubmittedLng(Double.valueOf(108.7600));
            s1.setSensorReadings(Collections.<String, Object>singletonMap("ambientNoiseDb", Double.valueOf(38.0)));
            h.live.submitData(tLow.getId(), s1);

            SubmitDataRequest s2 = new SubmitDataRequest();
            s2.setParticipantId(worker.getId());
            s2.setSubmittedLat(Double.valueOf(34.0360));
            s2.setSubmittedLng(Double.valueOf(108.7680));
            s2.setSensorReadings(Collections.<String, Object>singletonMap("ambientDb", Double.valueOf(78.0)));
            h.live.submitData(tHigh.getId(), s2);

            SubmitDataRequest sBad = new SubmitDataRequest();
            sBad.setParticipantId(worker.getId());
            sBad.setSubmittedLat(Double.valueOf(34.0330));
            sBad.setSubmittedLng(Double.valueOf(108.7640));
            sBad.setSensorReadings(Collections.<String, Object>singletonMap("noise_db", Double.valueOf(999.0)));
            SubmissionAckResponse badAck = h.live.submitData(tOutlier.getId(), sBad);
            SubmissionReviewRequest rejectReq = new SubmissionReviewRequest();
            rejectReq.setDecision("REJECT");
            h.live.reviewSubmission(tOutlier.getId(), badAck.getSubmission().getSubmissionId(), rejectReq);

            // Query using OpsView's 'noise_db' metric key -> bridges both ambientNoiseDb (worker H5) and ambientDb
            V15Models.SpatialHeatmapResponse heat = h.spatial.computeIdwHeatmap("noise_db", Integer.valueOf(10), Double.valueOf(2.0), null);
            assertEquals("noise_db", heat.getMetric());
            assertEquals(2, heat.getSampleCount());
            assertEquals(10, heat.getGridSize());
            assertEquals(100, heat.getCells().size());
            assertEquals(38.0, heat.getMinValue(), 1e-4);
            assertEquals(78.0, heat.getMaxValue(), 1e-4);
            assertEquals(58.0, heat.getMeanValue(), 1e-4);
            for (V15Models.SpatialHeatmapCell cell : heat.getCells()) {
                assertTrue(Double.isFinite(cell.getValue()));
                assertTrue(cell.getValue() >= 37.99 && cell.getValue() <= 78.01);
            }
        } finally {
            h.close();
        }
    }

    @Test
    void fullSpringBootWiringRbacOpenApiAndH2SchemaV6RestartPersistence(@TempDir Path tempDir) throws Exception {
        int port = startServer(tempDir);
        String base = "http://127.0.0.1:" + port;

        // 1. Bootstrap ADMIN, create REVIEWER, register WORKER
        HttpResponse<String> boot = send("POST", base + "/api/v1/auth/bootstrap", null,
                "{\"username\":\"admin\",\"password\":\"AdminPass123\",\"displayName\":\"Admin\"}");
        assertEquals(201, boot.statusCode());
        Map<String, String> adminHeaders = bearer(JSON.readTree(boot.body()).path("token").asText());

        HttpResponse<String> revCreate = send("POST", base + "/api/v1/auth/users", adminHeaders,
                "{\"username\":\"rev01\",\"password\":\"Reviewer123\",\"role\":\"REVIEWER\"}");
        assertEquals(201, revCreate.statusCode());
        HttpResponse<String> revLogin = send("POST", base + "/api/v1/auth/login", null,
                "{\"username\":\"rev01\",\"password\":\"Reviewer123\"}");
        assertEquals(200, revLogin.statusCode());
        Map<String, String> reviewerHeaders = bearer(JSON.readTree(revLogin.body()).path("token").asText());

        HttpResponse<String> workerReg = send("POST", base + "/api/v1/auth/register-worker", null,
                "{\"username\":\"worker01\",\"password\":\"WorkerPass1\",\"displayName\":\"W01\"}");
        assertEquals(201, workerReg.statusCode());
        JsonNode wJson = JSON.readTree(workerReg.body());
        Map<String, String> workerHeaders = bearer(wJson.path("token").asText());
        String workerPid = wJson.path("user").path("boundParticipantId").asText();

        // 2. Verify OpenAPI 3.0.3 includes v1.5.0 paths
        HttpResponse<String> openApiRes = send("GET", base + "/api/v1/openapi.json", adminHeaders, null);
        assertEquals(200, openApiRes.statusCode());
        JsonNode paths = JSON.readTree(openApiRes.body()).path("paths");
        assertTrue(paths.has("/api/v1/tasks/decompose/polygon"));
        assertTrue(paths.has("/api/v1/tasks/decompose/polyline"));
        assertTrue(paths.has("/api/v1/task-groups"));
        assertTrue(paths.has("/api/v1/schedules"));
        assertTrue(paths.has("/api/v1/tasks/{taskId}/reusable-data"));
        assertTrue(paths.has("/api/v1/tasks/{taskId}/reuse-data"));
        assertTrue(paths.has("/api/v1/bundles/auto"));
        assertTrue(paths.has("/api/v1/bundles/{bundleId}/claim"));
        assertTrue(paths.has("/api/v1/tasks/{taskId}/interrupt"));
        assertTrue(paths.has("/api/v1/tasks/sla-sweep"));
        assertTrue(paths.has("/api/v1/analytics/heatmap"));

        // 3. ADMIN decomposes polygon (testing primary route) + creates schedule + generates bundle
        String polyBody = "{\"title\":\"HTTP Sector\",\"gridCols\":2,\"gridRows\":2,\"slaMinutes\":30,"
                + "\"vertices\":[{\"lat\":34.030,\"lng\":108.760},{\"lat\":34.030,\"lng\":108.764},"
                + "{\"lat\":34.034,\"lng\":108.764},{\"lat\":34.034,\"lng\":108.760}]}";
        HttpResponse<String> polyRes = send("POST", base + "/api/v1/tasks/decompose/polygon", adminHeaders, polyBody);
        assertEquals(201, polyRes.statusCode());
        JsonNode polyNode = JSON.readTree(polyRes.body());
        String groupId = polyNode.path("group").path("groupId").asText();
        assertEquals(4, polyNode.path("createdTasks").size());

        // Also verify hyphen alias route works for polyline
        String lineBody = "{\"title\":\"Alias Route\",\"segmentLengthMeters\":300,"
                + "\"waypoints\":[{\"lat\":34.030,\"lng\":108.760},{\"lat\":34.036,\"lng\":108.760}]}";
        HttpResponse<String> lineRes = send("POST", base + "/api/v1/tasks/decompose-polyline", adminHeaders, lineBody);
        assertEquals(201, lineRes.statusCode());

        HttpResponse<String> schedRes = send("POST", base + "/api/v1/schedules", adminHeaders,
                "{\"name\":\"Patrol A\",\"intervalMinutes\":60,\"taskTemplate\":{\"title\":\"Ping\",\"latitude\":34.032,\"longitude\":108.765}}");
        assertEquals(201, schedRes.statusCode());
        String scheduleId = JSON.readTree(schedRes.body()).path("scheduleId").asText();

        HttpResponse<String> bundleRes = send("POST", base + "/api/v1/bundles/auto", adminHeaders,
                "{\"maxBundleSize\":4,\"maxDistanceMeters\":1500}");
        assertEquals(201, bundleRes.statusCode());
        JsonNode bundlesArr = JSON.readTree(bundleRes.body());
        assertTrue(bundlesArr.size() >= 1);
        String bundleId = bundlesArr.get(0).path("bundleId").asText();

        // 4. RBAC checks: WORKER can read task-groups/bundles & claim bundle, cannot decompose/interrupt/auto-bundle
        assertEquals(200, send("GET", base + "/api/v1/task-groups", workerHeaders, null).statusCode());
        assertEquals(200, send("GET", base + "/api/v1/bundles", workerHeaders, null).statusCode());
        assertEquals(200, send("POST", base + "/api/v1/bundles/" + bundleId + "/claim", workerHeaders,
                "{\"participantId\":\"" + workerPid + "\"}").statusCode());
        assertEquals(403, send("POST", base + "/api/v1/tasks/decompose/polygon", workerHeaders, polyBody).statusCode());
        assertEquals(403, send("POST", base + "/api/v1/bundles/auto", workerHeaders, "{}").statusCode());
        assertEquals(403, send("POST", base + "/api/v1/tasks/sla-sweep", workerHeaders, null).statusCode());

        // REVIEWER can view groups, bundles, and heatmap (both primary & alias), cannot mutate
        assertEquals(200, send("GET", base + "/api/v1/task-groups/" + groupId, reviewerHeaders, null).statusCode());
        assertEquals(200, send("GET", base + "/api/v1/bundles/" + bundleId, reviewerHeaders, null).statusCode());
        assertEquals(200, send("GET", base + "/api/v1/analytics/heatmap", reviewerHeaders, null).statusCode());
        assertEquals(200, send("GET", base + "/api/v1/analytics/spatial-heatmap", reviewerHeaders, null).statusCode());
        assertEquals(403, send("POST", base + "/api/v1/tasks/decompose/polygon", reviewerHeaders, polyBody).statusCode());
        assertEquals(403, send("POST", base + "/api/v1/system/sla-sweep", reviewerHeaders, null).statusCode());

        // ADMIN can hit SLA sweep alias
        assertEquals(200, send("POST", base + "/api/v1/system/sla-sweep", adminHeaders, null).statusCode());

        // 5. Restart server on same H2 directory and verify Schema v6 persistence!
        activeContext.close();
        activeContext = null;
        Kernel.shutdown();

        int restartedPort = startServer(tempDir);
        String restartedBase = "http://127.0.0.1:" + restartedPort;
        assertEquals(9, H2RuntimeDatabase.CURRENT_SCHEMA_VERSION);

        HttpResponse<String> reloadedGroup = send("GET", restartedBase + "/api/v1/task-groups/" + groupId, adminHeaders, null);
        assertEquals(200, reloadedGroup.statusCode());
        assertEquals(4, JSON.readTree(reloadedGroup.body()).path("totalTasks").asInt());

        HttpResponse<String> reloadedBundle = send("GET", restartedBase + "/api/v1/bundles/" + bundleId, adminHeaders, null);
        assertEquals(200, reloadedBundle.statusCode());
        assertEquals("CLAIMED", JSON.readTree(reloadedBundle.body()).path("status").asText());
        assertEquals(workerPid, JSON.readTree(reloadedBundle.body()).path("claimedByParticipantId").asText());

        HttpResponse<String> reloadedScheds = send("GET", restartedBase + "/api/v1/schedules", adminHeaders, null);
        assertEquals(200, reloadedScheds.statusCode());
        assertEquals(scheduleId, JSON.readTree(reloadedScheds.body()).get(0).path("scheduleId").asText());
    }

    private static LiveTaskView createGeoTask(
            LiveCrowdServiceImpl live,
            String title,
            double lat,
            double lng,
            double reward,
            String verificationMode) {
        CreateTaskRequest req = new CreateTaskRequest();
        req.setTitle(title);
        req.setLatitude(Double.valueOf(lat));
        req.setLongitude(Double.valueOf(lng));
        req.setGeofenceMeters(Double.valueOf(200.0));
        req.setRewardPool(Double.valueOf(reward));
        req.setMinSubmissions(Integer.valueOf(1));
        req.setVerificationMode(verificationMode);
        req.setOpenForClaim(Boolean.TRUE);
        return live.createTask(req);
    }

    private static boolean hasEventType(List<ServerEventPayload> events, String type) {
        if (events == null) {
            return false;
        }
        for (ServerEventPayload e : events) {
            if (e != null && type.equals(e.getType())) {
                return true;
            }
        }
        return false;
    }

    private int startServer(Path storageDir) {
        SpringApplication app = new SpringApplication(CrowdOSServerApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        this.activeContext = app.run(
                "--server.port=0",
                "--crowdos.storage-type=H2",
                "--crowdos.storage-dir=" + storageDir.toAbsolutePath().toString(),
                "--crowdos.server.memo-file=" + storageDir.resolve("memo.json").toAbsolutePath().toString(),
                "--crowdos.auth.enabled=true",
                "--crowdos.auth.passcode=V15-PASS",
                "--crowdos.auth.jwt-secret=crowdos-v15-paper-os-test-secret-2026"
        );
        return ((ServletWebServerApplicationContext) activeContext).getWebServer().getPort();
    }

    private Map<String, String> bearer(String token) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Authorization", "Bearer " + token);
        return h;
    }

    private HttpResponse<String> send(
            String method, String url, Map<String, String> headers, String jsonBody) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder().uri(URI.create(url));
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                b.header(e.getKey(), e.getValue());
            }
        }
        if (jsonBody != null) {
            b.header("Content-Type", "application/json; charset=UTF-8");
            b.method(method, HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static final class TestHarness {
        final RuntimeStateStore store;
        final SseEventHubImpl sse;
        final WebhookService webhook;
        final LiveCrowdServiceImpl live;
        final ComplexTaskResolutionService resolution;
        final TaskBundlingAndReuseService bundling;
        final TaskSlaWatchdogService watchdog;
        final SpatialInterpolationService spatial;

        TestHarness(Path tempDir) {
            CrowdOSProperties props = new CrowdOSProperties();
            props.setStorageType(CrowdOSProperties.StorageType.H2);
            props.setStorageDir(tempDir.toString());

            this.store = new RuntimeStateStore(props);
            this.sse = new SseEventHubImpl();
            this.webhook = new WebhookService(store, JSON);
            FieldDeploymentServiceImpl field = new FieldDeploymentServiceImpl(null, store, sse, null, null);
            CrowdKernel kernel = Kernel.getKernel();
            this.live = new LiveCrowdServiceImpl(
                    kernel, null, new QualityEvaluatorRegistry(), null,
                    new SensorPipelineService(), new BenchmarkRunner(), new DatasetRegistry(),
                    sse, store, props, field
            );
            this.live.setWebhookService(webhook);
            this.resolution = new ComplexTaskResolutionService(live, store, JSON);
            this.bundling = new TaskBundlingAndReuseService(live, store);
            this.watchdog = new TaskSlaWatchdogService(live);
            this.spatial = new SpatialInterpolationService(live, store);
        }

        void close() {
            webhook.shutdown();
        }
    }
}
