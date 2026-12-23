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
package cn.crowdos.aaas.algorithms;

import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.POIConstraint;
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

class STCorrelatedMTATest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(STCorrelatedMTAProvider.ALGO_NAME);
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testStage1CorrelationMatrixReflectsSpatialAndSkillProximity() {
        Task tNear1 = new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(0, 0), 20), new SkillSetConstraint("camera")),
                Task.TaskDistributionType.ASSIGNMENT);
        Task tNear2 = new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(1, 0), 20), new SkillSetConstraint("camera")),
                Task.TaskDistributionType.ASSIGNMENT);
        Task tFar = new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(100, 100), 20), new SkillSetConstraint("lidar")),
                Task.TaskDistributionType.ASSIGNMENT);

        STCorrelatedMTAFactory factory = new STCorrelatedMTAFactory(kernel.getSystemResourceCollection());
        double[][] corr = factory.computeCorrelationMatrix(Arrays.asList(tNear1, tNear2, tFar));

        assertEquals(3, corr.length);
        assertEquals(1.0, corr[0][0], 1e-9);
        assertEquals(corr[0][1], corr[1][0], 1e-9);
        assertTrue(corr[0][1] > corr[0][2], "Spatially/skill-proximate tasks must have higher correlation");
        assertTrue(corr[0][2] >= 0.0 && corr[0][1] <= 1.0);
    }

    @Test
    void testRespectsBudgetConstraintAndPrefersCorrelatedCostEffectiveWorker() {
        TestParticipant cheapNear = TestParticipant.builder("w-cheap-near")
                .location(1, 1).cost(5.0).reliability(0.95).build();
        TestParticipant expensiveOverBudget = TestParticipant.builder("w-overbudget")
                .location(0, 0).cost(25.0).reliability(1.0).build();
        TestParticipant farModerate = TestParticipant.builder("w-far")
                .location(40, 40).cost(8.0).reliability(0.85).build();

        kernel.registerParticipant(cheapNear);
        kernel.registerParticipant(expensiveOverBudget);
        kernel.registerParticipant(farModerate);

        Task t1 = new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(0, 0), 60), new BudgetConstraint(10.0)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task t2 = new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(2, 1), 60), new BudgetConstraint(10.0)),
                Task.TaskDistributionType.ASSIGNMENT);

        ArrayList<Task> tasks = new ArrayList<>(Arrays.asList(t1, t2));
        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);

        assertEquals(2, scheme.size());
        assertEquals(Collections.singletonList(cheapNear), scheme.get(0));
        assertEquals(Collections.singletonList(cheapNear), scheme.get(1));
    }

    @Test
    void testConfiguredCapacityAndGlobalBudgetAreEnforced() {
        STCorrelatedMTAFactory limitedFactory = new STCorrelatedMTAFactory(
                kernel.getSystemResourceCollection(), 1, 12.0
        );
        kernel.registerAlgoFactory("STCorrelatedMTA_Limited", limitedFactory);
        kernel.algoSelect("STCorrelatedMTA_Limited");

        TestParticipant w1 = TestParticipant.builder("w1").location(0, 0).cost(5.0).build();
        TestParticipant w2 = TestParticipant.builder("w2").location(1, 1).cost(6.0).build();
        TestParticipant w3 = TestParticipant.builder("w3").location(2, 2).cost(7.0).build();
        kernel.registerParticipant(w1);
        kernel.registerParticipant(w2);
        kernel.registerParticipant(w3);

        ArrayList<Task> tasks = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            tasks.add(new SimpleTask(
                    Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(i, 0), 20)),
                    Task.TaskDistributionType.ASSIGNMENT));
        }

        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);
        int assigned = 0;
        double spent = 0.0;
        for (List<Participant> assignedWorkers : scheme) {
            if (!assignedWorkers.isEmpty()) {
                assigned++;
                spent += AlgorithmSupport.extractWorkerCost(assignedWorkers.get(0), 0.0);
            }
        }
        // Only 2 tasks fit within global budget 12.0 (5 + 6 = 11 <= 12; adding 7 exceeds 12)
        assertEquals(2, assigned);
        assertTrue(spent <= 12.0 + 1e-9);
    }

    @Test
    void testEdgeCasesEmptyPoolCoincidentTasksAndUnavailableWorkers() {
        // Empty task list
        assertTrue(kernel.getTaskAssignmentScheme(new ArrayList<Task>()).isEmpty());

        // Coincident tasks with empty pool -> no NaN or exception
        Task t1 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(5, 5), 10)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task t2 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(5, 5), 10)),
                Task.TaskDistributionType.ASSIGNMENT);
        ArrayList<Task> tasks = new ArrayList<>(Arrays.asList(t1, t2));

        List<List<Participant>> emptyResult = kernel.getTaskAssignmentScheme(tasks);
        assertEquals(2, emptyResult.size());
        assertTrue(emptyResult.get(0).isEmpty());
        assertTrue(emptyResult.get(1).isEmpty());

        // Unavailable worker must be ignored; single available worker handles both tasks (workerNum < taskNum)
        TestParticipant disabled = TestParticipant.builder("disabled")
                .location(5, 5).status(Participant.ParticipantStatus.DISABLED).build();
        TestParticipant active = TestParticipant.builder("active").location(5, 5).build();
        kernel.registerParticipant(disabled);
        kernel.registerParticipant(active);

        List<List<Participant>> assigned = kernel.getTaskAssignmentScheme(tasks);
        assertEquals(Collections.singletonList(active), assigned.get(0));
        assertEquals(Collections.singletonList(active), assigned.get(1));
    }
}
