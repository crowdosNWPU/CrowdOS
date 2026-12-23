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

import cn.crowdos.simsys.benchmark.BenchmarkReport;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SimulatedParticipantSpec;
import cn.crowdos.simsys.scenario.SimulatedTaskSpec;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RealDatasetAdaptersTest {

    @Test
    void testDatasetFormatAliasesAndValidation() {
        assertEquals(DatasetFormat.GEOLIFE, DatasetFormat.fromString("geolife"));
        assertEquals(DatasetFormat.GEOLIFE, DatasetFormat.fromString("GeoLife"));
        assertEquals(DatasetFormat.GEOLIFE, DatasetFormat.fromString("plt"));

        assertEquals(DatasetFormat.FOURSQUARE, DatasetFormat.fromString("foursquare"));
        assertEquals(DatasetFormat.FOURSQUARE, DatasetFormat.fromString("gowalla"));
        assertEquals(DatasetFormat.FOURSQUARE, DatasetFormat.fromString("FOURSQUARE"));

        assertEquals(DatasetFormat.TAXI, DatasetFormat.fromString("taxi"));
        assertEquals(DatasetFormat.TAXI, DatasetFormat.fromString("rome-taxi"));
        assertEquals(DatasetFormat.TAXI, DatasetFormat.fromString("didi"));

        assertThrows(IllegalArgumentException.class, () -> DatasetFormat.fromString(null));
        assertThrows(IllegalArgumentException.class, () -> DatasetFormat.fromString("   "));
        assertThrows(IllegalArgumentException.class, () -> DatasetFormat.fromString("unknown_format"));
    }

    @Test
    void testBuiltInSamplesAreUnder15KbAndLoadCleanly() throws IOException {
        assertResourceSizeUnderLimit("/datasets/geolife_sample.plt", 15 * 1024);
        assertResourceSizeUnderLimit("/datasets/foursquare_sample.tsv", 15 * 1024);

        DatasetRegistry registry = new DatasetRegistry();
        List<DatasetSummary> summaries = registry.listBuiltInSamples();
        assertEquals(2, summaries.size());

        DatasetSummary geoSummary = null;
        DatasetSummary fsSummary = null;
        for (DatasetSummary s : summaries) {
            if (DatasetRegistry.GEOLIFE_SAMPLE_ID.equals(s.getId())) {
                geoSummary = s;
            } else if (DatasetRegistry.FOURSQUARE_SAMPLE_ID.equals(s.getId())) {
                fsSummary = s;
            }
        }
        assertNotNull(geoSummary);
        assertNotNull(fsSummary);
        assertEquals(DatasetFormat.GEOLIFE, geoSummary.getFormat());
        assertTrue(geoSummary.getParticipantCount() >= 12, "GeoLife sample must have >= 12 participants");
        assertTrue(geoSummary.getTaskCount() >= 8, "GeoLife sample must have >= 8 tasks");
        assertEquals(3, geoSummary.getTimeSlots());
        assertTrue(geoSummary.getRecordCount() > 0);

        assertEquals(DatasetFormat.FOURSQUARE, fsSummary.getFormat());
        assertTrue(fsSummary.getParticipantCount() >= 18, "Foursquare sample must have >= 18 participants");
        assertTrue(fsSummary.getTaskCount() >= 12, "Foursquare sample must have >= 12 tasks");
        assertEquals(3, fsSummary.getTimeSlots());
        assertTrue(fsSummary.getRecordCount() > 0);

        // Verify alias loading and determinism
        ScenarioSpec geo1 = registry.loadBuiltInSample("geolife_sample", DatasetImportOptions.defaultOptions());
        ScenarioSpec geo2 = registry.loadBuiltInSample("geolife", DatasetImportOptions.defaultOptions());
        assertEquals(geo1, geo2);
        assertGeoMetadataAndBounds(geo1, "GEOLIFE", 100.0, 100.0);

        ScenarioSpec fs1 = registry.loadBuiltInSample("foursquare_sample", DatasetImportOptions.defaultOptions());
        ScenarioSpec fs2 = registry.loadBuiltInSample("gowalla", DatasetImportOptions.defaultOptions());
        assertEquals(fs1, fs2);
        assertGeoMetadataAndBounds(fs1, "FOURSQUARE", 100.0, 100.0);
        for (SimulatedTaskSpec task : fs1.getTasks()) {
            assertTrue(task.getRequiredSkills().size() >= 2,
                    "Foursquare POI tasks should carry multi-skill requirements: " + task.getId());
        }

        // Verify both built-in samples run cleanly through BenchmarkRunner with built-in and paper algorithms
        BenchmarkRunner runner = new BenchmarkRunner();
        SimulationConfig simCfg = SimulationConfig.builder().seed(42L).timeSlots(0).build();
        BenchmarkReport geoReport = runner.run(geo1, Arrays.asList("DefaultAlgo", "STCorrelatedMTA", "TaskMe"), simCfg);
        assertEquals(3, geoReport.getResults().size());
        assertTrue(geoReport.findResult("DefaultAlgo").getAssignedTasks() > 0);
        assertTrue(geoReport.findResult("STCorrelatedMTA").getAssignedTasks() > 0);

        BenchmarkReport fsReport = runner.run(fs1, Arrays.asList("DefaultAlgo", "OnlineMultiSkill"), simCfg);
        assertEquals(2, fsReport.getResults().size());
        assertTrue(fsReport.findResult("OnlineMultiSkill").getAssignedTasks() > 0);
    }

    @Test
    void testGeoLifeDirectoryAndAggregatedCsvImport(@TempDir Path tempDir) throws IOException {
        Path user1Dir = tempDir.resolve("001").resolve("Trajectory");
        Path user2Dir = tempDir.resolve("002").resolve("Trajectory");
        Files.createDirectories(user1Dir);
        Files.createDirectories(user2Dir);

        String plt1 = "Geolife trajectory\nWGS 84\nAltitude is in Feet\nReserved 3\n0,2,255,My Track,0,0,2,8421376\n0\n"
                + "39.9900,116.3200,0,150,39915.3333,2009-04-12,08:00:00\n"
                + "39.9902,116.3202,0,150,39915.3400,2009-04-12,08:10:00\n";
        String plt2 = "Geolife trajectory\nWGS 84\nAltitude is in Feet\nReserved 3\n0,2,255,My Track,0,0,2,8421376\n0\n"
                + "40.0050,116.3400,0,160,39915.3800,2009-04-12,09:05:00\n"
                + "40.0051,116.3401,0,160,39915.3900,2009-04-12,09:20:00\n";

        Files.write(user1Dir.resolve("20090412.plt"), plt1.getBytes(StandardCharsets.UTF_8));
        Files.write(user2Dir.resolve("20090412.plt"), plt2.getBytes(StandardCharsets.UTF_8));

        DatasetRegistry registry = new DatasetRegistry();
        DatasetImportOptions opts = DatasetImportOptions.builder()
                .scenarioName("dir-geolife")
                .maxTasks(5)
                .maxParticipants(10)
                .timeSlots(2)
                .areaWidth(120.0)
                .areaHeight(80.0)
                .build();

        ScenarioSpec dirSpec = registry.importFromFile(DatasetFormat.GEOLIFE, tempDir, opts);
        assertEquals("dir-geolife", dirSpec.getName());
        assertEquals(2, dirSpec.getParticipants().size());
        assertTrue(dirSpec.getTasks().size() >= 2);
        assertGeoMetadataAndBounds(dirSpec, "GEOLIFE", 120.0, 80.0);

        // Aggregated GeoLife CSV
        String aggCsv = "user_id,lat,lon,timestamp\n"
                + "uA,39.9800,116.3100,2024-06-01T08:00:00Z\n"
                + "uA,39.9801,116.3101,2024-06-01T08:15:00Z\n"
                + "uB,39.9950,116.3300,2024-06-01T09:00:00Z\n"
                + "uB,39.9951,116.3301,2024-06-01T09:10:00Z\n";
        ScenarioSpec csvSpec = registry.importFromText(DatasetFormat.GEOLIFE, aggCsv, opts);
        assertEquals(2, csvSpec.getParticipants().size());
        assertTrue(csvSpec.getTasks().size() >= 1);
        assertEquals("GEOLIFE", csvSpec.getMetadata().get("datasetFormat"));
    }

    @Test
    void testFoursquareCategoryMappingsAndHeaderlessTsv() {
        assertEquals(Arrays.asList("noise", "wifi"), FoursquareDatasetAdapter.mapCategoryToSkills("University Campus"));
        assertEquals(Arrays.asList("noise", "wifi"), FoursquareDatasetAdapter.mapCategoryToSkills("City Library"));
        assertEquals(Arrays.asList("noise", "wifi"), FoursquareDatasetAdapter.mapCategoryToSkills("High School"));
        assertEquals(Arrays.asList("traffic", "gps"), FoursquareDatasetAdapter.mapCategoryToSkills("Subway Station"));
        assertEquals(Arrays.asList("traffic", "gps"), FoursquareDatasetAdapter.mapCategoryToSkills("Bus Transit Road"));
        assertEquals(Arrays.asList("air", "temperature"), FoursquareDatasetAdapter.mapCategoryToSkills("Outdoor City Park"));
        assertEquals(Arrays.asList("air", "temperature"), FoursquareDatasetAdapter.mapCategoryToSkills("Botanical Garden Plaza"));
        assertEquals(Arrays.asList("photo", "camera"), FoursquareDatasetAdapter.mapCategoryToSkills("Art Museum"));
        assertEquals(Arrays.asList("photo", "camera"), FoursquareDatasetAdapter.mapCategoryToSkills("Historic Landmark Cafe"));
        assertEquals(Arrays.asList("sensing", "gps"), FoursquareDatasetAdapter.mapCategoryToSkills("Office Building"));

        // 6-column headerless TSV
        String headerlessTsv = ""
                + "u1\tv1\tUniversity\t34.2400\t108.9100\t2024-05-01T08:00:00Z\n"
                + "u2\tv2\tSubway Station\t34.2450\t108.9150\t2024-05-01T08:30:00Z\n"
                + "u3\tv3\tCity Park\t34.2500\t108.9200\t2024-05-01T09:00:00Z\n"
                + "u4\tv4\tMuseum\t34.2550\t108.9250\t2024-05-01T09:30:00Z\n"
                + "u5\tv5\tOffice\t34.2600\t108.9300\t2024-05-01T10:00:00Z\n";

        DatasetRegistry registry = new DatasetRegistry();
        ScenarioSpec spec = registry.importFromText(
                DatasetFormat.FOURSQUARE, headerlessTsv, DatasetImportOptions.defaultOptions()
        );
        assertEquals(5, spec.getParticipants().size());
        assertEquals(5, spec.getTasks().size());
        assertGeoMetadataAndBounds(spec, "FOURSQUARE", 100.0, 100.0);

        for (SimulatedTaskSpec task : spec.getTasks()) {
            if ("v1".equals(task.getId())) assertEquals(Arrays.asList("noise", "wifi"), task.getRequiredSkills());
            if ("v2".equals(task.getId())) assertEquals(Arrays.asList("traffic", "gps"), task.getRequiredSkills());
            if ("v3".equals(task.getId())) assertEquals(Arrays.asList("air", "temperature"), task.getRequiredSkills());
            if ("v4".equals(task.getId())) assertEquals(Arrays.asList("photo", "camera"), task.getRequiredSkills());
            if ("v5".equals(task.getId())) assertEquals(Arrays.asList("sensing", "gps"), task.getRequiredSkills());
        }
    }

    @Test
    void testTaxiTraceAdapterHeaderedAndHeaderless(@TempDir Path tempDir) throws IOException {
        String taxiCsv = "driver_id,timestamp,lat,lon\n"
                + "tx_1,2024-05-01 08:00:00,41.8902,12.4922\n"
                + "tx_1,2024-05-01 08:15:00,41.8950,12.4960\n"
                + "tx_2,2024-05-01 08:40:00,41.9028,12.4964\n"
                + "tx_2,2024-05-01 09:05:00,41.9060,12.5010\n"
                + "tx_3,2024-05-01 09:30:00,41.9105,12.4820\n"
                + "tx_4,2024-05-01 10:00:00,41.8820,12.4780\n";

        Path csvFile = tempDir.resolve("rome_taxi.csv");
        Files.write(csvFile, taxiCsv.getBytes(StandardCharsets.UTF_8));

        DatasetRegistry registry = new DatasetRegistry();
        ScenarioSpec spec = registry.importFromFile(
                DatasetFormat.TAXI, csvFile, DatasetImportOptions.defaultOptions()
        );
        assertEquals("rome_taxi", spec.getName());
        assertEquals(4, spec.getParticipants().size());
        assertTrue(spec.getTasks().size() >= 2);
        assertEquals(3, spec.getTimeSlots());
        assertGeoMetadataAndBounds(spec, "TAXI", 100.0, 100.0);

        for (SimulatedParticipantSpec p : spec.getParticipants()) {
            assertEquals(Arrays.asList("gps", "traffic", "camera"), p.getSkills());
        }
        for (SimulatedTaskSpec t : spec.getTasks()) {
            assertEquals(Arrays.asList("gps", "traffic", "camera"), t.getRequiredSkills());
        }

        // Headerless 4-column taxi CSV
        String headerless = "cab1,2024-05-01 08:00:00,41.89,12.49\ncab2,2024-05-01 09:00:00,41.91,12.51\n";
        ScenarioSpec spec2 = registry.importFromText(DatasetFormat.TAXI, headerless, DatasetImportOptions.defaultOptions());
        assertEquals(2, spec2.getParticipants().size());
        assertTrue(spec2.getTasks().size() >= 1);
    }

    @Test
    void testDatasetValidationAndEdgeCases(@TempDir Path tempDir) throws Exception {
        DatasetRegistry registry = new DatasetRegistry();

        assertThrows(IllegalArgumentException.class,
                () -> registry.loadBuiltInSample("nonexistent_sample", DatasetImportOptions.defaultOptions()));
        assertThrows(IllegalArgumentException.class,
                () -> registry.importFromText(DatasetFormat.GEOLIFE, "   ", DatasetImportOptions.defaultOptions()));
        assertThrows(IllegalArgumentException.class,
                () -> registry.importFromText(DatasetFormat.FOURSQUARE, "user_id\tvenue_id\tcategory\tlat\tlon\ttimestamp\n",
                        DatasetImportOptions.defaultOptions()));
        assertThrows(IllegalArgumentException.class,
                () -> registry.importFromText(DatasetFormat.TAXI, "bad,header,only\n", DatasetImportOptions.defaultOptions()));
        assertThrows(IOException.class,
                () -> registry.importFromFile(DatasetFormat.GEOLIFE, tempDir.resolve("missing.plt"),
                        DatasetImportOptions.defaultOptions()));
        assertThrows(IllegalArgumentException.class,
                () -> DatasetImportOptions.builder().maxTasks(0).build());
        assertThrows(IllegalArgumentException.class,
                () -> DatasetImportOptions.builder().areaWidth(-10.0).build());

        // Verify Jackson round-trip and flexible format alias deserialization
        ObjectMapper mapper = new ObjectMapper();
        DatasetImportOptions opts = DatasetImportOptions.builder()
                .scenarioName("custom-geo").maxTasks(10).maxParticipants(15).timeSlots(4).taskRadius(25.0).seed(99L).build();
        assertEquals(opts, mapper.readValue(mapper.writeValueAsString(opts), DatasetImportOptions.class));
        DatasetSummary summary = mapper.readValue(
                "{\"id\":\"s1\",\"name\":\"Sample\",\"format\":\"rome-taxi\",\"participantCount\":5,\"taskCount\":3,\"timeSlots\":2,\"recordCount\":20,\"extra\":true}",
                DatasetSummary.class
        );
        assertEquals(DatasetFormat.TAXI, summary.getFormat());
        assertEquals(20, summary.getRecordCount());
    }

    private static void assertGeoMetadataAndBounds(
            ScenarioSpec spec,
            String expectedFormat,
            double areaWidth,
            double areaHeight) {
        spec.validate();
        Map<String, Object> meta = spec.getMetadata();
        assertEquals(expectedFormat, meta.get("datasetFormat"));
        assertNotNull(meta.get("bboxMinLat"));
        assertNotNull(meta.get("bboxMaxLat"));
        assertNotNull(meta.get("bboxMinLon"));
        assertNotNull(meta.get("bboxMaxLon"));
        assertNotNull(meta.get("metersPerUnit"));
        assertTrue(((Number) meta.get("metersPerUnit")).doubleValue() > 0.0);

        for (SimulatedParticipantSpec p : spec.getParticipants()) {
            assertTrue(p.getX() >= 0.0 && p.getX() <= areaWidth, "Participant X out of bounds: " + p.getX());
            assertTrue(p.getY() >= 0.0 && p.getY() <= areaHeight, "Participant Y out of bounds: " + p.getY());
        }
        for (SimulatedTaskSpec t : spec.getTasks()) {
            assertTrue(t.getX() >= 0.0 && t.getX() <= areaWidth, "Task X out of bounds: " + t.getX());
            assertTrue(t.getY() >= 0.0 && t.getY() <= areaHeight, "Task Y out of bounds: " + t.getY());
        }
    }

    private static void assertResourceSizeUnderLimit(String resourcePath, int maxBytes) throws IOException {
        try (InputStream in = RealDatasetAdaptersTest.class.getResourceAsStream(resourcePath)) {
            assertNotNull(in, "Missing resource: " + resourcePath);
            int total = 0;
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
            }
            assertTrue(total > 0 && total < maxBytes,
                    "Resource " + resourcePath + " size " + total + " bytes must be < " + maxBytes);
        }
    }
}
