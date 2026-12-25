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
package cn.crowdos.server.payout;

import cn.crowdos.server.model.V183GovernanceModels;
import org.springframework.http.HttpStatus;

/**
 * Structured domain exception carrying an explicit HTTP status and machine-readable error code
 * (e.g. {@code RBAC_REQUIRED_FOR_LIVE_PAYOUT}, {@code PAYOUT_LIMIT_EXCEEDED},
 * {@code DUAL_APPROVAL_REQUIRED}, {@code INSUFFICIENT_WALLET_BALANCE}) for M16 payout APIs.
 *
 * <p>Extends {@link V183GovernanceModels.ApiStatusException} so {@code GlobalExceptionHandler}
 * maps it uniformly to {@code {timestamp, status, error, code, message}}.</p>
 */
public class PayoutException extends V183GovernanceModels.ApiStatusException {

    private final HttpStatus httpStatus;

    public PayoutException(HttpStatus status, String code, String message) {
        super(
                status != null ? status.value() : HttpStatus.BAD_REQUEST.value(),
                (code == null || code.trim().isEmpty()) ? "PAYOUT_ERROR" : code.trim(),
                message
        );
        this.httpStatus = status != null ? status : HttpStatus.BAD_REQUEST;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }
}
