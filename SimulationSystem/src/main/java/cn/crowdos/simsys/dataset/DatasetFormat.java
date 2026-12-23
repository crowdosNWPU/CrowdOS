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
package cn.crowdos.simsys.dataset;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Locale;

/**
 * Supported real-world spatiotemporal crowdsensing dataset formats.
 */
public enum DatasetFormat {

    GEOLIFE(
            "geolife",
            "GeoLife GPS Trajectory",
            "Microsoft Research GeoLife .plt trajectories or aggregated GPS CSV"
    ),
    FOURSQUARE(
            "foursquare",
            "Foursquare / Gowalla Check-in",
            "Urban multi-category POI check-in TSV/CSV traces"
    ),
    TAXI(
            "taxi",
            "Urban Taxi GPS Trace",
            "Vehicle GPS trajectory CSV traces (Rome Taxi / DiDi / T-Drive style)"
    );

    private final String id;
    private final String displayName;
    private final String description;

    DatasetFormat(String id, String displayName, String description) {
        this.id = id;
        this.displayName = displayName;
        this.description = description;
    }

    public String getId() {
        return id;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    /**
     * Resolves a {@link DatasetFormat} from a flexible format identifier or alias.
     *
     * <p>Accepted aliases include {@code geolife}, {@code plt}, {@code foursquare},
     * {@code gowalla}, {@code taxi}, {@code rome-taxi}, and {@code didi}.</p>
     *
     * @param value format name or alias
     * @return resolved {@link DatasetFormat}
     * @throws IllegalArgumentException if {@code value} is null, blank, or unrecognized
     */
    @JsonCreator
    public static DatasetFormat fromString(String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException("Dataset format must not be null or blank");
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT)
                .replace('_', '-')
                .replace(' ', '-');
        if ("geolife".equals(normalized)
                || "geo-life".equals(normalized)
                || "plt".equals(normalized)) {
            return GEOLIFE;
        }
        if ("foursquare".equals(normalized)
                || "gowalla".equals(normalized)
                || "checkin".equals(normalized)
                || "check-in".equals(normalized)
                || "poi".equals(normalized)) {
            return FOURSQUARE;
        }
        if ("taxi".equals(normalized)
                || "rome-taxi".equals(normalized)
                || "rometaxi".equals(normalized)
                || "didi".equals(normalized)
                || "t-drive".equals(normalized)
                || "tdrive".equals(normalized)
                || "vehicle".equals(normalized)) {
            return TAXI;
        }
        throw new IllegalArgumentException("Unsupported dataset format: " + value);
    }
}
