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
import cn.crowdos.kernel.constraint.ReliabilityThresholdConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleParticipant;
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

class RobustTATest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(RobustTAProvider.ALGO_NAME);
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testSubmodularBackupSelectionMeetsJointReliabilityThreshold() {
        TestParticipant w1 = TestParticipant.builder("w1").location(0, 0).reliability(0.7).build();
        TestParticipant w2 = TestParticipant.builder("w2").location(1, 0).reliability(0.7).build();
        TestParticipant w3 = TestParticipant.builder("w3").location(2, 0).reliability(0.6).build();
        TestParticipant wFar = TestParticipant.builder("w-far").location(40, 40).reliability(0.7).build();

        kernel.registerParticipant(w1);
        kernel.registerParticipant(w2);
        kernel.registerParticipant(w3);
        kernel.registerParticipant(wFar);

        Task robustTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(0, 0), 60),
                        new ReliabilityThresholdConstraint(0.95)),
                Task.TaskDistributionType.ASSIGNMENT);

        List<Participant> assigned = kernel.getTaskAssignmentScheme(robustTask);
        // 1 - (1-0.7)*(1-0.7)*(1-0.6) = 1 - 0.036 = 0.964 >= 0.95
        assertEquals(3, assigned.size());
        assertTrue(RobustTAFactory.jointReliability(assigned) >= 0.95);
        assertFalse(assigned.contains(wFar), "Distant worker should not be preferred over proximate backups");
    }

    @Test
    void testDefaultThresholdAndPerfectReliabilityStopsEarly() {
        TestParticipant wLow1 = TestParticipant.builder("low1").location(0, 0).reliability(0.6).build();
        TestParticipant wLow2 = TestParticipant.builder("low2").location(1, 0).reliability(0.6).build();
        TestParticipant wLow3 = TestParticipant.builder("low3").location(2, 0).reliability(0.6).build();
        kernel.registerParticipant(wLow1);
        kernel.registerParticipant(wLow2);
        kernel.registerParticipant(wLow3);

        // No explicit ReliabilityThresholdConstraint -> default threshold 0.9
        // 1 - 0.4^3 = 0.936 >= 0.9
        Task defaultTask = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 20)),
                Task.TaskDistributionType.ASSIGNMENT);
        List<Participant> assigned = kernel.getTaskAssignmentScheme(defaultTask);
        assertEquals(3, assigned.size());
        assertTrue(RobustTAFactory.jointReliability(assigned) >= RobustTAFactory.DEFAULT_RELIABILITY_THRESHOLD);

        // Now add a 100% reliable worker right at the task -> stops immediately after selecting 1 worker
        TestParticipant perfect = TestParticipant.builder("perfect").location(0, 0).reliability(1.0).build();
        kernel.registerParticipant(perfect);
        List<Participant> singleAssigned = kernel.getTaskAssignmentScheme(defaultTask);
        assertEquals(Collections.singletonList(perfect), singleAssigned);
        assertEquals(1.0, RobustTAFactory.jointReliability(singleAssigned), 1e-9);
    }

    @Test
    void testOutperformsSingleWorkerBaselineOnJointCompletionProbability() {
        TestParticipant w1 = TestParticipant.builder("w1").location(0, 0).reliability(0.6).build();
        TestParticipant w2 = TestParticipant.builder("w2").location(1, 0).reliability(0.6).build();
        TestParticipant w3 = TestParticipant.builder("w3").location(2, 0).reliability(0.6).build();
        kernel.registerParticipant(w1);
        kernel.registerParticipant(w2);
        kernel.registerParticipant(w3);

        Task task = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 20)),
                Task.TaskDistributionType.ASSIGNMENT);

        kernel.algoSelect("T_Most");
        List<Participant> baseline = kernel.getTaskAssignmentScheme(task);
        double baselineProb = RobustTAFactory.jointReliability(baseline);

        kernel.algoSelect(RobustTAProvider.ALGO_NAME);
        List<Participant> robust = kernel.getTaskAssignmentScheme(task);
        double robustProb = RobustTAFactory.jointReliability(robust);

        assertTrue(robustProb > baselineProb,
                "RobustTA joint reliability (" + robustProb + ") must exceed single-worker T_Most (" + baselineProb + ")");
    }

    @Test
    void testEdgeCasesZeroReliabilityExhaustedCandidatesBudgetAndPlainParticipants() {
        assertTrue(kernel.getTaskAssignmentScheme(new ArrayList<Task>()).isEmpty());
        assertEquals(0.0, RobustTAFactory.jointReliability(Collections.<Participant>emptyList()), 1e-9);

        TestParticipant zeroRel = TestParticipant.builder("zero").location(0, 0).reliability(0.0).cost(1.0).build();
        TestParticipant w1 = TestParticipant.builder("w1").location(0, 0).reliability(0.5).cost(5.0).build();
        TestParticipant w2 = TestParticipant.builder("w2").location(1, 0).reliability(0.5).cost(5.0).build();
        kernel.registerParticipant(zeroRel);
        kernel.registerParticipant(w1);
        kernel.registerParticipant(w2);

        // Unreachable threshold 0.999 -> recruits all positive-reliability candidates (excluding r=0) and stops
        Task highTarget = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(0, 0), 20),
                        new ReliabilityThresholdConstraint(0.999)),
                Task.TaskDistributionType.ASSIGNMENT);
        List<Participant> exhausted = kernel.getTaskAssignmentScheme(highTarget);
        assertEquals(2, exhausted.size());
        assertFalse(exhausted.contains(zeroRel));
        assertEquals(0.75, RobustTAFactory.jointReliability(exhausted), 1e-9);

        // Budget caps redundant recruitment to 1 worker (cost 5 <= 7; 2 workers would cost 10 > 7)
        Task budgeted = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(0, 0), 20),
                        new ReliabilityThresholdConstraint(0.95),
                        new BudgetConstraint(7.0)),
                Task.TaskDistributionType.ASSIGNMENT);
        List<Participant> budgetAssigned = kernel.getTaskAssignmentScheme(budgeted);
        assertEquals(1, budgetAssigned.size());

        // Plain SimpleParticipant without ReliabilityCondition works via default reliability (0.8)
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(RobustTAProvider.ALGO_NAME);
        kernel.registerParticipant(new SimpleParticipant(new Coordinate(0, 0)));
        kernel.registerParticipant(new SimpleParticipant(new Coordinate(1, 0)));
        Task plainTask = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 20)),
                Task.TaskDistributionType.ASSIGNMENT);
        List<Participant> plainAssigned = kernel.getTaskAssignmentScheme(plainTask);
        assertEquals(2, plainAssigned.size());
        assertEquals(0.96, RobustTAFactory.jointReliability(plainAssigned), 1e-9);
    }
}
