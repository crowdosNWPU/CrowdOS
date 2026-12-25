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
package cn.crowdos.server.service.domain;

import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SubmissionReviewStatus;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.server.service.LiveParticipant;
import cn.crowdos.server.service.LiveTask;

import java.util.ArrayList;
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
 * Cohesive domain helper for CrowdOS v1.8.0 Field-to-Dataset QA and financial workflows:
 * <ul>
 *   <li>Normalized 2D bounding-box annotations on task submissions;</li>
 *   <li>Worker appeal submission and admin/reviewer appeal resolution;</li>
 *   <li>Atomic payout batch freezing guaranteeing zero double-payout across submissions.</li>
 * </ul>
 */
final class SubmissionAnnotationAndAppealSupport {

    private static final int MAX_ANNOTATIONS_PER_SUBMISSION = 500;
    private static final double MAX_BOUNDED_REWARD_POOL = 1.0e12;
    private static final int APPEAL_CREDIBILITY_RESTORE_DELTA = 10;

    private final LiveRuntimeContext ctx;
    private final CampaignAndArchiveDelegate campaignDelegate;

    SubmissionAnnotationAndAppealSupport(
            LiveRuntimeContext ctx,
            CampaignAndArchiveDelegate campaignDelegate) {
        this.ctx = ctx;
        this.campaignDelegate = campaignDelegate;
    }

    TaskSubmission saveSubmissionAnnotations(
            String taskId,
            String submissionId,
            V18Models.SaveAnnotationsRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("SaveAnnotationsRequest must not be null");
        }
        if (submissionId == null || submissionId.trim().isEmpty()) {
            throw new NoSuchElementException("Submission not found: " + submissionId);
        }
        List<V18Models.AnnotationBox> rawBoxes = request.getAnnotations() == null
                ? new ArrayList<>()
                : request.getAnnotations();
        if (rawBoxes.size() > MAX_ANNOTATIONS_PER_SUBMISSION) {
            throw new IllegalArgumentException(
                    "Too many annotations (" + rawBoxes.size() + "); maximum allowed is "
                            + MAX_ANNOTATIONS_PER_SUBMISSION
            );
        }

        String reviewer = (request.getReviewer() != null && !request.getReviewer().trim().isEmpty())
                ? request.getReviewer().trim()
                : "reviewer";
        long now = System.currentTimeMillis();

        List<Map<String, Object>> normalizedMaps = new ArrayList<>(rawBoxes.size());
        Set<String> uniqueLabels = new LinkedHashSet<>();
        for (V18Models.AnnotationBox raw : rawBoxes) {
            if (raw == null) {
                continue;
            }
            String label = raw.getLabel() == null ? "" : raw.getLabel().trim();
            if (label.isEmpty()) {
                throw new IllegalArgumentException("Annotation box label must not be blank");
            }
            double rawX = raw.getX();
            double rawY = raw.getY();
            double rawW = raw.getWidth();
            double rawH = raw.getHeight();
            if (!Double.isFinite(rawX) || !Double.isFinite(rawY)
                    || !Double.isFinite(rawW) || !Double.isFinite(rawH)) {
                throw new IllegalArgumentException("Annotation box coordinates must be finite");
            }
            if (rawW <= 0.0 || rawH <= 0.0) {
                throw new IllegalArgumentException("Annotation box width and height must be > 0");
            }

            double clampedX = clamp01(rawX);
            double clampedY = clamp01(rawY);
            if (clampedX >= 1.0 || clampedY >= 1.0) {
                throw new IllegalArgumentException("Annotation box x and y must be < 1.0");
            }
            double clampedW = Math.min(clamp01(rawW), 1.0 - clampedX);
            double clampedH = Math.min(clamp01(rawH), 1.0 - clampedY);
            if (clampedW <= 0.0 || clampedH <= 0.0) {
                throw new IllegalArgumentException("Clamped annotation box width and height must be > 0");
            }

            V18Models.AnnotationBox normalized = new V18Models.AnnotationBox();
            String boxId = (raw.getId() != null && !raw.getId().trim().isEmpty())
                    ? raw.getId().trim()
                    : "BOX-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
            normalized.setId(boxId);
            normalized.setLabel(label);
            normalized.setX(clampedX);
            normalized.setY(clampedY);
            normalized.setWidth(clampedW);
            normalized.setHeight(clampedH);
            if (raw.getConfidence() != null && Double.isFinite(raw.getConfidence().doubleValue())) {
                normalized.setConfidence(Double.valueOf(clamp01(raw.getConfidence().doubleValue())));
            }
            String annotatedBy = (raw.getAnnotatedBy() != null && !raw.getAnnotatedBy().trim().isEmpty())
                    ? raw.getAnnotatedBy().trim()
                    : reviewer;
            normalized.setAnnotatedBy(annotatedBy);
            long annotatedAt = (raw.getAnnotatedAt() != null && raw.getAnnotatedAt().longValue() > 0L)
                    ? raw.getAnnotatedAt().longValue()
                    : now;
            normalized.setAnnotatedAt(Long.valueOf(annotatedAt));

            normalizedMaps.add(normalized.toMap());
            uniqueLabels.add(label);
        }

