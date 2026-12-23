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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class SpatioRectangularTest {

    private SpatioRectangular constraint;

    @BeforeEach
    void setUp() throws InvalidConstraintException {
        constraint = new SpatioRectangular(new Coordinate(0, 0), new Coordinate(10, 10));
    }

    @Test
    void testDegenerateRectangleThrowsException() {
        assertThrows(InvalidConstraintException.class,
                () -> new SpatioRectangular(new Coordinate(0, 0), new Coordinate(0, 100)));
    }

    @Test
    void testSatisfy() {
        assertTrue(constraint.satisfy(new Coordinate(0, 0)));
        assertFalse(constraint.satisfy(new Coordinate(10, 10)));
        assertTrue(constraint.satisfy(new Coordinate(5, 5)));
        assertFalse(constraint.satisfy(new Coordinate(20, 20)));
    }

    @Test
    void testGetConditionClass() {
        assertEquals(Coordinate.class, constraint.getConditionClass());
    }

    @Test
    void testDecomposer() throws DecomposeException {
        Decomposer<Constraint> decomposer = constraint.decomposer();
        List<Constraint> subConstraints = decomposer.decompose(100);
        assertEquals(1, subConstraints.size());
    }
}
