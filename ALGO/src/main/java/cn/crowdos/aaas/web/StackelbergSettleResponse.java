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
package cn.crowdos.aaas.web;

import java.util.ArrayList;
import java.util.List;

/**
 * Response DTO for {@code POST /api/v1/auction/stackelberg}, combining economic settlement
 * details with an optional automated IR/IC game-theoretic audit summary.
 */
public class StackelbergSettleResponse {

    private String taskId;
    private String algorithm;
    private String mode;
    private int winnerCount;
    private double totalPayment;
    private double totalValue;
    private Double budgetLimit;
    private double budgetUtilization;
    private boolean budgetFeasible;
    private double platformUtility;
    private double totalWorkerUtility;
    private double avgWorkerUtility;
    private double irSatisfactionRate;
    private double postedUnitPrice;
    private List<WinnerDto> winners = new ArrayList<>();
    private AuditSummaryDto audit;

    public StackelbergSettleResponse() {
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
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
        this.totalPayment = totalPayment;
    }

    public double getTotalValue() {
        return totalValue;
    }

    public void setTotalValue(double totalValue) {
        this.totalValue = totalValue;
    }

    public Double getBudgetLimit() {
        return budgetLimit;
    }

    public void setBudgetLimit(Double budgetLimit) {
        this.budgetLimit = budgetLimit;
    }

    public double getBudgetUtilization() {
        return budgetUtilization;
    }

    public void setBudgetUtilization(double budgetUtilization) {
        this.budgetUtilization = budgetUtilization;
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
        this.platformUtility = platformUtility;
    }

    public double getTotalWorkerUtility() {
        return totalWorkerUtility;
    }

    public void setTotalWorkerUtility(double totalWorkerUtility) {
        this.totalWorkerUtility = totalWorkerUtility;
    }

    public double getAvgWorkerUtility() {
        return avgWorkerUtility;
    }

    public void setAvgWorkerUtility(double avgWorkerUtility) {
        this.avgWorkerUtility = avgWorkerUtility;
    }

    public double getIrSatisfactionRate() {
        return irSatisfactionRate;
    }

    public void setIrSatisfactionRate(double irSatisfactionRate) {
        this.irSatisfactionRate = irSatisfactionRate;
    }

    public double getPostedUnitPrice() {
        return postedUnitPrice;
    }

    public void setPostedUnitPrice(double postedUnitPrice) {
        this.postedUnitPrice = postedUnitPrice;
    }

    public List<WinnerDto> getWinners() {
        return winners;
    }

    public void setWinners(List<WinnerDto> winners) {
        this.winners = winners == null
                ? new ArrayList<WinnerDto>()
                : new ArrayList<>(winners);
    }

    public AuditSummaryDto getAudit() {
        return audit;
    }

    public void setAudit(AuditSummaryDto audit) {
        this.audit = audit;
    }

    /**
     * Settlement details for a winning bidder.
     */
    public static class WinnerDto {
        private String bidderId;
        private double trueCost;
        private double reportedBid;
        private double qualityValue;
        private double payment;
        private double utility;
        private double postedUnitPrice;

        public WinnerDto() {
        }

        public String getBidderId() {
            return bidderId;
        }

        public void setBidderId(String bidderId) {
            this.bidderId = bidderId;
        }

        public double getTrueCost() {
            return trueCost;
        }

        public void setTrueCost(double trueCost) {
            this.trueCost = trueCost;
        }

        public double getReportedBid() {
            return reportedBid;
        }

        public void setReportedBid(double reportedBid) {
            this.reportedBid = reportedBid;
        }

        public double getQualityValue() {
            return qualityValue;
        }

        public void setQualityValue(double qualityValue) {
            this.qualityValue = qualityValue;
        }

        public double getPayment() {
            return payment;
        }

        public void setPayment(double payment) {
            this.payment = payment;
        }

        public double getUtility() {
            return utility;
        }

        public void setUtility(double utility) {
            this.utility = utility;
        }

        public double getPostedUnitPrice() {
            return postedUnitPrice;
        }

        public void setPostedUnitPrice(double postedUnitPrice) {
            this.postedUnitPrice = postedUnitPrice;
        }
    }

    /**
     * Automated IR and DSIC truthfulness audit summary.
     */
    public static class AuditSummaryDto {
        private String mechanismName;
        private int bidderCount;
        private int winnerCount;
        private double irSatisfactionRate;
        private double maxTruthfulnessRegret;
        private double avgTruthfulnessRegret;
        private double truthfulnessPassRate;
        private boolean incentiveCompatible;
        private boolean budgetFeasible;
        private double platformUtility;
        private double avgWorkerUtility;
        private List<BidderAuditDto> perBidderAudits = new ArrayList<>();

        public AuditSummaryDto() {
        }

