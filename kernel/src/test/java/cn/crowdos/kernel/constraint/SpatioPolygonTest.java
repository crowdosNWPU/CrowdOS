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
import java.util.Arrays;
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

        List<Coordinate> selfIntersecting = new ArrayList<>();
        selfIntersecting.add(new Coordinate(0, 1));
        selfIntersecting.add(new Coordinate(1, 3));
        selfIntersecting.add(new Coordinate(2, 4));
        selfIntersecting.add(new Coordinate(2, 0));
        selfIntersecting.add(new Coordinate(4, 2));
        assertThrows(InvalidConstraintException.class, () -> new SpatioPolygon(selfIntersecting));

        assertThrows(InvalidConstraintException.class, () -> new SpatioPolygon((List<Coordinate>) null));
    }

    @Test
    void testSatisfyAndPointInPolygon() {
        assertTrue(spatioPolygon.satisfy(new Coordinate(2, 2)));
        assertFalse(spatioPolygon.satisfy(new Coordinate(4, 0)));
        assertFalse(SpatioPolygon.PointInPolygon(null, spatioPolygon.getPolygon()));
        assertFalse(SpatioPolygon.PointInPolygon(new Coordinate(2, 2), null));
    }

    @Test
    void testComputeSubPolygonConvexSquareProducesExactFourVertexRectangles() throws InvalidConstraintException {
        List<Coordinate> square = Arrays.asList(
                new Coordinate(0, 0),
                new Coordinate(4, 0),
                new Coordinate(4, 4),
                new Coordinate(0, 4)
        );
        SpatioPolygon poly = new SpatioPolygon(square);
        List<Constraint> subs = poly.ComputeSubPolygon(square, 2);

        assertEquals(4, subs.size());
        for (Constraint c : subs) {
            assertTrue(c instanceof SpatioPolygon);
            SpatioPolygon sub = (SpatioPolygon) c;
            List<Coordinate> verts = sub.getPolygon();
            assertEquals(4, verts.size(), "Each sub-polygon must be a 4-vertex axis-aligned rectangle");

            // Verify bottom-left -> bottom-right -> top-right -> top-left rectangle geometry
            assertEquals(verts.get(0).getLatitude(), verts.get(1).getLatitude(), 1e-9);
            assertEquals(verts.get(2).getLatitude(), verts.get(3).getLatitude(), 1e-9);
            assertEquals(verts.get(0).getLongitude(), verts.get(3).getLongitude(), 1e-9);
            assertEquals(verts.get(1).getLongitude(), verts.get(2).getLongitude(), 1e-9);
            assertTrue(verts.get(1).getLongitude() > verts.get(0).getLongitude());
            assertTrue(verts.get(2).getLatitude() > verts.get(0).getLatitude());

            double cx = (verts.get(0).getLongitude() + verts.get(2).getLongitude()) * 0.5;
            double cy = (verts.get(0).getLatitude() + verts.get(2).getLatitude()) * 0.5;
            Coordinate center = new Coordinate(cx, cy);
            assertTrue(sub.satisfy(center), "Sub-rectangle must contain its own center");
            assertTrue(poly.satisfy(center), "Sub-rectangle center must lie inside parent polygon");
        }
    }

    @Test
    void testComputeSubPolygonNegativeCoordinates() throws InvalidConstraintException {
        // Western & Southern hemisphere coordinates (e.g., negative longitude and latitude)
        List<Coordinate> negSquare = Arrays.asList(
                new Coordinate(-122.42, -33.90),
                new Coordinate(-122.38, -33.90),
                new Coordinate(-122.38, -33.86),
                new Coordinate(-122.42, -33.86)
        );
        SpatioPolygon poly = new SpatioPolygon(negSquare);
        assertTrue(SpatioPolygon.PointInPolygon(new Coordinate(-122.40, -33.88), negSquare));
        assertFalse(SpatioPolygon.PointInPolygon(new Coordinate(-122.35, -33.88), negSquare));

        List<Constraint> subs = poly.ComputeSubPolygon(negSquare, 3);
        assertEquals(9, subs.size(), "3x3 grid over negative-coordinate rectangle must produce 9 cells");
        for (Constraint c : subs) {
            SpatioPolygon sub = (SpatioPolygon) c;
            assertEquals(4, sub.getPolygon().size());
            double cx = (sub.getPolygon().get(0).getLongitude() + sub.getPolygon().get(2).getLongitude()) * 0.5;
            double cy = (sub.getPolygon().get(0).getLatitude() + sub.getPolygon().get(2).getLatitude()) * 0.5;
            assertTrue(poly.satisfy(new Coordinate(cx, cy)));
        }
    }

    @Test
    void testComputeSubPolygonConcaveLShapeExcludesNotch() throws InvalidConstraintException {
        // Concave L-shaped polygon occupying 7 of 16 unit cells in [0,4] x [0,4]
        List<Coordinate> lShape = Arrays.asList(
                new Coordinate(0, 0),
                new Coordinate(4, 0),
                new Coordinate(4, 1),
                new Coordinate(1, 1),
                new Coordinate(1, 4),
                new Coordinate(0, 4)
        );
        SpatioPolygon poly = new SpatioPolygon(lShape);
        assertTrue(poly.satisfy(new Coordinate(0.5, 3.5)));
        assertTrue(poly.satisfy(new Coordinate(3.5, 0.5)));
        assertFalse(poly.satisfy(new Coordinate(2.5, 2.5)));

        List<Constraint> subs = poly.ComputeSubPolygon(lShape, 4);
        assertEquals(7, subs.size(), "4x4 grid over L-shape must keep exactly the 7 interior cells");
        for (Constraint c : subs) {
            SpatioPolygon sub = (SpatioPolygon) c;
            assertEquals(4, sub.getPolygon().size());
            double cx = (sub.getPolygon().get(0).getLongitude() + sub.getPolygon().get(2).getLongitude()) * 0.5;
            double cy = (sub.getPolygon().get(0).getLatitude() + sub.getPolygon().get(2).getLatitude()) * 0.5;
            assertTrue(poly.satisfy(new Coordinate(cx, cy)));
            assertFalse(cx > 1.0 && cy > 1.0, "No cell center may fall in the concave exterior notch");
        }
    }

    @Test
    void testComputeSubPolygonNonPositiveCopiesHandledSafely() throws InvalidConstraintException {
        List<Coordinate> square = Arrays.asList(
                new Coordinate(0, 0),
                new Coordinate(2, 0),
                new Coordinate(2, 2),
                new Coordinate(0, 2)
        );
        SpatioPolygon poly = new SpatioPolygon(square);
        assertTrue(poly.ComputeSubPolygon(square, 0).isEmpty());
        assertTrue(poly.ComputeSubPolygon(square, -3).isEmpty());
    }

    @Test
    void testDecomposerScaleDecompose() throws DecomposeException {
        Decomposer<Constraint> decomposer = spatioPolygon.decomposer();
        assertThrows(DecomposeException.class, () -> decomposer.scaleDecompose(-1));
        assertThrows(DecomposeException.class, () -> decomposer.scaleDecompose(0));

        List<Constraint> trivial = decomposer.scaleDecompose(1);
        assertEquals(1, trivial.size());

        List<Constraint> subConstraints = decomposer.scaleDecompose(15);
        assertFalse(subConstraints.isEmpty());
        for (Constraint c : subConstraints) {
            assertTrue(c instanceof SpatioPolygon);
            SpatioPolygon sub = (SpatioPolygon) c;
            assertEquals(4, sub.getPolygon().size());
            double cx = (sub.getPolygon().get(0).getLongitude() + sub.getPolygon().get(2).getLongitude()) * 0.5;
            double cy = (sub.getPolygon().get(0).getLatitude() + sub.getPolygon().get(2).getLatitude()) * 0.5;
            assertTrue(spatioPolygon.satisfy(new Coordinate(cx, cy)));
        }
    }

    @Test
    void testGetConditionClass() {
        assertEquals(Coordinate.class, spatioPolygon.getConditionClass());
    }
}
