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

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class DecomposeSpatioLineTest {

    private DecomposeSpatioLine decomposeSpatioLine;

    @BeforeEach
    void setUp() throws InvalidConstraintException {
        List<Coordinate> pointList = new ArrayList<>();
        pointList.add(new Coordinate(0, 1));
        pointList.add(new Coordinate(1, 3));
        pointList.add(new Coordinate(2, 4));
        pointList.add(new Coordinate(4, 2));
        pointList.add(new Coordinate(2, 0));
        decomposeSpatioLine = new DecomposeSpatioLine(8, pointList);
    }

    @Test
    void testNegativeWidthThrowsException() {
        List<Coordinate> pointList = new ArrayList<>();
        pointList.add(new Coordinate(0, 1));
        pointList.add(new Coordinate(1, 3));
        pointList.add(new Coordinate(2, 4));
        assertThrows(InvalidConstraintException.class, () -> new DecomposeSpatioLine(-12, pointList));
    }

    @Test
    void testDecomposePointsListToLines() throws InvalidConstraintException {
        List<SpatioLine> lines = decomposeSpatioLine.DecomposePointslistToLines();
        assertEquals(4, lines.size());
    }
}
