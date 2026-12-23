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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Categorical consensus evaluator using majority/plurality voting.
 *
 * <p>Determines the winning label by vote count (with deterministic lexicographical tie-breaking),
 * assigns agreement quality scores in {@code [0, 1]}, and flags dissenting minority voters and
 * missing/empty-label submissions as anomalies.</p>
 */
public class MajorityVotingEvaluator implements QualityEvaluator {

    public static final String METHOD_NAME = "majority";

    private final double anomalyScoreThreshold;

    public MajorityVotingEvaluator() {
        this(0.5);
    }

    public MajorityVotingEvaluator(double anomalyScoreThreshold) {
        if (Double.isNaN(anomalyScoreThreshold) || anomalyScoreThreshold < 0.0 || anomalyScoreThreshold > 1.0) {
            throw new IllegalArgumentException(
                    "anomalyScoreThreshold must be in [0.0, 1.0], got: " + anomalyScoreThreshold
            );
        }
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
        for (TaskSubmission submission : submissions) {
            if (submission != null) {
                nonNull.add(submission);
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

        Map<String, Integer> voteCounts = new LinkedHashMap<>();
        int validVotes = 0;
        for (TaskSubmission submission : nonNull) {
            if (submission.hasCategoryValue()) {
                String label = submission.getCategoryValue().trim();
                voteCounts.put(label, voteCounts.getOrDefault(label, 0) + 1);
                validVotes++;
            }
        }

        if (validVotes == 0) {
            Map<String, Double> zeroScores = new LinkedHashMap<>();
            Set<String> allAnomalies = new LinkedHashSet<>();
            for (TaskSubmission submission : nonNull) {
                String pid = submission.getParticipantId();
                if (pid != null && !pid.trim().isEmpty()) {
                    zeroScores.put(pid, 0.0);
                    allAnomalies.add(pid);
                }
            }
            return new QualityReport(
                    taskId, METHOD_NAME, null, null,
                    zeroScores, allAnomalies, nonNull.size(), 1
            );
        }

        String winner = null;
        int winnerCount = -1;
        for (Map.Entry<String, Integer> entry : voteCounts.entrySet()) {
            String label = entry.getKey();
            int count = entry.getValue();
            if (count > winnerCount || (count == winnerCount && winner != null && label.compareTo(winner) < 0)) {
                winner = label;
                winnerCount = count;
            }
        }

        Map<String, Double> scoreSums = new LinkedHashMap<>();
        Map<String, Integer> countsByParticipant = new LinkedHashMap<>();
        Set<String> anomalies = new LinkedHashSet<>();

        for (TaskSubmission submission : nonNull) {
            String pid = submission.getParticipantId();
            if (pid == null || pid.trim().isEmpty()) {
                continue;
            }
            double submissionScore;
            if (!submission.hasCategoryValue()) {
                submissionScore = 0.0;
                anomalies.add(pid);
            } else {
                String label = submission.getCategoryValue().trim();
                int labelCount = voteCounts.get(label);
                if (label.equals(winner)) {
                    submissionScore = 1.0;
                } else if (labelCount == winnerCount) {
                    // Exact tie with the winner: neutral agreement, not flagged as an anomaly
                    submissionScore = 0.5;
                } else {
                    submissionScore = 0.5 * ((double) labelCount / (double) validVotes);
                    if (validVotes >= 2) {
                        anomalies.add(pid);
                    }
                }
            }
            scoreSums.put(pid, scoreSums.getOrDefault(pid, 0.0) + submissionScore);
            countsByParticipant.put(pid, countsByParticipant.getOrDefault(pid, 0) + 1);
        }

        Map<String, Double> qualityScores = new LinkedHashMap<>(scoreSums.size());
        for (Map.Entry<String, Double> entry : scoreSums.entrySet()) {
            String pid = entry.getKey();
            double avgScore = entry.getValue() / countsByParticipant.get(pid);
            qualityScores.put(pid, avgScore);
            if (avgScore < anomalyScoreThreshold && validVotes >= 2 && winnerCount > 1) {
                anomalies.add(pid);
            }
        }

        return new QualityReport(
                taskId, METHOD_NAME, null, winner,
                qualityScores, anomalies, nonNull.size(), 1
        );
    }
}