        public String getMechanismName() {
            return mechanismName;
        }

        public void setMechanismName(String mechanismName) {
            this.mechanismName = mechanismName;
        }

        public int getBidderCount() {
            return bidderCount;
        }

        public void setBidderCount(int bidderCount) {
            this.bidderCount = bidderCount;
        }

        public int getWinnerCount() {
            return winnerCount;
        }

        public void setWinnerCount(int winnerCount) {
            this.winnerCount = winnerCount;
        }

        public double getIrSatisfactionRate() {
            return irSatisfactionRate;
        }

        public void setIrSatisfactionRate(double irSatisfactionRate) {
            this.irSatisfactionRate = irSatisfactionRate;
        }

        public double getMaxTruthfulnessRegret() {
            return maxTruthfulnessRegret;
        }

        public void setMaxTruthfulnessRegret(double maxTruthfulnessRegret) {
            this.maxTruthfulnessRegret = maxTruthfulnessRegret;
        }

        public double getAvgTruthfulnessRegret() {
            return avgTruthfulnessRegret;
        }

        public void setAvgTruthfulnessRegret(double avgTruthfulnessRegret) {
            this.avgTruthfulnessRegret = avgTruthfulnessRegret;
        }

        public double getTruthfulnessPassRate() {
            return truthfulnessPassRate;
        }

        public void setTruthfulnessPassRate(double truthfulnessPassRate) {
            this.truthfulnessPassRate = truthfulnessPassRate;
        }

        public boolean isIncentiveCompatible() {
            return incentiveCompatible;
        }

        public void setIncentiveCompatible(boolean incentiveCompatible) {
            this.incentiveCompatible = incentiveCompatible;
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
            this.platformUtility = platformUtility;
        }

        public double getAvgWorkerUtility() {
            return avgWorkerUtility;
        }

        public void setAvgWorkerUtility(double avgWorkerUtility) {
            this.avgWorkerUtility = avgWorkerUtility;
        }

        public List<BidderAuditDto> getPerBidderAudits() {
            return perBidderAudits;
        }

        public void setPerBidderAudits(List<BidderAuditDto> perBidderAudits) {
            this.perBidderAudits = perBidderAudits == null
                    ? new ArrayList<BidderAuditDto>()
                    : new ArrayList<>(perBidderAudits);
        }
    }

    /**
     * Per-bidder unilateral deviation audit record.
     */
    public static class BidderAuditDto {
        private String bidderId;
        private double trueCost;
        private double qualityValue;
        private boolean wonWhenTruthful;
        private double truthfulPayment;
        private double truthfulUtility;
        private boolean irSatisfied;
        private double bestDeviationMultiplier;
        private double bestDeviationUtility;
        private double maxRegret;
        private boolean truthful;

        public BidderAuditDto() {
        }

        public String getBidderId() {
            return bidderId;
        }

        public void setBidderId(String bidderId) {
            this.bidderId = bidderId;
        }

        public double getTrueCost() {
            return trueCost;
        }

        public void setTrueCost(double trueCost) {
            this.trueCost = trueCost;
        }

        public double getQualityValue() {
            return qualityValue;
        }

        public void setQualityValue(double qualityValue) {
            this.qualityValue = qualityValue;
        }

        public boolean isWonWhenTruthful() {
            return wonWhenTruthful;
        }

        public void setWonWhenTruthful(boolean wonWhenTruthful) {
            this.wonWhenTruthful = wonWhenTruthful;
        }

        public double getTruthfulPayment() {
            return truthfulPayment;
        }

        public void setTruthfulPayment(double truthfulPayment) {
            this.truthfulPayment = truthfulPayment;
        }

        public double getTruthfulUtility() {
            return truthfulUtility;
        }

        public void setTruthfulUtility(double truthfulUtility) {
            this.truthfulUtility = truthfulUtility;
        }

        public boolean isIrSatisfied() {
            return irSatisfied;
        }

        public void setIrSatisfied(boolean irSatisfied) {
            this.irSatisfied = irSatisfied;
        }

        public double getBestDeviationMultiplier() {
            return bestDeviationMultiplier;
        }

        public void setBestDeviationMultiplier(double bestDeviationMultiplier) {
            this.bestDeviationMultiplier = bestDeviationMultiplier;
        }

        public double getBestDeviationUtility() {
            return bestDeviationUtility;
        }

        public void setBestDeviationUtility(double bestDeviationUtility) {
            this.bestDeviationUtility = bestDeviationUtility;
        }

        public double getMaxRegret() {
            return maxRegret;
        }

        public void setMaxRegret(double maxRegret) {
            this.maxRegret = maxRegret;
        }

        public boolean isTruthful() {
            return truthful;
        }

        public void setTruthful(boolean truthful) {
            this.truthful = truthful;
        }
    }
}
