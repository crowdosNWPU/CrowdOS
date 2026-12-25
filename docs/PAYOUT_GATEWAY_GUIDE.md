# CrowdOS Payout, Electronic Wallet & Pluggable Gateway SPI Guide (`v1.8.3`)

CrowdOS separates **zero-license semi-automated field disbursement** (designed for universities, research labs, and open-source pilots) from **enterprise automated payment gateways** (plugged in via standard Java SPI without ever embedding merchant keys in the repository).

> **Compliance Red Line**
> CrowdOS NEVER operates a pooled escrow wallet ("资金池") or unlicensed secondary clearing ("二清").
> All funds stay strictly inside your institution's finance system or licensed merchant account (Alipay / WeChat Pay / Stripe Connect). CrowdOS only records task accrual, worker payout preferences (AES-256-GCM encrypted at rest), auditable reconciliation batches, and payment receipts.

---

## 1. Track A: Zero-License Campus / Lab Semi-Automated Payout Workflow

Ideal for university field campaigns, course projects, and research grants where real stipends are paid via school HR payroll, corporate Alipay batch uploads, or direct QR-code transfers:

1. **Worker configures Payout Profile (`/worker` → Wallet tab)**
   - Calls `PUT /api/v1/participants/{id}/payout-profile`.
   - Supports `ALIPAY`, `WECHAT_QR`, `BANK_CAMPUS`, and `CUSTOM`.
   - Optional QR code image is uploaded via `/api/v1/media/upload` and linked by `qrMediaId`.
   - `accountNumber` is encrypted at rest using **pure-JDK `AES/GCM/NoPadding` (256-bit)** (`PayoutCryptoSupport`). `GET` responses and audit logs only expose `accountMasked` (e.g., `138****5678`, `al****@nwpu.edu.cn`) and NEVER log plaintext accounts or keys.
2. **Task review & live wallet balance (`GET /api/v1/participants/{id}/wallet`)**
   - Pending submissions appear under `frozenPendingReviewCny`.
   - Approved submissions become `availableBalanceCny`.
   - Workers request settlement via `POST /api/v1/withdrawals` (`PENDING`).
3. **Admin freezes payout batch & exports financial template (`Payout Center`)**
   - `POST /api/v1/payout-batches` freezes unpaid `APPROVED` submissions (or selected `PENDING` withdrawal requests) into a `LOCKED` batch and transitions linked withdrawals `PENDING -> BATCHED`.
   - Export UTF-8 BOM CSV with spreadsheet formula-injection neutralization (`=`, `+`, `-`, `@` prefixed safely):
     - `GET /api/v1/payout-batches/{batchId}/export.csv?template=STANDARD` — standard audit sheet;
     - `GET /api/v1/payout-batches/{batchId}/export.csv?template=CAMPUS_HR` — university finance / HR labor fee table (高校财务劳务发放表);
     - `GET /api/v1/payout-batches/{batchId}/export.csv?template=ALIPAY_BATCH` — Alipay enterprise batch upload sheet (支付宝批量付款模板).
4. **Disbursement & Payment Receipt Binding**
   - Admin scans each worker's QR code directly inside the Payout Center or submits the exported sheet to university finance / Alipay Enterprise.
   - Upload the transfer screenshot via `/api/v1/media/upload` and bind it via `POST /api/v1/payout-batches/{batchId}/receipt`.
   - Mark settled (`POST /api/v1/payout-batches/{batchId}/mark-paid` or `POST .../execute` with `MANUAL_OFFLINE`).
   - Linked withdrawals transition `BATCHED -> PAID`, `PAYOUT_BATCH_PAID` SSE fires in real time, and workers immediately see the updated `paidTotalCny` and receipt image inside `/worker`.

---

## 2. Track B: Pluggable `PayoutGatewayProvider` Java SPI & Built-In Sandboxes

CrowdOS discovers payout gateways automatically via `ServiceLoader<PayoutGatewayProvider>` using:
```text
META-INF/services/cn.crowdos.server.payout.spi.PayoutGatewayProvider
```

### Built-In Zero-Risk Gateways

| Gateway ID | Live Money | Configured By Default | Purpose |
| :--- | :---: | :---: | :--- |
| `MANUAL_OFFLINE` | `false` | `true` | Campus HR CSV, Alipay batch CSV, QR scan + receipt reconciliation |
| `MOCK_SANDBOX` | `false` | `true` | Local/CI end-to-end drill of dual-approval, `out_biz_no` idempotency, and `LOCKED -> APPROVED_FOR_PAYOUT -> PROCESSING -> PAID / FAILED` |
| `ALIPAY_SANDBOX` | `false` | env vars | Official free Alipay Open Platform Sandbox (`alipay.fund.trans.uni.transfer`, RSA2 signing) |

#### Configuring `ALIPAY_SANDBOX` (Optional, Environment Variables Only)
```bash
export CROWDOS_ALIPAY_SANDBOX_APP_ID="<your-alipay-sandbox-app-id>"
export CROWDOS_ALIPAY_SANDBOX_PRIVATE_KEY="<pkcs8-rsa2-private-key-base64>"
# Optional override (defaults to https://openapi-sandbox.dl.alipaydev.com/gateway.do)
export CROWDOS_ALIPAY_SANDBOX_GATEWAY_URL="https://openapi-sandbox.dl.alipaydev.com/gateway.do"
```
When these variables are absent, `GET /api/v1/payout-gateways` cleanly reports `configured: false` without failing startup.

---

## 3. Mandatory 4-Guard Risk Barrier (`PayoutRiskGuard`)

Every payout approval and SPI gateway execution is enforced by 4 hard server-side guards:

