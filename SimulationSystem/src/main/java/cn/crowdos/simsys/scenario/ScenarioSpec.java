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

import cn.crowdos.kernel.resource.Task;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Complete JSON-serializable simulation scenario definition containing participants, tasks,
 * spatial boundaries, time slots, and optional metadata.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ScenarioSpec {

    private String name = "unnamed-scenario";
    private String description = "";
    private long seed = 42L;
    private int timeSlots = 1;
    private double areaWidth = 100.0;
    private double areaHeight = 100.0;
    private List<SimulatedParticipantSpec> participants = new ArrayList<>();
    private List<SimulatedTaskSpec> tasks = new ArrayList<>();
    private Map<String, Object> metadata = new LinkedHashMap<>();

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public ScenarioSpec() {
    }

    public ScenarioSpec(
            String name,
            String description,
            long seed,
            int timeSlots,
            double areaWidth,
            double areaHeight,
            List<SimulatedParticipantSpec> participants,
            List<SimulatedTaskSpec> tasks,
            Map<String, Object> metadata) {
        this.name = (name == null || name.trim().isEmpty()) ? "unnamed-scenario" : name.trim();
        this.description = description == null ? "" : description;
        this.seed = seed;
        this.timeSlots = timeSlots;
        this.areaWidth = areaWidth;
        this.areaHeight = areaHeight;
        setParticipants(participants);
        setTasks(tasks);
        setMetadata(metadata);
        validate();
    }

    /**
     * Validates scenario dimensions, unique IDs, all participant/task specifications,
     * and acyclic task dependency references.
     */
    public void validate() {
        if (timeSlots < 1) {
            throw new IllegalArgumentException("Scenario timeSlots must be >= 1, got: " + timeSlots);
        }
        if (!Double.isFinite(areaWidth) || areaWidth <= 0.0 || !Double.isFinite(areaHeight) || areaHeight <= 0.0) {
            throw new IllegalArgumentException(
                    "Scenario areaWidth and areaHeight must be finite and > 0, got: " + areaWidth + " x " + areaHeight
            );
        }
        Set<String> participantIds = new LinkedHashSet<>();
        for (SimulatedParticipantSpec p : participants) {
            if (p == null) {
                throw new IllegalArgumentException("Scenario participants list must not contain null");
            }
            p.validate();
            if (!participantIds.add(p.getId())) {
                throw new IllegalArgumentException("Duplicate participant id: " + p.getId());
            }
        }
        Map<String, SimulatedTaskSpec> taskById = new LinkedHashMap<>();
        for (SimulatedTaskSpec t : tasks) {
            if (t == null) {
                throw new IllegalArgumentException("Scenario tasks list must not contain null");
            }
            t.validate();
            if (taskById.put(t.getId(), t) != null) {
                throw new IllegalArgumentException("Duplicate task id: " + t.getId());
            }
        }
        // Validate DAG references and acyclicity
        computeTopologicalTaskOrder(taskById);
    }

    /**
     * Instantiates {@link SimParticipant} objects preserving scenario participant order.
     *
     * @return list of instantiated participants
     */
    public List<SimParticipant> instantiateParticipants() {
        validate();
        List<SimParticipant> result = new ArrayList<>(participants.size());
        for (SimulatedParticipantSpec spec : participants) {
            result.add(new SimParticipant(spec));
        }
        return result;
    }

    /**
     * Instantiates {@link SimTask} objects with wired {@link cn.crowdos.kernel.constraint.DependenceConstraint}
     * predecessor references, returned in the original scenario task order.
     *
     * @return list of instantiated tasks
     */
    public List<SimTask> instantiateTasks() {
        validate();
        Map<String, SimulatedTaskSpec> taskById = new LinkedHashMap<>();
        for (SimulatedTaskSpec spec : tasks) {
            taskById.put(spec.getId(), spec);
        }
        List<String> topoOrder = computeTopologicalTaskOrder(taskById);
        Map<String, SimTask> builtById = new LinkedHashMap<>();
        for (String taskId : topoOrder) {
            SimulatedTaskSpec spec = taskById.get(taskId);
            List<Task> predecessors = new ArrayList<>();
            for (String depId : spec.getDependencyTaskIds()) {
                SimTask pred = builtById.get(depId);
                if (pred == null) {
                    throw new IllegalStateException("Missing topological predecessor: " + depId);
                }
                predecessors.add(pred);
            }
            builtById.put(taskId, new SimTask(spec, predecessors));
        }
        List<SimTask> ordered = new ArrayList<>(tasks.size());
        for (SimulatedTaskSpec spec : tasks) {
            ordered.add(builtById.get(spec.getId()));
        }
        return ordered;
    }

    /**
     * Computes a deterministic topological ordering of task IDs (Kahn's algorithm preserving input order).
     *
     * @return list of task IDs where every dependency appears before its dependents
     */
    @JsonIgnore
    public List<String> getTopologicalTaskIds() {
        Map<String, SimulatedTaskSpec> taskById = new LinkedHashMap<>();
        for (SimulatedTaskSpec spec : tasks) {
            if (spec != null) {
                taskById.put(spec.getId(), spec);
            }
        }
        return computeTopologicalTaskOrder(taskById);
    }

    private static List<String> computeTopologicalTaskOrder(Map<String, SimulatedTaskSpec> taskById) {
        Map<String, Integer> inDegree = new LinkedHashMap<>();
        Map<String, List<String>> dependents = new LinkedHashMap<>();
        for (String id : taskById.keySet()) {
            inDegree.put(id, 0);
            dependents.put(id, new ArrayList<String>());
        }
        for (SimulatedTaskSpec spec : taskById.values()) {
            Set<String> seenDeps = new LinkedHashSet<>();
            for (String depId : spec.getDependencyTaskIds()) {
                if (!taskById.containsKey(depId)) {
                    throw new IllegalArgumentException(
                            "Task '" + spec.getId() + "' depends on unknown task '" + depId + "'"
                    );
                }
                if (seenDeps.add(depId)) {
                    dependents.get(depId).add(spec.getId());
                    inDegree.put(spec.getId(), inDegree.get(spec.getId()) + 1);
                }
            }
        }

        List<String> queue = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : inDegree.entrySet()) {
            if (entry.getValue() == 0) {
                queue.add(entry.getKey());
            }
        }

        List<String> order = new ArrayList<>(taskById.size());
        int cursor = 0;
        while (cursor < queue.size()) {
            String current = queue.get(cursor++);
            order.add(current);
            for (String next : dependents.get(current)) {
                int deg = inDegree.get(next) - 1;
                inDegree.put(next, deg);
                if (deg == 0) {
                    queue.add(next);
                }
            }
        }

        if (order.size() != taskById.size()) {
            throw new IllegalArgumentException("Task dependencies contain a cycle");
        }
        return order;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = (name == null || name.trim().isEmpty()) ? "unnamed-scenario" : name.trim();
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description == null ? "" : description;
    }

    public long getSeed() {
        return seed;
    }

    public void setSeed(long seed) {
        this.seed = seed;
    }

    public int getTimeSlots() {
        return timeSlots;
    }

    public void setTimeSlots(int timeSlots) {
        this.timeSlots = timeSlots;
    }

    public double getAreaWidth() {
        return areaWidth;
    }

    public void setAreaWidth(double areaWidth) {
        this.areaWidth = areaWidth;
    }

    public double getAreaHeight() {
        return areaHeight;
    }

    public void setAreaHeight(double areaHeight) {
        this.areaHeight = areaHeight;
    }

    public List<SimulatedParticipantSpec> getParticipants() {
        return participants == null
                ? Collections.<SimulatedParticipantSpec>emptyList()
                : Collections.unmodifiableList(participants);
    }

    public void setParticipants(List<SimulatedParticipantSpec> participants) {
        this.participants = participants == null
                ? new ArrayList<SimulatedParticipantSpec>()
                : new ArrayList<>(participants);
    }

    public List<SimulatedTaskSpec> getTasks() {
        return tasks == null
                ? Collections.<SimulatedTaskSpec>emptyList()
                : Collections.unmodifiableList(tasks);
    }

    public void setTasks(List<SimulatedTaskSpec> tasks) {
        this.tasks = tasks == null
                ? new ArrayList<SimulatedTaskSpec>()
                : new ArrayList<>(tasks);
    }

    public Map<String, Object> getMetadata() {
        return metadata == null
                ? Collections.<String, Object>emptyMap()
                : Collections.unmodifiableMap(metadata);
    }

    public void setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata == null
                ? new LinkedHashMap<String, Object>()
                : new LinkedHashMap<>(metadata);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ScenarioSpec)) return false;
        ScenarioSpec that = (ScenarioSpec) o;
        return seed == that.seed
                && timeSlots == that.timeSlots
                && Double.compare(that.areaWidth, areaWidth) == 0
                && Double.compare(that.areaHeight, areaHeight) == 0
                && Objects.equals(name, that.name)
                && Objects.equals(description, that.description)
                && Objects.equals(participants, that.participants)
                && Objects.equals(tasks, that.tasks)
                && Objects.equals(metadata, that.metadata);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                name, description, seed, timeSlots, areaWidth, areaHeight,
                participants, tasks, metadata
        );
    }

    @Override
    public String toString() {
        return "ScenarioSpec{"
                + "name='" + name + '\''
                + ", seed=" + seed
                + ", timeSlots=" + timeSlots
                + ", participants=" + participants.size()
                + ", tasks=" + tasks.size()
                + '}';
    }
}
