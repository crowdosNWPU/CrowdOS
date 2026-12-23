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

import cn.crowdos.kernel.Decomposer;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Constraint restricting task assignment to heterogeneous nodes whose {@link NodeCapabilityCondition}
 * satisfies platform type membership and minimum physical/energy capability thresholds.
 */
public class HeterogeneousNodeConstraint implements Constraint {

    private static final double RANGE_EPSILON = 1e-12;
    private static final HeterogeneousNodeConstraint DEFAULT_INSTANCE =
            new HeterogeneousNodeConstraint(Collections.<NodeType>emptySet(), 0.0, 0.0, 0.0, 0.0, 0.0);

    private final Set<NodeType> allowedNodeTypes;
    private final double minBatteryLevel;
    private final double minSpeed;
    private final double minSensingRadius;
    private final double minPayloadCapacity;
    private final double requiredRange;

    /**
     * Creates a {@link HeterogeneousNodeConstraint} with full threshold specification.
     *
     * @param allowedNodeTypes   permitted node types ({@code null} or empty means any {@link NodeType} is allowed)
     * @param minBatteryLevel    minimum required battery level in {@code [0.0, 100.0]}
     * @param minSpeed           minimum required speed ({@code >= 0})
     * @param minSensingRadius   minimum required sensing radius ({@code >= 0})
     * @param minPayloadCapacity minimum required payload capacity ({@code >= 0})
     * @param requiredRange      minimum required effective remaining range ({@code >= 0})
     */
    public HeterogeneousNodeConstraint(
            Collection<NodeType> allowedNodeTypes,
            double minBatteryLevel,
            double minSpeed,
            double minSensingRadius,
            double minPayloadCapacity,
            double requiredRange) {
        if (Double.isNaN(minBatteryLevel) || Double.isInfinite(minBatteryLevel)
                || minBatteryLevel < 0.0 || minBatteryLevel > 100.0) {
            throw new IllegalArgumentException(
                    "Minimum battery level must be within [0.0, 100.0], got: " + minBatteryLevel);
        }
        validateNonNegativeFinite(minSpeed, "Minimum speed");
        validateNonNegativeFinite(minSensingRadius, "Minimum sensing radius");
        validateNonNegativeFinite(minPayloadCapacity, "Minimum payload capacity");
        validateNonNegativeFinite(requiredRange, "Required range");

        if (allowedNodeTypes == null || allowedNodeTypes.isEmpty()) {
            this.allowedNodeTypes = Collections.emptySet();
        } else {
            EnumSet<NodeType> copy = EnumSet.noneOf(NodeType.class);
            for (NodeType type : allowedNodeTypes) {
                if (type == null) {
                    throw new IllegalArgumentException("Allowed node type must not be null");
                }
                copy.add(type);
            }
            this.allowedNodeTypes = Collections.unmodifiableSet(copy);
        }
        this.minBatteryLevel = normalizeZero(minBatteryLevel);
        this.minSpeed = normalizeZero(minSpeed);
        this.minSensingRadius = normalizeZero(minSensingRadius);
        this.minPayloadCapacity = normalizeZero(minPayloadCapacity);
        this.requiredRange = normalizeZero(requiredRange);
    }

    /**
     * Creates a {@link HeterogeneousNodeConstraint} restricting only the allowed node types,
     * with all numeric thresholds set to {@code 0.0}.
     *
     * @param allowedNodeTypes permitted node types (empty allows any type)
     */
    public HeterogeneousNodeConstraint(NodeType... allowedNodeTypes) {
        this(
                allowedNodeTypes == null ? Collections.<NodeType>emptyList() : Arrays.asList(allowedNodeTypes),
                0.0,
                0.0,
                0.0,
                0.0,
                0.0
        );
    }

