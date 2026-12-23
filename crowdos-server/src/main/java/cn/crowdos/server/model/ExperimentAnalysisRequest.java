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
 * Request DTO for AI-assisted paper experiment conclusion drafting via
 * {@code POST /api/v1/agent/analyze-experiment}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ExperimentAnalysisRequest {

    private String sourceType;
    private String language = "zh";
    private String focusMetric;
    private String title;
    private Map<String, Object> payload;
    private String baseUrl;
    private String apiKey;
    private String model;

    public ExperimentAnalysisRequest() {
    }

    public String getSourceType() {
        return sourceType;
    }

    public void setSourceType(String sourceType) {
        this.sourceType = sourceType;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getFocusMetric() {
        return focusMetric;
    }

    public void setFocusMetric(String focusMetric) {
        this.focusMetric = focusMetric;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public Map<String, Object> getPayload() {
        return payload;
    }

    public void setPayload(Map<String, Object> payload) {
        this.payload = payload == null ? null : new LinkedHashMap<>(payload);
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

    @Override
    public String toString() {
        return "ExperimentAnalysisRequest{"
                + "sourceType='" + sourceType + '\''
                + ", language='" + language + '\''
                + ", focusMetric='" + focusMetric + '\''
                + ", title='" + title + '\''
                + ", hasPayload=" + (payload != null && !payload.isEmpty())
                + ", baseUrl='" + baseUrl + '\''
                + ", apiKeyConfigured=" + (apiKey != null && !apiKey.trim().isEmpty())
                + ", model='" + model + '\''
                + '}';
    }
}
