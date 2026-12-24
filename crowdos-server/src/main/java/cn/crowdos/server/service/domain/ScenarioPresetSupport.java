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
package cn.crowdos.server.service.domain;

import cn.crowdos.dataservice.feedback.QualityFeedbackService;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.system.resource.ParticipantPool;
import cn.crowdos.kernel.system.resource.TaskPool;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.service.FieldDeploymentService;
import cn.crowdos.server.service.LiveParticipant;
import cn.crowdos.server.service.LiveTask;
import cn.crowdos.simsys.dataset.DatasetFormat;
import cn.crowdos.simsys.dataset.DatasetImportOptions;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SimulatedParticipantSpec;
import cn.crowdos.simsys.scenario.SimulatedTaskSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Scenario preset parsing, canvas loading for presets/datasets, and batch virtual worker
 * spawning support for {@link ResearchSimulationDelegate}.
 */
public class ScenarioPresetSupport {

    private final LiveRuntimeContext ctx;

    public ScenarioPresetSupport(LiveRuntimeContext ctx) {
        this.ctx = ctx;
    }

    public SystemSnapshotResponse loadBuiltInDatasetToCanvas(
            String sampleId,
            Integer maxTasks,
            Integer maxParticipants,
            long seed,
            boolean clearExisting) {
        DatasetImportOptions.Builder optBuilder = DatasetImportOptions.builder().seed(seed);
        if (maxTasks != null) {
            optBuilder.maxTasks(maxTasks.intValue());
        }
        if (maxParticipants != null) {
            optBuilder.maxParticipants(maxParticipants.intValue());
        }
        ScenarioSpec scenario = ctx.getDatasetRegistry().loadBuiltInSample(sampleId.trim(), optBuilder.build());
        String formatStr = resolveDatasetFormatString(scenario, null);
        return loadDatasetIntoCanvas(scenario, scenario.getName(), formatStr, seed, clearExisting);
    }

    public SystemSnapshotResponse loadScenarioPreset(
            ScenarioSpec scenario,
            SyntheticScenarioGenerator.Preset preset,
            long seed,
            boolean clearExisting) {
        Map<String, Object> extraData = new LinkedHashMap<>();
        extraData.put("preset", preset.name());
        return loadScenarioIntoCanvas(
                scenario,
                preset.name(),
                "PRESET_LOADED",
                "Loaded preset " + preset.name(),
                extraData,
                seed,
                clearExisting
        );
    }

    public SystemSnapshotResponse loadDatasetIntoCanvas(
            ScenarioSpec scenario,
            String datasetId,
            String format,
            long seed,
            boolean clearExisting) {
        Map<String, Object> extraData = new LinkedHashMap<>();
        extraData.put("datasetId", datasetId);
        extraData.put("format", format);
        return loadScenarioIntoCanvas(
                scenario,
                datasetId,
                "DATASET_IMPORTED",
                "Imported dataset " + datasetId + " [" + format + "]",
                extraData,
                seed,
                clearExisting
        );
    }

