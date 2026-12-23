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
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Multi-seed aggregated statistics across all 9 evaluation metrics for a single CrowdOS algorithm.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AggregatedAlgorithmMetrics {

    private String algorithmName;
    private String paperVenue;
    private int seedCount;
    private MetricSummary assignmentRate;
    private MetricSummary completionRate;
    private MetricSummary totalTravelDistance;
    private MetricSummary avgTravelDistance;
    private MetricSummary totalCost;
    private MetricSummary runtimeMillis;
    private MetricSummary workloadStdDev;
    private MetricSummary workloadGini;
    private MetricSummary truthMae;

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public AggregatedAlgorithmMetrics() {
    }

    public AggregatedAlgorithmMetrics(
            String algorithmName,
            String paperVenue,
            int seedCount,
            MetricSummary assignmentRate,
            MetricSummary completionRate,
            MetricSummary totalTravelDistance,
            MetricSummary avgTravelDistance,
            MetricSummary totalCost,
            MetricSummary runtimeMillis,
            MetricSummary workloadStdDev,
            MetricSummary workloadGini,
            MetricSummary truthMae) {
        this.algorithmName = algorithmName;
        this.paperVenue = paperVenue;
        this.seedCount = seedCount;
        this.assignmentRate = assignmentRate;
        this.completionRate = completionRate;
        this.totalTravelDistance = totalTravelDistance;
        this.avgTravelDistance = avgTravelDistance;
        this.totalCost = totalCost;
        this.runtimeMillis = runtimeMillis;
        this.workloadStdDev = workloadStdDev;
        this.workloadGini = workloadGini;
        this.truthMae = truthMae;
    }

    /**
     * Aggregates a list of per-seed {@link SimulationResult} runs for one algorithm.
     *
     * @param algorithmName algorithm name
     * @param paperVenue    venue/source label
     * @param runs          per-seed simulation results for this algorithm
     * @return aggregated {@link AggregatedAlgorithmMetrics}
     */
    public static AggregatedAlgorithmMetrics fromRuns(
            String algorithmName,
            String paperVenue,
            List<SimulationResult> runs) {
        List<SimulationResult> safeRuns = runs == null ? new ArrayList<SimulationResult>() : runs;
        MetricSummary assignSummary = summarize(safeRuns, MetricKey.ASSIGNMENT_RATE, false);
        MetricSummary completeSummary = summarize(safeRuns, MetricKey.COMPLETION_RATE, false);
        MetricSummary totalDistSummary = summarize(safeRuns, MetricKey.TOTAL_TRAVEL_DISTANCE, false);
        MetricSummary avgDistSummary = summarize(safeRuns, MetricKey.AVG_TRAVEL_DISTANCE, false);
        MetricSummary costSummary = summarize(safeRuns, MetricKey.TOTAL_COST, false);
        MetricSummary runtimeSummary = summarize(safeRuns, MetricKey.RUNTIME_MILLIS, false);
        MetricSummary stdDevSummary = summarize(safeRuns, MetricKey.WORKLOAD_STD_DEV, false);
        MetricSummary giniSummary = summarize(safeRuns, MetricKey.WORKLOAD_GINI, false);
        MetricSummary maeSummary = summarize(safeRuns, MetricKey.TRUTH_MAE, true);

        return new AggregatedAlgorithmMetrics(
                algorithmName,
                paperVenue,
                safeRuns.size(),
                assignSummary,
                completeSummary,
                totalDistSummary,
                avgDistSummary,
                costSummary,
                runtimeSummary,
                stdDevSummary,
                giniSummary,
                maeSummary
        );
    }

    private static MetricSummary summarize(List<SimulationResult> runs, MetricKey key, boolean nullableWhenEmpty) {
        List<Double> values = new ArrayList<>(runs.size());
        for (SimulationResult run : runs) {
            Double v = key.extract(run);
            if (v != null && Double.isFinite(v.doubleValue())) {
                values.add(v);
            }
        }
        if (values.isEmpty() && nullableWhenEmpty) {
            return null;
        }
        return MetricSummary.fromValues(values);
    }

    /**
     * Retrieves the {@link MetricSummary} corresponding to the given {@link MetricKey}.
     *
     * @param key metric key
     * @return metric summary (may be {@code null} for {@link MetricKey#TRUTH_MAE})
     */
    public MetricSummary getMetric(MetricKey key) {
        if (key == null) {
            throw new IllegalArgumentException("MetricKey must not be null");
        }
        switch (key) {
            case ASSIGNMENT_RATE:
                return assignmentRate;
            case COMPLETION_RATE:
                return completionRate;
            case TOTAL_TRAVEL_DISTANCE:
                return totalTravelDistance;
            case AVG_TRAVEL_DISTANCE:
                return avgTravelDistance;
            case TOTAL_COST:
                return totalCost;
            case RUNTIME_MILLIS:
                return runtimeMillis;
            case WORKLOAD_STD_DEV:
                return workloadStdDev;
            case WORKLOAD_GINI:
                return workloadGini;
            case TRUTH_MAE:
                return truthMae;
            default:
                throw new IllegalArgumentException("Unsupported MetricKey: " + key);
        }
    }

    public String getAlgorithmName() {
        return algorithmName;
    }

    public void setAlgorithmName(String algorithmName) {
        this.algorithmName = algorithmName;
    }

    public String getPaperVenue() {
        return paperVenue;
    }

    public void setPaperVenue(String paperVenue) {
        this.paperVenue = paperVenue;
    }

    public int getSeedCount() {
        return seedCount;
    }

    public void setSeedCount(int seedCount) {
        this.seedCount = seedCount;
    }

    public MetricSummary getAssignmentRate() {
        return assignmentRate;
    }

    public void setAssignmentRate(MetricSummary assignmentRate) {
        this.assignmentRate = assignmentRate;
    }

    public MetricSummary getCompletionRate() {
        return completionRate;
    }

    public void setCompletionRate(MetricSummary completionRate) {
        this.completionRate = completionRate;
    }

    public MetricSummary getTotalTravelDistance() {
        return totalTravelDistance;
    }

    public void setTotalTravelDistance(MetricSummary totalTravelDistance) {
        this.totalTravelDistance = totalTravelDistance;
    }

    public MetricSummary getAvgTravelDistance() {
        return avgTravelDistance;
    }

    public void setAvgTravelDistance(MetricSummary avgTravelDistance) {
        this.avgTravelDistance = avgTravelDistance;
    }

    public MetricSummary getTotalCost() {
        return totalCost;
    }

    public void setTotalCost(MetricSummary totalCost) {
        this.totalCost = totalCost;
    }

    public MetricSummary getRuntimeMillis() {
        return runtimeMillis;
    }

    public void setRuntimeMillis(MetricSummary runtimeMillis) {
        this.runtimeMillis = runtimeMillis;
    }

    public MetricSummary getWorkloadStdDev() {
        return workloadStdDev;
    }

    public void setWorkloadStdDev(MetricSummary workloadStdDev) {
        this.workloadStdDev = workloadStdDev;
    }

    public MetricSummary getWorkloadGini() {
        return workloadGini;
    }

    public void setWorkloadGini(MetricSummary workloadGini) {
        this.workloadGini = workloadGini;
    }

    public MetricSummary getTruthMae() {
        return truthMae;
    }

    public void setTruthMae(MetricSummary truthMae) {
        this.truthMae = truthMae;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof AggregatedAlgorithmMetrics)) return false;
        AggregatedAlgorithmMetrics that = (AggregatedAlgorithmMetrics) o;
        return seedCount == that.seedCount
                && Objects.equals(algorithmName, that.algorithmName)
                && Objects.equals(paperVenue, that.paperVenue)
                && Objects.equals(assignmentRate, that.assignmentRate)
                && Objects.equals(completionRate, that.completionRate)
                && Objects.equals(totalTravelDistance, that.totalTravelDistance)
                && Objects.equals(avgTravelDistance, that.avgTravelDistance)
                && Objects.equals(totalCost, that.totalCost)
                && Objects.equals(runtimeMillis, that.runtimeMillis)
                && Objects.equals(workloadStdDev, that.workloadStdDev)
                && Objects.equals(workloadGini, that.workloadGini)
                && Objects.equals(truthMae, that.truthMae);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                algorithmName, paperVenue, seedCount,
                assignmentRate, completionRate, totalTravelDistance, avgTravelDistance,
                totalCost, runtimeMillis, workloadStdDev, workloadGini, truthMae
        );
    }

    @Override
    public String toString() {
        return "AggregatedAlgorithmMetrics{"
                + "algorithmName='" + algorithmName + '\''
                + ", paperVenue='" + paperVenue + '\''
                + ", seedCount=" + seedCount
                + ", assignmentRate=" + assignmentRate
                + ", completionRate=" + completionRate
                + '}';
    }
}
