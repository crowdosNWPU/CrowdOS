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

import cn.crowdos.server.config.CrowdOSAuthProperties;
import cn.crowdos.server.model.V183PayoutModels;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.payout.spi.PayoutGatewayCapabilities;
import cn.crowdos.server.payout.spi.PayoutGatewayProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;

/**
 * Mandatory 4-guard financial risk barrier protecting all payout approvals and SPI gateway executions:
 * <ol>
 *   <li>Live-money gateways require {@code crowdos.auth.enabled=true} else HTTP 403
 *       {@code RBAC_REQUIRED_FOR_LIVE_PAYOUT};</li>
 *   <li>Per-item single limit and daily cumulative workspace limit enforced via {@link PayoutProperties}
 *       (defaults {@code <= 200 CNY} single / {@code <= 2000 CNY} daily) else HTTP 400
 *       {@code PAYOUT_LIMIT_EXCEEDED};</li>
 *   <li>Dual-approval check ensuring {@code approvedBy != createdBy} when required, unless a valid
 *       explicit single-admin confirmation token is supplied;</li>
 *   <li>Strict {@code idempotencyKey} deduplication preventing double disbursement on replays.</li>
 * </ol>
 */
@Component
public class PayoutRiskGuard {

    public static final String CODE_RBAC_REQUIRED = "RBAC_REQUIRED_FOR_LIVE_PAYOUT";
    public static final String CODE_LIMIT_EXCEEDED = "PAYOUT_LIMIT_EXCEEDED";
    public static final String CODE_DUAL_APPROVAL_REQUIRED = "DUAL_APPROVAL_REQUIRED";
    public static final String CODE_APPROVAL_REQUIRED = "PAYOUT_APPROVAL_REQUIRED";
    public static final String CODE_GATEWAY_NOT_CONFIGURED = "PAYOUT_GATEWAY_NOT_CONFIGURED";
    public static final String DEFAULT_SINGLE_ADMIN_CONFIRM_PREFIX = "CONFIRM_SINGLE_ADMIN:";

    private final CrowdOSAuthProperties authProperties;
    private final PayoutProperties payoutProperties;

    @Autowired
    public PayoutRiskGuard(
            ObjectProvider<CrowdOSAuthProperties> authPropertiesProvider,
            ObjectProvider<PayoutProperties> payoutPropertiesProvider) {
        this(
                authPropertiesProvider == null ? null : authPropertiesProvider.getIfAvailable(),
                payoutPropertiesProvider == null ? null : payoutPropertiesProvider.getIfAvailable()
        );
    }

    public PayoutRiskGuard(CrowdOSAuthProperties authProperties, PayoutProperties payoutProperties) {
        this.authProperties = authProperties != null ? authProperties : new CrowdOSAuthProperties();
        this.payoutProperties = payoutProperties != null ? payoutProperties : new PayoutProperties();
    }

    /**
     * Guard 3 validation executed during {@code POST /api/v1/payout-batches/{batchId}/approve}.
     */
    public void validateApproval(
            V18Models.PayoutBatchRecord batch,
            String approver,
            String singleAdminConfirmToken) {
        if (batch == null) {
            throw new PayoutException(HttpStatus.BAD_REQUEST, "INVALID_BATCH", "Payout batch must not be null");
        }
        String cleanApprover = approver == null ? "" : approver.trim();
        if (cleanApprover.isEmpty()) {
            throw new PayoutException(HttpStatus.BAD_REQUEST, "APPROVER_REQUIRED", "Approver identity is required");
        }
        if (!payoutProperties.isRequireDualApproval()) {
            return;
        }
        String creator = batch.getCreatedBy() == null ? "" : batch.getCreatedBy().trim();
        if (!creator.isEmpty() && creator.equalsIgnoreCase(cleanApprover)) {
            if (!isValidSingleAdminConfirmToken(batch.getBatchId(), singleAdminConfirmToken)) {
                throw new PayoutException(
                        HttpStatus.FORBIDDEN,
                        CODE_DUAL_APPROVAL_REQUIRED,
                        CODE_DUAL_APPROVAL_REQUIRED
                                + ": Dual approval requires an approver different from batch creator '"
                                + creator + "', or a valid singleAdminConfirmToken"
                );
            }
        }
    }

