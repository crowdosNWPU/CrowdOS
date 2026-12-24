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
 * DTO collection for v1.4.0 VLM multimodal visual pre-review configuration and results.
 */
public final class VlmReviewModels {

    private VlmReviewModels() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class VlmConfigView {
        private boolean enabled;
        private boolean autoReviewOnSubmit;
        private String baseUrl;
        private String model;
        private boolean hasApiKey;
        private double minPassScore;
        private String promptTemplate;
        private String mode;
        private long updatedAt;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isAutoReviewOnSubmit() {
            return autoReviewOnSubmit;
        }

        public void setAutoReviewOnSubmit(boolean autoReviewOnSubmit) {
            this.autoReviewOnSubmit = autoReviewOnSubmit;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public boolean isHasApiKey() {
            return hasApiKey;
        }

        public void setHasApiKey(boolean hasApiKey) {
            this.hasApiKey = hasApiKey;
        }

        public double getMinPassScore() {
            return minPassScore;
        }

        public void setMinPassScore(double minPassScore) {
            this.minPassScore = minPassScore;
        }

        public String getPromptTemplate() {
            return promptTemplate;
        }

        public void setPromptTemplate(String promptTemplate) {
            this.promptTemplate = promptTemplate;
        }

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }

        public long getUpdatedAt() {
            return updatedAt;
        }

        public void setUpdatedAt(long updatedAt) {
            this.updatedAt = updatedAt;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class VlmConfigUpdateRequest {
        private Boolean enabled;
        private Boolean autoReviewOnSubmit;
        private String baseUrl;
        private String model;
        private String apiKey;
        private Boolean clearApiKey;
        private Double minPassScore;
        private String promptTemplate;

        public Boolean getEnabled() {
            return enabled;
        }

        public void setEnabled(Boolean enabled) {
            this.enabled = enabled;
        }

        public Boolean getAutoReviewOnSubmit() {
            return autoReviewOnSubmit;
        }

        public void setAutoReviewOnSubmit(Boolean autoReviewOnSubmit) {
            this.autoReviewOnSubmit = autoReviewOnSubmit;
        }

        public String getBaseUrl() {
            return baseUrl;
        }

        public void setBaseUrl(String baseUrl) {
            this.baseUrl = baseUrl;
        }

        public String getModel() {
            return model;
        }

        public void setModel(String model) {
            this.model = model;
        }

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public Boolean getClearApiKey() {
            return clearApiKey;
        }

        public void setClearApiKey(Boolean clearApiKey) {
            this.clearApiKey = clearApiKey;
        }

        public Double getMinPassScore() {
            return minPassScore;
        }

        public void setMinPassScore(Double minPassScore) {
            this.minPassScore = minPassScore;
        }

        public String getPromptTemplate() {
            return promptTemplate;
        }

        public void setPromptTemplate(String promptTemplate) {
            this.promptTemplate = promptTemplate;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AiReviewResult {
        private String taskId;
        private String submissionId;
        private String aiReviewStatus;
        private double aiReviewScore;
        private String aiReviewSummary;
        private List<String> issues = new ArrayList<>();
        private String modelUsed;
        private boolean usedRemoteVlm;
        private long latencyMs;
        private long reviewedAt;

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

        public String getAiReviewStatus() {
            return aiReviewStatus;
        }

        public void setAiReviewStatus(String aiReviewStatus) {
            this.aiReviewStatus = aiReviewStatus;
        }

        public double getAiReviewScore() {
            return aiReviewScore;
        }

        public void setAiReviewScore(double aiReviewScore) {
            this.aiReviewScore = aiReviewScore;
        }

        public String getAiReviewSummary() {
            return aiReviewSummary;
        }

        public void setAiReviewSummary(String aiReviewSummary) {
            this.aiReviewSummary = aiReviewSummary;
        }

        public List<String> getIssues() {
            return issues;
        }

        public void setIssues(List<String> issues) {
            this.issues = issues == null ? new ArrayList<>() : new ArrayList<>(issues);
        }

        public String getModelUsed() {
            return modelUsed;
        }

        public void setModelUsed(String modelUsed) {
            this.modelUsed = modelUsed;
        }

        public boolean isUsedRemoteVlm() {
            return usedRemoteVlm;
        }

        public void setUsedRemoteVlm(boolean usedRemoteVlm) {
            this.usedRemoteVlm = usedRemoteVlm;
        }

        public long getLatencyMs() {
            return latencyMs;
        }

        public void setLatencyMs(long latencyMs) {
            this.latencyMs = latencyMs;
        }

        public long getReviewedAt() {
            return reviewedAt;
        }

        public void setReviewedAt(long reviewedAt) {
            this.reviewedAt = reviewedAt;
        }
    }
}
