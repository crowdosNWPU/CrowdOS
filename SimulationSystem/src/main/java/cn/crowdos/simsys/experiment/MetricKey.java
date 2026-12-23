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
 * Enumeration of all 9 quantitative metrics evaluated across CrowdOS simulation runs.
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
     * @return metric value, or {@code null} if {@code result} is null or unavailable (e.g. {@link #TRUTH_MAE})
     */
    public abstract Double extract(SimulationResult result);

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
        throw new IllegalArgumentException("Unsupported metric key: " + value);
    }
}
