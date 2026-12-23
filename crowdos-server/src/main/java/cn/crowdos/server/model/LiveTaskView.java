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
}
