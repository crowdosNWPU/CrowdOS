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
package cn.crowdos.simsys.dataset;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Objects;

/**
 * Configuration options controlling how raw real-world trajectory or check-in datasets
 * are projected and converted into a CrowdOS {@link cn.crowdos.simsys.scenario.ScenarioSpec}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DatasetImportOptions {

    private String scenarioName;
    private int maxTasks = 15;
    private int maxParticipants = 25;
    private int timeSlots = 3;
    private double taskRadius = 22.0;
    private long seed = 42L;
    private double areaWidth = 100.0;
    private double areaHeight = 100.0;

    /**
     * Default no-arg constructor with standard research defaults.
     */
    public DatasetImportOptions() {
    }

    public DatasetImportOptions(
            String scenarioName,
            int maxTasks,
            int maxParticipants,
            int timeSlots,
            double taskRadius,
            long seed,
            double areaWidth,
            double areaHeight) {
        this.scenarioName = scenarioName;
        this.maxTasks = maxTasks;
        this.maxParticipants = maxParticipants;
        this.timeSlots = timeSlots;
        this.taskRadius = taskRadius;
        this.seed = seed;
        this.areaWidth = areaWidth;
        this.areaHeight = areaHeight;
        validate();
    }

    public static DatasetImportOptions defaultOptions() {
        return new DatasetImportOptions();
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Validates all numeric bounds of this options instance.
     */
    public void validate() {
        if (maxTasks < 1) {
            throw new IllegalArgumentException("maxTasks must be >= 1, got: " + maxTasks);
        }
        if (maxParticipants < 1) {
            throw new IllegalArgumentException("maxParticipants must be >= 1, got: " + maxParticipants);
        }
        if (timeSlots < 1) {
            throw new IllegalArgumentException("timeSlots must be >= 1, got: " + timeSlots);
        }
        if (!Double.isFinite(taskRadius) || taskRadius <= 0.0) {
            throw new IllegalArgumentException("taskRadius must be finite and > 0, got: " + taskRadius);
        }
        if (!Double.isFinite(areaWidth) || areaWidth <= 0.0 || !Double.isFinite(areaHeight) || areaHeight <= 0.0) {
            throw new IllegalArgumentException(
                    "areaWidth and areaHeight must be finite and > 0, got: " + areaWidth + " x " + areaHeight
            );
        }
    }

    public String getScenarioName() {
        return scenarioName;
    }

    public void setScenarioName(String scenarioName) {
        this.scenarioName = scenarioName;
    }

    public int getMaxTasks() {
        return maxTasks;
    }

    public void setMaxTasks(int maxTasks) {
        this.maxTasks = maxTasks;
    }

    public int getMaxParticipants() {
        return maxParticipants;
    }

    public void setMaxParticipants(int maxParticipants) {
        this.maxParticipants = maxParticipants;
    }

    public int getTimeSlots() {
        return timeSlots;
    }

    public void setTimeSlots(int timeSlots) {
        this.timeSlots = timeSlots;
    }

    public double getTaskRadius() {
        return taskRadius;
    }

    public void setTaskRadius(double taskRadius) {
        this.taskRadius = taskRadius;
    }

    public long getSeed() {
        return seed;
    }

    public void setSeed(long seed) {
        this.seed = seed;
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

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DatasetImportOptions)) return false;
        DatasetImportOptions that = (DatasetImportOptions) o;
        return maxTasks == that.maxTasks
                && maxParticipants == that.maxParticipants
                && timeSlots == that.timeSlots
                && Double.compare(that.taskRadius, taskRadius) == 0
                && seed == that.seed
                && Double.compare(that.areaWidth, areaWidth) == 0
                && Double.compare(that.areaHeight, areaHeight) == 0
                && Objects.equals(scenarioName, that.scenarioName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                scenarioName, maxTasks, maxParticipants, timeSlots,
                taskRadius, seed, areaWidth, areaHeight
        );
    }

    @Override
    public String toString() {
        return "DatasetImportOptions{"
                + "scenarioName='" + scenarioName + '\''
                + ", maxTasks=" + maxTasks
                + ", maxParticipants=" + maxParticipants
                + ", timeSlots=" + timeSlots
                + ", taskRadius=" + taskRadius
                + ", seed=" + seed
                + ", areaWidth=" + areaWidth
                + ", areaHeight=" + areaHeight
                + '}';
    }

    /**
     * Fluent builder for {@link DatasetImportOptions}.
     */
    public static final class Builder {
        private String scenarioName;
        private int maxTasks = 15;
        private int maxParticipants = 25;
        private int timeSlots = 3;
        private double taskRadius = 22.0;
        private long seed = 42L;
        private double areaWidth = 100.0;
        private double areaHeight = 100.0;

        public Builder scenarioName(String scenarioName) {
            this.scenarioName = scenarioName;
            return this;
        }

        public Builder maxTasks(int maxTasks) {
            this.maxTasks = maxTasks;
            return this;
        }

        public Builder maxParticipants(int maxParticipants) {
            this.maxParticipants = maxParticipants;
            return this;
        }

        public Builder timeSlots(int timeSlots) {
            this.timeSlots = timeSlots;
            return this;
        }

        public Builder taskRadius(double taskRadius) {
            this.taskRadius = taskRadius;
            return this;
        }

        public Builder seed(long seed) {
            this.seed = seed;
            return this;
        }

        public Builder areaWidth(double areaWidth) {
            this.areaWidth = areaWidth;
            return this;
        }

        public Builder areaHeight(double areaHeight) {
            this.areaHeight = areaHeight;
            return this;
        }

        public DatasetImportOptions build() {
            return new DatasetImportOptions(
                    scenarioName, maxTasks, maxParticipants, timeSlots,
                    taskRadius, seed, areaWidth, areaHeight
            );
        }
    }
}
