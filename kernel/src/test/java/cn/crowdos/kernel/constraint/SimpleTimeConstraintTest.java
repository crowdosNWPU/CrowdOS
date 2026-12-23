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
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class SimpleTimeConstraintTest {

    private SimpleTimeConstraint constraint;

    @BeforeEach
    void setUp() throws InvalidConstraintException {
        constraint = new SimpleTimeConstraint("2022.06.01", "2022.06.05");
    }

    @Test
    void testInvalidDateFormatOrOrderThrowsException() {
        assertThrows(InvalidConstraintException.class, () -> new SimpleTimeConstraint("2021", "2022"));
        assertThrows(InvalidConstraintException.class, () -> new SimpleTimeConstraint("2021.12.01", "2020.01.01"));
    }

    @Test
    void testSatisfy() throws ParseException {
        SimpleDateFormat df = new SimpleDateFormat("yyyy.MM.dd");
        DateCondition outside = new DateCondition(df.parse("2021.05.30").getTime());
        DateCondition inside = new DateCondition(df.parse("2022.06.04").getTime());

        assertFalse(constraint.satisfy(outside));
        assertTrue(constraint.satisfy(inside));
    }

    @Test
    void testGetConditionClass() {
        assertEquals(DateCondition.class, constraint.getConditionClass());
    }

    @Test
    void testDecomposer() throws DecomposeException {
        Decomposer<Constraint> decomposer = constraint.decomposer();
        List<Constraint> subConstraints = decomposer.decompose(10);
        assertEquals(10, subConstraints.size());
    }
}
