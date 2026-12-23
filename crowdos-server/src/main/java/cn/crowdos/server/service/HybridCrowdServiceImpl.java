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

import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.server.model.HybridPresetRequest;
import cn.crowdos.server.model.HybridSpawnRequest;
import cn.crowdos.server.model.HybridStepRequest;
import cn.crowdos.server.model.HybridStepResponse;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * {@link HybridCrowdService} implementation driving deterministic seeded scenario presets,
 * virtual worker spawning, mobility/dropout/submission simulation steps, and live resets
 * on top of {@link LiveCrowdServiceImpl}.
 */
@Service
public class HybridCrowdServiceImpl implements HybridCrowdService {

    private static final List<String> DEFAULT_SKILL_POOL = Collections.unmodifiableList(
            Arrays.asList("camera", "gps", "noise", "wifi", "air_quality", "thermal", "lidar")
    );

    private final LiveCrowdServiceImpl liveCrowdService;
    private final AtomicLong spawnBatchCounter = new AtomicLong(0L);

    @Autowired
    public HybridCrowdServiceImpl(LiveCrowdServiceImpl liveCrowdService) {
        if (liveCrowdService == null) {
            throw new IllegalArgumentException("LiveCrowdServiceImpl must not be null");
        }
        this.liveCrowdService = liveCrowdService;
    }

    @Override
    public SystemSnapshotResponse loadPreset(HybridPresetRequest request) {
        HybridPresetRequest req = request != null ? request : new HybridPresetRequest();
        long seed = req.getSeed() != null ? req.getSeed().longValue() : 42L;
        boolean clearExisting = req.getClearExisting() == null || req.getClearExisting().booleanValue();

        if (req.getTasks() != null && req.getTasks().intValue() < 0) {
            throw new IllegalArgumentException("tasks must be >= 0");
        }
        if (req.getParticipants() != null && req.getParticipants().intValue() < 0) {
            throw new IllegalArgumentException("participants must be >= 0");
        }

        if (liveCrowdService.hasBuiltInDataset(req.getPreset())) {
            return liveCrowdService.loadBuiltInDatasetToCanvas(
                    req.getPreset(),
                    req.getTasks(),
                    req.getParticipants(),
                    seed,
                    clearExisting
            );
        }

        SyntheticScenarioGenerator.Preset preset = LiveCrowdServiceImpl.parsePreset(req.getPreset());
        SyntheticScenarioGenerator.GeneratorConfig cfg = SyntheticScenarioGenerator.presetConfig(preset, seed);
        if (req.getTasks() != null) {
            cfg.taskCount(req.getTasks().intValue());
        }
        if (req.getParticipants() != null) {
            cfg.participantCount(req.getParticipants().intValue());
        }

        ScenarioSpec spec = new SyntheticScenarioGenerator().generate(cfg);
        return liveCrowdService.loadScenarioPreset(spec, preset, seed, clearExisting);
    }

    @Override
    public List<LiveParticipantView> spawnVirtualWorkers(HybridSpawnRequest request) {
        HybridSpawnRequest req = request != null ? request : new HybridSpawnRequest();
        int count = req.getCount() != null ? req.getCount().intValue() : 5;
        if (count < 0 || count > 500) {
            throw new IllegalArgumentException("count must be within [0, 500], got: " + count);
        }
        double maliciousRatio = req.getMaliciousRatio() != null ? req.getMaliciousRatio().doubleValue() : 0.15;
        if (!Double.isFinite(maliciousRatio) || maliciousRatio < 0.0 || maliciousRatio > 1.0) {
            throw new IllegalArgumentException("maliciousRatio must be within [0.0, 1.0]");
        }
        double minRel = req.getMinReliability() != null ? req.getMinReliability().doubleValue() : 0.70;
        double maxRel = req.getMaxReliability() != null ? req.getMaxReliability().doubleValue() : 0.98;
        if (!Double.isFinite(minRel) || !Double.isFinite(maxRel)
                || minRel < 0.0 || maxRel > 1.0 || minRel > maxRel) {
            throw new IllegalArgumentException(
                    "Invalid reliability range [" + minRel + ", " + maxRel + "]"
            );
        }

        if (count == 0) {
            return Collections.emptyList();
        }

        String rawNodeType = req.getNodeType();
        boolean mixedNodeTypes = rawNodeType != null && "MIXED".equalsIgnoreCase(rawNodeType.trim());
        NodeType fixedNodeType = (rawNodeType == null || rawNodeType.trim().isEmpty() || mixedNodeTypes)
                ? NodeType.HUMAN
                : NodeType.fromString(rawNodeType.trim());

        long seed = req.getSeed() != null
                ? req.getSeed().longValue()
                : (42L + spawnBatchCounter.incrementAndGet() * 1009L);
        Random rng = new Random(seed);

        int maliciousCount = maliciousRatio <= 0.0
                ? 0
                : Math.min(count, (int) Math.round(count * maliciousRatio));
        if (maliciousRatio > 0.0 && maliciousCount == 0 && count > 0 && maliciousRatio >= 0.5 / count) {
            maliciousCount = 1;
        }

        Set<Integer> maliciousIndices = new HashSet<>();
        if (maliciousCount > 0) {
            List<Integer> order = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                order.add(Integer.valueOf(i));
            }
            Collections.shuffle(order, rng);
            for (int i = 0; i < maliciousCount; i++) {
                maliciousIndices.add(order.get(i));
            }
        }

