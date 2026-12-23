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

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Multi-seed aggregated benchmark results at a single parameter value within a
 * {@link ParameterSweepReport}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SweepPointResult {

    private double parameterValue;
    private String parameterLabel;
    private int participantCount;
    private int taskCount;
    private int timeSlots;
    private List<AggregatedAlgorithmMetrics> algorithmMetrics = new ArrayList<>();

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public SweepPointResult() {
    }

    public SweepPointResult(
            double parameterValue,
            String parameterLabel,
            int participantCount,
            int taskCount,
            int timeSlots,
            List<AggregatedAlgorithmMetrics> algorithmMetrics) {
        this.parameterValue = parameterValue;
        this.parameterLabel = parameterLabel;
        this.participantCount = participantCount;
        this.taskCount = taskCount;
        this.timeSlots = timeSlots;
        setAlgorithmMetrics(algorithmMetrics);
    }

    /**
     * Finds the aggregated metrics for a specific algorithm at this sweep point.
     *
     * @param algorithmName algorithm name
     * @return matching {@link AggregatedAlgorithmMetrics}, or {@code null} if absent
     */
    @JsonIgnore
    public AggregatedAlgorithmMetrics findAlgorithm(String algorithmName) {
        if (algorithmName == null || algorithmMetrics == null) {
            return null;
        }
        for (AggregatedAlgorithmMetrics m : algorithmMetrics) {
            if (algorithmName.equals(m.getAlgorithmName())) {
                return m;
            }
        }
        return null;
    }

    public double getParameterValue() {
        return parameterValue;
    }

    public void setParameterValue(double parameterValue) {
        this.parameterValue = parameterValue;
    }

    public String getParameterLabel() {
        return parameterLabel;
    }

    public void setParameterLabel(String parameterLabel) {
        this.parameterLabel = parameterLabel;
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

    public int getTimeSlots() {
        return timeSlots;
    }

    public void setTimeSlots(int timeSlots) {
        this.timeSlots = timeSlots;
    }

    public List<AggregatedAlgorithmMetrics> getAlgorithmMetrics() {
        return algorithmMetrics == null
                ? Collections.<AggregatedAlgorithmMetrics>emptyList()
                : Collections.unmodifiableList(algorithmMetrics);
    }

    public void setAlgorithmMetrics(List<AggregatedAlgorithmMetrics> algorithmMetrics) {
        this.algorithmMetrics = algorithmMetrics == null
                ? new ArrayList<AggregatedAlgorithmMetrics>()
                : new ArrayList<>(algorithmMetrics);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SweepPointResult)) return false;
        SweepPointResult that = (SweepPointResult) o;
        return Double.compare(that.parameterValue, parameterValue) == 0
                && participantCount == that.participantCount
                && taskCount == that.taskCount
                && timeSlots == that.timeSlots
                && Objects.equals(parameterLabel, that.parameterLabel)
                && Objects.equals(algorithmMetrics, that.algorithmMetrics);
    }

    @Override
    public int hashCode() {
        return Objects.hash(parameterValue, parameterLabel, participantCount, taskCount, timeSlots, algorithmMetrics);
    }

    @Override
    public String toString() {
        return "SweepPointResult{"
                + "parameterValue=" + parameterValue
                + ", parameterLabel='" + parameterLabel + '\''
                + ", participantCount=" + participantCount
                + ", taskCount=" + taskCount
                + ", timeSlots=" + timeSlots
                + ", algorithms=" + algorithmMetrics.size()
                + '}';
    }
}
