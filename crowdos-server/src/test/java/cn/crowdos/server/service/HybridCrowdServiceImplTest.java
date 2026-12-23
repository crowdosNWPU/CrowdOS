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
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentiveImpl;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.model.HybridPresetRequest;
import cn.crowdos.server.model.HybridSpawnRequest;
import cn.crowdos.server.model.HybridStepRequest;
import cn.crowdos.server.model.HybridStepResponse;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.starter.CrowdOSProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HybridCrowdServiceImplTest {

    private LiveCrowdServiceImpl createLiveService(Path storageDir) {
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
        return new LiveCrowdServiceImpl(
                kernel,
                AlgorithmCatalog.fromKernel(kernel),
                registry,
                feedbackService,
                new SensorPipelineService(),
                new BenchmarkRunner(),
                new SseEventHubImpl(kernel.getEventBus()),
                new RuntimeStateStore(storageDir),
                props
        );
    }

    @Test
    void loadPresetSpawnStepAndResetWorkDeterministically(@TempDir Path tempDir) {
        LiveCrowdServiceImpl liveService = createLiveService(tempDir);
        HybridCrowdServiceImpl hybrid = new HybridCrowdServiceImpl(liveService);

        // Load ROBUST_STRESS preset with DefaultAlgo so multiple workers are assigned per task
        liveService.setActiveAlgorithm("DefaultAlgo");
        HybridPresetRequest presetReq = new HybridPresetRequest();
        presetReq.setPreset("ROBUST_STRESS");
        presetReq.setSeed(Long.valueOf(42L));
        presetReq.setTasks(Integer.valueOf(4));
        presetReq.setParticipants(Integer.valueOf(8));
        presetReq.setClearExisting(Boolean.TRUE);

        SystemSnapshotResponse loaded = hybrid.loadPreset(presetReq);
        assertEquals(4, loaded.getTasks().size());
        assertEquals(8, loaded.getParticipants().size());
        assertEquals(8, loaded.getHealth().getVirtualParticipants());
        assertNotNull(loaded.getTasks().get(0).getTrueValue());

        // Spawn 4 more virtual workers
        HybridSpawnRequest spawnReq = new HybridSpawnRequest();
        spawnReq.setCount(Integer.valueOf(4));
        spawnReq.setSeed(Long.valueOf(99L));
        spawnReq.setMaliciousRatio(Double.valueOf(0.25));
        spawnReq.setMinReliability(Double.valueOf(0.80));
        spawnReq.setMaxReliability(Double.valueOf(0.95));
        List<LiveParticipantView> spawned = hybrid.spawnVirtualWorkers(spawnReq);
        assertEquals(4, spawned.size());
        int maliciousSpawned = 0;
        for (LiveParticipantView v : spawned) {
            assertEquals("VIRTUAL", v.getKind());
            assertTrue(v.getReliability() >= 0.80 && v.getReliability() <= 0.95);
            if (v.isMalicious()) {
                maliciousSpawned++;
            }
        }
        assertEquals(1, maliciousSpawned);
        assertEquals(12, liveService.listParticipants().size());

        // Run hybrid steps -> virtual workers move, submit honest/malicious values, and auto-evaluate
        HybridStepRequest stepReq = new HybridStepRequest();
        stepReq.setSeed(Long.valueOf(123L));
        stepReq.setAutoDispatch(Boolean.TRUE);
        stepReq.setAutoEvaluate(Boolean.TRUE);
        stepReq.setEvaluationMethod("truth-discovery");

        HybridStepResponse step1 = hybrid.step(stepReq);
        assertEquals(1, step1.getStepNumber());
        assertNotNull(step1.getSnapshot());
        assertTrue(step1.getMovedWorkers() > 0 || step1.getNewSubmissions() > 0);

        HybridStepRequest step2Req = new HybridStepRequest();
        step2Req.setSeed(Long.valueOf(124L));
        HybridStepResponse step2 = hybrid.step(step2Req);
        assertEquals(2, step2.getStepNumber());
        assertTrue(step1.getNewSubmissions() + step2.getNewSubmissions() > 0);

        // Verify stepNumber survives persistence recovery
        LiveCrowdServiceImpl recovered = createLiveService(tempDir);
        assertEquals(2, recovered.getStepNumber());

        // Verify all 5 presets load cleanly
        for (String presetName : new String[]{
                "CAMPUS_MCS", "MULTI_SKILL", "DAG_WORKFLOW", "ROBUST_STRESS", "CLUSTERED_HOTSPOTS"}) {
            HybridPresetRequest pReq = new HybridPresetRequest();
            pReq.setPreset(presetName);
            pReq.setTasks(Integer.valueOf(5));
            pReq.setParticipants(Integer.valueOf(6));
            SystemSnapshotResponse snap = hybrid.loadPreset(pReq);
            assertEquals(5, snap.getTasks().size(), "Preset failed: " + presetName);
            assertEquals(6, snap.getParticipants().size(), "Preset failed: " + presetName);
        }

        // Reset clears live state and stepNumber
        SystemSnapshotResponse resetSnap = hybrid.reset();
        assertEquals(0, resetSnap.getHealth().getTotalTasks());
        assertEquals(0, resetSnap.getHealth().getTotalParticipants());
        assertEquals(0, liveService.getStepNumber());
    }

    @Test
    void loadPresetSeamlesslySupportsBuiltInRealDatasets(@TempDir Path tempDir) {
        LiveCrowdServiceImpl liveService = createLiveService(tempDir);
        HybridCrowdServiceImpl hybrid = new HybridCrowdServiceImpl(liveService);

        HybridPresetRequest geoReq = new HybridPresetRequest();
        geoReq.setPreset("geolife_sample");
        geoReq.setSeed(Long.valueOf(42L));
        geoReq.setClearExisting(Boolean.TRUE);
        SystemSnapshotResponse geoSnap = hybrid.loadPreset(geoReq);
        assertEquals(12, geoSnap.getTasks().size());
        assertEquals(16, geoSnap.getParticipants().size());
        assertEquals(16, geoSnap.getHealth().getVirtualParticipants());
        assertTrue(geoSnap.getRecentEvents().stream().anyMatch(e -> "DATASET_IMPORTED".equals(e.getType())));

        HybridPresetRequest fsReq = new HybridPresetRequest();
        fsReq.setPreset("foursquare_sample");
        fsReq.setSeed(Long.valueOf(42L));
        fsReq.setTasks(Integer.valueOf(8));
        fsReq.setParticipants(Integer.valueOf(10));
        fsReq.setClearExisting(Boolean.TRUE);
        SystemSnapshotResponse fsSnap = hybrid.loadPreset(fsReq);
        assertEquals(8, fsSnap.getTasks().size());
        assertEquals(10, fsSnap.getParticipants().size());
        assertTrue(fsSnap.getRecentEvents().stream().anyMatch(e -> "DATASET_IMPORTED".equals(e.getType())));
    }
}
