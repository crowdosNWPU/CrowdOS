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
package cn.crowdos.dataservice.quality;

import cn.crowdos.kernel.resource.TaskSubmission;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Numeric sensing quality evaluator using Median + MAD (Median Absolute Deviation) with IQR fallback
 * to reject noisy or malicious outliers prior to computing the filtered mean ground truth.
 */
public class OutlierFilteredMeanEvaluator implements QualityEvaluator {

    public static final String METHOD_NAME = "outlier-mean";

    private static final double MAD_CONSISTENCY_CONSTANT = 1.4826;
    private static final double IQR_TO_SIGMA = 1.349;
    private static final double EPSILON = 1e-9;

    private final double madThreshold;
    private final double iqrMultiplier;
    private final double anomalyScoreThreshold;

    public OutlierFilteredMeanEvaluator() {
        this(3.0, 1.5, 0.4);
    }

    public OutlierFilteredMeanEvaluator(double madThreshold, double iqrMultiplier, double anomalyScoreThreshold) {
        if (Double.isNaN(madThreshold) || madThreshold <= 0.0) {
            throw new IllegalArgumentException("madThreshold must be > 0, got: " + madThreshold);
        }
        if (Double.isNaN(iqrMultiplier) || iqrMultiplier <= 0.0) {
            throw new IllegalArgumentException("iqrMultiplier must be > 0, got: " + iqrMultiplier);
        }
        if (Double.isNaN(anomalyScoreThreshold) || anomalyScoreThreshold < 0.0 || anomalyScoreThreshold > 1.0) {
            throw new IllegalArgumentException(
                    "anomalyScoreThreshold must be in [0.0, 1.0], got: " + anomalyScoreThreshold
            );
        }
        this.madThreshold = madThreshold;
        this.iqrMultiplier = iqrMultiplier;
        this.anomalyScoreThreshold = anomalyScoreThreshold;
    }

    @Override
    public String getMethodName() {
        return METHOD_NAME;
    }

