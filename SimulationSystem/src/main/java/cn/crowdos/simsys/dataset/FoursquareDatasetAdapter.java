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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Real-world dataset adapter for Foursquare / Gowalla urban POI check-in traces (TSV or CSV).
 *
 * <p>Supports headered TSV/CSV ({@code user_id,venue_id,category,lat,lon,timestamp}) and
 * 6-column headerless TSV/CSV. POI categories are mapped deterministically to multi-skill
 * sensing requirements:</p>
 * <ul>
 *   <li>University / Library / Campus / School &rarr; {@code noise, wifi}</li>
 *   <li>Transit / Subway / Station / Road / Bus &rarr; {@code traffic, gps}</li>
 *   <li>Park / Garden / Plaza / Outdoor &rarr; {@code air, temperature}</li>
 *   <li>Landmark / Museum / Food / Shop / Cafe &rarr; {@code photo, camera}</li>
 *   <li>Fallback &rarr; {@code sensing, gps}</li>
 * </ul>
 */
public class FoursquareDatasetAdapter implements RealDatasetAdapter {

    private static final class CheckinRecord {
        final String userId;
        final String venueId;
        final String category;
        final double lat;
        final double lon;
        final long timestamp;

        CheckinRecord(String userId, String venueId, String category, double lat, double lon, long timestamp) {
            this.userId = userId;
            this.venueId = venueId;
            this.category = category;
            this.lat = lat;
            this.lon = lon;
            this.timestamp = timestamp;
        }
    }

    private static final class VenueAggregate {
        final String venueId;
        final Map<String, Integer> categoryCounts = new LinkedHashMap<>();
        double sumLat = 0.0;
        double sumLon = 0.0;
        long minTimestamp = Long.MAX_VALUE;
        int count = 0;

        VenueAggregate(String venueId) {
            this.venueId = venueId;
        }

        void add(CheckinRecord rec) {
            sumLat += rec.lat;
            sumLon += rec.lon;
            if (rec.timestamp < minTimestamp) {
                minTimestamp = rec.timestamp;
            }
            count++;
            String cat = rec.category == null ? "" : rec.category.trim();
            Integer prev = categoryCounts.get(cat);
            categoryCounts.put(cat, Integer.valueOf(prev == null ? 1 : prev.intValue() + 1));
        }

        String primaryCategory() {
            String best = "";
            int bestCount = -1;
            for (Map.Entry<String, Integer> e : categoryCounts.entrySet()) {
                if (e.getValue().intValue() > bestCount) {
                    bestCount = e.getValue().intValue();
                    best = e.getKey();
                }
            }
            return best;
        }
    }

    private static final class UserAggregate {
        final String userId;
        final Set<String> skills = new LinkedHashSet<>();
        double firstLat;
        double firstLon;
        long minTimestamp = Long.MAX_VALUE;
        int count = 0;

        UserAggregate(String userId) {
            this.userId = userId;
        }

        void add(CheckinRecord rec) {
            if (count == 0 || rec.timestamp < minTimestamp) {
                minTimestamp = rec.timestamp;
                firstLat = rec.lat;
                firstLon = rec.lon;
            }
            count++;
            skills.addAll(mapCategoryToSkills(rec.category));
        }
    }

    @Override
    public DatasetFormat getFormat() {
        return DatasetFormat.FOURSQUARE;
    }

    @Override
    public ScenarioSpec load(Path inputPath, DatasetImportOptions options) throws IOException {
        if (inputPath == null) {
            throw new IllegalArgumentException("inputPath must not be null");
        }
        if (!Files.exists(inputPath) || Files.isDirectory(inputPath)) {
            throw new IOException("Foursquare dataset file does not exist: " + inputPath);
        }
        String content = new String(Files.readAllBytes(inputPath), StandardCharsets.UTF_8);
        DatasetImportOptions resolved = DatasetAdapterSupport.resolveOptions(options);
        String fileName = inputPath.getFileName() == null ? "foursquare-scenario" : inputPath.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        String defaultName = dot > 0 ? fileName.substring(0, dot) : fileName;
        return buildScenario(parseRecords(content), resolved, defaultName);
    }

    @Override
    public ScenarioSpec parse(String rawContent, DatasetImportOptions options) {
        if (rawContent == null || rawContent.trim().isEmpty()) {
            throw new IllegalArgumentException("Foursquare rawContent must not be null or blank");
        }
        DatasetImportOptions resolved = DatasetAdapterSupport.resolveOptions(options);
        return buildScenario(parseRecords(rawContent), resolved, "foursquare-scenario");
    }

