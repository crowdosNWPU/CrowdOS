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
 * limitations under the License.
 */
package cn.crowdos.simsys.experiment;

import cn.crowdos.simsys.engine.SimulationResult;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Multi-seed statistical benchmark report containing per-algorithm mean/stdDev summaries
 * and the underlying per-seed raw {@link SimulationResult} runs.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AggregatedBenchmarkReport {

    private String scenarioName;
    private String scenarioDescription;
    private List<Long> seeds = new ArrayList<>();
    private int timeSlots;
    private int participantCount;
    private int taskCount;
    private boolean reliabilitySimulationEnabled;
    private boolean noiseInjectionEnabled;
    private String generatedAt;
    private List<AggregatedAlgorithmMetrics> aggregatedResults = new ArrayList<>();
    private List<SimulationResult> rawRuns = new ArrayList<>();

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public AggregatedBenchmarkReport() {
    }

    public AggregatedBenchmarkReport(
            String scenarioName,
            String scenarioDescription,
            List<Long> seeds,
            int timeSlots,
            int participantCount,
            int taskCount,
            boolean reliabilitySimulationEnabled,
            boolean noiseInjectionEnabled,
            String generatedAt,
            List<AggregatedAlgorithmMetrics> aggregatedResults,
            List<SimulationResult> rawRuns) {
        this.scenarioName = scenarioName;
        this.scenarioDescription = scenarioDescription;
        setSeeds(seeds);
        this.timeSlots = timeSlots;
        this.participantCount = participantCount;
        this.taskCount = taskCount;
        this.reliabilitySimulationEnabled = reliabilitySimulationEnabled;
        this.noiseInjectionEnabled = noiseInjectionEnabled;
        this.generatedAt = generatedAt;
        setAggregatedResults(aggregatedResults);
        setRawRuns(rawRuns);
    }

    /**
     * Looks up the {@link AggregatedAlgorithmMetrics} for a specific algorithm name.
     *
     * @param algorithmName algorithm name
     * @return matching aggregated metrics, or {@code null} if not found
     */
    @JsonIgnore
    public AggregatedAlgorithmMetrics findAggregated(String algorithmName) {
        if (algorithmName == null || aggregatedResults == null) {
            return null;
        }
        for (AggregatedAlgorithmMetrics metrics : aggregatedResults) {
            if (algorithmName.equals(metrics.getAlgorithmName())) {
                return metrics;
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

    public List<Long> getSeeds() {
        return seeds == null ? Collections.<Long>emptyList() : Collections.unmodifiableList(seeds);
    }

    public void setSeeds(List<Long> seeds) {
        this.seeds = seeds == null ? new ArrayList<Long>() : new ArrayList<>(seeds);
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

    public List<AggregatedAlgorithmMetrics> getAggregatedResults() {
        return aggregatedResults == null
                ? Collections.<AggregatedAlgorithmMetrics>emptyList()
                : Collections.unmodifiableList(aggregatedResults);
    }

    public void setAggregatedResults(List<AggregatedAlgorithmMetrics> aggregatedResults) {
        this.aggregatedResults = aggregatedResults == null
                ? new ArrayList<AggregatedAlgorithmMetrics>()
                : new ArrayList<>(aggregatedResults);
    }

    public List<SimulationResult> getRawRuns() {
        return rawRuns == null
                ? Collections.<SimulationResult>emptyList()
                : Collections.unmodifiableList(rawRuns);
    }

    public void setRawRuns(List<SimulationResult> rawRuns) {
        this.rawRuns = rawRuns == null
                ? new ArrayList<SimulationResult>()
                : new ArrayList<>(rawRuns);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AggregatedBenchmarkReport)) return false;
        AggregatedBenchmarkReport that = (AggregatedBenchmarkReport) o;
        return timeSlots == that.timeSlots
                && participantCount == that.participantCount
                && taskCount == that.taskCount
                && reliabilitySimulationEnabled == that.reliabilitySimulationEnabled
                && noiseInjectionEnabled == that.noiseInjectionEnabled
                && Objects.equals(scenarioName, that.scenarioName)
                && Objects.equals(scenarioDescription, that.scenarioDescription)
                && Objects.equals(seeds, that.seeds)
                && Objects.equals(generatedAt, that.generatedAt)
                && Objects.equals(aggregatedResults, that.aggregatedResults)
                && Objects.equals(rawRuns, that.rawRuns);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                scenarioName, scenarioDescription, seeds, timeSlots, participantCount, taskCount,
                reliabilitySimulationEnabled, noiseInjectionEnabled, generatedAt, aggregatedResults, rawRuns
        );
    }

    @Override
    public String toString() {
        return "AggregatedBenchmarkReport{"
                + "scenarioName='" + scenarioName + '\''
                + ", seeds=" + seeds
                + ", timeSlots=" + timeSlots
                + ", participantCount=" + participantCount
                + ", taskCount=" + taskCount
                + ", algorithms=" + aggregatedResults.size()
                + '}';
    }
}
