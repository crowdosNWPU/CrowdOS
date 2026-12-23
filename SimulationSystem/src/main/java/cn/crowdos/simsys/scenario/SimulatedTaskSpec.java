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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * JSON-serializable specification of a simulated crowdsourcing or sensing task.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SimulatedTaskSpec {

    private String id;
    private double x;
    private double y;
    private double radius = 50.0;
    private List<String> requiredSkills = new ArrayList<>();
    private Double minReliability;
    private Double maxBudget;
    private List<String> dependencyTaskIds = new ArrayList<>();
    private int arrivalSlot = 0;
    private int deadlineSlot = 0;
    private Double trueValue;

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public SimulatedTaskSpec() {
    }

    public SimulatedTaskSpec(
            String id,
            double x,
            double y,
            double radius,
            List<String> requiredSkills,
            Double minReliability,
            Double maxBudget,
            List<String> dependencyTaskIds,
            int arrivalSlot,
            int deadlineSlot,
            Double trueValue) {
        this.id = id == null ? null : id.trim();
        this.x = x;
        this.y = y;
        this.radius = radius;
        setRequiredSkills(requiredSkills);
        this.minReliability = minReliability;
        this.maxBudget = maxBudget;
        setDependencyTaskIds(dependencyTaskIds);
        this.arrivalSlot = arrivalSlot;
        this.deadlineSlot = deadlineSlot;
        this.trueValue = trueValue;
        validate();
    }

    /**
     * Validates all field invariants for this task specification.
     */
    public void validate() {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Task id must not be null or blank");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Task coordinates must be finite: (" + x + ", " + y + ")");
        }
        if (!Double.isFinite(radius) || radius <= 0.0) {
            throw new IllegalArgumentException("Task radius must be finite and > 0, got: " + radius);
        }
        if (minReliability != null && (!Double.isFinite(minReliability) || minReliability < 0.0 || minReliability > 1.0)) {
            throw new IllegalArgumentException("Task minReliability must be within [0.0, 1.0], got: " + minReliability);
        }
        if (maxBudget != null && (!Double.isFinite(maxBudget) || maxBudget < 0.0)) {
            throw new IllegalArgumentException("Task maxBudget must be finite and >= 0, got: " + maxBudget);
        }
        if (arrivalSlot < 0) {
            throw new IllegalArgumentException("Task arrivalSlot must be >= 0, got: " + arrivalSlot);
        }
        if (deadlineSlot < arrivalSlot) {
            throw new IllegalArgumentException(
                    "Task deadlineSlot (" + deadlineSlot + ") must be >= arrivalSlot (" + arrivalSlot + ")"
            );
        }
        if (trueValue != null && !Double.isFinite(trueValue)) {
            throw new IllegalArgumentException("Task trueValue must be finite, got: " + trueValue);
        }
        if (requiredSkills != null) {
            for (String skill : requiredSkills) {
                if (skill == null || skill.trim().isEmpty()) {
                    throw new IllegalArgumentException("Task required skill must not be null or blank");
                }
            }
        }
        if (dependencyTaskIds != null) {
            for (String depId : dependencyTaskIds) {
                if (depId == null || depId.trim().isEmpty()) {
                    throw new IllegalArgumentException("Task dependency id must not be null or blank");
                }
                if (id.trim().equals(depId.trim())) {
                    throw new IllegalArgumentException("Task '" + id + "' cannot depend on itself");
                }
            }
        }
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

    public double getRadius() {
        return radius;
    }

    public void setRadius(double radius) {
        this.radius = radius;
    }

    public List<String> getRequiredSkills() {
        return requiredSkills == null
                ? Collections.<String>emptyList()
                : Collections.unmodifiableList(requiredSkills);
    }

    public void setRequiredSkills(List<String> requiredSkills) {
        if (requiredSkills == null) {
            this.requiredSkills = new ArrayList<>();
        } else {
            List<String> cleaned = new ArrayList<>(requiredSkills.size());
            for (String skill : requiredSkills) {
                if (skill != null && !skill.trim().isEmpty()) {
                    cleaned.add(skill.trim());
                } else {
                    cleaned.add(skill);
                }
            }
            this.requiredSkills = cleaned;
        }
    }

    public Double getMinReliability() {
        return minReliability;
    }

    public void setMinReliability(Double minReliability) {
        this.minReliability = minReliability;
    }

    public Double getMaxBudget() {
        return maxBudget;
    }

    public void setMaxBudget(Double maxBudget) {
        this.maxBudget = maxBudget;
    }

    public List<String> getDependencyTaskIds() {
        return dependencyTaskIds == null
                ? Collections.<String>emptyList()
                : Collections.unmodifiableList(dependencyTaskIds);
    }

    public void setDependencyTaskIds(List<String> dependencyTaskIds) {
        if (dependencyTaskIds == null) {
            this.dependencyTaskIds = new ArrayList<>();
        } else {
            List<String> cleaned = new ArrayList<>(dependencyTaskIds.size());
            for (String dep : dependencyTaskIds) {
                if (dep != null && !dep.trim().isEmpty()) {
                    cleaned.add(dep.trim());
                } else {
                    cleaned.add(dep);
                }
            }
            this.dependencyTaskIds = cleaned;
        }
    }

    public int getArrivalSlot() {
        return arrivalSlot;
    }

    public void setArrivalSlot(int arrivalSlot) {
        this.arrivalSlot = arrivalSlot;
    }

    public int getDeadlineSlot() {
        return deadlineSlot;
    }

    public void setDeadlineSlot(int deadlineSlot) {
        this.deadlineSlot = deadlineSlot;
    }

    public Double getTrueValue() {
        return trueValue;
    }

    public void setTrueValue(Double trueValue) {
        this.trueValue = trueValue;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SimulatedTaskSpec)) return false;
        SimulatedTaskSpec that = (SimulatedTaskSpec) o;
        return Double.compare(that.x, x) == 0
                && Double.compare(that.y, y) == 0
                && Double.compare(that.radius, radius) == 0
                && arrivalSlot == that.arrivalSlot
                && deadlineSlot == that.deadlineSlot
                && Objects.equals(id, that.id)
                && Objects.equals(requiredSkills, that.requiredSkills)
                && Objects.equals(minReliability, that.minReliability)
                && Objects.equals(maxBudget, that.maxBudget)
                && Objects.equals(dependencyTaskIds, that.dependencyTaskIds)
                && Objects.equals(trueValue, that.trueValue);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                id, x, y, radius, requiredSkills, minReliability, maxBudget,
                dependencyTaskIds, arrivalSlot, deadlineSlot, trueValue
        );
    }

    @Override
    public String toString() {
        return "SimulatedTaskSpec{"
                + "id='" + id + '\''
                + ", x=" + x
                + ", y=" + y
                + ", radius=" + radius
                + ", requiredSkills=" + requiredSkills
                + ", minReliability=" + minReliability
                + ", maxBudget=" + maxBudget
                + ", dependencyTaskIds=" + dependencyTaskIds
                + ", arrivalSlot=" + arrivalSlot
                + ", deadlineSlot=" + deadlineSlot
                + ", trueValue=" + trueValue
                + '}';
    }
}
