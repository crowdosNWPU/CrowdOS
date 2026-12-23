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
package cn.crowdos.simsys.benchmark;

import cn.crowdos.simsys.engine.SimulationResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Exports {@link BenchmarkReport} objects into paper-ready Markdown tables, RFC-4180 CSV,
 * and Jackson-formatted JSON.
 */
public final class ReportExporter {

    private static final ObjectMapper OBJECT_MAPPER = createObjectMapper();

    private static final String CSV_HEADER =
            "algorithm_name,paper_venue,total_tasks,assigned_tasks,completed_tasks,"
                    + "assignment_rate,completion_rate,total_travel_distance,avg_travel_distance,"
                    + "total_cost,runtime_millis,workload_std_dev,workload_gini,truth_mae";

    private ReportExporter() {
    }

    private static ObjectMapper createObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        return mapper;
    }

    /**
     * Renders a {@link BenchmarkReport} as a paper-ready Markdown comparison table with summary metadata.
     *
     * @param report benchmark report
     * @return Markdown document string
     */
    public static String toMarkdown(BenchmarkReport report) {
        if (report == null) {
            throw new IllegalArgumentException("BenchmarkReport must not be null");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("# CrowdOS Benchmark Report: ")
                .append(safeText(report.getScenarioName()))
                .append('\n');
        if (report.getScenarioDescription() != null && !report.getScenarioDescription().trim().isEmpty()) {
            sb.append('\n').append("> ").append(report.getScenarioDescription().trim()).append('\n');
        }
        sb.append('\n');
        sb.append("- **Participants**: ").append(report.getParticipantCount())
                .append(" | **Tasks**: ").append(report.getTaskCount())
                .append(" | **Time Slots**: ").append(report.getTimeSlots())
                .append(" | **Seed**: ").append(report.getSeed())
                .append(" | **Reliability Sim**: ").append(report.isReliabilitySimulationEnabled())
                .append(" | **Noise Injection**: ").append(report.isNoiseInjectionEnabled())
                .append('\n');
        sb.append('\n');

        sb.append("| Algorithm | Venue/Source | Assign Rate | Complete Rate | Total Dist | Avg Dist | Total Cost | Runtime (ms) | Workload StdDev | Workload Gini | Truth MAE |\n");
        sb.append("| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |\n");

        for (SimulationResult r : report.getResults()) {
            sb.append("| ")
                    .append(escapeMarkdownCell(r.getAlgorithmName())).append(" | ")
                    .append(escapeMarkdownCell(r.getPaperVenue())).append(" | ")
                    .append(formatPercent(r.getAssignmentRate())).append(" | ")
                    .append(formatPercent(r.getCompletionRate())).append(" | ")
                    .append(formatFixed2(r.getTotalTravelDistance())).append(" | ")
                    .append(formatFixed2(r.getAvgTravelDistance())).append(" | ")
                    .append(formatFixed2(r.getTotalCost())).append(" | ")
                    .append(formatFixed2(r.getRuntimeMillis())).append(" | ")
                    .append(formatFixed4(r.getWorkloadStdDev())).append(" | ")
                    .append(formatFixed4(r.getWorkloadGini())).append(" | ")
                    .append(r.getTruthMae() == null ? "N/A" : formatFixed4(r.getTruthMae().doubleValue()))
                    .append(" |\n");
        }
        return sb.toString();
    }

    /**
     * Writes a {@link BenchmarkReport} as Markdown to the target file path.
     *
     * @param report benchmark report
     * @param path   output path
     * @throws IOException if writing fails
     */
    public static void exportMarkdown(BenchmarkReport report, Path path) throws IOException {
        writeUtf8(path, toMarkdown(report));
    }

    /**
     * Renders a {@link BenchmarkReport} as RFC-4180 compliant CSV ready for Excel or Python plotting.
     *
     * @param report benchmark report
     * @return CSV document string
     */
    public static String toCsv(BenchmarkReport report) {
        if (report == null) {
            throw new IllegalArgumentException("BenchmarkReport must not be null");
        }
        StringBuilder sb = new StringBuilder();
        sb.append(CSV_HEADER).append("\r\n");
        for (SimulationResult r : report.getResults()) {
            sb.append(escapeCsv(r.getAlgorithmName())).append(',')
                    .append(escapeCsv(r.getPaperVenue())).append(',')
                    .append(r.getTotalTasks()).append(',')
                    .append(r.getAssignedTasks()).append(',')
                    .append(r.getCompletedTasks()).append(',')
                    .append(formatCsvDouble(r.getAssignmentRate())).append(',')
                    .append(formatCsvDouble(r.getCompletionRate())).append(',')
                    .append(formatCsvDouble(r.getTotalTravelDistance())).append(',')
                    .append(formatCsvDouble(r.getAvgTravelDistance())).append(',')
                    .append(formatCsvDouble(r.getTotalCost())).append(',')
                    .append(formatCsvDouble(r.getRuntimeMillis())).append(',')
                    .append(formatCsvDouble(r.getWorkloadStdDev())).append(',')
                    .append(formatCsvDouble(r.getWorkloadGini())).append(',')
                    .append(r.getTruthMae() == null ? "" : formatCsvDouble(r.getTruthMae().doubleValue()))
                    .append("\r\n");
        }
        return sb.toString();
    }

    /**
     * Writes a {@link BenchmarkReport} as RFC-4180 CSV to the target file path.
     *
     * @param report benchmark report
     * @param path   output path
     * @throws IOException if writing fails
     */
    public static void exportCsv(BenchmarkReport report, Path path) throws IOException {
        writeUtf8(path, toCsv(report));
    }

    /**
     * Serializes a {@link BenchmarkReport} to indented JSON via Jackson.
     *
     * @param report benchmark report
     * @return JSON string
     */
    public static String toJson(BenchmarkReport report) {
        if (report == null) {
            throw new IllegalArgumentException("BenchmarkReport must not be null");
        }
        try {
            return OBJECT_MAPPER.writeValueAsString(report);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize BenchmarkReport to JSON", e);
        }
    }

    /**
     * Deserializes a {@link BenchmarkReport} from JSON.
     *
     * @param json JSON string
     * @return deserialized {@link BenchmarkReport}
     */
    public static BenchmarkReport fromJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            throw new IllegalArgumentException("BenchmarkReport JSON must not be null or blank");
        }
        try {
            return OBJECT_MAPPER.readValue(json, BenchmarkReport.class);
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to deserialize BenchmarkReport from JSON: " + e.getMessage(), e);
        }
    }

    /**
     * Writes a {@link BenchmarkReport} as UTF-8 JSON to the target file path.
     *
     * @param report benchmark report
     * @param path   output path
     * @throws IOException if writing fails
     */
    public static void exportJson(BenchmarkReport report, Path path) throws IOException {
        writeUtf8(path, toJson(report));
    }

    /**
     * Reads a {@link BenchmarkReport} from a UTF-8 JSON file.
     *
     * @param path input JSON path
     * @return deserialized {@link BenchmarkReport}
     * @throws IOException if reading fails
     */
    public static BenchmarkReport readJson(Path path) throws IOException {
        if (path == null) {
            throw new IllegalArgumentException("Input path must not be null");
        }
        byte[] bytes = Files.readAllBytes(path);
        return fromJson(new String(bytes, StandardCharsets.UTF_8));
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

    private static String formatPercent(double ratio) {
        return String.format(Locale.US, "%.2f%%", ratio * 100.0);
    }

    private static String formatFixed2(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    private static String formatFixed4(double value) {
        return String.format(Locale.US, "%.4f", value);
    }

    private static String formatCsvDouble(double value) {
        return String.format(Locale.US, "%.6f", value);
    }
}
