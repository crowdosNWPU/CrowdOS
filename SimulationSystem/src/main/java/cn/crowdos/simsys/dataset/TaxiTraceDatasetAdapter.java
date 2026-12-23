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
import java.util.Map;
import java.util.Random;

/**
 * Real-world dataset adapter for urban taxi GPS trace CSV files (Rome Taxi / DiDi / T-Drive style).
 *
 * <p>Accepts CSV with header ({@code vehicle_id/driver_id/id, timestamp, lat, lon} in any column order)
 * or headerless 4-column CSV ({@code vehicle_id, timestamp, lat, lon}). Projects vehicle trajectories
 * into dynamic multi-slot participants and corridor hotspot tasks equipped with
 * {@code gps, traffic, camera} sensing capabilities.</p>
 */
public class TaxiTraceDatasetAdapter implements RealDatasetAdapter {

    private static final List<String> VEHICLE_SKILLS = Collections.unmodifiableList(
            Arrays.asList("gps", "traffic", "camera")
    );

    private static final class TaxiPoint {
        final String vehicleId;
        final double lat;
        final double lon;
        final long timestamp;

        TaxiPoint(String vehicleId, double lat, double lon, long timestamp) {
            this.vehicleId = vehicleId;
            this.lat = lat;
            this.lon = lon;
            this.timestamp = timestamp;
        }
    }

    @Override
    public DatasetFormat getFormat() {
        return DatasetFormat.TAXI;
    }

    @Override
    public ScenarioSpec load(Path inputPath, DatasetImportOptions options) throws IOException {
        if (inputPath == null) {
            throw new IllegalArgumentException("inputPath must not be null");
        }
        if (!Files.exists(inputPath) || Files.isDirectory(inputPath)) {
            throw new IOException("Taxi trace CSV file does not exist: " + inputPath);
        }
        String content = new String(Files.readAllBytes(inputPath), StandardCharsets.UTF_8);
        DatasetImportOptions resolved = DatasetAdapterSupport.resolveOptions(options);
        String fileName = inputPath.getFileName() == null ? "taxi-trace-scenario" : inputPath.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String defaultName = dot > 0 ? fileName.substring(0, dot) : fileName;
        return buildScenario(parseRecords(content), resolved, defaultName);
    }

    @Override
    public ScenarioSpec parse(String rawContent, DatasetImportOptions options) {
        if (rawContent == null || rawContent.trim().isEmpty()) {
            throw new IllegalArgumentException("Taxi trace rawContent must not be null or blank");
        }
        DatasetImportOptions resolved = DatasetAdapterSupport.resolveOptions(options);
        return buildScenario(parseRecords(rawContent), resolved, "taxi-trace-scenario");
    }

