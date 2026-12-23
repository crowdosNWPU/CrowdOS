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
 * Structured telemetry for a single live tool execution step performed by the CrowdOS AI agent.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AgentToolStep {

    private int stepIndex;
    private String toolName;
    private Map<String, Object> arguments = new LinkedHashMap<>();
    private boolean success;
    private String summary;
    private long durationMs;

    public AgentToolStep() {
    }

    public AgentToolStep(
            int stepIndex,
            String toolName,
            Map<String, Object> arguments,
            boolean success,
            String summary,
            long durationMs) {
        this.stepIndex = stepIndex;
        this.toolName = toolName;
        setArguments(arguments);
        this.success = success;
        this.summary = summary;
        this.durationMs = Math.max(0L, durationMs);
    }

    public int getStepIndex() {
        return stepIndex;
    }

    public void setStepIndex(int stepIndex) {
        this.stepIndex = stepIndex;
    }

    public String getToolName() {
        return toolName;
    }

    public void setToolName(String toolName) {
        this.toolName = toolName;
    }

    public Map<String, Object> getArguments() {
        return arguments;
    }

    public void setArguments(Map<String, Object> arguments) {
        this.arguments = arguments == null
                ? new LinkedHashMap<String, Object>()
                : new LinkedHashMap<>(arguments);
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(long durationMs) {
        this.durationMs = Math.max(0L, durationMs);
    }
}
