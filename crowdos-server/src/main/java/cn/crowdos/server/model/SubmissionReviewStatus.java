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
 * Review lifecycle state of an individual {@link cn.crowdos.kernel.resource.TaskSubmission}.
 */
public enum SubmissionReviewStatus {

    PENDING_REVIEW,
    PENDING_SECOND_REVIEW,
    APPROVED,
    REJECTED,
    AUTO_ACCEPTED;

    /**
     * Parses a raw string into a {@link SubmissionReviewStatus}, returning {@code defaultValue} if null/blank.
     *
     * @param raw          input string
     * @param defaultValue fallback status when input is null or blank
     * @return parsed submission review status
     */
    public static SubmissionReviewStatus fromString(String raw, SubmissionReviewStatus defaultValue) {
        if (raw == null || raw.trim().isEmpty()) {
            return defaultValue;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        try {
            return SubmissionReviewStatus.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Invalid submission review status '" + raw
                            + "'. Expected PENDING_REVIEW, PENDING_SECOND_REVIEW, APPROVED, REJECTED, or AUTO_ACCEPTED."
            );
        }
    }
}
