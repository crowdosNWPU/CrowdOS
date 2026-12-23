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

import cn.crowdos.simsys.experiment.ParameterSweepReport;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Response DTO returned by {@code POST /api/v1/experiments/sweep} containing the multi-seed
 * {@link ParameterSweepReport} along with publication-ready Markdown, CSV, LaTeX, BibTeX,
 * and pre-rendered SVG exports.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ParameterSweepResponse {

    private ParameterSweepReport report;
    private String metric;
    private String markdown;
    private String csv;
    private String latex;
    private String bibtex;
    private String svg;
    private Map<String, String> svgByMetric = new LinkedHashMap<>();
    private Map<String, String> latexByMetric = new LinkedHashMap<>();

    public ParameterSweepResponse() {
    }

    public ParameterSweepReport getReport() {
        return report;
    }

    public void setReport(ParameterSweepReport report) {
        this.report = report;
    }

    public String getMetric() {
        return metric;
    }

    public void setMetric(String metric) {
        this.metric = metric;
    }

    public String getMarkdown() {
        return markdown;
    }

    public void setMarkdown(String markdown) {
        this.markdown = markdown;
    }

    public String getCsv() {
        return csv;
    }

    public void setCsv(String csv) {
        this.csv = csv;
    }

    public String getLatex() {
        return latex;
    }

    public void setLatex(String latex) {
        this.latex = latex;
    }

    public String getBibtex() {
        return bibtex;
    }

    public void setBibtex(String bibtex) {
        this.bibtex = bibtex;
    }

    public String getSvg() {
        return svg;
    }

    public void setSvg(String svg) {
        this.svg = svg;
    }

    public Map<String, String> getSvgByMetric() {
        return svgByMetric;
    }

    public void setSvgByMetric(Map<String, String> svgByMetric) {
        this.svgByMetric = svgByMetric == null
                ? new LinkedHashMap<String, String>()
                : new LinkedHashMap<>(svgByMetric);
    }

    public Map<String, String> getLatexByMetric() {
        return latexByMetric;
    }

    public void setLatexByMetric(Map<String, String> latexByMetric) {
        this.latexByMetric = latexByMetric == null
                ? new LinkedHashMap<String, String>()
                : new LinkedHashMap<>(latexByMetric);
    }
}
