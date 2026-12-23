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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class OnlineMultiSkillTest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(OnlineMultiSkillProvider.ALGO_NAME);
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testAssemblesMinimalCollaborativeMultiSkillTeamCoveringAllRequiredSkills() {
        TestParticipant wCamLidar = TestParticipant.builder("w-cam-lidar")
                .location(1, 0).skills("camera", "lidar").cost(4.0).build();
        TestParticipant wAudio = TestParticipant.builder("w-audio")
                .location(2, 0).skills("audio").cost(3.0).build();
        TestParticipant wRedundantCam = TestParticipant.builder("w-cam-only")
                .location(3, 0).skills("camera").cost(5.0).build();

        kernel.registerParticipant(wCamLidar);
        kernel.registerParticipant(wAudio);
        kernel.registerParticipant(wRedundantCam);

        Task multiSkillTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(0, 0), 20),
                        new SkillSetConstraint("camera", "lidar", "audio"),
                        new BudgetConstraint(10.0)),
                Task.TaskDistributionType.ASSIGNMENT);

        List<Participant> team = kernel.getTaskAssignmentScheme(multiSkillTask);
        assertEquals(2, team.size(), "Should form minimal 2-worker team without redundant member");
        assertTrue(team.contains(wCamLidar));
        assertTrue(team.contains(wAudio));

        Set<String> covered = new HashSet<>();
        double totalCost = 0.0;
        for (Participant member : team) {
            covered.addAll(AlgorithmSupport.extractWorkerSkills(member));
            totalCost += AlgorithmSupport.extractWorkerCost(member, 0.0);
        }
        assertTrue(covered.containsAll(Arrays.asList("camera", "lidar", "audio")));
        assertTrue(totalCost <= 10.0 + 1e-9);
    }

    @Test
    void testPrefersSingleQualifiedWorkerWhenCostEffective() {
        TestParticipant generalist = TestParticipant.builder("w-generalist")
                .location(0, 0).skills("camera", "gps", "thermal").cost(5.0).build();
        TestParticipant specialist1 = TestParticipant.builder("w-s1")
                .location(2, 0).skills("camera", "gps").cost(4.0).build();
        TestParticipant specialist2 = TestParticipant.builder("w-s2")
                .location(3, 0).skills("thermal").cost(4.0).build();

        kernel.registerParticipant(generalist);
        kernel.registerParticipant(specialist1);
        kernel.registerParticipant(specialist2);

        Task task = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(0, 0), 20),
                        new SkillSetConstraint("camera", "gps", "thermal")),
                Task.TaskDistributionType.ASSIGNMENT);

        List<Participant> assigned = kernel.getTaskAssignmentScheme(task);
        assertEquals(Collections.singletonList(generalist), assigned);
    }

    @Test
    void testPrunesRedundantMembersFromGreedyTeam() {
        // wSmallA has lowest cost-per-skill ratio for "A" (1/1.1), then wRest covers "A", "B", "C" together
        // making wSmallA redundant -> pruning removes wSmallA leaving minimal covering team!
        TestParticipant wSmallA = TestParticipant.builder("w-a")
                .location(0, 0).skills("A").cost(0.5).build();
        TestParticipant wB = TestParticipant.builder("w-b")
                .location(0, 0).skills("B").cost(4.0).build();
        TestParticipant wAC = TestParticipant.builder("w-ac")
                .location(0, 0).skills("A", "C").cost(3.0).build();

        kernel.registerParticipant(wSmallA);
        kernel.registerParticipant(wB);
        kernel.registerParticipant(wAC);

        Task task = new SimpleTask(
                Collections.<Constraint>singletonList(new SkillSetConstraint("A", "B", "C")),
                Task.TaskDistributionType.ASSIGNMENT);

        List<Participant> team = kernel.getTaskAssignmentScheme(task);
        Set<String> covered = new HashSet<>();
        for (Participant p : team) {
            covered.addAll(AlgorithmSupport.extractWorkerSkills(p));
        }
        assertTrue(covered.containsAll(Arrays.asList("A", "B", "C")));
        // wAC already covers A and C, and wB covers B -> wSmallA must be pruned!
        assertEquals(2, team.size());
        assertFalse(team.contains(wSmallA));
    }

    @Test
    void testEdgeCasesUncoverableSkillBudgetExceededAndSkillFreeTask() {
        assertTrue(kernel.getTaskAssignmentScheme(new ArrayList<Task>()).isEmpty());

        TestParticipant w1 = TestParticipant.builder("w1")
                .location(0, 0).skills("camera").cost(5.0).build();
        TestParticipant w2 = TestParticipant.builder("w2")
                .location(5, 0).skills("lidar").cost(8.0).build();
        kernel.registerParticipant(w1);
        kernel.registerParticipant(w2);

        // Uncoverable skill -> empty team
        Task impossibleTask = new SimpleTask(
                Collections.<Constraint>singletonList(new SkillSetConstraint("camera", "quantum")),
                Task.TaskDistributionType.ASSIGNMENT);
        assertTrue(kernel.getTaskAssignmentScheme(impossibleTask).isEmpty());

        // Team cost (5 + 8 = 13) exceeds budget (10) -> empty team
        Task tightBudgetTask = new SimpleTask(
                Arrays.<Constraint>asList(new SkillSetConstraint("camera", "lidar"), new BudgetConstraint(10.0)),
                Task.TaskDistributionType.ASSIGNMENT);
        assertTrue(kernel.getTaskAssignmentScheme(tightBudgetTask).isEmpty());

        // Task with no SkillSetConstraint -> falls back to lowest-cost eligible worker
        Task plainTask = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 20)),
                Task.TaskDistributionType.ASSIGNMENT);
        assertEquals(Collections.singletonList(w1), kernel.getTaskAssignmentScheme(plainTask));

        // Participant selection ranks relevant candidates
        Task camLidar = new SimpleTask(
                Collections.<Constraint>singletonList(new SkillSetConstraint("camera", "lidar")),
                Task.TaskDistributionType.ASSIGNMENT);
        List<Participant> candidates = kernel.getTaskParticipantSelectionResult(camLidar);
        assertEquals(2, candidates.size());
        assertEquals(w1, candidates.get(0));
    }
}
