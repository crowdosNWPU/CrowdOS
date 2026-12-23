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
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Exports multi-seed {@link AggregatedBenchmarkReport} and {@link ParameterSweepReport}
 * instances into Markdown, RFC-4180 CSV, and indented JSON formats.
 */
public final class SweepReportExporter {

    private static final ObjectMapper OBJECT_MAPPER = createObjectMapper();

    private static final String AGGREGATED_CSV_HEADER =
            "algorithm_name,paper_venue,seed_count,"
                    + "assignment_rate_mean,assignment_rate_std,"
                    + "completion_rate_mean,completion_rate_std,"
                    + "total_travel_distance_mean,total_travel_distance_std,"
                    + "avg_travel_distance_mean,avg_travel_distance_std,"
                    + "total_cost_mean,total_cost_std,"
                    + "runtime_millis_mean,runtime_millis_std,"
                    + "workload_std_dev_mean,workload_std_dev_std,"
                    + "workload_gini_mean,workload_gini_std,"
                    + "truth_mae_mean,truth_mae_std";

    private static final String SWEEP_CSV_HEADER =
            "parameter,parameter_value,parameter_label,algorithm_name,paper_venue,seed_count,"
                    + "assignment_rate_mean,assignment_rate_std,"
                    + "completion_rate_mean,completion_rate_std,"
                    + "total_travel_distance_mean,total_travel_distance_std,"
                    + "avg_travel_distance_mean,avg_travel_distance_std,"
                    + "total_cost_mean,total_cost_std,"
                    + "runtime_millis_mean,runtime_millis_std,"
                    + "workload_std_dev_mean,workload_std_dev_std,"
                    + "workload_gini_mean,workload_gini_std,"
                    + "truth_mae_mean,truth_mae_std";

    private SweepReportExporter() {
    }

