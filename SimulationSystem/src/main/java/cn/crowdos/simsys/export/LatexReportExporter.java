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
package cn.crowdos.simsys.export;

import cn.crowdos.simsys.experiment.AggregatedAlgorithmMetrics;
import cn.crowdos.simsys.experiment.AggregatedBenchmarkReport;
import cn.crowdos.simsys.experiment.MetricKey;
import cn.crowdos.simsys.experiment.MetricSummary;
import cn.crowdos.simsys.experiment.ParameterSweepReport;
import cn.crowdos.simsys.experiment.SweepPointResult;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Exports multi-seed {@link AggregatedBenchmarkReport} and {@link ParameterSweepReport}
 * results as publication-ready LaTeX {@code booktabs} tables with {@code mean $\pm$ std}
 * cells, automatic bold column-winner highlighting, and full LaTeX special-character escaping.
 */
public final class LatexReportExporter {

    private static final double TIE_TOLERANCE = 1e-9;

    private LatexReportExporter() {
    }

    /**
     * Renders a multi-seed {@link AggregatedBenchmarkReport} as a publication-ready LaTeX
     * {@code table*} environment using {@code booktabs}.
     *
     * @param report aggregated multi-seed benchmark report
     * @return LaTeX table source string
     */
    public static String toLatexTable(AggregatedBenchmarkReport report) {
        if (report == null) {
            throw new IllegalArgumentException("AggregatedBenchmarkReport must not be null");
        }
        List<AggregatedAlgorithmMetrics> rows = report.getAggregatedResults();
        boolean includeMae = false;
        for (AggregatedAlgorithmMetrics row : rows) {
            if (row.getTruthMae() != null) {
                includeMae = true;
                break;
            }
        }

        List<MetricKey> columns = new ArrayList<>(Arrays.asList(
                MetricKey.ASSIGNMENT_RATE,
                MetricKey.COMPLETION_RATE,
                MetricKey.AVG_TRAVEL_DISTANCE,
                MetricKey.TOTAL_COST,
                MetricKey.WORKLOAD_GINI,
                MetricKey.RUNTIME_MILLIS
        ));
        if (includeMae) {
            columns.add(MetricKey.TRUTH_MAE);
        }

        double[] bestMeans = new double[columns.size()];
        boolean[] hasBest = new boolean[columns.size()];
        for (int c = 0; c < columns.size(); c++) {
            MetricKey key = columns.get(c);
            double best = key.isHigherIsBetter() ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
            boolean found = false;
            for (AggregatedAlgorithmMetrics row : rows) {
                MetricSummary ms = row.getMetric(key);
                if (ms == null || ms.getSampleCount() <= 0) {
                    continue;
                }
                double m = ms.getMean();
                if (!found || (key.isHigherIsBetter() ? m > best : m < best)) {
                    best = m;
                    found = true;
                }
            }
            bestMeans[c] = best;
            hasBest[c] = found;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("% CrowdOS Multi-Seed Benchmark Table (requires \\usepackage{booktabs})\n");
        sb.append("% Scenario: ").append(sanitizeComment(report.getScenarioName()))
                .append(" | Participants: ").append(report.getParticipantCount())
                .append(" | Tasks: ").append(report.getTaskCount())
                .append(" | TimeSlots: ").append(report.getTimeSlots()).append('\n');
        sb.append("% Seeds (").append(report.getSeeds().size()).append("): ").append(report.getSeeds())
                .append(" | ReliabilitySim: ").append(report.isReliabilitySimulationEnabled())
                .append(" | NoiseInjection: ").append(report.isNoiseInjectionEnabled()).append('\n');
        if (report.getGeneratedAt() != null && !report.getGeneratedAt().isEmpty()) {
            sb.append("% GeneratedAt: ").append(sanitizeComment(report.getGeneratedAt())).append('\n');
        }

        sb.append("\\begin{table*}[t]\n");
        sb.append("\\centering\n");
        sb.append("\\caption{Multi-seed benchmark comparison on ")
                .append(escapeLatex(safeText(report.getScenarioName())))
                .append(" (").append(report.getSeeds().size()).append(" seeds, ")
                .append(report.getParticipantCount()).append(" participants, ")
                .append(report.getTaskCount()).append(" tasks). Best values per column are highlighted in bold.}\n");
        sb.append("\\label{tab:crowdos_bench_")
                .append(sanitizeLabel(report.getScenarioName()))
                .append("}\n");

        sb.append("\\begin{tabular}{ll");
        for (int c = 0; c < columns.size(); c++) {
            sb.append('r');
        }
        sb.append("}\n");
        sb.append("\\toprule\n");

        sb.append("Algorithm & Venue");
        for (MetricKey key : columns) {
            sb.append(" & ").append(formatColumnHeader(key));
        }
        sb.append(" \\\\\n");
        sb.append("\\midrule\n");

        for (AggregatedAlgorithmMetrics row : rows) {
            sb.append(escapeLatex(safeText(row.getAlgorithmName())))
                    .append(" & ")
                    .append(escapeLatex(safeText(row.getPaperVenue())));
            for (int c = 0; c < columns.size(); c++) {
                MetricKey key = columns.get(c);
                MetricSummary ms = row.getMetric(key);
                sb.append(" & ");
                if (ms == null || ms.getSampleCount() <= 0) {
                    sb.append("--");
                } else {
                    String formatted = formatMeanStd(key, ms);
                    boolean isWinner = hasBest[c] && Math.abs(ms.getMean() - bestMeans[c]) <= TIE_TOLERANCE;
                    if (isWinner) {
                        sb.append("\\textbf{").append(formatted).append('}');
                    } else {
                        sb.append(formatted);
                    }
                }
            }
            sb.append(" \\\\\n");
        }

        sb.append("\\bottomrule\n");
        sb.append("\\end{tabular}\n");
        sb.append("\\end{table*}\n");
        return sb.toString();
    }

    /**
     * Renders a {@link ParameterSweepReport} focused on a single {@link MetricKey} as a
     * publication-ready LaTeX {@code table*} environment using {@code booktabs}.
     *
     * @param report parameter sweep report
     * @param metric target evaluation metric
     * @return LaTeX table source string
     */
    public static String toLatexTable(ParameterSweepReport report, MetricKey metric) {
        if (report == null) {
            throw new IllegalArgumentException("ParameterSweepReport must not be null");
        }
        if (metric == null) {
            throw new IllegalArgumentException("MetricKey must not be null");
        }

        List<SweepPointResult> points = report.getPoints();
        List<String> algorithms = report.getAlgorithms();

        double[] bestMeans = new double[points.size()];
        boolean[] hasBest = new boolean[points.size()];
        for (int p = 0; p < points.size(); p++) {
            SweepPointResult point = points.get(p);
            double best = metric.isHigherIsBetter() ? Double.NEGATIVE_INFINITY : Double.POSITIVE_INFINITY;
            boolean found = false;
            for (String algo : algorithms) {
                AggregatedAlgorithmMetrics m = point.findAlgorithm(algo);
                MetricSummary ms = m == null ? null : m.getMetric(metric);
                if (ms == null || ms.getSampleCount() <= 0) {
                    continue;
                }
                double val = ms.getMean();
                if (!found || (metric.isHigherIsBetter() ? val > best : val < best)) {
                    best = val;
                    found = true;
                }
            }
            bestMeans[p] = best;
            hasBest[p] = found;
        }

        StringBuilder sb = new StringBuilder();
        sb.append("% CrowdOS Parameter Sweep Table (requires \\usepackage{booktabs})\n");
        sb.append("% Parameter: ").append(sanitizeComment(report.getParameterLabel()))
                .append(" | Metric: ").append(sanitizeComment(metric.getLabel()))
                .append(" | Source: ").append(sanitizeComment(report.getScenarioSource())).append('\n');
        sb.append("% Seeds (").append(report.getSeeds().size()).append("): ").append(report.getSeeds()).append('\n');
        if (report.getGeneratedAt() != null && !report.getGeneratedAt().isEmpty()) {
            sb.append("% GeneratedAt: ").append(sanitizeComment(report.getGeneratedAt())).append('\n');
        }

        sb.append("\\begin{table*}[t]\n");
        sb.append("\\centering\n");
        sb.append("\\caption{Sensitivity of ").append(escapeLatex(metric.getLabel()))
                .append(metric.getUnit().isEmpty() ? "" : (" (" + escapeLatex(metric.getUnit()) + ")"))
                .append(" to ").append(escapeLatex(safeText(report.getParameterLabel())))
                .append(" on ").append(escapeLatex(safeText(report.getScenarioSource())))
                .append(" (").append(report.getSeeds().size())
                .append(" seeds/point). Best values per column are highlighted in bold.}\n");
        sb.append("\\label{tab:crowdos_sweep_")
                .append(sanitizeLabel(report.getParameter() == null ? "param" : report.getParameter().name()))
                .append('_')
                .append(sanitizeLabel(metric.getKey()))
                .append("}\n");

        sb.append("\\begin{tabular}{l");
        for (int p = 0; p < points.size(); p++) {
            sb.append('r');
        }
        sb.append("}\n");
        sb.append("\\toprule\n");

        sb.append("Algorithm");
        for (SweepPointResult point : points) {
            String header = point.getParameterLabel() != null && !point.getParameterLabel().isEmpty()
                    ? point.getParameterLabel()
                    : String.format(Locale.US, "%.2f", point.getParameterValue());
            sb.append(" & ").append(escapeLatex(header));
        }
        sb.append(" \\\\\n");
        sb.append("\\midrule\n");

        for (String algo : algorithms) {
            sb.append(escapeLatex(algo));
            for (int p = 0; p < points.size(); p++) {
                SweepPointResult point = points.get(p);
                AggregatedAlgorithmMetrics m = point.findAlgorithm(algo);
                MetricSummary ms = m == null ? null : m.getMetric(metric);
                sb.append(" & ");
                if (ms == null || ms.getSampleCount() <= 0) {
                    sb.append("--");
                } else {
                    String formatted = formatMeanStd(metric, ms);
                    boolean isWinner = hasBest[p] && Math.abs(ms.getMean() - bestMeans[p]) <= TIE_TOLERANCE;
                    if (isWinner) {
                        sb.append("\\textbf{").append(formatted).append('}');
                    } else {
                        sb.append(formatted);
                    }
                }
            }
            sb.append(" \\\\\n");
        }

        sb.append("\\bottomrule\n");
        sb.append("\\end{tabular}\n");
        sb.append("\\end{table*}\n");
        return sb.toString();
    }

    /**
     * Writes a multi-seed benchmark LaTeX table to disk as UTF-8.
     */
    public static void exportLatex(AggregatedBenchmarkReport report, Path path) throws IOException {
        writeUtf8(path, toLatexTable(report));
    }

    /**
     * Writes a parameter sweep LaTeX table to disk as UTF-8.
     */
    public static void exportLatex(ParameterSweepReport report, MetricKey metric, Path path) throws IOException {
        writeUtf8(path, toLatexTable(report, metric));
    }

    /**
     * Escapes special LaTeX characters ({@code \ _ % & $ # { } ~ ^}) safely for text mode.
     *
     * @param text raw string
     * @return LaTeX-escaped string
     */
    public static String escapeLatex(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(text.length() + 8);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\':
                    sb.append("\\textbackslash{}");
                    break;
                case '_':
                    sb.append("\\_");
                    break;
                case '%':
                    sb.append("\\%");
                    break;
                case '&':
                    sb.append("\\&");
                    break;
                case '$':
                    sb.append("\\$");
                    break;
                case '#':
                    sb.append("\\#");
                    break;
                case '{':
                    sb.append("\\{");
                    break;
                case '}':
                    sb.append("\\}");
                    break;
                case '~':
                    sb.append("\\textasciitilde{}");
                    break;
                case '^':
                    sb.append("\\textasciicircum{}");
                    break;
                default:
                    sb.append(c);
                    break;
            }
        }
        return sb.toString();
    }

    private static String formatColumnHeader(MetricKey key) {
        switch (key) {
            case ASSIGNMENT_RATE:
                return "Assign. (\\%) $\\uparrow$";
            case COMPLETION_RATE:
                return "Complete. (\\%) $\\uparrow$";
            case TOTAL_TRAVEL_DISTANCE:
                return "Total Dist $\\downarrow$";
            case AVG_TRAVEL_DISTANCE:
                return "Avg Dist $\\downarrow$";
            case TOTAL_COST:
                return "Total Cost $\\downarrow$";
            case RUNTIME_MILLIS:
                return "Runtime (ms) $\\downarrow$";
            case WORKLOAD_STD_DEV:
                return "Workload SD $\\downarrow$";
            case WORKLOAD_GINI:
                return "Gini $\\downarrow$";
            case TRUTH_MAE:
                return "Truth MAE $\\downarrow$";
            case MEAN_PERTURBATION_DISTANCE:
                return "Perturb. Dist $\\downarrow$";
            case TOTAL_ENERGY_CONSUMED:
                return "Energy $\\downarrow$";
            case AVG_WORKER_UTILITY:
                return "Worker Util. $\\uparrow$";
            case PLATFORM_UTILITY:
                return "Platform Util. $\\uparrow$";
            case BUDGET_UTILIZATION:
                return "Budget Util. (\\%) $\\uparrow$";
            case IR_SATISFACTION_RATE:
                return "IR Rate (\\%) $\\uparrow$";
            case MAX_TRUTHFULNESS_REGRET:
                return "IC Regret $\\downarrow$";
            default:
                return escapeLatex(key.getLabel());
        }
    }

    private static String formatMeanStd(MetricKey key, MetricSummary ms) {
        double scale = key.isPercentage() ? 100.0 : 1.0;
        double mean = ms.getMean() * scale;
        double std = ms.getStdDev() * scale;
        String fmt;
        if (key == MetricKey.WORKLOAD_GINI
                || key == MetricKey.WORKLOAD_STD_DEV
                || key == MetricKey.TRUTH_MAE
                || key == MetricKey.MAX_TRUTHFULNESS_REGRET) {
            fmt = "%.4f $\\pm$ %.4f";
        } else {
            fmt = "%.2f $\\pm$ %.2f";
        }
        return String.format(Locale.US, fmt, mean, std);
    }

    private static String sanitizeLabel(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "default";
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(lower.length());
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        String collapsed = sb.toString().replaceAll("_+", "_").replaceAll("^_|_$", "");
        return collapsed.isEmpty() ? "default" : collapsed;
    }

    private static String sanitizeComment(String text) {
        return text == null ? "" : text.replace('\r', ' ').replace('\n', ' ');
    }

    private static String safeText(String text) {
        return text == null ? "" : text;
    }

    private static void writeUtf8(Path path, String content) throws IOException {
        if (path == null) {
            throw new IllegalArgumentException("Output path must not be null");
        }
        Path parent = path.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }
}
