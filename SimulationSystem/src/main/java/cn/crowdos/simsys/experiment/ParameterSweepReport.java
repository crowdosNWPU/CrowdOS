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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Complete report produced by {@link ParameterSweepRunner}, capturing multi-seed aggregated
 * algorithm metrics across all swept parameter points.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ParameterSweepReport {

    private SweepParameter parameter;
    private String parameterLabel;
    private String parameterUnit;
    private String scenarioSource;
    private List<Long> seeds = new ArrayList<>();
    private List<String> algorithms = new ArrayList<>();
    private List<SweepPointResult> points = new ArrayList<>();
    private String generatedAt;

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public ParameterSweepReport() {
    }

    public ParameterSweepReport(
            SweepParameter parameter,
            String parameterLabel,
            String parameterUnit,
            String scenarioSource,
            List<Long> seeds,
            List<String> algorithms,
            List<SweepPointResult> points,
            String generatedAt) {
        this.parameter = parameter;
        this.parameterLabel = parameterLabel;
        this.parameterUnit = parameterUnit;
        this.scenarioSource = scenarioSource;
        setSeeds(seeds);
        setAlgorithms(algorithms);
        setPoints(points);
        this.generatedAt = generatedAt;
    }

    public SweepParameter getParameter() {
        return parameter;
    }

    public void setParameter(SweepParameter parameter) {
        this.parameter = parameter;
    }

    public String getParameterLabel() {
        return parameterLabel;
    }

    public void setParameterLabel(String parameterLabel) {
        this.parameterLabel = parameterLabel;
    }

    public String getParameterUnit() {
        return parameterUnit;
    }

    public void setParameterUnit(String parameterUnit) {
        this.parameterUnit = parameterUnit;
    }

    public String getScenarioSource() {
        return scenarioSource;
    }

    public void setScenarioSource(String scenarioSource) {
        this.scenarioSource = scenarioSource;
    }

    public List<Long> getSeeds() {
        return seeds == null ? Collections.<Long>emptyList() : Collections.unmodifiableList(seeds);
    }

    public void setSeeds(List<Long> seeds) {
        this.seeds = seeds == null ? new ArrayList<Long>() : new ArrayList<>(seeds);
    }

    public List<String> getAlgorithms() {
        return algorithms == null ? Collections.<String>emptyList() : Collections.unmodifiableList(algorithms);
    }

    public void setAlgorithms(List<String> algorithms) {
        this.algorithms = algorithms == null ? new ArrayList<String>() : new ArrayList<>(algorithms);
    }

    public List<SweepPointResult> getPoints() {
        return points == null ? Collections.<SweepPointResult>emptyList() : Collections.unmodifiableList(points);
    }

    public void setPoints(List<SweepPointResult> points) {
        this.points = points == null ? new ArrayList<SweepPointResult>() : new ArrayList<>(points);
    }

    public String getGeneratedAt() {
        return generatedAt;
    }

    public void setGeneratedAt(String generatedAt) {
        this.generatedAt = generatedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ParameterSweepReport)) return false;
        ParameterSweepReport that = (ParameterSweepReport) o;
        return parameter == that.parameter
                && Objects.equals(parameterLabel, that.parameterLabel)
                && Objects.equals(parameterUnit, that.parameterUnit)
                && Objects.equals(scenarioSource, that.scenarioSource)
                && Objects.equals(seeds, that.seeds)
                && Objects.equals(algorithms, that.algorithms)
                && Objects.equals(points, that.points)
                && Objects.equals(generatedAt, that.generatedAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                parameter, parameterLabel, parameterUnit, scenarioSource,
                seeds, algorithms, points, generatedAt
        );
    }

    @Override
    public String toString() {
        return "ParameterSweepReport{"
                + "parameter=" + parameter
                + ", scenarioSource='" + scenarioSource + '\''
                + ", seeds=" + seeds
                + ", algorithms=" + algorithms.size()
                + ", points=" + points.size()
                + '}';
    }
}
