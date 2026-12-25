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
package cn.crowdos.server;

import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.payout.AlipaySandboxPayoutGateway;
import cn.crowdos.server.payout.ManualOfflinePayoutGateway;
import cn.crowdos.server.payout.MockSandboxPayoutGateway;
import cn.crowdos.server.payout.PayoutCryptoSupport;
import cn.crowdos.server.payout.PayoutGatewayRegistry;
import cn.crowdos.server.payout.PayoutProperties;
import cn.crowdos.server.payout.spi.PayoutBatchExecutionContext;
import cn.crowdos.server.payout.spi.PayoutDispatchResult;
import cn.crowdos.server.payout.spi.PayoutGatewayCapabilities;
import cn.crowdos.server.payout.spi.PayoutGatewayProvider;
import cn.crowdos.server.payout.spi.PayoutQueryResult;
import cn.crowdos.server.persistence.PayoutWalletRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Full-stack Milestone 16 verification suite covering:
 * <ol>
 *   <li>Pure-JDK AES-256-GCM encryption/decryption roundtrip, random IVs, and account masking;</li>
 *   <li>SPI discovery ({@code MANUAL_OFFLINE}, {@code MOCK_SANDBOX}, {@code ALIPAY_SANDBOX}) and env-driven config;</li>
 *   <li>End-to-end worker payout profile + QR code, electronic wallet balance lifecycle, withdrawal
 *       request/reject/batch flow, 3 UTF-8 BOM CSV financial templates with formula-injection neutralization,
 *       dual-approval, {@code MOCK_SANDBOX} idempotent execution, receipt binding, audit logs, and H2 reboot recovery;</li>
 *   <li>All 4 mandatory {@code PayoutRiskGuard} protections (live-money without RBAC -> 403, single-item and
 *       daily limits -> 400, dual-approval enforcement -> 403/409, strict idempotency replay) plus worker RBAC isolation.</li>
 * </ol>
 */
