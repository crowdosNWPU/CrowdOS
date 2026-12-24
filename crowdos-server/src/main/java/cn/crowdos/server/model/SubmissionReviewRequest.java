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
 * Request DTO for operator review (approve/reject) of a task submission via
 * {@code POST /api/v1/tasks/{taskId}/submissions/{submissionId}/review}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SubmissionReviewRequest {

    private String decision;
    private String reason;
    private Double credibilityDelta;
    private String reviewer;

    public SubmissionReviewRequest() {
    }

    public SubmissionReviewRequest(String decision, String reason, Double credibilityDelta, String reviewer) {
        this.decision = decision;
        this.reason = reason;
        this.credibilityDelta = credibilityDelta;
        this.reviewer = reviewer;
    }

    public String getDecision() {
        return decision;
    }

    public void setDecision(String decision) {
        this.decision = decision;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Double getCredibilityDelta() {
        return credibilityDelta;
    }

    public void setCredibilityDelta(Double credibilityDelta) {
        this.credibilityDelta = credibilityDelta;
    }

    public String getReviewer() {
        return reviewer;
    }

    public void setReviewer(String reviewer) {
        this.reviewer = reviewer;
    }
}
