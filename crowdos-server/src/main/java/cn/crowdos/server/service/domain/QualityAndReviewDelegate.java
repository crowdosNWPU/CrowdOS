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
import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.dataservice.repository.SubmissionRepository;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.model.BatchReviewModels;
import cn.crowdos.server.model.CloseTaskRequest;
import cn.crowdos.server.model.EvaluateTaskRequest;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SettleTaskRequest;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.SubmissionReviewRequest;
import cn.crowdos.server.model.SubmissionReviewStatus;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.model.VerificationMode;
import cn.crowdos.server.model.VlmReviewModels;
import cn.crowdos.server.service.FieldDeploymentService;
import cn.crowdos.server.service.FormTemplateService;
import cn.crowdos.server.service.GeoUtils;
import cn.crowdos.server.service.ImageAntiCheatAnalyzer;
import cn.crowdos.server.service.LiveParticipant;
import cn.crowdos.server.service.LiveTask;
import cn.crowdos.server.service.VlmVisualReviewService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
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
 * Domain delegate managing data submissions (with anti-cheat forensics, Gold Standard grading,
 * VLM auto-review hooks), TRO quality evaluation &amp; preview, manual/batch submission reviews,
 * task settlement &amp; reward distribution, closing, and IRM verified data reuse.
 */
public class QualityAndReviewDelegate {

    private static final Logger LOGGER = LoggerFactory.getLogger(QualityAndReviewDelegate.class);

    private final LiveRuntimeContext ctx;
    private final CampaignAndArchiveDelegate campaignDelegate;
    private final SubmissionVerificationSupport verificationSupport;
    private final SubmissionAnnotationAndAppealSupport annotationAndAppealSupport;

    public QualityAndReviewDelegate(
            LiveRuntimeContext ctx,
            CampaignAndArchiveDelegate campaignDelegate,
            SubmissionVerificationSupport verificationSupport) {
        this.ctx = ctx;
        this.campaignDelegate = campaignDelegate;
        this.verificationSupport = verificationSupport;
        this.annotationAndAppealSupport = new SubmissionAnnotationAndAppealSupport(ctx, campaignDelegate);
    }

    public SubmissionAckResponse submitData(String taskId, SubmitDataRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("SubmitDataRequest must not be null");
        }
        if (request.getParticipantId() == null || request.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        boolean hasMedia = (request.getMediaId() != null && !request.getMediaId().trim().isEmpty())
                || (request.getMediaIds() != null && !request.getMediaIds().isEmpty());
        boolean hasFormAnswers = request.getFormAnswers() != null && !request.getFormAnswers().isEmpty();
        boolean hasSensorReadings = request.getSensorReadings() != null && !request.getSensorReadings().isEmpty();
        if (request.getNumericValue() == null
                && (request.getCategoryValue() == null || request.getCategoryValue().trim().isEmpty())
                && (request.getPayload() == null || request.getPayload().trim().isEmpty())
                && !hasMedia
                && !hasFormAnswers
                && !hasSensorReadings) {
            throw new IllegalArgumentException(
                    "Submission must provide numericValue, categoryValue, payload, mediaId(s), formAnswers, or sensorReadings"
            );
        }

        SubmissionAckResponse ack;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            ack = submitDataLocked(taskId, request, events);
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        VlmVisualReviewService vlmVisualReviewService = ctx.getVlmVisualReviewService();
        if (vlmVisualReviewService != null
                && vlmVisualReviewService.isAutoReviewEnabled()
                && ack != null
                && ack.getSubmission() != null
                && ack.getSubmission().getSubmissionId() != null) {
            try {
                VlmReviewModels.AiReviewResult aiRes = runAiPreReview(
                        taskId,
                        ack.getSubmission().getSubmissionId()
                );
                ack.getSubmission().setAiReviewStatus(aiRes.getAiReviewStatus());
                ack.getSubmission().setAiReviewScore(Double.valueOf(aiRes.getAiReviewScore()));
                ack.getSubmission().setAiReviewSummary(aiRes.getAiReviewSummary());
                ack.getSubmission().setAiReviewIssues(aiRes.getIssues());
            } catch (RuntimeException ex) {
                String safeTaskId = taskId == null ? "" : taskId.replace('\r', '_').replace('\n', '_');
                String safeMsg = ex.getMessage() == null ? "" : ex.getMessage().replace('\r', '_').replace('\n', '_');
                LOGGER.warn("Auto AI pre-review skipped for task {}: {}", safeTaskId, safeMsg);
            }
        }
        return ack;
    }

