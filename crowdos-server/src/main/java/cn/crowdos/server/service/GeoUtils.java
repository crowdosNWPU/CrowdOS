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
 * limitations under the License.
 */
package cn.crowdos.server.service;

/**
 * Geographic WGS84 calculation and coordinate projection helpers for real-world crowdsensing tasks.
 *
 * <p>Stores and computes all authoritative distances in strict WGS84 meters via the Haversine
 * formula while providing a deterministic local planar projection onto {@code [0, 100]} logical
 * coordinates so frozen kernel {@code POIConstraint} and all 13 scheduling algorithms continue
 * operating seamlessly without modification.</p>
 */
public final class GeoUtils {

    public static final double EARTH_RADIUS_METERS = 6_371_000.0;
    public static final double DEFAULT_GEOFENCE_METERS = 150.0;
    public static final double DEFAULT_ANCHOR_LAT = 34.0320;
    public static final double DEFAULT_ANCHOR_LNG = 108.7650;
    public static final double METERS_PER_LAT_DEGREE = 111_320.0;

    // Reference span for projecting real-world offsets onto logical 0..100 coordinates (~2.5 km default span)
    private static final double DEFAULT_GRID_METERS_PER_UNIT = 25.0;

    private GeoUtils() {
    }

    /**
     * Validates whether the given pair represents finite WGS84 geographic coordinates.
     *
     * @param lat latitude in degrees [-90, 90]
     * @param lng longitude in degrees [-180, 180]
     * @return {@code true} when both values are non-null, finite, and within valid bounds
     */
    public static boolean isValidLatLng(Double lat, Double lng) {
        if (lat == null || lng == null) {
            return false;
        }
        double la = lat.doubleValue();
        double lo = lng.doubleValue();
        return Double.isFinite(la) && Double.isFinite(lo)
                && la >= -90.0 && la <= 90.0
                && lo >= -180.0 && lo <= 180.0;
    }

    /**
     * Computes great-circle distance in meters between two WGS84 points using the Haversine formula.
     *
     * @param lat1 latitude of point 1 in degrees
     * @param lng1 longitude of point 1 in degrees
     * @param lat2 latitude of point 2 in degrees
     * @param lng2 longitude of point 2 in degrees
     * @return distance in meters (always >= 0)
     */
    public static double haversineMeters(double lat1, double lng1, double lat2, double lng2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLng = Math.toRadians(lng2 - lng1);
        double radLat1 = Math.toRadians(lat1);
        double radLat2 = Math.toRadians(lat2);
        double sinLat = Math.sin(dLat / 2.0);
        double sinLng = Math.sin(dLng / 2.0);
        double a = sinLat * sinLat + Math.cos(radLat1) * Math.cos(radLat2) * sinLng * sinLng;
        double clamped = Math.max(0.0, Math.min(1.0, a));
        double c = 2.0 * Math.atan2(Math.sqrt(clamped), Math.sqrt(1.0 - clamped));
        return EARTH_RADIUS_METERS * c;
    }

    /**
     * Projects a WGS84 point onto logical {@code [2.0, 98.0]} planar coordinates centered at
     * {@code (anchorLat, anchorLng)} for kernel spatial scheduling compatibility.
     *
     * @param lat       target latitude
     * @param lng       target longitude
     * @param anchorLat reference anchor latitude
     * @param anchorLng reference anchor longitude
     * @return 2-element array {@code [x, y]}
     */
    public static double[] projectToLogicalGrid(double lat, double lng, double anchorLat, double anchorLng) {
        double safeLat = (Double.isFinite(lat) && lat >= -90.0 && lat <= 90.0) ? lat : 0.0;
        double safeLng = (Double.isFinite(lng) && lng >= -180.0 && lng <= 180.0) ? lng : 0.0;
        double safeAnchorLat = (Double.isFinite(anchorLat) && anchorLat >= -90.0 && anchorLat <= 90.0) ? anchorLat : 0.0;
        double safeAnchorLng = (Double.isFinite(anchorLng) && anchorLng >= -180.0 && anchorLng <= 180.0) ? anchorLng : 0.0;
        double cosLat = Math.max(0.15, Math.cos(Math.toRadians(safeAnchorLat)));
        double dxMeters = (safeLng - safeAnchorLng) * METERS_PER_LAT_DEGREE * cosLat;
        double dyMeters = (safeLat - safeAnchorLat) * METERS_PER_LAT_DEGREE;
        double x = clamp(50.0 + dxMeters / DEFAULT_GRID_METERS_PER_UNIT, 2.0, 98.0);
        double y = clamp(50.0 + dyMeters / DEFAULT_GRID_METERS_PER_UNIT, 2.0, 98.0);
        return new double[]{round2(x), round2(y)};
    }

    /**
     * Converts a real-world geofence radius in meters into a logical kernel POI radius
     * compatible with the projected {@code [0, 100]} plane.
     *
     * @param geofenceMeters real geofence radius in meters
     * @return positive logical radius
     */
    public static double metersToLogicalRadius(double geofenceMeters) {
        double effective = (Double.isFinite(geofenceMeters) && geofenceMeters > 0.0)
                ? geofenceMeters
                : DEFAULT_GEOFENCE_METERS;
        return Math.max(6.0, Math.min(100.0, round2(effective / DEFAULT_GRID_METERS_PER_UNIT)));
    }

    /**
     * Normalizes an optional geofence radius in meters, defaulting to {@value #DEFAULT_GEOFENCE_METERS}
     * and clamping to {@code [5.0, 50000.0]}.
     *
     * @param geofenceMeters optional caller-supplied radius in meters
     * @return sanitized positive radius in meters
     */
    public static double normalizeGeofenceMeters(Double geofenceMeters) {
        if (geofenceMeters == null || !Double.isFinite(geofenceMeters.doubleValue())
                || geofenceMeters.doubleValue() <= 0.0) {
            return DEFAULT_GEOFENCE_METERS;
        }
        return Math.max(5.0, Math.min(50_000.0, geofenceMeters.doubleValue()));
    }

    /**
     * Rounds a finite number to 2 decimal places.
     *
     * @param value numeric value
     * @return rounded value
     */
    public static double round2(double value) {
        if (!Double.isFinite(value) || value < -1_000_000_000.0 || value > 1_000_000_000.0) {
            return 0.0;
        }
        return Math.round(value * 100.0) / 100.0;
    }

    /**
     * Rounds a finite coordinate to 6 decimal places (~0.11m precision).
     *
     * @param value coordinate degree value
     * @return rounded degree value
     */
    public static double round6(double value) {
        if (!Double.isFinite(value) || value < -360.0 || value > 360.0) {
            return 0.0;
        }
        return Math.round(value * 1_000_000.0) / 1_000_000.0;
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
