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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TaskMeTest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(TaskMeProvider.ALGO_NAME);
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testParticipantSelectionRanksCandidatesByProximityQualityAndCost() {
        TestParticipant best = TestParticipant.builder("best")
                .location(1, 0).reliability(0.95).cost(2.0).build();
        TestParticipant mid = TestParticipant.builder("mid")
                .location(8, 0).reliability(0.85).cost(5.0).build();
        TestParticipant worst = TestParticipant.builder("worst")
                .location(20, 0).reliability(0.50).cost(10.0).build();
        TestParticipant outOfRange = TestParticipant.builder("out-of-range")
                .location(100, 100).reliability(1.0).cost(1.0).build();
        TestParticipant busy = TestParticipant.builder("busy")
                .location(0, 0).reliability(1.0).status(Participant.ParticipantStatus.BUSY).build();

        kernel.registerParticipant(worst);
        kernel.registerParticipant(outOfRange);
        kernel.registerParticipant(busy);
        kernel.registerParticipant(mid);
        kernel.registerParticipant(best);

        Task task = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 30)),
                Task.TaskDistributionType.ASSIGNMENT);

        List<Participant> ranked = kernel.getTaskParticipantSelectionResult(task);
        assertEquals(Arrays.asList(best, mid, worst), ranked);
    }

    @Test
    void testFpmtConsolidatesClusteredTasksWhileMpmtSpreadsOpportunistically() {
        TestParticipant w1 = TestParticipant.builder("w1").location(0, 0).reliability(0.9).cost(2.0).build();
        TestParticipant w2 = TestParticipant.builder("w2").location(4, 0).reliability(0.9).cost(2.0).build();
        TestParticipant w3 = TestParticipant.builder("w3").location(6, 0).reliability(0.9).cost(2.0).build();
        kernel.registerParticipant(w1);
        kernel.registerParticipant(w2);
        kernel.registerParticipant(w3);

        // Tightly clustered tasks near (0,0)-(2,0)
        ArrayList<Task> tasks = new ArrayList<>();
        tasks.add(new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0.5, 0), 30)),
                Task.TaskDistributionType.ASSIGNMENT));
        tasks.add(new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(1.2, 0), 30)),
                Task.TaskDistributionType.ASSIGNMENT));
        tasks.add(new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(2.0, 0), 30)),
                Task.TaskDistributionType.ASSIGNMENT));

        // FPMT mode (intentional minimum-detour consolidation onto few workers)
        TaskMeFactory fpmtFactory = new TaskMeFactory(kernel.getSystemResourceCollection(), TaskMeFactory.Mode.FPMT);
        kernel.registerAlgoFactory("TaskMe_FPMT", fpmtFactory);
        kernel.algoSelect("TaskMe_FPMT");
        List<List<Participant>> fpmtScheme = kernel.getTaskAssignmentScheme(tasks);

        Set<Participant> fpmtWorkers = new HashSet<>();
        for (List<Participant> assigned : fpmtScheme) {
            assertEquals(1, assigned.size());
            fpmtWorkers.addAll(assigned);
        }
        assertEquals(1, fpmtWorkers.size(), "FPMT should consolidate nearby cluster onto w1 along minimum-detour tour");
        assertTrue(fpmtWorkers.contains(w1));

        // MPMT mode (opportunistic low-overhead distribution across multiple proximate workers)
        TaskMeFactory mpmtFactory = new TaskMeFactory(kernel.getSystemResourceCollection(), TaskMeFactory.Mode.MPMT);
        kernel.registerAlgoFactory("TaskMe_MPMT", mpmtFactory);
        kernel.algoSelect("TaskMe_MPMT");
        List<List<Participant>> mpmtScheme = kernel.getTaskAssignmentScheme(tasks);

        Set<Participant> mpmtWorkers = new HashSet<>();
        for (List<Participant> assigned : mpmtScheme) {
            assertEquals(1, assigned.size());
            mpmtWorkers.addAll(assigned);
        }
        assertTrue(mpmtWorkers.size() > fpmtWorkers.size(),
                "MPMT should spread tasks across more participants than FPMT to reduce individual burden");
    }

    @Test
    void testMpmtDetourLimitCandidateCapAndEdgeCases() {
        assertTrue(kernel.getTaskAssignmentScheme(new ArrayList<Task>()).isEmpty());
        assertTrue(kernel.getTaskParticipantSelectionResult(new ArrayList<Task>()).isEmpty());

        TestParticipant near = TestParticipant.builder("near").location(1, 0).build();
        TestParticipant far = TestParticipant.builder("far").location(15, 0).build();
        kernel.registerParticipant(near);
        kernel.registerParticipant(far);

        TaskMeFactory strictMpmt = new TaskMeFactory(
                kernel.getSystemResourceCollection(), TaskMeFactory.Mode.MPMT, 1, 1, 5.0
        );
        kernel.registerAlgoFactory("TaskMe_StrictMPMT", strictMpmt);
        kernel.algoSelect("TaskMe_StrictMPMT");

        Task t = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(0, 0), 30)),
                Task.TaskDistributionType.ASSIGNMENT);
        assertEquals(Collections.singletonList(near), kernel.getTaskParticipantSelectionResult(t));
        assertEquals(Collections.singletonList(near), kernel.getTaskAssignmentScheme(t));

        // Task far from both workers beyond detour limit 5.0 -> unassigned
        Task distantTask = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(30, 0), 50)),
                Task.TaskDistributionType.ASSIGNMENT);
        assertTrue(kernel.getTaskAssignmentScheme(distantTask).isEmpty());

        assertThrows(IllegalArgumentException.class, () -> strictMpmt.setMode(null));
    }
}
