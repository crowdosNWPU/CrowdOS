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
package cn.crowdos.kernel.system.resource;

import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleParticipant;
import cn.crowdos.kernel.resource.SimpleTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MissionTest {

    private Mission mission;
    private List<Participant> participants;
    private SimpleTask simpleTask;

    @BeforeEach
    void setUp() {
        simpleTask = new SimpleTask(null, null);
        participants = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            participants.add(new SimpleParticipant());
        }
        mission = new Mission(simpleTask, participants);
    }

    @Test
    void testGetFirstSubmitParticipant() throws MissionUpdateException {
        assertNull(mission.getFirstSubmitParticipant());
        mission.updateSubmit(participants.get(1));
        assertEquals(participants.get(1), mission.getFirstSubmitParticipant());
    }

    @Test
    void testGetParticipants() {
        assertEquals(4, mission.getParticipants().size());
        assertEquals(participants, mission.getParticipants());
    }

    @Test
    void testBelongTo() {
        SimpleTask task2 = new SimpleTask(null, null);
        assertTrue(mission.belongTo(simpleTask));
        assertFalse(mission.belongTo(task2));
    }

    @Test
    void testUpdateSubmitForUnrelatedParticipantThrowsException() {
        SimpleParticipant outsider = new SimpleParticipant();
        assertThrows(MissionUpdateException.class, () -> mission.updateSubmit(outsider));
    }

    @Test
    void testUpdateSubmitOrdersByTimestamp() throws MissionUpdateException, ParseException {
        mission.updateSubmit(participants.get(0));
        assertEquals(participants.get(0), mission.getFirstSubmitParticipant());

        SimpleDateFormat sf = new SimpleDateFormat("yyyy");
        mission.updateSubmit(participants.get(1), sf.parse("1999"));
        assertEquals(participants.get(1), mission.getFirstSubmitParticipant());
    }

    @Test
    void testInvolved() {
        for (Participant participant : participants) {
            assertTrue(mission.involved(participant));
        }
        assertFalse(mission.involved(new SimpleParticipant()));
    }
}
