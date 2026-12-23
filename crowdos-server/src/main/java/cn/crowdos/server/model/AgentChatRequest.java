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
}
