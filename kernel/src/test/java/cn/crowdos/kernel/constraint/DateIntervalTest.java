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
package cn.crowdos.kernel.constraint;

import cn.crowdos.kernel.DecomposeException;
import cn.crowdos.kernel.Decomposer;
import cn.crowdos.kernel.wrapper.DateCondition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class DateIntervalTest {

    private DateInterval dateInterval;

    @BeforeEach
    void setUp() throws InvalidConstraintException {
        dateInterval = new DateInterval("2023-04-01", "2023-05-06");
    }

    @Test
    void testInvalidRangeThrowsException() {
        assertThrows(InvalidConstraintException.class, () -> new DateInterval("2023-04-08", "2023-04-01"));
        assertThrows(InvalidConstraintException.class,
                () -> new DateInterval(LocalDate.of(2023, 4, 18), LocalDate.of(2023, 4, 8)));
    }

    @Test
    void testDecomposer() throws DecomposeException {
        Decomposer<Constraint> decomposer = dateInterval.decomposer();
        List<Constraint> subConstraints = decomposer.scaleDecompose(10);
        assertEquals(10, subConstraints.size());
    }

    @Test
    void testSatisfy() throws ParseException {
        SimpleDateFormat df = new SimpleDateFormat("yyyy.MM.dd");
        DateCondition inside = new DateCondition(df.parse("2023.04.03").getTime());
        DateCondition outside = new DateCondition(df.parse("2023.06.04").getTime());

        assertTrue(dateInterval.satisfy(inside));
        assertFalse(dateInterval.satisfy(outside));
    }

    @Test
    void testGetConditionClass() {
        assertEquals(DateCondition.class, dateInterval.getConditionClass());
    }
}
