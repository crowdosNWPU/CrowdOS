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

import cn.crowdos.dataservice.quality.QualityReport;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Response DTO returned after evaluating task submissions via TRO and settling rewards.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class EvaluateTaskResponse {

    private String taskId;
    private String method;
    private QualityReport qualityReport;
    private Map<String, Double> rewardAllocations = new LinkedHashMap<>();
    private boolean leaderboardUpdated;
    private boolean previewOnly;

    public EvaluateTaskResponse() {
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getMethod() {
        return method;
    }

    public void setMethod(String method) {
        this.method = method;
    }

    public QualityReport getQualityReport() {
        return qualityReport;
    }

    public void setQualityReport(QualityReport qualityReport) {
        this.qualityReport = qualityReport;
    }

    public Map<String, Double> getRewardAllocations() {
        return rewardAllocations;
    }

    public void setRewardAllocations(Map<String, Double> rewardAllocations) {
        this.rewardAllocations = rewardAllocations == null
                ? new LinkedHashMap<String, Double>()
                : new LinkedHashMap<>(rewardAllocations);
    }

    public boolean isLeaderboardUpdated() {
        return leaderboardUpdated;
    }

    public void setLeaderboardUpdated(boolean leaderboardUpdated) {
        this.leaderboardUpdated = leaderboardUpdated;
    }

    public boolean isPreviewOnly() {
        return previewOnly;
    }

    public void setPreviewOnly(boolean previewOnly) {
        this.previewOnly = previewOnly;
    }
}
