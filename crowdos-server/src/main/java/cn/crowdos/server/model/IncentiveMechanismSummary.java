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
package cn.crowdos.server.model;

import cn.crowdos.aaas.algorithms.incentive.IncentiveEvaluator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Game-theoretic economic and truthfulness (IR/IC) summary for a single incentive mechanism.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class IncentiveMechanismSummary {

    private String mechanismName;
    private int winnerCount;
    private double totalPayment;
    private double totalValue;
    private double budgetUtilization;
    private boolean budgetFeasible;
    private double platformUtility;
    private double totalWorkerUtility;
    private double avgWorkerUtility;
    private double irSatisfactionRate;
    private double maxTruthfulnessRegret;
    private double avgTruthfulnessRegret;
    private double truthfulnessPassRate;
    private boolean incentiveCompatible;

    public IncentiveMechanismSummary() {
    }

    public static IncentiveMechanismSummary fromReport(IncentiveEvaluator.IncentiveEvaluationReport report) {
        IncentiveMechanismSummary summary = new IncentiveMechanismSummary();
        if (report == null) {
            return summary;
        }
        summary.setMechanismName(report.getMechanismName());
        summary.setWinnerCount(report.getWinnerCount());
        summary.setTotalPayment(sanitizeRound(report.getTotalPayment()));
        summary.setTotalValue(sanitizeRound(report.getTotalValue()));
        summary.setBudgetUtilization(sanitizeRound(report.getBudgetUtilization()));
        summary.setBudgetFeasible(report.isBudgetFeasible());
        summary.setPlatformUtility(sanitizeRound(report.getPlatformUtility()));
        summary.setTotalWorkerUtility(sanitizeRound(report.getTotalWorkerUtility()));
        summary.setAvgWorkerUtility(sanitizeRound(report.getAvgWorkerUtility()));
        summary.setIrSatisfactionRate(sanitizeRound(report.getIrSatisfactionRate()));
        summary.setMaxTruthfulnessRegret(sanitizeRound6(report.getMaxTruthfulnessRegret()));
        summary.setAvgTruthfulnessRegret(sanitizeRound6(report.getAvgTruthfulnessRegret()));
        summary.setTruthfulnessPassRate(sanitizeRound(report.getTruthfulnessPassRate()));
        summary.setIncentiveCompatible(report.isIncentiveCompatible());
        return summary;
    }

    private static double sanitizeRound(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        double rounded = Math.round(value * 10000.0) / 10000.0;
        return rounded == 0.0 ? 0.0 : rounded;
    }

    private static double sanitizeRound6(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        double rounded = Math.round(value * 1_000_000.0) / 1_000_000.0;
        return rounded == 0.0 ? 0.0 : rounded;
    }

    public String getMechanismName() {
        return mechanismName;
    }

    public void setMechanismName(String mechanismName) {
        this.mechanismName = mechanismName;
    }

    public int getWinnerCount() {
        return winnerCount;
    }

    public void setWinnerCount(int winnerCount) {
        this.winnerCount = winnerCount;
    }

    public double getTotalPayment() {
        return totalPayment;
    }

    public void setTotalPayment(double totalPayment) {
        this.totalPayment = Double.isFinite(totalPayment) ? totalPayment : 0.0;
    }

    public double getTotalValue() {
        return totalValue;
    }

    public void setTotalValue(double totalValue) {
        this.totalValue = Double.isFinite(totalValue) ? totalValue : 0.0;
    }

    public double getBudgetUtilization() {
        return budgetUtilization;
    }

    public void setBudgetUtilization(double budgetUtilization) {
        this.budgetUtilization = Double.isFinite(budgetUtilization) ? budgetUtilization : 0.0;
    }

    public boolean isBudgetFeasible() {
        return budgetFeasible;
    }

    public void setBudgetFeasible(boolean budgetFeasible) {
        this.budgetFeasible = budgetFeasible;
    }

    public double getPlatformUtility() {
        return platformUtility;
    }

    public void setPlatformUtility(double platformUtility) {
        this.platformUtility = Double.isFinite(platformUtility) ? platformUtility : 0.0;
    }

    public double getTotalWorkerUtility() {
        return totalWorkerUtility;
    }

    public void setTotalWorkerUtility(double totalWorkerUtility) {
        this.totalWorkerUtility = Double.isFinite(totalWorkerUtility) ? totalWorkerUtility : 0.0;
    }

    public double getAvgWorkerUtility() {
        return avgWorkerUtility;
    }

    public void setAvgWorkerUtility(double avgWorkerUtility) {
        this.avgWorkerUtility = Double.isFinite(avgWorkerUtility) ? avgWorkerUtility : 0.0;
    }

    public double getIrSatisfactionRate() {
        return irSatisfactionRate;
    }

    public void setIrSatisfactionRate(double irSatisfactionRate) {
        this.irSatisfactionRate = Double.isFinite(irSatisfactionRate) ? irSatisfactionRate : 0.0;
    }

    public double getMaxTruthfulnessRegret() {
        return maxTruthfulnessRegret;
    }

    public void setMaxTruthfulnessRegret(double maxTruthfulnessRegret) {
        this.maxTruthfulnessRegret = Double.isFinite(maxTruthfulnessRegret) ? maxTruthfulnessRegret : 0.0;
    }

    public double getAvgTruthfulnessRegret() {
        return avgTruthfulnessRegret;
    }

    public void setAvgTruthfulnessRegret(double avgTruthfulnessRegret) {
        this.avgTruthfulnessRegret = Double.isFinite(avgTruthfulnessRegret) ? avgTruthfulnessRegret : 0.0;
    }

    public double getTruthfulnessPassRate() {
        return truthfulnessPassRate;
    }

    public void setTruthfulnessPassRate(double truthfulnessPassRate) {
        this.truthfulnessPassRate = Double.isFinite(truthfulnessPassRate) ? truthfulnessPassRate : 0.0;
    }

    public boolean isIncentiveCompatible() {
        return incentiveCompatible;
    }

    public void setIncentiveCompatible(boolean incentiveCompatible) {
        this.incentiveCompatible = incentiveCompatible;
    }
}
