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
package cn.crowdos.simsys;

import cn.crowdos.dataservice.quality.OutlierFilteredMeanEvaluator;
import cn.crowdos.dataservice.quality.WeightedTruthDiscoveryEvaluator;
import cn.crowdos.simsys.benchmark.BenchmarkReport;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.benchmark.ReportExporter;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.engine.SimulationEngine;
import cn.crowdos.simsys.engine.SimulationResult;
import cn.crowdos.simsys.engine.TruthEvaluationAdapter;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Cross-module Milestone 1 end-to-end integration test verifying that {@code SimulationSystem}
 * drives all 5 built-in kernel algorithms and all 6 SPI paper algorithms from {@code ALGO},
 * and seamlessly integrates {@code DataService} TRO quality evaluators via {@link TruthEvaluationAdapter}.
 */
class EndToEndIntegrationTest {

    private static final List<String> EXPECTED_ALL_ELEVEN_ALGORITHMS = Arrays.asList(
            "DefaultAlgo",
            "T_Most",
            "PTMost",
            "T_Random",
            "GGA_I",
            "STCorrelatedMTA",
            "CompactDAG",
            "OnlineMultiSkill",
            "RobustTA",
            "TaskMe",
            "PrivacyTruthfulAuction"
    );

    private static final List<String> PAPER_ALGORITHMS = Arrays.asList(
            "STCorrelatedMTA",
            "CompactDAG",
            "OnlineMultiSkill",
            "RobustTA",
            "TaskMe",
            "PrivacyTruthfulAuction"
    );

    @Test
    void testBenchmarkRunnerRunAllDiscoversAndExecutesAllElevenAlgorithmsWithPaperVenues() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec scenario = generator.generate(
                SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 2026L, 14, 10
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
        List<String> discovered = runner.discoverAlgorithms();
        for (String expected : EXPECTED_ALL_ELEVEN_ALGORITHMS) {
            assertTrue(discovered.contains(expected),
                    "Expected CrowdKernel SPI/built-in algorithm not discovered: " + expected);
        }

        BenchmarkReport report = runner.runAll(scenario, config);
        assertTrue(report.getResults().size() >= EXPECTED_ALL_ELEVEN_ALGORITHMS.size());

        for (String algo : EXPECTED_ALL_ELEVEN_ALGORITHMS) {
            SimulationResult result = report.findResult(algo);
            assertNotNull(result, "Missing SimulationResult for algorithm: " + algo);
            assertEquals(10, result.getTotalTasks());
            assertTrue(result.getAssignedTasks() > 0, algo + " should assign at least one task");
            assertTrue(result.getAssignmentRate() > 0.0 && result.getAssignmentRate() <= 1.0);
            assertTrue(result.getCompletionRate() >= 0.0 && result.getCompletionRate() <= result.getAssignmentRate() + 1e-9);
            assertTrue(result.getTotalTravelDistance() >= 0.0);
            assertTrue(result.getTotalCost() >= 0.0);
            assertTrue(result.getRuntimeMillis() >= 0.0);
            assertTrue(result.getWorkloadGini() >= 0.0 && result.getWorkloadGini() <= 1.0);
            assertNotNull(result.getTruthMae(), algo + " should produce truthMae when noise injection is enabled");
        }

        // Verify @PaperReference venue metadata is propagated for all 6 NWPU paper algorithms
        for (String paperAlgo : PAPER_ALGORITHMS) {
            SimulationResult res = report.findResult(paperAlgo);
            assertNotNull(res.getPaperVenue());
            assertNotEquals("Built-in", res.getPaperVenue(), paperAlgo + " must carry @PaperReference venue");
            assertNotEquals("Custom", res.getPaperVenue(), paperAlgo + " must carry @PaperReference venue");
            assertTrue(
                    res.getPaperVenue().contains("IEEE TMC") || res.getPaperVenue().contains("ACM UbiComp"),
                    "Unexpected venue for " + paperAlgo + ": " + res.getPaperVenue()
            );
        }

        // Verify Markdown, CSV, and JSON report exports contain all 11 algorithms and paper venues
        String markdown = ReportExporter.toMarkdown(report);
        for (String algo : EXPECTED_ALL_ELEVEN_ALGORITHMS) {
            assertTrue(markdown.contains("| " + algo + " |"), "Markdown report missing row for " + algo);
        }
        assertTrue(markdown.contains("IEEE TMC 2019"));
        assertTrue(markdown.contains("IEEE TMC 2022"));
        assertTrue(markdown.contains("IEEE TMC 2023"));
        assertTrue(markdown.contains("ACM UbiComp 2016"));

        String csv = ReportExporter.toCsv(report);
        String[] csvLines = csv.trim().split("\\r?\\n");
        assertEquals(1 + report.getResults().size(), csvLines.length);

        BenchmarkReport roundTripped = ReportExporter.fromJson(ReportExporter.toJson(report));
        assertEquals(report, roundTripped);
    }

