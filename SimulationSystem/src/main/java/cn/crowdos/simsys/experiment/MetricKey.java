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
import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Locale;

/**
 * Enumeration of all quantitative metrics evaluated across CrowdOS simulation runs,
 * covering core scheduling, workload fairness, TRO quality, Geo-DP privacy perturbation,
 * heterogeneous energy consumption, and game-theoretic incentive properties.
 */
public enum MetricKey {

    ASSIGNMENT_RATE("assignmentRate", "Assignment Rate", "%", true, true) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : Double.valueOf(result.getAssignmentRate());
        }
    },
    COMPLETION_RATE("completionRate", "Completion Rate", "%", true, true) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : Double.valueOf(result.getCompletionRate());
        }
    },
    TOTAL_TRAVEL_DISTANCE("totalTravelDistance", "Total Travel Distance", "units", false, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : Double.valueOf(result.getTotalTravelDistance());
        }
    },
    AVG_TRAVEL_DISTANCE("avgTravelDistance", "Avg Travel Distance", "units", false, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : Double.valueOf(result.getAvgTravelDistance());
        }
    },
    TOTAL_COST("totalCost", "Total Cost", "cost", false, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : Double.valueOf(result.getTotalCost());
        }
    },
    RUNTIME_MILLIS("runtimeMillis", "Runtime", "ms", false, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : Double.valueOf(result.getRuntimeMillis());
        }
    },
    WORKLOAD_STD_DEV("workloadStdDev", "Workload StdDev", "", false, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : Double.valueOf(result.getWorkloadStdDev());
        }
    },
    WORKLOAD_GINI("workloadGini", "Workload Gini", "", false, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : Double.valueOf(result.getWorkloadGini());
        }
    },
    TRUTH_MAE("truthMae", "Truth MAE", "err", false, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : result.getTruthMae();
        }
    },
    MEAN_PERTURBATION_DISTANCE("meanPerturbationDistance", "Mean Perturbation Distance", "units", false, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : result.getMeanPerturbationDistance();
        }
    },
    TOTAL_ENERGY_CONSUMED("totalEnergyConsumed", "Total Energy Consumed", "energy", false, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : result.getTotalEnergyConsumed();
        }
    },
    AVG_WORKER_UTILITY("avgWorkerUtility", "Avg Worker Utility", "util", true, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : result.getAvgWorkerUtility();
        }
    },
    PLATFORM_UTILITY("platformUtility", "Platform Utility", "util", true, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : result.getPlatformUtility();
        }
    },
    BUDGET_UTILIZATION("budgetUtilization", "Budget Utilization", "%", true, true) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : result.getBudgetUtilization();
        }
    },
    IR_SATISFACTION_RATE("irSatisfactionRate", "IR Satisfaction Rate", "%", true, true) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : result.getIrSatisfactionRate();
        }
    },
    MAX_TRUTHFULNESS_REGRET("maxTruthfulnessRegret", "Max Truthfulness Regret", "regret", false, false) {
        @Override
        public Double extract(SimulationResult result) {
            return result == null ? null : result.getMaxTruthfulnessRegret();
        }
    };

    private final String key;
    private final String label;
    private final String unit;
    private final boolean higherIsBetter;
    private final boolean percentage;

    MetricKey(String key, String label, String unit, boolean higherIsBetter, boolean percentage) {
        this.key = key;
        this.label = label;
        this.unit = unit;
        this.higherIsBetter = higherIsBetter;
        this.percentage = percentage;
    }

    public String getKey() {
        return key;
    }

    public String getLabel() {
        return label;
    }

    public String getUnit() {
        return unit;
    }

    public boolean isHigherIsBetter() {
        return higherIsBetter;
    }

    public boolean isPercentage() {
        return percentage;
    }

    /**
     * Extracts this metric's raw numeric value from a {@link SimulationResult}.
     *
     * @param result simulation result
     * @return metric value, or {@code null} if {@code result} is null or unavailable
     */
    public abstract Double extract(SimulationResult result);

    /**
     * Safely extracts the multi-seed mean for this metric from {@link AggregatedAlgorithmMetrics},
     * returning {@code null} when the input or metric summary is null or has zero observations.
     *
     * @param metrics aggregated multi-seed metrics
     * @return mean value or {@code null}
     */
    public Double extractMean(AggregatedAlgorithmMetrics metrics) {
        if (metrics == null) {
            return null;
        }
        MetricSummary summary = metrics.getMetric(this);
        if (summary == null || summary.getSampleCount() <= 0) {
            return null;
        }
        return Double.valueOf(summary.getMean());
    }

    /**
     * Safely extracts the multi-seed sample standard deviation for this metric from
     * {@link AggregatedAlgorithmMetrics}, returning {@code null} when unavailable.
     *
     * @param metrics aggregated multi-seed metrics
     * @return standard deviation or {@code null}
     */
    public Double extractStd(AggregatedAlgorithmMetrics metrics) {
        if (metrics == null) {
            return null;
        }
        MetricSummary summary = metrics.getMetric(this);
        if (summary == null || summary.getSampleCount() <= 0) {
            return null;
        }
        return Double.valueOf(summary.getStdDev());
    }

    /**
     * Resolves a {@link MetricKey} from camelCase, snake_case, kebab-case, UPPER_CASE, or common aliases.
     *
     * @param value metric identifier string
     * @return resolved {@link MetricKey}
     * @throws IllegalArgumentException if {@code value} is null, blank, or unknown
     */
    @JsonCreator
    public static MetricKey fromString(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Metric key must not be null or blank");
        }
        String compact = value.trim().toLowerCase(Locale.ROOT)
                .replace("_", "")
                .replace("-", "")
                .replace(" ", "");
        if ("assignmentrate".equals(compact) || "assignrate".equals(compact) || "assignment".equals(compact)) {
            return ASSIGNMENT_RATE;
        }
        if ("completionrate".equals(compact) || "completerate".equals(compact) || "completion".equals(compact)) {
            return COMPLETION_RATE;
        }
        if ("totaltraveldistance".equals(compact) || "totaldistance".equals(compact) || "traveldistance".equals(compact)) {
            return TOTAL_TRAVEL_DISTANCE;
        }
        if ("avgtraveldistance".equals(compact) || "avgdistance".equals(compact) || "meandistance".equals(compact)) {
            return AVG_TRAVEL_DISTANCE;
        }
        if ("totalcost".equals(compact) || "cost".equals(compact)) {
            return TOTAL_COST;
        }
        if ("runtimemillis".equals(compact) || "runtime".equals(compact) || "runtimems".equals(compact)) {
            return RUNTIME_MILLIS;
        }
        if ("workloadstddev".equals(compact) || "stddev".equals(compact)) {
            return WORKLOAD_STD_DEV;
        }
        if ("workloadgini".equals(compact) || "gini".equals(compact)) {
            return WORKLOAD_GINI;
        }
        if ("truthmae".equals(compact) || "mae".equals(compact)) {
            return TRUTH_MAE;
        }
        if ("meanperturbationdistance".equals(compact) || "perturbationdistance".equals(compact)
                || "perturbation".equals(compact) || "geodpdistance".equals(compact)) {
            return MEAN_PERTURBATION_DISTANCE;
        }
        if ("totalenergyconsumed".equals(compact) || "energyconsumed".equals(compact)
                || "totalenergy".equals(compact) || "energy".equals(compact)) {
            return TOTAL_ENERGY_CONSUMED;
        }
        if ("avgworkerutility".equals(compact) || "workerutility".equals(compact)
                || "meanworkerutility".equals(compact)) {
            return AVG_WORKER_UTILITY;
        }
        if ("platformutility".equals(compact)) {
            return PLATFORM_UTILITY;
        }
        if ("budgetutilization".equals(compact) || "budgetutil".equals(compact)) {
            return BUDGET_UTILIZATION;
        }
        if ("irsatisfactionrate".equals(compact) || "irrate".equals(compact)
                || "individualrationality".equals(compact)) {
            return IR_SATISFACTION_RATE;
        }
        if ("maxtruthfulnessregret".equals(compact) || "truthfulnessregret".equals(compact)
                || "icregret".equals(compact) || "maxregret".equals(compact) || "regret".equals(compact)) {
            return MAX_TRUTHFULNESS_REGRET;
        }
        throw new IllegalArgumentException("Unsupported metric key: " + value);
    }
}
