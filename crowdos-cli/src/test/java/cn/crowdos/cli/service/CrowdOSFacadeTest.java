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
package cn.crowdos.cli.service;

import cn.crowdos.simsys.dataset.DatasetFormat;
import cn.crowdos.simsys.dataset.DatasetImportOptions;
import cn.crowdos.simsys.dataset.DatasetSummary;
import cn.crowdos.simsys.experiment.AggregatedBenchmarkReport;
import cn.crowdos.simsys.experiment.MetricKey;
import cn.crowdos.simsys.experiment.SweepConfig;
import cn.crowdos.simsys.experiment.SweepParameter;
import cn.crowdos.simsys.scenario.CsvScenarioLoader;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrowdOSFacadeTest {

    @Test
    void shouldLoadScenarioFromCsvAndRunAssignment(@TempDir Path tempDir) throws Exception {
        CrowdOSFacade facade = new CrowdOSFacade();
        ScenarioSpec generated = facade.generateScenario("campus-mcs", 123L, 5, 8, null);

        Path participantsCsv = tempDir.resolve("participants.csv");
        Path tasksCsv = tempDir.resolve("tasks.csv");
        CsvScenarioLoader.exportScenario(generated, participantsCsv, tasksCsv);

        ScenarioSpec loaded = facade.loadScenarioFromCsv(participantsCsv, tasksCsv, "csv-test");
        assertEquals("csv-test", loaded.getName());
        assertEquals(5, loaded.getTasks().size());
        assertEquals(8, loaded.getParticipants().size());

        // Inline JSON loading
        String json = facade.scenarioToJson(loaded);
        ScenarioSpec fromInline = facade.loadScenario(null, json);
        assertEquals(5, fromInline.getTasks().size());

        AssignmentRunResult assignment = facade.runAssignment("STCorrelatedMTA", fromInline, null);
        assertEquals("STCorrelatedMTA", assignment.getAlgorithm());
        assertTrue(assignment.getAssignedTasks() > 0);
    }

    @Test
    void shouldRejectInvalidPluginScaffoldNamesAndPackages(@TempDir Path tempDir) {
        CrowdOSFacade facade = new CrowdOSFacade();
        assertThrows(IllegalArgumentException.class,
                () -> facade.scaffoldPlugin("123Bad", "cn.example.crowdos", tempDir));
        assertThrows(IllegalArgumentException.class,
                () -> facade.scaffoldPlugin("GoodAlgo", "bad..pkg", tempDir));
        assertThrows(IllegalArgumentException.class,
                () -> CrowdOSFacade.parsePreset("NO_SUCH_PRESET"));
    }

    @Test
    void shouldSupportBuiltInDatasetsMultiSeedBenchmarksAndParameterSweeps(@TempDir Path tempDir) throws Exception {
        CrowdOSFacade facade = new CrowdOSFacade();

        List<DatasetSummary> datasets = facade.listBuiltInDatasets();
        assertEquals(2, datasets.size());

        Path importedJson = tempDir.resolve("geolife.json");
        ScenarioSpec geolife = facade.importDataset(
                DatasetFormat.GEOLIFE,
                null,
                "geolife_sample",
                null,
                DatasetImportOptions.builder().maxTasks(8).maxParticipants(10).timeSlots(2).seed(42L).build(),
                importedJson
        );
        assertTrue(Files.exists(importedJson));
        assertTrue(geolife.getParticipants().size() <= 10);
        assertTrue(geolife.getTasks().size() <= 8);

        AggregatedBenchmarkReport agg = facade.runMultiSeedBenchmark(
                Arrays.asList("RobustTA", "T_Most"),
                geolife,
                42L,
                3,
                2,
                true,
                false
        );
        assertEquals(3, agg.getSeeds().size());
        assertEquals(2, agg.getAggregatedResults().size());
        assertTrue(facade.formatAggregatedBenchmark(agg, "md", MetricKey.COMPLETION_RATE).contains("RobustTA"));
        assertTrue(facade.formatAggregatedBenchmark(agg, "csv", MetricKey.COMPLETION_RATE).contains("completion_rate_mean"));
        assertTrue(facade.formatAggregatedBenchmark(agg, "json", MetricKey.COMPLETION_RATE).contains("\"aggregatedResults\""));
        assertTrue(facade.formatAggregatedBenchmark(agg, "latex", MetricKey.COMPLETION_RATE).contains("\\begin{table*}"));
        assertTrue(facade.formatAggregatedBenchmark(agg, "bibtex", MetricKey.COMPLETION_RATE).contains("@misc{crowdos_nwpu"));
        assertTrue(facade.formatAggregatedBenchmark(agg, "svg", MetricKey.COMPLETION_RATE).contains("<svg "));

        SweepConfig sweepConfig = SweepConfig.builder()
                .parameter(SweepParameter.PARTICIPANT_COUNT)
                .values(8.0, 14.0)
                .algorithms(Arrays.asList("RobustTA", "T_Most"))
                .basePreset("CAMPUS_MCS")
                .baseSeed(42L)
                .seedsPerPoint(2)
                .timeSlots(1)
                .enableReliability(true)
                .build();
        SweepRunOutput sweepOut = facade.runParameterSweep(sweepConfig, MetricKey.COMPLETION_RATE, "latex");
        assertNotNull(sweepOut.getReport());
        assertEquals(2, sweepOut.getReport().getPoints().size());
        assertEquals(sweepOut.getLatex(), sweepOut.getFormattedText());
        assertTrue(sweepOut.getMarkdown().contains("| RobustTA"));
        assertTrue(sweepOut.getCsv().contains("PARTICIPANT_COUNT"));
        assertTrue(sweepOut.getLatex().contains("\\begin{table*}"));
        assertTrue(sweepOut.getBibtex().contains("@misc{crowdos_nwpu"));
        assertTrue(sweepOut.getSvg().contains("<svg "));
    }
}
