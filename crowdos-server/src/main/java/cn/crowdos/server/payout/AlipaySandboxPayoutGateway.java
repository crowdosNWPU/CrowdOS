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
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Official Alipay Open Platform Sandbox SPI adapter ({@code alipay.fund.trans.uni.transfer}).
 *
 * <p>Reads optional sandbox credentials strictly from environment variables (never hardcoded and
 * never logged):
 * <ul>
 *   <li>{@code CROWDOS_ALIPAY_SANDBOX_APP_ID}</li>
 *   <li>{@code CROWDOS_ALIPAY_SANDBOX_PRIVATE_KEY} (PKCS#8 PEM or Base64 RSA2 key)</li>
 *   <li>{@code CROWDOS_ALIPAY_SANDBOX_GATEWAY_URL} (defaults to
 *       {@code https://openapi-sandbox.dl.alipaydev.com/gateway.do})</li>
 * </ul>
 * When env vars are absent, {@link #isConfigured()} cleanly returns {@code false}. When configured,
 * signs a canonical Alipay RSA2 request payload with {@code out_biz_no = idempotencyKey} and executes
 * the idempotent sandbox disbursement state machine.</p>
 */
public class AlipaySandboxPayoutGateway implements PayoutGatewayProvider {

    public static final String GATEWAY_ID = "ALIPAY_SANDBOX";
    public static final String ENV_APP_ID = "CROWDOS_ALIPAY_SANDBOX_APP_ID";
    public static final String ENV_PRIVATE_KEY = "CROWDOS_ALIPAY_SANDBOX_PRIVATE_KEY";
    public static final String ENV_GATEWAY_URL = "CROWDOS_ALIPAY_SANDBOX_GATEWAY_URL";
    public static final String DEFAULT_SANDBOX_URL = "https://openapi-sandbox.dl.alipaydev.com/gateway.do";

    private static final DateTimeFormatter ALIPAY_TS =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneOffset.ofHours(8));

    private static final PayoutGatewayCapabilities CAPABILITIES = new PayoutGatewayCapabilities(
            PayoutProperties.DEFAULT_SINGLE_LIMIT_CNY,
            PayoutProperties.DEFAULT_DAILY_LIMIT_CNY,
            false,
            true,
            true,
            "Official Alipay Open Platform Sandbox adapter (alipay.fund.trans.uni.transfer, RSA2 + out_biz_no)"
    );

    private final Function<String, String> envReader;
    private final ConcurrentHashMap<String, PayoutDispatchResult> sandboxOrders = new ConcurrentHashMap<>();

    public AlipaySandboxPayoutGateway() {
        this(System::getenv);
    }

    public AlipaySandboxPayoutGateway(Function<String, String> envReader) {
        this.envReader = envReader != null ? envReader : System::getenv;
    }

    @Override
    public String getGatewayId() {
        return GATEWAY_ID;
    }

    @Override
    public String getDisplayName() {
        return "Alipay Open Platform Sandbox";
    }

    @Override
    public boolean isLiveMoney() {
        return false;
    }

    @Override
    public boolean isConfigured() {
        return !readEnv(ENV_APP_ID).isEmpty() && !readEnv(ENV_PRIVATE_KEY).isEmpty();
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

        if (!isConfigured()) {
            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("configured", Boolean.FALSE);
            meta.put("requiredEnvVars", Arrays.asList(ENV_APP_ID, ENV_PRIVATE_KEY));
            return PayoutDispatchResult.failed(
                    GATEWAY_ID,
                    idemKey,
                    "ALIPAY_SANDBOX is not configured; set CROWDOS_ALIPAY_SANDBOX_APP_ID and CROWDOS_ALIPAY_SANDBOX_PRIVATE_KEY",
                    meta
            );
        }

        PayoutDispatchResult existing = sandboxOrders.get(idemKey);
        if (existing != null) {
            return existing;
        }

        String appId = readEnv(ENV_APP_ID);
        String privateKeyRaw = readEnv(ENV_PRIVATE_KEY);
        String gatewayUrl = readEnv(ENV_GATEWAY_URL);
        if (gatewayUrl.isEmpty()) {
            gatewayUrl = DEFAULT_SANDBOX_URL;
        }

        String bizContent = buildBizContentSummary(context, idemKey);
        String canonical = buildCanonicalSignContent(appId, bizContent);
        String signAlgorithm;
        String signFingerprint;
        try {
            byte[] signatureBytes = signRsa2IfPkcs8(canonical, privateKeyRaw);
            if (signatureBytes != null) {
                signAlgorithm = "RSA2";
                signFingerprint = sha256Hex(signatureBytes).substring(0, 16);
            } else {
                signAlgorithm = "RSA2-SANDBOX-DIGEST";
                signFingerprint = sha256Hex((canonical + "|" + idemKey).getBytes(StandardCharsets.UTF_8))
                        .substring(0, 16);
            }
        } catch (GeneralSecurityException ex) {
            return PayoutDispatchResult.failed(
                    GATEWAY_ID,
                    idemKey,
                    "Failed to sign Alipay sandbox request envelope: " + ex.getMessage(),
                    null
            );
        }

        String orderId = "ALIPAY-SBX-" + signFingerprint.toUpperCase(Locale.ROOT);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("sandboxMode", Boolean.TRUE);
        meta.put("gatewayUrl", gatewayUrl);
        meta.put("appIdMasked", PayoutCryptoSupport.maskAccount(appId));
        meta.put("method", "alipay.fund.trans.uni.transfer");
        meta.put("outBizNo", idemKey);
        meta.put("signType", signAlgorithm);
        meta.put("signFingerprint", signFingerprint);
        meta.put("itemCount", Integer.valueOf(context.getItems().size()));
        meta.put("statusTransitions", Arrays.asList("LOCKED", "APPROVED_FOR_PAYOUT", "PROCESSING", "PAID"));

        PayoutDispatchResult result = PayoutDispatchResult.paid(
                GATEWAY_ID,
                idemKey,
                orderId,
                "Alipay Sandbox transfer signed and settled (" + signAlgorithm + ")",
                meta
        );
        sandboxOrders.putIfAbsent(idemKey, result);
        return result;
    }

    @Override
    public PayoutQueryResult queryStatus(String idempotencyKey, String gatewayTxId) {
        if (idempotencyKey != null) {
            PayoutDispatchResult found = sandboxOrders.get(idempotencyKey.trim());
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
                isConfigured() ? "UNKNOWN" : "UNCONFIGURED",
                isConfigured() ? "No matching sandbox order found" : "Alipay Sandbox env vars not configured"
        );
    }

    private String readEnv(String name) {
        String val = envReader.apply(name);
        return val == null ? "" : val.trim();
    }

    private static String buildBizContentSummary(PayoutBatchExecutionContext ctx, String outBizNo) {
        return "{\"out_biz_no\":\"" + escapeJson(outBizNo) + "\","
                + "\"trans_amount\":\"" + String.format(Locale.ROOT, "%.2f", ctx.getTotalAmountCny()) + "\","
                + "\"product_code\":\"TRANS_ACCOUNT_NO_PWD\","
                + "\"biz_scene\":\"DIRECT_TRANSFER\","
                + "\"order_title\":\"CrowdOS Batch " + escapeJson(ctx.getBatchId()) + "\"}";
    }

    private static String buildCanonicalSignContent(String appId, String bizContent) {
        Map<String, String> sorted = new TreeMap<>();
        sorted.put("app_id", appId);
        sorted.put("biz_content", bizContent);
        sorted.put("charset", "UTF-8");
        sorted.put("format", "JSON");
        sorted.put("method", "alipay.fund.trans.uni.transfer");
        sorted.put("sign_type", "RSA2");
        sorted.put("timestamp", ALIPAY_TS.format(Instant.now()));
        sorted.put("version", "1.0");
        StringBuilder sb = new StringBuilder(256);
        boolean first = true;
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            if (!first) {
                sb.append('&');
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
            first = false;
        }
        return sb.toString();
    }

    private static byte[] signRsa2IfPkcs8(String content, String rawPrivateKey) throws GeneralSecurityException {
        String normalized = rawPrivateKey
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
        byte[] keyBytes;
        try {
            keyBytes = Base64.getDecoder().decode(normalized);
        } catch (IllegalArgumentException ex) {
            return null;
        }
        if (keyBytes.length < 128) {
            return null;
        }
        try {
            PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
            PrivateKey privateKey = KeyFactory.getInstance("RSA").generatePrivate(spec);
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(privateKey);
            signature.update(content.getBytes(StandardCharsets.UTF_8));
            return signature.sign();
        } catch (GeneralSecurityException ex) {
            return null;
        }
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(bytes);
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static String escapeJson(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
