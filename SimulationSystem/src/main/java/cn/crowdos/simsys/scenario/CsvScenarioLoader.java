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
package cn.crowdos.simsys.scenario;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Loads (and optionally exports) {@link ScenarioSpec} definitions from standard UTF-8 CSV files
 * (a participants CSV and a tasks CSV).
 *
 * <p>Supported participants CSV headers (case-insensitive, camelCase or snake_case):
 * {@code id,x,y,skills,reliability,bidCost,arrivalSlot,available}.</p>
 *
 * <p>Supported tasks CSV headers (case-insensitive, camelCase or snake_case):
 * {@code id,x,y,radius,requiredSkills,minReliability,maxBudget,dependencyTaskIds,arrivalSlot,deadlineSlot,trueValue}.</p>
 *
 * <p>Multi-valued list columns ({@code skills}, {@code requiredSkills}, {@code dependencyTaskIds})
 * accept semicolon ({@code ;}) or pipe ({@code |}) separators.</p>
 */
public final class CsvScenarioLoader {

    private static final double DEFAULT_TASK_RADIUS = 50.0;

    private CsvScenarioLoader() {
    }

    /**
     * Loads a {@link ScenarioSpec} from participants and tasks CSV files.
     *
     * @param participantsCsv path to participants CSV
     * @param tasksCsv        path to tasks CSV
     * @return validated {@link ScenarioSpec}
     * @throws IOException if file reading fails
     */
    public static ScenarioSpec load(Path participantsCsv, Path tasksCsv) throws IOException {
        return load(participantsCsv, tasksCsv, "csv-scenario");
    }

    /**
     * Loads a named {@link ScenarioSpec} from participants and tasks CSV files.
     *
     * @param participantsCsv path to participants CSV
     * @param tasksCsv        path to tasks CSV
     * @param scenarioName    name assigned to the loaded scenario
     * @return validated {@link ScenarioSpec}
     * @throws IOException if file reading fails
     */
    public static ScenarioSpec load(Path participantsCsv, Path tasksCsv, String scenarioName) throws IOException {
        List<SimulatedParticipantSpec> participants = loadParticipants(participantsCsv);
        List<SimulatedTaskSpec> tasks = loadTasks(tasksCsv);
        return assembleScenario(scenarioName, participants, tasks);
    }

    /**
     * Loads participant specifications from a CSV file.
     *
     * @param participantsCsv path to participants CSV
     * @return list of {@link SimulatedParticipantSpec}
     * @throws IOException if file reading fails
     */
    public static List<SimulatedParticipantSpec> loadParticipants(Path participantsCsv) throws IOException {
        if (participantsCsv == null) {
            throw new IllegalArgumentException("participantsCsv path must not be null");
        }
        String content = new String(Files.readAllBytes(participantsCsv), StandardCharsets.UTF_8);
        return parseParticipants(content);
    }

    /**
     * Loads task specifications from a CSV file.
     *
     * @param tasksCsv path to tasks CSV
     * @return list of {@link SimulatedTaskSpec}
     * @throws IOException if file reading fails
     */
    public static List<SimulatedTaskSpec> loadTasks(Path tasksCsv) throws IOException {
        if (tasksCsv == null) {
            throw new IllegalArgumentException("tasksCsv path must not be null");
        }
        String content = new String(Files.readAllBytes(tasksCsv), StandardCharsets.UTF_8);
        return parseTasks(content);
    }

    /**
     * Parses participant specifications from raw CSV text.
     *
     * @param csvContent UTF-8 CSV content
     * @return list of {@link SimulatedParticipantSpec}
     */
    public static List<SimulatedParticipantSpec> parseParticipants(String csvContent) {
        List<List<String>> rows = parseCsvRows(csvContent);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("Participants CSV is empty");
        }
        Map<String, Integer> headerIndex = buildHeaderIndex(rows.get(0));
        int idCol = requireColumn(headerIndex, "id");
        int xCol = requireColumn(headerIndex, "x", "lon", "longitude");
        int yCol = requireColumn(headerIndex, "y", "lat", "latitude");
        int skillsCol = findColumn(headerIndex, "skills");
        int relCol = findColumn(headerIndex, "reliability");
        int costCol = findColumn(headerIndex, "bidcost", "cost");
        int arrivalCol = findColumn(headerIndex, "arrivalslot", "arrival");
        int availableCol = findColumn(headerIndex, "available");

