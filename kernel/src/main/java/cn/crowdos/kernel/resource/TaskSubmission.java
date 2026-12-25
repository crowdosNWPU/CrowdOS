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
package cn.crowdos.kernel.resource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Shared data contract representing a participant's submitted result for a crowdsourcing or sensing task.
 *
 * <p>Supports numeric sensing readings ({@code numericValue}), discrete categorical labels
 * ({@code categoryValue}), and arbitrary string payloads ({@code payload}), bridging
 * {@code kernel}, {@code DataService} (TRO quality evaluation), and {@code SimulationSystem}.</p>
 */
public class TaskSubmission {

    private String taskId;
    private String participantId;
    private Double numericValue;
    private String categoryValue;
    private String payload;
    private long timestamp;
    private String submissionId;
    private String mediaId;
    private String reviewStatus;
    private String reviewReason;
    private Long reviewedAt;
    private String reviewedBy;
    private Double distanceToTask;
    private Boolean distanceWarning;
    private Double submittedX;
    private Double submittedY;
    private Double submittedLat;
    private Double submittedLng;
    private Double distanceMeters;
    private Double gpsAccuracyMeters;
    private Map<String, Object> formAnswers;
    private List<String> mediaIds;
    private List<String> antiCheatFlags;
    private String duplicateMediaId;
    private String duplicateTaskId;
    private Boolean stalePhotoWarning;
    private String exifSource;
    private String exifDevice;
    private Long exifTakenAt;
    private String aiReviewStatus;
    private Double aiReviewScore;
    private String aiReviewSummary;
    private List<String> aiReviewIssues;
    private Map<String, Object> sensorReadings;
    private String reusedFromSubmissionId;
    private Boolean goldEvaluated;
    private Boolean goldPassed;
    private Double goldScore;
    private List<Map<String, Object>> annotations;
    private String appealStatus;
    private String appealReason;
    private Long appealedAt;
    private String appealResolutionNote;
    private Long appealResolvedAt;
    private String appealResolvedBy;
    private String firstReviewedBy;
    private Long firstReviewedAt;
    private String payoutBatchId;

    /**
     * Default no-arg constructor for serialization frameworks (e.g., Jackson).
     */
    public TaskSubmission() {
    }