class V183PayoutWalletTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final byte[] SAMPLE_PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
    );

    private final HttpClient http = HttpClient.newHttpClient();
    private ConfigurableApplicationContext activeContext;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
    }

    @AfterEach
    void tearDown() {
        closeContext();
        Kernel.shutdown();
    }

    @Test
    void test01AesGcmRoundtripMaskingAndAlipaySandboxSpi(@TempDir Path tempDir) {
        PayoutProperties props = new PayoutProperties();
        PayoutCryptoSupport crypto1 = new PayoutCryptoSupport(props, tempDir);

        String plainPhone = "13812345678";
        String enc1 = crypto1.encrypt(plainPhone);
        String enc2 = crypto1.encrypt(plainPhone);
        assertNotNull(enc1);
        assertTrue(enc1.startsWith("v1:"));
        assertFalse(enc1.contains(plainPhone), "Ciphertext must never contain plaintext account");
        assertNotEquals(enc1, enc2, "Fresh 96-bit GCM IV must yield unique ciphertexts");
        assertEquals(plainPhone, crypto1.decrypt(enc1));

        // Second instance against same storage dir reloads persisted .payout-master.key cleanly
        PayoutCryptoSupport crypto2 = new PayoutCryptoSupport(props, tempDir);
        assertEquals(plainPhone, crypto2.decrypt(enc1));

        // Masking helper assertions
        assertEquals("138****5678", PayoutCryptoSupport.maskAccount("13812345678"));
        assertEquals("al****@nwpu.edu.cn", PayoutCryptoSupport.maskAccount("alice.zhang@nwpu.edu.cn"));
        assertEquals("202****0098", PayoutCryptoSupport.maskAccount("2024010098"));
        assertEquals("12****56", PayoutCryptoSupport.maskAccount("123456"));
        assertEquals("a****", PayoutCryptoSupport.maskAccount("abc"));
        assertEquals("", PayoutCryptoSupport.maskAccount("   "));

        // SPI discovery via ServiceLoader
        PayoutGatewayRegistry registry = new PayoutGatewayRegistry();
        assertTrue(registry.findGateway(ManualOfflinePayoutGateway.GATEWAY_ID).isPresent());
        assertTrue(registry.findGateway(MockSandboxPayoutGateway.GATEWAY_ID).isPresent());
        assertTrue(registry.findGateway(AlipaySandboxPayoutGateway.GATEWAY_ID).isPresent());

        // AlipaySandbox env behavior: absent -> isConfigured() == false; present -> signed deterministic settle
        AlipaySandboxPayoutGateway unconfigured = new AlipaySandboxPayoutGateway(k -> null);
        assertFalse(unconfigured.isConfigured());
        assertFalse(unconfigured.isLiveMoney());
        PayoutDispatchResult uncfgRes = unconfigured.executeBatch(new PayoutBatchExecutionContext(
                "PAY-TEST", "ws-default", "IDEM-1", 50.0, "c", "a", "e", null, Collections.emptyList()
        ));
        assertFalse(uncfgRes.isSuccess());
        assertEquals("FAILED", uncfgRes.getStatus());

        Map<String, String> fakeEnv = new HashMap<>();
        fakeEnv.put(AlipaySandboxPayoutGateway.ENV_APP_ID, "9021000123456789");
        fakeEnv.put(AlipaySandboxPayoutGateway.ENV_PRIVATE_KEY, "SANDBOX_DEMO_KEY_NOT_REAL_SECRET");
        AlipaySandboxPayoutGateway configured = new AlipaySandboxPayoutGateway(fakeEnv::get);
        assertTrue(configured.isConfigured());
        PayoutDispatchResult sbxRes1 = configured.executeBatch(new PayoutBatchExecutionContext(
                "PAY-TEST", "ws-default", "IDEM-ALIPAY-1", 50.0, "c", "a", "e", null, Collections.emptyList()
        ));
        assertTrue(sbxRes1.isSuccess());
        assertEquals("PAID", sbxRes1.getStatus());
        assertTrue(sbxRes1.getGatewayTxId().startsWith("ALIPAY-SBX-"));
        PayoutDispatchResult sbxRes2 = configured.executeBatch(new PayoutBatchExecutionContext(
                "PAY-TEST", "ws-default", "IDEM-ALIPAY-1", 50.0, "c", "a", "e", null, Collections.emptyList()
        ));
        assertEquals(sbxRes1.getGatewayTxId(), sbxRes2.getGatewayTxId());
    }

    @Test
    void test02FullWalletWithdrawalBatchThreeCsvTemplatesMockSandboxReceiptAndH2Recovery(@TempDir Path tempDir)
            throws Exception {
        int port1 = bootServer(tempDir, false, Collections.emptyList());
        String base1 = "http://127.0.0.1:" + port1;

        // 1. Read-only GET /api/v1/payout-gateways exposes all 3 SPI gateways + riskConfig
        HttpResponse<String> gwResp = send("GET", base1 + "/api/v1/payout-gateways", null, null);
        assertEquals(200, gwResp.statusCode());
        JsonNode gwArr = JSON.readTree(gwResp.body());
        assertTrue(gwArr.isArray() && gwArr.size() >= 3);
        assertEquals("MANUAL_OFFLINE", gwArr.get(0).path("gatewayId").asText());
        assertEquals("MOCK_SANDBOX", gwArr.get(1).path("gatewayId").asText());
        assertEquals("ALIPAY_SANDBOX", gwArr.get(2).path("gatewayId").asText());
        assertFalse(gwArr.get(2).path("configured").asBoolean());
        assertEquals(200.0, gwArr.get(1).path("riskConfig").path("singleLimitCny").asDouble(), 1e-6);

        // Verify OpenAPI 1.8.3 exposes all Milestone 16 paths
        JsonNode openApi = JSON.readTree(send("GET", base1 + "/api/v1/openapi.json", null, null).body());
        assertEquals("1.8.3", openApi.path("info").path("version").asText());
        assertTrue(openApi.path("paths").has("/api/v1/participants/{id}/payout-profile"));
        assertTrue(openApi.path("paths").has("/api/v1/participants/{id}/wallet"));
        assertTrue(openApi.path("paths").has("/api/v1/withdrawals"));
        assertTrue(openApi.path("paths").has("/api/v1/withdrawals/{id}/reject"));
        assertTrue(openApi.path("paths").has("/api/v1/payout-gateways"));
        assertTrue(openApi.path("paths").has("/api/v1/payout-batches/{batchId}/approve"));
        assertTrue(openApi.path("paths").has("/api/v1/payout-batches/{batchId}/execute"));
        assertTrue(openApi.path("paths").has("/api/v1/payout-batches/{batchId}/receipt"));

        // 2. Register worker, upload QR image, save encrypted payout profile (including CSV formula test in unit)
        assertEquals(201, send("POST", base1 + "/api/v1/participants", null,
                "{\"id\":\"w-m16\",\"name\":\"Lin Mei\",\"x\":50,\"y\":50}").statusCode());

        String qrMediaId = JSON.readTree(send("POST", base1 + "/api/v1/media/upload", null,
                "{\"participantId\":\"w-m16\",\"fileName\":\"alipay-qr.png\",\"contentType\":\"image/png\","
                        + "\"dataBase64\":\"" + Base64.getEncoder().encodeToString(SAMPLE_PNG_BYTES) + "\"}").body())
                .path("id").asText();

        String rawAccount = "13899998888";
        HttpResponse<String> profPut = send("PUT", base1 + "/api/v1/participants/w-m16/payout-profile", null,
                "{\"payoutMethod\":\"ALIPAY\",\"accountName\":\"Lin Mei\",\"accountNumber\":\"" + rawAccount + "\","
                        + "\"bankOrSchoolUnit\":\"=NWPU-CS-Lab\",\"qrMediaId\":\"" + qrMediaId + "\"}");
        assertEquals(200, profPut.statusCode());
        JsonNode profJson = JSON.readTree(profPut.body());
        assertEquals("ALIPAY", profJson.path("payoutMethod").asText());
        assertEquals("138****8888", profJson.path("accountMasked").asText());
        assertTrue(profJson.path("hasAccountNumber").asBoolean());
        assertTrue(profJson.path("configured").asBoolean());
        assertEquals("/api/v1/media/" + qrMediaId, profJson.path("qrMediaUrl").asText());
        assertFalse(profPut.body().contains(rawAccount), "PUT response must never leak plaintext account");

        // Verify GET returns masked view & database row holds AES-GCM ciphertext
        HttpResponse<String> profGet = send("GET", base1 + "/api/v1/participants/w-m16/payout-profile", null, null);
        assertEquals(200, profGet.statusCode());
        assertFalse(profGet.body().contains(rawAccount), "GET profile must never leak plaintext account");
        PayoutWalletRepository repo = activeContext.getBean(PayoutWalletRepository.class);
        String storedCipher = repo.findPayoutProfile("w-m16").orElseThrow().getAccountNumberEnc();
        assertTrue(storedCipher.startsWith("v1:"));
        assertFalse(storedCipher.contains(rawAccount));

        // 3. Create task (rewardPool=120.0, minSubmissions=1, MANUAL_REVIEW), submit -> frozenPendingReview=120, available=0
        String taskId = JSON.readTree(send("POST", base1 + "/api/v1/tasks", null,
                "{\"title\":\"Campus Tree Survey\",\"x\":50,\"y\":50,\"rewardPool\":120.0,\"minSubmissions\":1,"
                        + "\"verificationMode\":\"MANUAL_REVIEW\"}").body()).path("id").asText();
        String subId = JSON.readTree(send("POST", base1 + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-m16\",\"numericValue\":42.0}").body())
                .path("submission").path("submissionId").asText();

        JsonNode walletPending = JSON.readTree(send("GET", base1 + "/api/v1/participants/w-m16/wallet", null, null).body());
        assertEquals(120.0, walletPending.path("frozenPendingReviewCny").asDouble(), 1e-6);
        assertEquals(0.0, walletPending.path("availableBalanceCny").asDouble(), 1e-6);
        assertEquals(0.0, walletPending.path("paidTotalCny").asDouble(), 1e-6);

        // 4. Approve submission -> frozen=0, available=120
        assertEquals(200, send("POST", base1 + "/api/v1/tasks/" + taskId + "/submissions/" + subId + "/review", null,
                "{\"decision\":\"APPROVE\",\"reviewer\":\"qa-lead\"}").statusCode());
        JsonNode walletAvailable = JSON.readTree(send("GET", base1 + "/api/v1/participants/w-m16/wallet", null, null).body());
        assertEquals(0.0, walletAvailable.path("frozenPendingReviewCny").asDouble(), 1e-6);
        assertEquals(120.0, walletAvailable.path("availableBalanceCny").asDouble(), 1e-6);

        // 5. Withdrawal lifecycle: over-withdraw -> 400, create -> PENDING, reject -> balance restored, recreate -> PENDING
        HttpResponse<String> overWdr = send("POST", base1 + "/api/v1/withdrawals", null,
                "{\"participantId\":\"w-m16\",\"amountCny\":150.0}");
        assertEquals(400, overWdr.statusCode());
        assertEquals("INSUFFICIENT_WALLET_BALANCE", JSON.readTree(overWdr.body()).path("code").asText());

        HttpResponse<String> wdr1Resp = send("POST", base1 + "/api/v1/withdrawals", null,
                "{\"participantId\":\"w-m16\",\"amountCny\":80.0,\"note\":\"First test request\"}");
        assertEquals(201, wdr1Resp.statusCode());
        String wdr1Id = JSON.readTree(wdr1Resp.body()).path("requestId").asText();
        assertEquals("PENDING", JSON.readTree(wdr1Resp.body()).path("status").asText());
        assertEquals(40.0, JSON.readTree(send("GET", base1 + "/api/v1/participants/w-m16/wallet", null, null).body())
                .path("availableBalanceCny").asDouble(), 1e-6);

        // Reject wdr1 -> restores full 120.0 available balance
        HttpResponse<String> rejectResp = send("POST", base1 + "/api/v1/withdrawals/" + wdr1Id + "/reject", null,
                "{\"reason\":\"Please request full amount\",\"rejectedBy\":\"ops-admin\"}");
        assertEquals(200, rejectResp.statusCode());
        assertEquals("REJECTED", JSON.readTree(rejectResp.body()).path("status").asText());
        assertEquals(120.0, JSON.readTree(send("GET", base1 + "/api/v1/participants/w-m16/wallet", null, null).body())
                .path("availableBalanceCny").asDouble(), 1e-6);

        // Create full withdrawal (amountCny omitted -> defaults to full availableBalanceCny = 120.0)
        HttpResponse<String> wdr2Resp = send("POST", base1 + "/api/v1/withdrawals", null,
                "{\"participantId\":\"w-m16\",\"note\":\"March stipend\"}");
        assertEquals(201, wdr2Resp.statusCode());
        String wdr2Id = JSON.readTree(wdr2Resp.body()).path("requestId").asText();
        assertEquals(120.0, JSON.readTree(wdr2Resp.body()).path("amountCny").asDouble(), 1e-6);

        // 6. Freeze payout batch -> LOCKED, links wdr2 (PENDING -> BATCHED), hydrates masked profile & QR
        HttpResponse<String> batchResp = send("POST", base1 + "/api/v1/payout-batches", null,
                "{\"title\":\"March Campus Payout\",\"notes\":\"+FormulaNote\",\"createdBy\":\"creator-alice\"}");
        assertEquals(201, batchResp.statusCode());
        JsonNode batchJson = JSON.readTree(batchResp.body());
        String batchId = batchJson.path("batchId").asText();
        assertEquals("LOCKED", batchJson.path("status").asText());
        assertEquals("138****8888", batchJson.path("items").get(0).path("accountMasked").asText());
        assertEquals("/api/v1/media/" + qrMediaId, batchJson.path("items").get(0).path("qrMediaUrl").asText());
        assertEquals(wdr2Id, batchJson.path("withdrawalRequestIds").get(0).asText());

        // Verify wdr2 transitioned PENDING -> BATCHED
        JsonNode wdrList = JSON.readTree(send("GET", base1 + "/api/v1/withdrawals?status=BATCHED", null, null).body());
        assertEquals(1, wdrList.size());
        assertEquals(wdr2Id, wdrList.get(0).path("requestId").asText());
        assertEquals(batchId, wdrList.get(0).path("payoutBatchId").asText());

        // 7. Export all 3 CSV templates (UTF-8 BOM + CSV formula injection neutralization + authorized account)
        HttpResponse<byte[]> stdCsvResp = sendBytes("GET", base1 + "/api/v1/payout-batches/" + batchId + "/export.csv?template=STANDARD");
        assertEquals(200, stdCsvResp.statusCode());
        String stdCsv = new String(stdCsvResp.body(), StandardCharsets.UTF_8);
        assertTrue(stdCsv.startsWith("\uFEFF"));
        assertTrue(stdCsv.contains("batch_id,status,participant_id,display_name"));
        assertTrue(stdCsv.contains("138****8888"));
        assertFalse(stdCsv.contains(rawAccount), "STANDARD export should only carry masked account");

        HttpResponse<byte[]> campusCsvResp = sendBytes("GET", base1 + "/api/v1/payout-batches/" + batchId + "/export.csv?template=CAMPUS_HR");
        assertEquals(200, campusCsvResp.statusCode());
        String campusCsv = new String(campusCsvResp.body(), StandardCharsets.UTF_8);
        assertTrue(campusCsv.startsWith("\uFEFF"));
        assertTrue(campusCsv.contains("学号/工号或收款账号"));
        assertTrue(campusCsv.contains(rawAccount), "CAMPUS_HR authorized export includes worker payout account");
        assertTrue(campusCsv.contains("'=NWPU-CS-Lab"), "CSV formula injection '=' must be neutralized");
        assertTrue(campusCsv.contains("'+FormulaNote"), "CSV formula injection '+' must be neutralized");

        HttpResponse<byte[]> alipayCsvResp = sendBytes("GET", base1 + "/api/v1/payout-batches/" + batchId + "/export.csv?template=ALIPAY_BATCH");
        assertEquals(200, alipayCsvResp.statusCode());
        String alipayCsv = new String(alipayCsvResp.body(), StandardCharsets.UTF_8);
        assertTrue(alipayCsv.startsWith("\uFEFF"));
        assertTrue(alipayCsv.contains("商户流水号(out_biz_no),收款方支付宝账号,收款方真实姓名,付款金额(元)"));
        assertTrue(alipayCsv.contains(rawAccount));
        assertTrue(alipayCsv.contains("120.00"));

        assertEquals(400, sendBytes("GET", base1 + "/api/v1/payout-batches/" + batchId + "/export.csv?template=INVALID").statusCode());

        // 8. Guard 3: Execute BEFORE approve -> 409; Approve by creator without confirm token -> 403; Second approver -> 200
        HttpResponse<String> execBeforeApprove = send("POST", base1 + "/api/v1/payout-batches/" + batchId + "/execute", null,
                "{\"gatewayId\":\"MOCK_SANDBOX\",\"idempotencyKey\":\"IDEM-E2E-001\"}");
        assertEquals(409, execBeforeApprove.statusCode());
        assertEquals("PAYOUT_APPROVAL_REQUIRED", JSON.readTree(execBeforeApprove.body()).path("code").asText());

        HttpResponse<String> sameCreatorApprove = send("POST", base1 + "/api/v1/payout-batches/" + batchId + "/approve", null,
                "{\"approvedBy\":\"creator-alice\"}");
        assertEquals(403, sameCreatorApprove.statusCode());
        assertEquals("DUAL_APPROVAL_REQUIRED", JSON.readTree(sameCreatorApprove.body()).path("code").asText());

        HttpResponse<String> approveResp = send("POST", base1 + "/api/v1/payout-batches/" + batchId + "/approve", null,
                "{\"approvedBy\":\"finance-bob\",\"note\":\"Verified against HR table\"}");
        assertEquals(200, approveResp.statusCode());
        assertEquals("APPROVED_FOR_PAYOUT", JSON.readTree(approveResp.body()).path("status").asText());
        assertEquals("finance-bob", JSON.readTree(approveResp.body()).path("approvedBy").asText());

        // 9. Execute via MOCK_SANDBOX + Guard 4 idempotent replay
        HttpResponse<String> execResp1 = send("POST", base1 + "/api/v1/payout-batches/" + batchId + "/execute", null,
                "{\"gatewayId\":\"MOCK_SANDBOX\",\"idempotencyKey\":\"IDEM-E2E-001\",\"executedBy\":\"finance-bob\"}");
        assertEquals(200, execResp1.statusCode());
        JsonNode exec1 = JSON.readTree(execResp1.body());
        assertEquals("PAID", exec1.path("status").asText());
        assertEquals("MOCK_SANDBOX", exec1.path("gatewayId").asText());
        assertEquals("IDEM-E2E-001", exec1.path("idempotencyKey").asText());
        assertFalse(exec1.path("idempotentReplay").asBoolean());
        String txId = exec1.path("gatewayTxId").asText();
        assertTrue(txId.startsWith("SBX-TX-"));

        HttpResponse<String> execResp2 = send("POST", base1 + "/api/v1/payout-batches/" + batchId + "/execute", null,
                "{\"gatewayId\":\"MOCK_SANDBOX\",\"idempotencyKey\":\"IDEM-E2E-001\",\"executedBy\":\"finance-bob\"}");
        assertEquals(200, execResp2.statusCode());
        JsonNode exec2 = JSON.readTree(execResp2.body());
        assertTrue(exec2.path("idempotentReplay").asBoolean(), "Second execute must be an idempotent replay");
        assertEquals(txId, exec2.path("gatewayTxId").asText());

        // 10. Upload receipt screenshot and attach to batch
        String receiptMediaId = JSON.readTree(send("POST", base1 + "/api/v1/media/upload", null,
                "{\"participantId\":\"w-m16\",\"fileName\":\"bank-receipt.png\",\"contentType\":\"image/png\","
                        + "\"dataBase64\":\"" + Base64.getEncoder().encodeToString(SAMPLE_PNG_BYTES) + "\"}").body())
                .path("id").asText();
        HttpResponse<String> receiptResp = send("POST", base1 + "/api/v1/payout-batches/" + batchId + "/receipt", null,
                "{\"receiptMediaId\":\"" + receiptMediaId + "\",\"note\":\"Transfer slip uploaded\"}");
        assertEquals(200, receiptResp.statusCode());
        assertEquals(receiptMediaId, JSON.readTree(receiptResp.body()).path("receiptMediaId").asText());
        assertEquals("/api/v1/media/" + receiptMediaId, JSON.readTree(receiptResp.body()).path("receiptMediaUrl").asText());

        // 11. Verify worker wallet reflects PAID + receiptMediaUrl & zero plaintext in audit logs
        JsonNode walletPaid = JSON.readTree(send("GET", base1 + "/api/v1/participants/w-m16/wallet", null, null).body());
        assertEquals(0.0, walletPaid.path("frozenPendingReviewCny").asDouble(), 1e-6);
        assertEquals(0.0, walletPaid.path("availableBalanceCny").asDouble(), 1e-6);
        assertEquals(120.0, walletPaid.path("paidTotalCny").asDouble(), 1e-6);
        assertEquals("PAID", walletPaid.path("withdrawals").get(0).path("status").asText());
        assertEquals("/api/v1/media/" + receiptMediaId, walletPaid.path("withdrawals").get(0).path("receiptMediaUrl").asText());
        assertEquals("/api/v1/media/" + receiptMediaId, walletPaid.path("ledger").get(0).path("receiptMediaUrl").asText());

        HttpResponse<String> auditResp = send("GET", base1 + "/api/v1/audit-logs?limit=50", null, null);
        assertEquals(200, auditResp.statusCode());
        assertTrue(auditResp.body().contains("PAYOUT_BATCH_PAID"));
        assertTrue(auditResp.body().contains("PAYOUT_RECEIPT_ATTACHED"));
        assertFalse(auditResp.body().contains(rawAccount), "Audit logs must never record plaintext payout accounts");

        // 12. Full H2 Schema v9 shutdown & reboot recovery
        closeContext();
        Kernel.shutdown();

        int port2 = bootServer(tempDir, false, Collections.emptyList());
        String base2 = "http://127.0.0.1:" + port2;

        JsonNode batchAfterReboot = JSON.readTree(send("GET", base2 + "/api/v1/payout-batches/" + batchId, null, null).body());
        assertEquals("PAID", batchAfterReboot.path("status").asText());
        assertEquals("MOCK_SANDBOX", batchAfterReboot.path("gatewayId").asText());
        assertEquals("finance-bob", batchAfterReboot.path("approvedBy").asText());
        assertEquals(txId, batchAfterReboot.path("gatewayTxId").asText());
        assertEquals(receiptMediaId, batchAfterReboot.path("receiptMediaId").asText());

        JsonNode walletAfterReboot = JSON.readTree(send("GET", base2 + "/api/v1/participants/w-m16/wallet", null, null).body());
        assertEquals(120.0, walletAfterReboot.path("paidTotalCny").asDouble(), 1e-6);
        assertEquals("138****8888", walletAfterReboot.path("payoutProfile").path("accountMasked").asText());
        assertEquals("PAID", walletAfterReboot.path("withdrawals").get(0).path("status").asText());
        assertEquals("/api/v1/media/" + receiptMediaId, walletAfterReboot.path("withdrawals").get(0).path("receiptMediaUrl").asText());
    }

    @Test
    void test03RiskGuardsLiveMoneyWithoutRbacSingleAndDailyLimitsAndRbacIsolation(@TempDir Path tempDir)
            throws Exception {
        // Part A: authEnabled=false, singleLimit=200, dailyLimit=250 -> test Guard 1 (403) and Guard 2 (400)
        int port1 = bootServer(tempDir.resolve("run-no-auth"), false, List.of(
                "--crowdos.payout.single-limit-cny=200",
                "--crowdos.payout.daily-limit-cny=250"
        ));
        String base1 = "http://127.0.0.1:" + port1;

        PayoutGatewayRegistry registry = activeContext.getBean(PayoutGatewayRegistry.class);
        registry.registerProvider(new TestLiveMoneyGateway());

        assertEquals(201, send("POST", base1 + "/api/v1/participants", null,
                "{\"id\":\"w-risk\",\"name\":\"RiskWorker\",\"x\":50,\"y\":50}").statusCode());

        // Batch 1: 150 CNY (within 200 single limit) -> Live gateway MUST be rejected with 403 RBAC_REQUIRED_FOR_LIVE_PAYOUT
        String b1 = createAndApproveBatch(base1, "w-risk", 150.0, "creator-1", "approver-2");
        HttpResponse<String> liveRejected = send("POST", base1 + "/api/v1/payout-batches/" + b1 + "/execute", null,
                "{\"gatewayId\":\"TEST_LIVE_GATEWAY\",\"executedBy\":\"approver-2\"}");
        assertEquals(403, liveRejected.statusCode());
        assertEquals("RBAC_REQUIRED_FOR_LIVE_PAYOUT", JSON.readTree(liveRejected.body()).path("code").asText());

        // Execute Batch 1 on MOCK_SANDBOX -> succeeds (today disbursed = 150 / 250)
        HttpResponse<String> b1Ok = send("POST", base1 + "/api/v1/payout-batches/" + b1 + "/execute", null,
                "{\"gatewayId\":\"MOCK_SANDBOX\",\"executedBy\":\"approver-2\"}");
        assertEquals(200, b1Ok.statusCode());
        assertEquals("PAID", JSON.readTree(b1Ok.body()).path("status").asText());

        // Batch 2: 260 CNY -> exceeds single limit (200) -> HTTP 400 PAYOUT_LIMIT_EXCEEDED
        String b2 = createAndApproveBatch(base1, "w-risk", 260.0, "creator-1", "approver-2");
        HttpResponse<String> singleOverflow = send("POST", base1 + "/api/v1/payout-batches/" + b2 + "/execute", null,
                "{\"gatewayId\":\"MOCK_SANDBOX\",\"executedBy\":\"approver-2\"}");
        assertEquals(400, singleOverflow.statusCode());
        assertEquals("PAYOUT_LIMIT_EXCEEDED", JSON.readTree(singleOverflow.body()).path("code").asText());

        // Batch 3: 150 CNY -> within single limit (200), but 150 + 150 = 300 > daily limit (250) -> HTTP 400 PAYOUT_LIMIT_EXCEEDED
        String b3 = createAndApproveBatch(base1, "w-risk", 150.0, "creator-1", "approver-2");
        HttpResponse<String> dailyOverflow = send("POST", base1 + "/api/v1/payout-batches/" + b3 + "/execute", null,
                "{\"gatewayId\":\"MOCK_SANDBOX\",\"executedBy\":\"approver-2\"}");
        assertEquals(400, dailyOverflow.statusCode());
        assertEquals("PAYOUT_LIMIT_EXCEEDED", JSON.readTree(dailyOverflow.body()).path("code").asText());

        // Part B: authEnabled=true -> Worker RBAC self-access isolation & Live gateway permitted for ADMIN
        closeContext();
        Kernel.shutdown();

        int port2 = bootServer(tempDir.resolve("run-with-auth"), true, Collections.emptyList());
        String base2 = "http://127.0.0.1:" + port2;
        activeContext.getBean(PayoutGatewayRegistry.class).registerProvider(new TestLiveMoneyGateway());

        String adminToken = JSON.readTree(send("POST", base2 + "/api/v1/auth/bootstrap", null,
                "{\"username\":\"admin\",\"password\":\"AdminPass123\",\"displayName\":\"Admin\"}").body())
                .path("token").asText();
        Map<String, String> adminHeaders = bearer(adminToken);

        JsonNode w1Reg = JSON.readTree(send("POST", base2 + "/api/v1/auth/register-worker", null,
                "{\"username\":\"worker1\",\"password\":\"WorkerPass1\",\"displayName\":\"Worker 1\"}").body());
        String w1Pid = w1Reg.path("user").path("boundParticipantId").asText();
        Map<String, String> w1Headers = bearer(w1Reg.path("token").asText());

        JsonNode w2Reg = JSON.readTree(send("POST", base2 + "/api/v1/auth/register-worker", null,
                "{\"username\":\"worker2\",\"password\":\"WorkerPass2\",\"displayName\":\"Worker 2\"}").body());
        String w2Pid = w2Reg.path("user").path("boundParticipantId").asText();
        Map<String, String> w2Headers = bearer(w2Reg.path("token").asText());

        // Worker 1 can update own payout profile & read own wallet, but CANNOT read/edit Worker 2's profile/wallet
        assertEquals(200, send("PUT", base2 + "/api/v1/participants/" + w1Pid + "/payout-profile", w1Headers,
                "{\"payoutMethod\":\"ALIPAY\",\"accountName\":\"Worker 1\",\"accountNumber\":\"13900001111\"}").statusCode());
        assertEquals(200, send("GET", base2 + "/api/v1/participants/" + w1Pid + "/wallet", w1Headers, null).statusCode());
        assertEquals(403, send("GET", base2 + "/api/v1/participants/" + w2Pid + "/payout-profile", w1Headers, null).statusCode());
        assertEquals(403, send("GET", base2 + "/api/v1/participants/" + w2Pid + "/wallet", w1Headers, null).statusCode());
        assertEquals(403, send("PUT", base2 + "/api/v1/participants/" + w1Pid + "/payout-profile", w2Headers,
                "{\"payoutMethod\":\"ALIPAY\",\"accountNumber\":\"13900009999\"}").statusCode());

        // ADMIN approves with single-admin confirmation token and executes live-money gateway when authEnabled=true
        String taskId = JSON.readTree(send("POST", base2 + "/api/v1/tasks", adminHeaders,
                "{\"title\":\"RBAC Live Task\",\"x\":50,\"y\":50,\"rewardPool\":80.0,\"verificationMode\":\"MANUAL_REVIEW\"}").body())
                .path("id").asText();
        String subId = JSON.readTree(send("POST", base2 + "/api/v1/tasks/" + taskId + "/submissions", w1Headers,
                "{\"participantId\":\"" + w1Pid + "\",\"numericValue\":15.0}").body())
                .path("submission").path("submissionId").asText();
        assertEquals(200, send("POST", base2 + "/api/v1/tasks/" + taskId + "/submissions/" + subId + "/review", adminHeaders,
                "{\"decision\":\"APPROVE\"}").statusCode());

        String liveBatchId = JSON.readTree(send("POST", base2 + "/api/v1/payout-batches", adminHeaders,
                "{\"title\":\"Live Money Batch\"}").body()).path("batchId").asText();
        // Worker cannot approve or execute payout batch
        assertEquals(403, send("POST", base2 + "/api/v1/payout-batches/" + liveBatchId + "/approve", w1Headers, "{}").statusCode());
        // Admin single-admin confirmation token using configured field passcode
        assertEquals(200, send("POST", base2 + "/api/v1/payout-batches/" + liveBatchId + "/approve", adminHeaders,
                "{\"singleAdminConfirmToken\":\"TEST-PASS-V183\"}").statusCode());
        HttpResponse<String> liveOk = send("POST", base2 + "/api/v1/payout-batches/" + liveBatchId + "/execute", adminHeaders,
                "{\"gatewayId\":\"TEST_LIVE_GATEWAY\"}");
        assertEquals(200, liveOk.statusCode());
        assertEquals("PAID", JSON.readTree(liveOk.body()).path("status").asText());
        assertEquals("LIVE-TX-001", JSON.readTree(liveOk.body()).path("gatewayTxId").asText());
    }

    private String createAndApproveBatch(
            String base,
            String participantId,
            double rewardPool,
            String creator,
            String approver) throws Exception {
        String taskId = JSON.readTree(send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"Risk Task " + rewardPool + "\",\"x\":50,\"y\":50,\"rewardPool\":" + rewardPool
                        + ",\"verificationMode\":\"MANUAL_REVIEW\"}").body()).path("id").asText();
        String subId = JSON.readTree(send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"" + participantId + "\",\"numericValue\":1.0}").body())
                .path("submission").path("submissionId").asText();
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskId + "/submissions/" + subId + "/review", null,
                "{\"decision\":\"APPROVE\"}").statusCode());
        String batchId = JSON.readTree(send("POST", base + "/api/v1/payout-batches", null,
                "{\"title\":\"Batch " + rewardPool + "\",\"createdBy\":\"" + creator + "\"}").body())
                .path("batchId").asText();
        assertEquals(200, send("POST", base + "/api/v1/payout-batches/" + batchId + "/approve", null,
                "{\"approvedBy\":\"" + approver + "\"}").statusCode());
        return batchId;
    }

    private int bootServer(Path storageDir, boolean authEnabled, List<String> extraArgs) {
        SpringApplication app = new SpringApplication(CrowdOSServerApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        List<String> args = new ArrayList<>();
        args.add("--server.port=0");
        args.add("--server.address=127.0.0.1");
        args.add("--spring.jmx.enabled=false");
        args.add("--crowdos.storage-type=H2");
        args.add("--crowdos.storage-dir=" + storageDir.toAbsolutePath());
        args.add("--crowdos.server.memo-file=" + storageDir.resolve("memo.json").toAbsolutePath());
        args.add("--crowdos.auth.enabled=" + authEnabled);
        args.add("--crowdos.auth.passcode=TEST-PASS-V183");
        args.add("--crowdos.auth.jwt-secret=crowdos-v183-payout-test-jwt-secret-2026");
        if (extraArgs != null) {
            args.addAll(extraArgs);
        }
        this.activeContext = app.run(args.toArray(new String[0]));
        return ((ServletWebServerApplicationContext) activeContext).getWebServer().getPort();
    }

    private void closeContext() {
        if (activeContext != null) {
            try {
                activeContext.close();
            } finally {
                activeContext = null;
            }
        }
    }

    private Map<String, String> bearer(String token) {
        return Collections.singletonMap("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> send(
            String method, String url, Map<String, String> headers, String jsonBody) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder().uri(URI.create(url));
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                b.header(e.getKey(), e.getValue());
            }
        }
        if (jsonBody != null) {
            b.header("Content-Type", "application/json; charset=UTF-8");
            b.method(method, HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<byte[]> sendBytes(String method, String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofByteArray());
    }

    /**
     * Test-only live-money SPI provider verifying PayoutRiskGuard Guard #1 (403 when auth disabled).
     */
    private static final class TestLiveMoneyGateway implements PayoutGatewayProvider {

        @Override
        public String getGatewayId() {
            return "TEST_LIVE_GATEWAY";
        }

        @Override
        public String getDisplayName() {
            return "Test Live Money Gateway";
        }

        @Override
        public boolean isLiveMoney() {
            return true;
        }

        @Override
        public boolean isConfigured() {
            return true;
        }

        @Override
        public PayoutGatewayCapabilities getCapabilities() {
            return new PayoutGatewayCapabilities(200.0, 2000.0, true, true, true, "Test live money provider");
        }

        @Override
        public PayoutDispatchResult executeBatch(PayoutBatchExecutionContext context) {
            return PayoutDispatchResult.paid(
                    getGatewayId(),
                    context.getIdempotencyKey(),
                    "LIVE-TX-001",
                    "Test live disbursement succeeded",
                    Collections.singletonMap("liveMoney", Boolean.TRUE)
            );
        }

        @Override
        public PayoutQueryResult queryStatus(String idempotencyKey, String gatewayTxId) {
            return new PayoutQueryResult(getGatewayId(), idempotencyKey, gatewayTxId, "PAID", "Settled");
        }
    }
}