1. **RBAC Required for Live Money (`403 RBAC_REQUIRED_FOR_LIVE_PAYOUT`)**
   - Any SPI gateway returning `isLiveMoney() == true` is hard-rejected whenever `crowdos.auth.enabled=false`.
2. **Single-Item & Daily Cumulative Limits (`400 PAYOUT_LIMIT_EXCEEDED`)**
   - Configurable via `crowdos.payout.single-limit-cny` (default `200.0` CNY) and `crowdos.payout.daily-limit-cny` (default `2000.0` CNY).
   - Every worker line item is checked against the effective single limit, and today's UTC cumulative disbursed total + current batch is checked against the daily limit.
3. **Dual-Approval Separation of Duties (`403 DUAL_APPROVAL_REQUIRED` / `409 PAYOUT_APPROVAL_REQUIRED`)**
   - Controlled by `crowdos.payout.require-dual-approval` (default `true`).
   - Automated/sandbox batches must be approved via `POST /api/v1/payout-batches/{batchId}/approve` before `POST .../execute`.
   - `approvedBy` must differ from `createdBy` unless a valid explicit single-admin confirmation token (`singleAdminConfirmToken` / `confirmationCode`) is provided (configurable via `crowdos.payout.single-admin-confirm-token` or active field passcode).
4. **Strict `idempotencyKey` Deduplication**
   - Each execution carries an `idempotencyKey` (mapped to `out_biz_no`, defaulting to `IDEM-<batchId>`).
   - Replaying `POST /api/v1/payout-batches/{batchId}/execute` on an already-`PAID` batch returns the original `gatewayTxId` with `idempotentReplay: true` without invoking the provider a second time.

---

## 4. Encryption Key & Runtime Configuration (`crowdos.payout.*`)

| Property | Env Var | Default | Description |
| :--- | :--- | :--- | :--- |
| `crowdos.payout.encryption-key` | `CROWDOS_PAYOUT_ENCRYPTION_KEY` | Auto-generated key file in `${crowdos.storage-dir}/.payout-master.key` | 256-bit AES-GCM master key (Base64 32-byte key or passphrase hashed with SHA-256). Keep outside Git. |
| `crowdos.payout.single-limit-cny` | `CROWDOS_PAYOUT_SINGLE_LIMIT_CNY` | `200.0` | Maximum CNY allowed for a single worker line item per batch |
| `crowdos.payout.daily-limit-cny` | `CROWDOS_PAYOUT_DAILY_LIMIT_CNY` | `2000.0` | Maximum cumulative CNY disbursed per workspace per UTC day |
| `crowdos.payout.require-dual-approval` | `CROWDOS_PAYOUT_REQUIRE_DUAL_APPROVAL` | `true` | Enforce separation between batch creator and approver |
| `crowdos.payout.single-admin-confirm-token` | `CROWDOS_PAYOUT_SINGLE_ADMIN_CONFIRM_TOKEN` | `""` | Optional explicit token for single-admin confirmation |

---

## 5. Enterprise Custom SPI Integration Guide (Alipay / WeChat Pay v3 / Stripe Connect)

To connect a licensed enterprise merchant account without modifying CrowdOS core code:

1. Create a standalone Maven module depending on `cn.crowdos:crowdos-server` (or `provided` scope).
2. Implement `cn.crowdos.server.payout.spi.PayoutGatewayProvider`:
   ```java
   package com.example.payout;

   import cn.crowdos.server.payout.spi.*;
   import java.util.Map;

   public class EnterpriseAlipayUniTransferGateway implements PayoutGatewayProvider {

       @Override
       public String getGatewayId() {
           return "ALIPAY_ENTERPRISE";
       }

       @Override
       public String getDisplayName() {
           return "Alipay Enterprise Uni-Transfer";
       }

       @Override
       public boolean isLiveMoney() {
           return true; // Triggers PayoutRiskGuard Guard #1 (RBAC mandatory)
       }

       @Override
       public boolean isConfigured() {
           return hasEnv("ENTERPRISE_ALIPAY_APP_ID") && hasEnv("ENTERPRISE_ALIPAY_PRIVATE_KEY");
       }

       @Override
       public PayoutGatewayCapabilities getCapabilities() {
           return new PayoutGatewayCapabilities(
               500.0, 5000.0, true, true, true,
               "Licensed enterprise Alipay alipay.fund.trans.uni.transfer"
           );
       }

       @Override
       public PayoutDispatchResult executeBatch(PayoutBatchExecutionContext ctx) {
           // 1. Always pass ctx.getIdempotencyKey() as out_biz_no (or Idempotency-Key header for Stripe)
           // 2. Read credentials strictly from System.getenv(...)
           // 3. NEVER log item.getAccountNumberPlaintext() or merchant private keys
           // 4. Call Alipay / WeChat Merchant Transfer v3 / Stripe Connect Transfers API
           return PayoutDispatchResult.processing(
               getGatewayId(), ctx.getIdempotencyKey(), "<provider-tx-id>", "Submitted", Map.of()
           );
       }

       @Override
       public PayoutQueryResult queryStatus(String idempotencyKey, String gatewayTxId) {
           return new PayoutQueryResult(getGatewayId(), idempotencyKey, gatewayTxId, "PAID", "Settled");
       }

       private static boolean hasEnv(String k) {
           String v = System.getenv(k);
           return v != null && !v.trim().isEmpty();
       }
   }
   ```
3. Register the fully-qualified class name inside your plugin JAR's UTF-8 (no BOM, LF-only) file:
   ```text
   META-INF/services/cn.crowdos.server.payout.spi.PayoutGatewayProvider
   ```
4. Place your plugin JAR on the server classpath (`-Dloader.path=/path/to/plugins`), enable RBAC (`crowdos.auth.enabled=true`), configure merchant env vars, and select your gateway inside the Ops Payout Center.
