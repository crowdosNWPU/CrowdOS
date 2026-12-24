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
 * Summary metadata for an active or archived field collection campaign stored in
 * {@code crowdos_campaigns}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class CampaignSummary {

    private String campaignId;
    private String name;
    private String description;
    private String status = "ACTIVE";
    private long createdAt;
    private Long archivedAt;
    private int taskCount;
    private int completedTaskCount;
    private int submissionCount;
    private double totalRewardPaid;
    private String workspaceId = V16Models.DEFAULT_WORKSPACE_ID;

    public CampaignSummary() {
    }

    public CampaignSummary(CampaignSummary other) {
        if (other != null) {
            this.campaignId = other.campaignId;
            this.name = other.name;
            this.description = other.description;
            this.status = other.status;
            this.createdAt = other.createdAt;
            this.archivedAt = other.archivedAt;
            this.taskCount = other.taskCount;
            this.completedTaskCount = other.completedTaskCount;
            this.submissionCount = other.submissionCount;
            this.totalRewardPaid = other.totalRewardPaid;
            this.workspaceId = (other.workspaceId == null || other.workspaceId.trim().isEmpty())
                    ? V16Models.DEFAULT_WORKSPACE_ID
                    : other.workspaceId.trim();
        }
    }

    public String getCampaignId() {
        return campaignId;
    }

    public void setCampaignId(String campaignId) {
        this.campaignId = campaignId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public Long getArchivedAt() {
        return archivedAt;
    }

    public void setArchivedAt(Long archivedAt) {
        this.archivedAt = archivedAt;
    }

    public int getTaskCount() {
        return taskCount;
    }

    public void setTaskCount(int taskCount) {
        this.taskCount = taskCount;
    }

    public int getCompletedTaskCount() {
        return completedTaskCount;
    }

    public void setCompletedTaskCount(int completedTaskCount) {
        this.completedTaskCount = completedTaskCount;
    }

    public int getSubmissionCount() {
        return submissionCount;
    }

    public void setSubmissionCount(int submissionCount) {
        this.submissionCount = submissionCount;
    }

    public double getTotalRewardPaid() {
        return totalRewardPaid;
    }

    public void setTotalRewardPaid(double totalRewardPaid) {
        this.totalRewardPaid = totalRewardPaid;
    }

    public String getWorkspaceId() {
        return workspaceId;
    }

    public void setWorkspaceId(String workspaceId) {
        this.workspaceId = (workspaceId == null || workspaceId.trim().isEmpty())
                ? V16Models.DEFAULT_WORKSPACE_ID
                : workspaceId.trim();
    }
}