    /**
     * Maps a POI venue category string to a deterministic pair of CrowdOS sensing skills.
     *
     * @param category raw POI category label
     * @return immutable list of two sensing skill names
     */
    public static List<String> mapCategoryToSkills(String category) {
        if (category == null || category.trim().isEmpty()) {
            return Collections.unmodifiableList(Arrays.asList("sensing", "gps"));
        }
        String lower = category.toLowerCase(Locale.ROOT);
        if (containsAny(lower, "university", "library", "campus", "school")) {
            return Collections.unmodifiableList(Arrays.asList("noise", "wifi"));
        }
        if (containsAny(lower, "transit", "subway", "station", "road", "bus")) {
            return Collections.unmodifiableList(Arrays.asList("traffic", "gps"));
        }
        if (containsAny(lower, "park", "garden", "plaza", "outdoor")) {
            return Collections.unmodifiableList(Arrays.asList("air", "temperature"));
        }
        if (containsAny(lower, "landmark", "museum", "food", "shop", "cafe")) {
            return Collections.unmodifiableList(Arrays.asList("photo", "camera"));
        }
        return Collections.unmodifiableList(Arrays.asList("sensing", "gps"));
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static List<CheckinRecord> parseRecords(String rawContent) {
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
            throw new IllegalArgumentException("Foursquare dataset contains no records");
        }

        char delimiter = nonEmpty.get(0).indexOf('\t') >= 0 ? '\t' : ',';
        List<String> firstRow = DatasetAdapterSupport.splitDelimitedLine(nonEmpty.get(0), delimiter);
        Map<String, Integer> headerIndex = DatasetAdapterSupport.buildHeaderIndex(firstRow);

        int userCol = DatasetAdapterSupport.findColumn(headerIndex, "userid", "user", "uid");
        int venueCol = DatasetAdapterSupport.findColumn(headerIndex, "venueid", "venue", "poiid", "poi", "locationid");
        int catCol = DatasetAdapterSupport.findColumn(headerIndex, "category", "venuecategory", "categoryname", "type");
        int latCol = DatasetAdapterSupport.findColumn(headerIndex, "lat", "latitude");
        int lonCol = DatasetAdapterSupport.findColumn(headerIndex, "lon", "lng", "longitude");
        int tsCol = DatasetAdapterSupport.findColumn(headerIndex, "timestamp", "utctime", "checkintime", "time", "datetime");

        boolean hasHeader = userCol >= 0 && latCol >= 0 && lonCol >= 0;
        int startIdx;
        if (hasHeader) {
            startIdx = 1;
        } else {
            // Headerless 6-column format: user_id, venue_id, category, lat, lon, timestamp
            startIdx = 0;
            userCol = 0;
            venueCol = 1;
            catCol = 2;
            latCol = 3;
            lonCol = 4;
            tsCol = 5;
        }

        List<CheckinRecord> records = new ArrayList<>();
        long order = 0L;
        for (int i = startIdx; i < nonEmpty.size(); i++) {
            List<String> cols = DatasetAdapterSupport.splitDelimitedLine(nonEmpty.get(i), delimiter);
            String userId = DatasetAdapterSupport.getCell(cols, userCol);
            String venueId = venueCol >= 0 ? DatasetAdapterSupport.getCell(cols, venueCol) : ("V" + (order + 1));
            String category = catCol >= 0 ? DatasetAdapterSupport.getCell(cols, catCol) : "";
            Double lat = DatasetAdapterSupport.tryParseDouble(DatasetAdapterSupport.getCell(cols, latCol));
            Double lon = DatasetAdapterSupport.tryParseDouble(DatasetAdapterSupport.getCell(cols, lonCol));
            if (userId.isEmpty() || venueId.isEmpty() || lat == null || lon == null
                    || !DatasetAdapterSupport.isValidLatLon(lat.doubleValue(), lon.doubleValue())) {
                continue;
            }
            String tsRaw = tsCol >= 0 ? DatasetAdapterSupport.getCell(cols, tsCol) : "";
            long ts = DatasetAdapterSupport.parseTimestampMillis(tsRaw, order++);
            records.add(new CheckinRecord(userId, venueId, category, lat.doubleValue(), lon.doubleValue(), ts));
        }
        return records;
    }

