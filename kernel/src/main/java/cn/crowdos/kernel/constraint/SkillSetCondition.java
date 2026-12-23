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

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Participant ability representing an immutable set of skills or sensing capabilities.
 */
public final class SkillSetCondition implements Condition {

    private final Set<String> skills;

    public SkillSetCondition(Collection<String> skills) {
        if (skills == null || skills.isEmpty()) {
            this.skills = Collections.emptySet();
        } else {
            Set<String> normalized = new LinkedHashSet<>();
            for (String skill : skills) {
                if (skill == null || skill.trim().isEmpty()) {
                    throw new IllegalArgumentException("Skill name must not be null or blank");
                }
                normalized.add(skill.trim());
            }
            this.skills = Collections.unmodifiableSet(normalized);
        }
    }

    public SkillSetCondition(String... skills) {
        this(skills == null ? Collections.<String>emptyList() : Arrays.asList(skills));
    }

    /**
     * Returns the unmodifiable set of skills possessed by this participant.
     *
     * @return immutable skill set
     */
    public Set<String> getSkills() {
        return skills;
    }

    /**
     * Checks whether this condition contains the specified skill.
     *
     * @param skill skill identifier
     * @return {@code true} if present
     */
    public boolean hasSkill(String skill) {
        return skill != null && skills.contains(skill.trim());
    }

    /**
     * Checks whether this condition contains every skill in {@code requiredSkills}.
     *
     * @param requiredSkills collection of required skill names
     * @return {@code true} if all required skills are covered (or {@code requiredSkills} is null/empty)
     */
    public boolean hasAll(Collection<String> requiredSkills) {
        if (requiredSkills == null || requiredSkills.isEmpty()) {
            return true;
        }
        for (String required : requiredSkills) {
            if (required == null || !skills.contains(required.trim())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Computes the fraction of distinct required skills covered by this skill set, in {@code [0.0, 1.0]}.
     *
     * @param requiredSkills collection of required skill names
     * @return coverage ratio in {@code [0.0, 1.0]}; returns {@code 1.0} if {@code requiredSkills} is null or empty
     */
    public double coverageRatio(Collection<String> requiredSkills) {
        if (requiredSkills == null || requiredSkills.isEmpty()) {
            return 1.0;
        }
        Set<String> distinctRequired = new LinkedHashSet<>();
        for (String required : requiredSkills) {
            if (required != null && !required.trim().isEmpty()) {
                distinctRequired.add(required.trim());
            }
        }
        if (distinctRequired.isEmpty()) {
            return 1.0;
        }
        int matched = 0;
        for (String required : distinctRequired) {
            if (skills.contains(required)) {
                matched++;
            }
        }
        return (double) matched / (double) distinctRequired.size();
    }

    public int size() {
        return skills.size();
    }

    public boolean isEmpty() {
        return skills.isEmpty();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SkillSetCondition)) return false;
        SkillSetCondition that = (SkillSetCondition) o;
        return Objects.equals(skills, that.skills);
    }

    @Override
    public int hashCode() {
        return Objects.hash(skills);
    }

    @Override
    public String toString() {
        return "SkillSetCondition" + skills;
    }
}
