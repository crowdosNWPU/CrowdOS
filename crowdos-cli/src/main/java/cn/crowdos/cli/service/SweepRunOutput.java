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
package cn.crowdos.cli.service;

import cn.crowdos.simsys.experiment.MetricKey;
import cn.crowdos.simsys.experiment.ParameterSweepReport;

/**
 * Wrapper carrying a structured {@link ParameterSweepReport} along with its rendered
 * publication exports (Markdown, CSV, LaTeX, BibTeX, SVG) and the primary requested format text.
 */
public final class SweepRunOutput {

    private final ParameterSweepReport report;
    private final MetricKey metric;
    private final String format;
    private final String formattedText;
    private final String markdown;
    private final String csv;
    private final String latex;
    private final String bibtex;
    private final String svg;
    private final String outputPath;

    public SweepRunOutput(
            ParameterSweepReport report,
            MetricKey metric,
            String format,
            String formattedText,
            String markdown,
            String csv,
            String latex,
            String bibtex,
            String svg,
            String outputPath) {
        this.report = report;
        this.metric = metric;
        this.format = format;
        this.formattedText = formattedText;
        this.markdown = markdown;
        this.csv = csv;
        this.latex = latex;
        this.bibtex = bibtex;
        this.svg = svg;
        this.outputPath = outputPath;
    }

    public ParameterSweepReport getReport() {
        return report;
    }

    public MetricKey getMetric() {
        return metric;
    }

    public String getFormat() {
        return format;
    }

    public String getFormattedText() {
        return formattedText;
    }

    public String getMarkdown() {
        return markdown;
    }

    public String getCsv() {
        return csv;
    }

    public String getLatex() {
        return latex;
    }

    public String getBibtex() {
        return bibtex;
    }

    public String getSvg() {
        return svg;
    }

    public String getOutputPath() {
        return outputPath;
    }
}
