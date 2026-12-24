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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Permanent record of a research experiment run (benchmark, parameter sweep, privacy tradeoff,
 * incentive audit, or paper analysis) stored in {@code crowdos_experiment_runs}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ExperimentRunRecord {

    private String runId;
    private String campaignId;
    private String kind;
    private String title;
    private String summaryJson;
    private Map<String, Object> summary = new LinkedHashMap<>();
    private long createdAt;

    public ExperimentRunRecord() {
    }

    public ExperimentRunRecord(ExperimentRunRecord other) {
        if (other != null) {
            this.runId = other.runId;
            this.campaignId = other.campaignId;
            this.kind = other.kind;
            this.title = other.title;
            this.summaryJson = other.summaryJson;
            this.summary = other.summary == null
                    ? new LinkedHashMap<String, Object>()
                    : new LinkedHashMap<>(other.summary);
            this.createdAt = other.createdAt;
        }
    }

    public String getRunId() {
        return runId;
    }

    public void setRunId(String runId) {
        this.runId = runId;
    }

    public String getCampaignId() {
        return campaignId;
    }

    public void setCampaignId(String campaignId) {
        this.campaignId = campaignId;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getSummaryJson() {
        return summaryJson;
    }

    public void setSummaryJson(String summaryJson) {
        this.summaryJson = summaryJson;
    }

    public Map<String, Object> getSummary() {
        return summary;
    }

    public void setSummary(Map<String, Object> summary) {
        this.summary = summary == null
                ? new LinkedHashMap<String, Object>()
                : new LinkedHashMap<>(summary);
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }
}