        List<RegisterParticipantRequest> batch = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            RegisterParticipantRequest workerReq = new RegisterParticipantRequest();
            double x = LiveCrowdServiceImpl.round4(5.0 + rng.nextDouble() * 90.0);
            double y = LiveCrowdServiceImpl.round4(5.0 + rng.nextDouble() * 90.0);
            double rel = LiveCrowdServiceImpl.round4(minRel + rng.nextDouble() * (maxRel - minRel));
            double bid = LiveCrowdServiceImpl.round4(5.0 + rng.nextDouble() * 20.0);
            boolean malicious = maliciousIndices.contains(Integer.valueOf(i));
            NodeType assignedNodeType = mixedNodeTypes ? resolveMixedNodeType(i) : fixedNodeType;

            workerReq.setX(Double.valueOf(x));
            workerReq.setY(Double.valueOf(y));
            workerReq.setReliability(Double.valueOf(rel));
            workerReq.setBidCost(Double.valueOf(bid));
            workerReq.setKind("VIRTUAL");
            workerReq.setNodeType(assignedNodeType.name());
            workerReq.setMalicious(Boolean.valueOf(malicious));
            workerReq.setSkills(sampleSkills(rng, 2, 4));
            batch.add(workerReq);
        }

        return liveCrowdService.spawnVirtualWorkersBatch(batch);
    }

    @Override
    public HybridStepResponse step(HybridStepRequest request) {
        HybridStepRequest req = request != null ? request : new HybridStepRequest();
        boolean autoDispatch = req.getAutoDispatch() == null || req.getAutoDispatch().booleanValue();
        boolean autoEvaluate = req.getAutoEvaluate() == null || req.getAutoEvaluate().booleanValue();
        String method = (req.getEvaluationMethod() == null || req.getEvaluationMethod().trim().isEmpty())
                ? "truth-discovery"
                : req.getEvaluationMethod().trim();

        LiveCrowdServiceImpl.HybridStepResult outcome = liveCrowdService.executeHybridStep(
                req.getSeed(),
                autoDispatch,
                autoEvaluate,
                method
        );

        HybridStepResponse response = new HybridStepResponse();
        response.setStepNumber(outcome.stepNumber);
        response.setMovedWorkers(outcome.movedWorkers);
        response.setNewSubmissions(outcome.newSubmissions);
        response.setDropouts(outcome.dropouts);
        response.setEvaluatedTasks(outcome.evaluatedTasks);
        response.setSnapshot(outcome.snapshot);
        return response;
    }

    @Override
    public SystemSnapshotResponse reset() {
        spawnBatchCounter.set(0L);
        liveCrowdService.resetStepNumber();
        return liveCrowdService.resetAll();
    }

    private static NodeType resolveMixedNodeType(int index) {
        int mod = Math.floorMod(index, 4);
        if (mod == 2) {
            return NodeType.UAV;
        }
        if (mod == 3) {
            return NodeType.VEHICLE;
        }
        return NodeType.HUMAN;
    }

    private static List<String> sampleSkills(Random rng, int minSkills, int maxSkills) {
        List<String> pool = new ArrayList<>(DEFAULT_SKILL_POOL);
        Collections.shuffle(pool, rng);
        int count = minSkills + rng.nextInt(Math.max(1, maxSkills - minSkills + 1));
        return new ArrayList<>(pool.subList(0, Math.min(count, pool.size())));
    }
}
