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
import cn.crowdos.kernel.constraint.InvalidConstraintException;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.constraint.SimpleTimeConstraint;
import cn.crowdos.kernel.wrapper.DateCondition;
import cn.crowdos.kernel.wrapper.IntegerCondition;
import org.junit.jupiter.api.Test;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ParticipantAbilityReflectionTest {

    static class BaseAnnotatedParticipant extends AbstractParticipant {
        @ability
        private Coordinate gps;

        BaseAnnotatedParticipant(Coordinate gps) {
            this.gps = gps;
            this.status = ParticipantStatus.AVAILABLE;
        }
    }

    static class RichAnnotatedParticipant extends BaseAnnotatedParticipant {
        @ability
        private DateCondition activeDate;

        @ability
        private IntegerCondition level;

        @SuppressWarnings("unused")
        private final String nonAbilityField = "ignored";

        RichAnnotatedParticipant(Coordinate gps, DateCondition activeDate, IntegerCondition level) {
            super(gps);
            this.activeDate = activeDate;
            this.level = level;
        }
    }

    @Test
    void testAnnotationReflectionDiscoversOwnAndInheritedAbilities() throws ParseException {
        SimpleDateFormat df = new SimpleDateFormat("yyyy.MM.dd");
        DateCondition date = new DateCondition(df.parse("2026.12.23").getTime());
        Coordinate gps = new Coordinate(108.9, 34.2);
        IntegerCondition level = new IntegerCondition(5);

        RichAnnotatedParticipant p = new RichAnnotatedParticipant(gps, date, level);

        assertTrue(p.hasAbility(Coordinate.class));
        assertTrue(p.hasAbility(DateCondition.class));
        assertTrue(p.hasAbility(IntegerCondition.class));
        assertEquals(gps, p.getAbility(Coordinate.class));
        assertEquals(date, p.getAbility(DateCondition.class));
        assertEquals(level, p.getAbility(IntegerCondition.class));
    }

    @Test
    void testCanAssignToRejectsParticipantMissingRequiredAbility() throws InvalidConstraintException, ParseException {
        SimpleDateFormat df = new SimpleDateFormat("yyyy.MM.dd");
        DateCondition date = new DateCondition(df.parse("2026.12.23").getTime());

        Task dualConstraintTask = new SimpleTask(
                Arrays.asList(
                        new POIConstraint(new Coordinate(108.9, 34.2), 5.0),
                        new SimpleTimeConstraint("2026.12.20", "2026.12.25")
                ),
                Task.TaskDistributionType.ASSIGNMENT
        );

        BaseAnnotatedParticipant gpsOnly = new BaseAnnotatedParticipant(new Coordinate(108.9, 34.2));
        RichAnnotatedParticipant fullMatch = new RichAnnotatedParticipant(
                new Coordinate(108.9, 34.2), date, new IntegerCondition(3)
        );

        assertFalse(dualConstraintTask.canAssignTo(gpsOnly),
                "Participant missing DateCondition must fail canAssignTo()");
        assertTrue(dualConstraintTask.canAssignTo(fullMatch),
                "Participant satisfying both Coordinate and DateCondition must pass canAssignTo()");
    }
}
