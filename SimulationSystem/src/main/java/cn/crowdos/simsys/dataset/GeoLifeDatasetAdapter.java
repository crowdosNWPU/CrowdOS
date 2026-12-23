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
package cn.crowdos.simsys.dataset;

import cn.crowdos.simsys.dataset.DatasetAdapterSupport.GeoProjection;
import cn.crowdos.simsys.dataset.DatasetAdapterSupport.ProjectedPoint;
import cn.crowdos.simsys.dataset.DatasetAdapterSupport.SpatialCluster;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SimulatedParticipantSpec;
import cn.crowdos.simsys.scenario.SimulatedTaskSpec;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;

/**
 * Real-world dataset adapter for Microsoft Research GeoLife GPS trajectories.
 *
 * <p>Supports:</p>
 * <ul>
 *   <li>Standard GeoLife {@code .plt} format (6-line header + {@code lat,lon,0,alt,days,date,time})
 *       with optional {@code # user=<id>} multi-user section markers;</li>
 *   <li>A directory containing one or more {@code .plt} files (including nested {@code <user>/Trajectory/*.plt}
 *       trees);</li>
 *   <li>Aggregated GeoLife CSV format ({@code user_id,lat,lon,timestamp}).</li>
 * </ul>
 */
public class GeoLifeDatasetAdapter implements RealDatasetAdapter {

    private static final List<String> SKILL_POOL = Collections.unmodifiableList(
            Arrays.asList("gps", "camera", "noise", "wifi", "air")
    );

    private static final class RawPoint {
        final String userId;
        final double lat;
        final double lon;
        final long timestamp;

        RawPoint(String userId, double lat, double lon, long timestamp) {
            this.userId = userId;
            this.lat = lat;
            this.lon = lon;
            this.timestamp = timestamp;
        }
    }

    @Override
    public DatasetFormat getFormat() {
        return DatasetFormat.GEOLIFE;
    }

    @Override
    public ScenarioSpec load(Path inputPath, DatasetImportOptions options) throws IOException {
        if (inputPath == null) {
            throw new IllegalArgumentException("inputPath must not be null");
        }
        if (!Files.exists(inputPath)) {
            throw new IOException("GeoLife dataset path does not exist: " + inputPath);
        }
        DatasetImportOptions resolved = DatasetAdapterSupport.resolveOptions(options);
        if (Files.isDirectory(inputPath)) {
            List<Path> pltFiles = collectDirectoryFiles(inputPath);
            if (pltFiles.isEmpty()) {
                throw new IllegalArgumentException("No .plt or .csv files found in GeoLife directory: " + inputPath);
            }
            List<RawPoint> allPoints = new ArrayList<>();
            long order = 0L;
            for (Path file : pltFiles) {
                String defaultUserId = deriveUserIdFromPath(inputPath, file);
                String content = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
                List<RawPoint> filePoints = parseRawPoints(content, defaultUserId, order);
                order += filePoints.size();
                allPoints.addAll(filePoints);
            }
            String defaultName = inputPath.getFileName() == null ? "geolife-scenario" : inputPath.getFileName().toString();
            return buildScenario(allPoints, resolved, defaultName);
        }

        String content = new String(Files.readAllBytes(inputPath), StandardCharsets.UTF_8);
        String defaultName = stripExtension(inputPath.getFileName() == null ? "geolife-scenario" : inputPath.getFileName().toString());
        List<RawPoint> points = parseRawPoints(content, "geolife_u1", 0L);
        return buildScenario(points, resolved, defaultName);
    }

    @Override
    public ScenarioSpec parse(String rawContent, DatasetImportOptions options) {
        if (rawContent == null || rawContent.trim().isEmpty()) {
            throw new IllegalArgumentException("GeoLife rawContent must not be null or blank");
        }
        DatasetImportOptions resolved = DatasetAdapterSupport.resolveOptions(options);
        List<RawPoint> points = parseRawPoints(rawContent, "geolife_u1", 0L);
        return buildScenario(points, resolved, "geolife-scenario");
    }

