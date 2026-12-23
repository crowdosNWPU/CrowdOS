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

public class DateDeadlineTest {

    private DateDeadline dateDeadline;

    @BeforeEach
    void setUp() throws InvalidConstraintException {
        dateDeadline = new DateDeadline("4023-04-18");
    }

    @Test
    void testInvalidPastDeadlineThrowsException() {
        assertThrows(InvalidConstraintException.class, () -> new DateDeadline("2022-04-07"));
        assertThrows(InvalidConstraintException.class, () -> new DateDeadline(LocalDate.of(2022, 4, 7)));
    }

    @Test
    void testDecomposer() throws DecomposeException {
        Decomposer<Constraint> decomposer = dateDeadline.decomposer();
        List<Constraint> subConstraints = decomposer.scaleDecompose(10);
        assertEquals(10, subConstraints.size());
    }

    @Test
    void testSatisfy() throws ParseException {
        SimpleDateFormat df = new SimpleDateFormat("yyyy.MM.dd");
        DateCondition beforeDeadline = new DateCondition(df.parse("3023.04.10").getTime());
        DateCondition afterDeadline = new DateCondition(df.parse("7023.06.04").getTime());

        assertTrue(dateDeadline.satisfy(beforeDeadline));
        assertFalse(dateDeadline.satisfy(afterDeadline));
    }

    @Test
    void testGetConditionClass() {
        assertEquals(DateCondition.class, dateDeadline.getConditionClass());
    }
}
