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
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Zero-license built-in SPI provider supporting campus HR payroll sheets, QR-code scan transfers,
 * and manual financial reconciliation without holding funds or touching payment APIs.
 */
public class ManualOfflinePayoutGateway implements PayoutGatewayProvider {

    public static final String GATEWAY_ID = "MANUAL_OFFLINE";

    private static final PayoutGatewayCapabilities CAPABILITIES = new PayoutGatewayCapabilities(
            50000.0,
            200000.0,
            false,
            false,
            false,
            "Zero-license offline settlement via Campus HR CSV, Alipay Batch CSV, or QR scan + receipt upload"
    );

    @Override
    public String getGatewayId() {
        return GATEWAY_ID;
    }

    @Override
    public String getDisplayName() {
        return "Manual Offline / Campus HR Reconciliation";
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
        String idemKey = context.getIdempotencyKey() != null && !context.getIdempotencyKey().trim().isEmpty()
                ? context.getIdempotencyKey().trim()
                : ("IDEM-" + context.getBatchId());
        String txId = "OFFLINE-" + shortHash(context.getBatchId() + "|" + idemKey);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("mode", "MANUAL_OFFLINE");
        meta.put("outBizNo", idemKey);
        meta.put("itemCount", Integer.valueOf(context.getItems().size()));
        meta.put("totalAmountCny", Double.valueOf(context.getTotalAmountCny()));
        return PayoutDispatchResult.paid(
                GATEWAY_ID,
                idemKey,
                txId,
                "Recorded offline manual disbursement for batch " + context.getBatchId(),
                meta
        );
    }

    @Override
    public PayoutQueryResult queryStatus(String idempotencyKey, String gatewayTxId) {
        return new PayoutQueryResult(
                GATEWAY_ID,
                idempotencyKey,
                gatewayTxId,
                "PAID",
                "Offline settlement reconciled manually"
        );
    }

    private static String shortHash(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(12);
            for (int i = 0; i < 6 && i < bytes.length; i++) {
                sb.append(String.format(Locale.ROOT, "%02X", bytes[i]));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            return Integer.toHexString(input.hashCode()).toUpperCase(Locale.ROOT);
        }
    }
}