    /**
     * Enforces Guards 1, 2, and 3 immediately before invoking {@link PayoutGatewayProvider#executeBatch}.
     * Guard 4 (idempotency replay check) is evaluated by the caller prior to invoking this method
     * so already-paid replays always return the cached result cleanly.
     */
    public void validateBeforeExecution(
            V18Models.PayoutBatchRecord batch,
            PayoutGatewayProvider provider,
            String executor,
            String singleAdminConfirmToken,
            List<V18Models.PayoutBatchRecord> existingWorkspaceBatches) {
        if (batch == null || provider == null) {
            throw new PayoutException(HttpStatus.BAD_REQUEST, "INVALID_PAYOUT_REQUEST", "Batch and gateway are required");
        }

        // Guard 1: Live-money payouts MUST have RBAC enabled
        boolean needsRbac = provider.isLiveMoney()
                || (provider.getCapabilities() != null && provider.getCapabilities().isRequiresRbac());
        if (needsRbac && !authProperties.isEnabled()) {
            throw new PayoutException(
                    HttpStatus.FORBIDDEN,
                    CODE_RBAC_REQUIRED,
                    CODE_RBAC_REQUIRED + ": Gateway '" + provider.getGatewayId()
                            + "' handles live money and requires crowdos.auth.enabled=true"
            );
        }

        // Verify provider configuration before touching limits/execution
        if (!provider.isConfigured()) {
            throw new PayoutException(
                    HttpStatus.BAD_REQUEST,
                    CODE_GATEWAY_NOT_CONFIGURED,
                    CODE_GATEWAY_NOT_CONFIGURED + ": Payout gateway '" + provider.getGatewayId()
                            + "' is not configured"
            );
        }

        // Guard 2: Single-item and daily cumulative workspace limits
        PayoutGatewayCapabilities cap = provider.getCapabilities();
        double effectiveSingleLimit = payoutProperties.getSingleLimitCny();
        double effectiveDailyLimit = payoutProperties.getDailyLimitCny();
        if (cap != null && !ManualOfflinePayoutGateway.GATEWAY_ID.equalsIgnoreCase(provider.getGatewayId())) {
            effectiveSingleLimit = Math.min(effectiveSingleLimit, cap.getSingleLimitCny());
            effectiveDailyLimit = Math.min(effectiveDailyLimit, cap.getDailyLimitCny());
        }

        if (batch.getItems() != null) {
            for (V18Models.PayoutBatchItem item : batch.getItems()) {
                if (item == null) {
                    continue;
                }
                double reward = Double.isFinite(item.getTotalReward()) ? item.getTotalReward() : 0.0;
                if (reward > effectiveSingleLimit + 1e-6) {
                    throw new PayoutException(
                            HttpStatus.BAD_REQUEST,
                            CODE_LIMIT_EXCEEDED,
                            CODE_LIMIT_EXCEEDED + ": Item for participant " + item.getParticipantId()
                                    + " (" + String.format(Locale.ROOT, "%.2f", reward)
                                    + " CNY) exceeds single-item limit ("
                                    + String.format(Locale.ROOT, "%.2f", effectiveSingleLimit) + " CNY)"
                    );
                }
            }
        }
        double batchTotal = Double.isFinite(batch.getTotalAmount()) ? Math.max(0.0, batch.getTotalAmount()) : 0.0;
        double todayDisbursed = computeTodayDisbursedCny(existingWorkspaceBatches, batch.getBatchId());
        if (todayDisbursed + batchTotal > effectiveDailyLimit + 1e-6) {
            throw new PayoutException(
                    HttpStatus.BAD_REQUEST,
                    CODE_LIMIT_EXCEEDED,
                    CODE_LIMIT_EXCEEDED + ": Daily payout total ("
                            + String.format(Locale.ROOT, "%.2f", todayDisbursed + batchTotal)
                            + " CNY) exceeds daily limit ("
                            + String.format(Locale.ROOT, "%.2f", effectiveDailyLimit) + " CNY)"
            );
        }

        // Guard 3: Dual-approval enforcement before automated/sandbox gateway dispatch
        boolean requiresDual = payoutProperties.isRequireDualApproval()
                || (cap != null && cap.isRequiresDualApproval());
        boolean isOfflineManual = ManualOfflinePayoutGateway.GATEWAY_ID.equalsIgnoreCase(provider.getGatewayId());
        if (requiresDual && !isOfflineManual) {
            if (batch.getApprovedBy() == null || batch.getApprovedBy().trim().isEmpty()) {
                throw new PayoutException(
                        HttpStatus.CONFLICT,
                        CODE_APPROVAL_REQUIRED,
                        CODE_APPROVAL_REQUIRED + ": Batch " + batch.getBatchId()
                                + " must be approved via POST /approve before execution on "
                                + provider.getGatewayId()
                );
            }
            String creator = batch.getCreatedBy() == null ? "" : batch.getCreatedBy().trim();
            String approver = batch.getApprovedBy().trim();
            if (!creator.isEmpty() && creator.equalsIgnoreCase(approver)
                    && !isValidSingleAdminConfirmToken(batch.getBatchId(), singleAdminConfirmToken)
                    && !wasApprovedWithConfirmedSingleAdmin(batch)) {
                throw new PayoutException(
                        HttpStatus.FORBIDDEN,
                        CODE_DUAL_APPROVAL_REQUIRED,
                        CODE_DUAL_APPROVAL_REQUIRED + ": Approver matches creator '" + creator
                                + "'; supply a second approver or valid singleAdminConfirmToken"
                );
            }
        }
    }

