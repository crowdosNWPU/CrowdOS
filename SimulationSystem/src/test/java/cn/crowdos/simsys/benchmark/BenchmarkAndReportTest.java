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

import cn.crowdos.kernel.algorithms.AlgoFactoryAdapter;
import cn.crowdos.kernel.algorithms.PaperReference;
import cn.crowdos.kernel.algorithms.TaskAssignmentAlgo;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.kernel.system.resource.ParticipantPool;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.engine.SimulationResult;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BenchmarkAndReportTest {

    @PaperReference(
            title = "Nearest Qualified Worker Assignment",
            authors = "CrowdOS Simulation Team",
            venue = "IEEE TMC",
            year = 2025,
            category = "Spatial Assignment",
            summary = "Assigns the closest qualified available participant to each task."
    )
    static class NearestQualifiedAlgoFactory extends AlgoFactoryAdapter {

        NearestQualifiedAlgoFactory(SystemResourceCollection resourceCollection) {
            super(resourceCollection);
        }

        @Override
        public TaskAssignmentAlgo getTaskAssignmentAlgo() {
            return task -> {
                ParticipantPool pool = resourceCollection.getResourceHandler(ParticipantPool.class).getResourceView();
                Coordinate target = null;
                if (task.constraints() != null) {
                    for (cn.crowdos.kernel.constraint.Constraint c : task.constraints()) {
                        if (c instanceof POIConstraint) {
                            target = ((POIConstraint) c).getLocation();
                            break;
                        }
                    }
                }
                Participant best = null;
                double bestDist = Double.MAX_VALUE;
                for (Participant participant : pool) {
                    if (!participant.available() || !task.canAssignTo(participant)) {
                        continue;
                    }
                    double dist = 0.0;
                    if (target != null && participant.getAbility(Coordinate.class) instanceof Coordinate) {
                        dist = ((Coordinate) participant.getAbility(Coordinate.class)).distanceTo(target);
                    }
                    if (best == null || dist < bestDist) {
                        best = participant;
                        bestDist = dist;
                    }
                }
                return best == null ? Collections.<Participant>emptyList() : Collections.singletonList(best);
            };
        }
    }

    @PaperReference(
            title = "Comma Venue Formatting Test",
            authors = "Test Author",
            venue = "ACM UbiComp, Vol. 1",
            year = 2024
    )
    static class CommaVenueAlgoFactory extends AlgoFactoryAdapter {
        CommaVenueAlgoFactory(SystemResourceCollection resourceCollection) {
            super(resourceCollection);
        }
    }

    @Test
    void testBenchmarkBuiltInsAndCustomAlgorithmAndExports(@TempDir Path tempDir) throws IOException {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec scenario = generator.generate(
                SyntheticScenarioGenerator.Preset.CLUSTERED_HOTSPOTS, 2026L, 12, 8
        );

        SimulationConfig config = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(1)
                .enableReliabilitySimulation(true)
                .enableNoiseInjection(true)
                .maliciousWorkerRatio(0.15)
                .noiseStdDev(1.0)
                .build();

        BenchmarkRunner runner = new BenchmarkRunner();
        runner.registerCustomAlgorithm("NearestCustom", NearestQualifiedAlgoFactory::new);

        List<String> algorithms = Arrays.asList(
                "DefaultAlgo", "T_Most", "PTMost", "T_Random", "GGA_I", "NearestCustom"
        );
        BenchmarkReport report = runner.run(scenario, algorithms, config);

        assertEquals("clustered-hotspots", report.getScenarioName());
        assertEquals(12, report.getParticipantCount());
        assertEquals(8, report.getTaskCount());
        assertEquals(6, report.getResults().size());

        for (String algo : algorithms) {
            SimulationResult res = report.findResult(algo);
            assertNotNull(res, "Missing benchmark result for " + algo);
            assertEquals(8, res.getTotalTasks());
            assertTrue(res.getAssignedTasks() > 0, algo + " should assign at least one task");
            assertTrue(res.getAssignmentRate() > 0.0 && res.getAssignmentRate() <= 1.0);
            assertTrue(res.getCompletionRate() >= 0.0 && res.getCompletionRate() <= res.getAssignmentRate() + 1e-9);
            assertTrue(res.getTotalTravelDistance() >= 0.0);
            assertTrue(res.getTotalCost() >= 0.0);
            assertTrue(res.getRuntimeMillis() >= 0.0);
            assertTrue(res.getWorkloadGini() >= 0.0 && res.getWorkloadGini() <= 1.0);
            assertNotNull(res.getTruthMae());
        }

        assertEquals("Built-in", report.findResult("T_Most").getPaperVenue());
        assertEquals("IEEE TMC 2025", report.findResult("NearestCustom").getPaperVenue());

        // 1. Verify Markdown export
        String markdown = ReportExporter.toMarkdown(report);
        assertTrue(markdown.contains("# CrowdOS Benchmark Report: clustered-hotspots"));
        assertTrue(markdown.contains("| Algorithm | Venue/Source | Assign Rate | Complete Rate |"));
        assertTrue(markdown.contains("| NearestCustom | IEEE TMC 2025 |"));
        for (String algo : algorithms) {
            assertTrue(markdown.contains("| " + algo + " |"), "Markdown table missing row for " + algo);
        }
        Path mdFile = tempDir.resolve("report.md");
        ReportExporter.exportMarkdown(report, mdFile);
        assertEquals(markdown, new String(Files.readAllBytes(mdFile), StandardCharsets.UTF_8));

        // 2. Verify CSV export (RFC-4180)
        String csv = ReportExporter.toCsv(report);
        String[] csvLines = csv.trim().split("\\r?\\n");
        assertEquals(1 + algorithms.size(), csvLines.length);
        assertTrue(csvLines[0].startsWith("algorithm_name,paper_venue,total_tasks,"));
        for (int i = 1; i < csvLines.length; i++) {
            String[] cols = csvLines[i].split(",", -1);
            assertEquals(14, cols.length, "Expected 14 CSV columns on line " + i);
            assertDoesNotThrow(() -> Double.parseDouble(cols[5])); // assignment_rate
            assertDoesNotThrow(() -> Double.parseDouble(cols[12])); // workload_gini
            assertDoesNotThrow(() -> Double.parseDouble(cols[13])); // truth_mae
        }
        Path csvFile = tempDir.resolve("report.csv");
        ReportExporter.exportCsv(report, csvFile);
        assertEquals(csv, new String(Files.readAllBytes(csvFile), StandardCharsets.UTF_8));

        // 3. Verify JSON export & round-trip
        String json = ReportExporter.toJson(report);
        BenchmarkReport parsedFromString = ReportExporter.fromJson(json);
        assertEquals(report, parsedFromString);

        Path jsonFile = tempDir.resolve("report.json");
        ReportExporter.exportJson(report, jsonFile);
        BenchmarkReport parsedFromFile = ReportExporter.readJson(jsonFile);
        assertEquals(report, parsedFromFile);
    }

    @Test
    void testRunAllAndCsvQuotingForSpecialCharacters() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec scenario = generator.generate(
                SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 19L, 8, 5
        );

        BenchmarkRunner runner = new BenchmarkRunner();
        runner.registerCustomAlgorithm("CommaVenueAlgo", CommaVenueAlgoFactory::new);

        List<String> discovered = runner.discoverAlgorithms();
        assertTrue(discovered.contains("DefaultAlgo"));
        assertTrue(discovered.contains("T_Most"));
        assertTrue(discovered.contains("CommaVenueAlgo"));

        SimulationConfig config = SimulationConfig.builder()
                .seed(11L)
                .timeSlots(1)
                .enableReliabilitySimulation(false)
                .enableNoiseInjection(false)
                .build();

        BenchmarkReport report = runner.runAll(scenario, config);
        assertEquals(discovered.size(), report.getResults().size());

        SimulationResult commaRes = report.findResult("CommaVenueAlgo");
        assertNotNull(commaRes);
        assertEquals("ACM UbiComp, Vol. 1 2024", commaRes.getPaperVenue());

        String csv = ReportExporter.toCsv(report);
        assertTrue(csv.contains("\"ACM UbiComp, Vol. 1 2024\""),
                "CSV exporter must quote fields containing commas per RFC-4180");
        assertTrue(ReportExporter.toMarkdown(report).contains("N/A"),
                "Markdown exporter should display N/A when truthMae is null");

        assertThrows(IllegalArgumentException.class,
                () -> runner.run(scenario, Collections.<String>emptyList(), config));
    }

    @Test
    void testMultiSlotBenchmarkAndMarkdownPipeEscaping() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec dagScenario = generator.generate(
                SyntheticScenarioGenerator.Preset.DAG_WORKFLOW, 2025L, 12, 8
        );

        SimulationConfig multiSlotCfg = SimulationConfig.builder()
                .seed(7L)
                .timeSlots(0) // auto-use scenario timeSlots (6)
                .enableReliabilitySimulation(true)
                .enableNoiseInjection(false)
                .build();

        BenchmarkRunner runner = new BenchmarkRunner();
        BenchmarkReport report = runner.run(dagScenario, Arrays.asList("DefaultAlgo", "T_Most"), multiSlotCfg);

        assertEquals(6, report.getTimeSlots());
        assertEquals(2, report.getResults().size());
        assertTrue(report.findResult("DefaultAlgo").getCompletedTasks() > 0);
        assertTrue(report.findResult("T_Most").getCompletedTasks() > 0);

        // Verify Markdown pipe escaping
        BenchmarkReport pipedReport = new BenchmarkReport(
                "pipe-test", "desc", 1L, 1, 1, 1, false, false, "2026-01-01T00:00:00Z",
                Collections.singletonList(new SimulationResult(
                        "Algo|A", "Venue|2026", 1, 1, 1, 1.0, 1.0, 1.0, 1.0, 1.0, 0.5, 0.0, 0.0, null
                ))
        );
        String md = ReportExporter.toMarkdown(pipedReport);
        assertTrue(md.contains("Algo\\|A"));
        assertTrue(md.contains("Venue\\|2026"));
    }
}
