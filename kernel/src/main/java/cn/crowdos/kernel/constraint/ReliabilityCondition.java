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

/**
 * Participant ability representing task completion reliability probability in {@code [0.0, 1.0]}.
 */
public final class ReliabilityCondition implements Condition {

    private final double reliability;

    public ReliabilityCondition(double reliability) {
        if (Double.isNaN(reliability) || reliability < 0.0 || reliability > 1.0) {
            throw new IllegalArgumentException(
                    "Reliability must be within [0.0, 1.0], got: " + reliability
            );
        }
        this.reliability = reliability;
    }

    /**
     * Returns the participant's completion reliability probability in {@code [0.0, 1.0]}.
     *
     * @return reliability value
     */
    public double getReliability() {
        return reliability;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ReliabilityCondition)) return false;
        ReliabilityCondition that = (ReliabilityCondition) o;
        return Double.compare(that.reliability, reliability) == 0;
    }

    @Override
    public int hashCode() {
        return Double.hashCode(reliability);
    }

    @Override
    public String toString() {
        return "ReliabilityCondition(" + reliability + ")";
    }
}
