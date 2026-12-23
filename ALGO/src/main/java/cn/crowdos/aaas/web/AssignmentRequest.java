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
package cn.crowdos.aaas.web;

import java.util.ArrayList;
import java.util.List;

/**
 * Request DTO for {@code POST /api/v1/assign}.
 */
public class AssignmentRequest {

    private String algorithm;
    private List<ParticipantDto> participants = new ArrayList<>();
    private List<TaskDto> tasks = new ArrayList<>();

    public AssignmentRequest() {
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public List<ParticipantDto> getParticipants() {
        return participants;
    }

    public void setParticipants(List<ParticipantDto> participants) {
        this.participants = participants == null
                ? new ArrayList<ParticipantDto>()
                : new ArrayList<>(participants);
    }

    public List<TaskDto> getTasks() {
        return tasks;
    }

    public void setTasks(List<TaskDto> tasks) {
        this.tasks = tasks == null
                ? new ArrayList<TaskDto>()
                : new ArrayList<>(tasks);
    }

    /**
     * JSON representation of a candidate crowd participant.
     */
    public static class ParticipantDto {
        private String id;
        private Double longitude;
        private Double latitude;
        private List<String> skills;
        private Double reliability;
        private Double bidCost;
        private Boolean available = Boolean.TRUE;
        private String nodeType;
        private Double batteryLevel;
        private Double maxRange;
        private Double speed;
        private Double sensingRadius;
        private Double energyPerDistance;
        private Double payloadCapacity;

        public ParticipantDto() {
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public Double getLongitude() {
            return longitude;
        }

        public void setLongitude(Double longitude) {
            this.longitude = longitude;
        }

        public Double getLatitude() {
            return latitude;
        }

        public void setLatitude(Double latitude) {
            this.latitude = latitude;
        }

        public List<String> getSkills() {
            return skills;
        }

        public void setSkills(List<String> skills) {
            this.skills = skills;
        }

        public Double getReliability() {
            return reliability;
        }

        public void setReliability(Double reliability) {
            this.reliability = reliability;
        }

        public Double getBidCost() {
            return bidCost;
        }

        public void setBidCost(Double bidCost) {
            this.bidCost = bidCost;
        }

        public Boolean getAvailable() {
            return available;
        }

        public void setAvailable(Boolean available) {
            this.available = available;
        }

        public String getNodeType() {
            return nodeType;
        }

        public void setNodeType(String nodeType) {
            this.nodeType = nodeType;
        }

        public Double getBatteryLevel() {
            return batteryLevel;
        }

        public void setBatteryLevel(Double batteryLevel) {
            this.batteryLevel = batteryLevel;
        }

        public Double getMaxRange() {
            return maxRange;
        }

        public void setMaxRange(Double maxRange) {
            this.maxRange = maxRange;
        }

        public Double getSpeed() {
            return speed;
        }

        public void setSpeed(Double speed) {
            this.speed = speed;
        }

        public Double getSensingRadius() {
            return sensingRadius;
        }

        public void setSensingRadius(Double sensingRadius) {
            this.sensingRadius = sensingRadius;
        }

        public Double getEnergyPerDistance() {
            return energyPerDistance;
        }

        public void setEnergyPerDistance(Double energyPerDistance) {
            this.energyPerDistance = energyPerDistance;
        }

        public Double getPayloadCapacity() {
            return payloadCapacity;
        }

        public void setPayloadCapacity(Double payloadCapacity) {
            this.payloadCapacity = payloadCapacity;
        }
    }

    /**
     * JSON representation of a crowdsensing task and its constraints.
     */
    public static class TaskDto {
        private String id;
        private Double longitude;
        private Double latitude;
        private Double radius;
        private Double privacyEpsilon;
        private Long privacySeed;
        private List<String> requiredSkills;
        private Double minReliability;
        private Double maxBudget;
        private List<String> dependencyTaskIds;
        private List<String> allowedNodeTypes;
        private Double minBatteryLevel;
        private Double minSpeed;
        private Double minSensingRadius;
        private Double minPayloadCapacity;
        private Double requiredRange;

        public TaskDto() {
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public Double getLongitude() {
            return longitude;
        }

        public void setLongitude(Double longitude) {
            this.longitude = longitude;
        }

        public Double getLatitude() {
            return latitude;
        }

        public void setLatitude(Double latitude) {
            this.latitude = latitude;
        }

        public Double getRadius() {
            return radius;
        }

        public void setRadius(Double radius) {
            this.radius = radius;
        }

        public Double getPrivacyEpsilon() {
            return privacyEpsilon;
        }

        public void setPrivacyEpsilon(Double privacyEpsilon) {
            this.privacyEpsilon = privacyEpsilon;
        }

        public Long getPrivacySeed() {
            return privacySeed;
        }

        public void setPrivacySeed(Long privacySeed) {
            this.privacySeed = privacySeed;
        }

        public List<String> getRequiredSkills() {
            return requiredSkills;
        }

        public void setRequiredSkills(List<String> requiredSkills) {
            this.requiredSkills = requiredSkills;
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

        public List<String> getDependencyTaskIds() {
            return dependencyTaskIds;
        }

        public void setDependencyTaskIds(List<String> dependencyTaskIds) {
            this.dependencyTaskIds = dependencyTaskIds;
        }

        public List<String> getAllowedNodeTypes() {
            return allowedNodeTypes;
        }

        public void setAllowedNodeTypes(List<String> allowedNodeTypes) {
            this.allowedNodeTypes = allowedNodeTypes;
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
    }
}
