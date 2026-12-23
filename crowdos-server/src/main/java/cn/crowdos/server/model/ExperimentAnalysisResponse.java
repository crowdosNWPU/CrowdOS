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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Response DTO containing statistically grounded experiment conclusions, key findings,
 * publication-ready LaTeX discussion snippet, Markdown report, and verified {@code @PaperReference}
 * citations returned by {@code POST /api/v1/agent/analyze-experiment}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ExperimentAnalysisResponse {

    private String sourceType;
    private String language;
    private String title;
    private String executiveSummary;
    private List<String> keyFindings = new ArrayList<>();
    private String latexDiscussionSnippet;
    private String markdownReport;
    private List<CitedPaperInfo> citedPapers = new ArrayList<>();
    private boolean usedLlm;
    private Map<String, Object> groundedMetrics = new LinkedHashMap<>();

    public ExperimentAnalysisResponse() {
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

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getExecutiveSummary() {
        return executiveSummary;
    }

    public void setExecutiveSummary(String executiveSummary) {
        this.executiveSummary = executiveSummary;
    }

    public List<String> getKeyFindings() {
        return keyFindings;
    }

    public void setKeyFindings(List<String> keyFindings) {
        this.keyFindings = keyFindings == null
                ? new ArrayList<String>()
                : new ArrayList<>(keyFindings);
    }

    public String getLatexDiscussionSnippet() {
        return latexDiscussionSnippet;
    }

    public void setLatexDiscussionSnippet(String latexDiscussionSnippet) {
        this.latexDiscussionSnippet = latexDiscussionSnippet;
    }

    public String getMarkdownReport() {
        return markdownReport;
    }

    public void setMarkdownReport(String markdownReport) {
        this.markdownReport = markdownReport;
    }

    public List<CitedPaperInfo> getCitedPapers() {
        return citedPapers;
    }

    public void setCitedPapers(List<CitedPaperInfo> citedPapers) {
        this.citedPapers = citedPapers == null
                ? new ArrayList<CitedPaperInfo>()
                : new ArrayList<>(citedPapers);
    }

    public boolean isUsedLlm() {
        return usedLlm;
    }

    public void setUsedLlm(boolean usedLlm) {
        this.usedLlm = usedLlm;
    }

    public Map<String, Object> getGroundedMetrics() {
        return groundedMetrics;
    }

    public void setGroundedMetrics(Map<String, Object> groundedMetrics) {
        this.groundedMetrics = groundedMetrics == null
                ? new LinkedHashMap<String, Object>()
                : new LinkedHashMap<>(groundedMetrics);
    }
}
