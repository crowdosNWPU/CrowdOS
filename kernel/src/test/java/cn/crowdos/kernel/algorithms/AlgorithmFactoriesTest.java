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
package cn.crowdos.kernel.algorithms;

import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.InvalidConstraintException;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.constraint.SimpleTimeConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleParticipant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AlgorithmFactoriesTest {

    private CrowdKernel kernel;
    private SimpleParticipant pNear1;
    private SimpleParticipant pNear2;
    private SimpleParticipant pFar;
    private SimpleParticipant pBusy;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();

        pNear1 = new SimpleParticipant(new Coordinate(1.0, 1.0));
        pNear2 = new SimpleParticipant(new Coordinate(10.0, 10.0));
        pFar = new SimpleParticipant(new Coordinate(50.0, 50.0));
        pBusy = new SimpleParticipant(new Coordinate(0.0, 0.0));
        pBusy.setStatus(Participant.ParticipantStatus.BUSY);

        kernel.registerParticipant(pBusy);
        kernel.registerParticipant(pFar);
        kernel.registerParticipant(pNear1);
        kernel.registerParticipant(pNear2);
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @ParameterizedTest
    @ValueSource(strings = {"T_Most", "PTMost", "T_Random", "GGA_I"})
    void testSingleTaskAssignmentSelectsEligibleCandidateWithoutClassCastOrIndexBug(String algoName) {
        kernel.algoSelect(algoName);
        assertEquals(algoName, kernel.getActiveAlgorithm());

        POIConstraint poi = new POIConstraint(new Coordinate(0.0, 0.0), 20.0);
        Task task = new SimpleTask(Collections.singletonList(poi), Task.TaskDistributionType.ASSIGNMENT);
        kernel.submitTask(task);

        List<Participant> assigned = kernel.getTaskAssignmentScheme(task);
        assertNotNull(assigned);
        assertEquals(1, assigned.size(), algoName + " should assign exactly 1 worker for p=1");
        Participant chosen = assigned.get(0);
        assertTrue(chosen.available(), "Busy participant must not be assigned");
        assertTrue(task.canAssignTo(chosen), "Assigned participant must satisfy POI constraint");
        assertNotEquals(pFar, chosen, "Out-of-radius participant must not be assigned");
        assertNotEquals(pBusy, chosen, "Unavailable participant must not be assigned");
    }

    @Test
    void testTMostSingleTaskPicksNearestAvailableParticipant() {
        kernel.algoSelect("T_Most");
        POIConstraint poi = new POIConstraint(new Coordinate(0.0, 0.0), 20.0);
        Task task = new SimpleTask(Collections.singletonList(poi), Task.TaskDistributionType.ASSIGNMENT);
        kernel.submitTask(task);

        List<Participant> assigned = kernel.getTaskAssignmentScheme(task);
        assertEquals(Collections.singletonList(pNear1), assigned);
    }

    @ParameterizedTest
    @ValueSource(strings = {"T_Most", "PTMost", "T_Random", "GGA_I"})
    void testMultiTaskAssignmentAssignsEveryTask(String algoName) {
        kernel.algoSelect(algoName);

        Task t1 = new SimpleTask(
                Collections.singletonList(new POIConstraint(new Coordinate(0.5, 0.5), 100.0)),
                Task.TaskDistributionType.ASSIGNMENT
        );
        Task t2 = new SimpleTask(
                Collections.singletonList(new POIConstraint(new Coordinate(11.0, 11.0), 100.0)),
                Task.TaskDistributionType.ASSIGNMENT
        );
        Task t3 = new SimpleTask(
                Collections.singletonList(new POIConstraint(new Coordinate(49.0, 49.0), 100.0)),
                Task.TaskDistributionType.ASSIGNMENT
        );
        ArrayList<Task> tasks = new ArrayList<>();
        tasks.add(t1);
        tasks.add(t2);
        tasks.add(t3);

        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);
        assertNotNull(scheme);
        assertEquals(3, scheme.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(1, scheme.get(i).size(), algoName + " task " + i + " should have 1 assigned participant");
            assertTrue(scheme.get(i).get(0).available());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"T_Most", "PTMost", "T_Random", "GGA_I"})
    void testMultiTaskWithFewerWorkersThanTasksTerminatesCleanly(String algoName) {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(algoName);

        SimpleParticipant solo = new SimpleParticipant(new Coordinate(5.0, 5.0));
        kernel.registerParticipant(solo);

        ArrayList<Task> tasks = new ArrayList<>();
        tasks.add(new SimpleTask(
                Collections.singletonList(new POIConstraint(new Coordinate(1.0, 1.0), 50.0)),
                Task.TaskDistributionType.ASSIGNMENT
        ));
        tasks.add(new SimpleTask(
                Collections.singletonList(new POIConstraint(new Coordinate(9.0, 9.0), 50.0)),
                Task.TaskDistributionType.ASSIGNMENT
        ));

        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);
        assertNotNull(scheme);
        assertEquals(2, scheme.size());
        assertEquals(Collections.singletonList(solo), scheme.get(0));
        assertEquals(Collections.singletonList(solo), scheme.get(1));
    }

    @Test
    void testNoEligibleCandidatesReturnsEmptySchemeAndNonPoiReturnsNull() throws InvalidConstraintException {
        kernel.algoSelect("T_Most");

        Task unreachablePoiTask = new SimpleTask(
                Collections.singletonList(new POIConstraint(new Coordinate(999.0, 999.0), 1.0)),
                Task.TaskDistributionType.ASSIGNMENT
        );
        List<Participant> empty = kernel.getTaskAssignmentScheme(unreachablePoiTask);
        assertNotNull(empty);
        assertTrue(empty.isEmpty());

        Task nonPoiTask = new SimpleTask(
                Collections.singletonList(new SimpleTimeConstraint("2022.06.01", "2022.06.05")),
                Task.TaskDistributionType.ASSIGNMENT
        );
        assertNull(kernel.getTaskAssignmentScheme(nonPoiTask));
    }
}
