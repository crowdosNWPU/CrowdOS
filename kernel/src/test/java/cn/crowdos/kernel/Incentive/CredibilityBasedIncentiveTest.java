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
package cn.crowdos.kernel.Incentive;

import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleParticipant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.system.resource.Mission;
import cn.crowdos.kernel.system.resource.MissionHistory;
import cn.crowdos.kernel.system.resource.MissionUpdateException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CredibilityBasedIncentiveTest {

    private CredibilityBasedIncentiveImpl incentive;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        incentive = new CredibilityBasedIncentiveImpl();
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testAllocateRewardsIncludesParticipantsAfterFirstCompleter() {
        Participant p1 = new SimpleParticipant();
        Participant p2 = new SimpleParticipant();
        Participant p3 = new SimpleParticipant();
        Participant untrusted = new SimpleParticipant();

        incentive.addCredibility(p2);
        incentive.addTrustedParticipant(p1);
        incentive.addTrustedParticipant(p3);

        Task task = new SimpleTask(Collections.emptyList(), Task.TaskDistributionType.ASSIGNMENT);
        List<Participant> all = Arrays.asList(p1, p2, p3, untrusted);

        incentive.allocateRewards(100.0, task, p2, all);
        Map<Participant, Double> result = incentive.IncentiveAssignment();

        assertEquals(4, result.size());
        assertTrue(result.get(p2) > 80.0);
        assertTrue(result.get(p1) > 0.0);
        assertTrue(result.get(p3) > 0.0, "Participants listed after firstParticipant must still receive trust rewards");
        assertEquals(0.0, result.get(untrusted), 1e-9);

        // Second allocation must not leak participants from previous call
        incentive.allocateRewards(50.0, task, p1, Collections.singletonList(p1));
        Map<Participant, Double> second = incentive.IncentiveAssignment();
        assertEquals(1, second.size());
        assertTrue(second.containsKey(p1));
    }

    @Test
    void testTrustedParticipantAddAndRemove() {
        Participant p = new SimpleParticipant();
        assertFalse(incentive.isTrustedParticipant(p));
        incentive.addTrustedParticipant(p);
        assertTrue(incentive.isTrustedParticipant(p));
        incentive.removeTrustedParticipant(p);
        assertFalse(incentive.isTrustedParticipant(p));
    }

    @Test
    void testKernelIncentiveSchemeHandlesMissingMissionAndValidMission() throws MissionUpdateException {
        CrowdKernel kernel = Kernel.getKernel();
        kernel.initial();

        Task unrecordedTask = new SimpleTask(Collections.emptyList(), Task.TaskDistributionType.ASSIGNMENT);
        assertTrue(kernel.getTaskIncentiveAssignmentScheme(unrecordedTask, 100.0).isEmpty());

        Participant p1 = new SimpleParticipant();
        Participant p2 = new SimpleParticipant();
        MissionHistory history = kernel.getSystemResourceCollection()
                .getResourceHandler(MissionHistory.class)
                .getResource();
        history.newMission(unrecordedTask, Arrays.asList(p1, p2));

        // Mission exists but nobody submitted yet -> safe empty map
        assertTrue(kernel.getTaskIncentiveAssignmentScheme(unrecordedTask, 100.0).isEmpty());

        Mission mission = history.getMissionsByTask(unrecordedTask).get(0);
        mission.updateSubmit(p1);

        Map<Participant, Double> rewards = kernel.getTaskIncentiveAssignmentScheme(unrecordedTask, 100.0);
        assertEquals(2, rewards.size());
        assertEquals(80.0, rewards.get(p1), 1e-9);
    }
}
