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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Response DTO comparing incentive mechanisms (Stackelberg, PrivacyTruthfulAuction, FirstPriceBaseline)
 * across utility, budget feasibility, IR satisfaction, and DSIC truthfulness regret.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class IncentiveEvaluateResponse {

    private double budgetLimit;
    private int bidderCount;
    private String source;
    private List<IncentiveMechanismSummary> mechanisms = new ArrayList<>();
    private String svg;

    public IncentiveEvaluateResponse() {
    }

    public double getBudgetLimit() {
        return budgetLimit;
    }

    public void setBudgetLimit(double budgetLimit) {
        this.budgetLimit = budgetLimit;
    }

    public int getBidderCount() {
        return bidderCount;
    }

    public void setBidderCount(int bidderCount) {
        this.bidderCount = bidderCount;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    public List<IncentiveMechanismSummary> getMechanisms() {
        return mechanisms;
    }

    public void setMechanisms(List<IncentiveMechanismSummary> mechanisms) {
        this.mechanisms = mechanisms == null
                ? new ArrayList<IncentiveMechanismSummary>()
                : new ArrayList<>(mechanisms);
    }

    public String getSvg() {
        return svg;
    }

    public void setSvg(String svg) {
        this.svg = svg;
    }
}