    private static ScenarioSpec buildScenario(
            List<CheckinRecord> records,
            DatasetImportOptions options,
            String defaultScenarioName) {
        if (records.isEmpty()) {
            throw new IllegalArgumentException("Foursquare dataset contains no valid check-in rows");
        }

        double minLat = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY;
        double minLon = Double.POSITIVE_INFINITY;
        double maxLon = Double.NEGATIVE_INFINITY;
        long minTs = Long.MAX_VALUE;
        long maxTs = Long.MIN_VALUE;

        Map<String, VenueAggregate> venueMap = new LinkedHashMap<>();
        Map<String, UserAggregate> userMap = new LinkedHashMap<>();

        for (CheckinRecord rec : records) {
            if (rec.lat < minLat) minLat = rec.lat;
            if (rec.lat > maxLat) maxLat = rec.lat;
            if (rec.lon < minLon) minLon = rec.lon;
            if (rec.lon > maxLon) maxLon = rec.lon;
            if (rec.timestamp < minTs) minTs = rec.timestamp;
            if (rec.timestamp > maxTs) maxTs = rec.timestamp;

            VenueAggregate venue = venueMap.get(rec.venueId);
            if (venue == null) {
                venue = new VenueAggregate(rec.venueId);
                venueMap.put(rec.venueId, venue);
            }
            venue.add(rec);

            UserAggregate user = userMap.get(rec.userId);
            if (user == null) {
                user = new UserAggregate(rec.userId);
                userMap.put(rec.userId, user);
            }
            user.add(rec);
        }

        GeoProjection projection = new GeoProjection(
                minLat, maxLat, minLon, maxLon, options.getAreaWidth(), options.getAreaHeight()
        );

        List<UserAggregate> rankedUsers = new ArrayList<>(userMap.values());
        Collections.sort(rankedUsers, new Comparator<UserAggregate>() {
            @Override
            public int compare(UserAggregate a, UserAggregate b) {
                int byCount = Integer.compare(b.count, a.count);
                if (byCount != 0) {
                    return byCount;
                }
                return a.userId.compareTo(b.userId);
            }
        });
        if (rankedUsers.size() > options.getMaxParticipants()) {
            rankedUsers = new ArrayList<>(rankedUsers.subList(0, options.getMaxParticipants()));
        }

        List<VenueAggregate> rankedVenues = new ArrayList<>(venueMap.values());
        Collections.sort(rankedVenues, new Comparator<VenueAggregate>() {
            @Override
            public int compare(VenueAggregate a, VenueAggregate b) {
                int byCount = Integer.compare(b.count, a.count);
                if (byCount != 0) {
                    return byCount;
                }
                return a.venueId.compareTo(b.venueId);
            }
        });
        if (rankedVenues.size() > options.getMaxTasks()) {
            rankedVenues = new ArrayList<>(rankedVenues.subList(0, options.getMaxTasks()));
        }

        Random rng = new Random(options.getSeed());
        List<SimulatedParticipantSpec> participants = new ArrayList<>(rankedUsers.size());
        for (UserAggregate user : rankedUsers) {
            double[] xy = projection.project(user.firstLat, user.firstLon);
            int arrivalSlot = DatasetAdapterSupport.mapTimeSlot(user.minTimestamp, minTs, maxTs, options.getTimeSlots());
            double reliability = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 0.72, 0.98));
            double bidCost = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 6.0, 22.0));
            participants.add(new SimulatedParticipantSpec(
                    user.userId,
                    xy[0],
                    xy[1],
                    new ArrayList<>(user.skills),
                    reliability,
                    bidCost,
                    arrivalSlot,
                    true
            ));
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

        List<SimulatedTaskSpec> tasks = new ArrayList<>(rankedVenues.size());
        for (VenueAggregate venue : rankedVenues) {
            double meanLat = venue.sumLat / venue.count;
            double meanLon = venue.sumLon / venue.count;
            double[] xy = projection.project(meanLat, meanLon);
            int arrivalSlot = DatasetAdapterSupport.mapTimeSlot(venue.minTimestamp, minTs, maxTs, options.getTimeSlots());
            int deadlineSlot = options.getTimeSlots() - 1;
            List<String> reqSkills = mapCategoryToSkills(venue.primaryCategory());
            double maxBudget = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 24.0, 42.0));
            double trueValue = DatasetAdapterSupport.round4(DatasetAdapterSupport.sampleUniform(rng, 20.0, 80.0));

            tasks.add(new SimulatedTaskSpec(
                    venue.venueId,
                    xy[0],
                    xy[1],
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
        Map<String, Object> metadata = projection.toMetadata(DatasetFormat.FOURSQUARE, records.size());
        metadata.put("rawUserCount", Integer.valueOf(userMap.size()));
        metadata.put("rawVenueCount", Integer.valueOf(venueMap.size()));

        return new ScenarioSpec(
                scenarioName,
                "Real-world Foursquare/Gowalla POI check-in scenario (" + participants.size()
                        + " participants, " + tasks.size() + " multi-skill POI tasks)",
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
