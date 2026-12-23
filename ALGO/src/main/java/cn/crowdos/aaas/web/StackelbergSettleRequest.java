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
 * Request DTO for {@code POST /api/v1/auction/stackelberg}.
 */
public class StackelbergSettleRequest {

    private String taskId;
    private String mode;
    private Double budgetLimit;
    private Integer maxWinners;
    private Double reserveUnitPrice;
    private Double platformUnitValuation;
    private Double pacingMultiplier;
    private Boolean includeAudit = Boolean.TRUE;
    private List<BidderDto> bidders = new ArrayList<>();

    public StackelbergSettleRequest() {
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public Double getBudgetLimit() {
        return budgetLimit;
    }

    public void setBudgetLimit(Double budgetLimit) {
        this.budgetLimit = budgetLimit;
    }

    public Integer getMaxWinners() {
        return maxWinners;
    }

    public void setMaxWinners(Integer maxWinners) {
        this.maxWinners = maxWinners;
    }

    public Double getReserveUnitPrice() {
        return reserveUnitPrice;
    }

    public void setReserveUnitPrice(Double reserveUnitPrice) {
        this.reserveUnitPrice = reserveUnitPrice;
    }

    public Double getPlatformUnitValuation() {
        return platformUnitValuation;
    }

    public void setPlatformUnitValuation(Double platformUnitValuation) {
        this.platformUnitValuation = platformUnitValuation;
    }

    public Double getPacingMultiplier() {
        return pacingMultiplier;
    }

    public void setPacingMultiplier(Double pacingMultiplier) {
        this.pacingMultiplier = pacingMultiplier;
    }

    public Boolean getIncludeAudit() {
        return includeAudit;
    }

    public void setIncludeAudit(Boolean includeAudit) {
        this.includeAudit = includeAudit;
    }

    public List<BidderDto> getBidders() {
        return bidders;
    }

    public void setBidders(List<BidderDto> bidders) {
        this.bidders = bidders == null
                ? new ArrayList<BidderDto>()
                : new ArrayList<>(bidders);
    }

    /**
     * JSON representation of a participating bidder in a Stackelberg settlement request.
     */
    public static class BidderDto {
        private String id;
        private Double trueCost;
        private Double reportedBid;
        private Double qualityValue;
        private Double reliability;

        public BidderDto() {
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public Double getTrueCost() {
            return trueCost;
        }

        public void setTrueCost(Double trueCost) {
            this.trueCost = trueCost;
        }

        public Double getReportedBid() {
            return reportedBid;
        }

        public void setReportedBid(Double reportedBid) {
            this.reportedBid = reportedBid;
        }

        public Double getQualityValue() {
            return qualityValue;
        }

        public void setQualityValue(Double qualityValue) {
            this.qualityValue = qualityValue;
        }

        public Double getReliability() {
            return reliability;
        }

        public void setReliability(Double reliability) {
            this.reliability = reliability;
        }
    }
}