        List<SimulatedParticipantSpec> result = new ArrayList<>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            String id = getCell(row, idCol);
            double x = parseRequiredDouble(getCell(row, xCol), "x", r + 1);
            double y = parseRequiredDouble(getCell(row, yCol), "y", r + 1);
            List<String> skills = parseListCell(getCell(row, skillsCol));
            double reliability = parseOptionalDouble(getCell(row, relCol), 1.0, "reliability", r + 1);
            double bidCost = parseOptionalDouble(getCell(row, costCol), 0.0, "bidCost", r + 1);
            int arrivalSlot = parseOptionalInt(getCell(row, arrivalCol), 0, "arrivalSlot", r + 1);
            boolean available = parseOptionalBoolean(getCell(row, availableCol), true);

            result.add(new SimulatedParticipantSpec(
                    id, x, y, skills, reliability, bidCost, arrivalSlot, available
            ));
        }
        return result;
    }

    /**
     * Parses task specifications from raw CSV text.
     *
     * @param csvContent UTF-8 CSV content
     * @return list of {@link SimulatedTaskSpec}
     */
    public static List<SimulatedTaskSpec> parseTasks(String csvContent) {
        List<List<String>> rows = parseCsvRows(csvContent);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException("Tasks CSV is empty");
        }
        Map<String, Integer> headerIndex = buildHeaderIndex(rows.get(0));
        int idCol = requireColumn(headerIndex, "id");
        int xCol = requireColumn(headerIndex, "x", "lon", "longitude");
        int yCol = requireColumn(headerIndex, "y", "lat", "latitude");
        int radiusCol = findColumn(headerIndex, "radius");
        int reqSkillsCol = findColumn(headerIndex, "requiredskills", "skills");
        int minRelCol = findColumn(headerIndex, "minreliability");
        int maxBudgetCol = findColumn(headerIndex, "maxbudget", "budget");
        int depsCol = findColumn(headerIndex, "dependencytaskids", "dependencies", "deps");
        int arrivalCol = findColumn(headerIndex, "arrivalslot", "arrival");
        int deadlineCol = findColumn(headerIndex, "deadlineslot", "deadline");
        int trueValCol = findColumn(headerIndex, "truevalue", "groundtruth");

        List<SimulatedTaskSpec> result = new ArrayList<>();
        for (int r = 1; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            String id = getCell(row, idCol);
            double x = parseRequiredDouble(getCell(row, xCol), "x", r + 1);
            double y = parseRequiredDouble(getCell(row, yCol), "y", r + 1);
            double radius = parseOptionalDouble(getCell(row, radiusCol), DEFAULT_TASK_RADIUS, "radius", r + 1);
            List<String> requiredSkills = parseListCell(getCell(row, reqSkillsCol));
            Double minReliability = parseNullableDouble(getCell(row, minRelCol), "minReliability", r + 1);
            Double maxBudget = parseNullableDouble(getCell(row, maxBudgetCol), "maxBudget", r + 1);
            List<String> dependencies = parseListCell(getCell(row, depsCol));
            int arrivalSlot = parseOptionalInt(getCell(row, arrivalCol), 0, "arrivalSlot", r + 1);
            int deadlineSlot = parseOptionalInt(getCell(row, deadlineCol), arrivalSlot, "deadlineSlot", r + 1);
            Double trueValue = parseNullableDouble(getCell(row, trueValCol), "trueValue", r + 1);

            result.add(new SimulatedTaskSpec(
                    id, x, y, radius, requiredSkills, minReliability, maxBudget,
                    dependencies, arrivalSlot, deadlineSlot, trueValue
            ));
        }
        return result;
    }

    /**
     * Exports a {@link ScenarioSpec} to participants and tasks CSV files.
     *
     * @param spec            scenario specification
     * @param participantsCsv destination participants CSV path
     * @param tasksCsv        destination tasks CSV path
     * @throws IOException if writing fails
     */
    public static void exportScenario(ScenarioSpec spec, Path participantsCsv, Path tasksCsv) throws IOException {
        if (spec == null) {
            throw new IllegalArgumentException("ScenarioSpec must not be null");
        }
        spec.validate();
        writeParticipants(spec.getParticipants(), participantsCsv);
        writeTasks(spec.getTasks(), tasksCsv);
    }

    /**
     * Writes participant specifications to a UTF-8 CSV file.
     *
     * @param participants participant list
     * @param path         output file path
     * @throws IOException if writing fails
     */
    public static void writeParticipants(List<SimulatedParticipantSpec> participants, Path path) throws IOException {
        if (path == null) {
            throw new IllegalArgumentException("Output path must not be null");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("id,x,y,skills,reliability,bidCost,arrivalSlot,available\n");
        if (participants != null) {
            for (SimulatedParticipantSpec p : participants) {
                sb.append(escapeCsv(p.getId())).append(',')
                        .append(formatNumber(p.getX())).append(',')
                        .append(formatNumber(p.getY())).append(',')
                        .append(escapeCsv(joinList(p.getSkills()))).append(',')
                        .append(formatNumber(p.getReliability())).append(',')
                        .append(formatNumber(p.getBidCost())).append(',')
                        .append(p.getArrivalSlot()).append(',')
                        .append(p.isAvailable()).append('\n');
            }
        }
        writeUtf8(path, sb.toString());
    }

    /**
     * Writes task specifications to a UTF-8 CSV file.
     *
     * @param tasks task list
     * @param path  output file path
     * @throws IOException if writing fails
     */
    public static void writeTasks(List<SimulatedTaskSpec> tasks, Path path) throws IOException {
        if (path == null) {
            throw new IllegalArgumentException("Output path must not be null");
        }
        StringBuilder sb = new StringBuilder();
        sb.append("id,x,y,radius,requiredSkills,minReliability,maxBudget,dependencyTaskIds,arrivalSlot,deadlineSlot,trueValue\n");
        if (tasks != null) {
            for (SimulatedTaskSpec t : tasks) {
                sb.append(escapeCsv(t.getId())).append(',')
                        .append(formatNumber(t.getX())).append(',')
                        .append(formatNumber(t.getY())).append(',')
                        .append(formatNumber(t.getRadius())).append(',')
                        .append(escapeCsv(joinList(t.getRequiredSkills()))).append(',')
                        .append(t.getMinReliability() == null ? "" : formatNumber(t.getMinReliability().doubleValue())).append(',')
                        .append(t.getMaxBudget() == null ? "" : formatNumber(t.getMaxBudget().doubleValue())).append(',')
                        .append(escapeCsv(joinList(t.getDependencyTaskIds()))).append(',')
                        .append(t.getArrivalSlot()).append(',')
                        .append(t.getDeadlineSlot()).append(',')
                        .append(t.getTrueValue() == null ? "" : formatNumber(t.getTrueValue().doubleValue())).append('\n');
            }
        }
        writeUtf8(path, sb.toString());
    }

    private static ScenarioSpec assembleScenario(
            String scenarioName,
            List<SimulatedParticipantSpec> participants,
            List<SimulatedTaskSpec> tasks) {
        double maxX = 100.0;
        double maxY = 100.0;
        int maxSlot = 0;

        for (SimulatedParticipantSpec p : participants) {
            if (p.getX() > maxX) {
                maxX = p.getX();
            }
            if (p.getY() > maxY) {
                maxY = p.getY();
            }
            if (p.getArrivalSlot() > maxSlot) {
                maxSlot = p.getArrivalSlot();
            }
        }
        for (SimulatedTaskSpec t : tasks) {
            if (t.getX() > maxX) {
                maxX = t.getX();
            }
            if (t.getY() > maxY) {
                maxY = t.getY();
            }
            if (t.getDeadlineSlot() > maxSlot) {
                maxSlot = t.getDeadlineSlot();
            }
        }

        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("source", "CSV");
        return new ScenarioSpec(
                scenarioName,
                "Scenario loaded from CSV files",
                0L,
                maxSlot + 1,
                maxX,
                maxY,
                participants,
                tasks,
                metadata
        );
    }

    private static void writeUtf8(Path path, String content) throws IOException {
        Path parent = path.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static List<List<String>> parseCsvRows(String content) {
        if (content == null) {
            return Collections.emptyList();
        }
        String normalized = content;
        if (!normalized.isEmpty() && normalized.charAt(0) == '\uFEFF') {
            normalized = normalized.substring(1);
        }
        List<List<String>> rows = new ArrayList<>();
        String[] lines = normalized.split("\\r?\\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            rows.add(parseCsvLine(line));
        }
        return rows;
    }

    private static List<String> parseCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        int len = line.length();
        for (int i = 0; i < len; i++) {
            char ch = line.charAt(i);
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(ch);
                }
            } else {
                if (ch == '"') {
                    inQuotes = true;
                } else if (ch == ',') {
                    fields.add(current.toString().trim());
                    current.setLength(0);
                } else {
                    current.append(ch);
                }
            }
        }
        fields.add(current.toString().trim());
        return fields;
    }

    private static Map<String, Integer> buildHeaderIndex(List<String> headers) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            String key = normalizeHeader(headers.get(i));
            if (!key.isEmpty()) {
                map.put(key, Integer.valueOf(i));
            }
        }
        return map;
    }

    private static String normalizeHeader(String header) {
        if (header == null) {
            return "";
        }
        return header.trim().toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
    }

    private static int requireColumn(Map<String, Integer> headerIndex, String... aliases) {
        int col = findColumn(headerIndex, aliases);
        if (col < 0) {
            throw new IllegalArgumentException("Missing required CSV column: " + aliases[0]);
        }
        return col;
    }

    private static int findColumn(Map<String, Integer> headerIndex, String... aliases) {
        for (String alias : aliases) {
            Integer idx = headerIndex.get(alias);
            if (idx != null) {
                return idx.intValue();
            }
        }
        return -1;
    }

    private static String getCell(List<String> row, int col) {
        if (col < 0 || col >= row.size()) {
            return "";
        }
        return row.get(col).trim();
    }

    private static List<String> parseListCell(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String[] parts = raw.split("[;|]");
        List<String> items = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                items.add(trimmed);
            }
        }
        return items;
    }

    private static double parseRequiredDouble(String raw, String field, int lineNumber) {
        if (raw == null || raw.isEmpty()) {
            throw new IllegalArgumentException("Missing numeric field '" + field + "' at CSV row " + lineNumber);
        }
        try {
            return Double.parseDouble(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "Invalid numeric value for '" + field + "' at CSV row " + lineNumber + ": " + raw, e
            );
        }
    }

    private static double parseOptionalDouble(String raw, double defaultValue, String field, int lineNumber) {
        if (raw == null || raw.isEmpty()) {
            return defaultValue;
        }
        return parseRequiredDouble(raw, field, lineNumber);
    }

    private static Double parseNullableDouble(String raw, String field, int lineNumber) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        return Double.valueOf(parseRequiredDouble(raw, field, lineNumber));
    }

    private static int parseOptionalInt(String raw, int defaultValue, String field, int lineNumber) {
        if (raw == null || raw.isEmpty()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    "Invalid integer value for '" + field + "' at CSV row " + lineNumber + ": " + raw, e
            );
        }
    }

    private static boolean parseOptionalBoolean(String raw, boolean defaultValue) {
        if (raw == null || raw.isEmpty()) {
            return defaultValue;
        }
        if ("true".equalsIgnoreCase(raw) || "1".equals(raw) || "yes".equalsIgnoreCase(raw)) {
            return true;
        }
        if ("false".equalsIgnoreCase(raw) || "0".equals(raw) || "no".equalsIgnoreCase(raw)) {
            return false;
        }
        throw new IllegalArgumentException("Invalid boolean value in CSV: " + raw);
    }

    private static String joinList(List<String> items) {
        if (items == null || items.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(';');
            }
            sb.append(items.get(i));
        }
        return sb.toString();
    }

    private static String formatNumber(double value) {
        if (Double.compare(value, Math.rint(value)) == 0 && Math.abs(value) < 1e12) {
            return String.format(Locale.US, "%.1f", value);
        }
        return Double.toString(value);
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
}
