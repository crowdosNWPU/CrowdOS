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

import cn.crowdos.kernel.resource.TaskSubmission;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Decoupled adapter interface for aggregating participant {@link TaskSubmission}s into an estimated
 * numeric ground truth for a task.
 *
 * <p>Allows {@code SimulationSystem} to remain free of compile-time dependencies on {@code DataService}
 * internals while seamlessly accepting any TRO {@code QualityEvaluator} plug-in via a lambda.</p>
 */
@FunctionalInterface
public interface TruthEvaluationAdapter {

    /**
     * Estimates the ground-truth numeric value for a task from participant submissions.
     *
     * @param taskId      task identifier
     * @param submissions non-null list of participant submissions for the task
     * @return estimated numeric truth, or {@code null} if no finite numeric estimate can be computed
     */
    Double evaluateTruth(String taskId, List<TaskSubmission> submissions);

    /**
     * Returns the default robust truth evaluator (median of numeric submissions).
     *
     * @return robust median {@link TruthEvaluationAdapter}
     */
    static TruthEvaluationAdapter defaultEvaluator() {
        return median();
    }

    /**
     * Returns a robust median evaluator over finite numeric submissions.
     *
     * @return median {@link TruthEvaluationAdapter}
     */
    static TruthEvaluationAdapter median() {
        return new TruthEvaluationAdapter() {
            @Override
            public Double evaluateTruth(String taskId, List<TaskSubmission> submissions) {
                List<Double> values = extractFiniteNumericValues(submissions);
                if (values.isEmpty()) {
                    return null;
                }
                Collections.sort(values);
                int n = values.size();
                if (n % 2 == 1) {
                    return values.get(n / 2);
                }
                return Double.valueOf((values.get(n / 2 - 1).doubleValue() + values.get(n / 2).doubleValue()) / 2.0);
            }
        };
    }

    /**
     * Returns a trimmed-mean evaluator that discards {@code trimFraction} of the smallest and largest
     * values before averaging the remaining numeric submissions.
     *
     * @param trimFraction fraction to trim from each tail, in {@code [0.0, 0.5)}
     * @return trimmed-mean {@link TruthEvaluationAdapter}
     */
    static TruthEvaluationAdapter trimmedMean(final double trimFraction) {
        if (!Double.isFinite(trimFraction) || trimFraction < 0.0 || trimFraction >= 0.5) {
            throw new IllegalArgumentException("trimFraction must be within [0.0, 0.5), got: " + trimFraction);
        }
        return new TruthEvaluationAdapter() {
            @Override
            public Double evaluateTruth(String taskId, List<TaskSubmission> submissions) {
                List<Double> values = extractFiniteNumericValues(submissions);
                if (values.isEmpty()) {
                    return null;
                }
                Collections.sort(values);
                int n = values.size();
                int trimCount = (int) Math.floor(n * trimFraction);
                if (trimCount * 2 >= n) {
                    trimCount = (n - 1) / 2;
                }
                double sum = 0.0;
                int count = 0;
                for (int i = trimCount; i < n - trimCount; i++) {
                    sum += values.get(i).doubleValue();
                    count++;
                }
                return count == 0 ? null : Double.valueOf(sum / count);
            }
        };
    }

    /**
     * Returns a simple arithmetic mean evaluator over finite numeric submissions.
     *
     * @return arithmetic mean {@link TruthEvaluationAdapter}
     */
    static TruthEvaluationAdapter mean() {
        return new TruthEvaluationAdapter() {
            @Override
            public Double evaluateTruth(String taskId, List<TaskSubmission> submissions) {
                List<Double> values = extractFiniteNumericValues(submissions);
                if (values.isEmpty()) {
                    return null;
                }
                double sum = 0.0;
                for (Double v : values) {
                    sum += v.doubleValue();
                }
                return Double.valueOf(sum / values.size());
            }
        };
    }

    /**
     * Extracts all non-null finite numeric values from a submission list.
     *
     * @param submissions submission list
     * @return mutable list of finite numeric values
     */
    static List<Double> extractFiniteNumericValues(List<TaskSubmission> submissions) {
        if (submissions == null || submissions.isEmpty()) {
            return new ArrayList<>();
        }
        List<Double> values = new ArrayList<>(submissions.size());
        for (TaskSubmission submission : submissions) {
            if (submission != null && submission.hasNumericValue()) {
                Double value = submission.getNumericValue();
                if (value != null && Double.isFinite(value.doubleValue())) {
                    values.add(value);
                }
            }
        }
        return values;
    }
}
