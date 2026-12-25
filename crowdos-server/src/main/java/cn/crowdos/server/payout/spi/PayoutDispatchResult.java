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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Result returned by {@link PayoutGatewayProvider#executeBatch(PayoutBatchExecutionContext)}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class PayoutDispatchResult {

    private boolean success;
    private String status;
    private String gatewayId;
    private String idempotencyKey;
    private String gatewayTxId;
    private String message;
    private String failureReason;
    private long dispatchedAt;
    private Map<String, Object> providerMeta = new LinkedHashMap<>();

    public PayoutDispatchResult() {
    }

    public static PayoutDispatchResult paid(
            String gatewayId,
            String idempotencyKey,
            String gatewayTxId,
            String message,
            Map<String, Object> providerMeta) {
        PayoutDispatchResult r = new PayoutDispatchResult();
        r.setSuccess(true);
        r.setStatus("PAID");
        r.setGatewayId(gatewayId);
        r.setIdempotencyKey(idempotencyKey);
        r.setGatewayTxId(gatewayTxId);
        r.setMessage(message);
        r.setDispatchedAt(System.currentTimeMillis());
        if (providerMeta != null) {
            r.setProviderMeta(providerMeta);
        }
        return r;
    }

    public static PayoutDispatchResult processing(
            String gatewayId,
            String idempotencyKey,
            String gatewayTxId,
            String message,
            Map<String, Object> providerMeta) {
        PayoutDispatchResult r = new PayoutDispatchResult();
        r.setSuccess(true);
        r.setStatus("PROCESSING");
        r.setGatewayId(gatewayId);
        r.setIdempotencyKey(idempotencyKey);
        r.setGatewayTxId(gatewayTxId);
        r.setMessage(message);
        r.setDispatchedAt(System.currentTimeMillis());
        if (providerMeta != null) {
            r.setProviderMeta(providerMeta);
        }
        return r;
    }

    public static PayoutDispatchResult failed(
            String gatewayId,
            String idempotencyKey,
            String failureReason,
            Map<String, Object> providerMeta) {
        PayoutDispatchResult r = new PayoutDispatchResult();
        r.setSuccess(false);
        r.setStatus("FAILED");
        r.setGatewayId(gatewayId);
        r.setIdempotencyKey(idempotencyKey);
        r.setFailureReason(failureReason);
        r.setMessage(failureReason);
        r.setDispatchedAt(System.currentTimeMillis());
        if (providerMeta != null) {
            r.setProviderMeta(providerMeta);
        }
        return r;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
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

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public long getDispatchedAt() {
        return dispatchedAt;
    }

    public void setDispatchedAt(long dispatchedAt) {
        this.dispatchedAt = dispatchedAt;
    }

    public Map<String, Object> getProviderMeta() {
        return providerMeta;
    }

    public void setProviderMeta(Map<String, Object> providerMeta) {
        this.providerMeta = providerMeta == null
                ? new LinkedHashMap<>()
                : new LinkedHashMap<>(providerMeta);
    }
}
