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
package cn.crowdos.kernel.constraint;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Locale;

/**
 * Physical platform type of a heterogeneous participant node in Human-Machine-Thing (HMT) crowdsensing.
 *
 * <p>Orthogonal to participant control source (e.g., real human worker client vs. virtual simulated worker):
 * any node may operate as a {@link #HUMAN} mobile carrier, an unmanned aerial vehicle ({@link #UAV}),
 * or a ground {@link #VEHICLE}.</p>
 */
public enum NodeType {

    HUMAN("Human"),
    UAV("UAV"),
    VEHICLE("Vehicle");

    private final String displayName;

    NodeType(String displayName) {
        this.displayName = displayName;
    }

    /**
     * Returns a human-readable display label for this node type.
     *
     * @return display name
     */
    public String getDisplayName() {
        return displayName;
    }

    /**
     * Parses a {@link NodeType} from a case-insensitive name or common alias.
     *
     * <p>Supported mappings:
     * <ul>
     *   <li>{@code null} or blank &rarr; {@link #HUMAN}</li>
     *   <li>{@code human}, {@code person}, {@code pedestrian} &rarr; {@link #HUMAN}</li>
     *   <li>{@code uav}, {@code drone} &rarr; {@link #UAV}</li>
     *   <li>{@code vehicle}, {@code car}, {@code ugv} &rarr; {@link #VEHICLE}</li>
     * </ul>
     * </p>
     *
     * @param value node type string or alias (may be {@code null} or blank)
     * @return resolved {@link NodeType}
     * @throws IllegalArgumentException if {@code value} is non-blank and does not match any supported type or alias
     */
    @JsonCreator
    public static NodeType fromString(String value) {
        if (value == null || value.trim().isEmpty()) {
            return HUMAN;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if ("human".equals(normalized)
                || "person".equals(normalized)
                || "pedestrian".equals(normalized)) {
            return HUMAN;
        }
        if ("uav".equals(normalized)
                || "drone".equals(normalized)) {
            return UAV;
        }
        if ("vehicle".equals(normalized)
                || "car".equals(normalized)
                || "ugv".equals(normalized)) {
            return VEHICLE;
        }
        throw new IllegalArgumentException("Unknown node type: " + value);
    }
}
