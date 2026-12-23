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
package cn.crowdos.server.service;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.dataservice.feedback.QualityFeedbackService;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.repository.InMemorySubmissionRepository;
import cn.crowdos.dataservice.sensor.SensorIngestResult;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.dataservice.sensor.SensorSummary;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentiveImpl;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.model.ActiveAlgorithmResponse;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DatasetImportRequest;
import cn.crowdos.server.model.DatasetImportResponse;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.EvaluateTaskRequest;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.LeaderboardEntry;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ParameterSweepRequest;
import cn.crowdos.server.model.ParameterSweepResponse;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SensorIngestRequest;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.UpdateParticipantRequest;
import cn.crowdos.server.model.WorkerAssignmentsResponse;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetSummary;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.starter.CrowdOSProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.NoSuchElementException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveCrowdServiceImplTest {

    private static final List<String> ALL_ELEVEN_ALGORITHMS = Arrays.asList(
            "DefaultAlgo",
            "T_Most",
            "T_Random",
            "PTMost",
            "GGA_I",
            "STCorrelatedMTA",
            "CompactDAG",
            "OnlineMultiSkill",
            "RobustTA",
            "TaskMe",
            "PrivacyTruthfulAuction"
    );

    private LiveCrowdServiceImpl createService(Path storageDir) {
        Kernel.shutdown();
        CrowdKernel kernel = Kernel.getKernel();
        kernel.initial();

        CrowdOSProperties props = new CrowdOSProperties();
        props.setStorageType(CrowdOSProperties.StorageType.JSON);
        props.setStorageDir(storageDir.toString());

        QualityEvaluatorRegistry registry = new QualityEvaluatorRegistry();
        QualityFeedbackService feedbackService = new QualityFeedbackService(
                new InMemorySubmissionRepository(),
                registry,
                new CredibilityBasedIncentiveImpl(),
                kernel.getEventBus()
        );
        SensorPipelineService sensorService = new SensorPipelineService();
        SseEventHubImpl hub = new SseEventHubImpl(kernel.getEventBus());
        RuntimeStateStore store = new RuntimeStateStore(storageDir);
        return new LiveCrowdServiceImpl(
                kernel,
                AlgorithmCatalog.fromKernel(kernel),
                registry,
                feedbackService,
                sensorService,
                new BenchmarkRunner(),
                hub,
                store,
                props
        );
    }

    @Test
    void fullLifecycleAllElevenAlgorithmsTroOutlierDetectionAndRestartRecovery(@TempDir Path tempDir) {
        LiveCrowdServiceImpl service = createService(tempDir);

        // Register 4 participants (3 honest + 1 malicious)
        LiveParticipantView w1 = service.registerParticipant(workerReq("w-honest-1", "Alice", 20, 20, 0.90, 8.0, false));
        LiveParticipantView w2 = service.registerParticipant(workerReq("w-honest-2", "Bob", 25, 22, 0.85, 10.0, false));
        LiveParticipantView w3 = service.registerParticipant(workerReq("w-honest-3", "Carol", 30, 28, 0.80, 12.0, false));
        LiveParticipantView wBad = service.registerParticipant(workerReq("w-malicious", "Mallory", 22, 24, 0.88, 9.0, true));

        assertEquals("HUMAN", w1.getKind());
        assertEquals(LiveParticipant.DEFAULT_INITIAL_CREDIBILITY, w1.getCredibility());

        // Create two tasks (T2 depends on T1 for CompactDAG testing)
        CreateTaskRequest t1Req = new CreateTaskRequest();
        t1Req.setTitle("Library Noise");
        t1Req.setX(25.0);
        t1Req.setY(25.0);
        t1Req.setRadius(80.0);
        t1Req.setRequiredSkills(Arrays.asList("noise", "gps"));
        t1Req.setMinReliability(0.70);
        t1Req.setMaxBudget(30.0);
        t1Req.setRewardPool(120.0);
        t1Req.setMinSubmissions(4);
        t1Req.setTrueValue(42.0);
        LiveTaskView t1 = service.createTask(t1Req);

        CreateTaskRequest t2Req = new CreateTaskRequest();
        t2Req.setTitle("Plaza Followup");
        t2Req.setX(35.0);
        t2Req.setY(30.0);
        t2Req.setRadius(80.0);
        t2Req.setRequiredSkills(Collections.singletonList("gps"));
        t2Req.setMaxBudget(30.0);
        t2Req.setRewardPool(80.0);
        t2Req.setDependencyTaskIds(Collections.singletonList(t1.getId()));
        t2Req.setMinSubmissions(3);
        LiveTaskView t2 = service.createTask(t2Req);

        // Verify switching & dispatching across ALL 11 algorithms without NPE/CCE
        for (String algo : ALL_ELEVEN_ALGORITHMS) {
            ActiveAlgorithmResponse switched = service.setActiveAlgorithm(algo);
            assertEquals(algo, switched.getActiveAlgorithm());
            assertNotNull(switched.getMetadata());

            DispatchRequest dispatchReq = new DispatchRequest();
            dispatchReq.setTaskIds(Arrays.asList(t1.getId(), t2.getId()));
            DispatchResponse dispatched = service.dispatch(dispatchReq);
            assertEquals(algo, dispatched.getAlgorithm());
            assertTrue(dispatched.getDispatchedTaskCount() >= 1,
                    "Expected at least 1 task dispatched for " + algo);
            assertFalse(dispatched.getEdges().isEmpty(),
                    "Expected assignment edges for " + algo);

            if ("PrivacyTruthfulAuction".equals(algo)) {
                assertFalse(dispatched.getAuctionPayments().isEmpty(),
                        "PrivacyTruthfulAuction should populate auctionPayments");
                for (AssignmentEdge edge : dispatched.getEdges()) {
                    assertNotNull(edge.getPayment(), "Auction edge must carry settled payment");
                    LiveParticipantView winner = service.getParticipant(edge.getParticipantId());
                    assertTrue(edge.getPayment().doubleValue() + 1e-6 >= winner.getBidCost(),
                            "Individual Rationality violated: payment < bidCost");
                }
            }
            if ("RobustTA".equals(algo)) {
                assertTrue(dispatched.getEdges().size() >= 1);
            }
        }

        // Verify one-shot algorithm override preserves persisted activeAlgorithm
        service.setActiveAlgorithm("RobustTA");
        DispatchRequest overrideReq = new DispatchRequest();
        overrideReq.setTaskIds(Collections.singletonList(t1.getId()));
        overrideReq.setAlgorithm("PrivacyTruthfulAuction");
        DispatchResponse overrideResp = service.dispatch(overrideReq);
        assertEquals("PrivacyTruthfulAuction", overrideResp.getAlgorithm());
        assertFalse(overrideResp.getAuctionPayments().isEmpty());
        assertEquals("RobustTA", service.getActiveAlgorithm().getActiveAlgorithm());

        // Submit 3 honest readings + 1 malicious outlier on t1 -> auto-evaluates on 4th submission
        assertFalse(service.submitData(t1.getId(), numericSub(w1.getId(), 42.1)).isAutoEvaluated());
        assertFalse(service.submitData(t1.getId(), numericSub(w2.getId(), 41.9)).isAutoEvaluated());
        assertFalse(service.submitData(t1.getId(), numericSub(w3.getId(), 42.0)).isAutoEvaluated());
        SubmissionAckResponse fourthAck = service.submitData(t1.getId(), numericSub(wBad.getId(), 145.0));

        assertTrue(fourthAck.isAutoEvaluated());
        assertEquals(4, fourthAck.getTaskSubmissionCount());
        EvaluateTaskResponse eval = fourthAck.getEvaluation();
        assertNotNull(eval);
        assertEquals("truth-discovery", eval.getMethod());
        assertTrue(eval.isLeaderboardUpdated());
        assertNotNull(eval.getQualityReport());
        assertTrue(eval.getQualityReport().isAnomaly(wBad.getId()),
                "TRO must detect malicious outlier");
        assertFalse(eval.getQualityReport().isAnomaly(w1.getId()));
        assertEquals(42.0, eval.getQualityReport().getAggregatedNumericTruth().doubleValue(), 1.5);

        // Credibility & reward assertions
        LiveParticipantView w1After = service.getParticipant(w1.getId());
        LiveParticipantView wBadAfter = service.getParticipant(wBad.getId());
        assertEquals(LiveParticipant.DEFAULT_INITIAL_CREDIBILITY + 5, w1After.getCredibility());
        assertTrue(w1After.isTrusted());
        assertTrue(w1After.getTotalRewards() > 0.0);

        assertEquals(LiveParticipant.DEFAULT_INITIAL_CREDIBILITY - 10, wBadAfter.getCredibility());
        assertFalse(wBadAfter.isTrusted());
        assertEquals(0.0, wBadAfter.getTotalRewards(), 1e-6);
        assertFalse(eval.getRewardAllocations().containsKey(wBad.getId()));

        double totalAllocated = 0.0;
        for (Double val : eval.getRewardAllocations().values()) {
            totalAllocated += val.doubleValue();
        }
        assertEquals(120.0, totalAllocated, 0.05);

        LiveTaskView t1Completed = service.getTask(t1.getId());
        assertEquals("COMPLETED", t1Completed.getStatus());

        // Check sorted leaderboard
        SystemSnapshotResponse snapBeforeRestart = service.getSnapshot();
        List<LeaderboardEntry> lb = snapBeforeRestart.getLeaderboard();
        assertEquals(4, lb.size());
        assertTrue(lb.get(0).getCredibility() >= lb.get(1).getCredibility());
        assertEquals(wBad.getId(), lb.get(lb.size() - 1).getParticipantId());

        // Check worker assignments API
        WorkerAssignmentsResponse assignmentsResp = service.getWorkerAssignments(w1.getId());
        assertEquals(w1.getId(), assignmentsResp.getParticipant().getId());
        assertFalse(assignmentsResp.getRecentSubmissions().isEmpty());

        // === RESTART PERSISTENCE RECOVERY ===
        LiveCrowdServiceImpl recovered = createService(tempDir);

        assertEquals("RobustTA", recovered.getActiveAlgorithm().getActiveAlgorithm());
        assertEquals(2, recovered.listTasks().size());
        assertEquals(4, recovered.listParticipants().size());
        assertEquals(2, recovered.getKernel().getTasks().size());
        assertEquals(4, recovered.getKernel().getParticipants().size());

        LiveTaskView recoveredT1 = recovered.getTask(t1.getId());
        assertEquals("COMPLETED", recoveredT1.getStatus());
        assertEquals(4, recoveredT1.getSubmissionCount());
        assertNotNull(recoveredT1.getQualityReport());
        assertTrue(recoveredT1.getQualityReport().isAnomaly(wBad.getId()));
        assertEquals(eval.getRewardAllocations().size(), recoveredT1.getRewardAllocations().size());

        LiveParticipantView recoveredW1 = recovered.getParticipant(w1.getId());
        LiveParticipantView recoveredWBad = recovered.getParticipant(wBad.getId());
        assertEquals(w1After.getCredibility(), recoveredW1.getCredibility());
        assertEquals(w1After.isTrusted(), recoveredW1.isTrusted());
        assertEquals(w1After.getTotalRewards(), recoveredW1.getTotalRewards(), 1e-4);
        assertEquals(wBadAfter.getCredibility(), recoveredWBad.getCredibility());
        assertFalse(recoveredWBad.isTrusted());

        SystemSnapshotResponse recoveredSnap = recovered.getSnapshot();
        assertFalse(recoveredSnap.getAssignments().isEmpty());
        assertEquals(4, recoveredSnap.getLeaderboard().size());

        // Kernel pool must still dispatch smoothly after restart
        DispatchResponse postRestartDispatch = recovered.dispatch(new DispatchRequest());
        assertEquals("RobustTA", postRestartDispatch.getAlgorithm());
    }

    @Test
    void dispatchEdgeCasesZeroTasksZeroWorkersAndMoreTasksThanWorkers(@TempDir Path tempDir) {
        LiveCrowdServiceImpl service = createService(tempDir);

        // 0 tasks, 0 workers
        DispatchResponse emptyResp = service.dispatch(null);
        assertEquals(0, emptyResp.getDispatchedTaskCount());
        assertEquals(0, emptyResp.getTotalAssignedWorkers());
        assertTrue(emptyResp.getEdges().isEmpty());

        // 5 tasks, 0 available workers
        for (int i = 0; i < 5; i++) {
            CreateTaskRequest req = new CreateTaskRequest();
            req.setTitle("EdgeTask-" + i);
            req.setX(10.0 + i * 15.0);
            req.setY(20.0 + i * 10.0);
            req.setRadius(100.0);
            service.createTask(req);
        }
        DispatchResponse noWorkerResp = service.dispatch(new DispatchRequest());
        assertEquals(0, noWorkerResp.getDispatchedTaskCount());
        assertTrue(noWorkerResp.getEdges().isEmpty());

        // 2 workers < 5 tasks across T_Most, PTMost, GGA_I, STCorrelatedMTA
        service.registerParticipant(workerReq("edge-w1", "W1", 20, 20, 0.9, 5.0, false));
        service.registerParticipant(workerReq("edge-w2", "W2", 70, 60, 0.9, 6.0, false));

        for (String algo : Arrays.asList("T_Most", "PTMost", "GGA_I", "STCorrelatedMTA")) {
            service.setActiveAlgorithm(algo);
            List<LiveTaskView> allTasks = service.listTasks();
            DispatchRequest req = new DispatchRequest();
            req.setTaskIds(Arrays.asList(
                    allTasks.get(0).getId(),
                    allTasks.get(1).getId(),
                    allTasks.get(2).getId(),
                    allTasks.get(3).getId(),
                    allTasks.get(4).getId()
            ));
            DispatchResponse resp = service.dispatch(req);
            assertEquals(5, resp.getDispatchedTaskCount(), "All 5 tasks should be dispatched by " + algo);
            assertTrue(resp.getTotalTravelDistance() >= 0.0);
        }
    }

    @Test
    void sensorPipelineBenchmarkValidationAndCorruptStateRecovery(@TempDir Path tempDir) throws Exception {
        // Write corrupt state file and verify service boots gracefully
        Files.write(tempDir.resolve(RuntimeStateStore.STATE_FILE_NAME), "{corrupt-json".getBytes(StandardCharsets.UTF_8));
        LiveCrowdServiceImpl service = createService(tempDir);
        SystemHealthResponse health = service.getHealth();
        assertEquals("UP", health.getStatus());
        assertEquals(11, health.getRegisteredAlgorithmCount());

        // Validation checks
        assertThrows(IllegalArgumentException.class, () -> service.setActiveAlgorithm("NoSuchAlgorithm"));
        assertThrows(NoSuchElementException.class, () -> service.getTask("missing-task"));
        assertThrows(NoSuchElementException.class, () -> service.getParticipant("missing-worker"));
        assertFalse(service.deleteTask("missing-task"));

        // Sensor ingestion & summary
        long baseTs = 1_700_000_000_000L;
        for (int i = 0; i < 4; i++) {
            SensorIngestRequest sReq = new SensorIngestRequest();
            sReq.setDeviceId("dev-1");
            sReq.setSensorType("noise_db");
            sReq.setValue(Double.valueOf(50.0 + i * 0.2));
            sReq.setTimestamp(Long.valueOf(baseTs + i * 1000L));
            SensorIngestResult res = service.ingestSensor(sReq);
            assertTrue(res.isAccepted());
        }
        SensorIngestRequest outlierSensor = new SensorIngestRequest();
        outlierSensor.setDeviceId("dev-1");
        outlierSensor.setSensorType("noise_db");
        outlierSensor.setValue(Double.valueOf(250.0));
        outlierSensor.setTimestamp(Long.valueOf(baseTs + 5000L));
        SensorIngestResult rejected = service.ingestSensor(outlierSensor);
        assertTrue(rejected.isOutlier());

        SensorSummary summary = service.getSensorSummary("dev-1", "noise_db", baseTs, baseTs + 4000L);
        assertEquals(4, summary.getCount());
        assertEquals(50.0, summary.getMin().doubleValue(), 1e-3);

        // Participant update & task deletion + evaluation aliases
        LiveParticipantView p = service.registerParticipant(workerReq("upd-1", "Init", 10, 10, 0.8, 12.0, false));
        UpdateParticipantRequest upd = new UpdateParticipantRequest();
        upd.setName("UpdatedName");
        upd.setX(Double.valueOf(45.0));
        upd.setY(Double.valueOf(55.0));
        upd.setStatus("BUSY");
        LiveParticipantView updated = service.updateParticipant(p.getId(), upd);
        assertEquals("UpdatedName", updated.getName());
        assertEquals("BUSY", updated.getStatus());
        assertEquals(45.0, updated.getX(), 1e-6);

        CreateTaskRequest catTaskReq = new CreateTaskRequest();
        catTaskReq.setTitle("Road Surface");
        catTaskReq.setTaskType("CATEGORICAL");
        catTaskReq.setMinSubmissions(2);
        LiveTaskView catTask = service.createTask(catTaskReq);

        SubmitDataRequest catSub = new SubmitDataRequest();
        catSub.setParticipantId(p.getId());
        catSub.setCategoryValue("SMOOTH");
        catSub.setAutoEvaluate(Boolean.FALSE);
        service.submitData(catTask.getId(), catSub);

        EvaluateTaskResponse evalAlias = service.evaluateTask(catTask.getId(), new EvaluateTaskRequest("majority-voting"));
        assertEquals("majority", evalAlias.getMethod());
        assertEquals("SMOOTH", evalAlias.getQualityReport().getAggregatedCategoryTruth());

        // Build current canvas scenario & run benchmark
        ScenarioSpec canvas = service.buildCurrentCanvasScenario("test-canvas");
        assertEquals("test-canvas", canvas.getName());
        assertEquals(1, canvas.getTasks().size());
        assertEquals(1, canvas.getParticipants().size());

        BenchmarkRunRequest benchReq = new BenchmarkRunRequest();
        benchReq.setPreset("CAMPUS_MCS");
        benchReq.setAlgorithms(Arrays.asList("STCorrelatedMTA", "RobustTA", "T_Most"));
        benchReq.setSeed(Long.valueOf(42L));
        benchReq.setEnableReliability(Boolean.TRUE);
        benchReq.setEnableNoise(Boolean.TRUE);
        BenchmarkRunResponse benchResp = service.runBenchmark(benchReq);
        assertEquals(3, benchResp.getResults().size());
        assertTrue(benchResp.getMarkdown().contains("STCorrelatedMTA"));
        assertTrue(benchResp.getCsv().contains("algorithm_name"));

        // Delete & Reset
        assertTrue(service.deleteTask(catTask.getId()));
        SystemSnapshotResponse resetSnap = service.resetAll();
        assertEquals(0, resetSnap.getHealth().getTotalTasks());
        assertEquals(0, resetSnap.getHealth().getTotalParticipants());
    }

    @Test
    void datasetListImportAndCanvasLoadWorksForBuiltInAndRawText(@TempDir Path tempDir) {
        LiveCrowdServiceImpl service = createService(tempDir);

        // 1. List built-in samples
        List<DatasetSummary> datasets = service.listDatasets();
        assertEquals(2, datasets.size());
        assertEquals("geolife_sample", datasets.get(0).getId());
        assertEquals(16, datasets.get(0).getParticipantCount());
        assertEquals(12, datasets.get(0).getTaskCount());
        assertEquals("foursquare_sample", datasets.get(1).getId());
        assertEquals(20, datasets.get(1).getParticipantCount());
        assertEquals(14, datasets.get(1).getTaskCount());

        // 2. Import built-in sample WITHOUT loading to canvas
        DatasetImportRequest previewReq = new DatasetImportRequest();
        previewReq.setSampleId("geolife_sample");
        previewReq.setLoadToCanvas(Boolean.FALSE);
        DatasetImportResponse previewResp = service.importDataset(previewReq);
        assertEquals("geolife_sample", previewResp.getDatasetId());
        assertEquals("GEOLIFE", previewResp.getFormat());
        assertNotNull(previewResp.getScenario());
        assertEquals(16, previewResp.getScenario().getParticipants().size());
        assertEquals(12, previewResp.getScenario().getTasks().size());
        assertFalse(previewResp.isLoadedToCanvas());
        assertNull(previewResp.getSnapshot());
        assertEquals(0, service.listTasks().size());

        // 3. Import built-in Foursquare sample WITH loadToCanvas=true
        DatasetImportRequest fsReq = new DatasetImportRequest();
        fsReq.setSampleId("foursquare_sample");
        fsReq.setLoadToCanvas(Boolean.TRUE);
        fsReq.setClearExisting(Boolean.TRUE);
        DatasetImportResponse fsResp = service.importDataset(fsReq);
        assertEquals("foursquare_sample", fsResp.getDatasetId());
        assertEquals("FOURSQUARE", fsResp.getFormat());
        assertTrue(fsResp.isLoadedToCanvas());
        assertNotNull(fsResp.getSnapshot());
        assertEquals(14, fsResp.getSnapshot().getTasks().size());
        assertEquals(20, fsResp.getSnapshot().getParticipants().size());
        assertTrue(fsResp.getSnapshot().getRecentEvents().stream()
                .anyMatch(e -> "DATASET_IMPORTED".equals(e.getType())));

        // Verify dispatch runs cleanly on imported real dataset tasks
        DispatchResponse dispatched = service.dispatch(new DispatchRequest());
        assertTrue(dispatched.getDispatchedTaskCount() >= 1);

        // 4. Import raw Urban Taxi CSV text + loadToCanvas=true
        String taxiCsv = "taxi_id,lat,lon,timestamp\n"
                + "tx1,41.8902,12.4922,2024-02-01 08:00:00\n"
                + "tx1,41.8910,12.4930,2024-02-01 08:10:00\n"
                + "tx2,41.9028,12.4964,2024-02-01 08:05:00\n"
                + "tx2,41.9032,12.4968,2024-02-01 08:20:00\n"
                + "tx3,41.8950,12.4820,2024-02-01 08:15:00\n"
                + "tx4,41.8980,12.4880,2024-02-01 08:25:00\n";
        DatasetImportRequest taxiReq = new DatasetImportRequest();
        taxiReq.setFormat("taxi");
        taxiReq.setRawContent(taxiCsv);
        taxiReq.setScenarioName("rome-taxi-mini");
        taxiReq.setMaxTasks(Integer.valueOf(3));
        taxiReq.setMaxParticipants(Integer.valueOf(4));
        taxiReq.setLoadToCanvas(Boolean.TRUE);
        taxiReq.setClearExisting(Boolean.TRUE);
        DatasetImportResponse taxiResp = service.importDataset(taxiReq);
        assertEquals("rome-taxi-mini", taxiResp.getDatasetId());
        assertEquals("TAXI", taxiResp.getFormat());
        assertTrue(taxiResp.isLoadedToCanvas());
        assertNotNull(taxiResp.getSnapshot());
        assertEquals(4, taxiResp.getSnapshot().getParticipants().size());
        assertTrue(taxiResp.getSnapshot().getTasks().size() >= 1);

        // 5. Validation errors
        assertThrows(IllegalArgumentException.class, () -> service.importDataset(new DatasetImportRequest()));
        DatasetImportRequest badSample = new DatasetImportRequest();
        badSample.setSampleId("unknown_sample_xyz");
        assertThrows(IllegalArgumentException.class, () -> service.importDataset(badSample));
    }

    @Test
    void multiSeedBenchmarkAndParameterSweepProduceFullPublicationArtifacts(@TempDir Path tempDir) {
        LiveCrowdServiceImpl service = createService(tempDir);

        // 1. Single-seed benchmark still populates aggregatedResults, seeds, latex, bibtex, svg
        BenchmarkRunRequest singleReq = new BenchmarkRunRequest();
        singleReq.setPreset("CAMPUS_MCS");
        singleReq.setAlgorithms(Arrays.asList("STCorrelatedMTA", "RobustTA", "T_Most"));
        singleReq.setSeed(Long.valueOf(42L));
        singleReq.setSeedCount(Integer.valueOf(1));
        BenchmarkRunResponse singleResp = service.runBenchmark(singleReq);
        assertEquals(Collections.singletonList(Long.valueOf(42L)), singleResp.getSeeds());
        assertEquals(3, singleResp.getResults().size());
        assertEquals(3, singleResp.getAggregatedResults().size());
        assertTrue(singleResp.getLatex().contains("\\toprule"));
        assertTrue(singleResp.getLatex().contains("\\bottomrule"));
        assertTrue(singleResp.getBibtex().contains("@misc{crowdos_nwpu"));
        assertTrue(singleResp.getSvg().contains("<svg"));
        assertTrue(singleResp.getSvg().contains("</svg>"));

        // 2. Multi-seed benchmark on real dataset (geolife_sample, seedCount=3, enableNoise=true)
        BenchmarkRunRequest multiReq = new BenchmarkRunRequest();
        multiReq.setDataset("geolife_sample");
        multiReq.setAlgorithms(Arrays.asList("STCorrelatedMTA", "RobustTA", "T_Most"));
        multiReq.setSeed(Long.valueOf(100L));
        multiReq.setSeedCount(Integer.valueOf(3));
        multiReq.setEnableReliability(Boolean.TRUE);
        multiReq.setEnableNoise(Boolean.TRUE);
        multiReq.setMetric("completionRate");
        BenchmarkRunResponse multiResp = service.runBenchmark(multiReq);
        assertEquals("geolife_sample", multiResp.getScenarioName());
        assertEquals(100L, multiResp.getSeed());
        assertEquals(Arrays.asList(Long.valueOf(100L), Long.valueOf(101L), Long.valueOf(102L)), multiResp.getSeeds());
        assertEquals(3, multiResp.getResults().size());
        assertEquals(3, multiResp.getAggregatedResults().size());
        assertEquals(3, multiResp.getAggregatedResults().get(0).getSeedCount());
        assertTrue(multiResp.getMarkdown().contains("±"));
        assertTrue(multiResp.getCsv().contains("completion_rate_mean"));
        assertTrue(multiResp.getLatex().contains("\\begin{table*}"));
        assertTrue(multiResp.getBibtex().contains("STCorrelatedMTA"));
        assertTrue(multiResp.getSvg().contains("<svg"));

        // 3. Parameter sweep over MALICIOUS_RATIO (truthMae enabled automatically)
        ParameterSweepRequest sweepReq = new ParameterSweepRequest();
        sweepReq.setParameter("MALICIOUS_RATIO");
        sweepReq.setValues(Arrays.asList(Double.valueOf(0.0), Double.valueOf(0.2)));
        sweepReq.setAlgorithms(Arrays.asList("RobustTA", "T_Most"));
        sweepReq.setPreset("CAMPUS_MCS");
        sweepReq.setSeed(Long.valueOf(42L));
        sweepReq.setSeedsPerPoint(Integer.valueOf(2));
        sweepReq.setMetric("truthMae");
        ParameterSweepResponse sweepResp = service.runParameterSweep(sweepReq);
        assertNotNull(sweepResp.getReport());
        assertEquals(2, sweepResp.getReport().getPoints().size());
        assertEquals(2, sweepResp.getReport().getSeeds().size());
        assertEquals("truthMae", sweepResp.getMetric());
        assertTrue(sweepResp.getMarkdown().contains("RobustTA"));
        assertTrue(sweepResp.getCsv().contains("MALICIOUS_RATIO"));
        assertTrue(sweepResp.getLatex().contains("\\toprule"));
        assertTrue(sweepResp.getBibtex().contains("@misc{crowdos_nwpu"));
        assertTrue(sweepResp.getSvg().contains("<svg"));
        for (String key : Arrays.asList(
                "completionRate", "totalTravelDistance", "totalCost",
                "workloadGini", "truthMae", "runtimeMillis")) {
            assertTrue(sweepResp.getSvgByMetric().containsKey(key), "Missing svgByMetric key: " + key);
            assertTrue(sweepResp.getSvgByMetric().get(key).contains("<svg"), "Invalid SVG for key: " + key);
            assertTrue(sweepResp.getLatexByMetric().containsKey(key), "Missing latexByMetric key: " + key);
        }

        // 4. Parameter sweep with default curated 5 algorithms on geolife_sample
        ParameterSweepRequest defaultAlgoSweep = new ParameterSweepRequest();
        defaultAlgoSweep.setParameter("RELIABILITY_FLOOR");
        defaultAlgoSweep.setValues(Arrays.asList(Double.valueOf(0.5), Double.valueOf(0.8)));
        defaultAlgoSweep.setDataset("geolife_sample");
        defaultAlgoSweep.setSeedsPerPoint(Integer.valueOf(1));
        ParameterSweepResponse defaultAlgoResp = service.runParameterSweep(defaultAlgoSweep);
        assertEquals(5, defaultAlgoResp.getReport().getAlgorithms().size());
        assertEquals("dataset:geolife_sample", defaultAlgoResp.getReport().getScenarioSource());

        // 5. Validation check: missing sweep parameter throws IllegalArgumentException
        assertThrows(IllegalArgumentException.class, () -> service.runParameterSweep(new ParameterSweepRequest()));
    }

    private static RegisterParticipantRequest workerReq(
            String id, String name, double x, double y, double reliability, double bidCost, boolean malicious) {
        RegisterParticipantRequest req = new RegisterParticipantRequest();
        req.setId(id);
        req.setName(name);
        req.setX(Double.valueOf(x));
        req.setY(Double.valueOf(y));
        req.setSkills(Arrays.asList("noise", "gps", "camera"));
        req.setReliability(Double.valueOf(reliability));
        req.setBidCost(Double.valueOf(bidCost));
        req.setKind("HUMAN");
        req.setMalicious(Boolean.valueOf(malicious));
        return req;
    }

    private static SubmitDataRequest numericSub(String participantId, double value) {
        SubmitDataRequest req = new SubmitDataRequest();
        req.setParticipantId(participantId);
        req.setNumericValue(Double.valueOf(value));
        req.setAutoEvaluate(Boolean.TRUE);
        req.setEvaluationMethod("truth-discovery");
        return req;
    }
}
