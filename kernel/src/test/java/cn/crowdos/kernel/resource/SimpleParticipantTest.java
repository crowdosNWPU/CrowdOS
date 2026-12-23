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

import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.wrapper.DateCondition;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SimpleParticipantTest {

    @Test
    void testDefaultParticipantAvailabilityAndLocationAbility() {
        SimpleParticipant participant = new SimpleParticipant(new Coordinate(10.0, 20.0));
        assertTrue(participant.available());
        assertEquals(Participant.ParticipantStatus.AVAILABLE, participant.getStatus());
        assertTrue(participant.hasAbility(Coordinate.class));
        assertEquals(new Coordinate(10.0, 20.0), participant.getAbility(Coordinate.class));
        assertFalse(participant.hasAbility(DateCondition.class));
        assertNull(participant.getAbility(DateCondition.class));
    }

    @Test
    void testEmptyParticipantHasNoLocationAbilityUntilSet() {
        SimpleParticipant participant = new SimpleParticipant();
        assertFalse(participant.hasAbility(Coordinate.class));
        participant.setLocation(new Coordinate(1.0, 2.0));
        assertTrue(participant.hasAbility(Coordinate.class));
        assertEquals(new Coordinate(1.0, 2.0), participant.getAbility(Coordinate.class));
    }
}
