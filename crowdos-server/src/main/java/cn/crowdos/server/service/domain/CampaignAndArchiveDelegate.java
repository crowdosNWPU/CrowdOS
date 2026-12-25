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
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.system.resource.ParticipantPool;
import cn.crowdos.kernel.system.resource.TaskPool;
import cn.crowdos.server.model.ArchiveCampaignRequest;
import cn.crowdos.server.model.ArchiveCampaignResponse;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.VerificationMode;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.server.service.FieldDeploymentService;
import cn.crowdos.server.service.LiveParticipant;
import cn.crowdos.server.service.LiveTask;
import cn.crowdos.server.service.RuntimeStateStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Domain delegate managing field collection campaigns, archival, cross-campaign worker
 * profiles and qualification tier promotions, experiment run persistence, state snapshot
 * persistence ({@link #persistStateLocked()}), and disk/H2 recovery ({@link #recoverFromDisk()}).
 */
public class CampaignAndArchiveDelegate {

    private static final Logger LOGGER = LoggerFactory.getLogger(CampaignAndArchiveDelegate.class);

    private final LiveRuntimeContext ctx;

    public CampaignAndArchiveDelegate(LiveRuntimeContext ctx) {
        this.ctx = ctx;
    }

    public CampaignSummary getActiveCampaign() {
        ctx.getLock().readLock().lock();
        try {
            return ctx.buildActiveCampaignSummaryCopyLocked();
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public String getActiveCampaignId() {
        ctx.getLock().readLock().lock();
        try {
            CampaignSummary active = ctx.getActiveCampaign();
            return active != null ? active.getCampaignId() : null;
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public List<CampaignSummary> listCampaigns() {
        return listCampaigns(null);
    }

    public List<CampaignSummary> listCampaigns(String workspaceId) {
        RuntimeStateStore stateStore = ctx.getStateStore();
        CampaignSummary activeCopy;
        ctx.getLock().readLock().lock();
        try {
            activeCopy = ctx.buildActiveCampaignSummaryCopyLocked();
        } finally {
            ctx.getLock().readLock().unlock();
        }
        List<CampaignSummary> stored = stateStore.listCampaigns();
        List<CampaignSummary> merged = new ArrayList<>(stored.size() + 1);
        boolean activeMerged = false;
        for (CampaignSummary c : stored) {
            if (activeCopy != null && activeCopy.getCampaignId() != null
                    && activeCopy.getCampaignId().equals(c.getCampaignId())) {
                merged.add(activeCopy);
                activeMerged = true;
            } else {
                merged.add(c);
            }
        }
        if (!activeMerged && activeCopy != null) {
            merged.add(0, activeCopy);
        }
        if (workspaceId == null || workspaceId.trim().isEmpty() || LiveRuntimeContext.isAllWorkspaces(workspaceId)) {
            return merged;
        }
        List<CampaignSummary> filtered = new ArrayList<>();
        for (CampaignSummary c : merged) {
            if (LiveRuntimeContext.matchesWorkspace(c.getWorkspaceId(), workspaceId)) {
                filtered.add(c);
            }
        }
        return filtered;
    }

    public CampaignDetail getCampaign(String campaignId) {
        if (campaignId == null || campaignId.trim().isEmpty()) {
            throw new NoSuchElementException("Campaign not found: " + campaignId);
        }
        String trimmed = campaignId.trim();
        RuntimeStateStore stateStore = ctx.getStateStore();
        FieldDeploymentService fieldDeploymentService = ctx.getFieldDeploymentService();
        ctx.getLock().readLock().lock();
        try {
            CampaignSummary active = ctx.getActiveCampaign();
            if (active != null && trimmed.equals(active.getCampaignId())) {
                CampaignDetail liveDetail = new CampaignDetail(ctx.buildActiveCampaignSummaryCopyLocked());
                liveDetail.setSnapshot(ctx.buildSnapshotLocked());
                if (fieldDeploymentService != null) {
                    liveDetail.setMediaItems(fieldDeploymentService.snapshotMediaMetadata());
                }
                liveDetail.setReviews(stateStore.listSubmissionReviews(trimmed, null));
                liveDetail.setExperimentRuns(stateStore.listExperimentRuns(trimmed, null, 200));
                return liveDetail;
            }
        } finally {
            ctx.getLock().readLock().unlock();
        }
        return stateStore.findCampaign(trimmed)
                .orElseThrow(() -> new NoSuchElementException("Campaign not found: " + trimmed));
    }

    public ArchiveCampaignResponse archiveAndStartNewCampaign(ArchiveCampaignRequest request) {
        ArchiveCampaignRequest effective = request != null ? request : new ArchiveCampaignRequest();
        boolean keepHumanWorkers = effective.getKeepHumanWorkers() == null
                || effective.getKeepHumanWorkers().booleanValue();

        ArchiveCampaignResponse response;
        List<ServerEventPayload> events = new ArrayList<>();
        RuntimeStateStore stateStore = ctx.getStateStore();
        FieldDeploymentService fieldDeploymentService = ctx.getFieldDeploymentService();
        CrowdKernel kernel = ctx.getKernel();
        QualityFeedbackService qualityFeedbackService = ctx.getQualityFeedbackService();

        ctx.getLock().writeLock().lock();
        try {
            ensureActiveCampaignInitializedLocked();
            long now = System.currentTimeMillis();

            // 1. Sync all current human worker profiles before archiving
            List<LiveParticipantView> preservedHumans = new ArrayList<>();
            for (LiveParticipant p : ctx.getParticipantsById().values()) {
                if (p.isHuman()) {
                    syncHumanWorkerProfileLocked(p, 0, 0, 0);
                    if (keepHumanWorkers) {
                        preservedHumans.add(p.toView());
                    }
                }
            }

            // 2. Build frozen archived snapshot & campaign summary
            CampaignSummary archivedSummary = ctx.buildActiveCampaignSummaryCopyLocked();
            if (effective.getName() != null && !effective.getName().trim().isEmpty()) {
                archivedSummary.setName(effective.getName().trim());
            }
            if (effective.getDescription() != null && !effective.getDescription().trim().isEmpty()) {
                archivedSummary.setDescription(effective.getDescription().trim());
            }
            archivedSummary.setStatus("ARCHIVED");
            archivedSummary.setArchivedAt(Long.valueOf(now));

            SystemSnapshotResponse archivedSnapshot = ctx.buildSnapshotLocked();
            archivedSnapshot.setActiveCampaign(new CampaignSummary(archivedSummary));

            // 3. Stamp active unarchived media, reviews, and experiment runs with archived campaignId
            stateStore.assignCampaignToActiveRecords(archivedSummary.getCampaignId());
            stateStore.saveCampaign(archivedSummary, archivedSnapshot);

            // 4. Clear transient live campaign state (preserves archived media/campaigns/profiles in H2)
            ctx.clearLiveStateLocked();
            if (fieldDeploymentService != null) {
                fieldDeploymentService.clearAllFieldData();
            }
            ctx.getSensorPipelineService().clearAll();

            // 5. Open a fresh ACTIVE campaign
            int nextIndex = stateStore.listCampaigns().size() + 1;
            CampaignSummary nextCampaign = new CampaignSummary();
            nextCampaign.setCampaignId("CMP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT));
            nextCampaign.setName("场次 #" + nextIndex + " / Campaign #" + nextIndex);
            nextCampaign.setDescription("Fresh CrowdOS live operations campaign");
            nextCampaign.setStatus("ACTIVE");
            nextCampaign.setCreatedAt(now);
            ctx.setActiveCampaign(nextCampaign);

            // 6. Restore human workers with their persistent cumulative credibility & rewards
            ParticipantPool pPool = ctx.getKernelParticipantPool();
            CredibilityBasedIncentive kernelIncentive = ctx.extractKernelIncentive();
            for (LiveParticipantView hv : preservedHumans) {
                hv.setAssignedTaskIds(Collections.<String>emptyList());
                Optional<WorkerProfileResponse> profOpt = stateStore.findWorkerProfile(hv.getId());
                if (profOpt.isPresent()) {
                    WorkerProfileResponse prof = profOpt.get();
                    hv.setCredibility(LiveParticipant.clampCredibility((int) Math.round(prof.getCumulativeCredibility())));
                    hv.setTrusted(hv.getCredibility() >= LiveParticipant.TRUSTED_CREDIBILITY_THRESHOLD);
                    hv.setTotalRewards(LiveRuntimeContext.round4(prof.getCumulativeReward()));
                    hv.setWorkerTier(prof.getWorkerTier());
                    hv.setGoldAttempts(prof.getGoldAttempts());
                    hv.setGoldPassed(prof.getGoldPassed());
                    hv.setGoldAccuracy(prof.getGoldAccuracy());
                }
                LiveParticipant restored = LiveParticipant.fromView(hv);
                restored.setStatus(Participant.ParticipantStatus.AVAILABLE);
                restored.touchActive();
                ctx.getParticipantsById().put(restored.getId(), restored);
                ctx.getCompletedSubmissionsByParticipant().put(restored.getId(), Integer.valueOf(0));
                if (pPool != null) {
                    pPool.add(restored);
                } else {
                    kernel.registerParticipant(restored);
                }
                if (qualityFeedbackService != null) {
                    qualityFeedbackService.registerParticipant(restored.getId(), restored);
                }
                if (kernelIncentive != null && restored.isTrusted()) {
                    kernelIncentive.addTrustedParticipant(restored);
                }
            }

            persistStateLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("archivedCampaignId", archivedSummary.getCampaignId());
            data.put("archivedCampaignName", archivedSummary.getName());
            data.put("activeCampaignId", nextCampaign.getCampaignId());
            data.put("keptHumanWorkers", Integer.valueOf(preservedHumans.size()));
            events.add(LiveRuntimeContext.buildEvent(
                    "CAMPAIGN_ARCHIVED",
                    "Archived campaign " + archivedSummary.getName() + " (" + archivedSummary.getCampaignId()
                            + ") and started " + nextCampaign.getCampaignId()
                            + " (kept " + preservedHumans.size() + " human worker(s))",
                    data
            ));

            SystemSnapshotResponse freshSnapshot = ctx.buildSnapshotLocked();
            response = new ArchiveCampaignResponse(
                    new CampaignSummary(archivedSummary),
                    new CampaignSummary(nextCampaign),
                    freshSnapshot
            );
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        response.getSnapshot().setRecentEvents(ctx.getSseEventHub().getRecentEvents(50));
        return response;
    }

    public List<WorkerProfileResponse> listWorkerProfiles() {
        return ctx.getStateStore().listWorkerProfiles();
    }

    public List<ExperimentRunRecord> listExperimentRuns() {
        return ctx.getStateStore().listExperimentRuns(null, null, 100);
    }

    public List<ExperimentRunRecord> listExperimentRuns(String campaignId, String kind, int limit) {
        return ctx.getStateStore().listExperimentRuns(campaignId, kind, limit);
    }

    public ExperimentRunRecord recordExperimentRun(String kind, String title, Object summary) {
        String campaignId;
        ctx.getLock().readLock().lock();
        try {
            CampaignSummary active = ctx.getActiveCampaign();
            campaignId = active != null ? active.getCampaignId() : null;
        } finally {
            ctx.getLock().readLock().unlock();
        }
        ExperimentRunRecord record = new ExperimentRunRecord();
        record.setRunId("EXP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
        record.setCampaignId(campaignId);
        record.setKind(kind == null || kind.trim().isEmpty() ? "BENCHMARK" : kind.trim().toUpperCase(Locale.ROOT));
        record.setTitle(title == null || title.trim().isEmpty() ? record.getKind() : title.trim());
        record.setCreatedAt(System.currentTimeMillis());
        if (summary instanceof Map<?, ?>) {
            Map<String, Object> converted = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) summary).entrySet()) {
                if (entry.getKey() != null) {
                    converted.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
            record.setSummary(converted);
        } else if (summary != null) {
            Map<String, Object> wrapper = new LinkedHashMap<>();
            wrapper.put("value", summary);
            record.setSummary(wrapper);
        }
        ctx.getStateStore().saveExperimentRun(record);

        Map<String, Object> eventData = new LinkedHashMap<>();
        eventData.put("runId", record.getRunId());
        eventData.put("campaignId", record.getCampaignId());
        eventData.put("kind", record.getKind());
        eventData.put("title", record.getTitle());
        ctx.getSseEventHub().publish(LiveRuntimeContext.buildEvent(
                "EXPERIMENT_RECORDED",
                "Recorded " + record.getKind() + " run: " + record.getTitle(),
                eventData
        ));
        return record;
    }

    public void ensureActiveCampaignInitializedLocked() {
        if (ctx.getActiveCampaign() != null) {
            return;
        }
        RuntimeStateStore stateStore = ctx.getStateStore();
        List<CampaignSummary> existing = stateStore.listCampaigns();
        for (CampaignSummary c : existing) {
            if ("ACTIVE".equalsIgnoreCase(c.getStatus())) {
                ctx.setActiveCampaign(new CampaignSummary(c));
                return;
            }
        }
        CampaignSummary created = new CampaignSummary();
        created.setCampaignId("CMP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT));
        created.setName("默认实景采集场次 / Default Field Campaign");
        created.setDescription("Active CrowdOS live operations campaign");
        created.setStatus("ACTIVE");
        created.setCreatedAt(System.currentTimeMillis());
        ctx.setActiveCampaign(created);
        stateStore.saveCampaign(new CampaignSummary(created), (String) null, null);
    }

    public void refreshActiveCampaignCountersLocked() {
        CampaignSummary activeCampaign = ctx.getActiveCampaign();
        if (activeCampaign == null) {
            return;
        }
        CampaignSummary updated = ctx.buildActiveCampaignSummaryCopyLocked();
        activeCampaign.setTaskCount(updated.getTaskCount());
        activeCampaign.setCompletedTaskCount(updated.getCompletedTaskCount());
        activeCampaign.setSubmissionCount(updated.getSubmissionCount());
        activeCampaign.setTotalRewardPaid(updated.getTotalRewardPaid());
    }

    public void syncHumanWorkerProfileLocked(
            LiveParticipant participant,
            int completedTaskDelta,
            int approvedDelta,
            int rejectedDelta) {
        if (participant == null || !participant.isHuman()) {
            return;
        }
        RuntimeStateStore stateStore = ctx.getStateStore();
        long now = System.currentTimeMillis();
        Optional<WorkerProfileResponse> existingOpt = stateStore.findWorkerProfile(participant.getId());
        WorkerProfileResponse profile;
        if (existingOpt.isPresent()) {
            profile = existingOpt.get();
        } else {
            profile = new WorkerProfileResponse();
            profile.setParticipantId(participant.getId());
            profile.setFirstSeenAt(now);
        }
        profile.setDisplayName(participant.getName());
        profile.setNodeType(participant.getNodeType().name());
        profile.setSkills(new ArrayList<>(participant.getSkills()));
        profile.setCumulativeCredibility(participant.getCredibility());
        profile.setCumulativeReliability(LiveRuntimeContext.round4(participant.getReliability()));
        profile.setCumulativeReward(LiveRuntimeContext.round4(Math.max(profile.getCumulativeReward(), participant.getTotalRewards())));
        profile.setTotalCompletedTasks(Math.max(0, profile.getTotalCompletedTasks() + completedTaskDelta));
        profile.setTotalApprovedSubmissions(Math.max(0, profile.getTotalApprovedSubmissions() + approvedDelta));
        profile.setTotalRejectedSubmissions(Math.max(0, profile.getTotalRejectedSubmissions() + rejectedDelta));
        profile.setWorkerTier(participant.getWorkerTier());
        profile.setGoldAttempts(Math.max(profile.getGoldAttempts(), participant.getGoldAttempts()));
        profile.setGoldPassed(Math.max(profile.getGoldPassed(), participant.getGoldPassed()));
        profile.setLastSeenAt(now);
        stateStore.saveWorkerProfile(profile);
    }

    public void updateWorkerProfileAndTierLocked(
            LiveParticipant participant,
            int completedTaskDelta,
            int approvedDelta,
            int rejectedDelta,
            int goldAttemptDelta,
            int goldPassDelta,
            List<ServerEventPayload> events) {
        if (participant == null) {
            return;
        }
        V16Models.WorkerTier previousTier = V16Models.WorkerTier.fromString(
                participant.getWorkerTier(), V16Models.WorkerTier.TRAINEE
        );

        int approvedTotal;
        int rejectedTotal;
        int goldAttemptsTotal;
        int goldPassedTotal;
        WorkerProfileResponse profile = null;
        RuntimeStateStore stateStore = ctx.getStateStore();

        if (participant.isHuman()) {
            long now = System.currentTimeMillis();
            Optional<WorkerProfileResponse> existingOpt = stateStore.findWorkerProfile(participant.getId());
            if (existingOpt.isPresent()) {
                profile = existingOpt.get();
            } else {
                profile = new WorkerProfileResponse();
                profile.setParticipantId(participant.getId());
                profile.setFirstSeenAt(now);
            }
            profile.setDisplayName(participant.getName());
            profile.setNodeType(participant.getNodeType().name());
            profile.setSkills(new ArrayList<>(participant.getSkills()));
            profile.setCumulativeCredibility(participant.getCredibility());
            profile.setCumulativeReliability(LiveRuntimeContext.round4(participant.getReliability()));
            profile.setCumulativeReward(LiveRuntimeContext.round4(Math.max(profile.getCumulativeReward(), participant.getTotalRewards())));
            profile.setTotalCompletedTasks(Math.max(0, profile.getTotalCompletedTasks() + completedTaskDelta));
            profile.setTotalApprovedSubmissions(Math.max(0, profile.getTotalApprovedSubmissions() + approvedDelta));
            profile.setTotalRejectedSubmissions(Math.max(0, profile.getTotalRejectedSubmissions() + rejectedDelta));
            profile.setGoldAttempts(Math.max(0, profile.getGoldAttempts() + goldAttemptDelta));
            profile.setGoldPassed(Math.max(0, profile.getGoldPassed() + goldPassDelta));
            profile.setLastSeenAt(now);

            approvedTotal = profile.getTotalApprovedSubmissions();
            rejectedTotal = profile.getTotalRejectedSubmissions();
            goldAttemptsTotal = profile.getGoldAttempts();
            goldPassedTotal = profile.getGoldPassed();
        } else {
            goldAttemptsTotal = Math.max(0, participant.getGoldAttempts() + goldAttemptDelta);
            goldPassedTotal = Math.max(0, participant.getGoldPassed() + goldPassDelta);
            approvedTotal = goldPassedTotal;
            rejectedTotal = Math.max(0, goldAttemptsTotal - goldPassedTotal);
        }

        V16Models.WorkerTier newTier = computeWorkerTier(
                approvedTotal, rejectedTotal, goldAttemptsTotal, goldPassedTotal
        );

        participant.setGoldAttempts(goldAttemptsTotal);
        participant.setGoldPassed(goldPassedTotal);
        participant.setWorkerTier(newTier.name());

        if (profile != null) {
            profile.setWorkerTier(newTier.name());
            stateStore.saveWorkerProfile(profile);
        }

        if (newTier != previousTier && events != null) {
            Map<String, Object> tierData = new LinkedHashMap<>();
            tierData.put("participantId", participant.getId());
            tierData.put("participantName", participant.getName());
            tierData.put("previousTier", previousTier.name());
            tierData.put("newTier", newTier.name());
            tierData.put("goldAttempts", Integer.valueOf(participant.getGoldAttempts()));
            tierData.put("goldPassed", Integer.valueOf(participant.getGoldPassed()));
            tierData.put("goldAccuracy", Double.valueOf(LiveRuntimeContext.round4(participant.getGoldAccuracy())));
            events.add(LiveRuntimeContext.buildEvent(
                    "WORKER_TIER_CHANGED",
                    "Worker " + participant.getName() + " (" + participant.getId() + ") tier changed: "
                            + previousTier.name() + " -> " + newTier.name(),
                    tierData
            ));
        }
    }

    public static V16Models.WorkerTier computeWorkerTier(
            int approvedSubmissions,
            int rejectedSubmissions,
            int goldAttempts,
            int goldPassed) {
        int totalReviewed = approvedSubmissions + rejectedSubmissions;
        double accuracy = totalReviewed > 0 ? ((double) approvedSubmissions / (double) totalReviewed) : 0.0;
        double goldAccuracy = goldAttempts > 0 ? ((double) goldPassed / (double) goldAttempts) : 0.0;

        if (goldAttempts >= 2 && goldAccuracy < 0.50) {
            return V16Models.WorkerTier.TRAINEE;
        }
        boolean expert = (approvedSubmissions >= 5 && accuracy >= 0.85 && (goldAttempts == 0 || goldAccuracy >= 0.80))
                || (goldPassed >= 3 && goldAccuracy >= 0.85);
        if (expert) {
            return V16Models.WorkerTier.EXPERT;
        }
        boolean verified = (approvedSubmissions >= 2 && accuracy >= 0.70 && (goldAttempts == 0 || goldAccuracy >= 0.60))
                || (goldPassed >= 1 && goldAccuracy >= 0.60);
        if (verified) {
            return V16Models.WorkerTier.VERIFIED;
        }
        return V16Models.WorkerTier.TRAINEE;
    }

    public void persistStateLocked() {
        ensureActiveCampaignInitializedLocked();
        refreshActiveCampaignCountersLocked();
        RuntimeStateStore stateStore = ctx.getStateStore();
        CampaignSummary activeCampaign = ctx.getActiveCampaign();
        if (!stateStore.isEnabled()) {
            stateStore.saveCampaign(new CampaignSummary(activeCampaign), (String) null, null);
            return;
        }
        RuntimeStateStore.PersistedRuntimeState state = new RuntimeStateStore.PersistedRuntimeState();
        state.setActiveCampaignId(activeCampaign.getCampaignId());
        state.setActiveAlgorithm(ctx.getKernel().getActiveAlgorithm());
        state.setStepNumber(ctx.getStepNumber());
        state.setTaskSequence(ctx.getTaskSequence());
        state.setParticipantSequence(ctx.getParticipantSequence());
        state.setPrivacyEnabled(ctx.isPrivacyEnabled());
        state.setPrivacyEpsilon(ctx.getPrivacyEpsilon());
        state.setPrivacySeed(ctx.getPrivacySeed());

        List<LiveTaskView> taskViews = new ArrayList<>(ctx.getTasksById().size());
        for (LiveTask task : ctx.getTasksById().values()) {
            taskViews.add(task.toView());
        }
        state.setTasks(taskViews);

        List<LiveParticipantView> participantViews = new ArrayList<>(ctx.getParticipantsById().size());
        for (LiveParticipant participant : ctx.getParticipantsById().values()) {
            participantViews.add(participant.toView());
        }
        state.setParticipants(participantViews);

        List<AssignmentEdge> edgeCopies = new ArrayList<>(ctx.getAssignments().size());
        for (AssignmentEdge edge : ctx.getAssignments()) {
            edgeCopies.add(new AssignmentEdge(
                    edge.getTaskId(),
                    edge.getParticipantId(),
                    edge.getDistance(),
                    edge.getPayment()
            ));
        }
        state.setAssignments(edgeCopies);

        List<TaskSubmission> allSubs = new ArrayList<>();
        for (List<TaskSubmission> bucket : ctx.getSubmissionsByTask().values()) {
            for (TaskSubmission sub : bucket) {
                allSubs.add(LiveRuntimeContext.copySubmission(sub));
            }
        }
        state.setSubmissions(allSubs);
        state.setCompletedSubmissionsByParticipant(new LinkedHashMap<>(ctx.getCompletedSubmissionsByParticipant()));
        FieldDeploymentService fieldDeploymentService = ctx.getFieldDeploymentService();
        if (fieldDeploymentService != null) {
            state.setMediaItems(fieldDeploymentService.snapshotMediaMetadata());
            state.setTrajectories(fieldDeploymentService.snapshotTrajectories());
        }

        stateStore.save(state);
        stateStore.saveCampaign(new CampaignSummary(activeCampaign), (String) null, null);
    }

    public void persistCurrentState() {
        ctx.getLock().readLock().lock();
        try {
            persistStateLocked();
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public void recoverFromDisk() {
        RuntimeStateStore stateStore = ctx.getStateStore();
        Optional<RuntimeStateStore.PersistedRuntimeState> loadedOpt = stateStore.load();
        if (!loadedOpt.isPresent()) {
            return;
        }
        RuntimeStateStore.PersistedRuntimeState persisted = loadedOpt.get();
        CrowdKernel kernel = ctx.getKernel();
        QualityFeedbackService qualityFeedbackService = ctx.getQualityFeedbackService();
        FieldDeploymentService fieldDeploymentService = ctx.getFieldDeploymentService();

        ctx.getLock().writeLock().lock();
        try {
            ctx.clearLiveStateLocked();
            ctx.setTaskSequence(persisted.getTaskSequence());
            ctx.setParticipantSequence(persisted.getParticipantSequence());
            ctx.setStepNumber(persisted.getStepNumber());
            ctx.setPrivacyEnabled(persisted.isPrivacyEnabled());
            ctx.setPrivacyEpsilon((Double.isFinite(persisted.getPrivacyEpsilon())
                    && persisted.getPrivacyEpsilon() > 0.0)
                    ? persisted.getPrivacyEpsilon() : 0.5);
            ctx.setPrivacySeed(persisted.getPrivacySeed());
            if (persisted.getActiveCampaignId() != null && !persisted.getActiveCampaignId().trim().isEmpty()) {
                Optional<CampaignDetail> restoredCampaign = stateStore.findCampaign(persisted.getActiveCampaignId().trim());
                if (restoredCampaign.isPresent()) {
                    ctx.setActiveCampaign(new CampaignSummary(restoredCampaign.get()));
                } else {
                    CampaignSummary c = new CampaignSummary();
                    c.setCampaignId(persisted.getActiveCampaignId().trim());
                    c.setName("默认实景采集场次 / Default Field Campaign");
                    c.setStatus("ACTIVE");
                    c.setCreatedAt(System.currentTimeMillis());
                    ctx.setActiveCampaign(c);
                }
            }

            ParticipantPool participantPool = ctx.getKernelParticipantPool();
            CredibilityBasedIncentive incentive = ctx.extractKernelIncentive();
            for (LiveParticipantView pView : persisted.getParticipants()) {
                if (pView == null || pView.getId() == null || pView.getId().trim().isEmpty()) {
                    continue;
                }
                try {
                    LiveParticipant lp = LiveParticipant.fromView(pView);
                    Optional<WorkerProfileResponse> profOpt = stateStore.findWorkerProfile(lp.getId());
                    if (profOpt.isPresent()) {
                        WorkerProfileResponse prof = profOpt.get();
                        lp.setWorkerTier(prof.getWorkerTier());
                        lp.setGoldAttempts(prof.getGoldAttempts());
                        lp.setGoldPassed(prof.getGoldPassed());
                    }
                    ctx.getParticipantsById().put(lp.getId(), lp);
                    if (participantPool != null) {
                        participantPool.add(lp);
                    }
                    if (qualityFeedbackService != null) {
                        qualityFeedbackService.registerParticipant(lp.getId(), lp);
                    }
                    if (incentive != null && lp.isTrusted()) {
                        incentive.addTrustedParticipant(lp);
                    }
                } catch (RuntimeException ex) {
                    LOGGER.warn("Skipping invalid persisted participant {}: {}", pView.getId(), ex.getMessage());
                }
            }

            Map<String, LiveTaskView> taskViewById = new LinkedHashMap<>();
            for (LiveTaskView tView : persisted.getTasks()) {
                if (tView != null && tView.getId() != null && !tView.getId().trim().isEmpty()) {
                    taskViewById.put(tView.getId().trim(), tView);
                }
            }
            List<String> restoreOrder = computeSafeTopologicalTaskOrder(taskViewById);
            TaskPool taskPool = ctx.getKernelTaskPool();
            for (String tid : restoreOrder) {
                LiveTaskView tView = taskViewById.get(tid);
                if (tView == null) {
                    continue;
                }
                try {
                    List<Task> preds = new ArrayList<>();
                    for (String depId : tView.getDependencyTaskIds()) {
                        LiveTask predTask = ctx.getTasksById().get(depId);
                        if (predTask != null) {
                            preds.add(predTask);
                        }
                    }
                    LiveTask lt = new LiveTask(
                            tView.getId(),
                            tView.getTitle(),
                            tView.getDescription(),
                            tView.getX(),
                            tView.getY(),
                            tView.getRadius() > 0.0 ? tView.getRadius() : LiveRuntimeContext.DEFAULT_TASK_RADIUS,
                            tView.getTaskType(),
                            tView.getStatus(),
                            tView.getRequiredSkills(),
                            tView.getMinReliability(),
                            tView.getMaxBudget(),
                            tView.getRewardPool(),
                            tView.getDependencyTaskIds(),
                            preds,
                            tView.getMinSubmissions() > 0 ? tView.getMinSubmissions() : LiveRuntimeContext.DEFAULT_MIN_SUBMISSIONS,
                            tView.getTrueValue(),
                            tView.getCreatedAt(),
                            tView.getAllowedNodeTypes(),
                            tView.getMinBatteryLevel(),
                            tView.getMinSpeed(),
                            tView.getMinSensingRadius(),
                            tView.getMinPayloadCapacity(),
                            tView.getRequiredRange()
                    );
                    lt.setAssignedParticipantIds(tView.getAssignedParticipantIds());
                    lt.setSubmissionCount(tView.getSubmissionCount());
                    lt.setQualityReport(tView.getQualityReport());
                    lt.setRewardAllocations(tView.getRewardAllocations());
                    lt.setVerificationMode(VerificationMode.fromString(
                            tView.getVerificationMode(), VerificationMode.TRO_CONSENSUS
                    ));
                    lt.setAutoSettleOnMinSubmissions(tView.isAutoSettleOnMinSubmissions());
                    lt.setOpenForClaim(tView.isOpenForClaim());
                    lt.setSettled(tView.isSettled());
                    lt.setSettledAt(tView.getSettledAt());
                    lt.setLastTruthPreview(tView.getLastTruthPreview());
                    lt.setAssignmentResponsesFromStrings(tView.getAssignmentResponses());
                    lt.setCampaignId(tView.getCampaignId());
                    lt.setLatitude(tView.getLatitude());
                    lt.setLongitude(tView.getLongitude());
                    lt.setGeofenceMeters(tView.getGeofenceMeters());
                    lt.setCoordinateMode(tView.getCoordinateMode());
                    lt.setFormTemplateId(tView.getFormTemplateId());
                    lt.setFormSchema(tView.getFormSchema());
                    lt.setReferenceMediaId(tView.getReferenceMediaId());
                    lt.setReferenceImageUrl(tView.getReferenceImageUrl());
                    lt.setRequireWatermark(tView.isRequireWatermark());
                    lt.setParentTaskId(tView.getParentTaskId());
                    lt.setGroupId(tView.getGroupId());
                    lt.setGroupType(tView.getGroupType());
                    lt.setBundleId(tView.getBundleId());
                    lt.setSlaMinutes(tView.getSlaMinutes());
                    lt.setExpiresAt(tView.getExpiresAt());
                    lt.setMaxReassignCount(tView.getMaxReassignCount() != null
                            ? tView.getMaxReassignCount()
                            : Integer.valueOf(3));
                    lt.setReassignCount(tView.getReassignCount());
                    lt.setInterruptedAt(tView.getInterruptedAt());
                    lt.setInterruptReason(tView.getInterruptReason());
                    lt.setReusedFromSubmissionId(tView.getReusedFromSubmissionId());
                    lt.setWorkspaceId(tView.getWorkspaceId());
                    lt.setGoldStandard(tView.isGoldStandard());
                    lt.setGoldExpectedNumeric(tView.getGoldExpectedNumeric());
                    lt.setGoldNumericTolerance(tView.getGoldNumericTolerance());
                    lt.setGoldExpectedCategory(tView.getGoldExpectedCategory());
                    lt.setMinWorkerTier(tView.getMinWorkerTier());
                    lt.setRequireSecondReview(tView.isRequireSecondReview());
                    lt.setAnnotationLabels(tView.getAnnotationLabels());
                    lt.setCreatorUserId(tView.getCreatorUserId());
                    lt.setCreatorDisplayName(tView.getCreatorDisplayName());
                    lt.setDeletedAt(tView.getDeletedAt());
                    lt.setDeletedBy(tView.getDeletedBy());
                    lt.setDeleteReason(tView.getDeleteReason());

                    ctx.getTasksById().put(lt.getId(), lt);
                    ctx.getSubmissionsByTask().put(lt.getId(), new ArrayList<TaskSubmission>());
                    if (taskPool != null && !lt.isDeleted()) {
                        taskPool.add(lt);
                    }
                } catch (RuntimeException ex) {
                    LOGGER.warn("Skipping invalid persisted task {}: {}", tid, ex.getMessage());
                }
            }

            for (AssignmentEdge edge : persisted.getAssignments()) {
                if (edge != null && edge.getTaskId() != null && edge.getParticipantId() != null) {
                    ctx.getAssignments().add(new AssignmentEdge(
                            edge.getTaskId(),
                            edge.getParticipantId(),
                            edge.getDistance(),
                            edge.getPayment()
                    ));
                }
            }

            for (TaskSubmission sub : persisted.getSubmissions()) {
                if (sub != null && sub.getTaskId() != null && sub.getParticipantId() != null) {
                    TaskSubmission copied = LiveRuntimeContext.copySubmission(sub);
                    if (copied.getSubmissionId() == null || copied.getSubmissionId().trim().isEmpty()) {
                        copied.setSubmissionId("SUB-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
                    }
                    List<TaskSubmission> bucket = ctx.getSubmissionsByTask().get(sub.getTaskId());
                    if (bucket == null) {
                        bucket = new ArrayList<>();
                        ctx.getSubmissionsByTask().put(sub.getTaskId(), bucket);
                    }
                    bucket.add(copied);
                }
            }
            for (Map.Entry<String, List<TaskSubmission>> entry : ctx.getSubmissionsByTask().entrySet()) {
                LiveTask lt = ctx.getTasksById().get(entry.getKey());
                if (lt != null) {
                    lt.setSubmissionCount(entry.getValue().size());
                }
                if (!entry.getValue().isEmpty()) {
                    ctx.syncTaskSubmissionsToRepo(entry.getKey(), entry.getValue());
                }
            }

            ctx.getCompletedSubmissionsByParticipant().putAll(persisted.getCompletedSubmissionsByParticipant());
            if (ctx.getCompletedSubmissionsByParticipant().isEmpty()) {
                for (List<TaskSubmission> bucket : ctx.getSubmissionsByTask().values()) {
                    for (TaskSubmission sub : bucket) {
                        Integer prev = ctx.getCompletedSubmissionsByParticipant().get(sub.getParticipantId());
                        ctx.getCompletedSubmissionsByParticipant().put(
                                sub.getParticipantId(),
                                Integer.valueOf(prev == null ? 1 : prev.intValue() + 1)
                        );
                    }
                }
            }

            String savedAlgo = persisted.getActiveAlgorithm();
            if (savedAlgo != null && !savedAlgo.trim().isEmpty()
                    && kernel.getRegisteredAlgorithms().contains(savedAlgo.trim())) {
                kernel.algoSelect(savedAlgo.trim());
            }

            if (fieldDeploymentService != null) {
                fieldDeploymentService.restoreFieldData(
                        persisted.getMediaItems(),
                        persisted.getTrajectories()
                );
            }

            LOGGER.info(
                    "Recovered CrowdOS runtime state: {} tasks, {} participants, {} assignments, activeAlgorithm={}",
                    ctx.getTasksById().size(),
                    ctx.getParticipantsById().size(),
                    ctx.getAssignments().size(),
                    kernel.getActiveAlgorithm()
            );
        } finally {
            ctx.getLock().writeLock().unlock();
        }
    }

    private static List<String> computeSafeTopologicalTaskOrder(Map<String, LiveTaskView> taskById) {
        Map<String, Integer> inDegree = new LinkedHashMap<>();
        Map<String, List<String>> dependents = new LinkedHashMap<>();
        for (String id : taskById.keySet()) {
            inDegree.put(id, Integer.valueOf(0));
            dependents.put(id, new ArrayList<String>());
        }
        for (LiveTaskView view : taskById.values()) {
            Set<String> seen = new LinkedHashSet<>();
            for (String depId : view.getDependencyTaskIds()) {
                if (taskById.containsKey(depId) && !view.getId().equals(depId) && seen.add(depId)) {
                    dependents.get(depId).add(view.getId());
                    inDegree.put(view.getId(), Integer.valueOf(inDegree.get(view.getId()).intValue() + 1));
                }
            }
        }
        List<String> queue = new ArrayList<>();
        for (Map.Entry<String, Integer> e : inDegree.entrySet()) {
            if (e.getValue().intValue() == 0) {
                queue.add(e.getKey());
            }
        }
        List<String> order = new ArrayList<>(taskById.size());
        int idx = 0;
        while (idx < queue.size()) {
            String cur = queue.get(idx++);
            order.add(cur);
            for (String next : dependents.get(cur)) {
                int deg = inDegree.get(next).intValue() - 1;
                inDegree.put(next, Integer.valueOf(deg));
                if (deg == 0) {
                    queue.add(next);
                }
            }
        }
        if (order.size() < taskById.size()) {
            Set<String> added = new HashSet<>(order);
            for (String id : taskById.keySet()) {
                if (!added.contains(id)) {
                    order.add(id);
                }
            }
        }
        return order;
    }
}
