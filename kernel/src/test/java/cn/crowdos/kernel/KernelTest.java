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
package cn.crowdos.kernel;

import cn.crowdos.kernel.common.TimeParticipant;
import cn.crowdos.kernel.constraint.InvalidConstraintException;
import cn.crowdos.kernel.constraint.SimpleTimeConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class KernelTest {

    private CrowdKernel kernel;
    private Task task1;
    private Task task2;

    @BeforeEach
    void init() throws InvalidConstraintException {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.registerParticipant(new TimeParticipant("2022.6.1"));
        kernel.registerParticipant(new TimeParticipant("2022.6.2"));
        kernel.registerParticipant(new TimeParticipant("2022.6.3"));
        kernel.registerParticipant(new TimeParticipant("2022.6.4"));
        kernel.registerParticipant(new TimeParticipant("2022.6.5"));
        kernel.registerParticipant(new TimeParticipant("2022.6.6"));

        SimpleTimeConstraint c1 = new SimpleTimeConstraint("2022.6.1", "2022.6.5");
        task1 = new SimpleTask(Collections.singletonList(c1), Task.TaskDistributionType.RECOMMENDATION);
        SimpleTimeConstraint c2 = new SimpleTimeConstraint("2022.6.2", "2022.6.4");
        task2 = new SimpleTask(Collections.singletonList(c2), Task.TaskDistributionType.ASSIGNMENT);
        kernel.submitTask(task1);
        kernel.submitTask(task2);
    }

    @AfterEach
    void cleanup() {
        Kernel.shutdown();
    }

    @Test
    void testGetTasks() {
        List<Task> tasks = kernel.getTasks();
        assertEquals(2, tasks.size());
        assertTrue(tasks.contains(task1));
        assertTrue(tasks.contains(task2));
    }

    @Test
    void testGetParticipants() {
        assertEquals(6, kernel.getParticipants().size());
    }

    @Test
    void testGetTaskAssignmentScheme() {
        List<Participant> assigned1 = kernel.getTaskAssignmentScheme(task1);
        List<Participant> assigned2 = kernel.getTaskAssignmentScheme(task2);
        // SimpleTimeConstraint uses half-open [start, end) semantics:
        // [6.1, 6.5) -> 6.1..6.4 (4); [6.2, 6.4) -> 6.2..6.3 (2)
        assertEquals(4, assigned1.size());
        assertEquals(2, assigned2.size());
    }

    @Test
    void testGetTaskRecommendationScheme() {
        assertEquals(4, kernel.getTaskRecommendationScheme(task1).size());
        assertEquals(2, kernel.getTaskRecommendationScheme(task2).size());
    }

    @Test
    void testGetTaskParticipantSelectionResult() {
        assertEquals(4, kernel.getTaskParticipantSelectionResult(task1).size());
        assertEquals(2, kernel.getTaskParticipantSelectionResult(task2).size());
    }

    @Test
    void testUninitializedKernelThrowsException() {
        Kernel.shutdown();
        CrowdKernel uninitialized = Kernel.getKernel();
        assertFalse(uninitialized.isInitialed());
        assertThrows(UninitializedKernelException.class, uninitialized::getTasks);
    }
}
