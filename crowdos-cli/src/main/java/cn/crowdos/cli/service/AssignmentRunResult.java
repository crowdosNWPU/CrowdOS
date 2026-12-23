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
package cn.crowdos.cli.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JSON-serializable result of executing a single CrowdOS task assignment run on a scenario.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AssignmentRunResult {

    private String algorithm;
    private String paperVenue;
    private String scenarioName;
    private int totalParticipants;
    private int totalTasks;
    private int assignedTasks;
    private double assignmentRate;
    private double totalTravelDistance;
    private double totalCost;
    private double runtimeMillis;
    private Map<String, List<String>> assignments = new LinkedHashMap<>();

    public AssignmentRunResult() {
    }

    public AssignmentRunResult(
            String algorithm,
            String paperVenue,
            String scenarioName,
            int totalParticipants,
            int totalTasks,
            int assignedTasks,
            double assignmentRate,
            double totalTravelDistance,
            double totalCost,
            double runtimeMillis,
            Map<String, List<String>> assignments) {
        this.algorithm = algorithm;
        this.paperVenue = paperVenue;
        this.scenarioName = scenarioName;
        this.totalParticipants = totalParticipants;
        this.totalTasks = totalTasks;
        this.assignedTasks = assignedTasks;
        this.assignmentRate = assignmentRate;
        this.totalTravelDistance = totalTravelDistance;
        this.totalCost = totalCost;
        this.runtimeMillis = runtimeMillis;
        setAssignments(assignments);
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public String getPaperVenue() {
        return paperVenue;
    }

    public void setPaperVenue(String paperVenue) {
        this.paperVenue = paperVenue;
    }

    public String getScenarioName() {
        return scenarioName;
    }

    public void setScenarioName(String scenarioName) {
        this.scenarioName = scenarioName;
    }

    public int getTotalParticipants() {
        return totalParticipants;
    }

    public void setTotalParticipants(int totalParticipants) {
        this.totalParticipants = totalParticipants;
    }

    public int getTotalTasks() {
        return totalTasks;
    }

    public void setTotalTasks(int totalTasks) {
        this.totalTasks = totalTasks;
    }

    public int getAssignedTasks() {
        return assignedTasks;
    }

    public void setAssignedTasks(int assignedTasks) {
        this.assignedTasks = assignedTasks;
    }

    public double getAssignmentRate() {
        return assignmentRate;
    }

    public void setAssignmentRate(double assignmentRate) {
        this.assignmentRate = assignmentRate;
    }

    public double getTotalTravelDistance() {
        return totalTravelDistance;
    }

    public void setTotalTravelDistance(double totalTravelDistance) {
        this.totalTravelDistance = totalTravelDistance;
    }

    public double getTotalCost() {
        return totalCost;
    }

    public void setTotalCost(double totalCost) {
        this.totalCost = totalCost;
    }

    public double getRuntimeMillis() {
        return runtimeMillis;
    }

    public void setRuntimeMillis(double runtimeMillis) {
        this.runtimeMillis = runtimeMillis;
    }

    public Map<String, List<String>> getAssignments() {
        return Collections.unmodifiableMap(assignments);
    }

    public void setAssignments(Map<String, List<String>> assignments) {
        Map<String, List<String>> copy = new LinkedHashMap<>();
        if (assignments != null) {
            for (Map.Entry<String, List<String>> entry : assignments.entrySet()) {
                List<String> workers = entry.getValue() == null
                        ? Collections.<String>emptyList()
                        : Collections.unmodifiableList(new ArrayList<>(entry.getValue()));
                copy.put(entry.getKey(), workers);
            }
        }
        this.assignments = copy;
    }
}
