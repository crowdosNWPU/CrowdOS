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

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Shared projection, timestamp parsing, CSV/TSV tokenization, and deterministic spatial clustering
 * helpers for {@link RealDatasetAdapter} implementations.
 */
final class DatasetAdapterSupport {

    private static final double METERS_PER_LAT_DEGREE = 111320.0;
    private static final double EDGE_MARGIN_RATIO = 0.05;
    private static final DateTimeFormatter SPACE_DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US);
    private static final DateTimeFormatter SLASH_DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss", Locale.US);
    private static final DateTimeFormatter SPACE_DATE_TIME_MILLIS =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.US);

    private DatasetAdapterSupport() {
    }

    static DatasetImportOptions resolveOptions(DatasetImportOptions options) {
        DatasetImportOptions resolved = options == null ? DatasetImportOptions.defaultOptions() : options;
        resolved.validate();
        return resolved;
    }

    static String stripBom(String raw) {
        if (raw != null && !raw.isEmpty() && raw.charAt(0) == '\uFEFF') {
            return raw.substring(1);
        }
        return raw;
    }

    static List<String> splitDelimitedLine(String line, char delimiter) {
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
                } else if (ch == delimiter) {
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

    static Map<String, Integer> buildHeaderIndex(List<String> headers) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            String key = normalizeHeader(headers.get(i));
            if (!key.isEmpty()) {
                map.put(key, Integer.valueOf(i));
            }
        }
        return map;
    }

    static String normalizeHeader(String header) {
        if (header == null) {
            return "";
        }
        return header.trim().toLowerCase(Locale.ROOT)
                .replace("_", "")
                .replace("-", "")
                .replace(" ", "");
    }

    static int findColumn(Map<String, Integer> headerIndex, String... aliases) {
        for (String alias : aliases) {
            Integer idx = headerIndex.get(alias);
            if (idx != null) {
                return idx.intValue();
            }
        }
        return -1;
    }

    static String getCell(List<String> row, int col) {
        if (col < 0 || col >= row.size()) {
            return "";
        }
        return row.get(col).trim();
    }

    static boolean isValidLatLon(double lat, double lon) {
        return Double.isFinite(lat) && Double.isFinite(lon)
                && lat >= -90.0 && lat <= 90.0
                && lon >= -180.0 && lon <= 180.0;
    }

    static Double tryParseDouble(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            double val = Double.parseDouble(raw.trim());
            return Double.isFinite(val) ? Double.valueOf(val) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Parses common timestamp formats into epoch milliseconds. Falls back to {@code fallbackOrder * 60000L}
     * if unparseable so relative record order is preserved deterministically.
     */
    static long parseTimestampMillis(String raw, long fallbackOrder) {
        if (raw == null || raw.trim().isEmpty()) {
            return fallbackOrder * 60_000L;
        }
        String text = raw.trim();
        // Pure numeric epoch seconds, milliseconds, or GeoLife fractional days
        if (isPlainNumeric(text)) {
            try {
                double num = Double.parseDouble(text);
                if (Double.isFinite(num)) {
                    if (num > 1e11) {
                        return (long) num;
                    }
                    if (num > 1e8) {
                        return (long) (num * 1000.0);
                    }
                    // Fractional days (e.g., GeoLife days since 1899-12-30)
                    return (long) (num * 86_400_000.0);
                }
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        try {
            return Instant.parse(text).toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // try next
        }
        try {
            return OffsetDateTime.parse(text).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // try next
        }
        try {
            return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // try next
        }
        try {
            return LocalDateTime.parse(text, SPACE_DATE_TIME).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // try next
        }
        try {
            return LocalDateTime.parse(text, SPACE_DATE_TIME_MILLIS).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // try next
        }
        try {
            return LocalDateTime.parse(text, SLASH_DATE_TIME).toInstant(ZoneOffset.UTC).toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // try next
        }
        try {
            return LocalDate.parse(text).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        } catch (DateTimeParseException ignored) {
            // try stripping timezone suffix like "+00:00" with space ("2012-04-03 18:00:09+00:00")
        }
        if (text.length() >= 19 && text.charAt(10) == ' ') {
            String isoCandidate = text.substring(0, 10) + "T" + text.substring(11);
            try {
                return OffsetDateTime.parse(isoCandidate).toInstant().toEpochMilli();
            } catch (DateTimeParseException ignored) {
                // try local prefix
                try {
                    return LocalDateTime.parse(isoCandidate.substring(0, 19)).toInstant(ZoneOffset.UTC).toEpochMilli();
                } catch (DateTimeParseException ignoredAgain) {
                    // fall through
                }
            }
        }
        return fallbackOrder * 60_000L;
    }

    private static boolean isPlainNumeric(String text) {
        int dots = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (i == 0 && (c == '-' || c == '+')) {
                continue;
            }
            if (c == '.') {
                dots++;
                if (dots > 1) {
                    return false;
                }
            } else if (c < '0' || c > '9') {
                return false;
            }
        }
        return !text.isEmpty();
    }

    static int mapTimeSlot(long timestamp, long minTs, long maxTs, int timeSlots) {
        if (timeSlots <= 1 || maxTs <= minTs) {
            return 0;
        }
        double ratio = (double) (timestamp - minTs) / (double) (maxTs - minTs);
        int slot = (int) Math.floor(ratio * timeSlots);
        if (slot < 0) {
            return 0;
        }
        if (slot >= timeSlots) {
            return timeSlots - 1;
        }
        return slot;
    }

    static double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }

    static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    static double sampleUniform(Random rng, double min, double max) {
        return min + rng.nextDouble() * (max - min);
    }

    static List<String> sampleDistinctSkills(Random rng, List<String> pool, int minCount, int maxCount, String mandatorySkill) {
        List<String> chosen = new ArrayList<>();
        if (mandatorySkill != null && !mandatorySkill.trim().isEmpty()) {
            chosen.add(mandatorySkill.trim());
        }
        List<String> remaining = new ArrayList<>();
        for (String skill : pool) {
            if (!chosen.contains(skill)) {
                remaining.add(skill);
            }
        }
        Collections.shuffle(remaining, rng);
        int targetCount = Math.min(pool.size(), minCount + rng.nextInt(Math.max(1, maxCount - minCount + 1)));
        for (String skill : remaining) {
            if (chosen.size() >= targetCount) {
                break;
            }
            chosen.add(skill);
        }
        return chosen;
    }

    /**
     * Aspect-ratio-preserving equirectangular projection from WGS-84 (lat, lon) bounding box
     * into {@code [0, areaWidth] x [0, areaHeight]}.
     */
    static final class GeoProjection {
        final double minLat;
        final double maxLat;
        final double minLon;
        final double maxLon;
        final double areaWidth;
        final double areaHeight;
        final double metersPerUnit;
        private final double cosMeanLat;
        private final double offsetX;
        private final double offsetY;

        GeoProjection(
                double minLat,
                double maxLat,
                double minLon,
                double maxLon,
                double areaWidth,
                double areaHeight) {
            this.minLat = minLat;
            this.maxLat = maxLat;
            this.minLon = minLon;
            this.maxLon = maxLon;
            this.areaWidth = areaWidth;
            this.areaHeight = areaHeight;

            double meanLatRad = Math.toRadians((minLat + maxLat) * 0.5);
            this.cosMeanLat = Math.max(0.1, Math.cos(meanLatRad));
            double spanLatMeters = Math.max(0.0, (maxLat - minLat) * METERS_PER_LAT_DEGREE);
            double spanLonMeters = Math.max(0.0, (maxLon - minLon) * METERS_PER_LAT_DEGREE * cosMeanLat);

            double usableW = areaWidth * (1.0 - 2.0 * EDGE_MARGIN_RATIO);
            double usableH = areaHeight * (1.0 - 2.0 * EDGE_MARGIN_RATIO);

            if (spanLonMeters < 1e-6 && spanLatMeters < 1e-6) {
                this.metersPerUnit = 10.0;
                this.offsetX = areaWidth * 0.5;
                this.offsetY = areaHeight * 0.5;
            } else {
                double scaleX = spanLonMeters / usableW;
                double scaleY = spanLatMeters / usableH;
                this.metersPerUnit = Math.max(1e-3, Math.max(scaleX, scaleY));
                double projectedW = spanLonMeters / this.metersPerUnit;
                double projectedH = spanLatMeters / this.metersPerUnit;
                this.offsetX = (areaWidth - projectedW) * 0.5;
                this.offsetY = (areaHeight - projectedH) * 0.5;
            }
        }

        double[] project(double lat, double lon) {
            double lonMeters = (lon - minLon) * METERS_PER_LAT_DEGREE * cosMeanLat;
            double latMeters = (lat - minLat) * METERS_PER_LAT_DEGREE;
            double x = clamp(offsetX + lonMeters / metersPerUnit, 0.0, areaWidth);
            double y = clamp(offsetY + latMeters / metersPerUnit, 0.0, areaHeight);
            return new double[]{round4(x), round4(y)};
        }

        Map<String, Object> toMetadata(DatasetFormat format, int recordCount) {
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("source", "REAL_DATASET");
            metadata.put("datasetFormat", format.name());
            metadata.put("bboxMinLat", Double.valueOf(round4(minLat)));
            metadata.put("bboxMaxLat", Double.valueOf(round4(maxLat)));
            metadata.put("bboxMinLon", Double.valueOf(round4(minLon)));
            metadata.put("bboxMaxLon", Double.valueOf(round4(maxLon)));
            metadata.put("metersPerUnit", Double.valueOf(round4(metersPerUnit)));
            metadata.put("recordCount", Integer.valueOf(recordCount));
            return metadata;
        }
    }

    static final class ProjectedPoint {
        final double x;
        final double y;
        final long timestamp;

        ProjectedPoint(double x, double y, long timestamp) {
            this.x = x;
            this.y = y;
            this.timestamp = timestamp;
        }
    }

    static final class SpatialCluster {
        double sumX;
        double sumY;
        long minTimestamp;
        int count;

        SpatialCluster(ProjectedPoint first) {
            this.sumX = first.x;
            this.sumY = first.y;
            this.minTimestamp = first.timestamp;
            this.count = 1;
        }

        void add(ProjectedPoint pt) {
            this.sumX += pt.x;
            this.sumY += pt.y;
            if (pt.timestamp < this.minTimestamp) {
                this.minTimestamp = pt.timestamp;
            }
            this.count++;
        }

        double centroidX() {
            return sumX / count;
        }

        double centroidY() {
            return sumY / count;
        }
    }

    /**
     * Deterministic greedy spatial hotspot clustering returning up to {@code maxClusters}
     * clusters sorted by descending point density (tie-broken by spatial coordinates).
     */
    static List<SpatialCluster> clusterHotspots(
            List<ProjectedPoint> points,
            int maxClusters,
            double areaWidth,
            double areaHeight) {
        if (points == null || points.isEmpty() || maxClusters <= 0) {
            return Collections.emptyList();
        }
        double diag = Math.hypot(areaWidth, areaHeight);
        double mergeRadius = Math.max(4.0, diag / Math.max(6.0, Math.sqrt(maxClusters) * 3.2));

        List<SpatialCluster> clusters = new ArrayList<>();
        for (ProjectedPoint pt : points) {
            SpatialCluster nearest = null;
            double bestDist = Double.MAX_VALUE;
            for (SpatialCluster c : clusters) {
                double dist = Math.hypot(pt.x - c.centroidX(), pt.y - c.centroidY());
                if (dist <= mergeRadius && dist < bestDist) {
                    bestDist = dist;
                    nearest = c;
                }
            }
            if (nearest != null) {
                nearest.add(pt);
            } else {
                clusters.add(new SpatialCluster(pt));
            }
        }

        // If too few clusters formed when enough points exist, refine with smaller radius
        if (clusters.size() < Math.min(maxClusters, points.size()) && mergeRadius > 2.5) {
            double finerRadius = mergeRadius * 0.55;
            List<SpatialCluster> finer = new ArrayList<>();
            for (ProjectedPoint pt : points) {
                SpatialCluster nearest = null;
                double bestDist = Double.MAX_VALUE;
                for (SpatialCluster c : finer) {
                    double dist = Math.hypot(pt.x - c.centroidX(), pt.y - c.centroidY());
                    if (dist <= finerRadius && dist < bestDist) {
                        bestDist = dist;
                        nearest = c;
                    }
                }
                if (nearest != null) {
                    nearest.add(pt);
                } else {
                    finer.add(new SpatialCluster(pt));
                }
            }
            if (finer.size() > clusters.size()) {
                clusters = finer;
            }
        }

        Collections.sort(clusters, new Comparator<SpatialCluster>() {
            @Override
            public int compare(SpatialCluster a, SpatialCluster b) {
                int byCount = Integer.compare(b.count, a.count);
                if (byCount != 0) {
                    return byCount;
                }
                int byTime = Long.compare(a.minTimestamp, b.minTimestamp);
                if (byTime != 0) {
                    return byTime;
                }
                int byX = Double.compare(a.centroidX(), b.centroidX());
                if (byX != 0) {
                    return byX;
                }
                return Double.compare(a.centroidY(), b.centroidY());
            }
        });

        if (clusters.size() > maxClusters) {
            return new ArrayList<>(clusters.subList(0, maxClusters));
        }
        return clusters;
    }
}