        String targetSubId = submissionId.trim();
        TaskSubmission updatedCopy;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            List<TaskSubmission> subs = ctx.getSubmissionsByTask().get(task.getId());
            TaskSubmission target = findSubmissionOrThrow(task.getId(), targetSubId, subs);

            target.setAnnotations(normalizedMaps);
            ctx.syncTaskSubmissionsToRepo(task.getId(), subs);
            ctx.persistLocked();
            updatedCopy = LiveRuntimeContext.copySubmission(target);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("submissionId", targetSubId);
            data.put("participantId", target.getParticipantId());
            data.put("annotationCount", Integer.valueOf(normalizedMaps.size()));
            data.put("labels", new ArrayList<>(uniqueLabels));
            data.put("reviewer", reviewer);
            events.add(LiveRuntimeContext.buildEvent(
                    "SUBMISSION_ANNOTATED",
                    "Saved " + normalizedMaps.size() + " 2D annotation(s) on submission "
                            + targetSubId + " for task " + task.getId(),
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return updatedCopy;
    }

    TaskSubmission submitAppeal(
            String taskId,
            String submissionId,
            V18Models.SubmitAppealRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("SubmitAppealRequest must not be null");
        }
        String reason = request.getReason() == null ? "" : request.getReason().trim();
        if (reason.isEmpty()) {
            throw new IllegalArgumentException("Appeal reason must not be blank");
        }
        if (submissionId == null || submissionId.trim().isEmpty()) {
            throw new NoSuchElementException("Submission not found: " + submissionId);
        }

        String requestedPid = (request.getParticipantId() == null || request.getParticipantId().trim().isEmpty())
                ? null
                : request.getParticipantId().trim();
        String targetSubId = submissionId.trim();
        long now = System.currentTimeMillis();

        TaskSubmission updatedCopy;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            List<TaskSubmission> subs = ctx.getSubmissionsByTask().get(task.getId());
            TaskSubmission target = findSubmissionOrThrow(task.getId(), targetSubId, subs);

            if (requestedPid != null && !requestedPid.equals(target.getParticipantId())) {
                throw new IllegalArgumentException(
                        "Submission " + targetSubId + " does not belong to participant " + requestedPid
                );
            }
            if (!SubmissionReviewStatus.REJECTED.name().equalsIgnoreCase(target.getReviewStatus())) {
                throw new IllegalArgumentException(
                        "Only REJECTED submissions can be appealed (current status: "
                                + target.getReviewStatus() + ")"
                );
            }
            String currentAppeal = target.getAppealStatus();
            if (V18Models.APPEAL_PENDING.equalsIgnoreCase(currentAppeal)
                    || V18Models.APPEAL_UPHELD.equalsIgnoreCase(currentAppeal)) {
                throw new IllegalArgumentException(
                        "Submission " + targetSubId + " already has appeal status " + currentAppeal
                );
            }

            target.setAppealStatus(V18Models.APPEAL_PENDING);
            target.setAppealReason(reason);
            target.setAppealedAt(Long.valueOf(now));
            target.setAppealResolutionNote(null);
            target.setAppealResolvedAt(null);
            target.setAppealResolvedBy(null);

            ctx.syncTaskSubmissionsToRepo(task.getId(), subs);
            ctx.persistLocked();
            updatedCopy = LiveRuntimeContext.copySubmission(target);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("submissionId", targetSubId);
            data.put("participantId", target.getParticipantId());
            data.put("appealStatus", target.getAppealStatus());
            data.put("appealReason", reason);
            data.put("appealedAt", Long.valueOf(now));
            events.add(LiveRuntimeContext.buildEvent(
                    "SUBMISSION_APPEALED",
                    "Worker " + target.getParticipantId() + " appealed rejected submission "
                            + targetSubId + " for task " + task.getId(),
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return updatedCopy;
    }

    TaskSubmission resolveAppeal(
            String taskId,
            String submissionId,
            V18Models.ResolveAppealRequest request) {
        if (request == null || request.getDecision() == null || request.getDecision().trim().isEmpty()) {
            throw new IllegalArgumentException("Appeal resolution decision (UPHOLD or DENY) must not be blank");
        }
        String rawDecision = request.getDecision().trim().toUpperCase(Locale.ROOT);
        final boolean uphold;
        if ("UPHOLD".equals(rawDecision) || "UPHELD".equals(rawDecision)) {
            uphold = true;
        } else if ("DENY".equals(rawDecision) || "DENIED".equals(rawDecision)) {
            uphold = false;
        } else {
            throw new IllegalArgumentException(
                    "Invalid appeal resolution decision '" + request.getDecision()
                            + "'. Expected UPHOLD or DENY."
            );
        }
        if (submissionId == null || submissionId.trim().isEmpty()) {
            throw new NoSuchElementException("Submission not found: " + submissionId);
        }

        String reviewer = (request.getReviewer() != null && !request.getReviewer().trim().isEmpty())
                ? request.getReviewer().trim()
                : "admin";
        String note = (request.getNote() != null && !request.getNote().trim().isEmpty())
                ? request.getNote().trim()
                : null;
        boolean restoreCredibility = request.getRestoreCredibility() == null
                || request.getRestoreCredibility().booleanValue();
        String targetSubId = submissionId.trim();
        long now = System.currentTimeMillis();

        TaskSubmission updatedCopy;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            List<TaskSubmission> subs = ctx.getSubmissionsByTask().get(task.getId());
            TaskSubmission target = findSubmissionOrThrow(task.getId(), targetSubId, subs);

            if (!V18Models.APPEAL_PENDING.equalsIgnoreCase(target.getAppealStatus())) {
                throw new IllegalArgumentException(
                        "Submission " + targetSubId + " does not have a pending appeal (status: "
                                + target.getAppealStatus() + ")"
                );
            }

            target.setAppealResolutionNote(note);
            target.setAppealResolvedAt(Long.valueOf(now));
            target.setAppealResolvedBy(reviewer);

            boolean credibilityRestored = false;
            if (uphold) {
                target.setAppealStatus(V18Models.APPEAL_UPHELD);
                target.setReviewStatus(SubmissionReviewStatus.APPROVED.name());
                target.setReviewedBy(reviewer);
                target.setReviewedAt(Long.valueOf(now));
                if (note != null) {
                    target.setReviewReason("Appeal upheld: " + note);
                }

                LiveParticipant participant = ctx.getParticipantsById().get(target.getParticipantId());
                if (participant != null) {
                    if (restoreCredibility) {
                        int nextCred = LiveParticipant.clampCredibility(
                                participant.getCredibility() + APPEAL_CREDIBILITY_RESTORE_DELTA
                        );
                        participant.setCredibility(nextCred);
                        credibilityRestored = true;
                        CredibilityBasedIncentive incentive = ctx.extractKernelIncentive();
                        if (incentive != null) {
                            if (participant.isTrusted()) {
                                incentive.addTrustedParticipant(participant);
                            } else {
                                incentive.removeTrustedParticipant(participant);
                            }
                        }
                    }
                    participant.touchActive();
                    campaignDelegate.updateWorkerProfileAndTierLocked(
                            participant,
                            0,
                            1,
                            -1,
                            0,
                            0,
                            events
                    );
                }
            } else {
                target.setAppealStatus(V18Models.APPEAL_DENIED);
                target.setReviewStatus(SubmissionReviewStatus.REJECTED.name());
            }

            ctx.syncTaskSubmissionsToRepo(task.getId(), subs);
            ctx.persistLocked();
            updatedCopy = LiveRuntimeContext.copySubmission(target);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("submissionId", targetSubId);
            data.put("participantId", target.getParticipantId());
            data.put("decision", uphold ? "UPHOLD" : "DENY");
            data.put("appealStatus", target.getAppealStatus());
            data.put("reviewStatus", target.getReviewStatus());
            data.put("reviewer", reviewer);
            data.put("note", note);
            data.put("credibilityRestored", Boolean.valueOf(credibilityRestored));
            events.add(LiveRuntimeContext.buildEvent(
                    "APPEAL_RESOLVED",
                    "Resolved appeal on submission " + targetSubId + " ("
                            + (uphold ? "UPHOLD" : "DENY") + ") for task " + task.getId(),
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return updatedCopy;
    }

    V18Models.PayoutBatchRecord freezePayoutBatch(V18Models.CreatePayoutBatchRequest request) {
        V18Models.CreatePayoutBatchRequest effective = request != null
                ? request
                : new V18Models.CreatePayoutBatchRequest();
        String requestedWorkspace = (effective.getWorkspaceId() == null || effective.getWorkspaceId().trim().isEmpty())
                ? V16Models.DEFAULT_WORKSPACE_ID
                : effective.getWorkspaceId().trim();
        String createdBy = (effective.getCreatedBy() != null && !effective.getCreatedBy().trim().isEmpty())
                ? effective.getCreatedBy().trim()
                : "admin";
        String notes = (effective.getNotes() != null && !effective.getNotes().trim().isEmpty())
                ? effective.getNotes().trim()
                : null;

        V18Models.PayoutBatchRecord savedRecord;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            campaignDelegate.ensureActiveCampaignInitializedLocked();
            long now = System.currentTimeMillis();
            String batchId = "PAY-"
                    + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
            String title = (effective.getTitle() != null && !effective.getTitle().trim().isEmpty())
                    ? effective.getTitle().trim()
                    : ("Payout Batch " + batchId);

            List<EligiblePayoutEntry> eligibleEntries = new ArrayList<>();
            Set<String> touchedTaskIds = new LinkedHashSet<>();

            for (LiveTask task : ctx.getTasksById().values()) {
                if (!LiveRuntimeContext.matchesWorkspace(task.getWorkspaceId(), requestedWorkspace)) {
                    continue;
                }
                List<TaskSubmission> subs = ctx.getSubmissionsByTask().get(task.getId());
                if (subs == null || subs.isEmpty()) {
                    continue;
                }

                int totalApprovedForTask = 0;
                List<TaskSubmission> unpaidApproved = new ArrayList<>();
                for (TaskSubmission sub : subs) {
                    if (sub == null || sub.getParticipantId() == null) {
                        continue;
                    }
                    if (!SubmissionReviewStatus.APPROVED.name().equalsIgnoreCase(sub.getReviewStatus())) {
                        continue;
                    }
                    totalApprovedForTask++;
                    if (sub.getPayoutBatchId() == null || sub.getPayoutBatchId().trim().isEmpty()) {
                        unpaidApproved.add(sub);
                    }
                }
                if (unpaidApproved.isEmpty() || totalApprovedForTask <= 0) {
                    continue;
                }

                double rawPool = task.getRewardPool();
                double boundedPool = (Double.isFinite(rawPool) && rawPool > 0.0)
                        ? Math.min(rawPool, MAX_BOUNDED_REWARD_POOL)
                        : 0.0;
                double sharePerSubmission = round2(boundedPool / (double) totalApprovedForTask);

                for (TaskSubmission sub : unpaidApproved) {
                    eligibleEntries.add(new EligiblePayoutEntry(task.getId(), sub, sharePerSubmission));
                }
                touchedTaskIds.add(task.getId());
            }

            if (eligibleEntries.isEmpty()) {
                throw new IllegalArgumentException("当前工作空间没有可冻结的未结算已通过提交");
            }

            Map<String, MutablePayoutAccumulator> byParticipant = new LinkedHashMap<>();
            for (EligiblePayoutEntry entry : eligibleEntries) {
                entry.submission.setPayoutBatchId(batchId);
                String pid = entry.submission.getParticipantId();
                MutablePayoutAccumulator acc = byParticipant.get(pid);
                if (acc == null) {
                    LiveParticipant liveParticipant = ctx.getParticipantsById().get(pid);
                    String displayName = pid;
                    String workerTier = V16Models.WorkerTier.TRAINEE.name();
                    if (liveParticipant != null) {
                        if (liveParticipant.getName() != null && !liveParticipant.getName().trim().isEmpty()) {
                            displayName = liveParticipant.getName().trim();
                        }
                        workerTier = liveParticipant.getWorkerTier();
                    } else {
                        Optional<WorkerProfileResponse> prof = ctx.getStateStore().findWorkerProfile(pid);
                        if (prof.isPresent()) {
                            if (prof.get().getDisplayName() != null && !prof.get().getDisplayName().trim().isEmpty()) {
                                displayName = prof.get().getDisplayName().trim();
                            }
                            workerTier = prof.get().getWorkerTier();
                        }
                    }
                    acc = new MutablePayoutAccumulator(pid, displayName, workerTier);
                    byParticipant.put(pid, acc);
                }
                acc.taskIds.add(entry.taskId);
                String subId = entry.submission.getSubmissionId() != null
                        ? entry.submission.getSubmissionId()
                        : ("SUB-" + acc.submissionIds.size());
                acc.submissionIds.add(subId);
                acc.totalReward = round2(acc.totalReward + entry.rewardShare);
            }

            List<V18Models.PayoutBatchItem> items = new ArrayList<>(byParticipant.size());
            double grandTotal = 0.0;
            for (MutablePayoutAccumulator acc : byParticipant.values()) {
                V18Models.PayoutBatchItem item = new V18Models.PayoutBatchItem();
                item.setParticipantId(acc.participantId);
                item.setDisplayName(acc.displayName);
                item.setWorkerTier(acc.workerTier);
                item.setApprovedCount(acc.submissionIds.size());
                item.setTaskIds(new ArrayList<>(acc.taskIds));
                item.setSubmissionIds(new ArrayList<>(acc.submissionIds));
                item.setTotalReward(round2(acc.totalReward));
                items.add(item);
                grandTotal = round2(grandTotal + item.getTotalReward());
            }

            V18Models.PayoutBatchRecord record = new V18Models.PayoutBatchRecord();
            record.setBatchId(batchId);
            record.setWorkspaceId(requestedWorkspace);
            record.setCampaignId(ctx.getActiveCampaign() != null ? ctx.getActiveCampaign().getCampaignId() : null);
            record.setTitle(title);
            record.setNotes(notes);
            record.setStatus(V18Models.PAYOUT_STATUS_LOCKED);
            record.setCreatedBy(createdBy);
            record.setCreatedAt(now);
            record.setWorkerCount(items.size());
            record.setSubmissionCount(eligibleEntries.size());
            record.setTotalAmount(round2(grandTotal));
            record.setItems(items);

            for (String tid : touchedTaskIds) {
                List<TaskSubmission> subs = ctx.getSubmissionsByTask().get(tid);
                if (subs != null) {
                    ctx.syncTaskSubmissionsToRepo(tid, subs);
                }
            }
            ctx.getStateStore().savePayoutBatch(record);
            ctx.persistLocked();
            savedRecord = new V18Models.PayoutBatchRecord(record);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("batchId", record.getBatchId());
            data.put("workspaceId", record.getWorkspaceId());
            data.put("campaignId", record.getCampaignId());
            data.put("status", record.getStatus());
            data.put("workerCount", Integer.valueOf(record.getWorkerCount()));
            data.put("submissionCount", Integer.valueOf(record.getSubmissionCount()));
            data.put("totalAmount", Double.valueOf(record.getTotalAmount()));
            data.put("createdBy", record.getCreatedBy());
            events.add(LiveRuntimeContext.buildEvent(
                    "PAYOUT_BATCH_CREATED",
                    "Created locked payout batch " + record.getBatchId() + " ("
                            + record.getSubmissionCount() + " submission(s), CNY "
                            + String.format(Locale.ROOT, "%.2f", record.getTotalAmount()) + ")",
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return savedRecord;
    }

    private static TaskSubmission findSubmissionOrThrow(
            String taskId,
            String submissionId,
            List<TaskSubmission> subs) {
        if (subs != null) {
            for (TaskSubmission s : subs) {
                if (s != null && submissionId.equals(s.getSubmissionId())) {
                    return s;
                }
            }
        }
        throw new NoSuchElementException("Submission not found: " + submissionId + " for task " + taskId);
    }

    private static double clamp01(double v) {
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static double round2(double v) {
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        double bounded = Math.max(-MAX_BOUNDED_REWARD_POOL, Math.min(MAX_BOUNDED_REWARD_POOL, v));
        return Math.round(bounded * 100.0) / 100.0;
    }

    private static final class EligiblePayoutEntry {
        final String taskId;
        final TaskSubmission submission;
        final double rewardShare;

        EligiblePayoutEntry(String taskId, TaskSubmission submission, double rewardShare) {
            this.taskId = taskId;
            this.submission = submission;
            this.rewardShare = rewardShare;
        }
    }

    private static final class MutablePayoutAccumulator {
        final String participantId;
        final String displayName;
        final String workerTier;
        final Set<String> taskIds = new LinkedHashSet<>();
        final List<String> submissionIds = new ArrayList<>();
        double totalReward;

        MutablePayoutAccumulator(String participantId, String displayName, String workerTier) {
            this.participantId = participantId;
            this.displayName = displayName;
            this.workerTier = workerTier;
        }
    }
}
