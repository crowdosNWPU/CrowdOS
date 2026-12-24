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
 * Runtime status of the embedded CrowdBot / MeCo AI assistant returned by {@code GET /api/v1/agent/status}.
 * Never exposes secret API keys.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AgentStatusResponse {

    private boolean serverLlmConfigured;
    private boolean ragProxyConfigured;
    private String configuredModel;
    private String configuredBaseUrl;
    private String defaultMode = "OFFLINE_WORKFLOW";
    private int memoEntryCount;
    private int totalTools = 11;
    private boolean multimodalSupported = true;

    public AgentStatusResponse() {
    }

    public boolean isServerLlmConfigured() {
        return serverLlmConfigured;
    }

    public void setServerLlmConfigured(boolean serverLlmConfigured) {
        this.serverLlmConfigured = serverLlmConfigured;
    }

    public boolean isRagProxyConfigured() {
        return ragProxyConfigured;
    }

    public void setRagProxyConfigured(boolean ragProxyConfigured) {
        this.ragProxyConfigured = ragProxyConfigured;
    }

    public String getConfiguredModel() {
        return configuredModel;
    }

    public void setConfiguredModel(String configuredModel) {
        this.configuredModel = configuredModel;
    }

    public String getConfiguredBaseUrl() {
        return configuredBaseUrl;
    }

    public void setConfiguredBaseUrl(String configuredBaseUrl) {
        this.configuredBaseUrl = configuredBaseUrl;
    }

    public String getDefaultMode() {
        return defaultMode;
    }

    public void setDefaultMode(String defaultMode) {
        this.defaultMode = defaultMode;
    }

    public int getMemoEntryCount() {
        return memoEntryCount;
    }

    public void setMemoEntryCount(int memoEntryCount) {
        this.memoEntryCount = memoEntryCount;
    }

    public int getTotalTools() {
        return totalTools;
    }

    public void setTotalTools(int totalTools) {
        this.totalTools = totalTools;
    }

    public boolean isMultimodalSupported() {
        return multimodalSupported;
    }

    public void setMultimodalSupported(boolean multimodalSupported) {
        this.multimodalSupported = multimodalSupported;
    }
}
