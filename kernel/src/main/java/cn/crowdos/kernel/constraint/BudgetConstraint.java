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
 * Constraint requiring a participant's {@link BudgetCondition} cost not to exceed {@code maxBudget}.
 */
public class BudgetConstraint implements Constraint {

    private final double maxBudget;

    public BudgetConstraint(double maxBudget) {
        if (Double.isNaN(maxBudget) || Double.isInfinite(maxBudget) || maxBudget < 0.0) {
            throw new IllegalArgumentException("Max budget must be finite and >= 0, got: " + maxBudget);
        }
        this.maxBudget = maxBudget;
    }

    /**
     * Returns the maximum permitted budget ({@code >= 0}).
     *
     * @return maximum budget
     */
    public double getMaxBudget() {
        return maxBudget;
    }

    @Override
    public boolean satisfy(Condition condition) {
        if (!(condition instanceof BudgetCondition)) {
            return false;
        }
        return ((BudgetCondition) condition).getCost() <= maxBudget;
    }

    @Override
    public Class<? extends Condition> getConditionClass() {
        return BudgetCondition.class;
    }

    @Override
    public Decomposer<Constraint> decomposer() {
        List<Class<?>> argsClass = Collections.<Class<?>>singletonList(double.class);
        List<Object> args = Collections.<Object>singletonList(maxBudget);
        return new IndecomposableDecomposerGenerator(argsClass, args, BudgetConstraint.class);
    }

    @Override
    public String description() {
        return "BudgetConstraint(maxBudget=" + maxBudget + ")";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BudgetConstraint)) return false;
        BudgetConstraint that = (BudgetConstraint) o;
        return Double.compare(that.maxBudget, maxBudget) == 0;
    }

    @Override
    public int hashCode() {
        return Double.hashCode(maxBudget);
    }

    @Override
    public String toString() {
        return description();
    }
}
