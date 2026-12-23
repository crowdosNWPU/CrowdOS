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

/**
 * Single privacy budget ({@code epsilon}) operating point on the Geo-DP privacy-utility tradeoff curve.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PrivacyTradeoffPoint {

    private double epsilon;
    private double theoreticalMeanPerturbation;
    private double meanPerturbationDistance;
    private double completionRate;
    private double totalTravelDistance;
    private double travelOverheadRatio;

    public PrivacyTradeoffPoint() {
    }

    public PrivacyTradeoffPoint(
            double epsilon,
            double theoreticalMeanPerturbation,
            double meanPerturbationDistance,
            double completionRate,
            double totalTravelDistance,
            double travelOverheadRatio) {
        this.epsilon = epsilon;
        this.theoreticalMeanPerturbation = theoreticalMeanPerturbation;
        this.meanPerturbationDistance = meanPerturbationDistance;
        this.completionRate = completionRate;
        this.totalTravelDistance = totalTravelDistance;
        this.travelOverheadRatio = travelOverheadRatio;
    }

    public double getEpsilon() {
        return epsilon;
    }

    public void setEpsilon(double epsilon) {
        this.epsilon = epsilon;
    }

    public double getTheoreticalMeanPerturbation() {
        return theoreticalMeanPerturbation;
    }

    public void setTheoreticalMeanPerturbation(double theoreticalMeanPerturbation) {
        this.theoreticalMeanPerturbation = theoreticalMeanPerturbation;
    }

    public double getMeanPerturbationDistance() {
        return meanPerturbationDistance;
    }

    public void setMeanPerturbationDistance(double meanPerturbationDistance) {
        this.meanPerturbationDistance = meanPerturbationDistance;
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

    public double getTravelOverheadRatio() {
        return travelOverheadRatio;
    }

    public void setTravelOverheadRatio(double travelOverheadRatio) {
        this.travelOverheadRatio = travelOverheadRatio;
    }
}
