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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class SpatioPolygonTest {

    private SpatioPolygon spatioPolygon;

    @BeforeEach
    void setUp() throws InvalidConstraintException {
        List<Coordinate> polygon = new ArrayList<>();
        polygon.add(new Coordinate(0, 1));
        polygon.add(new Coordinate(1, 3));
        polygon.add(new Coordinate(2, 4));
        polygon.add(new Coordinate(4, 2));
        polygon.add(new Coordinate(2, 0));
        spatioPolygon = new SpatioPolygon(polygon);
    }

    @Test
    void testInvalidPolygonThrowsException() {
        List<Coordinate> tooFewVertices = new ArrayList<>();
        tooFewVertices.add(new Coordinate(0, 1));
        tooFewVertices.add(new Coordinate(1, 3));
        assertThrows(InvalidConstraintException.class, () -> new SpatioPolygon(tooFewVertices));

        List<Coordinate> nonConvexOrSelfIntersecting = new ArrayList<>();
        nonConvexOrSelfIntersecting.add(new Coordinate(0, 1));
        nonConvexOrSelfIntersecting.add(new Coordinate(1, 3));
        nonConvexOrSelfIntersecting.add(new Coordinate(2, 4));
        nonConvexOrSelfIntersecting.add(new Coordinate(2, 0));
        nonConvexOrSelfIntersecting.add(new Coordinate(4, 2));
        assertThrows(InvalidConstraintException.class, () -> new SpatioPolygon(nonConvexOrSelfIntersecting));
    }

    @Test
    void testSatisfy() {
        assertTrue(spatioPolygon.satisfy(new Coordinate(2, 2)));
        assertFalse(spatioPolygon.satisfy(new Coordinate(4, 0)));
    }

    @Test
    void testDecomposer() throws DecomposeException {
        Decomposer<Constraint> decomposer = spatioPolygon.decomposer();
        List<Constraint> subConstraints = decomposer.scaleDecompose(15);
        assertFalse(subConstraints.isEmpty());
    }

    @Test
    void testGetConditionClass() {
        assertEquals(Coordinate.class, spatioPolygon.getConditionClass());
    }
}
