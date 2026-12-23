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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

public class SpatioPointTest {

    private SpatioPoint spatioPoint;

    @BeforeEach
    void setUp() throws InvalidConstraintException {
        spatioPoint = new SpatioPoint(new Coordinate(55.764, 59.253), 10);
    }

    @Test
    void testNegativeRadiusThrowsException() {
        assertThrows(InvalidConstraintException.class,
                () -> new SpatioPoint(new Coordinate(55.764, 69.253), -10));
    }

    @Test
    void testSatisfy() {
        Coordinate inside = new Coordinate(57.563, 60.125);
        Coordinate outside = new Coordinate(12.589, 0.265);
        assertTrue(spatioPoint.satisfy(inside));
        assertFalse(spatioPoint.satisfy(outside));
    }

    @Test
    void testGetConditionClass() {
        assertEquals(Coordinate.class, spatioPoint.getConditionClass());
    }
}
