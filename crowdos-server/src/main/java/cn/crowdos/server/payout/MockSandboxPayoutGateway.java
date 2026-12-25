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

import cn.crowdos.server.payout.spi.PayoutBatchExecutionContext;
import cn.crowdos.server.payout.spi.PayoutDispatchResult;
import cn.crowdos.server.payout.spi.PayoutGatewayCapabilities;
import cn.crowdos.server.payout.spi.PayoutGatewayProvider;
import cn.crowdos.server.payout.spi.PayoutQueryResult;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Built-in zero-risk sandbox SPI gateway implementing deterministic idempotency ({@code out_biz_no}),
 * full payout state machine simulation ({@code LOCKED -> APPROVED_FOR_PAYOUT -> PROCESSING -> PAID / FAILED}),
 * and synthetic signature verification metadata for local demos and automated CI tests.
 */
public class MockSandboxPayoutGateway implements PayoutGatewayProvider {

    public static final String GATEWAY_ID = "MOCK_SANDBOX";

    private static final PayoutGatewayCapabilities CAPABILITIES = new PayoutGatewayCapabilities(
            PayoutProperties.DEFAULT_SINGLE_LIMIT_CNY,
            PayoutProperties.DEFAULT_DAILY_LIMIT_CNY,
            false,
            true,
            true,
            "Built-in zero-risk sandbox gateway with deterministic out_biz_no idempotency and callback state machine"
    );

    private final ConcurrentHashMap<String, PayoutDispatchResult> ledgerByIdempotencyKey = new ConcurrentHashMap<>();

    @Override
    public String getGatewayId() {
        return GATEWAY_ID;
    }

    @Override
    public String getDisplayName() {
        return "CrowdOS Mock Sandbox Gateway";
    }

    @Override
    public boolean isLiveMoney() {
        return false;
    }

    @Override
    public boolean isConfigured() {
        return true;
    }

    @Override
    public PayoutGatewayCapabilities getCapabilities() {
        return CAPABILITIES;
    }

    @Override
    public PayoutDispatchResult executeBatch(PayoutBatchExecutionContext context) {
        if (context == null || context.getBatchId() == null) {
            return PayoutDispatchResult.failed(GATEWAY_ID, null, "Execution context and batchId are required", null);
        }
        String idemKey = (context.getIdempotencyKey() != null && !context.getIdempotencyKey().trim().isEmpty())
                ? context.getIdempotencyKey().trim()
                : ("IDEM-" + context.getBatchId());

        PayoutDispatchResult existing = ledgerByIdempotencyKey.get(idemKey);
        if (existing != null) {
            return existing;
        }

        boolean simulateFailure = context.getNotes() != null
                && context.getNotes().toUpperCase(Locale.ROOT).contains("SIMULATE_FAIL");
        String digest = sha256Hex(idemKey + "|" + context.getBatchId() + "|"
                + String.format(Locale.ROOT, "%.2f", context.getTotalAmountCny()));
        String txId = "SBX-TX-" + digest.substring(0, 14).toUpperCase(Locale.ROOT);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sandboxMode", Boolean.TRUE);
        meta.put("outBizNo", idemKey);
        meta.put("signatureAlgorithm", "HMAC-SHA256-SANDBOX");
        meta.put("payloadDigest", digest.substring(0, 16));
        meta.put("itemCount", Integer.valueOf(context.getItems().size()));
        meta.put("totalAmountCny", Double.valueOf(context.getTotalAmountCny()));

        PayoutDispatchResult result;
        if (simulateFailure) {
            meta.put("statusTransitions", Arrays.asList("LOCKED", "APPROVED_FOR_PAYOUT", "PROCESSING", "FAILED"));
            result = PayoutDispatchResult.failed(
                    GATEWAY_ID,
                    idemKey,
                    "Simulated sandbox transfer rejection (SIMULATE_FAIL marker)",
                    meta
            );
        } else {
            meta.put("statusTransitions", Arrays.asList("LOCKED", "APPROVED_FOR_PAYOUT", "PROCESSING", "PAID"));
            result = PayoutDispatchResult.paid(
                    GATEWAY_ID,
                    idemKey,
                    txId,
                    "Sandbox transfer settled successfully via MOCK_SANDBOX",
                    meta
            );
            ledgerByIdempotencyKey.putIfAbsent(idemKey, result);
        }
        return result;
    }

    @Override
    public PayoutQueryResult queryStatus(String idempotencyKey, String gatewayTxId) {
        if (idempotencyKey != null) {
            PayoutDispatchResult found = ledgerByIdempotencyKey.get(idempotencyKey.trim());
            if (found != null) {
                return new PayoutQueryResult(
                        GATEWAY_ID,
                        found.getIdempotencyKey(),
                        found.getGatewayTxId(),
                        found.getStatus(),
                        found.getMessage()
                );
            }
        }
        return new PayoutQueryResult(
                GATEWAY_ID,
                idempotencyKey,
                gatewayTxId,
                gatewayTxId != null && !gatewayTxId.trim().isEmpty() ? "PAID" : "UNKNOWN",
                "Sandbox query completed"
        );
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
