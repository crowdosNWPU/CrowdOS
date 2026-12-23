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
package cn.crowdos.simsys.experiment;

import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MultiSeedAndParameterSweepTest {

    @Test
    void testMetricSummaryExactSampleStdDevMath() {
        MetricSummary empty = MetricSummary.fromValues(Collections.<Double>emptyList());
        assertEquals(0, empty.getSampleCount());
        assertEquals(0.0, empty.getMean(), 1e-12);
        assertEquals(0.0, empty.getStdDev(), 1e-12);

        MetricSummary single = MetricSummary.fromValues(Collections.singletonList(Double.valueOf(7.5)));
        assertEquals(1, single.getSampleCount());
        assertEquals(7.5, single.getMean(), 1e-12);
        assertEquals(0.0, single.getStdDev(), 1e-12);
        assertEquals(7.5, single.getMin(), 1e-12);
        assertEquals(7.5, single.getMax(), 1e-12);

        // Values [10, 12, 23, 23]: mean = 17.0, sqDiffs = [49, 25, 36, 36] -> sum = 146
        // Unbiased sample variance = 146 / 3, sample stdDev = sqrt(146 / 3)
        MetricSummary summary = MetricSummary.fromValues(Arrays.asList(10.0, 12.0, 23.0, 23.0, null, Double.NaN));
        assertEquals(4, summary.getSampleCount());
        assertEquals(17.0, summary.getMean(), 1e-12);
        assertEquals(Math.sqrt(146.0 / 3.0), summary.getStdDev(), 1e-12);
        assertEquals(10.0, summary.getMin(), 1e-12);
        assertEquals(23.0, summary.getMax(), 1e-12);
    }

    @Test
    void testMetricKeyAndSweepParameterParsing() {
        assertEquals(MetricKey.ASSIGNMENT_RATE, MetricKey.fromString("assignmentRate"));
        assertEquals(MetricKey.ASSIGNMENT_RATE, MetricKey.fromString("assignment_rate"));
        assertEquals(MetricKey.ASSIGNMENT_RATE, MetricKey.fromString("ASSIGNMENT_RATE"));
        assertEquals(MetricKey.COMPLETION_RATE, MetricKey.fromString("completion_rate"));
        assertEquals(MetricKey.TOTAL_TRAVEL_DISTANCE, MetricKey.fromString("totalTravelDistance"));
        assertEquals(MetricKey.AVG_TRAVEL_DISTANCE, MetricKey.fromString("avg_travel_distance"));
        assertEquals(MetricKey.TOTAL_COST, MetricKey.fromString("total_cost"));
        assertEquals(MetricKey.RUNTIME_MILLIS, MetricKey.fromString("runtimeMillis"));
        assertEquals(MetricKey.WORKLOAD_STD_DEV, MetricKey.fromString("workload_std_dev"));
        assertEquals(MetricKey.WORKLOAD_GINI, MetricKey.fromString("workloadGini"));
        assertEquals(MetricKey.TRUTH_MAE, MetricKey.fromString("truth_mae"));
        assertThrows(IllegalArgumentException.class, () -> MetricKey.fromString("invalid_metric"));

        assertEquals(SweepParameter.PARTICIPANT_COUNT, SweepParameter.fromString("PARTICIPANT_COUNT"));
        assertEquals(SweepParameter.PARTICIPANT_COUNT, SweepParameter.fromString("participant_count"));
        assertEquals(SweepParameter.TASK_COUNT, SweepParameter.fromString("taskCount"));
        assertEquals(SweepParameter.MALICIOUS_RATIO, SweepParameter.fromString("malicious_ratio"));
        assertEquals(SweepParameter.RELIABILITY_FLOOR, SweepParameter.fromString("reliabilityFloor"));
        assertEquals(SweepParameter.BUDGET_SCALE, SweepParameter.fromString("budget-scale"));
        assertEquals(SweepParameter.TIME_SLOTS, SweepParameter.fromString("time_slots"));
        assertThrows(IllegalArgumentException.class, () -> SweepParameter.fromString("unknown_param"));
    }

    @Test
    void testMultiSeedBenchmarkRunnerDeterminismAndPresetMode() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec fixedScenario = generator.generate(
                SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 100L, 14, 10
        );
        SimulationConfig simConfig = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(1)
                .enableReliabilitySimulation(true)
                .enableNoiseInjection(true)
                .maliciousWorkerRatio(0.20)
                .build();

        MultiSeedBenchmarkRunner runner = new MultiSeedBenchmarkRunner();
        List<String> algos = Arrays.asList("DefaultAlgo", "T_Most", "RobustTA");

        AggregatedBenchmarkReport r1 = runner.run(fixedScenario, algos, simConfig, 42L, 3);
        AggregatedBenchmarkReport r2 = runner.run(fixedScenario, algos, simConfig, 42L, 3);

        assertEquals(Arrays.asList(42L, 43L, 44L), r1.getSeeds());
        assertEquals(3, r1.getAggregatedResults().size());
        assertEquals(9, r1.getRawRuns().size());

        for (String algo : algos) {
            AggregatedAlgorithmMetrics m1 = r1.findAggregated(algo);
            AggregatedAlgorithmMetrics m2 = r2.findAggregated(algo);
            assertNotNull(m1);
            assertNotNull(m2);
            assertEquals(3, m1.getSeedCount());
            assertEquals(m1.getAssignmentRate(), m2.getAssignmentRate());
            assertEquals(m1.getCompletionRate(), m2.getCompletionRate());
            assertEquals(m1.getTotalTravelDistance(), m2.getTotalTravelDistance());
            assertEquals(m1.getTotalCost(), m2.getTotalCost());
            assertEquals(m1.getWorkloadGini(), m2.getWorkloadGini());
            assertNotNull(m1.getTruthMae());
            assertEquals(m1.getTruthMae(), m2.getTruthMae());
        }

        // Preset mode without noise -> truthMae must be null
        SimulationConfig noNoiseCfg = SimulationConfig.builder()
                .seed(10L)
                .timeSlots(1)
                .enableReliabilitySimulation(true)
                .enableNoiseInjection(false)
                .build();
        AggregatedBenchmarkReport presetReport = runner.runPreset(
                SyntheticScenarioGenerator.Preset.MULTI_SKILL,
                Arrays.asList("DefaultAlgo", "OnlineMultiSkill"),
                noNoiseCfg,
                10L,
                2
        );
        assertEquals(2, presetReport.getAggregatedResults().size());
        assertEquals(4, presetReport.getRawRuns().size());
        assertNull(presetReport.findAggregated("DefaultAlgo").getTruthMae());
    }

    @Test
    void testAllSixSweepDimensionsOnSyntheticAndGeoLifeSample() {
        ParameterSweepRunner sweepRunner = new ParameterSweepRunner();
        List<String> algos = Arrays.asList("DefaultAlgo", "RobustTA");

        // 1. PARTICIPANT_COUNT on preset
        ParameterSweepReport pCountReport = sweepRunner.run(SweepConfig.builder()
                .parameter(SweepParameter.PARTICIPANT_COUNT)
                .values(8, 16)
                .algorithms(algos)
                .basePreset("CAMPUS_MCS")
                .baseSeed(42L)
                .seedsPerPoint(2)
                .build());
        assertEquals(2, pCountReport.getPoints().size());
        assertEquals(8, pCountReport.getPoints().get(0).getParticipantCount());
        assertEquals(16, pCountReport.getPoints().get(1).getParticipantCount());
        assertEquals("preset:CAMPUS_MCS", pCountReport.getScenarioSource());

        // 2. TASK_COUNT on preset
        ParameterSweepReport tCountReport = sweepRunner.run(SweepConfig.builder()
                .parameter(SweepParameter.TASK_COUNT)
                .values(6, 12)
                .algorithms(algos)
                .basePreset("CAMPUS_MCS")
                .baseSeed(42L)
                .seedsPerPoint(2)
                .build());
        assertEquals(6, tCountReport.getPoints().get(0).getTaskCount());
        assertEquals(12, tCountReport.getPoints().get(1).getTaskCount());

        // 3. MALICIOUS_RATIO (auto-enables noise injection)
        ParameterSweepReport maliciousReport = sweepRunner.run(SweepConfig.builder()
                .parameter(SweepParameter.MALICIOUS_RATIO)
                .values(0.0, 0.30)
                .algorithms(algos)
                .basePreset("CAMPUS_MCS")
                .baseSeed(42L)
                .seedsPerPoint(2)
                .enableNoise(false) // must be auto-enabled!
                .build());
        for (SweepPointResult pt : maliciousReport.getPoints()) {
            assertNotNull(pt.findAlgorithm("DefaultAlgo").getTruthMae(),
                    "MALICIOUS_RATIO sweep must auto-enable noise injection and produce truthMae");
        }

        // 4. RELIABILITY_FLOOR (auto-enables reliability sim)
        ParameterSweepReport relReport = sweepRunner.run(SweepConfig.builder()
                .parameter(SweepParameter.RELIABILITY_FLOOR)
                .values(0.30, 0.90)
                .algorithms(algos)
                .basePreset("ROBUST_STRESS")
                .baseSeed(42L)
                .seedsPerPoint(3)
                .enableReliability(false) // must be auto-enabled!
                .build());
        double lowRelComp = relReport.getPoints().get(0).findAlgorithm("DefaultAlgo").getCompletionRate().getMean();
        double highRelComp = relReport.getPoints().get(1).findAlgorithm("DefaultAlgo").getCompletionRate().getMean();
        assertTrue(highRelComp >= lowRelComp,
                "Higher reliability floor (" + highRelComp + ") should yield >= completion rate (" + lowRelComp + ")");

        // 5. BUDGET_SCALE
        ParameterSweepReport budgetReport = sweepRunner.run(SweepConfig.builder()
                .parameter(SweepParameter.BUDGET_SCALE)
                .values(0.6, 1.5)
                .algorithms(Arrays.asList("DefaultAlgo", "STCorrelatedMTA"))
                .basePreset("CAMPUS_MCS")
                .baseSeed(42L)
                .seedsPerPoint(2)
                .build());
        assertEquals(2, budgetReport.getPoints().size());
        assertEquals("0.60x", budgetReport.getPoints().get(0).getParameterLabel());
        assertEquals("1.50x", budgetReport.getPoints().get(1).getParameterLabel());

        // 6. TIME_SLOTS
        ParameterSweepReport slotReport = sweepRunner.run(SweepConfig.builder()
                .parameter(SweepParameter.TIME_SLOTS)
                .values(1, 4)
                .algorithms(algos)
                .basePreset("CAMPUS_MCS")
                .baseSeed(42L)
                .seedsPerPoint(2)
                .build());
        assertEquals(1, slotReport.getPoints().get(0).getTimeSlots());
        assertEquals(4, slotReport.getPoints().get(1).getTimeSlots());

        // Real dataset sweep on built-in geolife_sample across all 6 dimensions!
        for (SweepParameter param : SweepParameter.values()) {
            double[] vals;
            switch (param) {
                case PARTICIPANT_COUNT:
                    vals = new double[]{8, 20}; // test both downsampling and expansion on 16-user GeoLife!
                    break;
                case TASK_COUNT:
                    vals = new double[]{6, 14};
                    break;
                case MALICIOUS_RATIO:
                    vals = new double[]{0.0, 0.25};
                    break;
                case RELIABILITY_FLOOR:
                    vals = new double[]{0.4, 0.9};
                    break;
                case BUDGET_SCALE:
                    vals = new double[]{0.7, 1.4};
                    break;
                case TIME_SLOTS:
                default:
                    vals = new double[]{1, 3};
                    break;
            }
            ParameterSweepReport geoSweep = sweepRunner.run(SweepConfig.builder()
                    .parameter(param)
                    .values(vals)
                    .algorithms(Arrays.asList("DefaultAlgo", "TaskMe"))
                    .baseDataset(DatasetRegistry.GEOLIFE_SAMPLE_ID)
                    .baseSeed(42L)
                    .seedsPerPoint(2)
                    .build());
            assertEquals("dataset:geolife_sample", geoSweep.getScenarioSource());
            assertEquals(2, geoSweep.getPoints().size(), "GeoLife sweep failed for " + param);
            assertEquals(2, geoSweep.getPoints().get(0).getAlgorithmMetrics().size());
            if (param == SweepParameter.MALICIOUS_RATIO) {
                assertNotNull(geoSweep.getPoints().get(1).findAlgorithm("DefaultAlgo").getTruthMae());
            }
        }
    }

    @Test
    void testSweepConfigValidationErrors() {
        assertThrows(IllegalArgumentException.class, () -> SweepConfig.builder()
                .parameter(null)
                .values(1, 2)
                .build());
        assertThrows(IllegalArgumentException.class, () -> SweepConfig.builder()
                .parameter(SweepParameter.MALICIOUS_RATIO)
                .values(1.5)
                .build());
        assertThrows(IllegalArgumentException.class, () -> SweepConfig.builder()
                .parameter(SweepParameter.BUDGET_SCALE)
                .values(0.0)
                .build());
        assertThrows(IllegalArgumentException.class, () -> SweepConfig.builder()
                .parameter(SweepParameter.PARTICIPANT_COUNT)
                .values(0)
                .build());
    }

    @Test
    void testSweepConfigJacksonAliasDeserializationAndGeneratorConfigMultiSeed() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        String json = "{\"parameter\":\"malicious_ratio\",\"values\":[0.0,0.2],\"algorithms\":[\"DefaultAlgo\"],"
                + "\"basePreset\":\"CAMPUS_MCS\",\"seedsPerPoint\":2,\"unknownExtraField\":123}";
        SweepConfig parsed = mapper.readValue(json, SweepConfig.class);
        assertEquals(SweepParameter.MALICIOUS_RATIO, parsed.getParameter());
        assertEquals(Arrays.asList(0.0, 0.2), parsed.getValues());
        assertEquals(2, parsed.getSeedsPerPoint());

        MultiSeedBenchmarkRunner runner = new MultiSeedBenchmarkRunner();
        SyntheticScenarioGenerator.GeneratorConfig genCfg = SyntheticScenarioGenerator.presetConfig(
                SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 42L
        ).participantCount(10).taskCount(6);
        AggregatedBenchmarkReport report = runner.runGeneratorConfig(
                genCfg,
                Arrays.asList("DefaultAlgo", "T_Most"),
                SimulationConfig.builder().seed(42L).timeSlots(1).build(),
                100L,
                2
        );
        assertEquals(Arrays.asList(100L, 101L), report.getSeeds());
        assertEquals(10, report.getParticipantCount());
        assertEquals(6, report.getTaskCount());
        assertEquals(4, report.getRawRuns().size());
    }
}
