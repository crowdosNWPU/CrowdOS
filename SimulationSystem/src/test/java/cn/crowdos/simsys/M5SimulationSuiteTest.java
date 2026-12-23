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
package cn.crowdos.simsys;

import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.HeterogeneousNodeConstraint;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.simsys.benchmark.BenchmarkReport;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.benchmark.ReportExporter;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.engine.SimulationEngine;
import cn.crowdos.simsys.engine.SimulationResult;
import cn.crowdos.simsys.experiment.AggregatedAlgorithmMetrics;
import cn.crowdos.simsys.experiment.AggregatedBenchmarkReport;
import cn.crowdos.simsys.experiment.MetricKey;
import cn.crowdos.simsys.experiment.MultiSeedBenchmarkRunner;
import cn.crowdos.simsys.experiment.ParameterSweepReport;
import cn.crowdos.simsys.experiment.ParameterSweepRunner;
import cn.crowdos.simsys.experiment.SweepConfig;
import cn.crowdos.simsys.experiment.SweepParameter;
import cn.crowdos.simsys.experiment.SweepPointResult;
import cn.crowdos.simsys.export.BibTexExporter;
import cn.crowdos.simsys.export.LatexReportExporter;
import cn.crowdos.simsys.export.SvgChartExporter;
import cn.crowdos.simsys.export.SweepReportExporter;
import cn.crowdos.simsys.scenario.JsonScenarioIO;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SimParticipant;
import cn.crowdos.simsys.scenario.SimTask;
import cn.crowdos.simsys.scenario.SimulatedParticipantSpec;
import cn.crowdos.simsys.scenario.SimulatedTaskSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Milestone 5 simulation suite covering HMT heterogeneous scenarios ({@code HETERO_COLLAB}),
 * energy consumption &amp; depletion enforcement, Geo-DP location perturbation &amp;
 * {@link SweepParameter#PRIVACY_EPSILON} sweeps, game-theoretic IR/IC incentive evaluation
 * in {@link SimulationEngine}, M5 {@link MetricKey} null safety, and legacy contract preservation.
 */
class M5SimulationSuiteTest {

    @Test
    void testHeteroCollabPresetDeterminismDistributionAndConditionalConstraints() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec run1 = generator.generate(SyntheticScenarioGenerator.Preset.HETERO_COLLAB, 2026L);
        ScenarioSpec run2 = generator.generate(SyntheticScenarioGenerator.Preset.HETERO_COLLAB, 2026L);
        ScenarioSpec diffSeed = generator.generate(SyntheticScenarioGenerator.Preset.HETERO_COLLAB, 7777L);

        assertEquals(run1, run2, "HETERO_COLLAB must be 100% deterministic for identical seed");
        assertNotEquals(run1, diffSeed, "Different seeds must produce distinct HETERO_COLLAB scenarios");
        assertEquals(24, run1.getParticipants().size());
        assertEquals(18, run1.getTasks().size());

        // Verify ~50% HUMAN, ~25% UAV, ~25% VEHICLE distribution
        Map<NodeType, Integer> counts = new EnumMap<>(NodeType.class);
        for (NodeType type : NodeType.values()) {
            counts.put(type, Integer.valueOf(0));
        }
        for (SimulatedParticipantSpec p : run1.getParticipants()) {
            counts.put(p.getNodeType(), Integer.valueOf(counts.get(p.getNodeType()).intValue() + 1));
        }
        assertEquals(12, counts.get(NodeType.HUMAN).intValue());
        assertEquals(6, counts.get(NodeType.UAV).intValue());
        assertEquals(6, counts.get(NodeType.VEHICLE).intValue());

        // Verify SimParticipant exposes @ability NodeCapabilityCondition with proper defaults
        List<SimParticipant> simParticipants = run1.instantiateParticipants();
        for (SimParticipant sp : simParticipants) {
            assertTrue(sp.hasAbility(NodeCapabilityCondition.class));
            assertNotNull(sp.getAbility(NodeCapabilityCondition.class));
            assertEquals(sp.getSpec().getNodeType(), sp.getNodeType());
        }

        // Verify SimTask preserves exactly one POIConstraint and attaches HeterogeneousNodeConstraint ONLY when restricted
        List<SimTask> simTasks = run1.instantiateTasks();
        int restrictedCount = 0;
        int unrestrictedCount = 0;
        boolean hasAerial = false;
        boolean hasHeavyPayload = false;
        boolean hasWideCoverage = false;
        boolean hasGroundHuman = false;
        for (SimTask st : simTasks) {
            int poiCount = 0;
            int heteroCount = 0;
            for (Constraint c : st.constraints()) {
                if (c instanceof POIConstraint) {
                    poiCount++;
                } else if (c instanceof HeterogeneousNodeConstraint) {
                    heteroCount++;
                }
            }
            assertEquals(1, poiCount, "Every SimTask must preserve exactly one POIConstraint");
            if (st.getSpec().hasHeterogeneousRestrictions()) {
                assertEquals(1, heteroCount);
                assertNotNull(st.getHeterogeneousConstraint());
                restrictedCount++;
            } else {
                assertEquals(0, heteroCount, "Unrestricted task must NOT attach HeterogeneousNodeConstraint");
                assertNull(st.getHeterogeneousConstraint());
                unrestrictedCount++;
            }
            if (st.getSpec().getAllowedNodeTypes().equals(Collections.singletonList(NodeType.UAV))) {
                hasAerial = true;
            }
            if (st.getSpec().getMinPayloadCapacity() != null && st.getSpec().getMinPayloadCapacity().doubleValue() >= 20.0) {
                hasHeavyPayload = true;
            }
            if (st.getSpec().getAllowedNodeTypes().isEmpty()
                    && st.getSpec().getMinSensingRadius() != null
                    && st.getSpec().getMinSensingRadius().doubleValue() >= 18.0) {
                hasWideCoverage = true;
            }
            if (st.getSpec().getAllowedNodeTypes().equals(Collections.singletonList(NodeType.HUMAN))) {
                hasGroundHuman = true;
            }
        }
        assertTrue(restrictedCount > 0 && unrestrictedCount > 0);
        assertTrue(hasAerial && hasHeavyPayload && hasWideCoverage && hasGroundHuman);

        // Verify JSON round-trip preserves all M5 heterogeneous fields
        ScenarioSpec roundTripped = JsonScenarioIO.fromJson(JsonScenarioIO.toJson(run1));
        assertEquals(run1, roundTripped);

        // Legacy 8-arg participant defaults to HUMAN capability profile
        SimulatedParticipantSpec legacySpec = new SimulatedParticipantSpec(
                "LEGACY", 5.0, 5.0, Collections.singletonList("gps"), 0.9, 10.0, 0, true
        );
        SimParticipant legacySim = new SimParticipant(legacySpec);
        assertEquals(NodeCapabilityCondition.defaultFor(NodeType.HUMAN), legacySim.getNodeCapability());
    }

    @Test
    void testHeteroCollabEnergySimulationAndDepletionRejection() {
        // 1. Preset multi-slot execution with HeteroCollab tracks energy accurately
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec heteroScenario = generator.generate(SyntheticScenarioGenerator.Preset.HETERO_COLLAB, 42L);
        SimulationConfig energyCfg = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(3)
                .enableReliabilitySimulation(false)
                .enableEnergySimulation(true)
                .build();

        SimulationEngine engine = new SimulationEngine();
        SimulationResult heteroRes = engine.run(heteroScenario, "HeteroCollab", energyCfg);
        assertTrue(heteroRes.getAssignedTasks() > 0);
        assertTrue(heteroRes.getCompletedTasks() > 0);
        assertNotNull(heteroRes.getTotalEnergyConsumed());
        assertTrue(heteroRes.getTotalEnergyConsumed().doubleValue() > 0.0);
        assertNotNull(heteroRes.getEnergyDepletionCount());
        assertTrue(heteroRes.getEnergyDepletionCount().intValue() >= 0);

        // 2. Controlled low-battery scenario verifying depletion rejection in SimulationEngine & HeteroCollab
        // Low-battery UAV at (0,0) with battery=5.0, energyPerDistance=1.0 -> can travel at most 5 units.
        // Task T1 is at (20,0) -> requires 20.0 battery -> unreachable!
        SimulatedParticipantSpec lowBatteryUav = new SimulatedParticipantSpec(
                "UAV_LOW", 0.0, 0.0, Arrays.asList("camera", "gps"), 1.0, 10.0, 0, true,
                NodeType.UAV, Double.valueOf(5.0), Double.valueOf(140.0), Double.valueOf(40.0),
                Double.valueOf(28.0), Double.valueOf(1.0), Double.valueOf(5.0)
        );
        SimulatedTaskSpec distantTask = new SimulatedTaskSpec(
                "T_FAR", 20.0, 0.0, 50.0, Collections.singletonList("camera"),
                null, null, Collections.<String>emptyList(), 0, 1, Double.valueOf(40.0)
        );
        ScenarioSpec lowBatteryScenario = new ScenarioSpec(
                "low-battery-test", "tests energy depletion rejection", 1L, 1, 100.0, 100.0,
                Collections.singletonList(lowBatteryUav), Collections.singletonList(distantTask), null
        );

        SimulationConfig batchEnergyCfg = SimulationConfig.builder()
                .seed(1L)
                .timeSlots(1)
                .enableReliabilitySimulation(false)
                .enableEnergySimulation(true)
                .build();

        // HeteroCollab proactively refuses to assign an unreachable low-battery UAV
        SimulationResult heteroLowRes = engine.runBatch(lowBatteryScenario, "HeteroCollab", batchEnergyCfg);
        assertEquals(0, heteroLowRes.getAssignedTasks(), "HeteroCollab must reject worker unable to reach task");
        assertEquals(0, heteroLowRes.getCompletedTasks());

        // Legacy energy-unaware DefaultAlgo assigns UAV_LOW, and engine marks it failed with depletion count >= 1
        SimulationResult legacyLowRes = engine.runBatch(lowBatteryScenario, "DefaultAlgo", batchEnergyCfg);
        assertEquals(1, legacyLowRes.getAssignedTasks());
        assertEquals(0, legacyLowRes.getCompletedTasks(),
                "Engine must fail execution when assigned worker cannot reach task with current battery");
        assertNotNull(legacyLowRes.getEnergyDepletionCount());
        assertTrue(legacyLowRes.getEnergyDepletionCount().intValue() >= 1);

        // 3. Multi-slot progressive depletion: worker can reach T1 (dist 10, cost 10 of 12 battery)
        // leaving 2 battery -> cannot reach T2 (dist 10, cost 10) in slot 1!
        SimulatedParticipantSpec drainingWorker = new SimulatedParticipantSpec(
                "UAV_DRAIN", 0.0, 0.0, Collections.singletonList("gps"), 1.0, 8.0, 0, true,
                NodeType.UAV, Double.valueOf(12.0), Double.valueOf(140.0), Double.valueOf(40.0),
                Double.valueOf(28.0), Double.valueOf(1.0), Double.valueOf(5.0)
        );
        SimulatedTaskSpec slot0Task = new SimulatedTaskSpec(
                "T_SLOT0", 10.0, 0.0, 50.0, Collections.singletonList("gps"),
                null, null, Collections.<String>emptyList(), 0, 0, Double.valueOf(30.0)
        );
        SimulatedTaskSpec slot1Task = new SimulatedTaskSpec(
                "T_SLOT1", 20.0, 0.0, 50.0, Collections.singletonList("gps"),
                null, null, Collections.<String>emptyList(), 1, 1, Double.valueOf(30.0)
        );
        ScenarioSpec drainScenario = new ScenarioSpec(
                "multi-slot-drain", "battery depletes across slots", 1L, 2, 100.0, 100.0,
                Collections.singletonList(drainingWorker), Arrays.asList(slot0Task, slot1Task), null
        );
        SimulationConfig twoSlotEnergy = SimulationConfig.builder()
                .seed(1L)
                .timeSlots(2)
                .enableReliabilitySimulation(false)
                .enableEnergySimulation(true)
                .build();
        SimulationResult drainRes = engine.run(drainScenario, "DefaultAlgo", twoSlotEnergy);
        assertEquals(1, drainRes.getCompletedTasks(), "Only slot 0 task should complete before battery runs low");
        assertEquals(10.0, drainRes.getTotalEnergyConsumed().doubleValue(), 1e-6);
        assertTrue(drainRes.getEnergyDepletionCount().intValue() >= 1);

        // When enableEnergySimulation is disabled on non-hetero scenario, energy metrics stay null
        SimulationResult disabledEnergyRes = engine.runBatch(
                lowBatteryScenario,
                "DefaultAlgo",
                SimulationConfig.builder().seed(1L).timeSlots(1).enableEnergySimulation(false).build()
        );
        assertNull(disabledEnergyRes.getTotalEnergyConsumed());
        assertNull(disabledEnergyRes.getEnergyDepletionCount());
    }

    @Test
    void testGeoDpPrivacyEpsilonSweepAndTrueCoordinateEvaluation() {
        ParameterSweepRunner sweepRunner = new ParameterSweepRunner();
        SweepConfig sweepCfg = SweepConfig.builder()
                .parameter(SweepParameter.PRIVACY_EPSILON)
                .values(0.1, 0.5, 1.0, 3.0)
                .algorithms(Arrays.asList("DefaultAlgo", "T_Most", "HeteroCollab"))
                .basePreset("CAMPUS_MCS")
                .baseSeed(42L)
                .seedsPerPoint(2)
                .build();

        ParameterSweepReport report = sweepRunner.run(sweepCfg);
        assertEquals(SweepParameter.PRIVACY_EPSILON, report.getParameter());
        assertEquals("Geo-DP Epsilon", report.getParameterLabel());
        assertEquals("eps", report.getParameterUnit());
        assertEquals(4, report.getPoints().size());

        SweepPointResult smallEpsPoint = report.getPoints().get(0); // eps = 0.1
        SweepPointResult largeEpsPoint = report.getPoints().get(3); // eps = 3.0

        for (String algo : Arrays.asList("DefaultAlgo", "T_Most", "HeteroCollab")) {
            AggregatedAlgorithmMetrics smallMetrics = smallEpsPoint.findAlgorithm(algo);
            AggregatedAlgorithmMetrics largeMetrics = largeEpsPoint.findAlgorithm(algo);
            Double smallPerturb = MetricKey.MEAN_PERTURBATION_DISTANCE.extractMean(smallMetrics);
            Double largePerturb = MetricKey.MEAN_PERTURBATION_DISTANCE.extractMean(largeMetrics);
            assertNotNull(smallPerturb, "meanPerturbationDistance must be populated for " + algo);
            assertNotNull(largePerturb, "meanPerturbationDistance must be populated for " + algo);
            assertTrue(smallPerturb.doubleValue() > largePerturb.doubleValue() * 5.0,
                    "Small eps (0.1) perturbation (" + smallPerturb
                            + ") must be much larger than large eps (3.0) perturbation (" + largePerturb + ")");
        }

        // Verify exporters work seamlessly with PRIVACY_EPSILON and MEAN_PERTURBATION_DISTANCE
        String sweepLatex = LatexReportExporter.toLatexTable(report, MetricKey.MEAN_PERTURBATION_DISTANCE);
        assertTrue(sweepLatex.contains("Mean Perturbation Distance"));
        assertTrue(sweepLatex.contains("\\toprule"));

        String sweepSvg = SvgChartExporter.toSweepLineChartSvg(report, MetricKey.MEAN_PERTURBATION_DISTANCE);
        assertTrue(sweepSvg.contains("<svg") && sweepSvg.contains("Mean Perturbation Distance"));

        // Verify SweepConfig validation for PRIVACY_EPSILON
        assertDoesNotThrow(() -> SweepConfig.builder()
                .parameter(SweepParameter.PRIVACY_EPSILON)
                .values(1.0, 3.0)
                .build());
        assertThrows(IllegalArgumentException.class, () -> SweepConfig.builder()
                .parameter(SweepParameter.PRIVACY_EPSILON)
                .values(0.0)
                .build());
        assertThrows(IllegalArgumentException.class, () -> SweepConfig.builder()
                .parameter(SweepParameter.PRIVACY_EPSILON)
                .values(-0.5)
                .build());

        // Verify SweepParameter aliases
        assertEquals(SweepParameter.PRIVACY_EPSILON, SweepParameter.fromString("privacyEpsilon"));
        assertEquals(SweepParameter.PRIVACY_EPSILON, SweepParameter.fromString("PRIVACY_EPSILON"));
        assertEquals(SweepParameter.PRIVACY_EPSILON, SweepParameter.fromString("eps"));
        assertEquals(SweepParameter.PRIVACY_EPSILON, SweepParameter.fromString("privacy_epsilon"));

        // Verify true-coordinate physical travel distance & determinism under Geo-DP perturbation
        SimulatedParticipantSpec singleWorker = new SimulatedParticipantSpec(
                "W_TRUE", 0.0, 0.0, Collections.singletonList("gps"), 1.0, 5.0, 0, true
        );
        SimulatedTaskSpec singleTask = new SimulatedTaskSpec(
                "T_TRUE", 10.0, 0.0, 200.0, Collections.singletonList("gps"),
                null, null, Collections.<String>emptyList(), 0, 1, Double.valueOf(25.0)
        );
        ScenarioSpec geoTrueScenario = new ScenarioSpec(
                "geo-true-dist", "verifies physical travel distance uses true coordinates",
                1L, 1, 200.0, 200.0,
                Collections.singletonList(singleWorker), Collections.singletonList(singleTask), null
        );
        SimulationEngine engine = new SimulationEngine();
        SimulationConfig dpCfg = SimulationConfig.builder()
                .seed(99L)
                .timeSlots(1)
                .enableReliabilitySimulation(false)
                .locationPrivacyEpsilon(Double.valueOf(0.5))
                .build();
        SimulationResult dpRun1 = engine.runBatch(geoTrueScenario, "DefaultAlgo", dpCfg);
        SimulationResult dpRun2 = engine.runBatch(geoTrueScenario, "DefaultAlgo", dpCfg);
        assertEquals(dpRun1.getMeanPerturbationDistance(), dpRun2.getMeanPerturbationDistance());
        assertNotNull(dpRun1.getMeanPerturbationDistance());
        assertTrue(dpRun1.getMeanPerturbationDistance().doubleValue() > 0.0);
        assertEquals(10.0, dpRun1.getTotalTravelDistance(), 1e-9,
                "Physical travel distance must be evaluated against true coordinates, not perturbed coordinates");

        // Disabled epsilon (0.0 or null) yields null meanPerturbationDistance
        SimulationResult zeroEpsRun = engine.runBatch(
                geoTrueScenario,
                "DefaultAlgo",
                SimulationConfig.builder().seed(99L).timeSlots(1).locationPrivacyEpsilon(Double.valueOf(0.0)).build()
        );
        assertNull(zeroEpsRun.getMeanPerturbationDistance());
    }

    @Test
    void testStackelbergAndPrivacyAuctionIncentiveEvaluationInEngine() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec scenario = generator.generate(SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 2026L, 16, 10);

        SimulationEngine engine = new SimulationEngine();
        SimulationConfig defaultCfg = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(1)
                .enableReliabilitySimulation(false)
                .enableIncentiveEvaluation(false)
                .build();

        // StackelbergIncentive auto-evaluates incentives even with default flag
        SimulationResult stackelbergRes = engine.run(scenario, "StackelbergIncentive", defaultCfg);
        assertTrue(stackelbergRes.getAssignedTasks() > 0);
        assertNotNull(stackelbergRes.getAvgWorkerUtility());
        assertNotNull(stackelbergRes.getPlatformUtility());
        assertNotNull(stackelbergRes.getBudgetUtilization());
        assertNotNull(stackelbergRes.getIrSatisfactionRate());
        assertNotNull(stackelbergRes.getMaxTruthfulnessRegret());
        assertEquals(1.0, stackelbergRes.getIrSatisfactionRate().doubleValue(), 1e-9,
                "StackelbergIncentive must guarantee IR = 1.0");
        assertTrue(stackelbergRes.getMaxTruthfulnessRegret().doubleValue() <= 1e-6,
                "StackelbergIncentive must guarantee DSIC regret <= 1e-6, got: "
                        + stackelbergRes.getMaxTruthfulnessRegret());
        assertTrue(stackelbergRes.getAvgWorkerUtility().doubleValue() >= -1e-9);
        assertTrue(stackelbergRes.getBudgetUtilization().doubleValue() >= 0.0
                && stackelbergRes.getBudgetUtilization().doubleValue() <= 1.0 + 1e-9);

        // PrivacyTruthfulAuction auto-evaluates truthful auction IR = 1.0 & IC regret <= 1e-6
        SimulationResult auctionRes = engine.run(scenario, "PrivacyTruthfulAuction", defaultCfg);
        assertNotNull(auctionRes.getIrSatisfactionRate());
        assertNotNull(auctionRes.getMaxTruthfulnessRegret());
        assertEquals(1.0, auctionRes.getIrSatisfactionRate().doubleValue(), 1e-9);
        assertTrue(auctionRes.getMaxTruthfulnessRegret().doubleValue() <= 1e-6,
                "PrivacyTruthfulAuction must guarantee DSIC regret <= 1e-6, got: "
                        + auctionRes.getMaxTruthfulnessRegret());

        // Non-incentive algorithm leaves incentive fields null when enableIncentiveEvaluation is false
        SimulationResult defaultDisabled = engine.run(scenario, "DefaultAlgo", defaultCfg);
        assertNull(defaultDisabled.getAvgWorkerUtility());
        assertNull(defaultDisabled.getPlatformUtility());
        assertNull(defaultDisabled.getBudgetUtilization());
        assertNull(defaultDisabled.getIrSatisfactionRate());
        assertNull(defaultDisabled.getMaxTruthfulnessRegret());
        assertNull(defaultDisabled.getMeanPerturbationDistance());
        assertNull(defaultDisabled.getTotalEnergyConsumed());
        assertNull(defaultDisabled.getEnergyDepletionCount());

        // Non-incentive algorithm with enableIncentiveEvaluation=true audits FirstPriceBaseline (positive regret)
        SimulationConfig evalEnabledCfg = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(1)
                .enableReliabilitySimulation(false)
                .enableIncentiveEvaluation(true)
                .build();
        SimulationResult defaultAudited = engine.run(scenario, "DefaultAlgo", evalEnabledCfg);
        assertNotNull(defaultAudited.getAvgWorkerUtility());
        assertNotNull(defaultAudited.getPlatformUtility());
        assertNotNull(defaultAudited.getBudgetUtilization());
        assertNotNull(defaultAudited.getIrSatisfactionRate());
        assertNotNull(defaultAudited.getMaxTruthfulnessRegret());
        assertTrue(defaultAudited.getMaxTruthfulnessRegret().doubleValue() > 1e-6,
                "First-price pay-as-bid baseline should exhibit positive bid-shading regret");

        // Multi-slot StackelbergIncentive also maintains IR=1.0 & IC regret<=1e-6
        SimulationConfig multiSlotCfg = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(4)
                .enableReliabilitySimulation(false)
                .build();
        SimulationResult multiStackelberg = engine.run(scenario, "StackelbergIncentive", multiSlotCfg);
        assertEquals(1.0, multiStackelberg.getIrSatisfactionRate().doubleValue(), 1e-9);
        assertTrue(multiStackelberg.getMaxTruthfulnessRegret().doubleValue() <= 1e-6);
    }

    @Test
    void testMetricKeyNullSafetyMultiSeedAggregationAndLegacyCsvColumnPreservation() {
        // Verify all 7 new MetricKey entries parse cleanly and handle null inputs without NPE
        MetricKey[] newKeys = new MetricKey[]{
                MetricKey.MEAN_PERTURBATION_DISTANCE,
                MetricKey.TOTAL_ENERGY_CONSUMED,
                MetricKey.AVG_WORKER_UTILITY,
                MetricKey.PLATFORM_UTILITY,
                MetricKey.BUDGET_UTILIZATION,
                MetricKey.IR_SATISFACTION_RATE,
                MetricKey.MAX_TRUTHFULNESS_REGRET
        };
        SimulationResult emptyRes = new SimulationResult();
        AggregatedAlgorithmMetrics emptyAgg = new AggregatedAlgorithmMetrics();
        for (MetricKey key : newKeys) {
            assertEquals(key, MetricKey.fromString(key.name()));
            assertEquals(key, MetricKey.fromString(key.getKey()));
            assertNull(key.extract(null));
            assertNull(key.extract(emptyRes));
            assertNull(key.extractMean(null));
            assertNull(key.extractMean(emptyAgg));
            assertNull(key.extractStd(null));
            assertNull(key.extractStd(emptyAgg));
        }

        // Verify MultiSeedBenchmarkRunner propagates M5 flags & aggregates M5 metrics cleanly
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec heteroScenario = generator.generate(SyntheticScenarioGenerator.Preset.HETERO_COLLAB, 100L, 16, 12);
        SimulationConfig fullM5Cfg = SimulationConfig.builder()
                .seed(10L)
                .timeSlots(1)
                .enableReliabilitySimulation(false)
                .locationPrivacyEpsilon(Double.valueOf(1.0))
                .enableEnergySimulation(true)
                .enableIncentiveEvaluation(true)
                .build();

        MultiSeedBenchmarkRunner multiRunner = new MultiSeedBenchmarkRunner();
        AggregatedBenchmarkReport aggReport = multiRunner.run(
                heteroScenario,
                Arrays.asList("HeteroCollab", "StackelbergIncentive", "PrivacyTruthfulAuction"),
                fullM5Cfg,
                10L,
                2
        );

        AggregatedAlgorithmMetrics stackAgg = aggReport.findAggregated("StackelbergIncentive");
        assertNotNull(stackAgg);
        assertNotNull(MetricKey.MEAN_PERTURBATION_DISTANCE.extractMean(stackAgg));
        assertNotNull(MetricKey.TOTAL_ENERGY_CONSUMED.extractMean(stackAgg));
        assertNotNull(stackAgg.getEnergyDepletionCount());
        assertNotNull(MetricKey.AVG_WORKER_UTILITY.extractMean(stackAgg));
        assertNotNull(MetricKey.PLATFORM_UTILITY.extractMean(stackAgg));
        assertNotNull(MetricKey.BUDGET_UTILIZATION.extractMean(stackAgg));
        assertEquals(1.0, MetricKey.IR_SATISFACTION_RATE.extractMean(stackAgg).doubleValue(), 1e-9);
        assertTrue(MetricKey.MAX_TRUTHFULNESS_REGRET.extractMean(stackAgg).doubleValue() <= 1e-6);

        // JSON round-trip of AggregatedBenchmarkReport preserves all M5 MetricSummaries
        AggregatedBenchmarkReport roundTrippedAgg =
                SweepReportExporter.aggregatedFromJson(SweepReportExporter.toJson(aggReport));
        assertEquals(aggReport, roundTrippedAgg);

        // Verify exact legacy CSV column counts: 14 / 21 / 24
        BenchmarkRunner benchRunner = new BenchmarkRunner();
        List<String> discovered = benchRunner.discoverAlgorithms();
        assertTrue(discovered.contains("HeteroCollab"));
        assertTrue(discovered.contains("StackelbergIncentive"));
        assertTrue(discovered.size() >= 13);

        BenchmarkReport singleReport = benchRunner.run(
                heteroScenario, Arrays.asList("HeteroCollab", "StackelbergIncentive"), fullM5Cfg
        );
        String singleCsv = ReportExporter.toCsv(singleReport);
        assertEquals(14, singleCsv.trim().split("\\r?\\n")[0].split(",", -1).length);
        assertEquals(14, singleCsv.trim().split("\\r?\\n")[1].split(",", -1).length);

        String aggCsv = SweepReportExporter.toCsv(aggReport);
        assertEquals(21, aggCsv.trim().split("\\r?\\n")[0].split(",", -1).length);
        assertEquals(21, aggCsv.trim().split("\\r?\\n")[1].split(",", -1).length);

        ParameterSweepReport sweepReport = new ParameterSweepRunner().run(SweepConfig.builder()
                .parameter(SweepParameter.PRIVACY_EPSILON)
                .values(0.5, 2.0)
                .algorithms(Arrays.asList("HeteroCollab", "StackelbergIncentive"))
                .baseScenario(heteroScenario)
                .baseSeed(10L)
                .seedsPerPoint(2)
                .build());
        String sweepCsv = SweepReportExporter.toCsv(sweepReport);
        assertEquals(24, sweepCsv.trim().split("\\r?\\n")[0].split(",", -1).length);
        assertEquals(24, sweepCsv.trim().split("\\r?\\n")[1].split(",", -1).length);

        // Verify BibTexExporter never fabricates paper citations for HeteroCollab or StackelbergIncentive
        String bib = BibTexExporter.toBibTex(Arrays.asList("HeteroCollab", "StackelbergIncentive"));
        assertTrue(bib.contains("@misc{crowdos_nwpu,"));
        assertFalse(bib.contains("@article{"));
        assertFalse(bib.contains("@inproceedings{"));
    }
}
