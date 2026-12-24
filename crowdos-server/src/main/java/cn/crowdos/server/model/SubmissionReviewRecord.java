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
package cn.crowdos.server.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Permanent audit record of an operator's review decision on a task submission,
 * persisted in {@code crowdos_submission_reviews}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SubmissionReviewRecord {

    private String reviewId;
    private String campaignId;
    private String taskId;
    private String submissionId;
    private String participantId;
    private String decision;
    private String reason;
    private double credibilityDelta;
    private Double distanceToTask;
    private boolean distanceWarning;
    private String reviewer;
    private long reviewedAt;
    private String aiReviewStatus;
    private Double aiReviewScore;
    private String aiReviewSummary;

    public SubmissionReviewRecord() {
    }

    public SubmissionReviewRecord(SubmissionReviewRecord other) {
        if (other != null) {
            this.reviewId = other.reviewId;
            this.campaignId = other.campaignId;
            this.taskId = other.taskId;
            this.submissionId = other.submissionId;
            this.participantId = other.participantId;
            this.decision = other.decision;
            this.reason = other.reason;
            this.credibilityDelta = other.credibilityDelta;
            this.distanceToTask = other.distanceToTask;
            this.distanceWarning = other.distanceWarning;
            this.reviewer = other.reviewer;
            this.reviewedAt = other.reviewedAt;
            this.aiReviewStatus = other.aiReviewStatus;
            this.aiReviewScore = other.aiReviewScore;
            this.aiReviewSummary = other.aiReviewSummary;
        }
    }

    public String getReviewId() {
        return reviewId;
    }

    public void setReviewId(String reviewId) {
        this.reviewId = reviewId;
    }

    public String getCampaignId() {
        return campaignId;
    }

    public void setCampaignId(String campaignId) {
        this.campaignId = campaignId;
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getSubmissionId() {
        return submissionId;
    }

    public void setSubmissionId(String submissionId) {
        this.submissionId = submissionId;
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public String getDecision() {
        return decision;
    }

    public void setDecision(String decision) {
        this.decision = decision;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public double getCredibilityDelta() {
        return credibilityDelta;
    }

    public void setCredibilityDelta(double credibilityDelta) {
        this.credibilityDelta = credibilityDelta;
    }

    public Double getDistanceToTask() {
        return distanceToTask;
    }

    public void setDistanceToTask(Double distanceToTask) {
        this.distanceToTask = distanceToTask;
    }

    public boolean isDistanceWarning() {
        return distanceWarning;
    }

    public void setDistanceWarning(boolean distanceWarning) {
        this.distanceWarning = distanceWarning;
    }

    public String getReviewer() {
        return reviewer;
    }

    public void setReviewer(String reviewer) {
        this.reviewer = reviewer;
    }

    public long getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(long reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public String getAiReviewStatus() {
        return aiReviewStatus;
    }

    public void setAiReviewStatus(String aiReviewStatus) {
        this.aiReviewStatus = aiReviewStatus;
    }

    public Double getAiReviewScore() {
        return aiReviewScore;
    }

    public void setAiReviewScore(Double aiReviewScore) {
        this.aiReviewScore = aiReviewScore;
    }

    public String getAiReviewSummary() {
        return aiReviewSummary;
    }

    public void setAiReviewSummary(String aiReviewSummary) {
        this.aiReviewSummary = aiReviewSummary;
    }
}
