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
package cn.crowdos.kernel.constraint;

import cn.crowdos.kernel.Decomposer;

import java.util.Collections;
import java.util.List;

/**
 * Constraint requiring a participant's {@link ReliabilityCondition} to meet or exceed a minimum threshold.
 */
public class ReliabilityThresholdConstraint implements Constraint {

    private final double minReliability;

    public ReliabilityThresholdConstraint(double minReliability) {
        if (Double.isNaN(minReliability) || minReliability < 0.0 || minReliability > 1.0) {
            throw new IllegalArgumentException(
                    "Minimum reliability must be within [0.0, 1.0], got: " + minReliability
            );
        }
        this.minReliability = minReliability;
    }

    /**
     * Returns the minimum required reliability probability in {@code [0.0, 1.0]}.
     *
     * @return minimum reliability threshold
     */
    public double getMinReliability() {
        return minReliability;
    }

    @Override
    public boolean satisfy(Condition condition) {
        if (!(condition instanceof ReliabilityCondition)) {
            return false;
        }
        return ((ReliabilityCondition) condition).getReliability() >= minReliability;
    }

    @Override
    public Class<? extends Condition> getConditionClass() {
        return ReliabilityCondition.class;
    }

    @Override
    public Decomposer<Constraint> decomposer() {
        List<Class<?>> argsClass = Collections.<Class<?>>singletonList(double.class);
        List<Object> args = Collections.<Object>singletonList(minReliability);
        return new IndecomposableDecomposerGenerator(argsClass, args, ReliabilityThresholdConstraint.class);
    }

    @Override
    public String description() {
        return "ReliabilityThresholdConstraint(minReliability=" + minReliability + ")";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ReliabilityThresholdConstraint)) return false;
        ReliabilityThresholdConstraint that = (ReliabilityThresholdConstraint) o;
        return Double.compare(that.minReliability, minReliability) == 0;
    }

    @Override
    public int hashCode() {
        return Double.hashCode(minReliability);
    }

    @Override
    public String toString() {
        return description();
    }
}
