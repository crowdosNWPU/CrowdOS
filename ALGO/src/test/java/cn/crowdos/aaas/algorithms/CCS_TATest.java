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
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CCS_TATest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(CCS_TAProvider.ALGO_NAME);
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testSpiAutoDiscoveryAndVerifiedPaperReference() {
        assertTrue(kernel.getRegisteredAlgorithms().contains(CCS_TAProvider.ALGO_NAME));
        assertEquals(CCS_TAProvider.ALGO_NAME, kernel.getActiveAlgorithm());

        AlgorithmMetadata meta = kernel.getAlgorithmMetadata(CCS_TAProvider.ALGO_NAME);
        assertNotNull(meta);
        assertTrue(meta.hasPaperReference());
        assertEquals(
                "CCS-TA: Quality-Guaranteed Online Task Allocation in Compressive Crowdsensing",
                meta.getPaperTitle()
        );
        assertEquals(
                "Leye Wang, Daqing Zhang, Animesh Pathak, Chao Chen, Haoyi Xiong, Dingqi Yang, Yasha Wang",
                meta.getAuthors()
        );
        assertEquals("ACM UbiComp", meta.getVenue());
        assertEquals(2015, meta.getYear());
        assertEquals("Compressive Crowdsensing", meta.getCategory());
        assertFalse(meta.getSummary().isEmpty());

        AlgorithmCatalog catalog = AlgorithmCatalog.fromKernel(kernel);
        AlgorithmCatalog.AlgorithmEntry entry = catalog.get(CCS_TAProvider.ALGO_NAME);
        assertNotNull(entry);
        assertFalse(entry.isBuiltIn());
        assertTrue(entry.isActive());
        assertTrue(entry.hasPaperReference());
        assertTrue(entry.getSupportedConstraints().containsAll(Arrays.asList(
                "POIConstraint", "BudgetConstraint", "SkillSetConstraint", "ReliabilityThresholdConstraint"
        )));
    }

    @Test
    void testSpatialCorrelationKernelPropertiesAndNonFiniteHandling() {
        Task tNear1 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 20)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task tNear2 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(1, 0), 20)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task tFar = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(80, 0), 20)),
                Task.TaskDistributionType.ASSIGNMENT);

        CCS_TAFactory factory = new CCS_TAFactory(kernel.getSystemResourceCollection());
        double[][] k = factory.computeSpatialCorrelationKernel(Arrays.asList(tNear1, tNear2, tFar));

        assertEquals(3, k.length);
        assertEquals(1.0, k[0][0], 1e-12);
        assertEquals(1.0, k[1][1], 1e-12);
        assertEquals(1.0, k[2][2], 1e-12);
        assertEquals(k[0][1], k[1][0], 1e-12);
        assertEquals(k[0][2], k[2][0], 1e-12);
        assertTrue(k[0][1] > k[0][2], "Proximate sub-areas must have strictly higher spatial kernel correlation");
        assertTrue(k[0][2] >= 0.0 && k[0][1] <= 1.0);

        // Explicit sigma matches exp(-d^2 / (2 * sigma^2))
        double[][] explicitK = factory.computeSpatialCorrelationKernel(Arrays.asList(tNear1, tNear2), 2.0);
        assertEquals(Math.exp(-1.0 / 8.0), explicitK[0][1], 1e-12);

        // Empty/null list -> 0x0 matrix
        assertEquals(0, factory.computeSpatialCorrelationKernel(Collections.<Task>emptyList()).length);
        assertEquals(0, factory.computeSpatialCorrelationKernel(null).length);

        // Non-finite coordinates produce clean finite kernel without NaN/Infinity
        Task tNan = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(Double.NaN, 0), 20)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task tInf = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(Double.POSITIVE_INFINITY, 0), 20)),
                Task.TaskDistributionType.ASSIGNMENT);
        double[][] badK = factory.computeSpatialCorrelationKernel(Arrays.asList(tNear1, tNan, tInf));
        for (double[] row : badK) {
            for (double v : row) {
                assertTrue(Double.isFinite(v), "Kernel entry must be finite");
                assertTrue(v >= 0.0 && v <= 1.0, "Kernel entry must lie in [0, 1]");
            }
        }
    }

    @Test
    void testPrioritizesSpatiallyInformativeSubAreasUnderTightBudgetAndCoversAllWithFullBudget() {
        // Two tasks in dense cluster A: (0,0) and (1,0); one isolated task in sub-area B: (50,0)
        TestParticipant wCluster = TestParticipant.builder("w-cluster")
                .location(0, 0).cost(5.0).reliability(0.95).build();
        TestParticipant wClusterBackup = TestParticipant.builder("w-cluster-2")
                .location(1, 0).cost(5.0).reliability(0.95).build();
        TestParticipant wRemote = TestParticipant.builder("w-remote")
                .location(50, 0).cost(5.0).reliability(0.95).build();
        kernel.registerParticipant(wCluster);
        kernel.registerParticipant(wClusterBackup);
        kernel.registerParticipant(wRemote);

        Task tCluster1 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 30)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task tCluster2 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(1, 0), 30)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task tIsolated = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(50, 0), 30)),
                Task.TaskDistributionType.ASSIGNMENT);
        ArrayList<Task> tasks = new ArrayList<>(Arrays.asList(tCluster1, tCluster2, tIsolated));

        // Tight global budget = 10.0 allows only 2 tasks (cost 5.0 each)
        CCS_TAFactory budgetedFactory = new CCS_TAFactory(
                kernel.getSystemResourceCollection(), 2, 10.0
        );
        kernel.registerAlgoFactory("CCS_TA_Budget10", budgetedFactory);
        kernel.algoSelect("CCS_TA_Budget10");

        List<List<Participant>> tightScheme = kernel.getTaskAssignmentScheme(tasks);
        assertEquals(3, tightScheme.size());
        int clusterAssigned = (tightScheme.get(0).isEmpty() ? 0 : 1) + (tightScheme.get(1).isEmpty() ? 0 : 1);
        assertEquals(1, clusterAssigned, "Under tight budget, only one redundant task from dense cluster should be chosen");
        assertFalse(tightScheme.get(2).isEmpty(), "Spatially informative isolated sub-area must be prioritized");
        assertEquals(Collections.singletonList(wRemote), tightScheme.get(2));

        // With ample budget, residual floor (+0.15) ensures full 3/3 task coverage
        kernel.algoSelect(CCS_TAProvider.ALGO_NAME);
        List<List<Participant>> fullScheme = kernel.getTaskAssignmentScheme(tasks);
        assertEquals(3, fullScheme.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(1, fullScheme.get(i).size(), "All tasks should be covered when budget allows");
        }
    }

    @Test
    void testEnforcesBudgetSkillReliabilityPoiAndCapacityConstraints() {
        TestParticipant wQualified = TestParticipant.builder("w-ok")
                .location(1, 0).skills("camera", "air").cost(6.0).reliability(0.92).build();
        TestParticipant wOverBudget = TestParticipant.builder("w-expensive")
                .location(0, 0).skills("camera", "air").cost(20.0).reliability(0.99).build();
        TestParticipant wMissingSkill = TestParticipant.builder("w-noskill")
                .location(0, 0).skills("camera").cost(2.0).reliability(0.99).build();
        TestParticipant wLowReliability = TestParticipant.builder("w-lowrel")
                .location(0, 0).skills("camera", "air").cost(2.0).reliability(0.50).build();
        TestParticipant wOutOfPoi = TestParticipant.builder("w-far")
                .location(100, 100).skills("camera", "air").cost(1.0).reliability(0.99).build();

        kernel.registerParticipant(wQualified);
        kernel.registerParticipant(wOverBudget);
        kernel.registerParticipant(wMissingSkill);
        kernel.registerParticipant(wLowReliability);
        kernel.registerParticipant(wOutOfPoi);

        Task strictTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(0, 0), 15),
                        new BudgetConstraint(10.0),
                        new SkillSetConstraint("camera", "air"),
                        new ReliabilityThresholdConstraint(0.85)
                ),
                Task.TaskDistributionType.ASSIGNMENT);

        List<Participant> assigned = kernel.getTaskAssignmentScheme(strictTask);
        assertEquals(Collections.singletonList(wQualified), assigned);

        // Participant selection API honors the exact same constraints
        CCS_TAFactory factory = new CCS_TAFactory(kernel.getSystemResourceCollection());
        List<Participant> candidates = factory.getParticipantSelectionAlgo().getCandidates(strictTask);
        assertEquals(Collections.singletonList(wQualified), candidates);

        // Capacity q = 1 prevents a single worker from taking more than 1 task
        CCS_TAFactory cap1Factory = new CCS_TAFactory(
                kernel.getSystemResourceCollection(), 1, Double.POSITIVE_INFINITY
        );
        kernel.registerAlgoFactory("CCS_TA_Cap1", cap1Factory);
        kernel.algoSelect("CCS_TA_Cap1");
        Task strictTask2 = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(2, 0), 15),
                        new BudgetConstraint(10.0),
                        new SkillSetConstraint("camera", "air"),
                        new ReliabilityThresholdConstraint(0.85)
                ),
                Task.TaskDistributionType.ASSIGNMENT);
        List<List<Participant>> capped = kernel.getTaskAssignmentScheme(
                new ArrayList<>(Arrays.asList(strictTask, strictTask2))
        );
        int totalAssigned = capped.get(0).size() + capped.get(1).size();
        assertEquals(1, totalAssigned, "Worker capacity q=1 must cap assignments to 1 task");
    }

    @Test
    void testEdgeCasesEmptyZeroCostZeroDistanceWorkerLessThanTaskAndValidation() {
        // Empty and null inputs
        assertTrue(kernel.getTaskAssignmentScheme(new ArrayList<Task>()).isEmpty());
        CCS_TAFactory factory = new CCS_TAFactory(kernel.getSystemResourceCollection());
        assertTrue(factory.getTaskAssignmentAlgo().getAssignmentScheme((Task) null).isEmpty());
        assertTrue(factory.getTaskAssignmentAlgo().getAssignmentScheme((ArrayList<Task>) null).isEmpty());
        assertTrue(factory.getParticipantSelectionAlgo().getCandidates((Task) null).isEmpty());

        // Empty participant pool -> empty lists per task
        Task t1 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(5, 5), 10)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task t2 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(5, 5), 10)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task t3 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(5, 5), 10)),
                Task.TaskDistributionType.ASSIGNMENT);
        ArrayList<Task> coincidentTasks = new ArrayList<>(Arrays.asList(t1, t2, t3));

        List<List<Participant>> emptyPoolResult = kernel.getTaskAssignmentScheme(coincidentTasks);
        assertEquals(3, emptyPoolResult.size());
        for (List<Participant> list : emptyPoolResult) {
            assertTrue(list.isEmpty());
        }

        // Disabled worker ignored, zero-reliability ignored, single zero-cost coincident worker handles all 3 tasks (workerNum < taskNum)
        TestParticipant disabled = TestParticipant.builder("disabled")
                .location(5, 5).cost(0.0).status(Participant.ParticipantStatus.DISABLED).build();
        TestParticipant zeroRel = TestParticipant.builder("zero-rel")
                .location(5, 5).cost(0.0).reliability(0.0).build();
        TestParticipant freeWorker = TestParticipant.builder("free")
                .location(5, 5).cost(0.0).reliability(0.9).build();
        kernel.registerParticipant(disabled);
        kernel.registerParticipant(zeroRel);
        kernel.registerParticipant(freeWorker);

        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(coincidentTasks);
        assertEquals(3, scheme.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(Collections.singletonList(freeWorker), scheme.get(i));
        }

        // Constructor / argument validation
        assertThrows(IllegalArgumentException.class,
                () -> new CCS_TAFactory(kernel.getSystemResourceCollection(), -1, 10.0));
        assertThrows(IllegalArgumentException.class,
                () -> new CCS_TAFactory(kernel.getSystemResourceCollection(), 1, -1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new CCS_TAFactory(kernel.getSystemResourceCollection(), 1, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> new CCS_TAFactory(kernel.getSystemResourceCollection(), 1, 10.0, -0.5));
        assertThrows(IllegalArgumentException.class,
                () -> new CCS_TAFactory(kernel.getSystemResourceCollection(), 1, 10.0, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,
                () -> factory.computeSpatialCorrelationKernel(coincidentTasks, 0.0));
    }
}