    public TaskSubmission(
            String taskId,
            String participantId,
            Double numericValue,
            String categoryValue,
            String payload,
            long timestamp) {
        if (taskId == null || taskId.trim().isEmpty()) {
            throw new IllegalArgumentException("taskId must not be null or blank");
        }
        if (participantId == null || participantId.trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        if (numericValue != null && (Double.isNaN(numericValue) || Double.isInfinite(numericValue))) {
            throw new IllegalArgumentException("numericValue must be finite, got: " + numericValue);
        }
        this.taskId = taskId.trim();
        this.participantId = participantId.trim();
        this.numericValue = numericValue;
        this.categoryValue = categoryValue;
        this.payload = payload;
        this.timestamp = timestamp;
    }

    public static TaskSubmission numeric(String taskId, String participantId, double numericValue) {
        return numeric(taskId, participantId, numericValue, System.currentTimeMillis());
    }

    public static TaskSubmission numeric(String taskId, String participantId, double numericValue, long timestamp) {
        return new TaskSubmission(taskId, participantId, Double.valueOf(numericValue), null, null, timestamp);
    }

    public static TaskSubmission categorical(String taskId, String participantId, String categoryValue) {
        return categorical(taskId, participantId, categoryValue, System.currentTimeMillis());
    }

    public static TaskSubmission categorical(String taskId, String participantId, String categoryValue, long timestamp) {
        return new TaskSubmission(taskId, participantId, null, categoryValue, null, timestamp);
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public Double getNumericValue() {
        return numericValue;
    }

    public void setNumericValue(Double numericValue) {
        this.numericValue = numericValue;
    }

    public String getCategoryValue() {
        return categoryValue;
    }

    public void setCategoryValue(String categoryValue) {
        this.categoryValue = categoryValue;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public String getSubmissionId() {
        return submissionId;
    }

    public void setSubmissionId(String submissionId) {
        this.submissionId = submissionId;
    }

    public String getMediaId() {
        return mediaId;
    }

    public void setMediaId(String mediaId) {
        this.mediaId = mediaId;
    }

    public String getReviewStatus() {
        return reviewStatus;
    }

    public void setReviewStatus(String reviewStatus) {
        this.reviewStatus = reviewStatus;
    }

    public String getReviewReason() {
        return reviewReason;
    }

    public void setReviewReason(String reviewReason) {
        this.reviewReason = reviewReason;
    }

    public Long getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(Long reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public String getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(String reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public Double getDistanceToTask() {
        return distanceToTask;
    }

    public void setDistanceToTask(Double distanceToTask) {
        this.distanceToTask = distanceToTask;
    }

    public Boolean getDistanceWarning() {
        return distanceWarning;
    }

    public void setDistanceWarning(Boolean distanceWarning) {
        this.distanceWarning = distanceWarning;
    }

    public Double getSubmittedX() {
        return submittedX;
    }

    public void setSubmittedX(Double submittedX) {
        this.submittedX = submittedX;
    }

    public Double getSubmittedY() {
        return submittedY;
    }

    public void setSubmittedY(Double submittedY) {
        this.submittedY = submittedY;
    }

    public Double getSubmittedLat() {
        return submittedLat;
    }

    public void setSubmittedLat(Double submittedLat) {
        this.submittedLat = submittedLat;
    }

    public Double getSubmittedLng() {
        return submittedLng;
    }

    public void setSubmittedLng(Double submittedLng) {
        this.submittedLng = submittedLng;
    }

    public Double getDistanceMeters() {
        return distanceMeters;
    }

    public void setDistanceMeters(Double distanceMeters) {
        this.distanceMeters = distanceMeters;
    }

    public Double getGpsAccuracyMeters() {
        return gpsAccuracyMeters;
    }

    public void setGpsAccuracyMeters(Double gpsAccuracyMeters) {
        this.gpsAccuracyMeters = gpsAccuracyMeters;
    }

    public Map<String, Object> getFormAnswers() {
        return formAnswers;
    }

    public void setFormAnswers(Map<String, Object> formAnswers) {
        this.formAnswers = formAnswers == null ? null : new LinkedHashMap<>(formAnswers);
    }

    public List<String> getMediaIds() {
        return mediaIds;
    }

    public void setMediaIds(List<String> mediaIds) {
        this.mediaIds = mediaIds == null ? null : new ArrayList<>(mediaIds);
    }

    public List<String> getAntiCheatFlags() {
        return antiCheatFlags;
    }

    public void setAntiCheatFlags(List<String> antiCheatFlags) {
        this.antiCheatFlags = antiCheatFlags == null ? null : new ArrayList<>(antiCheatFlags);
    }

    public String getDuplicateMediaId() {
        return duplicateMediaId;
    }

    public void setDuplicateMediaId(String duplicateMediaId) {
        this.duplicateMediaId = duplicateMediaId;
    }

    public String getDuplicateTaskId() {
        return duplicateTaskId;
    }

    public void setDuplicateTaskId(String duplicateTaskId) {
        this.duplicateTaskId = duplicateTaskId;
    }

    public Boolean getStalePhotoWarning() {
        return stalePhotoWarning;
    }

    public void setStalePhotoWarning(Boolean stalePhotoWarning) {
        this.stalePhotoWarning = stalePhotoWarning;
    }

    public String getExifSource() {
        return exifSource;
    }

    public void setExifSource(String exifSource) {
        this.exifSource = exifSource;
    }

    public String getExifDevice() {
        return exifDevice;
    }

    public void setExifDevice(String exifDevice) {
        this.exifDevice = exifDevice;
    }

    public Long getExifTakenAt() {
        return exifTakenAt;
    }

    public void setExifTakenAt(Long exifTakenAt) {
        this.exifTakenAt = exifTakenAt;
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

    public List<String> getAiReviewIssues() {
        return aiReviewIssues;
    }

    public void setAiReviewIssues(List<String> aiReviewIssues) {
        this.aiReviewIssues = aiReviewIssues == null ? null : new ArrayList<>(aiReviewIssues);
    }

    public Map<String, Object> getSensorReadings() {
        return sensorReadings;
    }

    public void setSensorReadings(Map<String, Object> sensorReadings) {
        this.sensorReadings = sensorReadings == null ? null : new LinkedHashMap<>(sensorReadings);
    }

    public String getReusedFromSubmissionId() {
        return reusedFromSubmissionId;
    }

    public void setReusedFromSubmissionId(String reusedFromSubmissionId) {
        this.reusedFromSubmissionId = reusedFromSubmissionId;
    }

    public Boolean getGoldEvaluated() {
        return goldEvaluated;
    }

    public void setGoldEvaluated(Boolean goldEvaluated) {
        this.goldEvaluated = goldEvaluated;
    }

    public Boolean getGoldPassed() {
        return goldPassed;
    }

    public void setGoldPassed(Boolean goldPassed) {
        this.goldPassed = goldPassed;
    }

    public Double getGoldScore() {
        return goldScore;
    }

    public void setGoldScore(Double goldScore) {
        this.goldScore = goldScore;
    }

    public List<Map<String, Object>> getAnnotations() {
        return annotations;
    }

    public void setAnnotations(List<Map<String, Object>> annotations) {
        if (annotations == null) {
            this.annotations = null;
            return;
        }
        List<Map<String, Object>> copied = new ArrayList<>(annotations.size());
        for (Map<String, Object> item : annotations) {
            if (item != null) {
                copied.add(new LinkedHashMap<>(item));
            }
        }
        this.annotations = copied;
    }

    public String getAppealStatus() {
        return appealStatus;
    }

    public void setAppealStatus(String appealStatus) {
        this.appealStatus = appealStatus;
    }

    public String getAppealReason() {
        return appealReason;
    }

    public void setAppealReason(String appealReason) {
        this.appealReason = appealReason;
    }

    public Long getAppealedAt() {
        return appealedAt;
    }

    public void setAppealedAt(Long appealedAt) {
        this.appealedAt = appealedAt;
    }

    public String getAppealResolutionNote() {
        return appealResolutionNote;
    }

    public void setAppealResolutionNote(String appealResolutionNote) {
        this.appealResolutionNote = appealResolutionNote;
    }

    public Long getAppealResolvedAt() {
        return appealResolvedAt;
    }

    public void setAppealResolvedAt(Long appealResolvedAt) {
        this.appealResolvedAt = appealResolvedAt;
    }

    public String getAppealResolvedBy() {
        return appealResolvedBy;
    }

    public void setAppealResolvedBy(String appealResolvedBy) {
        this.appealResolvedBy = appealResolvedBy;
    }

    public String getFirstReviewedBy() {
        return firstReviewedBy;
    }

    public void setFirstReviewedBy(String firstReviewedBy) {
        this.firstReviewedBy = firstReviewedBy;
    }

    public Long getFirstReviewedAt() {
        return firstReviewedAt;
    }

    public void setFirstReviewedAt(Long firstReviewedAt) {
        this.firstReviewedAt = firstReviewedAt;
    }

    public String getPayoutBatchId() {
        return payoutBatchId;
    }

    public void setPayoutBatchId(String payoutBatchId) {
        this.payoutBatchId = payoutBatchId;
    }

    public boolean hasNumericValue() {
        return numericValue != null;
    }

    public boolean hasCategoryValue() {
        return categoryValue != null && !categoryValue.trim().isEmpty();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TaskSubmission)) return false;
        TaskSubmission that = (TaskSubmission) o;
        return timestamp == that.timestamp
                && Objects.equals(taskId, that.taskId)
                && Objects.equals(participantId, that.participantId)
                && Objects.equals(numericValue, that.numericValue)
                && Objects.equals(categoryValue, that.categoryValue)
                && Objects.equals(payload, that.payload)
                && Objects.equals(submissionId, that.submissionId)
                && Objects.equals(mediaId, that.mediaId)
                && Objects.equals(reviewStatus, that.reviewStatus)
                && Objects.equals(reviewReason, that.reviewReason)
                && Objects.equals(reviewedAt, that.reviewedAt)
                && Objects.equals(reviewedBy, that.reviewedBy)
                && Objects.equals(distanceToTask, that.distanceToTask)
                && Objects.equals(distanceWarning, that.distanceWarning)
                && Objects.equals(submittedX, that.submittedX)
                && Objects.equals(submittedY, that.submittedY)
                && Objects.equals(submittedLat, that.submittedLat)
                && Objects.equals(submittedLng, that.submittedLng);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                taskId, participantId, numericValue, categoryValue, payload, timestamp,
                submissionId, mediaId, reviewStatus, reviewReason, reviewedAt, reviewedBy,
                distanceToTask, distanceWarning, submittedX, submittedY, submittedLat, submittedLng
        );
    }

    @Override
    public String toString() {
        return "TaskSubmission{"
                + "submissionId='" + submissionId + '\''
                + ", taskId='" + taskId + '\''
                + ", participantId='" + participantId + '\''
                + ", numericValue=" + numericValue
                + ", categoryValue='" + categoryValue + '\''
                + ", payload='" + payload + '\''
                + ", mediaId='" + mediaId + '\''
                + ", reviewStatus='" + reviewStatus + '\''
                + ", distanceToTask=" + distanceToTask
                + ", distanceWarning=" + distanceWarning
                + ", timestamp=" + timestamp
                + '}';
    }
}