    /**
     * Checks whether an explicit single-admin confirmation token is valid.
     */
    public boolean isValidSingleAdminConfirmToken(String batchId, String candidate) {
        if (candidate == null || candidate.trim().isEmpty()) {
            return false;
        }
        String trimmed = candidate.trim();
        String configured = payoutProperties.getSingleAdminConfirmToken();
        if (configured != null && !configured.trim().isEmpty()) {
            return constantTimeEquals(configured.trim(), trimmed);
        }
        if (authProperties.isEnabled() && authProperties.matches(trimmed)) {
            return true;
        }
        if (batchId != null && !batchId.trim().isEmpty()
                && constantTimeEquals(DEFAULT_SINGLE_ADMIN_CONFIRM_PREFIX + batchId.trim(), trimmed)) {
            return true;
        }
        return !authProperties.isEnabled() && constantTimeEquals("SINGLE_ADMIN_CONFIRMED", trimmed);
    }

    /**
     * Computes the cumulative CNY disbursed today (UTC calendar day) across workspace batches.
     */
    public double computeTodayDisbursedCny(
            List<V18Models.PayoutBatchRecord> batches,
            String excludeBatchId) {
        if (batches == null || batches.isEmpty()) {
            return 0.0;
        }
        LocalDate todayUtc = LocalDate.now(ZoneOffset.UTC);
        double total = 0.0;
        for (V18Models.PayoutBatchRecord b : batches) {
            if (b == null) {
                continue;
            }
            if (excludeBatchId != null && excludeBatchId.equals(b.getBatchId())) {
                continue;
            }
            String st = b.getStatus();
            if (!V18Models.PAYOUT_STATUS_PAID.equalsIgnoreCase(st)
                    && !V18Models.PAYOUT_STATUS_PROCESSING.equalsIgnoreCase(st)) {
                continue;
            }
            long ts = (b.getPaidAt() != null && b.getPaidAt().longValue() > 0L)
                    ? b.getPaidAt().longValue()
                    : b.getCreatedAt();
            if (ts <= 0L) {
                continue;
            }
            LocalDate batchDate = Instant.ofEpochMilli(ts).atZone(ZoneOffset.UTC).toLocalDate();
            if (todayUtc.equals(batchDate)) {
                total += Math.max(0.0, b.getTotalAmount());
            }
        }
        return Math.round(total * 100.0) / 100.0;
    }

    /**
     * Produces a read-only view of the active risk guard policy and daily remaining quota.
     */
    public V183PayoutModels.PayoutRiskConfigView buildRiskConfigView(
            List<V18Models.PayoutBatchRecord> existingWorkspaceBatches) {
        double todayDisbursed = computeTodayDisbursedCny(existingWorkspaceBatches, null);
        double dailyLimit = payoutProperties.getDailyLimitCny();
        V183PayoutModels.PayoutRiskConfigView cfg = new V183PayoutModels.PayoutRiskConfigView();
        cfg.setAuthEnabled(authProperties.isEnabled());
        cfg.setSingleLimitCny(payoutProperties.getSingleLimitCny());
        cfg.setDailyLimitCny(dailyLimit);
        cfg.setRequireDualApproval(payoutProperties.isRequireDualApproval());
        cfg.setTodayDisbursedCny(todayDisbursed);
        cfg.setRemainingDailyLimitCny(Math.round(Math.max(0.0, dailyLimit - todayDisbursed) * 100.0) / 100.0);
        return cfg;
    }

    private static boolean wasApprovedWithConfirmedSingleAdmin(V18Models.PayoutBatchRecord batch) {
        return batch.getApprovedAt() != null
                && batch.getApprovedAt().longValue() > 0L
                && batch.getNotes() != null
                && batch.getNotes().contains("[SINGLE_ADMIN_CONFIRMED]");
    }

    private static boolean constantTimeEquals(String expected, String actual) {
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8)
        );
    }
}
