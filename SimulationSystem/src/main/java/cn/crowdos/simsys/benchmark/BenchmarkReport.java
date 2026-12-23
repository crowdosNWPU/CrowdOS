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
package cn.crowdos.simsys.benchmark;

import cn.crowdos.simsys.engine.SimulationResult;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Aggregated multi-algorithm benchmark comparison report produced by {@link BenchmarkRunner}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class BenchmarkReport {

    private String scenarioName;
    private String scenarioDescription;
    private long seed;
    private int timeSlots;
    private int participantCount;
    private int taskCount;
    private boolean reliabilitySimulationEnabled;
    private boolean noiseInjectionEnabled;
    private String generatedAt;
    private List<SimulationResult> results = new ArrayList<>();

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public BenchmarkReport() {
    }

    public BenchmarkReport(
            String scenarioName,
            String scenarioDescription,
            long seed,
            int timeSlots,
            int participantCount,
            int taskCount,
            boolean reliabilitySimulationEnabled,
            boolean noiseInjectionEnabled,
            String generatedAt,
            List<SimulationResult> results) {
        this.scenarioName = scenarioName;
        this.scenarioDescription = scenarioDescription;
        this.seed = seed;
        this.timeSlots = timeSlots;
        this.participantCount = participantCount;
        this.taskCount = taskCount;
        this.reliabilitySimulationEnabled = reliabilitySimulationEnabled;
        this.noiseInjectionEnabled = noiseInjectionEnabled;
        this.generatedAt = generatedAt;
        setResults(results);
    }

    /**
     * Looks up a single algorithm's {@link SimulationResult} by algorithm name.
     *
     * @param algorithmName registered algorithm name
     * @return matching result, or {@code null} if absent
     */
    @JsonIgnore
    public SimulationResult findResult(String algorithmName) {
        if (algorithmName == null || results == null) {
            return null;
        }
        for (SimulationResult result : results) {
            if (algorithmName.equals(result.getAlgorithmName())) {
                return result;
            }
        }
        return null;
    }

    public String getScenarioName() {
        return scenarioName;
    }

    public void setScenarioName(String scenarioName) {
        this.scenarioName = scenarioName;
    }

    public String getScenarioDescription() {
        return scenarioDescription;
    }

    public void setScenarioDescription(String scenarioDescription) {
        this.scenarioDescription = scenarioDescription;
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

    public int getParticipantCount() {
        return participantCount;
    }

    public void setParticipantCount(int participantCount) {
        this.participantCount = participantCount;
    }

    public int getTaskCount() {
        return taskCount;
    }

    public void setTaskCount(int taskCount) {
        this.taskCount = taskCount;
    }

    public boolean isReliabilitySimulationEnabled() {
        return reliabilitySimulationEnabled;
    }

    public void setReliabilitySimulationEnabled(boolean reliabilitySimulationEnabled) {
        this.reliabilitySimulationEnabled = reliabilitySimulationEnabled;
    }

    public boolean isNoiseInjectionEnabled() {
        return noiseInjectionEnabled;
    }

    public void setNoiseInjectionEnabled(boolean noiseInjectionEnabled) {
        this.noiseInjectionEnabled = noiseInjectionEnabled;
    }

    public String getGeneratedAt() {
        return generatedAt;
    }

    public void setGeneratedAt(String generatedAt) {
        this.generatedAt = generatedAt;
    }

    public List<SimulationResult> getResults() {
        return results == null
                ? Collections.<SimulationResult>emptyList()
                : Collections.unmodifiableList(results);
    }

    public void setResults(List<SimulationResult> results) {
        this.results = results == null
                ? new ArrayList<SimulationResult>()
                : new ArrayList<>(results);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof BenchmarkReport)) return false;
        BenchmarkReport that = (BenchmarkReport) o;
        return seed == that.seed
                && timeSlots == that.timeSlots
                && participantCount == that.participantCount
                && taskCount == that.taskCount
                && reliabilitySimulationEnabled == that.reliabilitySimulationEnabled
                && noiseInjectionEnabled == that.noiseInjectionEnabled
                && Objects.equals(scenarioName, that.scenarioName)
                && Objects.equals(scenarioDescription, that.scenarioDescription)
                && Objects.equals(generatedAt, that.generatedAt)
                && Objects.equals(results, that.results);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                scenarioName, scenarioDescription, seed, timeSlots, participantCount, taskCount,
                reliabilitySimulationEnabled, noiseInjectionEnabled, generatedAt, results
        );
    }

    @Override
    public String toString() {
        return "BenchmarkReport{"
                + "scenarioName='" + scenarioName + '\''
                + ", seed=" + seed
                + ", timeSlots=" + timeSlots
                + ", participantCount=" + participantCount
                + ", taskCount=" + taskCount
                + ", algorithms=" + results.size()
                + '}';
    }
}
