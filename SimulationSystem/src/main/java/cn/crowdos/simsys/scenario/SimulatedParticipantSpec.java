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
package cn.crowdos.simsys.scenario;

import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * JSON-serializable specification of a simulated crowdsourcing participant,
 * including optional Human-Machine-Thing (HMT) heterogeneous platform capabilities.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SimulatedParticipantSpec {

    private String id;
    private double x;
    private double y;
    private List<String> skills = new ArrayList<>();
    private double reliability = 1.0;
    private double bidCost = 0.0;
    private int arrivalSlot = 0;
    private boolean available = true;
    private NodeType nodeType = NodeType.HUMAN;
    private Double batteryLevel;
    private Double maxRange;
    private Double speed;
    private Double sensingRadius;
    private Double energyPerDistance;
    private Double payloadCapacity;

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public SimulatedParticipantSpec() {
    }

    public SimulatedParticipantSpec(
            String id,
            double x,
            double y,
            List<String> skills,
            double reliability,
            double bidCost,
            int arrivalSlot,
            boolean available) {
        this(
                id, x, y, skills, reliability, bidCost, arrivalSlot, available,
                NodeType.HUMAN, null, null, null, null, null, null
        );
    }

    public SimulatedParticipantSpec(
            String id,
            double x,
            double y,
            List<String> skills,
            double reliability,
            double bidCost,
            int arrivalSlot,
            boolean available,
            NodeType nodeType,
            Double batteryLevel,
            Double maxRange,
            Double speed,
            Double sensingRadius,
            Double energyPerDistance,
            Double payloadCapacity) {
        this.id = id;
        this.x = x;
        this.y = y;
        setSkills(skills);
        this.reliability = reliability;
        this.bidCost = bidCost;
        this.arrivalSlot = arrivalSlot;
        this.available = available;
        this.nodeType = (nodeType == null) ? NodeType.HUMAN : nodeType;
        this.batteryLevel = batteryLevel;
        this.maxRange = maxRange;
        this.speed = speed;
        this.sensingRadius = sensingRadius;
        this.energyPerDistance = energyPerDistance;
        this.payloadCapacity = payloadCapacity;
        validate();
    }

    /**
     * Validates all field invariants for this participant specification.
     */
    public void validate() {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Participant id must not be null or blank");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Participant coordinates must be finite: (" + x + ", " + y + ")");
        }
        if (!Double.isFinite(reliability) || reliability < 0.0 || reliability > 1.0) {
            throw new IllegalArgumentException("Participant reliability must be within [0.0, 1.0], got: " + reliability);
        }
        if (!Double.isFinite(bidCost) || bidCost < 0.0) {
            throw new IllegalArgumentException("Participant bidCost must be finite and >= 0, got: " + bidCost);
        }
        if (arrivalSlot < 0) {
            throw new IllegalArgumentException("Participant arrivalSlot must be >= 0, got: " + arrivalSlot);
        }
        if (skills != null) {
            for (String skill : skills) {
                if (skill == null || skill.trim().isEmpty()) {
                    throw new IllegalArgumentException("Participant skill must not be null or blank");
                }
            }
        }
        if (nodeType == null) {
            this.nodeType = NodeType.HUMAN;
        }
        if (batteryLevel != null
                && (!Double.isFinite(batteryLevel.doubleValue())
                || batteryLevel.doubleValue() < 0.0
                || batteryLevel.doubleValue() > 100.0)) {
            throw new IllegalArgumentException(
                    "Participant batteryLevel must be within [0.0, 100.0], got: " + batteryLevel
            );
        }
        if (maxRange != null && (!Double.isFinite(maxRange.doubleValue()) || maxRange.doubleValue() <= 0.0)) {
            throw new IllegalArgumentException("Participant maxRange must be finite and > 0, got: " + maxRange);
        }
        if (speed != null && (!Double.isFinite(speed.doubleValue()) || speed.doubleValue() <= 0.0)) {
            throw new IllegalArgumentException("Participant speed must be finite and > 0, got: " + speed);
        }
        if (sensingRadius != null
                && (!Double.isFinite(sensingRadius.doubleValue()) || sensingRadius.doubleValue() <= 0.0)) {
            throw new IllegalArgumentException(
                    "Participant sensingRadius must be finite and > 0, got: " + sensingRadius
            );
        }
        if (energyPerDistance != null
                && (!Double.isFinite(energyPerDistance.doubleValue()) || energyPerDistance.doubleValue() < 0.0)) {
            throw new IllegalArgumentException(
                    "Participant energyPerDistance must be finite and >= 0, got: " + energyPerDistance
            );
        }
        if (payloadCapacity != null
                && (!Double.isFinite(payloadCapacity.doubleValue()) || payloadCapacity.doubleValue() < 0.0)) {
            throw new IllegalArgumentException(
                    "Participant payloadCapacity must be finite and >= 0, got: " + payloadCapacity
            );
        }
    }

    /**
     * Resolves an immutable {@link NodeCapabilityCondition} for this participant,
     * falling back to {@link NodeCapabilityCondition#defaultFor(NodeType)} for any null field.
     *
     * @return resolved node capability condition
     */
    @JsonIgnore
    public NodeCapabilityCondition toNodeCapabilityCondition() {
        NodeType resolvedType = (nodeType == null) ? NodeType.HUMAN : nodeType;
        NodeCapabilityCondition defaults = NodeCapabilityCondition.defaultFor(resolvedType);
        return new NodeCapabilityCondition(
                resolvedType,
                batteryLevel != null ? batteryLevel.doubleValue() : defaults.getBatteryLevel(),
                maxRange != null ? maxRange.doubleValue() : defaults.getMaxRange(),
                speed != null ? speed.doubleValue() : defaults.getSpeed(),
                sensingRadius != null ? sensingRadius.doubleValue() : defaults.getSensingRadius(),
                energyPerDistance != null ? energyPerDistance.doubleValue() : defaults.getEnergyPerDistance(),
                payloadCapacity != null ? payloadCapacity.doubleValue() : defaults.getPayloadCapacity()
        );
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id == null ? null : id.trim();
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

    public List<String> getSkills() {
        return skills == null ? Collections.<String>emptyList() : Collections.unmodifiableList(skills);
    }

    public void setSkills(List<String> skills) {
        if (skills == null) {
            this.skills = new ArrayList<>();
        } else {
            List<String> cleaned = new ArrayList<>(skills.size());
            for (String skill : skills) {
                if (skill != null && !skill.trim().isEmpty()) {
                    cleaned.add(skill.trim());
                } else {
                    cleaned.add(skill);
                }
            }
            this.skills = cleaned;
        }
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

    public int getArrivalSlot() {
        return arrivalSlot;
    }

    public void setArrivalSlot(int arrivalSlot) {
        this.arrivalSlot = arrivalSlot;
    }

    public boolean isAvailable() {
        return available;
    }

    public void setAvailable(boolean available) {
        this.available = available;
    }

    public NodeType getNodeType() {
        return nodeType == null ? NodeType.HUMAN : nodeType;
    }

    public void setNodeType(NodeType nodeType) {
        this.nodeType = (nodeType == null) ? NodeType.HUMAN : nodeType;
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

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SimulatedParticipantSpec)) return false;
        SimulatedParticipantSpec that = (SimulatedParticipantSpec) o;
        return Double.compare(that.x, x) == 0
                && Double.compare(that.y, y) == 0
                && Double.compare(that.reliability, reliability) == 0
                && Double.compare(that.bidCost, bidCost) == 0
                && arrivalSlot == that.arrivalSlot
                && available == that.available
                && Objects.equals(id, that.id)
                && Objects.equals(skills, that.skills)
                && getNodeType() == that.getNodeType()
                && Objects.equals(batteryLevel, that.batteryLevel)
                && Objects.equals(maxRange, that.maxRange)
                && Objects.equals(speed, that.speed)
                && Objects.equals(sensingRadius, that.sensingRadius)
                && Objects.equals(energyPerDistance, that.energyPerDistance)
                && Objects.equals(payloadCapacity, that.payloadCapacity);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                id, x, y, skills, reliability, bidCost, arrivalSlot, available,
                getNodeType(), batteryLevel, maxRange, speed, sensingRadius,
                energyPerDistance, payloadCapacity
        );
    }

    @Override
    public String toString() {
        return "SimulatedParticipantSpec{"
                + "id='" + id + '\''
                + ", x=" + x
                + ", y=" + y
                + ", skills=" + skills
                + ", reliability=" + reliability
                + ", bidCost=" + bidCost
                + ", arrivalSlot=" + arrivalSlot
                + ", available=" + available
                + ", nodeType=" + getNodeType()
                + ", batteryLevel=" + batteryLevel
                + ", maxRange=" + maxRange
                + ", speed=" + speed
                + ", sensingRadius=" + sensingRadius
                + ", energyPerDistance=" + energyPerDistance
                + ", payloadCapacity=" + payloadCapacity
                + '}';
    }
}
