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

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Locale;

/**
 * Seven research sweep dimensions supported by {@link ParameterSweepRunner}.
 */
public enum SweepParameter {

    PARTICIPANT_COUNT("participantCount", "Participant Count", "workers"),
    TASK_COUNT("taskCount", "Task Count", "tasks"),
    MALICIOUS_RATIO("maliciousRatio", "Malicious Worker Ratio", "ratio"),
    RELIABILITY_FLOOR("reliabilityFloor", "Reliability Floor", "prob"),
    BUDGET_SCALE("budgetScale", "Budget Scale", "x"),
    TIME_SLOTS("timeSlots", "Time Slots", "slots"),
    PRIVACY_EPSILON("privacyEpsilon", "Geo-DP Epsilon", "eps");

    private final String key;
    private final String label;
    private final String unit;

    SweepParameter(String key, String label, String unit) {
        this.key = key;
        this.label = label;
        this.unit = unit;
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

    /**
     * Formats a sweep parameter value into a concise human-readable label.
     *
     * @param value numeric sweep point value
     * @return formatted label string
     */
    public String formatValue(double value) {
        switch (this) {
            case PARTICIPANT_COUNT:
            case TASK_COUNT:
            case TIME_SLOTS:
                return String.valueOf(Math.max(1, Math.round(value)));
            case BUDGET_SCALE:
                return String.format(Locale.US, "%.2fx", value);
            case PRIVACY_EPSILON:
            case MALICIOUS_RATIO:
            case RELIABILITY_FLOOR:
            default:
                return String.format(Locale.US, "%.2f", value);
        }
    }

    /**
     * Resolves a {@link SweepParameter} from UPPER_CASE, camelCase, snake_case, kebab-case,
     * or common shorthand aliases.
     *
     * @param value parameter string
     * @return resolved {@link SweepParameter}
     * @throws IllegalArgumentException if {@code value} is null, blank, or unrecognized
     */
    @JsonCreator
    public static SweepParameter fromString(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Sweep parameter must not be null or blank");
        }
        String compact = value.trim().toLowerCase(Locale.ROOT)
                .replace("_", "")
                .replace("-", "")
                .replace(" ", "");
        if ("participantcount".equals(compact) || "participants".equals(compact) || "workers".equals(compact)) {
            return PARTICIPANT_COUNT;
        }
        if ("taskcount".equals(compact) || "tasks".equals(compact)) {
            return TASK_COUNT;
        }
        if ("maliciousratio".equals(compact) || "maliciousworkerratio".equals(compact) || "malicious".equals(compact)) {
            return MALICIOUS_RATIO;
        }
        if ("reliabilityfloor".equals(compact) || "minreliability".equals(compact) || "reliability".equals(compact)) {
            return RELIABILITY_FLOOR;
        }
        if ("budgetscale".equals(compact) || "budget".equals(compact)) {
            return BUDGET_SCALE;
        }
        if ("timeslots".equals(compact) || "slots".equals(compact)) {
            return TIME_SLOTS;
        }
        if ("privacyepsilon".equals(compact) || "geodpepsilon".equals(compact)
                || "epsilon".equals(compact) || "eps".equals(compact) || "privacy".equals(compact)) {
            return PRIVACY_EPSILON;
        }
        throw new IllegalArgumentException("Unsupported sweep parameter: " + value);
    }
}
