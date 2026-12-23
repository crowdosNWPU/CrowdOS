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
package cn.crowdos.kernel.constraint;

import java.util.Objects;

/**
 * Immutable participant {@code @ability} condition capturing physical platform capabilities
 * and battery/energy state for Human-Machine-Thing (HMT) heterogeneous nodes.
 */
public final class NodeCapabilityCondition implements Condition {

    private static final double RANGE_EPSILON = 1e-12;

    private final NodeType nodeType;
    private final double batteryLevel;
    private final double maxRange;
    private final double speed;
    private final double sensingRadius;
    private final double energyPerDistance;
    private final double payloadCapacity;

    /**
     * Creates an immutable {@link NodeCapabilityCondition}.
     *
     * @param nodeType          physical node type (non-null)
     * @param batteryLevel      remaining battery percentage in {@code [0.0, 100.0]}
     * @param maxRange          maximum operational travel range ({@code > 0})
     * @param speed             nominal travel speed ({@code > 0})
     * @param sensingRadius     effective sensing coverage radius ({@code > 0})
     * @param energyPerDistance battery percentage consumed per unit world distance ({@code >= 0})
     * @param payloadCapacity   maximum equipment or cargo payload capacity ({@code >= 0})
     */
    public NodeCapabilityCondition(
            NodeType nodeType,
            double batteryLevel,
            double maxRange,
            double speed,
            double sensingRadius,
            double energyPerDistance,
            double payloadCapacity) {
        if (nodeType == null) {
            throw new IllegalArgumentException("NodeType must not be null");
        }
        if (Double.isNaN(batteryLevel) || Double.isInfinite(batteryLevel)
                || batteryLevel < 0.0 || batteryLevel > 100.0) {
            throw new IllegalArgumentException(
                    "Battery level must be within [0.0, 100.0], got: " + batteryLevel);
        }
        validatePositiveFinite(maxRange, "Max range");
        validatePositiveFinite(speed, "Speed");
        validatePositiveFinite(sensingRadius, "Sensing radius");
        validateNonNegativeFinite(energyPerDistance, "Energy per distance");
        validateNonNegativeFinite(payloadCapacity, "Payload capacity");

        this.nodeType = nodeType;
        this.batteryLevel = normalizeZero(batteryLevel);
        this.maxRange = maxRange;
        this.speed = speed;
        this.sensingRadius = sensingRadius;
        this.energyPerDistance = normalizeZero(energyPerDistance);
        this.payloadCapacity = normalizeZero(payloadCapacity);
    }

    /**
     * Returns the default physical capability profile for the given {@link NodeType}.
     *
     * <p>If {@code nodeType} is {@code null}, defaults to {@link NodeType#HUMAN}.</p>
     * <ul>
     *   <li>{@link NodeType#HUMAN}: battery=100, maxRange=60, speed=15, sensingRadius=12,
     *       energyPerDistance=0.20, payloadCapacity=2.0</li>
     *   <li>{@link NodeType#UAV}: battery=100, maxRange=140, speed=40, sensingRadius=28,
     *       energyPerDistance=0.85, payloadCapacity=5.0</li>
     *   <li>{@link NodeType#VEHICLE}: battery=100, maxRange=250, speed=30, sensingRadius=20,
     *       energyPerDistance=0.35, payloadCapacity=50.0</li>
     * </ul>
     *
     * @param nodeType physical node type (defaults to {@link NodeType#HUMAN} when {@code null})
     * @return default {@link NodeCapabilityCondition}
     */
    public static NodeCapabilityCondition defaultFor(NodeType nodeType) {
        NodeType resolved = (nodeType == null) ? NodeType.HUMAN : nodeType;
        switch (resolved) {
            case UAV:
                return new NodeCapabilityCondition(NodeType.UAV, 100.0, 140.0, 40.0, 28.0, 0.85, 5.0);
            case VEHICLE:
                return new NodeCapabilityCondition(NodeType.VEHICLE, 100.0, 250.0, 30.0, 20.0, 0.35, 50.0);
            case HUMAN:
            default:
                return new NodeCapabilityCondition(NodeType.HUMAN, 100.0, 60.0, 15.0, 12.0, 0.20, 2.0);
        }
    }

    public NodeType getNodeType() {
        return nodeType;
    }

    public double getBatteryLevel() {
        return batteryLevel;
    }

    public double getMaxRange() {
        return maxRange;
    }

    public double getSpeed() {
        return speed;
    }

    public double getSensingRadius() {
        return sensingRadius;
    }

    public double getEnergyPerDistance() {
        return energyPerDistance;
    }

    public double getPayloadCapacity() {
        return payloadCapacity;
    }

    /**
     * Returns whether this node's battery is fully depleted ({@code batteryLevel <= 0}).
     *
     * @return {@code true} if battery level is {@code 0.0}
     */
    public boolean isDepleted() {
        return batteryLevel <= 0.0;
    }

