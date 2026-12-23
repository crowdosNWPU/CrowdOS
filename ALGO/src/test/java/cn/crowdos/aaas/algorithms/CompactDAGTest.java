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
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.DependenceConstraint;
import cn.crowdos.kernel.constraint.POIConstraint;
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

class CompactDAGTest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(CompactDAGProvider.ALGO_NAME);
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testLinearChainTopologicalOrderingAndCompactClusteringOntoSameWorker() {
        Task t1 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 50)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task t2 = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(1, 0), 50),
                        new DependenceConstraint(Collections.singletonList(t1))),
                Task.TaskDistributionType.ASSIGNMENT);
        Task t3 = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(2, 0), 50),
                        new DependenceConstraint(Collections.singletonList(t2))),
                Task.TaskDistributionType.ASSIGNMENT);

        // Pass tasks in reversed order to verify DAG topological reconstruction
        ArrayList<Task> tasks = new ArrayList<>(Arrays.asList(t3, t2, t1));

        CompactDAGFactory factory = new CompactDAGFactory(kernel.getSystemResourceCollection());
        CompactDAGFactory.DagAnalysis analysis = factory.analyzeDag(tasks);
        assertFalse(analysis.isCycleDetected());

        List<Task> ordered = factory.computeTopologicalOrder(tasks);
        assertEquals(Arrays.asList(t1, t2, t3), ordered);
        // layers correspond to indices in `tasks` = [t3(layer 2), t2(layer 1), t1(layer 0)]
        assertArrayEquals(new int[]{2, 1, 0}, analysis.getLayers());
        assertArrayEquals(new int[]{1, 2, 3}, analysis.getCriticalPathLengths());

        TestParticipant wNear = TestParticipant.builder("w-near").location(0, 0).build();
        TestParticipant wMid = TestParticipant.builder("w-mid").location(1.5, 0).build();
        kernel.registerParticipant(wNear);
        kernel.registerParticipant(wMid);

        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);
        assertEquals(3, scheme.size());
        // Dependent chain t1 -> t2 -> t3 should compactly stay on wNear to avoid handoff overhead
        assertEquals(Collections.singletonList(wNear), scheme.get(2)); // t1
        assertEquals(Collections.singletonList(wNear), scheme.get(1)); // t2
        assertEquals(Collections.singletonList(wNear), scheme.get(0)); // t3
    }

    @Test
    void testDiamondDagTopologicalConsistencyAndParallelBranchScheduling() {
        Task root = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 50)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task branchA = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(1, 0), 50),
                        new DependenceConstraint(Collections.singletonList(root))),
                Task.TaskDistributionType.ASSIGNMENT);
        Task branchB = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(10, 0), 50),
                        new DependenceConstraint(Collections.singletonList(root))),
                Task.TaskDistributionType.ASSIGNMENT);
        Task sink = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(5, 0), 50),
                        new DependenceConstraint(Arrays.asList(branchA, branchB))),
                Task.TaskDistributionType.ASSIGNMENT);

        ArrayList<Task> tasks = new ArrayList<>(Arrays.asList(sink, branchB, root, branchA));
        CompactDAGFactory factory = new CompactDAGFactory(kernel.getSystemResourceCollection(), 0.5);
        List<Task> ordered = factory.computeTopologicalOrder(tasks);

        assertEquals(root, ordered.get(0));
        assertEquals(sink, ordered.get(3));
        assertTrue(ordered.indexOf(root) < ordered.indexOf(branchA));
        assertTrue(ordered.indexOf(root) < ordered.indexOf(branchB));
        assertTrue(ordered.indexOf(branchA) < ordered.indexOf(sink));
        assertTrue(ordered.indexOf(branchB) < ordered.indexOf(sink));

        kernel.registerAlgoFactory("CompactDAG_LowHandoff", factory);
        kernel.algoSelect("CompactDAG_LowHandoff");

        TestParticipant wLeft = TestParticipant.builder("w-left").location(0, 0).build();
        TestParticipant wRight = TestParticipant.builder("w-right").location(10, 0).build();
        kernel.registerParticipant(wLeft);
        kernel.registerParticipant(wRight);

        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);
        for (List<Participant> assigned : scheme) {
            assertEquals(1, assigned.size());
        }
        // branchA (index 3) and branchB (index 1) should run in parallel on wLeft and wRight
        assertEquals(wLeft, scheme.get(3).get(0));
        assertEquals(wRight, scheme.get(1).get(0));
    }

    @Test
    void testCycleAndSelfLoopSafetyWithoutInfiniteLoops() {
        List<Task> depsA = new ArrayList<>();
        List<Task> depsB = new ArrayList<>();
        List<Task> depsC = new ArrayList<>();

        Task a = new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(0, 0), 50), new DependenceConstraint(depsA)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task b = new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(2, 0), 50), new DependenceConstraint(depsB)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task c = new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(4, 0), 50), new DependenceConstraint(depsC)),
                Task.TaskDistributionType.ASSIGNMENT);
        // Create 3-cycle A -> B -> C -> A plus self-loop A -> A
        depsA.add(c);
        depsA.add(a);
        depsB.add(a);
        depsC.add(b);

        ArrayList<Task> cyclicTasks = new ArrayList<>(Arrays.asList(a, b, c));
        CompactDAGFactory factory = new CompactDAGFactory(kernel.getSystemResourceCollection());
        CompactDAGFactory.DagAnalysis analysis = factory.analyzeDag(cyclicTasks);
        assertTrue(analysis.isCycleDetected());
        assertEquals(3, analysis.getExecutionOrder().size());

        TestParticipant w = TestParticipant.builder("w").location(1, 0).build();
        kernel.registerParticipant(w);

        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(cyclicTasks);
        assertEquals(3, scheme.size());
        for (List<Participant> assigned : scheme) {
            assertEquals(Collections.singletonList(w), assigned);
        }
    }

    @Test
    void testIndependentTasksAndEmptyEdgeCases() {
        assertTrue(kernel.getTaskAssignmentScheme(new ArrayList<Task>()).isEmpty());

        Task t1 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 20)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task t2 = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(50, 0), 20)),
                Task.TaskDistributionType.ASSIGNMENT);
        ArrayList<Task> tasks = new ArrayList<>(Arrays.asList(t1, t2));

        // Empty participant pool
        List<List<Participant>> empty = kernel.getTaskAssignmentScheme(tasks);
        assertEquals(2, empty.size());
        assertTrue(empty.get(0).isEmpty());
        assertTrue(empty.get(1).isEmpty());

        TestParticipant w1 = TestParticipant.builder("w1").location(1, 0).build();
        TestParticipant w2 = TestParticipant.builder("w2").location(49, 0).build();
        kernel.registerParticipant(w1);
        kernel.registerParticipant(w2);

        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);
        assertEquals(Collections.singletonList(w1), scheme.get(0));
        assertEquals(Collections.singletonList(w2), scheme.get(1));
    }
}
