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
package cn.crowdos.server.payout.spi;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Status reconciliation snapshot returned by {@link PayoutGatewayProvider#queryStatus(String, String)}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PayoutQueryResult {

    private String gatewayId;
    private String idempotencyKey;
    private String gatewayTxId;
    private String status;
    private String message;
    private long queriedAt;

    public PayoutQueryResult() {
    }

    public PayoutQueryResult(
            String gatewayId,
            String idempotencyKey,
            String gatewayTxId,
            String status,
            String message) {
        this.gatewayId = gatewayId;
        this.idempotencyKey = idempotencyKey;
        this.gatewayTxId = gatewayTxId;
        this.status = status;
        this.message = message;
        this.queriedAt = System.currentTimeMillis();
    }

    public String getGatewayId() {
        return gatewayId;
    }

    public void setGatewayId(String gatewayId) {
        this.gatewayId = gatewayId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public String getGatewayTxId() {
        return gatewayTxId;
    }

    public void setGatewayTxId(String gatewayTxId) {
        this.gatewayTxId = gatewayTxId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public long getQueriedAt() {
        return queriedAt;
    }

    public void setQueriedAt(long queriedAt) {
        this.queriedAt = queriedAt;
    }
}
