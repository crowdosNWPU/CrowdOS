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
 * Request and response DTOs for batch submission review ({@code POST /api/v1/reviews/batch}).
 */
public final class BatchReviewModels {

    private BatchReviewModels() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BatchReviewItem {
        private String taskId;
        private String submissionId;

        public String getTaskId() {
            return taskId;
        }

        public void setTaskId(String taskId) {
            this.taskId = taskId;
        }

        public String getSubmissionId() {
            return submissionId;
        }

        public void setSubmissionId(String submissionId) {
            this.submissionId = submissionId;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BatchReviewRequest {
        private String decision = "APPROVE";
        private String reason;
        private Double credibilityDelta;
        private String reviewer;
        private List<BatchReviewItem> items = new ArrayList<>();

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

        public List<BatchReviewItem> getItems() {
            return items;
        }

        public void setItems(List<BatchReviewItem> items) {
            this.items = items == null ? new ArrayList<>() : new ArrayList<>(items);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BatchReviewResponse {
        private int requested;
        private int succeeded;
        private int failed;
        private List<SubmissionReviewRecord> records = new ArrayList<>();
        private List<String> errors = new ArrayList<>();

        public int getRequested() {
            return requested;
        }

        public void setRequested(int requested) {
            this.requested = requested;
        }

        public int getSucceeded() {
            return succeeded;
        }

        public void setSucceeded(int succeeded) {
            this.succeeded = succeeded;
        }

        public int getFailed() {
            return failed;
        }

        public void setFailed(int failed) {
            this.failed = failed;
        }

        public List<SubmissionReviewRecord> getRecords() {
            return records;
        }

        public void setRecords(List<SubmissionReviewRecord> records) {
            this.records = records == null ? new ArrayList<>() : new ArrayList<>(records);
        }

        public List<String> getErrors() {
            return errors;
        }

        public void setErrors(List<String> errors) {
            this.errors = errors == null ? new ArrayList<>() : new ArrayList<>(errors);
        }
    }
}
