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

public class Coordinate implements Condition{
    final double longitude;
    final double latitude;
    public Coordinate(double longitude, double latitude){
        this.longitude = longitude;
        this.latitude = latitude;
    }

    public Coordinate(){
        this(0,0);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (obj instanceof Coordinate){
            Coordinate coo = (Coordinate) obj;
            return (Double.compare(this.longitude, coo.longitude) == 0)
                    && (Double.compare(this.latitude, coo.latitude) == 0);
        }
        return false;
    }

    public boolean inLine(Coordinate other){
        return this.longitude == other.longitude || this.latitude == other.latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public double getLatitude() {
        return latitude;
    }

    /**
     * Returns the squared Euclidean distance between this coordinate and {@code other}.
     * Kept unchanged for backward compatibility with existing constraints such as {@link POIConstraint}.
     *
     * @param other target coordinate
     * @return squared Euclidean distance
     */
    public double euclideanDistance(Coordinate other){
        double dLon = longitude - other.longitude;
        double dLat = latitude - other.latitude;
        return dLon * dLon + dLat * dLat;
    }

    /**
     * Returns the Euclidean distance between this coordinate and {@code other}.
     *
     * @param other target coordinate
     * @return Euclidean distance
     */
    public double distanceTo(Coordinate other){
        return Math.sqrt(euclideanDistance(other));
    }

    @Override
    public String toString() {
        return String.format("Coo<%.3f, %.3f>", longitude, latitude);
    }
}
