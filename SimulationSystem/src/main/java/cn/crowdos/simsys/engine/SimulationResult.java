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
 * Quantitative evaluation metrics collected from a single algorithm simulation run,
 * including optional Milestone 5 Geo-DP perturbation, heterogeneous energy, and
 * game-theoretic incentive audit metrics.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SimulationResult {

    private String algorithmName;
    private String paperVenue;
    private int totalTasks;
    private int assignedTasks;
    private int completedTasks;
    private double assignmentRate;
    private double completionRate;
    private double totalTravelDistance;
    private double avgTravelDistance;
    private double totalCost;
    private double runtimeMillis;
    private double workloadStdDev;
    private double workloadGini;
    private Double truthMae;
    private Double meanPerturbationDistance;
    private Double totalEnergyConsumed;
    private Integer energyDepletionCount;
    private Double avgWorkerUtility;
    private Double platformUtility;
    private Double budgetUtilization;
    private Double irSatisfactionRate;
    private Double maxTruthfulnessRegret;

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public SimulationResult() {
    }

    public SimulationResult(
            String algorithmName,
            String paperVenue,
            int totalTasks,
            int assignedTasks,
            int completedTasks,
            double assignmentRate,
            double completionRate,
            double totalTravelDistance,
            double avgTravelDistance,
            double totalCost,
            double runtimeMillis,
            double workloadStdDev,
            double workloadGini,
            Double truthMae) {
        this(
                algorithmName, paperVenue, totalTasks, assignedTasks, completedTasks,
                assignmentRate, completionRate, totalTravelDistance, avgTravelDistance,
                totalCost, runtimeMillis, workloadStdDev, workloadGini, truthMae,
                null, null, null, null, null, null, null, null
        );
    }

    public SimulationResult(
            String algorithmName,
            String paperVenue,
            int totalTasks,
            int assignedTasks,
            int completedTasks,
            double assignmentRate,
            double completionRate,
            double totalTravelDistance,
            double avgTravelDistance,
            double totalCost,
            double runtimeMillis,
            double workloadStdDev,
            double workloadGini,
            Double truthMae,
            Double meanPerturbationDistance,
            Double totalEnergyConsumed,
            Integer energyDepletionCount,
            Double avgWorkerUtility,
            Double platformUtility,
            Double budgetUtilization,
            Double irSatisfactionRate,
            Double maxTruthfulnessRegret) {
        this.algorithmName = algorithmName;
        this.paperVenue = paperVenue;
        this.totalTasks = totalTasks;
        this.assignedTasks = assignedTasks;
        this.completedTasks = completedTasks;
        this.assignmentRate = assignmentRate;
        this.completionRate = completionRate;
        this.totalTravelDistance = totalTravelDistance;
        this.avgTravelDistance = avgTravelDistance;
        this.totalCost = totalCost;
        this.runtimeMillis = runtimeMillis;
        this.workloadStdDev = workloadStdDev;
        this.workloadGini = workloadGini;
        this.truthMae = truthMae;
        this.meanPerturbationDistance = meanPerturbationDistance;
        this.totalEnergyConsumed = totalEnergyConsumed;
        this.energyDepletionCount = energyDepletionCount;
        this.avgWorkerUtility = avgWorkerUtility;
        this.platformUtility = platformUtility;
        this.budgetUtilization = budgetUtilization;
        this.irSatisfactionRate = irSatisfactionRate;
        this.maxTruthfulnessRegret = maxTruthfulnessRegret;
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

    public int getTotalTasks() {
        return totalTasks;
    }

    public void setTotalTasks(int totalTasks) {
        this.totalTasks = totalTasks;
    }

    public int getAssignedTasks() {
        return assignedTasks;
    }

    public void setAssignedTasks(int assignedTasks) {
        this.assignedTasks = assignedTasks;
    }

    public int getCompletedTasks() {
        return completedTasks;
    }

    public void setCompletedTasks(int completedTasks) {
        this.completedTasks = completedTasks;
    }

    public double getAssignmentRate() {
        return assignmentRate;
    }

    public void setAssignmentRate(double assignmentRate) {
        this.assignmentRate = assignmentRate;
    }

    public double getCompletionRate() {
        return completionRate;
    }

    public void setCompletionRate(double completionRate) {
        this.completionRate = completionRate;
    }

    public double getTotalTravelDistance() {
        return totalTravelDistance;
    }

    public void setTotalTravelDistance(double totalTravelDistance) {
        this.totalTravelDistance = totalTravelDistance;
    }

    public double getAvgTravelDistance() {
        return avgTravelDistance;
    }

    public void setAvgTravelDistance(double avgTravelDistance) {
        this.avgTravelDistance = avgTravelDistance;
    }

    public double getTotalCost() {
        return totalCost;
    }

    public void setTotalCost(double totalCost) {
        this.totalCost = totalCost;
    }

    public double getRuntimeMillis() {
        return runtimeMillis;
    }

    public void setRuntimeMillis(double runtimeMillis) {
        this.runtimeMillis = runtimeMillis;
    }

    public double getWorkloadStdDev() {
        return workloadStdDev;
    }

    public void setWorkloadStdDev(double workloadStdDev) {
        this.workloadStdDev = workloadStdDev;
    }

    public double getWorkloadGini() {
        return workloadGini;
    }

    public void setWorkloadGini(double workloadGini) {
        this.workloadGini = workloadGini;
    }

    public Double getTruthMae() {
        return truthMae;
    }

    public void setTruthMae(Double truthMae) {
        this.truthMae = truthMae;
    }

    public Double getMeanPerturbationDistance() {
        return meanPerturbationDistance;
    }

    public void setMeanPerturbationDistance(Double meanPerturbationDistance) {
        this.meanPerturbationDistance = meanPerturbationDistance;
    }

    public Double getTotalEnergyConsumed() {
        return totalEnergyConsumed;
    }

    public void setTotalEnergyConsumed(Double totalEnergyConsumed) {
        this.totalEnergyConsumed = totalEnergyConsumed;
    }

    public Integer getEnergyDepletionCount() {
        return energyDepletionCount;
    }

    public void setEnergyDepletionCount(Integer energyDepletionCount) {
        this.energyDepletionCount = energyDepletionCount;
    }

    public Double getAvgWorkerUtility() {
        return avgWorkerUtility;
    }

    public void setAvgWorkerUtility(Double avgWorkerUtility) {
        this.avgWorkerUtility = avgWorkerUtility;
    }

    public Double getPlatformUtility() {
        return platformUtility;
    }

    public void setPlatformUtility(Double platformUtility) {
        this.platformUtility = platformUtility;
    }

    public Double getBudgetUtilization() {
        return budgetUtilization;
    }

    public void setBudgetUtilization(Double budgetUtilization) {
        this.budgetUtilization = budgetUtilization;
    }

    public Double getIrSatisfactionRate() {
        return irSatisfactionRate;
    }

    public void setIrSatisfactionRate(Double irSatisfactionRate) {
        this.irSatisfactionRate = irSatisfactionRate;
    }

    public Double getMaxTruthfulnessRegret() {
        return maxTruthfulnessRegret;
    }

    public void setMaxTruthfulnessRegret(Double maxTruthfulnessRegret) {
        this.maxTruthfulnessRegret = maxTruthfulnessRegret;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SimulationResult)) return false;
        SimulationResult that = (SimulationResult) o;
        return totalTasks == that.totalTasks
                && assignedTasks == that.assignedTasks
                && completedTasks == that.completedTasks
                && Double.compare(that.assignmentRate, assignmentRate) == 0
                && Double.compare(that.completionRate, completionRate) == 0
                && Double.compare(that.totalTravelDistance, totalTravelDistance) == 0
                && Double.compare(that.avgTravelDistance, avgTravelDistance) == 0
                && Double.compare(that.totalCost, totalCost) == 0
                && Double.compare(that.runtimeMillis, runtimeMillis) == 0
                && Double.compare(that.workloadStdDev, workloadStdDev) == 0
                && Double.compare(that.workloadGini, workloadGini) == 0
                && Objects.equals(algorithmName, that.algorithmName)
                && Objects.equals(paperVenue, that.paperVenue)
                && Objects.equals(truthMae, that.truthMae)
                && Objects.equals(meanPerturbationDistance, that.meanPerturbationDistance)
                && Objects.equals(totalEnergyConsumed, that.totalEnergyConsumed)
                && Objects.equals(energyDepletionCount, that.energyDepletionCount)
                && Objects.equals(avgWorkerUtility, that.avgWorkerUtility)
                && Objects.equals(platformUtility, that.platformUtility)
                && Objects.equals(budgetUtilization, that.budgetUtilization)
                && Objects.equals(irSatisfactionRate, that.irSatisfactionRate)
                && Objects.equals(maxTruthfulnessRegret, that.maxTruthfulnessRegret);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                algorithmName, paperVenue, totalTasks, assignedTasks, completedTasks,
                assignmentRate, completionRate, totalTravelDistance, avgTravelDistance,
                totalCost, runtimeMillis, workloadStdDev, workloadGini, truthMae,
                meanPerturbationDistance, totalEnergyConsumed, energyDepletionCount,
                avgWorkerUtility, platformUtility, budgetUtilization,
                irSatisfactionRate, maxTruthfulnessRegret
        );
    }

    @Override
    public String toString() {
        return "SimulationResult{"
                + "algorithmName='" + algorithmName + '\''
                + ", paperVenue='" + paperVenue + '\''
                + ", totalTasks=" + totalTasks
                + ", assignedTasks=" + assignedTasks
                + ", completedTasks=" + completedTasks
                + ", assignmentRate=" + assignmentRate
                + ", completionRate=" + completionRate
                + ", totalTravelDistance=" + totalTravelDistance
                + ", avgTravelDistance=" + avgTravelDistance
                + ", totalCost=" + totalCost
                + ", runtimeMillis=" + runtimeMillis
                + ", workloadStdDev=" + workloadStdDev
                + ", workloadGini=" + workloadGini
                + ", truthMae=" + truthMae
                + ", meanPerturbationDistance=" + meanPerturbationDistance
                + ", totalEnergyConsumed=" + totalEnergyConsumed
                + ", energyDepletionCount=" + energyDepletionCount
                + ", avgWorkerUtility=" + avgWorkerUtility
                + ", platformUtility=" + platformUtility
                + ", budgetUtilization=" + budgetUtilization
                + ", irSatisfactionRate=" + irSatisfactionRate
                + ", maxTruthfulnessRegret=" + maxTruthfulnessRegret
                + '}';
    }
}
