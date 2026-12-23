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
package cn.crowdos.aaas.web;

import cn.crowdos.kernel.algorithms.AlgorithmMetadata;

import java.util.ArrayList;
import java.util.List;

/**
 * Response DTO for {@code POST /api/v1/auction/settle}.
 */
public class AuctionSettleResponse {

    private String taskId;
    private String algorithm;
    private AlgorithmMetadata paperMetadata;
    private int winnerCount;
    private double totalPayment;
    private double totalValue;
    private Double budgetLimit;
    private boolean individuallyRational;
    private boolean privacyPerturbed;
    private List<WinnerSettlementDto> winners = new ArrayList<>();

    public AuctionSettleResponse() {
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

    public AlgorithmMetadata getPaperMetadata() {
        return paperMetadata;
    }

    public void setPaperMetadata(AlgorithmMetadata paperMetadata) {
        this.paperMetadata = paperMetadata;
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

    public boolean isIndividuallyRational() {
        return individuallyRational;
    }

    public void setIndividuallyRational(boolean individuallyRational) {
        this.individuallyRational = individuallyRational;
    }

    public boolean isPrivacyPerturbed() {
        return privacyPerturbed;
    }

    public void setPrivacyPerturbed(boolean privacyPerturbed) {
        this.privacyPerturbed = privacyPerturbed;
    }

    public List<WinnerSettlementDto> getWinners() {
        return winners;
    }

    public void setWinners(List<WinnerSettlementDto> winners) {
        this.winners = winners == null
                ? new ArrayList<WinnerSettlementDto>()
                : new ArrayList<>(winners);
    }

    /**
     * Settlement details for a single winning bidder.
     */
    public static class WinnerSettlementDto {
        private String bidderId;
        private double reportedBid;
        private double effectiveBid;
        private double effectiveValue;
        private double payment;
        private double utility;
        private Double perturbedLongitude;
        private Double perturbedLatitude;

        public WinnerSettlementDto() {
        }

        public String getBidderId() {
            return bidderId;
        }

        public void setBidderId(String bidderId) {
            this.bidderId = bidderId;
        }

        public double getReportedBid() {
            return reportedBid;
        }

        public void setReportedBid(double reportedBid) {
            this.reportedBid = reportedBid;
        }

        public double getEffectiveBid() {
            return effectiveBid;
        }

        public void setEffectiveBid(double effectiveBid) {
            this.effectiveBid = effectiveBid;
        }

        public double getEffectiveValue() {
            return effectiveValue;
        }

        public void setEffectiveValue(double effectiveValue) {
            this.effectiveValue = effectiveValue;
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

        public Double getPerturbedLongitude() {
            return perturbedLongitude;
        }

        public void setPerturbedLongitude(Double perturbedLongitude) {
            this.perturbedLongitude = perturbedLongitude;
        }

        public Double getPerturbedLatitude() {
            return perturbedLatitude;
        }

        public void setPerturbedLatitude(Double perturbedLatitude) {
            this.perturbedLatitude = perturbedLatitude;
        }
    }
}
