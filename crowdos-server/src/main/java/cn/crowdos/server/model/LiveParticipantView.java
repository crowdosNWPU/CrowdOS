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
 * Live participant (human or virtual worker) representation exposed by participant and snapshot APIs.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class LiveParticipantView {

    private String id;
    private String name;
    private double x;
    private double y;
    private String status = "AVAILABLE";
    private String kind = "HUMAN";
    private List<String> skills = new ArrayList<>();
    private double reliability;
    private double bidCost;
    private boolean malicious;
    private int credibility;
    private boolean trusted;
    private double totalRewards;
    private List<String> assignedTaskIds = new ArrayList<>();
    private long lastActiveAt;
    private String nodeType = "HUMAN";
    private double batteryLevel = 100.0;
    private double maxRange = 60.0;
    private double speed = 15.0;
    private double sensingRadius = 12.0;
    private double energyPerDistance = 0.20;
    private double payloadCapacity = 2.0;
    private Double perturbedX;
    private Double perturbedY;
    private Double perturbationDistance;
    private Double latitude;
    private Double longitude;
    private Double locationAccuracyMeters;
    private String userId;
    private String workerTier = V16Models.WorkerTier.TRAINEE.name();
    private int goldAttempts;
    private int goldPassed;
    private double goldAccuracy;

    public LiveParticipantView() {
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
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

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public List<String> getSkills() {
        return skills;
    }

    public void setSkills(List<String> skills) {
        this.skills = skills == null
                ? new ArrayList<String>()
                : new ArrayList<>(skills);
    }

    public double getReliability() {
        return reliability;
    }

    public void setReliability(double reliability) {
        this.reliability = reliability;
    }

    public double getBidCost() {
        return bidCost;
    }

    public void setBidCost(double bidCost) {
        this.bidCost = bidCost;
    }

    public boolean isMalicious() {
        return malicious;
    }

    public void setMalicious(boolean malicious) {
        this.malicious = malicious;
    }

    public int getCredibility() {
        return credibility;
    }

    public void setCredibility(int credibility) {
        this.credibility = credibility;
    }

    public boolean isTrusted() {
        return trusted;
    }

    public void setTrusted(boolean trusted) {
        this.trusted = trusted;
    }

    public double getTotalRewards() {
        return totalRewards;
    }

    public void setTotalRewards(double totalRewards) {
        this.totalRewards = totalRewards;
    }

    public List<String> getAssignedTaskIds() {
        return assignedTaskIds;
    }

    public void setAssignedTaskIds(List<String> assignedTaskIds) {
        this.assignedTaskIds = assignedTaskIds == null
                ? new ArrayList<String>()
                : new ArrayList<>(assignedTaskIds);
    }

    public long getLastActiveAt() {
        return lastActiveAt;
    }

    public void setLastActiveAt(long lastActiveAt) {
        this.lastActiveAt = lastActiveAt;
    }

    public String getNodeType() {
        return nodeType;
    }

    public void setNodeType(String nodeType) {
        this.nodeType = (nodeType == null || nodeType.trim().isEmpty()) ? "HUMAN" : nodeType.trim();
    }

    public double getBatteryLevel() {
        return batteryLevel;
    }

    public void setBatteryLevel(double batteryLevel) {
        this.batteryLevel = batteryLevel;
    }

    public double getMaxRange() {
        return maxRange;
    }

    public void setMaxRange(double maxRange) {
        this.maxRange = maxRange;
    }

    public double getSpeed() {
        return speed;
    }

    public void setSpeed(double speed) {
        this.speed = speed;
    }

    public double getSensingRadius() {
        return sensingRadius;
    }

    public void setSensingRadius(double sensingRadius) {
        this.sensingRadius = sensingRadius;
    }

    public double getEnergyPerDistance() {
        return energyPerDistance;
    }

    public void setEnergyPerDistance(double energyPerDistance) {
        this.energyPerDistance = energyPerDistance;
    }

    public double getPayloadCapacity() {
        return payloadCapacity;
    }

    public void setPayloadCapacity(double payloadCapacity) {
        this.payloadCapacity = payloadCapacity;
    }

    public Double getPerturbedX() {
        return perturbedX;
    }

    public void setPerturbedX(Double perturbedX) {
        this.perturbedX = perturbedX;
    }

    public Double getPerturbedY() {
        return perturbedY;
    }

    public void setPerturbedY(Double perturbedY) {
        this.perturbedY = perturbedY;
    }

    public Double getPerturbationDistance() {
        return perturbationDistance;
    }

    public void setPerturbationDistance(Double perturbationDistance) {
        this.perturbationDistance = perturbationDistance;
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

    public Double getLocationAccuracyMeters() {
        return locationAccuracyMeters;
    }

    public void setLocationAccuracyMeters(Double locationAccuracyMeters) {
        this.locationAccuracyMeters = locationAccuracyMeters;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getWorkerTier() {
        return workerTier;
    }

    public void setWorkerTier(String workerTier) {
        this.workerTier = V16Models.WorkerTier.fromString(workerTier, V16Models.WorkerTier.TRAINEE).name();
    }

    public int getGoldAttempts() {
        return goldAttempts;
    }

    public void setGoldAttempts(int goldAttempts) {
        this.goldAttempts = Math.max(0, goldAttempts);
        recomputeGoldAccuracyIfDerived();
    }

    public int getGoldPassed() {
        return goldPassed;
    }

    public void setGoldPassed(int goldPassed) {
        this.goldPassed = Math.max(0, goldPassed);
        recomputeGoldAccuracyIfDerived();
    }

    public double getGoldAccuracy() {
        return goldAccuracy;
    }

    public void setGoldAccuracy(double goldAccuracy) {
        if (Double.isFinite(goldAccuracy)) {
            this.goldAccuracy = Math.max(0.0, Math.min(1.0, goldAccuracy));
        }
    }

    private void recomputeGoldAccuracyIfDerived() {
        if (this.goldAttempts > 0) {
            this.goldAccuracy = Math.max(0.0, Math.min(1.0, (double) this.goldPassed / (double) this.goldAttempts));
        }
    }
}
