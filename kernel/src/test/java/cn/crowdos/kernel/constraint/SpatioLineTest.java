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

public class SpatioLineTest {

    private SpatioLine spatioLine;

    @BeforeEach
    void setUp() throws InvalidConstraintException {
        Coordinate startPoint = new Coordinate(2, 3);
        Coordinate endPoint = new Coordinate(15, 15);
        spatioLine = new SpatioLine(startPoint, endPoint, 8);
    }

    @Test
    void testNegativeWidthThrowsException() {
        assertThrows(InvalidConstraintException.class,
                () -> new SpatioLine(new Coordinate(0, 0), new Coordinate(10, 10), -12));
    }

    @Test
    void testDecomposer() throws DecomposeException {
        Decomposer<Constraint> decomposer = spatioLine.decomposer();
        List<Constraint> subConstraints = decomposer.scaleDecompose(5);
        assertEquals(5, subConstraints.size());
    }

    @Test
    void testSatisfy() {
        Coordinate inside = new Coordinate(13, 17);
        Coordinate outside = new Coordinate(10, 1);
        assertTrue(spatioLine.satisfy(inside));
        assertFalse(spatioLine.satisfy(outside));
    }

    @Test
    void testGetConditionClass() {
        assertEquals(Coordinate.class, spatioLine.getConditionClass());
    }
}