    private static List<Path> collectDirectoryFiles(Path root) throws IOException {
        List<Path> pltFiles = new ArrayList<>();
        List<Path> csvFiles = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(Files::isRegularFile).forEach(path -> {
                String lower = path.getFileName().toString().toLowerCase(Locale.ROOT);
                if (lower.endsWith(".plt")) {
                    pltFiles.add(path);
                } else if (lower.endsWith(".csv")) {
                    csvFiles.add(path);
                }
            });
        }
        List<Path> chosen = pltFiles.isEmpty() ? csvFiles : pltFiles;
        Collections.sort(chosen, new Comparator<Path>() {
            @Override
            public int compare(Path a, Path b) {
                return a.toString().compareTo(b.toString());
            }
        });
        return chosen;
    }

    private static String deriveUserIdFromPath(Path root, Path file) {
        Path rel = root.relativize(file);
        if (rel.getNameCount() >= 2) {
            String first = rel.getName(0).toString();
            if (!"trajectory".equalsIgnoreCase(first)) {
                return "u_" + first;
            }
        }
        return "u_" + stripExtension(file.getFileName().toString());
    }

    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private static List<RawPoint> parseRawPoints(String rawContent, String defaultUserId, long startingOrder) {
        String normalized = DatasetAdapterSupport.stripBom(rawContent);
        String[] lines = normalized.split("\\r?\\n");
        if (looksLikeAggregatedCsv(lines)) {
            return parseAggregatedCsv(lines, startingOrder);
        }
        return parsePltLines(lines, defaultUserId, startingOrder);
    }

    private static boolean looksLikeAggregatedCsv(String[] lines) {
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.toLowerCase(Locale.ROOT).startsWith("geolife trajectory")) {
                return false;
            }
            List<String> cols = DatasetAdapterSupport.splitDelimitedLine(trimmed, ',');
            Map<String, Integer> headers = DatasetAdapterSupport.buildHeaderIndex(cols);
            int userCol = DatasetAdapterSupport.findColumn(headers, "userid", "user", "id", "participantid");
            int latCol = DatasetAdapterSupport.findColumn(headers, "lat", "latitude");
            int lonCol = DatasetAdapterSupport.findColumn(headers, "lon", "lng", "longitude");
            return userCol >= 0 && latCol >= 0 && lonCol >= 0;
        }
        return false;
    }

    private static List<RawPoint> parseAggregatedCsv(String[] lines, long startingOrder) {
        List<RawPoint> points = new ArrayList<>();
        Map<String, Integer> headerIndex = null;
        int userCol = -1;
        int latCol = -1;
        int lonCol = -1;
        int tsCol = -1;
        long order = startingOrder;

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            List<String> cols = DatasetAdapterSupport.splitDelimitedLine(trimmed, ',');
            if (headerIndex == null) {
                headerIndex = DatasetAdapterSupport.buildHeaderIndex(cols);
                userCol = DatasetAdapterSupport.findColumn(headerIndex, "userid", "user", "id", "participantid");
                latCol = DatasetAdapterSupport.findColumn(headerIndex, "lat", "latitude");
                lonCol = DatasetAdapterSupport.findColumn(headerIndex, "lon", "lng", "longitude");
                tsCol = DatasetAdapterSupport.findColumn(headerIndex, "timestamp", "time", "datetime", "date");
                continue;
            }
            String userId = DatasetAdapterSupport.getCell(cols, userCol);
            Double lat = DatasetAdapterSupport.tryParseDouble(DatasetAdapterSupport.getCell(cols, latCol));
            Double lon = DatasetAdapterSupport.tryParseDouble(DatasetAdapterSupport.getCell(cols, lonCol));
            if (userId.isEmpty() || lat == null || lon == null || !DatasetAdapterSupport.isValidLatLon(lat.doubleValue(), lon.doubleValue())) {
                continue;
            }
            String tsRaw = DatasetAdapterSupport.getCell(cols, tsCol);
            long ts = DatasetAdapterSupport.parseTimestampMillis(tsRaw, order++);
            points.add(new RawPoint(userId, lat.doubleValue(), lon.doubleValue(), ts));
        }
        return points;
    }

    private static List<RawPoint> parsePltLines(String[] lines, String defaultUserId, long startingOrder) {
        List<RawPoint> points = new ArrayList<>();
        String currentUser = (defaultUserId == null || defaultUserId.trim().isEmpty()) ? "geolife_u1" : defaultUserId.trim();
        long order = startingOrder;

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.startsWith("#")) {
                String markerUser = extractUserMarker(trimmed);
                if (markerUser != null) {
                    currentUser = markerUser;
                }
                continue;
            }
            // Skip standard GeoLife 6-line header lines
            if (isPltHeaderLine(trimmed)) {
                continue;
            }
            List<String> cols = DatasetAdapterSupport.splitDelimitedLine(trimmed, ',');
            if (cols.size() < 5) {
                continue;
            }
            Double lat = DatasetAdapterSupport.tryParseDouble(cols.get(0));
            Double lon = DatasetAdapterSupport.tryParseDouble(cols.get(1));
            if (lat == null || lon == null || !DatasetAdapterSupport.isValidLatLon(lat.doubleValue(), lon.doubleValue())) {
                continue;
            }
            String tsText = "";
            if (cols.size() >= 7 && !cols.get(5).isEmpty() && !cols.get(6).isEmpty()) {
                tsText = cols.get(5) + " " + cols.get(6);
            } else if (cols.size() >= 6 && !cols.get(5).isEmpty()) {
                tsText = cols.get(5);
            } else {
                tsText = cols.get(4);
            }
            long ts = DatasetAdapterSupport.parseTimestampMillis(tsText, order++);
            points.add(new RawPoint(currentUser, lat.doubleValue(), lon.doubleValue(), ts));
        }
        return points;
    }

    private static String extractUserMarker(String commentLine) {
        String body = commentLine.substring(1).trim();
        String lower = body.toLowerCase(Locale.ROOT);
        int idx = lower.indexOf("user=");
        int sepLen = 5;
        if (idx < 0) {
            idx = lower.indexOf("user:");
        }
        if (idx < 0) {
            return null;
        }
        String value = body.substring(idx + sepLen).trim();
        // Take first token before whitespace or comma/semicolon
        int end = value.length();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isWhitespace(c) || c == ',' || c == ';') {
                end = i;
                break;
            }
        }
        String extracted = value.substring(0, end).trim();
        return extracted.isEmpty() ? null : extracted;
    }

    private static boolean isPltHeaderLine(String trimmed) {
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (lower.startsWith("geolife trajectory")
                || lower.startsWith("wgs 84")
                || lower.startsWith("altitude is in")
                || lower.startsWith("reserved")) {
            return true;
        }
        // Standard line 5: "0,2,255,My Track,0,0,2,8421376"
        if (lower.contains("my track")) {
            return true;
        }
        // Standard line 6: single integer (often "0")
        return trimmed.indexOf(',') < 0;
    }

    private static ScenarioSpec buildScenario(
            List<RawPoint> rawPoints,
            DatasetImportOptions options,
            String defaultScenarioName) {
        if (rawPoints.isEmpty()) {
            throw new IllegalArgumentException("GeoLife dataset contains no valid GPS trajectory points");
        }

        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;
        double minLon = Double.POSITIVE_INFINITY;
        double maxLon = Double.NEGATIVE_INFINITY;
        long minTs = Long.MAX_VALUE;
        long maxTs = Long.MIN_VALUE;

        Map<String, List<RawPoint>> pointsByUser = new LinkedHashMap<>();
        for (RawPoint pt : rawPoints) {
            if (pt.lat < minLat) minLat = pt.lat;
            if (pt.lat > maxLat) maxLat = pt.lat;
            if (pt.lon < minLon) minLon = pt.lon;
            if (pt.lon > maxLon) maxLon = pt.lon;
            if (pt.timestamp < minTs) minTs = pt.timestamp;
            if (pt.timestamp > maxTs) maxTs = pt.timestamp;

            List<RawPoint> list = pointsByUser.get(pt.userId);
            if (list == null) {
                list = new ArrayList<>();
                pointsByUser.put(pt.userId, list);
            }
            list.add(pt);
        }

        GeoProjection projection = new GeoProjection(
                minLat, maxLat, minLon, maxLon, options.getAreaWidth(), options.getAreaHeight()
        );

        // Sort user trajectories chronologically and extract stay/hotspot candidates
        List<String> userIds = new ArrayList<>(pointsByUser.keySet());
        if (userIds.size() > options.getMaxParticipants()) {
            userIds = new ArrayList<>(userIds.subList(0, options.getMaxParticipants()));
        }

        Random rng = new Random(options.getSeed());
        List<SimulatedParticipantSpec> participants = new ArrayList<>(userIds.size());
        List<ProjectedPoint> stayCandidates = new ArrayList<>();
        List<ProjectedPoint> allProjected = new ArrayList<>(rawPoints.size());

        for (int i = 0; i < userIds.size(); i++) {
            String uid = userIds.get(i);
            List<RawPoint> trace = new ArrayList<>(pointsByUser.get(uid));
            Collections.sort(trace, new Comparator<RawPoint>() {
                @Override
                public int compare(RawPoint a, RawPoint b) {
                    return Long.compare(a.timestamp, b.timestamp);
                }
            });

            RawPoint first = trace.get(0);
            double[] startCoord = projection.project(first.lat, first.lon);
            int arrivalSlot = DatasetAdapterSupport.mapTimeSlot(first.timestamp, minTs, maxTs, options.getTimeSlots());
            List<String> skills = DatasetAdapterSupport.sampleDistinctSkills(rng, SKILL_POOL, 2, 3, "gps");
            double reliability = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 0.72, 0.98));
            double bidCost = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 6.0, 22.0));

            participants.add(new SimulatedParticipantSpec(
                    uid,
                    startCoord[0],
                    startCoord[1],
                    skills,
                    reliability,
                    bidCost,
                    arrivalSlot,
                    true
            ));

            // Identify stay points along this trajectory (consecutive points within ~3.5 projected units)
            double[] prev = null;
            for (RawPoint pt : trace) {
                double[] xy = projection.project(pt.lat, pt.lon);
                ProjectedPoint proj = new ProjectedPoint(xy[0], xy[1], pt.timestamp);
                allProjected.add(proj);
                if (prev != null && Math.hypot(xy[0] - prev[0], xy[1] - prev[1]) <= 4.5) {
                    stayCandidates.add(proj);
                }
                prev = xy;
            }
        }

        // Ensure at least one participant arrives at slot 0 for slot-0 task feasibility
        if (!participants.isEmpty()) {
            boolean hasSlotZero = false;
            for (SimulatedParticipantSpec p : participants) {
                if (p.getArrivalSlot() == 0) {
                    hasSlotZero = true;
                    break;
                }
            }
            if (!hasSlotZero) {
                SimulatedParticipantSpec firstP = participants.get(0);
                participants.set(0, new SimulatedParticipantSpec(
                        firstP.getId(), firstP.getX(), firstP.getY(), firstP.getSkills(),
                        firstP.getReliability(), firstP.getBidCost(), 0, firstP.isAvailable()
                ));
            }
        }

        List<ProjectedPoint> clusterInput = stayCandidates.size() >= Math.min(4, options.getMaxTasks())
                ? stayCandidates
                : allProjected;
        List<SpatialCluster> hotspots = DatasetAdapterSupport.clusterHotspots(
                clusterInput, options.getMaxTasks(), options.getAreaWidth(), options.getAreaHeight()
        );

        List<SimulatedTaskSpec> tasks = new ArrayList<>(hotspots.size());
        for (int i = 0; i < hotspots.size(); i++) {
            SpatialCluster cluster = hotspots.get(i);
            int arrivalSlot = DatasetAdapterSupport.mapTimeSlot(
                    cluster.minTimestamp, minTs, maxTs, options.getTimeSlots()
            );
            int deadlineSlot = options.getTimeSlots() - 1;
            List<String> reqSkills = DatasetAdapterSupport.sampleDistinctSkills(rng, SKILL_POOL, 1, 2, null);
            double maxBudget = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 22.0, 38.0));
            double trueValue = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 20.0, 80.0));

            tasks.add(new SimulatedTaskSpec(
                    "GL_T" + (i + 1),
                    DatasetAdapterSupport.round4(cluster.centroidX()),
                    DatasetAdapterSupport.round4(cluster.centroidY()),
                    DatasetAdapterSupport.round4(options.getTaskRadius()),
                    reqSkills,
                    null,
                    Double.valueOf(maxBudget),
                    Collections.<String>emptyList(),
                    arrivalSlot,
                    deadlineSlot,
                    Double.valueOf(trueValue)
            ));
        }

        String scenarioName = (options.getScenarioName() == null || options.getScenarioName().trim().isEmpty())
                ? defaultScenarioName
                : options.getScenarioName().trim();
        Map<String, Object> metadata = projection.toMetadata(DatasetFormat.GEOLIFE, rawPoints.size());
        metadata.put("rawUserCount", Integer.valueOf(pointsByUser.size()));
        metadata.put("stayPointCount", Integer.valueOf(stayCandidates.size()));

        return new ScenarioSpec(
                scenarioName,
                "Real-world GeoLife GPS trajectory scenario (" + participants.size()
                        + " participants, " + tasks.size() + " stay-point hotspot tasks)",
                options.getSeed(),
                options.getTimeSlots(),
                options.getAreaWidth(),
                options.getAreaHeight(),
                participants,
                tasks,
                metadata
        );
    }
}
