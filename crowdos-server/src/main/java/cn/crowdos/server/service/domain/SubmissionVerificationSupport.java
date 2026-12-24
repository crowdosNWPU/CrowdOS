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

import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.model.FormFieldSpec;
import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.SubmissionReviewStatus;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.service.FormTemplateService;
import cn.crowdos.server.service.GeoUtils;
import cn.crowdos.server.service.LiveParticipant;
import cn.crowdos.server.service.LiveTask;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Form schema validation and Gold Standard / Honeypot automatic grading helpers supporting
 * {@link QualityAndReviewDelegate}.
 */
public class SubmissionVerificationSupport {

    private final LiveRuntimeContext ctx;
    private final CampaignAndArchiveDelegate campaignDelegate;

    public SubmissionVerificationSupport(
            LiveRuntimeContext ctx,
            CampaignAndArchiveDelegate campaignDelegate) {
        this.ctx = ctx;
        this.campaignDelegate = campaignDelegate;
    }

    public static boolean isGoldTaskGradable(LiveTask task) {
        return task.getGoldExpectedNumeric() != null
                || (task.getGoldExpectedCategory() != null && !task.getGoldExpectedCategory().trim().isEmpty())
                || task.getTrueValue() != null;
    }

    public void gradeGoldStandardSubmissionLocked(
            LiveTask task,
            LiveParticipant participant,
            TaskSubmission submission,
            List<TaskSubmission> bucket,
            long now,
            List<ServerEventPayload> events) {
        boolean passed;
        String reviewComment;
        Double expectedNumeric = task.getGoldExpectedNumeric() != null
                ? task.getGoldExpectedNumeric()
                : (task.getGoldExpectedCategory() == null ? task.getTrueValue() : null);

        if (expectedNumeric != null) {
            double expected = expectedNumeric.doubleValue();
            double tolerance = task.getGoldNumericTolerance() != null
                    ? task.getGoldNumericTolerance().doubleValue()
                    : V16Models.DEFAULT_GOLD_NUMERIC_TOLERANCE;
            Double actual = submission.getNumericValue();
            passed = actual != null
                    && Double.isFinite(actual.doubleValue())
                    && Math.abs(actual.doubleValue() - expected) <= tolerance + 1e-12;
            reviewComment = passed
                    ? String.format(Locale.US,
                    "Gold standard numeric check passed (submitted=%.4f, expected=%.4f +/- %.4f)",
                    actual.doubleValue(), expected, tolerance)
                    : String.format(Locale.US,
                    "Gold standard numeric check failed (submitted=%s, expected=%.4f +/- %.4f)",
                    actual == null ? "null" : String.format(Locale.US, "%.4f", actual.doubleValue()),
                    expected, tolerance);
        } else {
            String expectedCat = task.getGoldExpectedCategory().trim();
            String actualCat = submission.getCategoryValue();
            if (actualCat == null || actualCat.trim().isEmpty()) {
                actualCat = submission.getPayload();
            }
            passed = actualCat != null && expectedCat.equalsIgnoreCase(actualCat.trim());
            reviewComment = passed
                    ? "Gold standard category check passed (submitted='" + actualCat.trim()
                            + "', expected='" + expectedCat + "')"
                    : "Gold standard category check failed (submitted='"
                            + (actualCat == null ? "" : actualCat.trim())
                            + "', expected='" + expectedCat + "')";
        }

        double goldScore = passed ? 100.0 : 0.0;
        double credDelta = passed ? 3.0 : -8.0;

        submission.setGoldEvaluated(Boolean.TRUE);
        submission.setGoldPassed(Boolean.valueOf(passed));
        submission.setGoldScore(Double.valueOf(goldScore));
        submission.setReviewStatus(passed
                ? SubmissionReviewStatus.APPROVED.name()
                : SubmissionReviewStatus.REJECTED.name());
        submission.setReviewReason(reviewComment);
        submission.setReviewedBy("GOLD_STANDARD_AUTO");
        submission.setReviewedAt(Long.valueOf(now));

        int nextCred = LiveParticipant.clampCredibility((int) Math.round(participant.getCredibility() + credDelta));
        participant.setCredibility(nextCred);
        CredibilityBasedIncentive incentive = ctx.extractKernelIncentive();
        if (incentive != null) {
            if (participant.isTrusted()) {
                incentive.addTrustedParticipant(participant);
            } else {
                incentive.removeTrustedParticipant(participant);
            }
        }
        participant.touchActive();

        campaignDelegate.updateWorkerProfileAndTierLocked(
                participant,
                0,
                passed ? 1 : 0,
                passed ? 0 : 1,
                1,
                passed ? 1 : 0,
                events
        );

        campaignDelegate.ensureActiveCampaignInitializedLocked();
        SubmissionReviewRecord reviewRecord = new SubmissionReviewRecord();
        reviewRecord.setReviewId("REV-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
        reviewRecord.setCampaignId(ctx.getActiveCampaign().getCampaignId());
        reviewRecord.setTaskId(task.getId());
        reviewRecord.setSubmissionId(submission.getSubmissionId());
        reviewRecord.setParticipantId(participant.getId());
        reviewRecord.setDecision(passed ? "APPROVE" : "REJECT");
        reviewRecord.setReason(reviewComment);
        reviewRecord.setCredibilityDelta(credDelta);
        reviewRecord.setDistanceToTask(submission.getDistanceToTask());
        reviewRecord.setDistanceWarning(Boolean.TRUE.equals(submission.getDistanceWarning()));
        reviewRecord.setReviewer("GOLD_STANDARD_AUTO");
        reviewRecord.setReviewedAt(now);
        ctx.getStateStore().saveSubmissionReview(reviewRecord);

        ctx.syncTaskSubmissionsToRepo(task.getId(), bucket);
        ctx.persistLocked();

        Map<String, Object> goldData = new LinkedHashMap<>();
        goldData.put("taskId", task.getId());
        goldData.put("submissionId", submission.getSubmissionId());
        goldData.put("participantId", participant.getId());
        goldData.put("goldPassed", Boolean.valueOf(passed));
        goldData.put("goldScore", Double.valueOf(goldScore));
        goldData.put("reviewStatus", submission.getReviewStatus());
        goldData.put("reviewComment", reviewComment);
        goldData.put("credibility", Integer.valueOf(participant.getCredibility()));
        goldData.put("workerTier", participant.getWorkerTier());
        goldData.put("goldAttempts", Integer.valueOf(participant.getGoldAttempts()));
        goldData.put("goldPassedCount", Integer.valueOf(participant.getGoldPassed()));
        goldData.put("goldAccuracy", Double.valueOf(LiveRuntimeContext.round4(participant.getGoldAccuracy())));
        events.add(LiveRuntimeContext.buildEvent(
                "GOLD_STANDARD_EVALUATED",
                "Gold standard task " + task.getId() + " submission " + submission.getSubmissionId()
                        + (passed ? " PASSED (100)" : " FAILED (0)") + " for " + participant.getId(),
                goldData
        ));
    }

    public static void validateVisibleRequiredFormFields(
            FormTemplate formSchema,
            Map<String, Object> answers,
            List<String> attachedMediaIds,
            Double effectiveLat,
            Double effectiveLng) {
        if (formSchema == null || formSchema.getFields() == null) {
            return;
        }
        for (FormFieldSpec field : formSchema.getFields()) {
            if (field == null || !field.isRequired()) {
                continue;
            }
            if (!FormTemplateService.isFieldVisible(field, answers)) {
                continue;
            }
            String fid = field.getId();
            String ftype = field.getType() == null ? "TEXT" : field.getType().trim().toUpperCase(Locale.ROOT);
            Object val = answers.get(fid);
            boolean satisfied;
            if ("PHOTO".equals(ftype)) {
                satisfied = (attachedMediaIds != null && !attachedMediaIds.isEmpty())
                        || FormTemplateService.isNonEmptyAnswer(val);
            } else if ("LOCATION_CHECK".equals(ftype)) {
                satisfied = GeoUtils.isValidLatLng(effectiveLat, effectiveLng)
                        || FormTemplateService.isNonEmptyAnswer(val);
            } else {
                satisfied = FormTemplateService.isNonEmptyAnswer(val);
            }
            if (!satisfied) {
                throw new IllegalArgumentException(
                        "Missing required form field '" + fid + "' (" + field.getLabel() + ")"
                );
            }
        }
    }
}
