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
package cn.crowdos.simsys.engine;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Objects;

/**
 * Configuration for executing a CrowdOS discrete-time or batch simulation run.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SimulationConfig {

    private long seed = 42L;
    private int timeSlots = 1;
    private boolean enableReliabilitySimulation = true;
    private boolean enableNoiseInjection = false;
    private double maliciousWorkerRatio = 0.0;
    private double noiseStdDev = 1.0;
    private double maliciousBias = 25.0;

    /**
     * Default no-arg constructor with sensible defaults.
     */
    public SimulationConfig() {
    }

    public SimulationConfig(
            long seed,
            int timeSlots,
            boolean enableReliabilitySimulation,
            boolean enableNoiseInjection,
            double maliciousWorkerRatio,
            double noiseStdDev) {
        this(seed, timeSlots, enableReliabilitySimulation, enableNoiseInjection, maliciousWorkerRatio, noiseStdDev, 25.0);
    }

    public SimulationConfig(
            long seed,
            int timeSlots,
            boolean enableReliabilitySimulation,
            boolean enableNoiseInjection,
            double maliciousWorkerRatio,
            double noiseStdDev,
            double maliciousBias) {
        this.seed = seed;
        this.timeSlots = timeSlots;
        this.enableReliabilitySimulation = enableReliabilitySimulation;
        this.enableNoiseInjection = enableNoiseInjection;
        this.maliciousWorkerRatio = maliciousWorkerRatio;
        this.noiseStdDev = noiseStdDev;
        this.maliciousBias = maliciousBias;
        validate();
    }

    public static SimulationConfig defaultConfig() {
        return new SimulationConfig();
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Validates all configuration parameters.
     */
    public void validate() {
        if (timeSlots < 0) {
            throw new IllegalArgumentException("timeSlots must be >= 0 (0 uses scenario timeSlots), got: " + timeSlots);
        }
        if (!Double.isFinite(maliciousWorkerRatio) || maliciousWorkerRatio < 0.0 || maliciousWorkerRatio > 1.0) {
            throw new IllegalArgumentException(
                    "maliciousWorkerRatio must be within [0.0, 1.0], got: " + maliciousWorkerRatio
            );
        }
        if (!Double.isFinite(noiseStdDev) || noiseStdDev < 0.0) {
            throw new IllegalArgumentException("noiseStdDev must be finite and >= 0, got: " + noiseStdDev);
        }
        if (!Double.isFinite(maliciousBias) || maliciousBias < 0.0) {
            throw new IllegalArgumentException("maliciousBias must be finite and >= 0, got: " + maliciousBias);
        }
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

    public boolean isEnableReliabilitySimulation() {
        return enableReliabilitySimulation;
    }

    public void setEnableReliabilitySimulation(boolean enableReliabilitySimulation) {
        this.enableReliabilitySimulation = enableReliabilitySimulation;
    }

    public boolean isEnableNoiseInjection() {
        return enableNoiseInjection;
    }

    public void setEnableNoiseInjection(boolean enableNoiseInjection) {
        this.enableNoiseInjection = enableNoiseInjection;
    }

    public double getMaliciousWorkerRatio() {
        return maliciousWorkerRatio;
    }

    public void setMaliciousWorkerRatio(double maliciousWorkerRatio) {
        this.maliciousWorkerRatio = maliciousWorkerRatio;
    }

    public double getNoiseStdDev() {
        return noiseStdDev;
    }

    public void setNoiseStdDev(double noiseStdDev) {
        this.noiseStdDev = noiseStdDev;
    }

    public double getMaliciousBias() {
        return maliciousBias;
    }

    public void setMaliciousBias(double maliciousBias) {
        this.maliciousBias = maliciousBias;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SimulationConfig)) return false;
        SimulationConfig that = (SimulationConfig) o;
        return seed == that.seed
                && timeSlots == that.timeSlots
                && enableReliabilitySimulation == that.enableReliabilitySimulation
                && enableNoiseInjection == that.enableNoiseInjection
                && Double.compare(that.maliciousWorkerRatio, maliciousWorkerRatio) == 0
                && Double.compare(that.noiseStdDev, noiseStdDev) == 0
                && Double.compare(that.maliciousBias, maliciousBias) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                seed, timeSlots, enableReliabilitySimulation, enableNoiseInjection,
                maliciousWorkerRatio, noiseStdDev, maliciousBias
        );
    }

    @Override
    public String toString() {
        return "SimulationConfig{"
                + "seed=" + seed
                + ", timeSlots=" + timeSlots
                + ", enableReliabilitySimulation=" + enableReliabilitySimulation
                + ", enableNoiseInjection=" + enableNoiseInjection
                + ", maliciousWorkerRatio=" + maliciousWorkerRatio
                + ", noiseStdDev=" + noiseStdDev
                + ", maliciousBias=" + maliciousBias
                + '}';
    }

    /**
     * Fluent builder for {@link SimulationConfig}.
     */
    public static final class Builder {
        private long seed = 42L;
        private int timeSlots = 1;
        private boolean enableReliabilitySimulation = true;
        private boolean enableNoiseInjection = false;
        private double maliciousWorkerRatio = 0.0;
        private double noiseStdDev = 1.0;
        private double maliciousBias = 25.0;

        public Builder seed(long seed) {
            this.seed = seed;
            return this;
        }

        public Builder timeSlots(int timeSlots) {
            this.timeSlots = timeSlots;
            return this;
        }

        public Builder enableReliabilitySimulation(boolean enableReliabilitySimulation) {
            this.enableReliabilitySimulation = enableReliabilitySimulation;
            return this;
        }

        public Builder enableNoiseInjection(boolean enableNoiseInjection) {
            this.enableNoiseInjection = enableNoiseInjection;
            return this;
        }

        public Builder maliciousWorkerRatio(double maliciousWorkerRatio) {
            this.maliciousWorkerRatio = maliciousWorkerRatio;
            return this;
        }

        public Builder noiseStdDev(double noiseStdDev) {
            this.noiseStdDev = noiseStdDev;
            return this;
        }

        public Builder maliciousBias(double maliciousBias) {
            this.maliciousBias = maliciousBias;
            return this;
        }

        public SimulationConfig build() {
            return new SimulationConfig(
                    seed, timeSlots, enableReliabilitySimulation, enableNoiseInjection,
                    maliciousWorkerRatio, noiseStdDev, maliciousBias
            );
        }
    }
}
