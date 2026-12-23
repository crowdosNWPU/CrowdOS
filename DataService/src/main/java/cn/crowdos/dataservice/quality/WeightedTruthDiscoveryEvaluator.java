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
 * Iterative weighted truth discovery evaluator (CRH / TruthFinder style).
 *
 * <p>Supports both continuous numeric submissions and discrete categorical submissions.
 * Alternates between estimating weighted ground truth and updating participant reliability weights
 * until convergence, guarding zero-variance, single-submission, and empty-input edge cases.</p>
 */
public class WeightedTruthDiscoveryEvaluator implements QualityEvaluator {

    public static final String METHOD_NAME = "truth-discovery";

    private static final double MAD_CONSISTENCY_CONSTANT = 1.4826;
    private static final double SCORE_DECAY_SIGMA = 2.5;

    private final int maxIterations;
    private final double convergenceThreshold;
    private final double anomalyScoreThreshold;
    private final double epsilon;

    public WeightedTruthDiscoveryEvaluator() {
        this(50, 1e-6, 0.4, 1e-6);
    }

    public WeightedTruthDiscoveryEvaluator(
            int maxIterations,
            double convergenceThreshold,
            double anomalyScoreThreshold,
            double epsilon) {
        if (maxIterations < 1) {
            throw new IllegalArgumentException("maxIterations must be >= 1, got: " + maxIterations);
        }
        if (Double.isNaN(convergenceThreshold) || convergenceThreshold <= 0.0) {
            throw new IllegalArgumentException("convergenceThreshold must be > 0, got: " + convergenceThreshold);
        }
        if (Double.isNaN(anomalyScoreThreshold) || anomalyScoreThreshold < 0.0 || anomalyScoreThreshold > 1.0) {
            throw new IllegalArgumentException(
                    "anomalyScoreThreshold must be in [0.0, 1.0], got: " + anomalyScoreThreshold
            );
        }
        if (Double.isNaN(epsilon) || epsilon <= 0.0) {
            throw new IllegalArgumentException("epsilon must be > 0, got: " + epsilon);
        }
        this.maxIterations = maxIterations;
        this.convergenceThreshold = convergenceThreshold;
        this.anomalyScoreThreshold = anomalyScoreThreshold;
        this.epsilon = epsilon;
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
                    0, 0
            );
        }

        List<TaskSubmission> nonNull = new ArrayList<>(submissions.size());
        List<TaskSubmission> numericSubmissions = new ArrayList<>();
        List<TaskSubmission> categorySubmissions = new ArrayList<>();
        Set<String> allParticipants = new LinkedHashSet<>();

        for (TaskSubmission submission : submissions) {
            if (submission == null) {
                continue;
            }
            nonNull.add(submission);
            String pid = submission.getParticipantId();
            if (pid != null && !pid.trim().isEmpty()) {
                allParticipants.add(pid);
            }
            if (isValidNumeric(submission)) {
                numericSubmissions.add(submission);
            }
            if (submission.hasCategoryValue()) {
                categorySubmissions.add(submission);
            }
        }

        if (nonNull.isEmpty()) {
            return new QualityReport(
                    taskId, METHOD_NAME, null, null,
                    Collections.<String, Double>emptyMap(),
                    Collections.<String>emptySet(),
                    0, 0
            );
        }

        if (numericSubmissions.isEmpty() && categorySubmissions.isEmpty()) {
            Map<String, Double> zeroScores = new LinkedHashMap<>();
            for (String pid : allParticipants) {
                zeroScores.put(pid, 0.0);
            }
            return new QualityReport(
                    taskId, METHOD_NAME, null, null,
                    zeroScores, allParticipants, nonNull.size(), 1
            );
        }

        NumericResult numericResult = numericSubmissions.isEmpty()
                ? null : evaluateNumeric(numericSubmissions);
        CategoryResult categoryResult = categorySubmissions.isEmpty()
                ? null : evaluateCategorical(categorySubmissions);

        Double numericTruth = numericResult == null ? null : numericResult.truth;
        String categoryTruth = categoryResult == null ? null : categoryResult.truth;
        int iterations = Math.max(
                numericResult == null ? 0 : numericResult.iterations,
                categoryResult == null ? 0 : categoryResult.iterations
        );

        Map<String, Double> finalScores = new LinkedHashMap<>();
        Set<String> finalAnomalies = new LinkedHashSet<>();

        for (String pid : allParticipants) {
            double sum = 0.0;
            int parts = 0;
            boolean flagged = false;

            if (numericResult != null) {
                Double score = numericResult.scores.get(pid);
                if (score != null) {
                    sum += score;
                    parts++;
                    if (numericResult.anomalies.contains(pid)) {
                        flagged = true;
                    }
                } else {
                    sum += 0.0;
                    parts++;
                    flagged = true;
                }
            }

            if (categoryResult != null) {
                Double score = categoryResult.scores.get(pid);
                if (score != null) {
                    sum += score;
                    parts++;
                    if (categoryResult.anomalies.contains(pid)) {
                        flagged = true;
                    }
                } else {
                    sum += 0.0;
                    parts++;
                    flagged = true;
                }
            }

            double finalScore = parts == 0 ? 0.0 : (sum / parts);
            finalScores.put(pid, finalScore);
            if (flagged || finalScore < anomalyScoreThreshold) {
                finalAnomalies.add(pid);
            }
        }

        return new QualityReport(
                taskId, METHOD_NAME, numericTruth, categoryTruth,
                finalScores, finalAnomalies, nonNull.size(), iterations
        );
    }

    private NumericResult evaluateNumeric(List<TaskSubmission> submissions) {
        int m = submissions.size();
        if (m == 1) {
            TaskSubmission only = submissions.get(0);
            Map<String, Double> scores = new LinkedHashMap<>();
            if (only.getParticipantId() != null) {
                scores.put(only.getParticipantId(), 1.0);
            }
            return new NumericResult(only.getNumericValue(), scores, Collections.<String>emptySet(), 1);
        }

        double[] values = new double[m];
        Map<String, List<Double>> valuesByParticipant = new LinkedHashMap<>();
        for (int i = 0; i < m; i++) {
            TaskSubmission s = submissions.get(i);
            double v = s.getNumericValue();
            values[i] = v;
            if (s.getParticipantId() != null) {
                valuesByParticipant
                        .computeIfAbsent(s.getParticipantId(), k -> new ArrayList<Double>())
                        .add(v);
            }
        }

        // Robust median initialization resists extreme malicious readings from iteration 0
        double truth = computeMedian(values);
        Map<String, Double> weights = new LinkedHashMap<>();
        for (String pid : valuesByParticipant.keySet()) {
            weights.put(pid, 1.0);
        }

        int iterationsRun = 0;
        for (int iter = 1; iter <= maxIterations; iter++) {
            iterationsRun = iter;

            int participantCount = valuesByParticipant.size();
            double[] errors = new double[participantCount];
            Map<String, Double> errorByParticipant = new LinkedHashMap<>(participantCount);
            double totalError = 0.0;
            int idx = 0;
            for (Map.Entry<String, List<Double>> entry : valuesByParticipant.entrySet()) {
                double sumSq = 0.0;
                List<Double> pVals = entry.getValue();
                for (double v : pVals) {
                    double diff = v - truth;
                    sumSq += diff * diff;
                }
                double mse = sumSq / pVals.size();
                errorByParticipant.put(entry.getKey(), mse);
                errors[idx++] = mse;
                totalError += mse;
            }

            // Zero-variance guard: all submissions match the truth estimate
            if (totalError <= epsilon) {
                for (String pid : valuesByParticipant.keySet()) {
                    weights.put(pid, 1.0);
                }
                break;
            }

            // Adaptive error floor using the median participant error keeps honest workers balanced
            double adaptiveFloor = Math.max(epsilon, computeMedian(errors));
            for (Map.Entry<String, Double> entry : errorByParticipant.entrySet()) {
                double weight = 1.0 / (entry.getValue() + adaptiveFloor);
                weights.put(entry.getKey(), weight);
            }

            double weightedSum = 0.0;
            double weightTotal = 0.0;
            for (TaskSubmission s : submissions) {
                double w = s.getParticipantId() == null ? 1.0 : weights.getOrDefault(s.getParticipantId(), 1.0);
                weightedSum += w * s.getNumericValue();
                weightTotal += w;
            }

            double nextTruth = weightTotal > 0.0 ? (weightedSum / weightTotal) : truth;
            double delta = Math.abs(nextTruth - truth);
            truth = nextTruth;
            if (delta <= convergenceThreshold * (1.0 + Math.abs(truth))) {
                break;
            }
        }

        // Compute normalized participant quality scores in [0, 1] and anomalies
        double[] absResiduals = new double[m];
        for (int i = 0; i < m; i++) {
            absResiduals[i] = Math.abs(values[i] - truth);
        }
        double mad = computeMedian(absResiduals);
        double robustSigma = MAD_CONSISTENCY_CONSTANT * mad;

        double maxWeight = 0.0;
        for (double w : weights.values()) {
            if (w > maxWeight) {
                maxWeight = w;
            }
        }

        Map<String, Double> scores = new LinkedHashMap<>(valuesByParticipant.size());
        Set<String> anomalies = new LinkedHashSet<>();

        for (Map.Entry<String, List<Double>> entry : valuesByParticipant.entrySet()) {
            String pid = entry.getKey();
            List<Double> pVals = entry.getValue();
            double meanAbsErr = 0.0;
            for (double v : pVals) {
                meanAbsErr += Math.abs(v - truth);
            }
            meanAbsErr /= pVals.size();

            double qualityScore;
            if (robustSigma > epsilon) {
                double z = meanAbsErr / robustSigma;
                qualityScore = Math.exp(-0.5 * Math.pow(z / SCORE_DECAY_SIGMA, 2));
            } else if (meanAbsErr <= epsilon) {
                qualityScore = 1.0;
            } else {
                double w = weights.getOrDefault(pid, 0.0);
                qualityScore = maxWeight > 0.0 ? (w / maxWeight) : 0.0;
            }

            scores.put(pid, qualityScore);
            if (qualityScore < anomalyScoreThreshold) {
                anomalies.add(pid);
            }
        }

        return new NumericResult(truth, scores, anomalies, iterationsRun);
    }

    private CategoryResult evaluateCategorical(List<TaskSubmission> submissions) {
        int m = submissions.size();
        if (m == 1) {
            TaskSubmission only = submissions.get(0);
            Map<String, Double> scores = new LinkedHashMap<>();
            if (only.getParticipantId() != null) {
                scores.put(only.getParticipantId(), 1.0);
            }
            return new CategoryResult(
                    only.getCategoryValue().trim(),
                    scores,
                    Collections.<String>emptySet(),
                    1
            );
        }

        Map<String, List<String>> labelsByParticipant = new LinkedHashMap<>();
        for (TaskSubmission s : submissions) {
            String pid = s.getParticipantId();
            if (pid != null) {
                labelsByParticipant
                        .computeIfAbsent(pid, k -> new ArrayList<String>())
                        .add(s.getCategoryValue().trim());
            }
        }

        Map<String, Double> weights = new LinkedHashMap<>();
        for (String pid : labelsByParticipant.keySet()) {
            weights.put(pid, 1.0);
        }

        Map<String, Double> labelProbs = new LinkedHashMap<>();
        int iterationsRun = 0;
        int participantCount = labelsByParticipant.size();

        for (int iter = 1; iter <= maxIterations; iter++) {
            iterationsRun = iter;

            Map<String, Double> supportByLabel = new LinkedHashMap<>();
            double totalSupport = 0.0;
            for (Map.Entry<String, List<String>> entry : labelsByParticipant.entrySet()) {
                double w = weights.get(entry.getKey());
                for (String label : entry.getValue()) {
                    supportByLabel.put(label, supportByLabel.getOrDefault(label, 0.0) + w);
                    totalSupport += w;
                }
            }

            labelProbs = new LinkedHashMap<>(supportByLabel.size());
            for (Map.Entry<String, Double> entry : supportByLabel.entrySet()) {
                double p = totalSupport > 0.0 ? (entry.getValue() / totalSupport) : 0.0;
                labelProbs.put(entry.getKey(), p);
            }

            Map<String, Double> errorByParticipant = new LinkedHashMap<>(participantCount);
            double totalError = 0.0;
            for (Map.Entry<String, List<String>> entry : labelsByParticipant.entrySet()) {
                double sumErr = 0.0;
                List<String> labels = entry.getValue();
                for (String label : labels) {
                    sumErr += (1.0 - labelProbs.getOrDefault(label, 0.0));
                }
                double avgErr = sumErr / labels.size();
                errorByParticipant.put(entry.getKey(), avgErr);
                totalError += avgErr;
            }

            // Zero-variance guard: complete consensus
            if (totalError <= epsilon) {
                break;
            }

            // CRH log-weight update
            Map<String, Double> nextWeights = new LinkedHashMap<>(participantCount);
            double prevWeightSum = 0.0;
            double nextWeightSum = 0.0;
            for (double w : weights.values()) {
                prevWeightSum += w;
            }
            for (Map.Entry<String, Double> entry : errorByParticipant.entrySet()) {
                double ratio = (entry.getValue() + epsilon) / (totalError + participantCount * epsilon);
                double nextW = Math.max(epsilon, -Math.log(Math.min(1.0, Math.max(epsilon, ratio))));
                nextWeights.put(entry.getKey(), nextW);
                nextWeightSum += nextW;
            }

            double maxDelta = 0.0;
            for (String pid : weights.keySet()) {
                double prevNorm = prevWeightSum > 0.0 ? weights.get(pid) / prevWeightSum : 0.0;
                double nextNorm = nextWeightSum > 0.0 ? nextWeights.get(pid) / nextWeightSum : 0.0;
                maxDelta = Math.max(maxDelta, Math.abs(nextNorm - prevNorm));
            }
            weights = nextWeights;
            if (maxDelta <= convergenceThreshold) {
                break;
            }
        }

        String winner = null;
        double winnerProb = -1.0;
        for (Map.Entry<String, Double> entry : labelProbs.entrySet()) {
            String label = entry.getKey();
            double prob = entry.getValue();
            if (prob > winnerProb + 1e-12
                    || (Math.abs(prob - winnerProb) <= 1e-12 && winner != null && label.compareTo(winner) < 0)) {
                winner = label;
                winnerProb = prob;
            }
        }

        Map<String, Double> scores = new LinkedHashMap<>(participantCount);
        Set<String> anomalies = new LinkedHashSet<>();
        for (Map.Entry<String, List<String>> entry : labelsByParticipant.entrySet()) {
            String pid = entry.getKey();
            List<String> labels = entry.getValue();
            double agreement = 0.0;
            for (String label : labels) {
                agreement += labelProbs.getOrDefault(label, 0.0);
            }
            double score = agreement / labels.size();
            scores.put(pid, score);
            if (score < anomalyScoreThreshold) {
                anomalies.add(pid);
            }
        }

        return new CategoryResult(winner, scores, anomalies, iterationsRun);
    }

    private static boolean isValidNumeric(TaskSubmission submission) {
        if (submission == null || !submission.hasNumericValue()) {
            return false;
        }
        double value = submission.getNumericValue();
        return !Double.isNaN(value) && !Double.isInfinite(value);
    }

    static double computeMedian(double[] values) {
        if (values == null || values.length == 0) {
            throw new IllegalArgumentException("Cannot compute median of empty array");
        }
        double[] sorted = Arrays.copyOf(values, values.length);
        Arrays.sort(sorted);
        int n = sorted.length;
        if ((n & 1) == 1) {
            return sorted[n / 2];
        }
        return (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0;
    }

    private static final class NumericResult {
        final double truth;
        final Map<String, Double> scores;
        final Set<String> anomalies;
        final int iterations;

        NumericResult(double truth, Map<String, Double> scores, Set<String> anomalies, int iterations) {
            this.truth = truth;
            this.scores = scores;
            this.anomalies = anomalies;
            this.iterations = iterations;
        }
    }

    private static final class CategoryResult {
        final String truth;
        final Map<String, Double> scores;
        final Set<String> anomalies;
        final int iterations;

        CategoryResult(String truth, Map<String, Double> scores, Set<String> anomalies, int iterations) {
            this.truth = truth;
            this.scores = scores;
            this.anomalies = anomalies;
            this.iterations = iterations;
        }
    }
}
