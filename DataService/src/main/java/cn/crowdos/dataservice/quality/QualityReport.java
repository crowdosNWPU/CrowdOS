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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable evaluation result produced by a {@link QualityEvaluator} for a task's submissions.
 */
public final class QualityReport {

    private final String taskId;
    private final String methodName;
    private final Double aggregatedNumericTruth;
    private final String aggregatedCategoryTruth;
    private final Map<String, Double> participantQualityScores;
    private final Set<String> anomalyParticipantIds;
    private final int submissionCount;
    private final int iterations;

    @JsonCreator
    public QualityReport(
            @JsonProperty("taskId") String taskId,
            @JsonProperty("methodName") String methodName,
            @JsonProperty("aggregatedNumericTruth") Double aggregatedNumericTruth,
            @JsonProperty("aggregatedCategoryTruth") String aggregatedCategoryTruth,
            @JsonProperty("participantQualityScores") Map<String, Double> participantQualityScores,
            @JsonProperty("anomalyParticipantIds") Set<String> anomalyParticipantIds,
            @JsonProperty("submissionCount") int submissionCount,
            @JsonProperty("iterations") int iterations) {
        this.taskId = taskId;
        this.methodName = methodName;
        this.aggregatedNumericTruth = aggregatedNumericTruth;
        this.aggregatedCategoryTruth = aggregatedCategoryTruth;
        this.submissionCount = Math.max(0, submissionCount);
        this.iterations = Math.max(0, iterations);

        if (participantQualityScores == null || participantQualityScores.isEmpty()) {
            this.participantQualityScores = Collections.emptyMap();
        } else {
            Map<String, Double> sanitized = new LinkedHashMap<>(participantQualityScores.size());
            for (Map.Entry<String, Double> entry : participantQualityScores.entrySet()) {
                if (entry.getKey() != null) {
                    sanitized.put(entry.getKey(), clampScore(entry.getValue()));
                }
            }
            this.participantQualityScores = Collections.unmodifiableMap(sanitized);
        }

        if (anomalyParticipantIds == null || anomalyParticipantIds.isEmpty()) {
            this.anomalyParticipantIds = Collections.emptySet();
        } else {
            Set<String> sanitizedAnomalies = new LinkedHashSet<>();
            for (String id : anomalyParticipantIds) {
                if (id != null && !id.trim().isEmpty()) {
                    sanitizedAnomalies.add(id);
                }
            }
            this.anomalyParticipantIds = Collections.unmodifiableSet(sanitizedAnomalies);
        }
    }

    private static double clampScore(Double raw) {
        if (raw == null || Double.isNaN(raw) || Double.isInfinite(raw)) {
            return 0.0;
        }
        if (raw < 0.0) {
            return 0.0;
        }
        if (raw > 1.0) {
            return 1.0;
        }
        return raw;
    }

    public String getTaskId() {
        return taskId;
    }

    public String getMethodName() {
        return methodName;
    }

    public Double getAggregatedNumericTruth() {
        return aggregatedNumericTruth;
    }

    public String getAggregatedCategoryTruth() {
        return aggregatedCategoryTruth;
    }

    public Map<String, Double> getParticipantQualityScores() {
        return participantQualityScores;
    }

    public Set<String> getAnomalyParticipantIds() {
        return anomalyParticipantIds;
    }

    public int getSubmissionCount() {
        return submissionCount;
    }

    public int getIterations() {
        return iterations;
    }

    /**
     * Checks whether the given participant was flagged as an anomaly in this report.
     *
     * @param participantId participant identifier
     * @return {@code true} if flagged as anomalous
     */
    public boolean isAnomaly(String participantId) {
        return participantId != null && anomalyParticipantIds.contains(participantId);
    }

    /**
     * Returns the normalized quality score in {@code [0, 1]} for a participant, or {@code null} if absent.
     *
     * @param participantId participant identifier
     * @return quality score or {@code null}
     */
    public Double getQualityScore(String participantId) {
        return participantId == null ? null : participantQualityScores.get(participantId);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof QualityReport)) return false;
        QualityReport that = (QualityReport) o;
        return submissionCount == that.submissionCount
                && iterations == that.iterations
                && Objects.equals(taskId, that.taskId)
                && Objects.equals(methodName, that.methodName)
                && Objects.equals(aggregatedNumericTruth, that.aggregatedNumericTruth)
                && Objects.equals(aggregatedCategoryTruth, that.aggregatedCategoryTruth)
                && Objects.equals(participantQualityScores, that.participantQualityScores)
                && Objects.equals(anomalyParticipantIds, that.anomalyParticipantIds);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                taskId, methodName, aggregatedNumericTruth, aggregatedCategoryTruth,
                participantQualityScores, anomalyParticipantIds, submissionCount, iterations
        );
    }

    @Override
    public String toString() {
        return "QualityReport{"
                + "taskId='" + taskId + '\''
                + ", methodName='" + methodName + '\''
                + ", aggregatedNumericTruth=" + aggregatedNumericTruth
                + ", aggregatedCategoryTruth='" + aggregatedCategoryTruth + '\''
                + ", participantQualityScores=" + participantQualityScores
                + ", anomalyParticipantIds=" + anomalyParticipantIds
                + ", submissionCount=" + submissionCount
                + ", iterations=" + iterations
                + '}';
    }
}
