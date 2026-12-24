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
package cn.crowdos.server.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Externalized configuration for v1.4.0 VLM multimodal visual pre-review ({@code crowdos.vlm.*}).
 *
 * <p>Supports any OpenAI-compatible Vision API (such as GPT-4o-mini, Qwen2.5-VL via vLLM/Ollama,
 * or DashScope). When {@code baseUrl} or {@code model} is omitted, CrowdOS gracefully falls back
 * to its built-in deterministic forensics & image-quality pre-review heuristics.</p>
 */
@ConfigurationProperties(prefix = "crowdos.vlm")
public class CrowdOSVlmProperties {

    public static final String DEFAULT_PROMPT_TEMPLATE =
            "You are CrowdOS field-collection QA reviewer. Evaluate whether the submitted photo(s) "
                    + "match the task title, description, and structured form answers, and check for blur, "
                    + "darkness, screen-recapture, or off-topic content. Respond ONLY with valid JSON: "
                    + "{\"status\":\"RECOMMEND_APPROVE|NEEDS_HUMAN_REVIEW|RECOMMEND_REJECT\","
                    + "\"score\":0-100,\"summary\":\"concise reason in Chinese\",\"issues\":[\"issue1\"]}.";

    private boolean enabled = true;
    private boolean autoReviewOnSubmit = true;
    private String baseUrl = "";
    private String model = "";
    private String apiKey = "";
    private double minPassScore = 70.0;
    private int timeoutSeconds = 30;
    private String promptTemplate = DEFAULT_PROMPT_TEMPLATE;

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
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model == null ? "" : model.trim();
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey == null ? "" : apiKey.trim();
    }

    public double getMinPassScore() {
        return minPassScore;
    }

    public void setMinPassScore(double minPassScore) {
        if (Double.isFinite(minPassScore)) {
            this.minPassScore = Math.max(0.0, Math.min(100.0, minPassScore));
        }
    }

    public int getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(int timeoutSeconds) {
        this.timeoutSeconds = Math.max(3, Math.min(120, timeoutSeconds));
    }

    public String getPromptTemplate() {
        return (promptTemplate == null || promptTemplate.trim().isEmpty())
                ? DEFAULT_PROMPT_TEMPLATE
                : promptTemplate.trim();
    }

    public void setPromptTemplate(String promptTemplate) {
        this.promptTemplate = (promptTemplate == null || promptTemplate.trim().isEmpty())
                ? DEFAULT_PROMPT_TEMPLATE
                : promptTemplate.trim();
    }
}