    public SubmissionAckResponse submitDataLocked(
            String taskId,
            SubmitDataRequest request,
            List<ServerEventPayload> events) {
        LiveTask task = ctx.requireTaskLocked(taskId);
        if ("CLOSED".equals(task.getLiveStatus())) {
            throw new IllegalStateException("Cannot submit data to closed task: " + task.getId());
        }
        LiveParticipant participant = ctx.requireParticipantLocked(request.getParticipantId());

        if (request.getNumericValue() != null && !Double.isFinite(request.getNumericValue().doubleValue())) {
            throw new IllegalArgumentException("numericValue must be finite");
        }

        double submittedX = participant.getX();
        double submittedY = participant.getY();
        Double submittedLat = request.getSubmittedLat();
        Double submittedLng = request.getSubmittedLng();
        if (request.getSubmittedX() != null && request.getSubmittedY() != null) {
            double rx = request.getSubmittedX().doubleValue();
            double ry = request.getSubmittedY().doubleValue();
            if (!Double.isFinite(rx) || !Double.isFinite(ry)) {
                throw new IllegalArgumentException("submittedX and submittedY must be finite");
            }
            submittedX = rx;
            submittedY = ry;
        } else if (submittedLat != null && submittedLng != null) {
            double lat = submittedLat.doubleValue();
            double lng = submittedLng.doubleValue();
            if (!Double.isFinite(lat) || !Double.isFinite(lng)
                    || lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
                throw new IllegalArgumentException(
                        "submittedLat/submittedLng out of valid GPS range: " + lat + ", " + lng
                );
            }
            double[] mapped = ctx.mapGpsToCampusCanvas(lat, lng);
            if (mapped != null) {
                submittedX = mapped[0];
                submittedY = mapped[1];
            }
        }
        double distanceToTask = LiveRuntimeContext.round4(new Coordinate(submittedX, submittedY).distanceTo(task.getLocation()));
        boolean distanceWarning = distanceToTask > task.getRadius();

        List<String> allRequestedMediaIds = new ArrayList<>();
        if (request.getMediaId() != null && !request.getMediaId().trim().isEmpty()) {
            allRequestedMediaIds.add(request.getMediaId().trim());
        }
        if (request.getMediaIds() != null) {
            for (String mid : request.getMediaIds()) {
                if (mid != null && !mid.trim().isEmpty() && !allRequestedMediaIds.contains(mid.trim())) {
                    allRequestedMediaIds.add(mid.trim());
                }
            }
        }

        FieldDeploymentService fieldDeploymentService = ctx.getFieldDeploymentService();
        List<MediaItemView> attachedMediaList = new ArrayList<>();
        if (!allRequestedMediaIds.isEmpty()) {
            if (fieldDeploymentService == null) {
                throw new IllegalStateException("FieldDeploymentService is not available for media attachments");
            }
            for (String mid : allRequestedMediaIds) {
                attachedMediaList.add(fieldDeploymentService.attachMediaToTask(
                        mid,
                        task.getId(),
                        participant.getId()
                ));
            }
        }
        MediaItemView attachedMedia = attachedMediaList.isEmpty() ? null : attachedMediaList.get(0);

        Double effectiveLat = submittedLat;
        Double effectiveLng = submittedLng;
        if (!GeoUtils.isValidLatLng(effectiveLat, effectiveLng) && attachedMedia != null
                && GeoUtils.isValidLatLng(attachedMedia.getExifLat(), attachedMedia.getExifLng())) {
            effectiveLat = attachedMedia.getExifLat();
            effectiveLng = attachedMedia.getExifLng();
        }
        if (!GeoUtils.isValidLatLng(effectiveLat, effectiveLng)
                && GeoUtils.isValidLatLng(participant.getLatitude(), participant.getLongitude())) {
            effectiveLat = participant.getLatitude();
            effectiveLng = participant.getLongitude();
        }

        List<String> antiCheatFlags = new ArrayList<>();
        Double distanceMeters = null;
        if (GeoUtils.isValidLatLng(task.getLatitude(), task.getLongitude())
                && GeoUtils.isValidLatLng(effectiveLat, effectiveLng)) {
            double meters = GeoUtils.round2(GeoUtils.haversineMeters(
                    task.getLatitude().doubleValue(),
                    task.getLongitude().doubleValue(),
                    effectiveLat.doubleValue(),
                    effectiveLng.doubleValue()
            ));
            distanceMeters = Double.valueOf(meters);
            double fence = GeoUtils.normalizeGeofenceMeters(task.getGeofenceMeters());
            distanceWarning = meters > fence;
            if (distanceWarning) {
                antiCheatFlags.add("OUT_OF_GEOFENCE");
            }
            distanceToTask = meters;
        } else if (distanceWarning) {
            antiCheatFlags.add("OUT_OF_GEOFENCE");
        }

        String duplicateMediaId = null;
        String duplicateTaskId = null;
        Long exifTakenAt = request.getClientTakenAt();
        String exifDevice = null;
        String exifSource = GeoUtils.isValidLatLng(effectiveLat, effectiveLng)
                ? ImageAntiCheatAnalyzer.EXIF_SOURCE_BROWSER_GPS_ONLY
                : ImageAntiCheatAnalyzer.EXIF_SOURCE_NONE;

        for (MediaItemView m : attachedMediaList) {
            if (m.getDuplicateOfMediaId() != null && duplicateMediaId == null) {
                duplicateMediaId = m.getDuplicateOfMediaId();
                duplicateTaskId = m.getDuplicateOfTaskId();
            } else if (duplicateMediaId == null && m.getSha256() != null && !m.getSha256().isEmpty()) {
                Optional<MediaItemView> dup = ctx.getStateStore().findFirstMediaBySha256(m.getSha256(), m.getId());
                if (dup.isPresent()) {
                    duplicateMediaId = dup.get().getId();
                    duplicateTaskId = dup.get().getTaskId();
                }
            }
            if (m.getExifTakenAt() != null && exifTakenAt == null) {
                exifTakenAt = m.getExifTakenAt();
            }
            if (m.getExifDevice() != null && exifDevice == null) {
                exifDevice = m.getExifDevice();
            }
            if (m.getExifSource() != null && !ImageAntiCheatAnalyzer.EXIF_SOURCE_NONE.equals(m.getExifSource())) {
                exifSource = m.getExifSource();
            }
        }
        if (duplicateMediaId != null) {
            antiCheatFlags.add("DUPLICATE_IMAGE");
        }

        long now = System.currentTimeMillis();
        boolean stalePhotoWarning = false;
        if (exifTakenAt != null && exifTakenAt.longValue() > 0L) {
            long taken = exifTakenAt.longValue();
            boolean predatesTask = task.getCreatedAt() > 0L && taken < (task.getCreatedAt() - 3_600_000L);
            boolean olderThanDay = (now - taken) > 86_400_000L;
            if (predatesTask || olderThanDay) {
                stalePhotoWarning = true;
                antiCheatFlags.add("STALE_PHOTO");
            }
        }

        String effectiveCategory = request.getCategoryValue();
        Double effectiveNumeric = request.getNumericValue();
        String effectivePayload = request.getPayload();

        FormTemplateService formTemplateService = ctx.getFormTemplateService();
        FormTemplate effectiveFormSchema = task.getFormSchema();
        if (effectiveFormSchema == null && task.getFormTemplateId() != null && formTemplateService != null) {
            effectiveFormSchema = formTemplateService.findTemplate(task.getFormTemplateId()).orElse(null);
        }
        if (effectiveFormSchema != null && request.getFormAnswers() != null) {
            SubmissionVerificationSupport.validateVisibleRequiredFormFields(
                    effectiveFormSchema,
                    request.getFormAnswers(),
                    allRequestedMediaIds,
                    effectiveLat,
                    effectiveLng
            );
        }

        if (request.getFormAnswers() != null && !request.getFormAnswers().isEmpty()) {
            for (Map.Entry<String, Object> entry : request.getFormAnswers().entrySet()) {
                Object val = entry.getValue();
                if (val == null) {
                    continue;
                }
                if (effectiveNumeric == null && val instanceof Number) {
                    double nv = ((Number) val).doubleValue();
                    if (Double.isFinite(nv)) {
                        effectiveNumeric = Double.valueOf(nv);
                    }
                } else if ((effectiveCategory == null || effectiveCategory.trim().isEmpty())
                        && val instanceof String && !((String) val).trim().isEmpty()) {
                    effectiveCategory = ((String) val).trim();
                }
            }
            if (effectivePayload == null || effectivePayload.trim().isEmpty()) {
                effectivePayload = "form:" + request.getFormAnswers().size() + " fields";
            }
        }
        if ((effectivePayload == null || effectivePayload.trim().isEmpty())
                && effectiveNumeric == null
                && (effectiveCategory == null || effectiveCategory.trim().isEmpty())
                && attachedMedia != null) {
            effectivePayload = "media:" + attachedMedia.getId();
        }
        if ((effectivePayload == null || effectivePayload.trim().isEmpty())
                && effectiveNumeric == null
                && (effectiveCategory == null || effectiveCategory.trim().isEmpty())
                && request.getSensorReadings() != null && !request.getSensorReadings().isEmpty()) {
            effectivePayload = "sensors:" + request.getSensorReadings().size() + " readings";
        }

        String submissionId = "SUB-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        TaskSubmission submission = new TaskSubmission(
                task.getId(),
                participant.getId(),
                effectiveNumeric,
                effectiveCategory,
                effectivePayload,
                now
        );
        submission.setSubmissionId(submissionId);
        submission.setMediaId(attachedMedia != null ? attachedMedia.getId() : null);
        if (!allRequestedMediaIds.isEmpty()) {
            submission.setMediaIds(allRequestedMediaIds);
        }
        if (request.getFormAnswers() != null && !request.getFormAnswers().isEmpty()) {
            submission.setFormAnswers(request.getFormAnswers());
        }
        if (request.getSensorReadings() != null && !request.getSensorReadings().isEmpty()) {
            submission.setSensorReadings(request.getSensorReadings());
        }
        if (request.getReusedFromSubmissionId() != null && !request.getReusedFromSubmissionId().trim().isEmpty()) {
            String reusedId = request.getReusedFromSubmissionId().trim();
            submission.setReusedFromSubmissionId(reusedId);
            task.setReusedFromSubmissionId(reusedId);
        }
        submission.setSubmittedX(Double.valueOf(LiveRuntimeContext.round4(submittedX)));
        submission.setSubmittedY(Double.valueOf(LiveRuntimeContext.round4(submittedY)));
        submission.setSubmittedLat(effectiveLat);
        submission.setSubmittedLng(effectiveLng);
        submission.setGpsAccuracyMeters(request.getGpsAccuracyMeters());
        submission.setDistanceToTask(Double.valueOf(distanceToTask));
        submission.setDistanceMeters(distanceMeters);
        submission.setDistanceWarning(Boolean.valueOf(distanceWarning));
        if (!antiCheatFlags.isEmpty()) {
            submission.setAntiCheatFlags(antiCheatFlags);
        }
        submission.setDuplicateMediaId(duplicateMediaId);
        submission.setDuplicateTaskId(duplicateTaskId);
        submission.setStalePhotoWarning(Boolean.valueOf(stalePhotoWarning));
        submission.setExifSource(exifSource);
        submission.setExifDevice(exifDevice);
        submission.setExifTakenAt(exifTakenAt);