    private SystemSnapshotResponse loadScenarioIntoCanvas(
            ScenarioSpec scenario,
            String titlePrefix,
            String eventType,
            String summaryPrefix,
            Map<String, Object> extraEventData,
            long seed,
            boolean clearExisting) {
        SystemSnapshotResponse snapshot;
        List<ServerEventPayload> events = new ArrayList<>();
        CrowdKernel kernel = ctx.getKernel();
        QualityFeedbackService qualityFeedbackService = ctx.getQualityFeedbackService();
        FieldDeploymentService fieldDeploymentService = ctx.getFieldDeploymentService();

        ctx.getLock().writeLock().lock();
        try {
            if (clearExisting) {
                ctx.clearLiveStateLocked();
                if (fieldDeploymentService != null) {
                    fieldDeploymentService.clearAllFieldData();
                }
            }

            Random maliciousRng = new Random(seed ^ 0x51A7BEEFL);
            List<SimulatedParticipantSpec> pSpecs = scenario.getParticipants();
            int targetMalicious = pSpecs.size() >= 4 ? Math.max(1, (int) Math.round(pSpecs.size() * 0.15)) : 0;
            Set<Integer> maliciousIndices = new HashSet<>();
            if (targetMalicious > 0) {
                List<Integer> idxList = new ArrayList<>(pSpecs.size());
                for (int i = 0; i < pSpecs.size(); i++) {
                    idxList.add(Integer.valueOf(i));
                }
                Collections.shuffle(idxList, maliciousRng);
                for (int i = 0; i < Math.min(targetMalicious, idxList.size()); i++) {
                    maliciousIndices.add(idxList.get(i));
                }
            }

            long now = System.currentTimeMillis();
            int addedParticipants = 0;
            for (int i = 0; i < pSpecs.size(); i++) {
                SimulatedParticipantSpec spec = pSpecs.get(i);
                String pid = ctx.resolveNonCollidingParticipantIdLocked(spec.getId());
                boolean isMalicious = maliciousIndices.contains(Integer.valueOf(i));
                int initialCred = LiveParticipant.DEFAULT_INITIAL_CREDIBILITY;
                LiveParticipant lp = new LiveParticipant(
                        pid,
                        "Virtual-" + pid,
                        spec.getX(),
                        spec.getY(),
                        spec.isAvailable()
                                ? Participant.ParticipantStatus.AVAILABLE
                                : Participant.ParticipantStatus.DISABLED,
                        "VIRTUAL",
                        spec.getSkills(),
                        spec.getReliability(),
                        spec.getBidCost(),
                        isMalicious,
                        initialCred,
                        initialCred >= LiveParticipant.TRUSTED_CREDIBILITY_THRESHOLD,
                        0.0,
                        Collections.<String>emptyList(),
                        now,
                        spec.toNodeCapabilityCondition()
                );
                ctx.getParticipantsById().put(pid, lp);
                ctx.getCompletedSubmissionsByParticipant().put(pid, Integer.valueOf(0));
                ParticipantPool pPool = ctx.getKernelParticipantPool();
                if (pPool != null) {
                    pPool.add(lp);
                } else {
                    kernel.registerParticipant(lp);
                }
                if (qualityFeedbackService != null) {
                    qualityFeedbackService.registerParticipant(pid, lp);
                }
                addedParticipants++;
            }

            Map<String, SimulatedTaskSpec> specByOrigId = new LinkedHashMap<>();
            Map<String, String> origToLiveTaskId = new LinkedHashMap<>();
            for (SimulatedTaskSpec spec : scenario.getTasks()) {
                specByOrigId.put(spec.getId(), spec);
                origToLiveTaskId.put(spec.getId(), ctx.resolveNonCollidingTaskIdLocked(spec.getId()));
            }

            List<String> topoOrder = scenario.getTopologicalTaskIds();
            int addedTasks = 0;
            for (String origId : topoOrder) {
                SimulatedTaskSpec spec = specByOrigId.get(origId);
                if (spec == null) {
                    continue;
                }
                String liveId = origToLiveTaskId.get(origId);
                List<String> mappedDeps = new ArrayList<>();
                List<Task> predTasks = new ArrayList<>();
                for (String depOrigId : spec.getDependencyTaskIds()) {
                    String mappedDepId = origToLiveTaskId.get(depOrigId);
                    if (mappedDepId != null && ctx.getTasksById().containsKey(mappedDepId)) {
                        mappedDeps.add(mappedDepId);
                        predTasks.add(ctx.getTasksById().get(mappedDepId));
                    }
                }
                Double trueVal = spec.getTrueValue() != null ? spec.getTrueValue() : Double.valueOf(50.0);
                List<String> allowedTypeNames = new ArrayList<>();
                for (NodeType nt : spec.getAllowedNodeTypes()) {
                    if (nt != null) {
                        allowedTypeNames.add(nt.name());
                    }
                }
                LiveTask liveTask = new LiveTask(
                        liveId,
                        titlePrefix + " " + liveId,
                        scenario.getDescription(),
                        spec.getX(),
                        spec.getY(),
                        spec.getRadius(),
                        "NUMERIC",
                        "READY",
                        spec.getRequiredSkills(),
                        spec.getMinReliability(),
                        spec.getMaxBudget(),
                        LiveRuntimeContext.DEFAULT_REWARD_POOL,
                        mappedDeps,
                        predTasks,
                        LiveRuntimeContext.DEFAULT_MIN_SUBMISSIONS,
                        trueVal,
                        now,
                        allowedTypeNames,
                        spec.getMinBatteryLevel(),
                        spec.getMinSpeed(),
                        spec.getMinSensingRadius(),
                        spec.getMinPayloadCapacity(),
                        spec.getRequiredRange()
                );
                ctx.getTasksById().put(liveId, liveTask);
                ctx.getSubmissionsByTask().put(liveId, new ArrayList<TaskSubmission>());
                TaskPool tPool = ctx.getKernelTaskPool();
                if (tPool != null) {
                    tPool.add(liveTask);
                } else {
                    kernel.submitTask(liveTask);
                }
                addedTasks++;
            }

            ctx.persistLocked();
            snapshot = ctx.buildSnapshotLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            if (extraEventData != null) {
                data.putAll(extraEventData);
            }
            data.put("seed", Long.valueOf(seed));
            data.put("tasksAdded", Integer.valueOf(addedTasks));
            data.put("participantsAdded", Integer.valueOf(addedParticipants));
            data.put("clearExisting", Boolean.valueOf(clearExisting));
            events.add(LiveRuntimeContext.buildEvent(
                    eventType,
                    summaryPrefix + " (" + addedTasks + " tasks, "
                            + addedParticipants + " virtual workers, seed=" + seed + ")",
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        snapshot.setRecentEvents(ctx.getSseEventHub().getRecentEvents(50));
        return snapshot;
    }

    public List<LiveParticipantView> spawnVirtualWorkersBatch(List<RegisterParticipantRequest> requests) {
        List<LiveParticipantView> created = new ArrayList<>(requests.size());
        List<ServerEventPayload> events = new ArrayList<>();
        int maliciousCount = 0;
        CrowdKernel kernel = ctx.getKernel();
        QualityFeedbackService qualityFeedbackService = ctx.getQualityFeedbackService();

        ctx.getLock().writeLock().lock();
        try {
            long now = System.currentTimeMillis();
            for (RegisterParticipantRequest req : requests) {
                String pid = (req.getId() != null && !req.getId().trim().isEmpty())
                        ? ctx.resolveNonCollidingParticipantIdLocked(req.getId().trim())
                        : ctx.nextUniqueParticipantIdLocked();
                String name = (req.getName() == null || req.getName().trim().isEmpty())
                        ? ("Virtual-" + pid)
                        : req.getName().trim();
                double x = req.getX() != null ? req.getX().doubleValue() : 50.0;
                double y = req.getY() != null ? req.getY().doubleValue() : 50.0;
                double rel = req.getReliability() != null ? req.getReliability().doubleValue() : 0.85;
                double bid = req.getBidCost() != null ? req.getBidCost().doubleValue() : 10.0;
                boolean malicious = Boolean.TRUE.equals(req.getMalicious());
                if (malicious) {
                    maliciousCount++;
                }
                int initialCred = LiveParticipant.DEFAULT_INITIAL_CREDIBILITY;
                NodeCapabilityCondition capability = LiveParticipant.resolveCapability(
                        req.getNodeType(),
                        req.getBatteryLevel(),
                        req.getMaxRange(),
                        req.getSpeed(),
                        req.getSensingRadius(),
                        req.getEnergyPerDistance(),
                        req.getPayloadCapacity()
                );
                LiveParticipant lp = new LiveParticipant(
                        pid,
                        name,
                        x,
                        y,
                        Participant.ParticipantStatus.AVAILABLE,
                        "VIRTUAL",
                        req.getSkills(),
                        rel,
                        bid,
                        malicious,
                        initialCred,
                        initialCred >= LiveParticipant.TRUSTED_CREDIBILITY_THRESHOLD,
                        0.0,
                        Collections.<String>emptyList(),
                        now,
                        capability
                );
                ctx.getParticipantsById().put(pid, lp);
                ctx.getCompletedSubmissionsByParticipant().put(pid, Integer.valueOf(0));
                ParticipantPool pPool = ctx.getKernelParticipantPool();
                if (pPool != null) {
                    pPool.add(lp);
                } else {
                    kernel.registerParticipant(lp);
                }
                if (qualityFeedbackService != null) {
                    qualityFeedbackService.registerParticipant(pid, lp);
                }
                created.add(ctx.toParticipantViewLocked(lp));
            }
            ctx.persistLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("count", Integer.valueOf(created.size()));
            data.put("maliciousCount", Integer.valueOf(maliciousCount));
            events.add(LiveRuntimeContext.buildEvent(
                    "VIRTUAL_WORKERS_SPAWNED",
                    "Spawned " + created.size() + " virtual worker(s) (" + maliciousCount + " malicious)",
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return created;
    }

    public static SyntheticScenarioGenerator.Preset parsePreset(String rawPreset) {
        if (rawPreset == null || rawPreset.trim().isEmpty()) {
            return SyntheticScenarioGenerator.Preset.CAMPUS_MCS;
        }
        String normalized = rawPreset.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if ("CAMPUS".equals(normalized) || "CAMPUS_MCS".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.CAMPUS_MCS;
        }
        if ("MULTISKILL".equals(normalized) || "MULTI_SKILL".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.MULTI_SKILL;
        }
        if ("DAG".equals(normalized) || "DAG_WORKFLOW".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.DAG_WORKFLOW;
        }
        if ("ROBUST".equals(normalized) || "ROBUST_STRESS".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.ROBUST_STRESS;
        }
        if ("HOTSPOTS".equals(normalized) || "CLUSTERED_HOTSPOTS".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.CLUSTERED_HOTSPOTS;
        }
        if ("HETERO".equals(normalized)
                || "HETERO_COLLAB".equals(normalized)
                || "HETEROGENEOUS".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.HETERO_COLLAB;
        }
        try {
            return SyntheticScenarioGenerator.Preset.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Unknown scenario preset '" + rawPreset
                            + "'. Valid presets: CAMPUS_MCS, MULTI_SKILL, DAG_WORKFLOW, ROBUST_STRESS, "
                            + "CLUSTERED_HOTSPOTS, HETERO_COLLAB"
            );
        }
    }

    public static String resolveDatasetFormatString(ScenarioSpec scenario, DatasetFormat fallback) {
        if (scenario != null && scenario.getMetadata() != null) {
            Object raw = scenario.getMetadata().get("datasetFormat");
            if (raw != null && !raw.toString().trim().isEmpty()) {
                return raw.toString().trim();
            }
        }
        return fallback != null ? fallback.name() : "";
    }
}
