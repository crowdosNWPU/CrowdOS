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

    @Override
    public String toString() {
        return "AgentChatRequest{"
                + "promptLength=" + (prompt == null ? 0 : prompt.length())
                + ", resetMemo=" + resetMemo
                + ", baseUrl='" + baseUrl + '\''
                + ", apiKeyConfigured=" + (apiKey != null && !apiKey.trim().isEmpty())
                + ", model='" + model + '\''
                + ", language='" + language + '\''
                + ", maxSteps=" + maxSteps
                + '}';
    }
}
