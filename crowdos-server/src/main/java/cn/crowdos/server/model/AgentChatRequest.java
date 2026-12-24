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

/**
 * Request DTO for interacting with the embedded CrowdOS AI assistant via {@code POST /api/v1/agent/chat}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AgentChatRequest {

    private String prompt;
    private Boolean resetMemo = Boolean.FALSE;
    private String baseUrl;
    private String apiKey;
    private String model;
    private String language;
    private Integer maxSteps = Integer.valueOf(6);
    private String workspaceMode;
    private String activeRoute;
    private String selectedTaskId;
    private String sessionId;
    private java.util.List<String> images;

    public AgentChatRequest() {
    }

    public AgentChatRequest(String prompt) {
        this.prompt = prompt;
    }

    public String getPrompt() {
        return prompt;
    }

    public void setPrompt(String prompt) {
        this.prompt = prompt;
    }

    public Boolean getResetMemo() {
        return resetMemo;
    }

    public void setResetMemo(Boolean resetMemo) {
        this.resetMemo = resetMemo;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public Integer getMaxSteps() {
        return maxSteps;
    }

    public void setMaxSteps(Integer maxSteps) {
        this.maxSteps = maxSteps;
    }

    /**
     * Convenience alias for callers passing {@code message} instead of {@code prompt}.
     *
     * @param message user message text
     */
    public void setMessage(String message) {
        if (this.prompt == null || this.prompt.trim().isEmpty()) {
            this.prompt = message;
        }
    }

    public String getWorkspaceMode() {
        return workspaceMode;
    }

    public void setWorkspaceMode(String workspaceMode) {
        this.workspaceMode = workspaceMode;
    }

    public String getActiveRoute() {
        return activeRoute;
    }

    public void setActiveRoute(String activeRoute) {
        this.activeRoute = activeRoute;
    }

    public String getSelectedTaskId() {
        return selectedTaskId;
    }

    public void setSelectedTaskId(String selectedTaskId) {
        this.selectedTaskId = selectedTaskId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public java.util.List<String> getImages() {
        return images;
    }

    public void setImages(java.util.List<String> images) {
        this.images = images;
    }

    @Override
    public String toString() {
        return "AgentChatRequest{"
                + "promptLength=" + (prompt == null ? 0 : prompt.length())
                + ", imageCount=" + (images == null ? 0 : images.size())
                + ", resetMemo=" + resetMemo
                + ", baseUrl='" + baseUrl + '\''
                + ", apiKeyConfigured=" + (apiKey != null && !apiKey.trim().isEmpty())
                + ", model='" + model + '\''
                + ", language='" + language + '\''
                + ", maxSteps=" + maxSteps
                + ", workspaceMode='" + workspaceMode + '\''
                + ", activeRoute='" + activeRoute + '\''
                + ", selectedTaskId='" + selectedTaskId + '\''
                + ", sessionId='" + sessionId + '\''
                + '}';
    }
}
