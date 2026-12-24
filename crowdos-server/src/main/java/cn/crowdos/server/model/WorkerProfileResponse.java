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
 * Cross-campaign persistent worker profile stored in {@code crowdos_worker_profiles} so human
 * workers retain cumulative credibility, reliability, rewards, and review statistics across campaigns.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WorkerProfileResponse {

    private String participantId;
    private String displayName;
    private String nodeType = "HUMAN";
    private List<String> skills = new ArrayList<>();
    private double cumulativeCredibility;
    private double cumulativeReliability;
    private double cumulativeReward;
    private int totalCompletedTasks;
    private int totalApprovedSubmissions;
    private int totalRejectedSubmissions;
    private long firstSeenAt;
    private long lastSeenAt;

    public WorkerProfileResponse() {
    }

    public WorkerProfileResponse(WorkerProfileResponse other) {
        if (other != null) {
            this.participantId = other.participantId;
            this.displayName = other.displayName;
            this.nodeType = other.nodeType;
            this.skills = other.skills == null ? new ArrayList<String>() : new ArrayList<>(other.skills);
            this.cumulativeCredibility = other.cumulativeCredibility;
            this.cumulativeReliability = other.cumulativeReliability;
            this.cumulativeReward = other.cumulativeReward;
            this.totalCompletedTasks = other.totalCompletedTasks;
            this.totalApprovedSubmissions = other.totalApprovedSubmissions;
            this.totalRejectedSubmissions = other.totalRejectedSubmissions;
            this.firstSeenAt = other.firstSeenAt;
            this.lastSeenAt = other.lastSeenAt;
        }
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public String getDisplayName() {
        return displayName;
    }

    public void setDisplayName(String displayName) {
        this.displayName = displayName;
    }

    public String getNodeType() {
        return nodeType;
    }

    public void setNodeType(String nodeType) {
        this.nodeType = nodeType;
    }

    public List<String> getSkills() {
        return skills;
    }

    public void setSkills(List<String> skills) {
        this.skills = skills == null ? new ArrayList<String>() : new ArrayList<>(skills);
    }

    public double getCumulativeCredibility() {
        return cumulativeCredibility;
    }

    public void setCumulativeCredibility(double cumulativeCredibility) {
        this.cumulativeCredibility = cumulativeCredibility;
    }

    public double getCumulativeReliability() {
        return cumulativeReliability;
    }

    public void setCumulativeReliability(double cumulativeReliability) {
        this.cumulativeReliability = cumulativeReliability;
    }

    public double getCumulativeReward() {
        return cumulativeReward;
    }

    public void setCumulativeReward(double cumulativeReward) {
        this.cumulativeReward = cumulativeReward;
    }

    public int getTotalCompletedTasks() {
        return totalCompletedTasks;
    }

    public void setTotalCompletedTasks(int totalCompletedTasks) {
        this.totalCompletedTasks = totalCompletedTasks;
    }

    public int getTotalApprovedSubmissions() {
        return totalApprovedSubmissions;
    }

    public void setTotalApprovedSubmissions(int totalApprovedSubmissions) {
        this.totalApprovedSubmissions = totalApprovedSubmissions;
    }

    public int getTotalRejectedSubmissions() {
        return totalRejectedSubmissions;
    }

    public void setTotalRejectedSubmissions(int totalRejectedSubmissions) {
        this.totalRejectedSubmissions = totalRejectedSubmissions;
    }

    public long getFirstSeenAt() {
        return firstSeenAt;
    }

    public void setFirstSeenAt(long firstSeenAt) {
        this.firstSeenAt = firstSeenAt;
    }

    public long getLastSeenAt() {
        return lastSeenAt;
    }

    public void setLastSeenAt(long lastSeenAt) {
        this.lastSeenAt = lastSeenAt;
    }
}
