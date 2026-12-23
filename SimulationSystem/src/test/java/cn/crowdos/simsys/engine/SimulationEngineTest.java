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
package cn.crowdos.simsys.engine;

import cn.crowdos.kernel.algorithms.AlgoFactoryAdapter;
import cn.crowdos.kernel.algorithms.TaskAssignmentAlgo;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.system.resource.ParticipantPool;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SimulatedParticipantSpec;
import cn.crowdos.simsys.scenario.SimulatedTaskSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SimulationEngineTest {

    @Test
    void testTruthEvaluationAdaptersHandleOutliersAndEdgeCases() {
        List<TaskSubmission> submissions = Arrays.asList(
                TaskSubmission.numeric("T1", "W1", 20.0, 1000L),
                TaskSubmission.numeric("T1", "W2", 21.0, 1000L),
                TaskSubmission.numeric("T1", "W3", 19.5, 1000L),
                TaskSubmission.numeric("T1", "W4", 20.5, 1000L),
                TaskSubmission.numeric("T1", "W5", 200.0, 1000L) // malicious outlier
        );

        double median = TruthEvaluationAdapter.median().evaluateTruth("T1", submissions).doubleValue();
        double trimmed = TruthEvaluationAdapter.trimmedMean(0.2).evaluateTruth("T1", submissions).doubleValue();
        double mean = TruthEvaluationAdapter.mean().evaluateTruth("T1", submissions).doubleValue();

        assertEquals(20.5, median, 1e-9);
        assertTrue(Math.abs(median - 20.0) < 1.0);
        assertTrue(Math.abs(trimmed - 20.3333) < 0.2);
        assertTrue(mean > 50.0, "Arithmetic mean should be heavily skewed by outlier");

        assertNull(TruthEvaluationAdapter.defaultEvaluator().evaluateTruth("T1", Collections.<TaskSubmission>emptyList()));
        assertNull(TruthEvaluationAdapter.defaultEvaluator().evaluateTruth(
                "T1", Collections.singletonList(TaskSubmission.categorical("T1", "W1", "sunny", 1000L))
        ));
    }

    @Test
    void testWorkloadDispersionMetrics() {
        assertEquals(0.0, SimulationEngine.computeStdDev(new int[]{2, 2, 2, 2}), 1e-9);
        assertEquals(0.0, SimulationEngine.computeGini(new int[]{2, 2, 2, 2}), 1e-9);
        assertEquals(0.0, SimulationEngine.computeGini(new int[]{0, 0, 0, 0}), 1e-9);
        // One worker holds all 4 tasks out of 4 workers -> Gini = (4 - 1) / 4 = 0.75
        assertEquals(0.75, SimulationEngine.computeGini(new int[]{0, 0, 0, 4}), 1e-9);
        assertTrue(SimulationEngine.computeStdDev(new int[]{0, 0, 0, 4}) > 1.7);
    }

    @Test
    void testDeterministicBatchReproducibilityWithSameSeed() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec scenario = generator.generate(SyntheticScenarioGenerator.Preset.ROBUST_STRESS, 777L);

        SimulationConfig config = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(1)
                .enableReliabilitySimulation(true)
                .enableNoiseInjection(true)
                .maliciousWorkerRatio(0.20)
                .noiseStdDev(1.5)
                .build();

        SimulationEngine engine = new SimulationEngine();
        SimulationResult run1 = engine.runBatch(scenario, "T_Most", config);
        SimulationResult run2 = engine.runBatch(scenario, "T_Most", config);

        assertEquals(run1.getAlgorithmName(), run2.getAlgorithmName());
        assertEquals("Built-in", run1.getPaperVenue());
        assertEquals(run1.getTotalTasks(), run2.getTotalTasks());
        assertEquals(run1.getAssignedTasks(), run2.getAssignedTasks());
        assertEquals(run1.getCompletedTasks(), run2.getCompletedTasks());
        assertEquals(run1.getAssignmentRate(), run2.getAssignmentRate(), 1e-12);
        assertEquals(run1.getCompletionRate(), run2.getCompletionRate(), 1e-12);
        assertEquals(run1.getTotalTravelDistance(), run2.getTotalTravelDistance(), 1e-12);
        assertEquals(run1.getAvgTravelDistance(), run2.getAvgTravelDistance(), 1e-12);
        assertEquals(run1.getTotalCost(), run2.getTotalCost(), 1e-12);
        assertEquals(run1.getWorkloadStdDev(), run2.getWorkloadStdDev(), 1e-12);
        assertEquals(run1.getWorkloadGini(), run2.getWorkloadGini(), 1e-12);
        assertEquals(run1.getTruthMae(), run2.getTruthMae());
        assertTrue(run1.getRuntimeMillis() >= 0.0);
    }

    @Test
    void testMonteCarloReliabilityDropoutsAndRedundancyAdvantage() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec stressScenario = generator.generate(SyntheticScenarioGenerator.Preset.ROBUST_STRESS, 314L, 25, 25);

        SimulationEngine engine = new SimulationEngine();
        // Register a simple redundant 3-worker custom algorithm to contrast against single-worker T_Most
        engine.registerCustomAlgorithm("Redundant3Algo", collection -> new AlgoFactoryAdapter(collection) {
            @Override
            public TaskAssignmentAlgo getTaskAssignmentAlgo() {
                return task -> {
                    ParticipantPool pool = collection.getResourceHandler(ParticipantPool.class).getResourceView();
                    List<Participant> selected = new ArrayList<>();
                    for (Participant p : pool) {
                        if (p.available() && task.canAssignTo(p)) {
                            selected.add(p);
                            if (selected.size() == 3) {
                                break;
                            }
                        }
                    }
                    return selected;
                };
            }
        });

        SimulationConfig noDropoutConfig = SimulationConfig.builder()
                .seed(101L)
                .timeSlots(1)
                .enableReliabilitySimulation(false)
                .build();
        SimulationResult deterministicFull = engine.runBatch(stressScenario, "T_Most", noDropoutConfig);
        assertEquals(deterministicFull.getAssignedTasks(), deterministicFull.getCompletedTasks());

        SimulationConfig dropoutConfig = SimulationConfig.builder()
                .seed(101L)
                .timeSlots(1)
                .enableReliabilitySimulation(true)
                .build();
        SimulationResult singleWorkerRes = engine.runBatch(stressScenario, "T_Most", dropoutConfig);
        SimulationResult redundantRes = engine.runBatch(stressScenario, "Redundant3Algo", dropoutConfig);

        assertEquals(25, singleWorkerRes.getAssignedTasks());
        assertTrue(singleWorkerRes.getCompletedTasks() < singleWorkerRes.getAssignedTasks(),
                "Single-worker assignment under low reliability should suffer dropouts");
        assertTrue(redundantRes.getCompletionRate() > singleWorkerRes.getCompletionRate(),
                "Redundant multi-worker assignment should outperform single-worker under dropouts");
    }

    @Test
    void testMultiTimeSlotDynamicArrivalsExpirationAndDagUnlocking() {
        List<SimulatedParticipantSpec> participants = Arrays.asList(
                new SimulatedParticipantSpec("W1", 10.0, 10.0, Collections.singletonList("gps"), 1.0, 10.0, 0, true),
                new SimulatedParticipantSpec("W2", 12.0, 12.0, Arrays.asList("gps", "rare"), 1.0, 20.0, 2, true)
        );
        List<SimulatedTaskSpec> tasks = Arrays.asList(
                // T1 arrives slot 0, completed by W1 at slot 0
                new SimulatedTaskSpec("T1", 10.0, 10.0, 20.0, Collections.singletonList("gps"),
                        null, null, Collections.<String>emptyList(), 0, 2, Double.valueOf(50.0)),
                // T2 depends on T1 -> unlocks and completes at slot 1
                new SimulatedTaskSpec("T2", 11.0, 10.0, 20.0, Collections.singletonList("gps"),
                        null, null, Collections.singletonList("T1"), 0, 3, Double.valueOf(60.0)),
                // T3 requires "rare" skill at slot 0 with deadline 0 -> expires before W2 arrives at slot 2
                new SimulatedTaskSpec("T3", 12.0, 12.0, 20.0, Collections.singletonList("rare"),
                        null, null, Collections.<String>emptyList(), 0, 0, Double.valueOf(70.0)),
                // T4 requires "rare" skill, arrives slot 1 with deadline 3 -> waits and completes at slot 2 when W2 arrives
                new SimulatedTaskSpec("T4", 12.0, 12.0, 20.0, Collections.singletonList("rare"),
                        null, null, Collections.<String>emptyList(), 1, 3, Double.valueOf(80.0))
        );

        ScenarioSpec scenario = new ScenarioSpec(
                "dynamic-dag-scenario", "Tests arrival, expiration, and DAG progression",
                1L, 4, 100.0, 100.0, participants, tasks, null
        );

        SimulationConfig config = SimulationConfig.builder()
                .seed(7L)
                .timeSlots(4)
                .enableReliabilitySimulation(true)
                .enableNoiseInjection(true)
                .noiseStdDev(0.0)
                .maliciousWorkerRatio(0.0)
                .build();

        SimulationEngine engine = new SimulationEngine();
        SimulationResult result = engine.run(scenario, "DefaultAlgo", config);

        assertEquals(4, result.getTotalTasks());
        assertEquals(3, result.getAssignedTasks());
        assertEquals(3, result.getCompletedTasks());
        assertEquals(0.75, result.getAssignmentRate(), 1e-9);
        assertEquals(0.75, result.getCompletionRate(), 1e-9);
        assertNotNull(result.getTruthMae());
        assertEquals(0.0, result.getTruthMae().doubleValue(), 1e-9);
    }

    @Test
    void testNoiseInjectionAndCustomTruthEvaluationAdapter() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec scenario = generator.generate(
                SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 55L, 20, 10
        );

        SimulationConfig disabledNoise = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(1)
                .enableReliabilitySimulation(false)
                .enableNoiseInjection(false)
                .build();
        SimulationResult noNoiseRes = new SimulationEngine().runBatch(scenario, "DefaultAlgo", disabledNoise);
        assertNull(noNoiseRes.getTruthMae());

        SimulationConfig noisyMalicious = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(1)
                .enableReliabilitySimulation(false)
                .enableNoiseInjection(true)
                .maliciousWorkerRatio(0.25)
                .noiseStdDev(1.0)
                .maliciousBias(40.0)
                .build();

        SimulationResult medianRes = new SimulationEngine(TruthEvaluationAdapter.median())
                .runBatch(scenario, "DefaultAlgo", noisyMalicious);
        SimulationResult meanRes = new SimulationEngine(TruthEvaluationAdapter.mean())
                .runBatch(scenario, "DefaultAlgo", noisyMalicious);

        assertNotNull(medianRes.getTruthMae());
        assertNotNull(meanRes.getTruthMae());
        assertTrue(medianRes.getTruthMae().doubleValue() < meanRes.getTruthMae().doubleValue(),
                "Robust median evaluator should achieve lower MAE than mean under malicious workers");

        // Verify custom lambda TruthEvaluationAdapter plug-in invocation
        AtomicInteger callCount = new AtomicInteger(0);
        SimulationEngine customAdapterEngine = new SimulationEngine((taskId, submissions) -> {
            callCount.incrementAndGet();
            return TruthEvaluationAdapter.trimmedMean(0.2).evaluateTruth(taskId, submissions);
        });
        SimulationResult customRes = customAdapterEngine.runBatch(scenario, "DefaultAlgo", noisyMalicious);
        assertTrue(callCount.get() > 0);
        assertNotNull(customRes.getTruthMae());
    }

    @Test
    void testEmptyScenarioAndUnknownAlgorithmHandling() {
        ScenarioSpec emptyTasks = new ScenarioSpec(
                "empty", "no tasks", 1L, 1, 100.0, 100.0,
                Collections.singletonList(new SimulatedParticipantSpec(
                        "W1", 1.0, 1.0, Collections.<String>emptyList(), 1.0, 5.0, 0, true
                )),
                Collections.<SimulatedTaskSpec>emptyList(),
                null
        );
        SimulationEngine engine = new SimulationEngine();
        SimulationResult result = engine.run(emptyTasks, "T_Most", SimulationConfig.defaultConfig());
        assertEquals(0, result.getTotalTasks());
        assertEquals(0.0, result.getAssignmentRate(), 1e-9);
        assertEquals(0.0, result.getWorkloadGini(), 1e-9);
        assertNull(result.getTruthMae());

        assertThrows(IllegalArgumentException.class,
                () -> engine.run(emptyTasks, "NoSuchAlgorithm", SimulationConfig.defaultConfig()));
    }

    @Test
    void testMultiSlotDeterminismAndBatchDagCascadingFailure() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec campus = generator.generate(SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 88L);
        SimulationConfig multiCfg = SimulationConfig.builder()
                .seed(123L)
                .timeSlots(4)
                .enableReliabilitySimulation(true)
                .enableNoiseInjection(true)
                .maliciousWorkerRatio(0.15)
                .noiseStdDev(0.8)
                .build();

        SimulationEngine engine = new SimulationEngine();
        SimulationResult m1 = engine.runMultiSlot(campus, "DefaultAlgo", multiCfg);
        SimulationResult m2 = engine.runMultiSlot(campus, "DefaultAlgo", multiCfg);
        assertEquals(m1.getAssignedTasks(), m2.getAssignedTasks());
        assertEquals(m1.getCompletedTasks(), m2.getCompletedTasks());
        assertEquals(m1.getTotalTravelDistance(), m2.getTotalTravelDistance(), 1e-12);
        assertEquals(m1.getTotalCost(), m2.getTotalCost(), 1e-12);
        assertEquals(m1.getWorkloadGini(), m2.getWorkloadGini(), 1e-12);
        assertEquals(m1.getTruthMae(), m2.getTruthMae());

        // Batch DAG cascading failure: if root task T1 fails dropout (reliability 0.0), child T2 cannot complete
        SimulatedParticipantSpec unreliable = new SimulatedParticipantSpec(
                "W_ZERO", 5.0, 5.0, Collections.<String>emptyList(), 0.0, 5.0, 0, true
        );
        SimulatedParticipantSpec reliable = new SimulatedParticipantSpec(
                "W_ONE", 50.0, 50.0, Collections.<String>emptyList(), 1.0, 5.0, 0, true
        );
        SimulatedTaskSpec root = new SimulatedTaskSpec(
                "T_ROOT", 5.0, 5.0, 10.0, Collections.<String>emptyList(),
                null, null, Collections.<String>emptyList(), 0, 2, null
        );
        SimulatedTaskSpec child = new SimulatedTaskSpec(
                "T_CHILD", 50.0, 50.0, 10.0, Collections.<String>emptyList(),
                null, null, Collections.singletonList("T_ROOT"), 0, 2, null
        );
        ScenarioSpec dagFailScenario = new ScenarioSpec(
                "dag-cascade", "root dropout blocks child", 1L, 1, 100.0, 100.0,
                Arrays.asList(unreliable, reliable), Arrays.asList(root, child), null
        );
        // Custom batch algo assigns W_ZERO to T_ROOT and W_ONE to T_CHILD
        engine.registerCustomAlgorithm("ForceBothAlgo", collection -> new AlgoFactoryAdapter(collection) {
            @Override
            public TaskAssignmentAlgo getTaskAssignmentAlgo() {
                return new TaskAssignmentAlgo() {
                    @Override
                    public List<Participant> getAssignmentScheme(Task task) {
                        return Collections.emptyList();
                    }

                    @Override
                    public List<List<Participant>> getAssignmentScheme(ArrayList<Task> tasks) {
                        ParticipantPool pool = collection.getResourceHandler(ParticipantPool.class).getResourceView();
                        List<Participant> all = new ArrayList<>(pool);
                        List<List<Participant>> res = new ArrayList<>();
                        res.add(Collections.singletonList(all.get(0))); // W_ZERO -> T_ROOT
                        res.add(Collections.singletonList(all.get(1))); // W_ONE  -> T_CHILD
                        return res;
                    }
                };
            }
        });
        SimulationResult dagRes = engine.runBatch(
                dagFailScenario, "ForceBothAlgo",
                SimulationConfig.builder().seed(1L).timeSlots(1).enableReliabilitySimulation(true).build()
        );
        assertEquals(2, dagRes.getAssignedTasks());
        assertEquals(0, dagRes.getCompletedTasks(), "Child task must not complete when predecessor failed dropout");

        assertThrows(IllegalArgumentException.class,
                () -> SimulationConfig.builder().maliciousWorkerRatio(1.5).build());
        assertThrows(IllegalArgumentException.class,
                () -> SimulationConfig.builder().noiseStdDev(-0.1).build());
    }
}