    @Test
    void testSimulationEngineWithDataServiceTroQualityEvaluatorsUnderMaliciousNoise() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec scenario = generator.generate(
                SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 108L, 24, 12
        );

        SimulationConfig noisyConfig = SimulationConfig.builder()
                .seed(77L)
                .timeSlots(1)
                .enableReliabilitySimulation(false)
                .enableNoiseInjection(true)
                .maliciousWorkerRatio(0.25)
                .noiseStdDev(1.0)
                .maliciousBias(40.0)
                .build();

        WeightedTruthDiscoveryEvaluator truthDiscovery = new WeightedTruthDiscoveryEvaluator();
        TruthEvaluationAdapter truthDiscoveryAdapter = (taskId, submissions) ->
                truthDiscovery.evaluate(taskId, submissions).getAggregatedNumericTruth();

        OutlierFilteredMeanEvaluator outlierFilteredMean = new OutlierFilteredMeanEvaluator();
        TruthEvaluationAdapter outlierFilteredAdapter = (taskId, submissions) ->
                outlierFilteredMean.evaluate(taskId, submissions).getAggregatedNumericTruth();

        SimulationResult truthDiscoveryResult = new SimulationEngine(truthDiscoveryAdapter)
                .runBatch(scenario, "DefaultAlgo", noisyConfig);
        SimulationResult outlierFilteredResult = new SimulationEngine(outlierFilteredAdapter)
                .runBatch(scenario, "DefaultAlgo", noisyConfig);
        SimulationResult naiveMeanResult = new SimulationEngine(TruthEvaluationAdapter.mean())
                .runBatch(scenario, "DefaultAlgo", noisyConfig);

        assertNotNull(truthDiscoveryResult.getTruthMae());
        assertNotNull(outlierFilteredResult.getTruthMae());
        assertNotNull(naiveMeanResult.getTruthMae());

        double wtdMae = truthDiscoveryResult.getTruthMae().doubleValue();
        double ofmMae = outlierFilteredResult.getTruthMae().doubleValue();
        double meanMae = naiveMeanResult.getTruthMae().doubleValue();

        assertTrue(Double.isFinite(wtdMae) && wtdMae >= 0.0);
        assertTrue(Double.isFinite(ofmMae) && ofmMae >= 0.0);
        assertTrue(wtdMae < 3.0, "WeightedTruthDiscoveryEvaluator should achieve low MAE, got: " + wtdMae);
        assertTrue(ofmMae < 3.0, "OutlierFilteredMeanEvaluator should achieve low MAE, got: " + ofmMae);
        assertTrue(wtdMae < meanMae,
                "WeightedTruthDiscoveryEvaluator (" + wtdMae + ") should beat naive mean (" + meanMae + ")");
        assertTrue(ofmMae < meanMae,
                "OutlierFilteredMeanEvaluator (" + ofmMae + ") should beat naive mean (" + meanMae + ")");

        // Also verify RobustTA with DataService TRO evaluator works cleanly end-to-end
        ScenarioSpec stressScenario = generator.generate(
                SyntheticScenarioGenerator.Preset.ROBUST_STRESS, 99L, 24, 12
        );
        SimulationConfig stressConfig = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(1)
                .enableReliabilitySimulation(true)
                .enableNoiseInjection(true)
                .maliciousWorkerRatio(0.20)
                .noiseStdDev(1.0)
                .maliciousBias(30.0)
                .build();
        SimulationResult robustResult = new SimulationEngine(outlierFilteredAdapter)
                .runBatch(stressScenario, "RobustTA", stressConfig);
        SimulationResult greedyResult = new SimulationEngine(outlierFilteredAdapter)
                .runBatch(stressScenario, "T_Most", stressConfig);

        assertEquals("IEEE TMC 2023", robustResult.getPaperVenue());
        assertNotNull(robustResult.getTruthMae());
        assertTrue(robustResult.getCompletionRate() >= greedyResult.getCompletionRate(),
                "RobustTA completionRate (" + robustResult.getCompletionRate()
                        + ") should be >= T_Most (" + greedyResult.getCompletionRate() + ")");
    }
}
