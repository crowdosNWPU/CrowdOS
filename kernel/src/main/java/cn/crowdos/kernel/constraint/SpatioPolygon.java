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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 *
 * A SpatioPolygon class represents a polygon in a two-dimensional space. It implements the Constraint interface.
 */

public class SpatioPolygon implements Constraint{
    private final List<Coordinate> polygon;

    /**
     * Constructs a SpatioPolygon with the given list of coordinates.
     *
     * @param polygon the list of coordinates representing the polygon vertices.
     * @throws InvalidConstraintException if the polygon is invalid.
     */

    public SpatioPolygon(List<Coordinate> polygon) throws InvalidConstraintException {
        if (polygon == null || !PolygonValidityChecker(polygon)) {
            throw new InvalidConstraintException("polygon is invalid");
        }
        this.polygon = new ArrayList<>(polygon);
    }

    /**
     * Returns an unmodifiable view of this polygon's ordered vertices.
     *
     * @return polygon vertices
     */
    public List<Coordinate> getPolygon() {
        return Collections.unmodifiableList(polygon);
    }

    /**
     * Constructs a SpatioPolygon with the given array of coordinates.
     *
     * @param polygon the array of coordinates representing the polygon vertices.
     * @throws InvalidConstraintException if the polygon is invalid.
     */
    public SpatioPolygon(Coordinate... polygon) throws InvalidConstraintException {
        this(Arrays.asList(polygon));
    }