    private static List<TaxiPoint> parseRecords(String rawContent) {
        String normalized = DatasetAdapterSupport.stripBom(rawContent);
        String[] lines = normalized.split("\\r?\\n");
        List<String> nonEmpty = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                nonEmpty.add(line);
            }
        }
        if (nonEmpty.isEmpty()) {
            throw new IllegalArgumentException("Taxi trace CSV contains no records");
        }

        char delimiter = nonEmpty.get(0).indexOf(';') >= 0 && nonEmpty.get(0).indexOf(',') < 0 ? ';' : ',';
        List<String> firstRow = DatasetAdapterSupport.splitDelimitedLine(nonEmpty.get(0), delimiter);
        Map<String, Integer> headerIndex = DatasetAdapterSupport.buildHeaderIndex(firstRow);

        int idCol = DatasetAdapterSupport.findColumn(headerIndex, "vehicleid", "driverid", "taxiid", "id", "cabid");
        int tsCol = DatasetAdapterSupport.findColumn(headerIndex, "timestamp", "time", "datetime", "date");
        int latCol = DatasetAdapterSupport.findColumn(headerIndex, "lat", "latitude");
        int lonCol = DatasetAdapterSupport.findColumn(headerIndex, "lon", "lng", "longitude");

        boolean hasHeader = idCol >= 0 && latCol >= 0 && lonCol >= 0;
        int startIdx;
        if (hasHeader) {
            startIdx = 1;
        } else {
            // Headerless 4-column CSV: vehicle_id, timestamp, lat, lon
            startIdx = 0;
            idCol = 0;
            tsCol = 1;
            latCol = 2;
            lonCol = 3;
        }

        List<TaxiPoint> points = new ArrayList<>();
        long order = 0L;
        for (int i = startIdx; i < nonEmpty.size(); i++) {
            List<String> cols = DatasetAdapterSupport.splitDelimitedLine(nonEmpty.get(i), delimiter);
            String vehicleId = DatasetAdapterSupport.getCell(cols, idCol);
            Double lat = DatasetAdapterSupport.tryParseDouble(DatasetAdapterSupport.getCell(cols, latCol));
            Double lon = DatasetAdapterSupport.tryParseDouble(DatasetAdapterSupport.getCell(cols, lonCol));
            if (vehicleId.isEmpty() || lat == null || lon == null
                    || !DatasetAdapterSupport.isValidLatLon(lat.doubleValue(), lon.doubleValue())) {
                continue;
            }
            String tsRaw = tsCol >= 0 ? DatasetAdapterSupport.getCell(cols, tsCol) : "";
            long ts = DatasetAdapterSupport.parseTimestampMillis(tsRaw, order++);
            points.add(new TaxiPoint(vehicleId, lat.doubleValue(), lon.doubleValue(), ts));
        }
        return points;
    }

    private static ScenarioSpec buildScenario(
            List<TaxiPoint> points,
            DatasetImportOptions options,
            String defaultScenarioName) {
        if (points.isEmpty()) {
            throw new IllegalArgumentException("Taxi trace dataset contains no valid GPS points");
        }

        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;
        double minLon = Double.POSITIVE_INFINITY;
        double maxLon = Double.NEGATIVE_INFINITY;
        long minTs = Long.MAX_VALUE;
        long maxTs = Long.MIN_VALUE;

        Map<String, List<TaxiPoint>> byVehicle = new LinkedHashMap<>();
        for (TaxiPoint pt : points) {
            if (pt.lat < minLat) minLat = pt.lat;
            if (pt.lat > maxLat) maxLat = pt.lat;
            if (pt.lon < minLon) minLon = pt.lon;
            if (pt.lon > maxLon) maxLon = pt.lon;
            if (pt.timestamp < minTs) minTs = pt.timestamp;
            if (pt.timestamp > maxTs) maxTs = pt.timestamp;

            List<TaxiPoint> list = byVehicle.get(pt.vehicleId);
            if (list == null) {
                list = new ArrayList<>();
                byVehicle.put(pt.vehicleId, list);
            }
            list.add(pt);
        }

        GeoProjection projection = new GeoProjection(
                minLat, maxLat, minLon, maxLon, options.getAreaWidth(), options.getAreaHeight()
        );

        List<String> vehicleIds = new ArrayList<>(byVehicle.keySet());
        if (vehicleIds.size() > options.getMaxParticipants()) {
            vehicleIds = new ArrayList<>(vehicleIds.subList(0, options.getMaxParticipants()));
        }

        Random rng = new Random(options.getSeed());
        List<SimulatedParticipantSpec> participants = new ArrayList<>(vehicleIds.size());
        List<ProjectedPoint> allProjected = new ArrayList<>(points.size());

        for (String vid : vehicleIds) {
            List<TaxiPoint> trace = new ArrayList<>(byVehicle.get(vid));
            Collections.sort(trace, new Comparator<TaxiPoint>() {
                @Override
                public int compare(TaxiPoint a, TaxiPoint b) {
                    return Long.compare(a.timestamp, b.timestamp);
                }
            });

            TaxiPoint first = trace.get(0);
            double[] startCoord = projection.project(first.lat, first.lon);
            int arrivalSlot = DatasetAdapterSupport.mapTimeSlot(first.timestamp, minTs, maxTs, options.getTimeSlots());
            double reliability = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 0.75, 0.98));
            double bidCost = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 8.0, 24.0));

            participants.add(new SimulatedParticipantSpec(
                    vid,
                    startCoord[0],
                    startCoord[1],
                    new ArrayList<>(VEHICLE_SKILLS),
                    reliability,
                    bidCost,
                    arrivalSlot,
                    true
            ));

            for (TaxiPoint pt : trace) {
                double[] xy = projection.project(pt.lat, pt.lon);
                allProjected.add(new ProjectedPoint(xy[0], xy[1], pt.timestamp));
            }
        }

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

        List<SpatialCluster> hotspots = DatasetAdapterSupport.clusterHotspots(
                allProjected, options.getMaxTasks(), options.getAreaWidth(), options.getAreaHeight()
        );

        List<SimulatedTaskSpec> tasks = new ArrayList<>(hotspots.size());
        for (int i = 0; i < hotspots.size(); i++) {
            SpatialCluster cluster = hotspots.get(i);
            int arrivalSlot = DatasetAdapterSupport.mapTimeSlot(
                    cluster.minTimestamp, minTs, maxTs, options.getTimeSlots()
            );
            int deadlineSlot = options.getTimeSlots() - 1;
            List<String> reqSkills = new ArrayList<>(VEHICLE_SKILLS);
            double maxBudget = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 24.0, 42.0));
            double trueValue = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 15.0, 85.0));

            tasks.add(new SimulatedTaskSpec(
                    "TX_T" + (i + 1),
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
        Map<String, Object> metadata = projection.toMetadata(DatasetFormat.TAXI, points.size());
        metadata.put("rawVehicleCount", Integer.valueOf(byVehicle.size()));

        return new ScenarioSpec(
                scenarioName,
                "Real-world urban taxi corridor scenario (" + participants.size()
                        + " vehicles, " + tasks.size() + " corridor hotspot tasks)",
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
