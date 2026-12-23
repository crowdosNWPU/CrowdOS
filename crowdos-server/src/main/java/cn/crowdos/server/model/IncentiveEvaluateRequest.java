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
 * Request DTO for running game-theoretic incentive mechanism evaluation (IR/IC truthfulness audit)
 * via {@code POST /api/v1/incentives/evaluate}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class IncentiveEvaluateRequest {

    private Double budgetLimit;
    private String taskId;
    private Boolean useCurrentParticipants;
    private Long seed;
    private Integer participantCount;

    public IncentiveEvaluateRequest() {
    }

    public Double getBudgetLimit() {
        return budgetLimit;
    }

    public void setBudgetLimit(Double budgetLimit) {
        this.budgetLimit = budgetLimit;
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public Boolean getUseCurrentParticipants() {
        return useCurrentParticipants;
    }

    public void setUseCurrentParticipants(Boolean useCurrentParticipants) {
        this.useCurrentParticipants = useCurrentParticipants;
    }

    public Long getSeed() {
        return seed;
    }

    public void setSeed(Long seed) {
        this.seed = seed;
    }

    public Integer getParticipantCount() {
        return participantCount;
    }

    public void setParticipantCount(Integer participantCount) {
        this.participantCount = participantCount;
    }
}
