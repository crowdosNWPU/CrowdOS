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
 * Response DTO returned by the embedded CrowdOS AI assistant, including algorithm
 * recommendation, MeCo memoization telemetry, and optional live tool execution output.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AgentChatResponse {

    private String reply;
    private String recommendedAlgorithm;
    private boolean memoHit;
    private int memoHits;
    private String toolUsed;
    private Object actionResult;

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
}