        VerificationMode mode = task.getVerificationMode() != null
                ? task.getVerificationMode()
                : VerificationMode.TRO_CONSENSUS;
        if (mode == VerificationMode.MANUAL_REVIEW) {
            submission.setReviewStatus(SubmissionReviewStatus.PENDING_REVIEW.name());
        } else {
            submission.setReviewStatus(SubmissionReviewStatus.AUTO_ACCEPTED.name());
        }

        List<TaskSubmission> bucket = ctx.getSubmissionsByTask().get(task.getId());
        if (bucket == null) {
            bucket = new ArrayList<>();
            ctx.getSubmissionsByTask().put(task.getId(), bucket);
        }
        bucket.add(submission);
        task.setSubmissionCount(bucket.size());

        Integer prevCompleted = ctx.getCompletedSubmissionsByParticipant().get(participant.getId());
        ctx.getCompletedSubmissionsByParticipant().put(
                participant.getId(),
                Integer.valueOf(prevCompleted == null ? 1 : prevCompleted.intValue() + 1)
        );
        participant.touchActive();

        SubmissionRepository repo = ctx.getSubmissionRepository();
        if (repo != null) {
            repo.save(submission);
        }
        ctx.persistLocked();

        Map<String, Object> subData = new LinkedHashMap<>();
        subData.put("submissionId", submissionId);
        subData.put("taskId", task.getId());
        subData.put("participantId", participant.getId());
        subData.put("numericValue", submission.getNumericValue());
        subData.put("categoryValue", submission.getCategoryValue());
        subData.put("reviewStatus", submission.getReviewStatus());
        subData.put("distanceToTask", Double.valueOf(distanceToTask));
        subData.put("distanceWarning", Boolean.valueOf(distanceWarning));
        subData.put("taskSubmissionCount", Integer.valueOf(bucket.size()));
        if (attachedMedia != null) {
            subData.put("mediaId", attachedMedia.getId());
            subData.put("mediaUrl", attachedMedia.getUrl());
        }
        events.add(LiveRuntimeContext.buildEvent(
                "SUBMISSION_RECEIVED",
                "Submission received from " + participant.getId() + " for task " + task.getId()
                        + " (" + bucket.size() + "/" + task.getMinSubmissions() + ")",
                subData
        ));

        SubmissionAckResponse ack = new SubmissionAckResponse();
        ack.setSubmission(LiveRuntimeContext.copySubmission(submission));
        ack.setTaskSubmissionCount(bucket.size());
        ack.setMedia(attachedMedia);

        // v1.6.0 Gold Standard / Honeypot automatic calibration grading
        if (task.isGoldStandard() && SubmissionVerificationSupport.isGoldTaskGradable(task)) {
            verificationSupport.gradeGoldStandardSubmissionLocked(task, participant, submission, bucket, now, events);
            ack.setSubmission(LiveRuntimeContext.copySubmission(submission));
            ack.setAutoEvaluated(true);
            return ack;
        }

        if (mode == VerificationMode.MANUAL_REVIEW) {
            events.add(LiveRuntimeContext.buildEvent(
                    "SUBMISSION_PENDING_REVIEW",
                    "Submission " + submissionId + " for task " + task.getId() + " is awaiting manual review"
                            + (distanceWarning ? " [DISTANCE WARNING]" : ""),
                    subData
            ));
            ack.setAutoEvaluated(false);
            return ack;
        }

        if (mode == VerificationMode.AUTO_RULE) {
            boolean allowAutoSettle = task.isAutoSettleOnMinSubmissions()
                    && (request.getAutoEvaluate() == null || request.getAutoEvaluate().booleanValue());
            if (allowAutoSettle
                    && bucket.size() >= task.getMinSubmissions()
                    && !"COMPLETED".equals(task.getLiveStatus())
                    && !"CLOSED".equals(task.getLiveStatus())) {
                settleTaskLocked(
                        task.getId(),
                        new SettleTaskRequest(Boolean.TRUE, "Auto-settled by AUTO_RULE"),
                        events
                );
            }
            ack.setAutoEvaluated(false);
            return ack;
        }

