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
package cn.crowdos.server.model;

import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.kernel.resource.TaskSubmission;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Live task representation exposed by task and snapshot APIs.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class LiveTaskView {

    private String id;
    private String title;
    private String description;
    private double x;
    private double y;
    private double radius;
    private String taskType = "NUMERIC";
    private String status = "READY";
    private List<String> requiredSkills = new ArrayList<>();
    private Double minReliability;
    private Double maxBudget;
    private double rewardPool;
    private List<String> dependencyTaskIds = new ArrayList<>();
    private int minSubmissions;
    private List<String> assignedParticipantIds = new ArrayList<>();
    private int submissionCount;
    private QualityReport qualityReport;
    private Map<String, Double> rewardAllocations = new LinkedHashMap<>();
    private Double trueValue;
    private long createdAt;
    private List<String> allowedNodeTypes = new ArrayList<>();
    private Double minBatteryLevel;
    private Double minSpeed;
    private Double minSensingRadius;
    private Double minPayloadCapacity;
    private Double requiredRange;
    private List<MediaItemView> mediaAttachments = new ArrayList<>();
    private String verificationMode = VerificationMode.TRO_CONSENSUS.name();
    private boolean autoSettleOnMinSubmissions = true;
    private boolean openForClaim = true;
    private boolean settled;
    private Long settledAt;
    private EvaluateTaskResponse lastTruthPreview;
    private Map<String, String> assignmentResponses = new LinkedHashMap<>();
    private String campaignId;
    private int pendingReviewCount;
    private int approvedSubmissionCount;
    private int rejectedSubmissionCount;
    private List<TaskSubmission> submissions = new ArrayList<>();
    private Double latitude;
    private Double longitude;
    private Double geofenceMeters;
    private String coordinateMode = "SIM_GRID";
    private String formTemplateId;
    private FormTemplate formSchema;
    private String referenceMediaId;
    private String referenceImageUrl;
    private boolean requireWatermark;
    private String parentTaskId;
    private String groupId;
    private String groupType = "SINGLE";
    private String bundleId;
    private Integer slaMinutes;
    private Long expiresAt;
    private Integer maxReassignCount;
    private int reassignCount;
    private Long interruptedAt;
    private String interruptReason;
    private String reusedFromSubmissionId;
    private String workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
    private boolean goldStandard;
    private Double goldExpectedNumeric;
    private Double goldNumericTolerance = V16Models.DEFAULT_GOLD_NUMERIC_TOLERANCE;
    private String goldExpectedCategory;
    private String minWorkerTier = V16Models.WorkerTier.TRAINEE.name();
    private boolean requireSecondReview;
    private List<String> annotationLabels = new ArrayList<>();
    private String creatorUserId;
    private String creatorDisplayName;
    private Long deletedAt;
    private String deletedBy;
    private String deleteReason;

    public LiveTaskView() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public double getX() {
        return x;
    }

    public void setX(double x) {
        this.x = x;
    }

    public double getY() {
        return y;
    }

    public void setY(double y) {
        this.y = y;
    }

    public double getRadius() {
        return radius;
    }

    public void setRadius(double radius) {
        this.radius = radius;
    }

    public String getTaskType() {
        return taskType;
    }

    public void setTaskType(String taskType) {
        this.taskType = taskType;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public List<String> getRequiredSkills() {
        return requiredSkills;
    }

    public void setRequiredSkills(List<String> requiredSkills) {
        this.requiredSkills = requiredSkills == null
                ? new ArrayList<String>()
                : new ArrayList<>(requiredSkills);
    }

    public Double getMinReliability() {
        return minReliability;
    }

    public void setMinReliability(Double minReliability) {
        this.minReliability = minReliability;
    }

    public Double getMaxBudget() {
        return maxBudget;
    }

    public void setMaxBudget(Double maxBudget) {
        this.maxBudget = maxBudget;
    }

    public double getRewardPool() {
        return rewardPool;
    }

    public void setRewardPool(double rewardPool) {
        this.rewardPool = rewardPool;
    }

    public List<String> getDependencyTaskIds() {
        return dependencyTaskIds;
    }

    public void setDependencyTaskIds(List<String> dependencyTaskIds) {
        this.dependencyTaskIds = dependencyTaskIds == null
                ? new ArrayList<String>()
                : new ArrayList<>(dependencyTaskIds);
    }

    public int getMinSubmissions() {
        return minSubmissions;
    }

    public void setMinSubmissions(int minSubmissions) {
        this.minSubmissions = minSubmissions;
    }

    public List<String> getAssignedParticipantIds() {
        return assignedParticipantIds;
    }

    public void setAssignedParticipantIds(List<String> assignedParticipantIds) {
        this.assignedParticipantIds = assignedParticipantIds == null
                ? new ArrayList<String>()
                : new ArrayList<>(assignedParticipantIds);
    }

    public int getSubmissionCount() {
        return submissionCount;
    }

    public void setSubmissionCount(int submissionCount) {
        this.submissionCount = submissionCount;
    }

    public QualityReport getQualityReport() {
        return qualityReport;
    }

    public void setQualityReport(QualityReport qualityReport) {
        this.qualityReport = qualityReport;
    }

    public Map<String, Double> getRewardAllocations() {
        return rewardAllocations;
    }

    public void setRewardAllocations(Map<String, Double> rewardAllocations) {
        this.rewardAllocations = rewardAllocations == null
                ? new LinkedHashMap<String, Double>()
                : new LinkedHashMap<>(rewardAllocations);
    }

    public Double getTrueValue() {
        return trueValue;
    }

    public void setTrueValue(Double trueValue) {
        this.trueValue = trueValue;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public List<String> getAllowedNodeTypes() {
        return allowedNodeTypes;
    }

    public void setAllowedNodeTypes(List<String> allowedNodeTypes) {
        this.allowedNodeTypes = allowedNodeTypes == null
                ? new ArrayList<String>()
                : new ArrayList<>(allowedNodeTypes);
    }

    public Double getMinBatteryLevel() {
        return minBatteryLevel;
    }

    public void setMinBatteryLevel(Double minBatteryLevel) {
        this.minBatteryLevel = minBatteryLevel;
    }

    public Double getMinSpeed() {
        return minSpeed;
    }

    public void setMinSpeed(Double minSpeed) {
        this.minSpeed = minSpeed;
    }

    public Double getMinSensingRadius() {
        return minSensingRadius;
    }

    public void setMinSensingRadius(Double minSensingRadius) {
        this.minSensingRadius = minSensingRadius;
    }

    public Double getMinPayloadCapacity() {
        return minPayloadCapacity;
    }

    public void setMinPayloadCapacity(Double minPayloadCapacity) {
        this.minPayloadCapacity = minPayloadCapacity;
    }

    public Double getRequiredRange() {
        return requiredRange;
    }

    public void setRequiredRange(Double requiredRange) {
        this.requiredRange = requiredRange;
    }

    public List<MediaItemView> getMediaAttachments() {
        return mediaAttachments;
    }

    public void setMediaAttachments(List<MediaItemView> mediaAttachments) {
        this.mediaAttachments = mediaAttachments == null
                ? new ArrayList<MediaItemView>()
                : new ArrayList<>(mediaAttachments);
    }

    public String getVerificationMode() {
        return verificationMode;
    }

    public void setVerificationMode(String verificationMode) {
        this.verificationMode = (verificationMode == null || verificationMode.trim().isEmpty())
                ? VerificationMode.TRO_CONSENSUS.name()
                : verificationMode.trim();
    }

    public boolean isAutoSettleOnMinSubmissions() {
        return autoSettleOnMinSubmissions;
    }

    public void setAutoSettleOnMinSubmissions(boolean autoSettleOnMinSubmissions) {
        this.autoSettleOnMinSubmissions = autoSettleOnMinSubmissions;
    }

    public boolean isOpenForClaim() {
        return openForClaim;
    }

    public void setOpenForClaim(boolean openForClaim) {
        this.openForClaim = openForClaim;
    }

    public boolean isSettled() {
        return settled;
    }

    public void setSettled(boolean settled) {
        this.settled = settled;
    }

    public Long getSettledAt() {
        return settledAt;
    }

    public void setSettledAt(Long settledAt) {
        this.settledAt = settledAt;
    }

    public EvaluateTaskResponse getLastTruthPreview() {
        return lastTruthPreview;
    }

    public void setLastTruthPreview(EvaluateTaskResponse lastTruthPreview) {
        this.lastTruthPreview = lastTruthPreview;
    }

    public Map<String, String> getAssignmentResponses() {
        return assignmentResponses;
    }

    public void setAssignmentResponses(Map<String, String> assignmentResponses) {
        this.assignmentResponses = assignmentResponses == null
                ? new LinkedHashMap<String, String>()
                : new LinkedHashMap<>(assignmentResponses);
    }

    public String getCampaignId() {
        return campaignId;
    }

    public void setCampaignId(String campaignId) {
        this.campaignId = campaignId;
    }

    public int getPendingReviewCount() {
        return pendingReviewCount;
    }

    public void setPendingReviewCount(int pendingReviewCount) {
        this.pendingReviewCount = Math.max(0, pendingReviewCount);
    }

    public int getApprovedSubmissionCount() {
        return approvedSubmissionCount;
    }

    public void setApprovedSubmissionCount(int approvedSubmissionCount) {
        this.approvedSubmissionCount = Math.max(0, approvedSubmissionCount);
    }

    public int getRejectedSubmissionCount() {
        return rejectedSubmissionCount;
    }

    public void setRejectedSubmissionCount(int rejectedSubmissionCount) {
        this.rejectedSubmissionCount = Math.max(0, rejectedSubmissionCount);
    }

    public List<TaskSubmission> getSubmissions() {
        return submissions;
    }

    public void setSubmissions(List<TaskSubmission> submissions) {
        this.submissions = submissions == null
                ? new ArrayList<TaskSubmission>()
                : new ArrayList<>(submissions);
    }

    public Double getLatitude() {
        return latitude;
    }

    public void setLatitude(Double latitude) {
        this.latitude = latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public void setLongitude(Double longitude) {
        this.longitude = longitude;
    }

    public Double getGeofenceMeters() {
        return geofenceMeters;
    }

    public void setGeofenceMeters(Double geofenceMeters) {
        this.geofenceMeters = geofenceMeters;
    }

    public String getCoordinateMode() {
        return coordinateMode;
    }

    public void setCoordinateMode(String coordinateMode) {
        this.coordinateMode = (coordinateMode == null || coordinateMode.trim().isEmpty())
                ? "SIM_GRID"
                : coordinateMode.trim();
    }

    public String getFormTemplateId() {
        return formTemplateId;
    }

    public void setFormTemplateId(String formTemplateId) {
        this.formTemplateId = formTemplateId;
    }

    public FormTemplate getFormSchema() {
        return formSchema;
    }

    public void setFormSchema(FormTemplate formSchema) {
        this.formSchema = formSchema == null ? null : new FormTemplate(formSchema);
    }

    public String getReferenceMediaId() {
        return referenceMediaId;
    }

    public void setReferenceMediaId(String referenceMediaId) {
        this.referenceMediaId = referenceMediaId;
    }

    public String getReferenceImageUrl() {
        return referenceImageUrl;
    }

    public void setReferenceImageUrl(String referenceImageUrl) {
        this.referenceImageUrl = referenceImageUrl;
    }

    public boolean isRequireWatermark() {
        return requireWatermark;
    }

    public void setRequireWatermark(boolean requireWatermark) {
        this.requireWatermark = requireWatermark;
    }

    public String getParentTaskId() {
        return parentTaskId;
    }

    public void setParentTaskId(String parentTaskId) {
        this.parentTaskId = parentTaskId;
    }

    public String getGroupId() {
        return groupId;
    }

    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public String getGroupType() {
        return groupType;
    }

    public void setGroupType(String groupType) {
        this.groupType = (groupType == null || groupType.trim().isEmpty())
                ? "SINGLE"
                : groupType.trim();
    }

    public String getBundleId() {
        return bundleId;
    }

    public void setBundleId(String bundleId) {
        this.bundleId = bundleId;
    }

    public Integer getSlaMinutes() {
        return slaMinutes;
    }

    public void setSlaMinutes(Integer slaMinutes) {
        this.slaMinutes = slaMinutes;
    }

    public Long getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Long expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Integer getMaxReassignCount() {
        return maxReassignCount;
    }

    public void setMaxReassignCount(Integer maxReassignCount) {
        this.maxReassignCount = maxReassignCount;
    }

    public int getReassignCount() {
        return reassignCount;
    }

    public void setReassignCount(int reassignCount) {
        this.reassignCount = Math.max(0, reassignCount);
    }

    public Long getInterruptedAt() {
        return interruptedAt;
    }

    public void setInterruptedAt(Long interruptedAt) {
        this.interruptedAt = interruptedAt;
    }

    public String getInterruptReason() {
        return interruptReason;
    }

    public void setInterruptReason(String interruptReason) {
        this.interruptReason = interruptReason;
    }

    public String getReusedFromSubmissionId() {
        return reusedFromSubmissionId;
    }

    public void setReusedFromSubmissionId(String reusedFromSubmissionId) {
        this.reusedFromSubmissionId = reusedFromSubmissionId;
    }

    public String getWorkspaceId() {
        return workspaceId;
    }

    public void setWorkspaceId(String workspaceId) {
        this.workspaceId = (workspaceId == null || workspaceId.trim().isEmpty())
                ? V16Models.DEFAULT_WORKSPACE_ID
                : workspaceId.trim();
    }

    public boolean isGoldStandard() {
        return goldStandard;
    }

    public void setGoldStandard(boolean goldStandard) {
        this.goldStandard = goldStandard;
    }

    public Double getGoldExpectedNumeric() {
        return goldExpectedNumeric;
    }

    public void setGoldExpectedNumeric(Double goldExpectedNumeric) {
        this.goldExpectedNumeric = goldExpectedNumeric;
    }

    public Double getGoldNumericTolerance() {
        return goldNumericTolerance;
    }

    public void setGoldNumericTolerance(Double goldNumericTolerance) {
        this.goldNumericTolerance = (goldNumericTolerance == null || !Double.isFinite(goldNumericTolerance) || goldNumericTolerance < 0.0)
                ? V16Models.DEFAULT_GOLD_NUMERIC_TOLERANCE
                : goldNumericTolerance;
    }

    public String getGoldExpectedCategory() {
        return goldExpectedCategory;
    }

    public void setGoldExpectedCategory(String goldExpectedCategory) {
        this.goldExpectedCategory = goldExpectedCategory;
    }

    public String getMinWorkerTier() {
        return minWorkerTier;
    }

    public void setMinWorkerTier(String minWorkerTier) {
        this.minWorkerTier = V16Models.WorkerTier.fromString(minWorkerTier, V16Models.WorkerTier.TRAINEE).name();
    }

    public boolean isRequireSecondReview() {
        return requireSecondReview;
    }

    public void setRequireSecondReview(boolean requireSecondReview) {
        this.requireSecondReview = requireSecondReview;
    }

    public List<String> getAnnotationLabels() {
        return annotationLabels;
    }

    public void setAnnotationLabels(List<String> annotationLabels) {
        this.annotationLabels = annotationLabels == null
                ? new ArrayList<String>()
                : new ArrayList<>(annotationLabels);
    }

    public String getCreatorUserId() {
        return creatorUserId;
    }

    public void setCreatorUserId(String creatorUserId) {
        this.creatorUserId = creatorUserId;
    }

    public String getCreatorDisplayName() {
        return creatorDisplayName;
    }

    public void setCreatorDisplayName(String creatorDisplayName) {
        this.creatorDisplayName = creatorDisplayName;
    }

    public Long getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(Long deletedAt) {
        this.deletedAt = deletedAt;
    }

    public String getDeletedBy() {
        return deletedBy;
    }

    public void setDeletedBy(String deletedBy) {
        this.deletedBy = deletedBy;
    }

    public String getDeleteReason() {
        return deleteReason;
    }

    public void setDeleteReason(String deleteReason) {
        this.deleteReason = deleteReason;
    }
}
