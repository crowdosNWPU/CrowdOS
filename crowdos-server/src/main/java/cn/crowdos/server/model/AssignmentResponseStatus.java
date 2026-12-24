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
package cn.crowdos.server.model;

import java.util.Locale;

/**
 * Worker acceptance state for an assigned task.
 */
public enum AssignmentResponseStatus {

    ASSIGNED,
    ACCEPTED,
    DECLINED;

    /**
     * Parses a raw string into an {@link AssignmentResponseStatus}, returning {@code defaultValue} if null/blank.
     *
     * @param raw          input string
     * @param defaultValue fallback status when input is null or blank
     * @return parsed assignment response status
     */
    public static AssignmentResponseStatus fromString(String raw, AssignmentResponseStatus defaultValue) {
        if (raw == null || raw.trim().isEmpty()) {
            return defaultValue;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        try {
            return AssignmentResponseStatus.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Invalid assignment response status '" + raw
                            + "'. Expected ASSIGNED, ACCEPTED, or DECLINED."
            );
        }
    }
}