    /**
     * Returns an unrestricted default constraint imposing no type or capability threshold.
     *
     * @return unrestricted {@link HeterogeneousNodeConstraint}
     */
    public static HeterogeneousNodeConstraint any() {
        return DEFAULT_INSTANCE;
    }

    /**
     * Convenience factory creating a constraint restricting only allowed {@link NodeType}s.
     *
     * @param allowedNodeTypes permitted node types
     * @return constraint instance
     */
    public static HeterogeneousNodeConstraint ofTypes(NodeType... allowedNodeTypes) {
        return new HeterogeneousNodeConstraint(allowedNodeTypes);
    }

    /**
     * Creates a new fluent {@link Builder} initialized to unrestricted defaults.
     *
     * @return builder instance
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the unmodifiable set of allowed {@link NodeType}s; an empty set means any type is permitted.
     *
     * @return unmodifiable allowed node type set
     */
    public Set<NodeType> getAllowedNodeTypes() {
        return allowedNodeTypes;
    }

    public double getMinBatteryLevel() {
        return minBatteryLevel;
    }

    public double getMinSpeed() {
        return minSpeed;
    }

    public double getMinSensingRadius() {
        return minSensingRadius;
    }

    public double getMinPayloadCapacity() {
        return minPayloadCapacity;
    }

    public double getRequiredRange() {
        return requiredRange;
    }

    /**
     * Checks whether the given {@link NodeType} is permitted by this constraint's type filter.
     *
     * @param nodeType candidate node type
     * @return {@code true} if {@code nodeType} is non-null and allowed
     */
    public boolean allowsNodeType(NodeType nodeType) {
        return nodeType != null && (allowedNodeTypes.isEmpty() || allowedNodeTypes.contains(nodeType));
    }

    /**
     * Returns {@code true} when this constraint imposes no node-type or capability threshold restrictions
     * (all numeric thresholds are {@code 0.0} and {@code allowedNodeTypes} is empty).
     *
     * @return {@code true} if unrestricted default
     */
    public boolean isDefault() {
        return allowedNodeTypes.isEmpty()
                && minBatteryLevel == 0.0
                && minSpeed == 0.0
                && minSensingRadius == 0.0
                && minPayloadCapacity == 0.0
                && requiredRange == 0.0;
    }

    /**
     * Returns {@code true} when at least one node-type or capability restriction is configured.
     *
     * @return {@code !isDefault()}
     */
    public boolean isRestricted() {
        return !isDefault();
    }

    @Override
    public boolean satisfy(Condition condition) {
        if (!(condition instanceof NodeCapabilityCondition)) {
            return false;
        }
        NodeCapabilityCondition cap = (NodeCapabilityCondition) condition;
        if (!allowedNodeTypes.isEmpty() && !allowedNodeTypes.contains(cap.getNodeType())) {
            return false;
        }
        if (cap.getBatteryLevel() < minBatteryLevel) {
            return false;
        }
        if (cap.getSpeed() < minSpeed) {
            return false;
        }
        if (cap.getSensingRadius() < minSensingRadius) {
            return false;
        }
        if (cap.getPayloadCapacity() < minPayloadCapacity) {
            return false;
        }
        if (requiredRange > 0.0) {
            double remainingRange = cap.effectiveRemainingRange();
            if (remainingRange <= 0.0 || remainingRange + RANGE_EPSILON < requiredRange) {
                return false;
            }
        }
        return true;
    }

    @Override
    public Class<? extends Condition> getConditionClass() {
        return NodeCapabilityCondition.class;
    }

    @Override
    public Decomposer<Constraint> decomposer() {
        List<Class<?>> argsClass = Arrays.<Class<?>>asList(
                Collection.class,
                double.class,
                double.class,
                double.class,
                double.class,
                double.class
        );
        List<Object> args = Arrays.<Object>asList(
                allowedNodeTypes,
                Double.valueOf(minBatteryLevel),
                Double.valueOf(minSpeed),
                Double.valueOf(minSensingRadius),
                Double.valueOf(minPayloadCapacity),
                Double.valueOf(requiredRange)
        );
        return new IndecomposableDecomposerGenerator(argsClass, args, HeterogeneousNodeConstraint.class);
    }