        // TRO_CONSENSUS (default / legacy compatible)
        boolean autoEval = (request.getAutoEvaluate() == null || request.getAutoEvaluate().booleanValue())
                && task.isAutoSettleOnMinSubmissions();
        if (autoEval
                && bucket.size() >= task.getMinSubmissions()
                && !"COMPLETED".equals(task.getLiveStatus())
                && !"CLOSED".equals(task.getLiveStatus())
                && hasEvaluableValues(bucket)) {
            String method = (request.getEvaluationMethod() == null || request.getEvaluationMethod().trim().isEmpty())
                    ? "truth-discovery"
                    : request.getEvaluationMethod().trim();
            EvaluateTaskResponse evalResponse = evaluateTaskLocked(task.getId(), method, false, events);
            ack.setAutoEvaluated(true);
            ack.setEvaluation(evalResponse);
        } else {
            ack.setAutoEvaluated(false);
        }
        return ack;
    }

    public EvaluateTaskResponse evaluateTask(String taskId, EvaluateTaskRequest request) {
        return evaluateTask(taskId, request, null);
    }

    public EvaluateTaskResponse evaluateTask(
            String taskId,
            EvaluateTaskRequest request,
            UserAccountView actor) {
        String method = (request == null || request.getMethod() == null || request.getMethod().trim().isEmpty())
                ? "truth-discovery"
                : request.getMethod().trim();
        boolean previewOnly = request != null && Boolean.TRUE.equals(request.getPreviewOnly());
        EvaluateTaskResponse response;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            TaskOwnershipGuard.assertCanManageTask(task, actor);
            response = evaluateTaskLocked(taskId, method, previewOnly, events);
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return response;
    }

    public EvaluateTaskResponse evaluateTaskLocked(
            String taskId,
            String rawMethod,
            boolean previewOnly,
            List<ServerEventPayload> events) {
        LiveTask task = ctx.requireTaskLocked(taskId);
        String normalizedMethod = normalizeEvaluationMethod(rawMethod);
        // Validate evaluator existence before mutating any state
        ctx.getEvaluatorRegistry().getOrThrow(normalizedMethod);

        List<TaskSubmission> taskSubmissions = ctx.getSubmissionsByTask().get(task.getId());
        if (taskSubmissions == null) {
            taskSubmissions = Collections.emptyList();
        }

        List<TaskSubmission> nonRejected = new ArrayList<>();
        for (TaskSubmission sub : taskSubmissions) {
            if (sub != null && !SubmissionReviewStatus.REJECTED.name().equalsIgnoreCase(sub.getReviewStatus())) {
                nonRejected.add(sub);
            }
        }
        List<TaskSubmission> evalSubmissions = nonRejected.isEmpty() ? taskSubmissions : nonRejected;

        if (previewOnly) {
            // Dry-run TRO preview: NEVER close/complete, NEVER settle, NEVER mutate worker credibility or rewards
            QualityReport report = ctx.getEvaluatorRegistry().evaluate(normalizedMethod, task.getId(), evalSubmissions);
            Map<String, Double> prospectiveRewards = computeRewardShares(task.getRewardPool(), report);

            EvaluateTaskResponse preview = new EvaluateTaskResponse();
            preview.setTaskId(task.getId());
            preview.setMethod(normalizedMethod);
            preview.setQualityReport(report);
            preview.setRewardAllocations(prospectiveRewards);
            preview.setLeaderboardUpdated(false);
            preview.setPreviewOnly(true);

            task.setLastTruthPreview(preview);
            ctx.persistLocked();

            Map<String, Object> troData = new LinkedHashMap<>();
            troData.put("taskId", task.getId());
            troData.put("method", normalizedMethod);
            troData.put("previewOnly", Boolean.TRUE);
            troData.put("aggregatedNumericTruth", report.getAggregatedNumericTruth());
            troData.put("aggregatedCategoryTruth", report.getAggregatedCategoryTruth());
            troData.put("submissionCount", Integer.valueOf(report.getSubmissionCount()));
            troData.put("anomalyParticipantIds", new ArrayList<>(report.getAnomalyParticipantIds()));
            events.add(LiveRuntimeContext.buildEvent(
                    "TRO_EVALUATED",
                    "TRO preview evaluated task " + task.getId() + " via " + normalizedMethod
                            + " (previewOnly=true, " + report.getAnomalyParticipantIds().size() + " outlier(s))",
                    troData
            ));
            return preview;
        }

        QualityFeedbackService qualityFeedbackService = ctx.getQualityFeedbackService();
        QualityReport report;
        if (qualityFeedbackService != null) {
            ctx.syncTaskSubmissionsToRepo(task.getId(), evalSubmissions);
            Map<String, Participant> participantMap = new LinkedHashMap<>();
            for (LiveParticipant p : ctx.getParticipantsById().values()) {
                participantMap.put(p.getId(), p);
            }
            report = qualityFeedbackService.evaluateAndUpdateCredibility(task.getId(), normalizedMethod, participantMap);
        } else {
            report = ctx.getEvaluatorRegistry().evaluate(normalizedMethod, task.getId(), evalSubmissions);
        }

        // Roll back prior task reward allocations if task is being re-evaluated
        Map<String, Double> previousRewards = task.getRewardAllocations();
        if (!previousRewards.isEmpty()) {
            for (Map.Entry<String, Double> prev : previousRewards.entrySet()) {
                LiveParticipant p = ctx.getParticipantsById().get(prev.getKey());
                if (p != null && prev.getValue() != null) {
                    p.addReward(-prev.getValue().doubleValue());
                }
            }
        }

        Set<String> evaluatedPids = new LinkedHashSet<>();
        evaluatedPids.addAll(report.getParticipantQualityScores().keySet());
        evaluatedPids.addAll(report.getAnomalyParticipantIds());

        CredibilityBasedIncentive kernelIncentive = ctx.extractKernelIncentive();
        boolean leaderboardUpdated = false;

        for (String pid : evaluatedPids) {
            LiveParticipant participant = ctx.getParticipantsById().get(pid);
            if (participant == null) {
                continue;
            }
            boolean isOutlier = report.isAnomaly(pid);
            int delta = isOutlier
                    ? LiveRuntimeContext.CREDIBILITY_OUTLIER_DELTA
                    : LiveRuntimeContext.CREDIBILITY_INLIER_DELTA;
            participant.setCredibility(participant.getCredibility() + delta);
            participant.touchActive();
            leaderboardUpdated = true;

            if (kernelIncentive != null) {
                if (participant.isTrusted()) {
                    kernelIncentive.addTrustedParticipant(participant);
                } else {
                    kernelIncentive.removeTrustedParticipant(participant);
                }
            }
        }

        // Distribute rewardPool across non-outlier contributors proportional to quality scores
        Map<String, Double> rewardAllocations = computeRewardShares(task.getRewardPool(), report);
        for (Map.Entry<String, Double> entry : rewardAllocations.entrySet()) {
            LiveParticipant p = ctx.getParticipantsById().get(entry.getKey());
            if (p != null && entry.getValue() != null) {
                p.addReward(entry.getValue().doubleValue());
                leaderboardUpdated = true;
            }
        }

        for (String pid : evaluatedPids) {
            LiveParticipant participant = ctx.getParticipantsById().get(pid);
            if (participant != null && participant.isHuman()) {
                int completedDelta = rewardAllocations.containsKey(pid) ? 1 : 0;
                campaignDelegate.syncHumanWorkerProfileLocked(participant, completedDelta, 0, 0);
            }
        }

        long now = System.currentTimeMillis();
        task.setQualityReport(report);
        task.setRewardAllocations(rewardAllocations);
        task.setSettled(true);
        task.setSettledAt(Long.valueOf(now));
        task.setLiveStatus("COMPLETED");
        ctx.persistLocked();

        Map<String, Object> troData = new LinkedHashMap<>();
        troData.put("taskId", task.getId());
        troData.put("method", normalizedMethod);
        troData.put("previewOnly", Boolean.FALSE);
        troData.put("aggregatedNumericTruth", report.getAggregatedNumericTruth());
        troData.put("aggregatedCategoryTruth", report.getAggregatedCategoryTruth());
        troData.put("submissionCount", Integer.valueOf(report.getSubmissionCount()));
        troData.put("anomalyParticipantIds", new ArrayList<>(report.getAnomalyParticipantIds()));
        events.add(LiveRuntimeContext.buildEvent(
                "TRO_EVALUATED",
                "TRO evaluated task " + task.getId() + " via " + normalizedMethod
                        + " (" + report.getAnomalyParticipantIds().size() + " outlier(s))",
                troData
        ));

        Map<String, Object> rewardData = new LinkedHashMap<>();
        rewardData.put("taskId", task.getId());
        rewardData.put("rewardPool", Double.valueOf(task.getRewardPool()));
        rewardData.put("rewardAllocations", new LinkedHashMap<>(rewardAllocations));
        events.add(LiveRuntimeContext.buildEvent(
                "REWARDS_SETTLED",
                "Settled rewards (" + LiveRuntimeContext.round4(task.getRewardPool()) + ") for task " + task.getId()
                        + " across " + rewardAllocations.size() + " contributor(s)",
                rewardData
        ));

        EvaluateTaskResponse response = new EvaluateTaskResponse();
        response.setTaskId(task.getId());
        response.setMethod(normalizedMethod);
        response.setQualityReport(report);
        response.setRewardAllocations(rewardAllocations);
        response.setLeaderboardUpdated(leaderboardUpdated);
        response.setPreviewOnly(false);
        return response;
    }

    public SubmissionReviewRecord reviewSubmission(
            String taskId, String submissionId, SubmissionReviewRequest request) {
        return reviewSubmission(taskId, submissionId, request, null);
    }

    public SubmissionReviewRecord reviewSubmission(
            String taskId,
            String submissionId,
            SubmissionReviewRequest request,
            UserAccountView actor) {
        if (request == null || request.getDecision() == null || request.getDecision().trim().isEmpty()) {
            throw new IllegalArgumentException("Review decision (APPROVE or REJECT) must not be blank");
        }
        String rawDecision = request.getDecision().trim().toUpperCase(Locale.ROOT);
        String decision;
        if ("APPROVE".equals(rawDecision) || "APPROVED".equals(rawDecision)) {
            decision = "APPROVE";
        } else if ("REJECT".equals(rawDecision) || "REJECTED".equals(rawDecision)) {
            decision = "REJECT";
        } else {
            throw new IllegalArgumentException(
                    "Invalid review decision '" + request.getDecision() + "'. Expected APPROVE or REJECT."
            );
        }
        if (submissionId == null || submissionId.trim().isEmpty()) {
            throw new NoSuchElementException("Submission not found: " + submissionId);
        }
        String targetSubId = submissionId.trim();

        SubmissionReviewRecord record;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            TaskOwnershipGuard.assertCanReviewTask(task, actor);
            List<TaskSubmission> subs = ctx.getSubmissionsByTask().get(task.getId());
            TaskSubmission target = null;
            if (subs != null) {
                for (TaskSubmission s : subs) {
                    if (s != null && targetSubId.equals(s.getSubmissionId())) {
                        target = s;
                        break;
                    }
                }
            }
            if (target == null) {
                throw new NoSuchElementException(
                        "Submission not found: " + targetSubId + " for task " + task.getId()
                );
            }

            long now = System.currentTimeMillis();
            String reviewer = (request.getReviewer() != null && !request.getReviewer().trim().isEmpty())
                    ? request.getReviewer().trim()
                    : "admin";
            String reason = (request.getReason() != null && !request.getReason().trim().isEmpty())
                    ? request.getReason().trim()
                    : null;

            double delta;
            String auditDecision = decision;
            String auditReason = reason;
            boolean firstStageOnly = false;
            if ("APPROVE".equals(decision)) {
                if (task.isRequireSecondReview()
                        && !SubmissionReviewStatus.PENDING_SECOND_REVIEW.name()
                                .equalsIgnoreCase(target.getReviewStatus())) {
                    firstStageOnly = true;
                    target.setReviewStatus(SubmissionReviewStatus.PENDING_SECOND_REVIEW.name());
                    target.setFirstReviewedBy(reviewer);
                    target.setFirstReviewedAt(Long.valueOf(now));
                    auditDecision = "FIRST_APPROVE";
                    auditReason = reason != null
                            ? reason
                            : "First-stage review approved; pending second review";
                    delta = 0.0;
                } else {
                    target.setReviewStatus(SubmissionReviewStatus.APPROVED.name());
                    delta = request.getCredibilityDelta() != null
                            ? request.getCredibilityDelta().doubleValue()
                            : 0.0;
                }
            } else {
                target.setReviewStatus(SubmissionReviewStatus.REJECTED.name());
                delta = request.getCredibilityDelta() != null
                        ? request.getCredibilityDelta().doubleValue()
                        : -5.0;
                if (!"COMPLETED".equals(task.getLiveStatus()) && !"CLOSED".equals(task.getLiveStatus())) {
                    task.setLiveStatus("IN_PROGRESS");
                }
            }
            if (!Double.isFinite(delta)) {
                throw new IllegalArgumentException("credibilityDelta must be finite");
            }
            if (delta < -100.0) {
                delta = -100.0;
            } else if (delta > 100.0) {
                delta = 100.0;
            }

            target.setReviewReason(auditReason);
            target.setReviewedAt(Long.valueOf(now));
            target.setReviewedBy(reviewer);

            LiveParticipant participant = ctx.getParticipantsById().get(target.getParticipantId());
            if (participant != null && !firstStageOnly) {
                if (Math.abs(delta) > 1e-9) {
                    int nextCred = LiveParticipant.clampCredibility(
                            (int) Math.round(participant.getCredibility() + delta)
                    );
                    participant.setCredibility(nextCred);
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
                        "APPROVE".equals(decision) ? 1 : 0,
                        "REJECT".equals(decision) ? 1 : 0,
                        0,
                        0,
                        events
                );
            }

            campaignDelegate.ensureActiveCampaignInitializedLocked();
            record = new SubmissionReviewRecord();
            record.setReviewId("REV-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
            record.setCampaignId(ctx.getActiveCampaign().getCampaignId());
            record.setTaskId(task.getId());
            record.setSubmissionId(targetSubId);
            record.setParticipantId(target.getParticipantId());
            record.setDecision(auditDecision);
            record.setReason(auditReason);
            record.setCredibilityDelta(LiveRuntimeContext.round4(delta));
            record.setDistanceToTask(target.getDistanceToTask());
            record.setDistanceWarning(Boolean.TRUE.equals(target.getDistanceWarning()));
            record.setReviewer(reviewer);
            record.setReviewedAt(now);
            record.setAiReviewStatus(target.getAiReviewStatus());
            record.setAiReviewScore(target.getAiReviewScore());
            record.setAiReviewSummary(target.getAiReviewSummary());

            ctx.getStateStore().saveSubmissionReview(record);
            ctx.syncTaskSubmissionsToRepo(task.getId(), subs);
            ctx.persistLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("reviewId", record.getReviewId());
            data.put("taskId", task.getId());
            data.put("submissionId", targetSubId);
            data.put("participantId", target.getParticipantId());
            data.put("decision", auditDecision);
            data.put("reviewStatus", target.getReviewStatus());
            data.put("reason", auditReason);
            data.put("credibilityDelta", Double.valueOf(record.getCredibilityDelta()));
            data.put("reviewer", reviewer);
            if (firstStageOnly) {
                data.put("stage", "FIRST_REVIEW");
            }
            events.add(LiveRuntimeContext.buildEvent(
                    "SUBMISSION_REVIEWED",
                    "Reviewed submission " + targetSubId + " (" + auditDecision + ") for task " + task.getId(),
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return record;
    }

    public TaskSubmission saveSubmissionAnnotations(
            String taskId,
            String submissionId,
            V18Models.SaveAnnotationsRequest request) {
        return saveSubmissionAnnotations(taskId, submissionId, request, null);
    }

    public TaskSubmission saveSubmissionAnnotations(
            String taskId,
            String submissionId,
            V18Models.SaveAnnotationsRequest request,
            UserAccountView actor) {
        if (actor != null) {
            ctx.getLock().readLock().lock();
            try {
                TaskOwnershipGuard.assertCanReviewTask(ctx.requireTaskLocked(taskId), actor);
            } finally {
                ctx.getLock().readLock().unlock();
            }
        }
        return annotationAndAppealSupport.saveSubmissionAnnotations(taskId, submissionId, request);
    }

    public TaskSubmission submitAppeal(
            String taskId,
            String submissionId,
            V18Models.SubmitAppealRequest request) {
        return annotationAndAppealSupport.submitAppeal(taskId, submissionId, request);
    }

    public TaskSubmission resolveAppeal(
            String taskId,
            String submissionId,
            V18Models.ResolveAppealRequest request) {
        return resolveAppeal(taskId, submissionId, request, null);
    }

    public TaskSubmission resolveAppeal(
            String taskId,
            String submissionId,
            V18Models.ResolveAppealRequest request,
            UserAccountView actor) {
        if (actor != null) {
            ctx.getLock().readLock().lock();
            try {
                TaskOwnershipGuard.assertCanReviewTask(ctx.requireTaskLocked(taskId), actor);
            } finally {
                ctx.getLock().readLock().unlock();
            }
        }
        return annotationAndAppealSupport.resolveAppeal(taskId, submissionId, request);
    }

    public V18Models.PayoutBatchRecord freezePayoutBatch(V18Models.CreatePayoutBatchRequest request) {
        return annotationAndAppealSupport.freezePayoutBatch(request);
    }

    public VlmReviewModels.AiReviewResult runAiPreReview(String taskId, String submissionId) {
        if (submissionId == null || submissionId.trim().isEmpty()) {
            throw new IllegalArgumentException("submissionId must not be null or blank");
        }
        String targetSubId = submissionId.trim();
        LiveTaskView taskView;
        TaskSubmission submissionCopy;

        ctx.getLock().readLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            List<TaskSubmission> subs = ctx.getSubmissionsByTask().get(task.getId());
            TaskSubmission found = null;
            if (subs != null) {
                for (TaskSubmission s : subs) {
                    if (s != null && targetSubId.equals(s.getSubmissionId())) {
                        found = s;
                        break;
                    }
                }
            }
            if (found == null) {
                throw new NoSuchElementException("Submission not found: " + targetSubId);
            }
            taskView = ctx.toTaskViewLocked(task);
            submissionCopy = LiveRuntimeContext.copySubmission(found);
        } finally {
            ctx.getLock().readLock().unlock();
        }

        VlmVisualReviewService engine = ctx.getVlmVisualReviewService() != null
                ? ctx.getVlmVisualReviewService()
                : new VlmVisualReviewService(null, ctx.getStateStore(), ctx.getSseEventHub(), ctx.getWebhookService(), null);
        VlmReviewModels.AiReviewResult result = engine.preReviewSubmission(
                taskView,
                submissionCopy,
                taskView.getMediaAttachments()
        );

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.getTasksById().get(taskView.getId());
            List<TaskSubmission> subs = task == null ? null : ctx.getSubmissionsByTask().get(task.getId());
            if (subs != null) {
                for (TaskSubmission s : subs) {
                    if (s != null && targetSubId.equals(s.getSubmissionId())) {
                        s.setAiReviewStatus(result.getAiReviewStatus());
                        s.setAiReviewScore(Double.valueOf(result.getAiReviewScore()));
                        s.setAiReviewSummary(result.getAiReviewSummary());
                        s.setAiReviewIssues(result.getIssues());
                        break;
                    }
                }
                ctx.syncTaskSubmissionsToRepo(task.getId(), subs);
                ctx.persistLocked();
            }
        } finally {
            ctx.getLock().writeLock().unlock();
        }
        return result;
    }

    public BatchReviewModels.BatchReviewResponse batchReviewSubmissions(
            BatchReviewModels.BatchReviewRequest request) {
        if (request == null || request.getItems() == null || request.getItems().isEmpty()) {
            throw new IllegalArgumentException("Batch review request must contain at least one item");
        }
        BatchReviewModels.BatchReviewResponse resp = new BatchReviewModels.BatchReviewResponse();
        resp.setRequested(request.getItems().size());
        List<SubmissionReviewRecord> records = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        for (BatchReviewModels.BatchReviewItem item : request.getItems()) {
            if (item == null || item.getTaskId() == null || item.getSubmissionId() == null) {
                errors.add("Invalid item: taskId and submissionId are required");
                continue;
            }
            try {
                SubmissionReviewRequest single = new SubmissionReviewRequest();
                single.setDecision(request.getDecision());
                single.setReason(request.getReason());
                single.setCredibilityDelta(request.getCredibilityDelta());
                single.setReviewer(request.getReviewer());
                SubmissionReviewRecord rec = reviewSubmission(item.getTaskId(), item.getSubmissionId(), single);
                records.add(rec);
            } catch (RuntimeException ex) {
                errors.add(item.getTaskId() + "/" + item.getSubmissionId() + ": " + ex.getMessage());
            }
        }
        resp.setRecords(records);
        resp.setErrors(errors);
        resp.setSucceeded(records.size());
        resp.setFailed(errors.size());
        return resp;
    }

    public LiveTaskView settleTask(String taskId, SettleTaskRequest request) {
        return settleTask(taskId, request, null);
    }

    public LiveTaskView settleTask(
            String taskId,
            SettleTaskRequest request,
            UserAccountView actor) {
        SettleTaskRequest effective = request != null ? request : new SettleTaskRequest();
        LiveTaskView view;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            TaskOwnershipGuard.assertCanManageTask(task, actor);
            view = settleTaskLocked(taskId, effective, events);
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return view;
    }

    private LiveTaskView settleTaskLocked(
            String taskId,
            SettleTaskRequest request,
            List<ServerEventPayload> events) {
        LiveTask task = ctx.requireTaskLocked(taskId);
        if ("CLOSED".equals(task.getLiveStatus())) {
            throw new IllegalStateException("Cannot settle a closed task: " + task.getId());
        }
        if (task.isSettled()) {
            throw new IllegalStateException("Task is already settled: " + task.getId());
        }

        boolean distribute = request == null
                || request.getDistributeRewards() == null
                || request.getDistributeRewards().booleanValue();

        Map<String, Double> rewardAllocations = new LinkedHashMap<>();
        if (distribute && task.getRewardPool() > 0.0) {
            EvaluateTaskResponse preview = task.getLastTruthPreview();
            if (preview != null
                    && preview.getRewardAllocations() != null
                    && !preview.getRewardAllocations().isEmpty()) {
                rewardAllocations.putAll(preview.getRewardAllocations());
                if (preview.getQualityReport() != null && task.getQualityReport() == null) {
                    task.setQualityReport(preview.getQualityReport());
                }
            } else {
                List<TaskSubmission> subs = ctx.getSubmissionsByTask().get(task.getId());
                Map<String, Integer> approvedCountsByPid = new LinkedHashMap<>();
                int totalApproved = 0;
                if (subs != null) {
                    for (TaskSubmission sub : subs) {
                        if (sub == null || sub.getParticipantId() == null) {
                            continue;
                        }
                        String rs = sub.getReviewStatus();
                        boolean eligible = SubmissionReviewStatus.APPROVED.name().equalsIgnoreCase(rs)
                                || (task.getVerificationMode() != VerificationMode.MANUAL_REVIEW
                                && (rs == null || SubmissionReviewStatus.AUTO_ACCEPTED.name().equalsIgnoreCase(rs)));
                        if (eligible) {
                            Integer prev = approvedCountsByPid.get(sub.getParticipantId());
                            approvedCountsByPid.put(
                                    sub.getParticipantId(),
                                    Integer.valueOf(prev == null ? 1 : prev.intValue() + 1)
                            );
                            totalApproved++;
                        }
                    }
                }
                if (totalApproved > 0) {
                    for (Map.Entry<String, Integer> entry : approvedCountsByPid.entrySet()) {
                        double share = LiveRuntimeContext.round4(
                                task.getRewardPool() * ((double) entry.getValue().intValue() / totalApproved)
                        );
                        rewardAllocations.put(entry.getKey(), Double.valueOf(share));
                    }
                }
            }

            for (Map.Entry<String, Double> entry : rewardAllocations.entrySet()) {
                LiveParticipant p = ctx.getParticipantsById().get(entry.getKey());
                if (p != null && entry.getValue() != null) {
                    p.addReward(entry.getValue().doubleValue());
                    p.touchActive();
                    if (p.isHuman()) {
                        campaignDelegate.syncHumanWorkerProfileLocked(p, 1, 0, 0);
                    }
                }
            }
        }

        long now = System.currentTimeMillis();
        task.setRewardAllocations(rewardAllocations);
        task.setSettled(true);
        task.setSettledAt(Long.valueOf(now));
        task.setLiveStatus("COMPLETED");
        ctx.persistLocked();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("taskId", task.getId());
        data.put("distributeRewards", Boolean.valueOf(distribute));
        data.put("rewardPool", Double.valueOf(task.getRewardPool()));
        data.put("rewardAllocations", new LinkedHashMap<>(rewardAllocations));
        data.put("settledAt", Long.valueOf(now));
        data.put("note", request != null ? request.getNote() : null);
        events.add(LiveRuntimeContext.buildEvent(
                "TASK_SETTLED",
                "Settled task " + task.getId() + " (" + rewardAllocations.size() + " rewarded contributor(s))",
                data
        ));
        if (distribute && !rewardAllocations.isEmpty()) {
            events.add(LiveRuntimeContext.buildEvent(
                    "REWARDS_SETTLED",
                    "Settled rewards (" + LiveRuntimeContext.round4(task.getRewardPool()) + ") for task " + task.getId()
                            + " across " + rewardAllocations.size() + " contributor(s)",
                    data
            ));
        }
        return ctx.toTaskViewLocked(task);
    }

    public LiveTaskView closeTask(String taskId, CloseTaskRequest request) {
        return closeTask(taskId, request, null);
    }

    public LiveTaskView closeTask(
            String taskId,
            CloseTaskRequest request,
            UserAccountView actor) {
        LiveTaskView view;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            TaskOwnershipGuard.assertCanManageTask(task, actor);
            task.setLiveStatus("CLOSED");
            ctx.persistLocked();
            view = ctx.toTaskViewLocked(task);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("reason", request != null ? request.getReason() : null);
            events.add(LiveRuntimeContext.buildEvent(
                    "TASK_CLOSED",
                    "Closed task " + task.getId()
                            + (request != null && request.getReason() != null && !request.getReason().trim().isEmpty()
                            ? " (" + request.getReason().trim() + ")"
                            : ""),
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return view;
    }

    public SubmissionAckResponse applyReusedSubmission(
            String targetTaskId,
            String sourceTaskId,
            String sourceSubmissionId,
            String note) {
        if (sourceTaskId == null || sourceTaskId.trim().isEmpty()) {
            throw new IllegalArgumentException("sourceTaskId must not be null or blank");
        }
        if (sourceSubmissionId == null || sourceSubmissionId.trim().isEmpty()) {
            throw new IllegalArgumentException("sourceSubmissionId must not be null or blank");
        }
        SubmissionAckResponse ack;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask targetTask = ctx.requireTaskLocked(targetTaskId);
            if ("COMPLETED".equals(targetTask.getLiveStatus()) || "CLOSED".equals(targetTask.getLiveStatus())) {
                throw new IllegalStateException("Cannot reuse data into completed or closed task: " + targetTask.getId());
            }
            LiveTask sourceTask = ctx.requireTaskLocked(sourceTaskId);
            if (sourceTask.getId().equals(targetTask.getId())) {
                throw new IllegalArgumentException("Cannot reuse a submission from the same task: " + targetTask.getId());
            }

            List<TaskSubmission> sourceBucket = ctx.getSubmissionsByTask().get(sourceTask.getId());
            TaskSubmission sourceSub = null;
            String wantedSubId = sourceSubmissionId.trim();
            if (sourceBucket != null) {
                for (TaskSubmission candidate : sourceBucket) {
                    if (candidate != null && wantedSubId.equals(candidate.getSubmissionId())) {
                        sourceSub = candidate;
                        break;
                    }
                }
            }
            if (sourceSub == null) {
                throw new NoSuchElementException(
                        "Source submission not found: " + wantedSubId + " on task " + sourceTask.getId()
                );
            }

            String srcStatus = sourceSub.getReviewStatus();
            if (!SubmissionReviewStatus.APPROVED.name().equalsIgnoreCase(srcStatus)
                    && !SubmissionReviewStatus.AUTO_ACCEPTED.name().equalsIgnoreCase(srcStatus)) {
                throw new IllegalStateException(
                        "Source submission " + wantedSubId + " is not verified (status=" + srcStatus + ")"
                );
            }
            if (sourceSub.getAntiCheatFlags() != null && sourceSub.getAntiCheatFlags().contains("DUPLICATE_IMAGE")) {
                throw new IllegalStateException(
                        "Source submission " + wantedSubId + " is flagged as DUPLICATE_IMAGE and cannot be reused"
                );
            }

            long now = System.currentTimeMillis();
            String newSubId = "SUB-REUSE-"
                    + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
            String cleanNote = (note == null || note.trim().isEmpty()) ? null : note.trim();
            String payload = sourceSub.getPayload();
            if (payload == null || payload.trim().isEmpty()) {
                payload = cleanNote != null
                        ? ("reused:" + wantedSubId + " (" + cleanNote + ")")
                        : ("reused:" + wantedSubId);
            }

            TaskSubmission reused = new TaskSubmission(
                    targetTask.getId(),
                    sourceSub.getParticipantId(),
                    sourceSub.getNumericValue(),
                    sourceSub.getCategoryValue(),
                    payload,
                    now
            );
            reused.setSubmissionId(newSubId);
            reused.setMediaId(sourceSub.getMediaId());
            reused.setMediaIds(sourceSub.getMediaIds());
            reused.setFormAnswers(sourceSub.getFormAnswers());
            reused.setSensorReadings(sourceSub.getSensorReadings());
            reused.setSubmittedX(sourceSub.getSubmittedX());
            reused.setSubmittedY(sourceSub.getSubmittedY());
            reused.setSubmittedLat(sourceSub.getSubmittedLat());
            reused.setSubmittedLng(sourceSub.getSubmittedLng());
            reused.setGpsAccuracyMeters(sourceSub.getGpsAccuracyMeters());
            reused.setExifSource(sourceSub.getExifSource());
            reused.setExifDevice(sourceSub.getExifDevice());
            reused.setExifTakenAt(sourceSub.getExifTakenAt());
            reused.setAiReviewStatus(sourceSub.getAiReviewStatus());
            reused.setAiReviewScore(sourceSub.getAiReviewScore());
            reused.setAiReviewSummary(sourceSub.getAiReviewSummary());
            reused.setAiReviewIssues(sourceSub.getAiReviewIssues());
            reused.setReviewStatus(SubmissionReviewStatus.AUTO_ACCEPTED.name());
            reused.setReviewedAt(Long.valueOf(now));
            reused.setReviewedBy("IRM_DATA_REUSE");
            reused.setReviewReason(cleanNote != null
                    ? ("Reused from " + sourceTask.getId() + "/" + wantedSubId + ": " + cleanNote)
                    : ("Reused verified submission " + wantedSubId + " from task " + sourceTask.getId()));
            reused.setReusedFromSubmissionId(wantedSubId);

            Double srcLat = GeoUtils.isValidLatLng(sourceSub.getSubmittedLat(), sourceSub.getSubmittedLng())
                    ? sourceSub.getSubmittedLat() : sourceTask.getLatitude();
            Double srcLng = GeoUtils.isValidLatLng(sourceSub.getSubmittedLat(), sourceSub.getSubmittedLng())
                    ? sourceSub.getSubmittedLng() : sourceTask.getLongitude();
            if (GeoUtils.isValidLatLng(targetTask.getLatitude(), targetTask.getLongitude())
                    && GeoUtils.isValidLatLng(srcLat, srcLng)) {
                double meters = GeoUtils.round2(GeoUtils.haversineMeters(
                        targetTask.getLatitude().doubleValue(),
                        targetTask.getLongitude().doubleValue(),
                        srcLat.doubleValue(),
                        srcLng.doubleValue()
                ));
                reused.setDistanceMeters(Double.valueOf(meters));
                reused.setDistanceToTask(Double.valueOf(meters));
            } else {
                double sx = sourceSub.getSubmittedX() != null ? sourceSub.getSubmittedX().doubleValue() : sourceTask.getX();
                double sy = sourceSub.getSubmittedY() != null ? sourceSub.getSubmittedY().doubleValue() : sourceTask.getY();
                reused.setDistanceToTask(Double.valueOf(LiveRuntimeContext.round4(
                        new Coordinate(sx, sy).distanceTo(targetTask.getLocation())
                )));
            }
            reused.setDistanceWarning(Boolean.FALSE);

            List<TaskSubmission> targetBucket = ctx.getSubmissionsByTask().get(targetTask.getId());
            if (targetBucket == null) {
                targetBucket = new ArrayList<>();
                ctx.getSubmissionsByTask().put(targetTask.getId(), targetBucket);
            }
            targetBucket.add(reused);
            targetTask.setSubmissionCount(targetBucket.size());
            targetTask.setReusedFromSubmissionId(wantedSubId);

            if (targetBucket.size() >= targetTask.getMinSubmissions()) {
                targetTask.setLiveStatus("COMPLETED");
            }

            SubmissionRepository repo = ctx.getSubmissionRepository();
            if (repo != null) {
                repo.save(reused);
            }
            ctx.persistLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", targetTask.getId());
            data.put("sourceTaskId", sourceTask.getId());
            data.put("sourceSubmissionId", wantedSubId);
            data.put("submissionId", newSubId);
            data.put("participantId", reused.getParticipantId());
            data.put("taskStatus", targetTask.getLiveStatus());
            events.add(LiveRuntimeContext.buildEvent(
                    "DATA_REUSED",
                    "Reused verified submission " + wantedSubId + " from " + sourceTask.getId()
                            + " onto task " + targetTask.getId(),
                    data
            ));

            ack = new SubmissionAckResponse();
            ack.setSubmission(LiveRuntimeContext.copySubmission(reused));
            ack.setTaskSubmissionCount(targetBucket.size());
            ack.setAutoEvaluated(false);
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return ack;
    }

    public static Map<String, Double> computeRewardShares(double rewardPool, QualityReport report) {
        Map<String, Double> nonOutlierWeights = new LinkedHashMap<>();
        double totalWeight = 0.0;
        for (Map.Entry<String, Double> entry : report.getParticipantQualityScores().entrySet()) {
            String pid = entry.getKey();
            if (report.isAnomaly(pid)) {
                continue;
            }
            double score = entry.getValue() == null ? 0.0 : Math.max(0.0, entry.getValue().doubleValue());
            nonOutlierWeights.put(pid, Double.valueOf(score));
            totalWeight += score;
        }
        Map<String, Double> rewardAllocations = new LinkedHashMap<>();
        if (rewardPool > 0.0 && !nonOutlierWeights.isEmpty()) {
            boolean equalFallback = totalWeight <= 1e-12;
            double denom = equalFallback ? nonOutlierWeights.size() : totalWeight;
            for (Map.Entry<String, Double> entry : nonOutlierWeights.entrySet()) {
                String pid = entry.getKey();
                double weight = equalFallback ? 1.0 : entry.getValue().doubleValue();
                double share = LiveRuntimeContext.round4(rewardPool * (weight / denom));
                rewardAllocations.put(pid, Double.valueOf(share));
            }
        }
        return rewardAllocations;
    }

    public static String normalizeEvaluationMethod(String rawMethod) {
        if (rawMethod == null || rawMethod.trim().isEmpty()) {
            return "truth-discovery";
        }
        String key = rawMethod.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        if ("truth-discovery".equals(key)
                || "truthdiscovery".equals(key)
                || "crh".equals(key)
                || "weighted".equals(key)
                || "weighted-truth-discovery".equals(key)
                || "tro".equals(key)) {
            return "truth-discovery";
        }
        if ("outlier-mean".equals(key)
                || "outliermean".equals(key)
                || "mad".equals(key)
                || "iqr".equals(key)
                || "filtered-mean".equals(key)) {
            return "outlier-mean";
        }
        if ("majority".equals(key)
                || "majority-voting".equals(key)
                || "vote".equals(key)
                || "voting".equals(key)) {
            return "majority";
        }
        return key;
    }

    private static boolean hasEvaluableValues(List<TaskSubmission> submissions) {
        if (submissions == null || submissions.isEmpty()) {
            return false;
        }
        for (TaskSubmission sub : submissions) {
            if (sub == null) {
                continue;
            }
            if (sub.getNumericValue() != null && Double.isFinite(sub.getNumericValue().doubleValue())) {
                return true;
            }
            if (sub.hasCategoryValue()) {
                return true;
            }
        }
        return false;
    }
}
