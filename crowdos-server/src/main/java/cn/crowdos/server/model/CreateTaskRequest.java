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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Request DTO for creating a new live crowdsensing task via {@code POST /api/v1/tasks}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class CreateTaskRequest {

    private String title;
    private String description;
    private Double x;
    private Double y;
    private Double radius;
    private String taskType = "NUMERIC";
    private List<String> requiredSkills = new ArrayList<>();
    private Double minReliability;
    private Double maxBudget;
    private Double rewardPool;
    private List<String> dependencyTaskIds = new ArrayList<>();
    private Integer minSubmissions;
    private Double trueValue;
    private List<String> allowedNodeTypes = new ArrayList<>();
    private Double minBatteryLevel;
    private Double minSpeed;
    private Double minSensingRadius;
    private Double minPayloadCapacity;
    private Double requiredRange;
    private String verificationMode;
    private Boolean autoSettleOnMinSubmissions;
    private Boolean openForClaim;
    private Double latitude;
    private Double longitude;
    private Double geofenceMeters;
    private String coordinateMode;
    private String formTemplateId;
    private FormTemplate formSchema;
    private String referenceMediaId;
    private String referenceImageUrl;
    private Boolean requireWatermark;
    private String parentTaskId;
    private String groupId;
    private String groupType;
    private String bundleId;
    private Integer slaMinutes;
    private Long expiresAt;
    private Integer maxReassignCount;
    private String workspaceId;
    private Boolean goldStandard;
    private Double goldExpectedNumeric;
    private Double goldNumericTolerance;
    private String goldExpectedCategory;
    private String minWorkerTier;
    private boolean requireSecondReview;
    private List<String> annotationLabels = new ArrayList<>();

    public CreateTaskRequest() {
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

    public Double getX() {
        return x;
    }

    public void setX(Double x) {
        this.x = x;
    }

    public Double getY() {
        return y;
    }

    public void setY(Double y) {
        this.y = y;
    }

    public Double getRadius() {
        return radius;
    }

    public void setRadius(Double radius) {
        this.radius = radius;
    }

    public String getTaskType() {
        return taskType;
    }

    public void setTaskType(String taskType) {
        this.taskType = taskType;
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

    public Double getRewardPool() {
        return rewardPool;
    }

    public void setRewardPool(Double rewardPool) {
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

    public Integer getMinSubmissions() {
        return minSubmissions;
    }

    public void setMinSubmissions(Integer minSubmissions) {
        this.minSubmissions = minSubmissions;
    }

    public Double getTrueValue() {
        return trueValue;
    }

    public void setTrueValue(Double trueValue) {
        this.trueValue = trueValue;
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

    public String getVerificationMode() {
        return verificationMode;
    }

    public void setVerificationMode(String verificationMode) {
        this.verificationMode = verificationMode;
    }

    public Boolean getAutoSettleOnMinSubmissions() {
        return autoSettleOnMinSubmissions;
    }

    public void setAutoSettleOnMinSubmissions(Boolean autoSettleOnMinSubmissions) {
        this.autoSettleOnMinSubmissions = autoSettleOnMinSubmissions;
    }

    public Boolean getOpenForClaim() {
        return openForClaim;
    }

    public void setOpenForClaim(Boolean openForClaim) {
        this.openForClaim = openForClaim;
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
        this.coordinateMode = coordinateMode;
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
        this.formSchema = formSchema;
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

    public Boolean getRequireWatermark() {
        return requireWatermark;
    }

    public void setRequireWatermark(Boolean requireWatermark) {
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
        this.groupType = groupType;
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

    public String getWorkspaceId() {
        return workspaceId;
    }

    public void setWorkspaceId(String workspaceId) {
        this.workspaceId = workspaceId;
    }

    public Boolean getGoldStandard() {
        return goldStandard;
    }

    public void setGoldStandard(Boolean goldStandard) {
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
        this.goldNumericTolerance = goldNumericTolerance;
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
        this.minWorkerTier = minWorkerTier;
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
}