    private static ObjectMapper createObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        return mapper;
    }

    /**
     * Renders a multi-seed {@link AggregatedBenchmarkReport} as a Markdown table with {@code mean ± std}.
     */
    public static String toMarkdown(AggregatedBenchmarkReport report) {
        if (report == null) {
            throw new IllegalArgumentException("AggregatedBenchmarkReport must not be null");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("# CrowdOS Multi-Seed Benchmark Report: ")
                .append(safeText(report.getScenarioName()))
                .append('\n');
        if (report.getScenarioDescription() != null && !report.getScenarioDescription().trim().isEmpty()) {
            sb.append('\n').append("> ").append(report.getScenarioDescription().trim()).append('\n');
        }
        sb.append('\n');
        sb.append("- **Participants**: ").append(report.getParticipantCount())
                .append(" | **Tasks**: ").append(report.getTaskCount())
                .append(" | **Time Slots**: ").append(report.getTimeSlots())
                .append(" | **Seeds (").append(report.getSeeds().size()).append(")**: ").append(report.getSeeds())
                .append(" | **Reliability Sim**: ").append(report.isReliabilitySimulationEnabled())
                .append(" | **Noise Injection**: ").append(report.isNoiseInjectionEnabled())
                .append("\n\n");

        sb.append("| Algorithm | Venue | Assign Rate (%) | Complete Rate (%) | Avg Dist | Total Cost | Gini | Runtime (ms) | Truth MAE |\n");
        sb.append("| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |\n");

        for (AggregatedAlgorithmMetrics row : report.getAggregatedResults()) {
            sb.append("| ")
                    .append(escapeMarkdownCell(row.getAlgorithmName())).append(" | ")
                    .append(escapeMarkdownCell(row.getPaperVenue())).append(" | ")
                    .append(formatMdMeanStd(MetricKey.ASSIGNMENT_RATE, row.getAssignmentRate())).append(" | ")
                    .append(formatMdMeanStd(MetricKey.COMPLETION_RATE, row.getCompletionRate())).append(" | ")
                    .append(formatMdMeanStd(MetricKey.AVG_TRAVEL_DISTANCE, row.getAvgTravelDistance())).append(" | ")
                    .append(formatMdMeanStd(MetricKey.TOTAL_COST, row.getTotalCost())).append(" | ")
                    .append(formatMdMeanStd(MetricKey.WORKLOAD_GINI, row.getWorkloadGini())).append(" | ")
                    .append(formatMdMeanStd(MetricKey.RUNTIME_MILLIS, row.getRuntimeMillis())).append(" | ")
                    .append(formatMdMeanStd(MetricKey.TRUTH_MAE, row.getTruthMae()))
                    .append(" |\n");
        }
        return sb.toString();
    }

    /**
     * Renders a multi-seed {@link AggregatedBenchmarkReport} as RFC-4180 CSV.
     */
    public static String toCsv(AggregatedBenchmarkReport report) {
        if (report == null) {
            throw new IllegalArgumentException("AggregatedBenchmarkReport must not be null");
        }
        StringBuilder sb = new StringBuilder();
        sb.append(AGGREGATED_CSV_HEADER).append("\r\n");
        for (AggregatedAlgorithmMetrics row : report.getAggregatedResults()) {
            sb.append(escapeCsv(row.getAlgorithmName())).append(',')
                    .append(escapeCsv(row.getPaperVenue())).append(',')
                    .append(row.getSeedCount());
            appendMetricCsvCols(sb, row.getAssignmentRate());
            appendMetricCsvCols(sb, row.getCompletionRate());
            appendMetricCsvCols(sb, row.getTotalTravelDistance());
            appendMetricCsvCols(sb, row.getAvgTravelDistance());
            appendMetricCsvCols(sb, row.getTotalCost());
            appendMetricCsvCols(sb, row.getRuntimeMillis());
            appendMetricCsvCols(sb, row.getWorkloadStdDev());
            appendMetricCsvCols(sb, row.getWorkloadGini());
            appendMetricCsvCols(sb, row.getTruthMae());
            sb.append("\r\n");
        }
        return sb.toString();
    }

    /**
     * Serializes an {@link AggregatedBenchmarkReport} to indented JSON.
     */
    public static String toJson(AggregatedBenchmarkReport report) {
        if (report == null) {
            throw new IllegalArgumentException("AggregatedBenchmarkReport must not be null");
        }
        try {
            return OBJECT_MAPPER.writeValueAsString(report);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize AggregatedBenchmarkReport to JSON", e);
        }
    }

    /**
     * Deserializes an {@link AggregatedBenchmarkReport} from JSON.
     */
    public static AggregatedBenchmarkReport aggregatedFromJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            throw new IllegalArgumentException("AggregatedBenchmarkReport JSON must not be null or blank");
        }
        try {
            return OBJECT_MAPPER.readValue(json, AggregatedBenchmarkReport.class);
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to deserialize AggregatedBenchmarkReport: " + e.getMessage(), e);
        }
    }

    /**
     * Renders a {@link ParameterSweepReport} focused on a single {@link MetricKey} as a Markdown table.
     */
    public static String toMarkdown(ParameterSweepReport report, MetricKey metric) {
        if (report == null) {
            throw new IllegalArgumentException("ParameterSweepReport must not be null");
        }
        if (metric == null) {
            throw new IllegalArgumentException("MetricKey must not be null");
        }

        StringBuilder sb = new StringBuilder();
        sb.append("# CrowdOS Parameter Sweep Report: ")
                .append(safeText(metric.getLabel()))
                .append(" vs. ")
                .append(safeText(report.getParameterLabel()))
                .append('\n');
        sb.append('\n');
        sb.append("- **Source**: ").append(safeText(report.getScenarioSource()))
                .append(" | **Parameter**: ").append(safeText(report.getParameterLabel()))
                .append(" | **Metric**: ").append(safeText(metric.getLabel()))
                .append(" | **Seeds (").append(report.getSeeds().size()).append(")**: ").append(report.getSeeds())
                .append("\n\n");

        sb.append("| Algorithm");
        for (SweepPointResult pt : report.getPoints()) {
            sb.append(" | ").append(escapeMarkdownCell(pt.getParameterLabel()));
        }
        sb.append(" |\n| ---");
        for (int i = 0; i < report.getPoints().size(); i++) {
            sb.append(" | ---:");
        }
        sb.append(" |\n");

        for (String algo : report.getAlgorithms()) {
            sb.append("| ").append(escapeMarkdownCell(algo));
            for (SweepPointResult pt : report.getPoints()) {
                AggregatedAlgorithmMetrics m = pt.findAlgorithm(algo);
                MetricSummary ms = m == null ? null : m.getMetric(metric);
                sb.append(" | ").append(formatMdMeanStd(metric, ms));
            }
            sb.append(" |\n");
        }
        return sb.toString();
    }

    /**
     * Renders a {@link ParameterSweepReport} as long-format RFC-4180 CSV covering all 9 metrics.
     */
    public static String toCsv(ParameterSweepReport report) {
        if (report == null) {
            throw new IllegalArgumentException("ParameterSweepReport must not be null");
        }
        String paramName = report.getParameter() == null ? "" : report.getParameter().name();
        StringBuilder sb = new StringBuilder();
        sb.append(SWEEP_CSV_HEADER).append("\r\n");
        for (SweepPointResult pt : report.getPoints()) {
            for (AggregatedAlgorithmMetrics row : pt.getAlgorithmMetrics()) {
                sb.append(escapeCsv(paramName)).append(',')
                        .append(formatCsvDouble(pt.getParameterValue())).append(',')
                        .append(escapeCsv(pt.getParameterLabel())).append(',')
                        .append(escapeCsv(row.getAlgorithmName())).append(',')
                        .append(escapeCsv(row.getPaperVenue())).append(',')
                        .append(row.getSeedCount());
                appendMetricCsvCols(sb, row.getAssignmentRate());
                appendMetricCsvCols(sb, row.getCompletionRate());
                appendMetricCsvCols(sb, row.getTotalTravelDistance());
                appendMetricCsvCols(sb, row.getAvgTravelDistance());
                appendMetricCsvCols(sb, row.getTotalCost());
                appendMetricCsvCols(sb, row.getRuntimeMillis());
                appendMetricCsvCols(sb, row.getWorkloadStdDev());
                appendMetricCsvCols(sb, row.getWorkloadGini());
                appendMetricCsvCols(sb, row.getTruthMae());
                sb.append("\r\n");
            }
        }
        return sb.toString();
    }

    /**
     * Renders a {@link ParameterSweepReport} focused on a single {@link MetricKey} as RFC-4180 CSV.
     */
    public static String toCsv(ParameterSweepReport report, MetricKey metric) {
        if (report == null) {
            throw new IllegalArgumentException("ParameterSweepReport must not be null");
        }
        if (metric == null) {
            throw new IllegalArgumentException("MetricKey must not be null");
        }
        String paramName = report.getParameter() == null ? "" : report.getParameter().name();
        StringBuilder sb = new StringBuilder();
        sb.append("parameter,parameter_value,parameter_label,algorithm_name,paper_venue,seed_count,metric,mean,std_dev,min,max\r\n");
        for (SweepPointResult pt : report.getPoints()) {
            for (AggregatedAlgorithmMetrics row : pt.getAlgorithmMetrics()) {
                MetricSummary ms = row.getMetric(metric);
                sb.append(escapeCsv(paramName)).append(',')
                        .append(formatCsvDouble(pt.getParameterValue())).append(',')
                        .append(escapeCsv(pt.getParameterLabel())).append(',')
                        .append(escapeCsv(row.getAlgorithmName())).append(',')
                        .append(escapeCsv(row.getPaperVenue())).append(',')
                        .append(row.getSeedCount()).append(',')
                        .append(escapeCsv(metric.getKey())).append(',');
                if (ms == null || ms.getSampleCount() <= 0) {
                    sb.append(",,,");
                } else {
                    sb.append(formatCsvDouble(ms.getMean())).append(',')
                            .append(formatCsvDouble(ms.getStdDev())).append(',')
                            .append(formatCsvDouble(ms.getMin())).append(',')
                            .append(formatCsvDouble(ms.getMax()));
                }
                sb.append("\r\n");
            }
        }
        return sb.toString();
    }

    /**
     * Serializes a {@link ParameterSweepReport} to indented JSON.
     */
    public static String toJson(ParameterSweepReport report) {
        if (report == null) {
            throw new IllegalArgumentException("ParameterSweepReport must not be null");
        }
        try {
            return OBJECT_MAPPER.writeValueAsString(report);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize ParameterSweepReport to JSON", e);
        }
    }

    /**
     * Deserializes a {@link ParameterSweepReport} from JSON.
     */
    public static ParameterSweepReport sweepFromJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            throw new IllegalArgumentException("ParameterSweepReport JSON must not be null or blank");
        }
        try {
            return OBJECT_MAPPER.readValue(json, ParameterSweepReport.class);
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to deserialize ParameterSweepReport: " + e.getMessage(), e);
        }
    }

    public static void exportMarkdown(AggregatedBenchmarkReport report, Path path) throws IOException {
        writeUtf8(path, toMarkdown(report));
    }

    public static void exportCsv(AggregatedBenchmarkReport report, Path path) throws IOException {
        writeUtf8(path, toCsv(report));
    }

    public static void exportJson(AggregatedBenchmarkReport report, Path path) throws IOException {
        writeUtf8(path, toJson(report));
    }

    public static void exportMarkdown(ParameterSweepReport report, MetricKey metric, Path path) throws IOException {
        writeUtf8(path, toMarkdown(report, metric));
    }

    public static void exportCsv(ParameterSweepReport report, Path path) throws IOException {
        writeUtf8(path, toCsv(report));
    }

    public static void exportCsv(ParameterSweepReport report, MetricKey metric, Path path) throws IOException {
        writeUtf8(path, toCsv(report, metric));
    }

    public static void exportJson(ParameterSweepReport report, Path path) throws IOException {
        writeUtf8(path, toJson(report));
    }

    private static void appendMetricCsvCols(StringBuilder sb, MetricSummary ms) {
        if (ms == null || ms.getSampleCount() <= 0) {
            sb.append(",,");
        } else {
            sb.append(',').append(formatCsvDouble(ms.getMean()))
                    .append(',').append(formatCsvDouble(ms.getStdDev()));
        }
    }

    private static String formatMdMeanStd(MetricKey key, MetricSummary ms) {
        if (ms == null || ms.getSampleCount() <= 0) {
            return "N/A";
        }
        double scale = key.isPercentage() ? 100.0 : 1.0;
        double mean = ms.getMean() * scale;
        double std = ms.getStdDev() * scale;
        if (key == MetricKey.WORKLOAD_GINI
                || key == MetricKey.WORKLOAD_STD_DEV
                || key == MetricKey.TRUTH_MAE
                || key == MetricKey.MAX_TRUTHFULNESS_REGRET) {
            return String.format(Locale.US, "%.4f ± %.4f", mean, std);
        }
        return String.format(Locale.US, "%.2f ± %.2f", mean, std);
    }

    private static String formatCsvDouble(double value) {
        return String.format(Locale.US, "%.6f", value);
    }

    private static String safeText(String value) {
        return value == null ? "" : value;
    }

    private static String escapeMarkdownCell(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("|", "\\|").replace("\r", " ").replace("\n", " ");
    }

    private static String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        boolean needsQuotes = value.indexOf(',') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0
                || value.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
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
