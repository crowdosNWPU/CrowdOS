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

import cn.crowdos.simsys.engine.SimulationResult;
import cn.crowdos.simsys.experiment.AggregatedAlgorithmMetrics;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Response DTO containing multi-algorithm benchmark metrics and exported Markdown, CSV,
 * LaTeX, BibTeX, and SVG publication artifacts.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class BenchmarkRunResponse {

    private String scenarioName;
    private long seed;
    private List<Long> seeds = new ArrayList<>();
    private List<SimulationResult> results = new ArrayList<>();
    private List<AggregatedAlgorithmMetrics> aggregatedResults = new ArrayList<>();
    private String markdown;
    private String csv;
    private String latex;
    private String bibtex;
    private String svg;

    public BenchmarkRunResponse() {
    }

    public String getScenarioName() {
        return scenarioName;
    }

    public void setScenarioName(String scenarioName) {
        this.scenarioName = scenarioName;
    }

    public long getSeed() {
        return seed;
    }

    public void setSeed(long seed) {
        this.seed = seed;
    }

    public List<SimulationResult> getResults() {
        return results;
    }

    public void setResults(List<SimulationResult> results) {
        this.results = results == null
                ? new ArrayList<SimulationResult>()
                : new ArrayList<>(results);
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

    public List<Long> getSeeds() {
        return seeds;
    }

    public void setSeeds(List<Long> seeds) {
        this.seeds = seeds == null
                ? new ArrayList<Long>()
                : new ArrayList<>(seeds);
    }

    public List<AggregatedAlgorithmMetrics> getAggregatedResults() {
        return aggregatedResults;
    }

    public void setAggregatedResults(List<AggregatedAlgorithmMetrics> aggregatedResults) {
        this.aggregatedResults = aggregatedResults == null
                ? new ArrayList<AggregatedAlgorithmMetrics>()
                : new ArrayList<>(aggregatedResults);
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
}
