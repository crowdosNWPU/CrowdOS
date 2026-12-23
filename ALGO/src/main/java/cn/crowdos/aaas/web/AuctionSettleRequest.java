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

import java.util.ArrayList;
import java.util.List;

/**
 * Request DTO for {@code POST /api/v1/auction/settle}.
 */
public class AuctionSettleRequest {

    private String taskId;
    private Double targetLongitude;
    private Double targetLatitude;
    private Double budgetLimit;
    private Integer maxWinners = Integer.valueOf(1);
    private Double reservePrice;
    private Double locationEpsilon;
    private Double bidEpsilon;
    private Double bidSensitivity;
    private Long seed;
    private List<BidderDto> bidders = new ArrayList<>();

    public AuctionSettleRequest() {
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public Double getTargetLongitude() {
        return targetLongitude;
    }

    public void setTargetLongitude(Double targetLongitude) {
        this.targetLongitude = targetLongitude;
    }

    public Double getTargetLatitude() {
        return targetLatitude;
    }

    public void setTargetLatitude(Double targetLatitude) {
        this.targetLatitude = targetLatitude;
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

    public Double getReservePrice() {
        return reservePrice;
    }

    public void setReservePrice(Double reservePrice) {
        this.reservePrice = reservePrice;
    }

    public Double getLocationEpsilon() {
        return locationEpsilon;
    }

    public void setLocationEpsilon(Double locationEpsilon) {
        this.locationEpsilon = locationEpsilon;
    }

    public Double getBidEpsilon() {
        return bidEpsilon;
    }

    public void setBidEpsilon(Double bidEpsilon) {
        this.bidEpsilon = bidEpsilon;
    }

    public Double getBidSensitivity() {
        return bidSensitivity;
    }

    public void setBidSensitivity(Double bidSensitivity) {
        this.bidSensitivity = bidSensitivity;
    }

    public Long getSeed() {
        return seed;
    }

    public void setSeed(Long seed) {
        this.seed = seed;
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
     * JSON representation of a single bidder participating in the reverse auction.
     */
    public static class BidderDto {
        private String id;
        private double bid;
        private Double value;
        private Double reliability;
        private Double longitude;
        private Double latitude;

        public BidderDto() {
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public double getBid() {
            return bid;
        }

        public void setBid(double bid) {
            this.bid = bid;
        }

        public Double getValue() {
            return value;
        }

        public void setValue(Double value) {
            this.value = value;
        }

        public Double getReliability() {
            return reliability;
        }

        public void setReliability(Double reliability) {
            this.reliability = reliability;
        }

        public Double getLongitude() {
            return longitude;
        }

        public void setLongitude(Double longitude) {
            this.longitude = longitude;
        }

        public Double getLatitude() {
            return latitude;
        }

        public void setLatitude(Double latitude) {
            this.latitude = latitude;
        }
    }
}
