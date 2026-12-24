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
package cn.crowdos.server.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dispatch summary returned by {@code POST /api/v1/tasks/dispatch}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DispatchResponse {

    private String algorithm;
    private int dispatchedTaskCount;
    private int totalAssignedWorkers;
    private double totalTravelDistance;
    private double totalEstimatedCost;
    private List<AssignmentEdge> edges = new ArrayList<>();
    private Map<String, Double> auctionPayments = new LinkedHashMap<>();
    private Double meanPerturbationDistance;
    private Double travelOverheadRatio;
    private IncentiveMechanismSummary incentiveSummary;
    private List<UnassignedDiagnostic> unassignedDiagnostics = new ArrayList<>();

    public DispatchResponse() {
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public int getDispatchedTaskCount() {
        return dispatchedTaskCount;
    }

    public void setDispatchedTaskCount(int dispatchedTaskCount) {
        this.dispatchedTaskCount = dispatchedTaskCount;
    }

    public int getTotalAssignedWorkers() {
        return totalAssignedWorkers;
    }

    public void setTotalAssignedWorkers(int totalAssignedWorkers) {
        this.totalAssignedWorkers = totalAssignedWorkers;
    }

    public double getTotalTravelDistance() {
        return totalTravelDistance;
    }

    public void setTotalTravelDistance(double totalTravelDistance) {
        this.totalTravelDistance = totalTravelDistance;
    }

    public double getTotalEstimatedCost() {
        return totalEstimatedCost;
    }

    public void setTotalEstimatedCost(double totalEstimatedCost) {
        this.totalEstimatedCost = totalEstimatedCost;
    }

    public List<AssignmentEdge> getEdges() {
        return edges;
    }

    public void setEdges(List<AssignmentEdge> edges) {
        this.edges = edges == null
                ? new ArrayList<AssignmentEdge>()
                : new ArrayList<>(edges);
    }

    public Map<String, Double> getAuctionPayments() {
        return auctionPayments;
    }

    public void setAuctionPayments(Map<String, Double> auctionPayments) {
        this.auctionPayments = auctionPayments == null
                ? new LinkedHashMap<String, Double>()
                : new LinkedHashMap<>(auctionPayments);
    }

    public Double getMeanPerturbationDistance() {
        return meanPerturbationDistance;
    }

    public void setMeanPerturbationDistance(Double meanPerturbationDistance) {
        this.meanPerturbationDistance = meanPerturbationDistance;
    }

    public Double getTravelOverheadRatio() {
        return travelOverheadRatio;
    }

    public void setTravelOverheadRatio(Double travelOverheadRatio) {
        this.travelOverheadRatio = travelOverheadRatio;
    }

    public IncentiveMechanismSummary getIncentiveSummary() {
        return incentiveSummary;
    }

    public void setIncentiveSummary(IncentiveMechanismSummary incentiveSummary) {
        this.incentiveSummary = incentiveSummary;
    }

    public List<UnassignedDiagnostic> getUnassignedDiagnostics() {
        return unassignedDiagnostics;
    }

    public void setUnassignedDiagnostics(List<UnassignedDiagnostic> unassignedDiagnostics) {
        this.unassignedDiagnostics = unassignedDiagnostics == null
                ? new ArrayList<UnassignedDiagnostic>()
                : new ArrayList<>(unassignedDiagnostics);
    }
}
