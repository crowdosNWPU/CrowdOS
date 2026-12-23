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

import cn.crowdos.simsys.scenario.ScenarioSpec;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Configuration specifying a multi-seed 1D parameter sensitivity sweep executed by
 * {@link ParameterSweepRunner}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SweepConfig {

    private SweepParameter parameter;
    private List<Double> values = new ArrayList<>();
    private List<String> algorithms = new ArrayList<>();
    private String basePreset = "CAMPUS_MCS";
    private String baseDataset;
    private ScenarioSpec baseScenario;
    private long baseSeed = 42L;
    private int seedsPerPoint = 3;
    private int timeSlots = 1;
    private boolean enableReliability = true;
    private boolean enableNoise = false;

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public SweepConfig() {
    }

    public SweepConfig(
            SweepParameter parameter,
            List<Double> values,
            List<String> algorithms,
            String basePreset,
            String baseDataset,
            ScenarioSpec baseScenario,
            long baseSeed,
            int seedsPerPoint,
            int timeSlots,
            boolean enableReliability,
            boolean enableNoise) {
        this.parameter = parameter;
        setValues(values);
        setAlgorithms(algorithms);
        this.basePreset = (basePreset == null || basePreset.trim().isEmpty()) ? "CAMPUS_MCS" : basePreset.trim();
        this.baseDataset = baseDataset;
        this.baseScenario = baseScenario;
        this.baseSeed = baseSeed;
        this.seedsPerPoint = seedsPerPoint;
        this.timeSlots = timeSlots;
        this.enableReliability = enableReliability;
        this.enableNoise = enableNoise;
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Validates all sweep parameters and numeric value ranges.
     */
    public void validate() {
        if (parameter == null) {
            throw new IllegalArgumentException("Sweep parameter must not be null");
        }
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("Sweep values must not be null or empty");
        }
        if (seedsPerPoint < 1) {
            throw new IllegalArgumentException("seedsPerPoint must be >= 1, got: " + seedsPerPoint);
        }
        if (timeSlots < 0) {
            throw new IllegalArgumentException("timeSlots must be >= 0, got: " + timeSlots);
        }
        for (Double val : values) {
            if (val == null || !Double.isFinite(val.doubleValue())) {
                throw new IllegalArgumentException("Sweep values must be non-null finite numbers");
            }
            double v = val.doubleValue();
            switch (parameter) {
                case PARTICIPANT_COUNT:
                case TASK_COUNT:
                case TIME_SLOTS:
                    if (v < 1.0) {
                        throw new IllegalArgumentException(parameter.name() + " value must be >= 1, got: " + v);
                    }
                    break;
                case MALICIOUS_RATIO:
                case RELIABILITY_FLOOR:
                    if (v < 0.0 || v > 1.0) {
                        throw new IllegalArgumentException(parameter.name() + " value must be within [0.0, 1.0], got: " + v);
                    }
                    break;
                case BUDGET_SCALE:
                    if (v <= 0.0) {
                        throw new IllegalArgumentException("BUDGET_SCALE value must be > 0, got: " + v);
                    }
                    break;
                case PRIVACY_EPSILON:
                    if (v <= 0.0) {
                        throw new IllegalArgumentException("PRIVACY_EPSILON value must be > 0, got: " + v);
                    }
                    break;
                default:
                    break;
            }
        }
        if (baseScenario != null) {
            baseScenario.validate();
        }
    }

    public SweepParameter getParameter() {
        return parameter;
    }

    public void setParameter(SweepParameter parameter) {
        this.parameter = parameter;
    }

    public List<Double> getValues() {
        return values == null ? Collections.<Double>emptyList() : Collections.unmodifiableList(values);
    }

    public void setValues(List<Double> values) {
        this.values = values == null ? new ArrayList<Double>() : new ArrayList<>(values);
    }

    public List<String> getAlgorithms() {
        return algorithms == null ? Collections.<String>emptyList() : Collections.unmodifiableList(algorithms);
    }

    public void setAlgorithms(List<String> algorithms) {
        this.algorithms = algorithms == null ? new ArrayList<String>() : new ArrayList<>(algorithms);
    }

    public String getBasePreset() {
        return basePreset;
    }

    public void setBasePreset(String basePreset) {
        this.basePreset = basePreset;
    }

    public String getBaseDataset() {
        return baseDataset;
    }

    public void setBaseDataset(String baseDataset) {
        this.baseDataset = baseDataset;
    }

    public ScenarioSpec getBaseScenario() {
        return baseScenario;
    }

    public void setBaseScenario(ScenarioSpec baseScenario) {
        this.baseScenario = baseScenario;
    }

    public long getBaseSeed() {
        return baseSeed;
    }

    public void setBaseSeed(long baseSeed) {
        this.baseSeed = baseSeed;
    }

    public int getSeedsPerPoint() {
        return seedsPerPoint;
    }

    public void setSeedsPerPoint(int seedsPerPoint) {
        this.seedsPerPoint = seedsPerPoint;
    }

    public int getTimeSlots() {
        return timeSlots;
    }

    public void setTimeSlots(int timeSlots) {
        this.timeSlots = timeSlots;
    }

    public boolean isEnableReliability() {
        return enableReliability;
    }

    public void setEnableReliability(boolean enableReliability) {
        this.enableReliability = enableReliability;
    }

    public boolean isEnableNoise() {
        return enableNoise;
    }

    public void setEnableNoise(boolean enableNoise) {
        this.enableNoise = enableNoise;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SweepConfig)) return false;
        SweepConfig that = (SweepConfig) o;
        return baseSeed == that.baseSeed
                && seedsPerPoint == that.seedsPerPoint
                && timeSlots == that.timeSlots
                && enableReliability == that.enableReliability
                && enableNoise == that.enableNoise
                && parameter == that.parameter
                && Objects.equals(values, that.values)
                && Objects.equals(algorithms, that.algorithms)
                && Objects.equals(basePreset, that.basePreset)
                && Objects.equals(baseDataset, that.baseDataset)
                && Objects.equals(baseScenario, that.baseScenario);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                parameter, values, algorithms, basePreset, baseDataset, baseScenario,
                baseSeed, seedsPerPoint, timeSlots, enableReliability, enableNoise
        );
    }

    @Override
    public String toString() {
        return "SweepConfig{"
                + "parameter=" + parameter
                + ", values=" + values
                + ", algorithms=" + algorithms
                + ", basePreset='" + basePreset + '\''
                + ", baseDataset='" + baseDataset + '\''
                + ", baseSeed=" + baseSeed
                + ", seedsPerPoint=" + seedsPerPoint
                + ", timeSlots=" + timeSlots
                + ", enableReliability=" + enableReliability
                + ", enableNoise=" + enableNoise
                + '}';
    }

    /**
     * Fluent builder for {@link SweepConfig}.
     */
    public static final class Builder {
        private SweepParameter parameter;
        private List<Double> values = new ArrayList<>();
        private List<String> algorithms = new ArrayList<>();
        private String basePreset = "CAMPUS_MCS";
        private String baseDataset;
        private ScenarioSpec baseScenario;
        private long baseSeed = 42L;
        private int seedsPerPoint = 3;
        private int timeSlots = 1;
        private boolean enableReliability = true;
        private boolean enableNoise = false;

        public Builder parameter(SweepParameter parameter) {
            this.parameter = parameter;
            return this;
        }

        public Builder values(List<Double> values) {
            this.values = values == null ? new ArrayList<Double>() : new ArrayList<>(values);
            return this;
        }

        public Builder values(double... values) {
            List<Double> list = new ArrayList<>();
            if (values != null) {
                for (double v : values) {
                    list.add(Double.valueOf(v));
                }
            }
            this.values = list;
            return this;
        }

        public Builder algorithms(List<String> algorithms) {
            this.algorithms = algorithms == null ? new ArrayList<String>() : new ArrayList<>(algorithms);
            return this;
        }

        public Builder basePreset(String basePreset) {
            this.basePreset = basePreset;
            return this;
        }

        public Builder baseDataset(String baseDataset) {
            this.baseDataset = baseDataset;
            return this;
        }

        public Builder baseScenario(ScenarioSpec baseScenario) {
            this.baseScenario = baseScenario;
            return this;
        }

        public Builder baseSeed(long baseSeed) {
            this.baseSeed = baseSeed;
            return this;
        }

        public Builder seedsPerPoint(int seedsPerPoint) {
            this.seedsPerPoint = seedsPerPoint;
            return this;
        }

        public Builder timeSlots(int timeSlots) {
            this.timeSlots = timeSlots;
            return this;
        }

        public Builder enableReliability(boolean enableReliability) {
            this.enableReliability = enableReliability;
            return this;
        }

        public Builder enableNoise(boolean enableNoise) {
            this.enableNoise = enableNoise;
            return this;
        }

        public SweepConfig build() {
            SweepConfig config = new SweepConfig(
                    parameter, values, algorithms, basePreset, baseDataset, baseScenario,
                    baseSeed, seedsPerPoint, timeSlots, enableReliability, enableNoise
            );
            config.validate();
            return config;
        }
    }
}