    @Override
    public String description() {
        return "HeterogeneousNodeConstraint("
                + "allowedNodeTypes=" + (allowedNodeTypes.isEmpty() ? "ANY" : allowedNodeTypes)
                + ", minBatteryLevel=" + minBatteryLevel
                + ", minSpeed=" + minSpeed
                + ", minSensingRadius=" + minSensingRadius
                + ", minPayloadCapacity=" + minPayloadCapacity
                + ", requiredRange=" + requiredRange
                + ")";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof HeterogeneousNodeConstraint)) return false;
        HeterogeneousNodeConstraint that = (HeterogeneousNodeConstraint) o;
        return Double.compare(that.minBatteryLevel, minBatteryLevel) == 0
                && Double.compare(that.minSpeed, minSpeed) == 0
                && Double.compare(that.minSensingRadius, minSensingRadius) == 0
                && Double.compare(that.minPayloadCapacity, minPayloadCapacity) == 0
                && Double.compare(that.requiredRange, requiredRange) == 0
                && Objects.equals(allowedNodeTypes, that.allowedNodeTypes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                allowedNodeTypes,
                Double.valueOf(minBatteryLevel),
                Double.valueOf(minSpeed),
                Double.valueOf(minSensingRadius),
                Double.valueOf(minPayloadCapacity),
                Double.valueOf(requiredRange)
        );
    }

    @Override
    public String toString() {
        return description();
    }

    private static void validateNonNegativeFinite(double value, String name) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and >= 0, got: " + value);
        }
    }

    private static double normalizeZero(double value) {
        return value == 0.0 ? 0.0 : value;
    }

    /**
     * Fluent builder for {@link HeterogeneousNodeConstraint}.
     */
    public static final class Builder {

        private final EnumSet<NodeType> allowedNodeTypes = EnumSet.noneOf(NodeType.class);
        private double minBatteryLevel;
        private double minSpeed;
        private double minSensingRadius;
        private double minPayloadCapacity;
        private double requiredRange;

        private Builder() {
        }

        public Builder allowedNodeTypes(Collection<NodeType> types) {
            this.allowedNodeTypes.clear();
            if (types != null) {
                for (NodeType type : types) {
                    if (type == null) {
                        throw new IllegalArgumentException("Allowed node type must not be null");
                    }
                    this.allowedNodeTypes.add(type);
                }
            }
            return this;
        }

        public Builder allowedNodeTypes(NodeType... types) {
            return allowedNodeTypes(types == null ? null : Arrays.asList(types));
        }

        public Builder allowNodeType(NodeType type) {
            if (type == null) {
                throw new IllegalArgumentException("Allowed node type must not be null");
            }
            this.allowedNodeTypes.add(type);
            return this;
        }

        public Builder minBatteryLevel(double minBatteryLevel) {
            this.minBatteryLevel = minBatteryLevel;
            return this;
        }

        public Builder minSpeed(double minSpeed) {
            this.minSpeed = minSpeed;
            return this;
        }

        public Builder minSensingRadius(double minSensingRadius) {
            this.minSensingRadius = minSensingRadius;
            return this;
        }

        public Builder minPayloadCapacity(double minPayloadCapacity) {
            this.minPayloadCapacity = minPayloadCapacity;
            return this;
        }

        public Builder requiredRange(double requiredRange) {
            this.requiredRange = requiredRange;
            return this;
        }

        public HeterogeneousNodeConstraint build() {
            return new HeterogeneousNodeConstraint(
                    allowedNodeTypes,
                    minBatteryLevel,
                    minSpeed,
                    minSensingRadius,
                    minPayloadCapacity,
                    requiredRange
            );
        }
    }
}
