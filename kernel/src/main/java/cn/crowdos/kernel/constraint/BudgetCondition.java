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
 * Participant ability representing execution cost or expected bid compensation ({@code cost >= 0}).
 */
public final class BudgetCondition implements Condition {

    private final double cost;

    public BudgetCondition(double cost) {
        if (Double.isNaN(cost) || Double.isInfinite(cost) || cost < 0.0) {
            throw new IllegalArgumentException("Cost must be finite and >= 0, got: " + cost);
        }
        this.cost = cost;
    }

    /**
     * Returns the participant's non-negative cost or bid value.
     *
     * @return cost value
     */
    public double getCost() {
        return cost;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BudgetCondition)) return false;
        BudgetCondition that = (BudgetCondition) o;
        return Double.compare(that.cost, cost) == 0;
    }

    @Override
    public int hashCode() {
        return Double.hashCode(cost);
    }

    @Override
    public String toString() {
        return "BudgetCondition(" + cost + ")";
    }
}