    /**
     * Computes the maximum distance this node can currently travel given both its hardware
     * {@code maxRange} and its remaining battery energy.
     *
     * <p>Returns {@code 0.0} when {@code batteryLevel <= 0.0}; returns {@code maxRange} when
     * {@code energyPerDistance == 0.0} and {@code batteryLevel > 0.0}; otherwise returns
     * {@code Math.min(maxRange, batteryLevel / energyPerDistance)}.</p>
     *
     * @return effective remaining travel range ({@code >= 0})
     */
    public double effectiveRemainingRange() {
        if (batteryLevel <= 0.0) {
            return 0.0;
        }
        if (energyPerDistance <= 0.0) {
            return maxRange;
        }
        return Math.min(maxRange, batteryLevel / energyPerDistance);
    }

    /**
     * Computes the battery percentage required to travel {@code distance} world units.
     *
     * @param distance non-negative finite travel distance
     * @return required battery percentage ({@code distance * energyPerDistance})
     */
    public double energyRequired(double distance) {
        validateNonNegativeFinite(distance, "Distance");
        return normalizeZero(distance * energyPerDistance);
    }

    /**
     * Determines whether this node can reach a destination at {@code distance} world units
     * within both its {@code maxRange} and remaining battery energy.
     *
     * @param distance non-negative finite travel distance
     * @return {@code true} if reachable
     */
    public boolean canReach(double distance) {
        validateNonNegativeFinite(distance, "Distance");
        if (distance == 0.0) {
            return true;
        }
        if (batteryLevel <= 0.0) {
            return false;
        }
        return distance <= maxRange && energyRequired(distance) <= batteryLevel + RANGE_EPSILON;
    }

    /**
     * Returns a new {@link NodeCapabilityCondition} reflecting battery depletion after traveling
     * {@code distance} world units, clamped at {@code 0.0}.
     *
     * @param distance non-negative finite distance traveled
     * @return updated immutable capability condition
     */
    public NodeCapabilityCondition consumeEnergy(double distance) {
        double consumed = energyRequired(distance);
        double updatedBattery = Math.max(0.0, batteryLevel - consumed);
        if (Double.compare(updatedBattery, batteryLevel) == 0) {
            return this;
        }
        return new NodeCapabilityCondition(
                nodeType,
                updatedBattery,
                maxRange,
                speed,
                sensingRadius,
                energyPerDistance,
                payloadCapacity
        );
    }

    /**
     * Returns a new {@link NodeCapabilityCondition} with battery increased by {@code delta},
     * clamped at {@code 100.0}.
     *
     * @param delta non-negative finite battery percentage to add
     * @return updated immutable capability condition
     */
    public NodeCapabilityCondition recharge(double delta) {
        validateNonNegativeFinite(delta, "Recharge delta");
        double updatedBattery = Math.min(100.0, batteryLevel + delta);
        if (Double.compare(updatedBattery, batteryLevel) == 0) {
            return this;
        }
        return new NodeCapabilityCondition(
                nodeType,
                updatedBattery,
                maxRange,
                speed,
                sensingRadius,
                energyPerDistance,
                payloadCapacity
        );
    }

    /**
     * Returns a new {@link NodeCapabilityCondition} with the exact specified battery level.
     *
     * @param newBatteryLevel battery percentage in {@code [0.0, 100.0]}
     * @return updated immutable capability condition
     */
    public NodeCapabilityCondition withBatteryLevel(double newBatteryLevel) {
        if (Double.compare(normalizeZero(newBatteryLevel), batteryLevel) == 0
                && !Double.isNaN(newBatteryLevel) && !Double.isInfinite(newBatteryLevel)
                && newBatteryLevel >= 0.0 && newBatteryLevel <= 100.0) {
            return this;
        }
        return new NodeCapabilityCondition(
                nodeType,
                newBatteryLevel,
                maxRange,
                speed,
                sensingRadius,
                energyPerDistance,
                payloadCapacity
        );
    }

    private static void validatePositiveFinite(double value, String name) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value <= 0.0) {
            throw new IllegalArgumentException(name + " must be finite and > 0, got: " + value);
        }
    }

    private static void validateNonNegativeFinite(double value, String name) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and >= 0, got: " + value);
        }
    }

    private static double normalizeZero(double value) {
        return value == 0.0 ? 0.0 : value;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof NodeCapabilityCondition)) return false;
        NodeCapabilityCondition that = (NodeCapabilityCondition) o;
        return nodeType == that.nodeType
                && Double.compare(that.batteryLevel, batteryLevel) == 0
                && Double.compare(that.maxRange, maxRange) == 0
                && Double.compare(that.speed, speed) == 0
                && Double.compare(that.sensingRadius, sensingRadius) == 0
                && Double.compare(that.energyPerDistance, energyPerDistance) == 0
                && Double.compare(that.payloadCapacity, payloadCapacity) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                nodeType,
                Double.valueOf(batteryLevel),
                Double.valueOf(maxRange),
                Double.valueOf(speed),
                Double.valueOf(sensingRadius),
                Double.valueOf(energyPerDistance),
                Double.valueOf(payloadCapacity)
        );
    }

    @Override
    public String toString() {
        return "NodeCapabilityCondition{"
                + "nodeType=" + nodeType
                + ", batteryLevel=" + batteryLevel
                + ", maxRange=" + maxRange
                + ", speed=" + speed
                + ", sensingRadius=" + sensingRadius
                + ", energyPerDistance=" + energyPerDistance
                + ", payloadCapacity=" + payloadCapacity
                + '}';
    }
}