    /**
     * Returns a Decomposer object that decomposes the constraint.
     *
     * @return a Decomposer object that decomposes the constraint.
     */
    @Override
    public Decomposer<Constraint> decomposer() {
        return new Decomposer<Constraint>() {
            @Override
            public List<Constraint> trivialDecompose() {
                try {
                    return Collections.singletonList(new SpatioPolygon(polygon));
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }

            @Override
            public List<Constraint> scaleDecompose(int scale) throws DecomposeException {
                if (scale <= 0) {
                    throw new DecomposeException("invalid decompose scale");
                }
                if (scale == 1) {
                    return trivialDecompose();
                }
                int copies = Math.max(1, (int) Math.ceil(Math.sqrt(scale)));
                try {
                    return ComputeSubPolygon(polygon, copies);
                } catch (InvalidConstraintException e) {
                    throw new DecomposeException("failed to decompose polygon: " + e.getMessage());
                }
            }
        };
    }

    /**
     * Checks if the given condition is satisfied by the constraint.
     *
     * @param condition the condition to check.
     * @return true if the condition is satisfied by the constraint, false otherwise.
     */

    @Override
    public boolean satisfy(Condition condition) {
        if(!(condition instanceof Coordinate)) return false;
        Coordinate coordinate = (Coordinate) condition;
        return PointInPolygon(coordinate,polygon);
    }

    /**
     * Returns the class of the condition of the constraint.
     *
     * @return the class of the condition of the constraint.
     */
    @Override
    public Class<? extends Condition> getConditionClass() {
        return Coordinate.class;
    }

    /**
     * Returns a string representation of the constraint.
     *
     * @return a string representation of the constraint.
     */
    @Override
    public String toString(){
        String str = "SpatioPolygon{";
        for(Object item:polygon){
            str += item;
            str += ";";
        }
        str += "}";
        return str;
    }

    /**
     * Returns a description of the constraint.
     *
     * @return a description of the constraint.
     */
    @Override
    public String description() {
        return toString();
    }

    /**
     *
     * Checks the validity of a polygon represented as a list of coordinates.
     *
     * @param polygon a list of coordinates representing the polygon
     * @return true if the polygon is valid, false otherwise
     */

    private boolean PolygonValidityChecker (List<Coordinate> polygon){
        int pointsNum = polygon.size();
        if(pointsNum<3) return false;

        for(int i=0;i<polygon.size();i++){
            Coordinate p1 = polygon.get(i);
            Coordinate p2 = polygon.get((i+1)%pointsNum);
            if(p1.equals(p2)) return false;
        }

        for (int i = 0; i < pointsNum; i++) {
            Coordinate A = polygon.get(i);
            Coordinate B = polygon.get((i + 1) % pointsNum);
            for (int j = i + 2; j < pointsNum; j++) {
                Coordinate C = polygon.get(j);
                Coordinate D = polygon.get((j + 1) % pointsNum);
                if (SegmentsIntersect(A, B, C, D)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     *
     * Checks if two line segments intersect.
     * @param A the first endpoint of the first line segment
     * @param B the second endpoint of the first line segment
     * @param C the first endpoint of the second line segment
     * @param D the second endpoint of the second line segment
     * @return true if the line segments intersect, false otherwise
     */
    private boolean SegmentsIntersect(Coordinate A, Coordinate B, Coordinate C, Coordinate D) {
        double ccw1 = ccw(A, B, C);
        double ccw2 = ccw(A, B, D);
        double ccw3 = ccw(C, D, A);
        double ccw4 = ccw(C, D, B);
        return (ccw1 * ccw2 < 0) && (ccw3 * ccw4 < 0);
    }


    /**
     *
     * Calculates the cross product of two vectors.
     * @param A the first vector
     * @param B the second vector
     * @param C the third vector
     * @return the cross product of AB and AC
     */
    private double ccw(Coordinate A, Coordinate B, Coordinate C) {
        return (B.longitude - A.longitude) * (C.latitude - A.latitude) - (B.latitude - A.latitude) * (C.longitude - A.longitude);
    }


    /**
     *
     * Determines if a given point is inside a polygon by counting the number of times a line from the point to the right intersects with the polygon.
     * @param point The point to check for inside the polygon.
     * @param polygon The list of vertices that form the polygon.
     * @return true if the point is inside the polygon, false otherwise.
     */
    public static boolean PointInPolygon(Coordinate point, List<Coordinate> polygon) {
        if (point == null || polygon == null || polygon.size() < 3) {
            return false;
        }
        int crossings = 0;
        for (int i = 0; i < polygon.size(); i++) {
            Coordinate vertex1 = polygon.get(i);
            Coordinate vertex2 = polygon.get((i + 1) % polygon.size());

            if (vertex1.longitude== vertex2.longitude) {
                continue;
            }

            if (point.longitude < Math.min(vertex1.longitude, vertex2.longitude)) {
                continue;
            }

            if (point.longitude >= Math.max(vertex1.longitude, vertex2.longitude)) {
                continue;
            }

            double slope = (vertex2.latitude - vertex1.latitude) / (vertex2.longitude - vertex1.longitude);
            double intersect = vertex1.latitude + (point.longitude - vertex1.longitude) * slope;

            if (intersect > point.latitude) {
                crossings++;
            }
        }

        return (crossings % 2 != 0);
    }

    /**
     * Divides a polygon into axis-aligned rectangular sub-polygons by partitioning its bounding box
     * into a {@code copies x copies} grid and keeping every cell whose center lies inside {@code polygon}.
     *
     * @param polygon The polygon to divide into sub-polygons.
     * @param copies  The number of grid partitions along each axis ({@code <= 0} returns an empty list).
     * @return A list of 4-vertex rectangular {@link SpatioPolygon} constraints covering the polygon interior.
     * @throws InvalidConstraintException if {@code polygon} is null/invalid or a sub-polygon is invalid.
     */
    public List<Constraint> ComputeSubPolygon(List<Coordinate> polygon, int copies) throws InvalidConstraintException {
        List<Constraint> subPolygons = new ArrayList<>();
        if (polygon == null || polygon.size() < 3) {
            throw new InvalidConstraintException("polygon is invalid");
        }
        if (copies <= 0) {
            return subPolygons;
        }

        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (Coordinate point : polygon) {
            if (point == null) {
                throw new InvalidConstraintException("polygon contains null vertex");
            }
            if (point.longitude < minX) minX = point.longitude;
            if (point.longitude > maxX) maxX = point.longitude;
            if (point.latitude < minY) minY = point.latitude;
            if (point.latitude > maxY) maxY = point.latitude;
        }

        if (!(maxX > minX) || !(maxY > minY)) {
            return subPolygons;
        }

        double xstep = (maxX - minX) / copies;
        double ystep = (maxY - minY) / copies;

        for (int col = 0; col < copies; col++) {
            double x0 = minX + col * xstep;
            double x1 = (col == copies - 1) ? maxX : (minX + (col + 1) * xstep);
            double cx = (x0 + x1) * 0.5;
            for (int row = 0; row < copies; row++) {
                double y0 = minY + row * ystep;
                double y1 = (row == copies - 1) ? maxY : (minY + (row + 1) * ystep);
                double cy = (y0 + y1) * 0.5;
                Coordinate cellCenter = new Coordinate(cx, cy);
                if (PointInPolygon(cellCenter, polygon)) {
                    Coordinate bottomLeft = new Coordinate(x0, y0);
                    Coordinate bottomRight = new Coordinate(x1, y0);
                    Coordinate topRight = new Coordinate(x1, y1);
                    Coordinate topLeft = new Coordinate(x0, y1);
                    subPolygons.add(new SpatioPolygon(bottomLeft, bottomRight, topRight, topLeft));
                }
            }
        }
        return subPolygons;
    }
}

