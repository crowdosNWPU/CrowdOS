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

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Constraint requiring a participant to possess a specified set of skills ({@link SkillSetCondition}).
 */
public class SkillSetConstraint implements Constraint {

    private final Set<String> requiredSkills;

    public SkillSetConstraint(Set<String> requiredSkills) {
        this((Collection<String>) requiredSkills);
    }

    public SkillSetConstraint(Collection<String> requiredSkills) {
        if (requiredSkills == null) {
            throw new IllegalArgumentException("Required skills must not be null");
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String skill : requiredSkills) {
            if (skill == null || skill.trim().isEmpty()) {
                throw new IllegalArgumentException("Required skill name must not be null or blank");
            }
            normalized.add(skill.trim());
        }
        this.requiredSkills = Collections.unmodifiableSet(normalized);
    }

    public SkillSetConstraint(String... requiredSkills) {
        this(requiredSkills == null ? null : Arrays.asList(requiredSkills));
    }

    /**
     * Returns the immutable set of skills required by this constraint.
     *
     * @return immutable required skills set
     */
    public Set<String> getRequiredSkills() {
        return requiredSkills;
    }

    /**
     * Computes the partial skill coverage ratio for the given condition, useful for multi-worker team formation.
     *
     * @param condition participant skill condition
     * @return coverage ratio in {@code [0.0, 1.0]}, or {@code 0.0} if condition is not a {@link SkillSetCondition}
     */
    public double coverageScore(Condition condition) {
        if (!(condition instanceof SkillSetCondition)) {
            return 0.0;
        }
        return ((SkillSetCondition) condition).coverageRatio(requiredSkills);
    }

    @Override
    public boolean satisfy(Condition condition) {
        if (!(condition instanceof SkillSetCondition)) {
            return false;
        }
        return ((SkillSetCondition) condition).hasAll(requiredSkills);
    }

    @Override
    public Class<? extends Condition> getConditionClass() {
        return SkillSetCondition.class;
    }

    @Override
    public Decomposer<Constraint> decomposer() {
        List<Class<?>> argsClass = Collections.<Class<?>>singletonList(Set.class);
        List<Object> args = Collections.<Object>singletonList(requiredSkills);
        return new IndecomposableDecomposerGenerator(argsClass, args, SkillSetConstraint.class);
    }

    @Override
    public String description() {
        return "SkillSetConstraint" + requiredSkills;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SkillSetConstraint)) return false;
        SkillSetConstraint that = (SkillSetConstraint) o;
        return Objects.equals(requiredSkills, that.requiredSkills);
    }

    @Override
    public int hashCode() {
        return Objects.hash(requiredSkills);
    }

    @Override
    public String toString() {
        return description();
    }
}
