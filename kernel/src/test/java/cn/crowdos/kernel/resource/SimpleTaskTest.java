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
package cn.crowdos.kernel.resource;

import cn.crowdos.kernel.DecomposeException;
import cn.crowdos.kernel.Decomposer;
import cn.crowdos.kernel.common.TimeParticipant;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.InvalidConstraintException;
import cn.crowdos.kernel.constraint.SimpleTimeConstraint;
import cn.crowdos.kernel.constraint.SpatioLine;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SimpleTaskTest {

    private SimpleTask task;

    @BeforeEach
    void setUp() throws InvalidConstraintException {
        SimpleTimeConstraint timeConst = new SimpleTimeConstraint("2022.6.1", "2022.6.5");
        task = new SimpleTask(Collections.singletonList(timeConst), Task.TaskDistributionType.RECOMMENDATION);
    }

    @Test
    void testDecomposerSingleConstraint() throws DecomposeException {
        Decomposer<Task> decomposer = task.decomposer();
        List<Task> subTasks = decomposer.decompose(5);
        assertEquals(5, subTasks.size());
        for (Task sub : subTasks) {
            assertEquals(1, sub.constraints().size());
        }
    }

    @Test
    void testDecomposerMultipleConstraintsDoNotShareConstraintList() throws InvalidConstraintException, DecomposeException {
        SimpleTimeConstraint timeConst = new SimpleTimeConstraint("2022.6.1", "2022.6.5");
        SpatioLine lineConst = new SpatioLine(new Coordinate(0, 0), new Coordinate(10, 10), 4.0);
        SimpleTask multiTask = new SimpleTask(Arrays.asList(timeConst, lineConst), Task.TaskDistributionType.ASSIGNMENT);

        List<Task> subTasks = multiTask.decomposer().decompose(4);
        assertEquals(16, subTasks.size());
        for (Task sub : subTasks) {
            assertEquals(2, sub.constraints().size(), "Each decomposed subtask must have exactly 2 independent constraints");
        }
        assertNotSame(subTasks.get(0).constraints(), subTasks.get(1).constraints());
    }

    @Test
    void testTaskMetadataAndStatus() {
        assertEquals(Task.TaskDistributionType.RECOMMENDATION, task.getTaskDistributionType());
        assertEquals(Task.TaskStatus.READY, task.getTaskStatus());
        assertEquals(1, task.constraints().size());
        assertTrue(task.assignable());
        assertFalse(task.finished());

        task.setTaskStatus(Task.TaskStatus.FINISHED);
        assertFalse(task.assignable());
        assertTrue(task.finished());
    }

    @Test
    void testCanAssignToChecksBothAbilityPresenceAndSatisfaction() {
        TimeParticipant matching = new TimeParticipant("2022.6.3");
        TimeParticipant outOfRange = new TimeParticipant("2022.6.10");
        SimpleParticipant lackingTimeAbility = new SimpleParticipant(new Coordinate(1, 1));

        assertTrue(task.canAssignTo(matching));
        assertFalse(task.canAssignTo(outOfRange));
        assertFalse(task.canAssignTo(lackingTimeAbility));
        assertFalse(task.canAssignTo(null));
    }
}