    @Override
    public QualityReport evaluate(String taskId, List<TaskSubmission> submissions) {
        if (submissions == null || submissions.isEmpty()) {
            return new QualityReport(
                    taskId, METHOD_NAME, null, null,
                    Collections.<String, Double>emptyMap(),
                    Collections.<String>emptySet(),
                    0, 1
            );
        }

        List<TaskSubmission> nonNull = new ArrayList<>(submissions.size());
        List<TaskSubmission> validNumeric = new ArrayList<>();
        Set<String> allParticipants = new LinkedHashSet<>();
        Set<String> invalidParticipants = new LinkedHashSet<>();

        for (TaskSubmission submission : submissions) {
            if (submission == null) {
                continue;
            }
            nonNull.add(submission);
            String pid = submission.getParticipantId();
            if (pid != null && !pid.trim().isEmpty()) {
                allParticipants.add(pid);
            }
            if (submission.hasNumericValue()
                    && !Double.isNaN(submission.getNumericValue())
                    && !Double.isInfinite(submission.getNumericValue())) {
                validNumeric.add(submission);
            } else if (pid != null && !pid.trim().isEmpty()) {
                invalidParticipants.add(pid);
            }
        }

        if (nonNull.isEmpty()) {
            return new QualityReport(
                    taskId, METHOD_NAME, null, null,
                    Collections.<String, Double>emptyMap(),
                    Collections.<String>emptySet(),
                    0, 1
            );
        }

        if (validNumeric.isEmpty()) {
            Map<String, Double> zeroScores = new LinkedHashMap<>();
            for (String pid : allParticipants) {
                zeroScores.put(pid, 0.0);
            }
            return new QualityReport(
                    taskId, METHOD_NAME, null, null,
                    zeroScores, allParticipants, nonNull.size(), 1
            );
        }

        int m = validNumeric.size();
        if (m <= 2) {
            double sum = 0.0;
            for (TaskSubmission s : validNumeric) {
                sum += s.getNumericValue();
            }
            double mean = sum / m;
            Map<String, Double> scores = new LinkedHashMap<>();
            Set<String> anomalies = new LinkedHashSet<>(invalidParticipants);
            for (String pid : allParticipants) {
                scores.put(pid, invalidParticipants.contains(pid) ? 0.0 : 1.0);
            }
            return new QualityReport(
                    taskId, METHOD_NAME, mean, null,
                    scores, anomalies, nonNull.size(), 1
            );
        }

        double[] values = new double[m];
        for (int i = 0; i < m; i++) {
            values[i] = validNumeric.get(i).getNumericValue();
        }
        double[] sorted = Arrays.copyOf(values, m);
        Arrays.sort(sorted);

        double median = WeightedTruthDiscoveryEvaluator.computeMedian(sorted);
        double[] absDevs = new double[m];
        for (int i = 0; i < m; i++) {
            absDevs[i] = Math.abs(values[i] - median);
        }
        double mad = WeightedTruthDiscoveryEvaluator.computeMedian(absDevs);
        double sigmaMad = MAD_CONSISTENCY_CONSTANT * mad;

        double q1 = computePercentile(sorted, 25.0);
        double q3 = computePercentile(sorted, 75.0);
        double iqr = q3 - q1;
        double lowerFence = q1 - iqrMultiplier * iqr;
        double upperFence = q3 + iqrMultiplier * iqr;

        boolean[] isOutlier = new boolean[m];
        double inlierSum = 0.0;
        int inlierCount = 0;

        for (int i = 0; i < m; i++) {
            double v = values[i];
            boolean outlier;
            if (sigmaMad > EPSILON) {
                double modZ = Math.abs(v - median) / sigmaMad;
                outlier = modZ > madThreshold;
            } else if (iqr > EPSILON) {
                outlier = (v < lowerFence) || (v > upperFence);
            } else {
                outlier = Math.abs(v - median) > EPSILON;
            }
            isOutlier[i] = outlier;
            if (!outlier) {
                inlierSum += v;
                inlierCount++;
            }
        }

        double filteredMean = inlierCount > 0 ? (inlierSum / inlierCount) : median;
        double effectiveScale;
        if (sigmaMad > EPSILON) {
            effectiveScale = sigmaMad;
        } else if (iqr > EPSILON) {
            effectiveScale = iqr / IQR_TO_SIGMA;
        } else {
            effectiveScale = 0.0;
        }

        Map<String, Double> scoreSums = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        Set<String> anomalies = new LinkedHashSet<>(invalidParticipants);
        double scoreDenom = madThreshold * 0.7;

        for (int i = 0; i < m; i++) {
            TaskSubmission s = validNumeric.get(i);
            String pid = s.getParticipantId();
            if (pid == null || pid.trim().isEmpty()) {
                continue;
            }
            double dev = Math.abs(values[i] - filteredMean);
            double score;
            if (effectiveScale > EPSILON) {
                double z = dev / effectiveScale;
                score = Math.exp(-0.5 * Math.pow(z / scoreDenom, 2));
                if (isOutlier[i]) {
                    score = Math.min(score, Math.min(0.25, anomalyScoreThreshold * 0.5));
                }
            } else {
                score = dev <= EPSILON ? 1.0 : 0.0;
            }
            if (isOutlier[i]) {
                anomalies.add(pid);
            }
            scoreSums.put(pid, scoreSums.getOrDefault(pid, 0.0) + score);
            counts.put(pid, counts.getOrDefault(pid, 0) + 1);
        }

        Map<String, Double> finalScores = new LinkedHashMap<>(allParticipants.size());
        for (String pid : allParticipants) {
            if (!scoreSums.containsKey(pid)) {
                finalScores.put(pid, 0.0);
                anomalies.add(pid);
                continue;
            }
            int validCount = counts.get(pid);
            double avgScore = scoreSums.get(pid) / validCount;
            if (invalidParticipants.contains(pid)) {
                avgScore = Math.min(avgScore, 0.2);
            }
            finalScores.put(pid, avgScore);
            if (avgScore < anomalyScoreThreshold) {
                anomalies.add(pid);
            }
        }

        return new QualityReport(
                taskId, METHOD_NAME, filteredMean, null,
                finalScores, anomalies, nonNull.size(), 1
        );
    }

    static double computePercentile(double[] sortedValues, double percentile) {
        int n = sortedValues.length;
        if (n == 1) {
            return sortedValues[0];
        }
        double rank = (percentile / 100.0) * (n - 1);
        int lowerIndex = (int) Math.floor(rank);
        int upperIndex = (int) Math.ceil(rank);
        if (lowerIndex == upperIndex) {
            return sortedValues[lowerIndex];
        }
        double weight = rank - lowerIndex;
        return sortedValues[lowerIndex] + weight * (sortedValues[upperIndex] - sortedValues[lowerIndex]);
    }
}
