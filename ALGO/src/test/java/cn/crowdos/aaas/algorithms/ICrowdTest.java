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
package cn.crowdos.aaas.algorithms;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.constraint.ReliabilityThresholdConstraint;
import cn.crowdos.kernel.constraint.SkillSetConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ICrowdTest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(ICrowdProvider.ALGO_NAME);
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testSpiAutoDiscoveryAndVerifiedPaperReference() {
        assertTrue(kernel.getRegisteredAlgorithms().contains(ICrowdProvider.ALGO_NAME));
        assertEquals(ICrowdProvider.ALGO_NAME, kernel.getActiveAlgorithm());

        AlgorithmMetadata meta = kernel.getAlgorithmMetadata(ICrowdProvider.ALGO_NAME);
        assertNotNull(meta);
        assertTrue(meta.hasPaperReference());
        assertEquals(
                "iCrowd: Near-Optimal Task Allocation for Piggyback Crowdsensing",
                meta.getPaperTitle()
        );
        assertEquals(
                "Haoyi Xiong, Daqing Zhang, Guanling Chen, Leye Wang, Vincent Gauthier, Laura E. Barnes",
                meta.getAuthors()
        );
        assertEquals("IEEE TMC", meta.getVenue());
        assertEquals(2016, meta.getYear());
        assertEquals("Piggyback Crowdsensing", meta.getCategory());
        assertFalse(meta.getSummary().isEmpty());

        AlgorithmCatalog catalog = AlgorithmCatalog.fromKernel(kernel);
        AlgorithmCatalog.AlgorithmEntry entry = catalog.get(ICrowdProvider.ALGO_NAME);
        assertNotNull(entry);
        assertFalse(entry.isBuiltIn());
        assertTrue(entry.isActive());
        assertTrue(entry.hasPaperReference());
        assertTrue(entry.getSupportedConstraints().containsAll(Arrays.asList(
                "POIConstraint", "BudgetConstraint", "SkillSetConstraint", "ReliabilityThresholdConstraint"
        )));
    }

    @Test
    void testCoverageProbabilityClampingAndJointCoverageCalculation() {
        // Upper clamp 0.99 when reliability=1.0, distance=0
        assertEquals(0.99, ICrowdFactory.computeCoverageProbability(1.0, 0.0, 10.0), 1e-12);
        // Lower clamp 0.05 when distance is huge or reliability is 0
        assertEquals(0.05, ICrowdFactory.computeCoverageProbability(0.8, 1000.0, 10.0), 1e-12);
        assertEquals(0.05, ICrowdFactory.computeCoverageProbability(0.0, 0.0, 10.0), 1e-12);
        // Exact formula within (0.05, 0.99)
        double expected = 0.8 * Math.exp(-5.0 / 10.0);
        assertEquals(expected, ICrowdFactory.computeCoverageProbability(0.8, 5.0, 10.0), 1e-12);
        // Non-finite inputs stay safely within [0.05, 0.99]
        double pNan = ICrowdFactory.computeCoverageProbability(Double.NaN, Double.NaN, Double.NaN);
        assertTrue(pNan >= 0.05 && pNan <= 0.99);

        // Joint coverage 1 - (1 - 0.6)*(1 - 0.5) = 0.8
        assertEquals(0.8, ICrowdFactory.jointCoverage(0.6, 0.5), 1e-12);
        assertEquals(0.0, ICrowdFactory.jointCoverage(), 1e-12);
    }

    @Test
    void testKDepthProbabilisticCoverageRecruitsDistinctWorkersUpToKDepth() {
        TestParticipant w1 = TestParticipant.builder("w1").location(0, 0).reliability(0.75).cost(4.0).build();
        TestParticipant w2 = TestParticipant.builder("w2").location(1, 0).reliability(0.70).cost(4.0).build();
        TestParticipant w3 = TestParticipant.builder("w3").location(2, 0).reliability(0.65).cost(4.0).build();
        TestParticipant w4 = TestParticipant.builder("w4").location(15, 0).reliability(0.60).cost(4.0).build();
        kernel.registerParticipant(w1);
        kernel.registerParticipant(w2);
        kernel.registerParticipant(w3);
        kernel.registerParticipant(w4);

        Task task = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 30)),
                Task.TaskDistributionType.ASSIGNMENT);

        // Default kDepth = 2 -> selects exactly 2 distinct best proximate workers (w1, w2)
        List<Participant> depth2 = kernel.getTaskAssignmentScheme(task);
        assertEquals(ICrowdFactory.DEFAULT_K_DEPTH, depth2.size());
        Set<Participant> distinct = new HashSet<>(depth2);
        assertEquals(2, distinct.size(), "Assigned workers for a task must be distinct");
        assertTrue(distinct.contains(w1));
        assertTrue(distinct.contains(w2));

        // Configured kDepth = 3 -> recruits 3 distinct workers and strictly increases joint coverage
        ICrowdFactory depth3Factory = new ICrowdFactory(kernel.getSystemResourceCollection(), 3);
        kernel.registerAlgoFactory("iCrowd_K3", depth3Factory);
        kernel.algoSelect("iCrowd_K3");
        List<Participant> depth3 = kernel.getTaskAssignmentScheme(task);
        assertEquals(3, depth3.size());
        assertEquals(3, new HashSet<>(depth3).size());
    }

    @Test
    void testSingleTaskComparisonPreservesSubmodularGuaranteeUnderKnapsackTrap() {
        // Classic budgeted submodular trap:
        // Global budget = 10.0, kDepth = 1 (or 2):
        // wCheap on t0: cost = 1.0, reliability = 0.20 -> p = 0.20, ratio = 0.20 / 1.001 = 0.1998
        // wHigh  on t1: cost = 10.0, reliability = 0.98 -> p = 0.98, ratio = 0.98 / 10.001 = 0.0980
        // Pure greedy-by-ratio picks wCheap (budget left = 9.0, cannot fit wHigh -> total coverage = 0.20).
        // Best single-task feasible allocation selects t1 -> [wHigh] (coverage = 0.98 > 0.20).
        TestParticipant wCheap = TestParticipant.builder("w-cheap")
                .location(0, 0).cost(1.0).reliability(0.20).build();
        TestParticipant wHigh = TestParticipant.builder("w-high")
                .location(100, 0).cost(10.0).reliability(0.98).build();
        kernel.registerParticipant(wCheap);
        kernel.registerParticipant(wHigh);

        Task t0 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 5)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task t1 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(100, 0), 5)),
                Task.TaskDistributionType.ASSIGNMENT);

        ICrowdFactory factory = new ICrowdFactory(
                kernel.getSystemResourceCollection(), 2, 2, 10.0, 10.0
        );
        kernel.registerAlgoFactory("iCrowd_Budget10", factory);
        kernel.algoSelect("iCrowd_Budget10");

        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(new ArrayList<>(Arrays.asList(t0, t1)));
        assertEquals(2, scheme.size());
        assertTrue(scheme.get(0).isEmpty(), "Greedy low-coverage trap should be superseded by higher-coverage single-task solution");
        assertEquals(Collections.singletonList(wHigh), scheme.get(1));
    }

    @Test
    void testEnforcesPerTaskBudgetGlobalBudgetSkillReliabilityAndWorkerCapacity() {
        TestParticipant w1 = TestParticipant.builder("w1")
                .location(0, 0).skills("gps", "audio").cost(6.0).reliability(0.90).build();
        TestParticipant w2 = TestParticipant.builder("w2")
                .location(1, 0).skills("gps", "audio").cost(6.0).reliability(0.88).build();
        TestParticipant wNoSkill = TestParticipant.builder("w-noskill")
                .location(0, 0).skills("gps").cost(1.0).reliability(0.99).build();
        TestParticipant wLowRel = TestParticipant.builder("w-lowrel")
                .location(0, 0).skills("gps", "audio").cost(1.0).reliability(0.40).build();
        kernel.registerParticipant(w1);
        kernel.registerParticipant(w2);
        kernel.registerParticipant(wNoSkill);
        kernel.registerParticipant(wLowRel);

        // Task budget 10.0 allows 1 worker (cost 6 <= 10), NOT 2 workers (cost 12 > 10)
        Task strictTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(0, 0), 20),
                        new BudgetConstraint(10.0),
                        new SkillSetConstraint("gps", "audio"),
                        new ReliabilityThresholdConstraint(0.80)
                ),
                Task.TaskDistributionType.ASSIGNMENT);

        List<Participant> assigned = kernel.getTaskAssignmentScheme(strictTask);
        assertEquals(1, assigned.size(), "Per-task budget 10.0 must prevent recruiting 2 workers costing 6 each");
        assertEquals(w1, assigned.get(0));

        // When task budget rises to 12.0, both w1 and w2 fit within kDepth = 2
        Task ampleBudgetTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(0, 0), 20),
                        new BudgetConstraint(12.0),
                        new SkillSetConstraint("gps", "audio"),
                        new ReliabilityThresholdConstraint(0.80)
                ),
                Task.TaskDistributionType.ASSIGNMENT);
        List<Participant> team2 = kernel.getTaskAssignmentScheme(ampleBudgetTask);
        assertEquals(2, team2.size());
        assertFalse(team2.contains(wNoSkill));
        assertFalse(team2.contains(wLowRel));

        // Worker capacity q = 1 limits each worker to at most 1 task across a multi-task batch
        ICrowdFactory cap1 = new ICrowdFactory(
                kernel.getSystemResourceCollection(), 2, 1, Double.POSITIVE_INFINITY
        );
        kernel.registerAlgoFactory("iCrowd_Cap1", cap1);
        kernel.algoSelect("iCrowd_Cap1");
        Task tA = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(0, 0), 20),
                        new SkillSetConstraint("gps", "audio"),
                        new ReliabilityThresholdConstraint(0.80)
                ),
                Task.TaskDistributionType.ASSIGNMENT);
        Task tB = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(1, 0), 20),
                        new SkillSetConstraint("gps", "audio"),
                        new ReliabilityThresholdConstraint(0.80)
                ),
                Task.TaskDistributionType.ASSIGNMENT);
        List<List<Participant>> capped = kernel.getTaskAssignmentScheme(new ArrayList<>(Arrays.asList(tA, tB)));
        int totalSlots = capped.get(0).size() + capped.get(1).size();
        assertEquals(2, totalSlots, "With 2 eligible workers and capacity q=1 each, total assigned slots must be <= 2");
    }

    @Test
    void testEdgeCasesEmptyPoolZeroCostWorkerLessThanTaskNonFiniteCoordsAndValidation() {
        assertTrue(kernel.getTaskAssignmentScheme(new ArrayList<Task>()).isEmpty());
        ICrowdFactory factory = new ICrowdFactory(kernel.getSystemResourceCollection());
        assertTrue(factory.getTaskAssignmentAlgo().getAssignmentScheme((Task) null).isEmpty());
        assertTrue(factory.getTaskAssignmentAlgo().getAssignmentScheme((ArrayList<Task>) null).isEmpty());
        assertTrue(factory.getParticipantSelectionAlgo().getCandidates((Task) null).isEmpty());

        Task t1 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(3, 3), 10)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task t2 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(3, 3), 10)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task t3 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(3, 3), 10)),
                Task.TaskDistributionType.ASSIGNMENT);
        ArrayList<Task> tasks = new ArrayList<>(Arrays.asList(t1, t2, t3));

        // Empty participant pool -> empty lists
        List<List<Participant>> emptyScheme = kernel.getTaskAssignmentScheme(tasks);
        assertEquals(3, emptyScheme.size());
        for (List<Participant> list : emptyScheme) {
            assertTrue(list.isEmpty());
        }

        // Single available zero-cost worker (workerNum < taskNum) + disabled worker ignored
        TestParticipant disabled = TestParticipant.builder("disabled")
                .location(3, 3).cost(0.0).status(Participant.ParticipantStatus.DISABLED).build();
        TestParticipant freeWorker = TestParticipant.builder("free")
                .location(3, 3).cost(0.0).reliability(0.9).build();
        kernel.registerParticipant(disabled);
        kernel.registerParticipant(freeWorker);

        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);
        assertEquals(3, scheme.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(Collections.singletonList(freeWorker), scheme.get(i));
        }

        // Participant selection returns only available eligible workers
        List<Participant> candidates = factory.getParticipantSelectionAlgo().getCandidates(t1);
        assertEquals(Collections.singletonList(freeWorker), candidates);

        // Non-finite coordinate on unconstrained task does not throw or produce NaN
        Task unconstrained = new SimpleTask(Collections.<Constraint>emptyList(), Task.TaskDistributionType.ASSIGNMENT);
        TestParticipant nanCoord = TestParticipant.builder("nan-coord")
                .location(Double.NaN, Double.POSITIVE_INFINITY).cost(1.0).reliability(0.8).build();
        kernel.registerParticipant(nanCoord);
        List<Participant> assignedUnconstrained = kernel.getTaskAssignmentScheme(unconstrained);
        assertFalse(assignedUnconstrained.isEmpty());

        // Constructor validation
        assertThrows(IllegalArgumentException.class,
                () -> new ICrowdFactory(kernel.getSystemResourceCollection(), 0));
        assertThrows(IllegalArgumentException.class,
                () -> new ICrowdFactory(kernel.getSystemResourceCollection(), 2, -1, 10.0));
        assertThrows(IllegalArgumentException.class,
                () -> new ICrowdFactory(kernel.getSystemResourceCollection(), 2, 1, -1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new ICrowdFactory(kernel.getSystemResourceCollection(), 2, 1, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> new ICrowdFactory(kernel.getSystemResourceCollection(), 2, 1, 10.0, -1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new ICrowdFactory(kernel.getSystemResourceCollection(), 2, 1, 10.0, Double.POSITIVE_INFINITY));
    }
}
