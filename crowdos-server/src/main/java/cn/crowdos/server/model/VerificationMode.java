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
 * Verification workflow mode governing how submissions for a live task are inspected and settled.
 */
public enum VerificationMode {

    /**
     * Submissions enter {@link SubmissionReviewStatus#PENDING_REVIEW} until an operator approves
     * or rejects each submission and explicitly settles the task.
     */
    MANUAL_REVIEW,

    /**
     * Multi-worker numeric/categorical truth discovery (TRO) with decoupled preview vs. settlement.
     */
    TRO_CONSENSUS,

    /**
     * Submissions are accepted automatically by rule checks without manual review.
     */
    AUTO_RULE;

    /**
     * Parses a raw string into a {@link VerificationMode}, returning {@code defaultValue} if null/blank.
     *
     * @param raw          input string
     * @param defaultValue fallback mode when input is null or blank
     * @return parsed verification mode
     * @throws IllegalArgumentException if non-blank input does not match a known mode
     */
    public static VerificationMode fromString(String raw, VerificationMode defaultValue) {
        if (raw == null || raw.trim().isEmpty()) {
            return defaultValue;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        try {
            return VerificationMode.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Invalid verificationMode '" + raw
                            + "'. Expected MANUAL_REVIEW, TRO_CONSENSUS, or AUTO_RULE."
            );
        }
    }
}
