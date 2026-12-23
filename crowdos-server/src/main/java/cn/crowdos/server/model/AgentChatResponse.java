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

import java.util.ArrayList;
import java.util.List;

/**
 * Response DTO returned by the embedded CrowdOS AI assistant, including algorithm
 * recommendation, MeCo memoization telemetry, multi-step live tool trace, and optional action output.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AgentChatResponse {

    private String reply;
    private String recommendedAlgorithm;
    private boolean memoHit;
    private int memoHits;
    private String toolUsed;
    private Object actionResult;
    private List<AgentToolStep> toolSteps = new ArrayList<>();
    private boolean stateChanged;
    private boolean usedLlm;
    private String mode = "OFFLINE_SINGLE";

    public AgentChatResponse() {
    }

    public String getReply() {
        return reply;
    }

    public void setReply(String reply) {
        this.reply = reply;
    }

    public String getRecommendedAlgorithm() {
        return recommendedAlgorithm;
    }

    public void setRecommendedAlgorithm(String recommendedAlgorithm) {
        this.recommendedAlgorithm = recommendedAlgorithm;
    }

    public boolean isMemoHit() {
        return memoHit;
    }

    public void setMemoHit(boolean memoHit) {
        this.memoHit = memoHit;
    }

    public int getMemoHits() {
        return memoHits;
    }

    public void setMemoHits(int memoHits) {
        this.memoHits = memoHits;
    }

    public String getToolUsed() {
        return toolUsed;
    }

    public void setToolUsed(String toolUsed) {
        this.toolUsed = toolUsed;
    }

    public Object getActionResult() {
        return actionResult;
    }

    public void setActionResult(Object actionResult) {
        this.actionResult = actionResult;
    }

    public List<AgentToolStep> getToolSteps() {
        return toolSteps;
    }

    public void setToolSteps(List<AgentToolStep> toolSteps) {
        this.toolSteps = toolSteps == null
                ? new ArrayList<AgentToolStep>()
                : new ArrayList<>(toolSteps);
    }

    public boolean isStateChanged() {
        return stateChanged;
    }

    public void setStateChanged(boolean stateChanged) {
        this.stateChanged = stateChanged;
    }

    public boolean isUsedLlm() {
        return usedLlm;
    }

    public void setUsedLlm(boolean usedLlm) {
        this.usedLlm = usedLlm;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }
}
