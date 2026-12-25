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
package cn.crowdos.server.service;

import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.config.CrowdOSAuthProperties;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SubmissionReviewStatus;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.UserRole;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V183PayoutModels;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.payout.PayoutCryptoSupport;
import cn.crowdos.server.payout.PayoutException;
import cn.crowdos.server.payout.PayoutGatewayRegistry;
import cn.crowdos.server.payout.PayoutProperties;
import cn.crowdos.server.payout.PayoutRiskGuard;
import cn.crowdos.server.persistence.PayoutWalletRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Service managing Milestone 16 worker payout profiles (AES-256-GCM encrypted at rest),
 * worker electronic wallets &amp; earnings ledgers, withdrawal request lifecycles
 * ({@code PENDING -> BATCHED -> PAID / REJECTED}), and read-only SPI gateway discovery.
 */
@Service
public class WorkerWalletService {

    public static final String CODE_FORBIDDEN_PAYOUT_ACCESS = "FORBIDDEN_PAYOUT_PROFILE_ACCESS";
    public static final String CODE_INSUFFICIENT_BALANCE = "INSUFFICIENT_WALLET_BALANCE";

    private static final double MAX_BOUNDED_REWARD = 1.0e12;

    private final LiveCrowdService liveCrowdService;
    private final RuntimeStateStore stateStore;
    private final PayoutWalletRepository walletRepository;
    private final PayoutCryptoSupport cryptoSupport;
    private final PayoutGatewayRegistry gatewayRegistry;
    private final PayoutRiskGuard riskGuard;
    private final CrowdOSAuthProperties authProperties;
    private final SseEventHub sseEventHub;
    private final AuditLogService auditLogService;

    @Autowired
    public WorkerWalletService(
            LiveCrowdService liveCrowdService,
            RuntimeStateStore stateStore,
            ObjectProvider<PayoutWalletRepository> walletRepositoryProvider,
            ObjectProvider<PayoutCryptoSupport> cryptoSupportProvider,
            ObjectProvider<PayoutGatewayRegistry> gatewayRegistryProvider,
            ObjectProvider<PayoutRiskGuard> riskGuardProvider,
            ObjectProvider<CrowdOSAuthProperties> authPropertiesProvider,
            ObjectProvider<SseEventHub> sseEventHubProvider,
            ObjectProvider<AuditLogService> auditLogServiceProvider) {
        this(
                liveCrowdService,
                stateStore,
                walletRepositoryProvider == null ? null : walletRepositoryProvider.getIfAvailable(),
                cryptoSupportProvider == null ? null : cryptoSupportProvider.getIfAvailable(),
                gatewayRegistryProvider == null ? null : gatewayRegistryProvider.getIfAvailable(),
                riskGuardProvider == null ? null : riskGuardProvider.getIfAvailable(),
                authPropertiesProvider == null ? null : authPropertiesProvider.getIfAvailable(),
                sseEventHubProvider == null ? null : sseEventHubProvider.getIfAvailable(),
                auditLogServiceProvider == null ? null : auditLogServiceProvider.getIfAvailable()
        );
    }

    public WorkerWalletService(
            LiveCrowdService liveCrowdService,
            RuntimeStateStore stateStore,
            PayoutWalletRepository walletRepository,
            PayoutCryptoSupport cryptoSupport,
            PayoutGatewayRegistry gatewayRegistry,
            PayoutRiskGuard riskGuard,
            CrowdOSAuthProperties authProperties,
            SseEventHub sseEventHub,
            AuditLogService auditLogService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
        this.authProperties = authProperties != null ? authProperties : new CrowdOSAuthProperties();
        this.walletRepository = walletRepository != null ? walletRepository : new PayoutWalletRepository(this.stateStore);
        this.cryptoSupport = cryptoSupport != null
                ? cryptoSupport
                : new PayoutCryptoSupport(new PayoutProperties(), this.stateStore.getStorageDir());
        this.gatewayRegistry = gatewayRegistry != null ? gatewayRegistry : new PayoutGatewayRegistry();
        this.riskGuard = riskGuard != null ? riskGuard : new PayoutRiskGuard(this.authProperties, new PayoutProperties());
        this.sseEventHub = sseEventHub;
        this.auditLogService = auditLogService;
    }

    // -------------------------------------------------------------------------
    // Payout Profiles (AES-256-GCM encrypted at rest, masked in GET/PUT views)
    // -------------------------------------------------------------------------

    /**
     * Pure read-only retrieval of a worker's masked payout profile.
     */
    public V183PayoutModels.WorkerPayoutProfileView getPayoutProfile(
            String participantId,
            String workspaceId,
            UserAccountView actor) {
        String cleanPid = requireParticipantId(participantId);
        assertParticipantSelfOrAdmin(cleanPid, actor);

        Optional<V183PayoutModels.WorkerPayoutProfileRecord> found = walletRepository.findPayoutProfile(cleanPid);
        if (found.isPresent()) {
            return V183PayoutModels.WorkerPayoutProfileView.fromRecord(found.get());
        }
        V183PayoutModels.WorkerPayoutProfileView empty = new V183PayoutModels.WorkerPayoutProfileView();
        empty.setParticipantId(cleanPid);
        empty.setWorkspaceId(normalizeWorkspaceId(workspaceId));
        empty.setPayoutMethod(V183PayoutModels.METHOD_ALIPAY);
        empty.setConfigured(false);
        return empty;
    }

    /**
     * Encrypts and stores (or updates) a worker's payout profile. Plaintext account numbers are
     * encrypted via AES-256-GCM before persistence and NEVER written to logs or audit trails.
     */
    public V183PayoutModels.WorkerPayoutProfileView updatePayoutProfile(
            String participantId,
            String workspaceId,
            V183PayoutModels.UpdatePayoutProfileRequest request,
            UserAccountView actor,
            String clientIp) {
        String cleanPid = requireParticipantId(participantId);
        assertParticipantSelfOrAdmin(cleanPid, actor);
        if (request == null) {
            throw new IllegalArgumentException("UpdatePayoutProfileRequest must not be null");
        }

        String method = V183PayoutModels.normalizePayoutMethod(request.getPayoutMethod());
        Optional<V183PayoutModels.WorkerPayoutProfileRecord> existingOpt = walletRepository.findPayoutProfile(cleanPid);
        V183PayoutModels.WorkerPayoutProfileRecord record = existingOpt
                .map(V183PayoutModels.WorkerPayoutProfileRecord::new)
                .orElseGet(V183PayoutModels.WorkerPayoutProfileRecord::new);

        record.setParticipantId(cleanPid);
        String resolvedWs = (request.getWorkspaceId() != null && !request.getWorkspaceId().trim().isEmpty())
                ? request.getWorkspaceId().trim()
                : normalizeWorkspaceId(workspaceId);
        record.setWorkspaceId(resolvedWs);
        record.setPayoutMethod(method);
        if (request.getAccountName() != null) {
            String trimmedName = request.getAccountName().trim();
            record.setAccountName(trimmedName.isEmpty() ? null : trimmedName);
        }
        if (request.getBankOrSchoolUnit() != null) {
            String trimmedUnit = request.getBankOrSchoolUnit().trim();
            record.setBankOrSchoolUnit(trimmedUnit.isEmpty() ? null : trimmedUnit);
        }
        if (request.getQrMediaId() != null) {
            String trimmedQr = request.getQrMediaId().trim();
            record.setQrMediaId(trimmedQr.isEmpty() ? null : trimmedQr);
        }
        if (request.getAccountNumber() != null && !request.getAccountNumber().trim().isEmpty()) {
            String rawAccount = request.getAccountNumber().trim();
            record.setAccountNumberEnc(cryptoSupport.encrypt(rawAccount));
            record.setAccountMasked(PayoutCryptoSupport.maskAccount(rawAccount));
        }

        long now = System.currentTimeMillis();
        record.setUpdatedAt(now);
        walletRepository.savePayoutProfile(record);

        if (sseEventHub != null) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("participantId", cleanPid);
            data.put("workspaceId", resolvedWs);
            data.put("payoutMethod", method);
            data.put("accountMasked", record.getAccountMasked());
            data.put("qrMediaId", record.getQrMediaId());
            data.put("qrMediaUrl", V183PayoutModels.mediaUrlFor(record.getQrMediaId()));
            sseEventHub.publish(new ServerEventPayload(
                    null,
                    "PAYOUT_PROFILE_UPDATED",
                    now,
                    "Updated payout profile for participant " + cleanPid + " (" + method + ")",
                    data
            ));
        }

        if (auditLogService != null) {
            String safeMasked = record.getAccountMasked() == null ? "none" : record.getAccountMasked();
            auditLogService.record(
                    resolvedWs,
                    actor,
                    "PAYOUT_PROFILE_UPDATED",
                    "PARTICIPANT",
                    cleanPid,
                    "Updated payout profile (" + method + ", masked=" + safeMasked
                            + ", qr=" + (record.getQrMediaId() != null ? "attached" : "none") + ")",
                    clientIp
            );
        }
        return V183PayoutModels.WorkerPayoutProfileView.fromRecord(record);
    }

    // -------------------------------------------------------------------------
    // Worker Electronic Wallet & Ledger (pure read-only)
    // -------------------------------------------------------------------------

    /**
     * Pure read-only aggregation of a worker's wallet balances (frozen pending review, available to
     * withdraw, batched pending payout, cumulative paid total), earnings ledger, and withdrawal history.
     */
    public V183PayoutModels.WorkerWalletView getWorkerWallet(
            String participantId,
            String workspaceId,
            UserAccountView actor) {
        String cleanPid = requireParticipantId(participantId);
        assertParticipantSelfOrAdmin(cleanPid, actor);

        String resolvedWs = normalizeWorkspaceId(workspaceId);
        boolean filterWs = !LiveCrowdServiceImpl.isAllWorkspaces(resolvedWs);
        String displayName = resolveParticipantDisplayName(cleanPid);

        List<V18Models.PayoutBatchRecord> batches = filterWs
                ? stateStore.listPayoutBatches(resolvedWs)
                : stateStore.listPayoutBatches();
        Map<String, V18Models.PayoutBatchRecord> batchById = new LinkedHashMap<>();
        for (V18Models.PayoutBatchRecord b : batches) {
            if (b != null && b.getBatchId() != null) {
                walletRepository.hydratePayoutBatchExtensions(b);
                batchById.put(b.getBatchId(), b);
            }
        }

        List<V183PayoutModels.WithdrawalRequestView> withdrawals = walletRepository.listWithdrawalRequests(
                filterWs ? resolvedWs : null,
                cleanPid,
                null
        );
        Optional<V183PayoutModels.WorkerPayoutProfileRecord> profileOpt = walletRepository.findPayoutProfile(cleanPid);
        V183PayoutModels.WorkerPayoutProfileView profileView = profileOpt
                .map(V183PayoutModels.WorkerPayoutProfileView::fromRecord)
                .orElseGet(() -> {
                    V183PayoutModels.WorkerPayoutProfileView empty = new V183PayoutModels.WorkerPayoutProfileView();
                    empty.setParticipantId(cleanPid);
                    empty.setWorkspaceId(resolvedWs);
                    empty.setPayoutMethod(V183PayoutModels.METHOD_ALIPAY);
                    empty.setConfigured(false);
                    return empty;
                });

        for (V183PayoutModels.WithdrawalRequestView w : withdrawals) {
            enrichWithdrawalView(w, displayName, profileOpt.orElse(null), batchById);
        }

        List<LiveTaskView> tasks = filterWs
                ? liveCrowdService.listTasks(resolvedWs)
                : liveCrowdService.listTasks();

        double frozenPendingReview = 0.0;
        double totalEarnedUnbatched = 0.0;
        double batchedFromSubmissions = 0.0;
        double paidFromSubmissions = 0.0;
        List<V183PayoutModels.WalletLedgerItem> ledger = new ArrayList<>();

        for (LiveTaskView task : tasks) {
            if (task == null || task.getSubmissions() == null || task.getSubmissions().isEmpty()) {
                continue;
            }
            List<TaskSubmission> subs = task.getSubmissions();
            int totalApproved = 0;
            int nonRejected = 0;
            int workerApproved = 0;
            boolean taskHasAllocation = task.getRewardAllocations() != null
                    && task.getRewardAllocations().containsKey(cleanPid);

            for (TaskSubmission s : subs) {
                if (s == null || s.getParticipantId() == null) {
                    continue;
                }
                String rs = s.getReviewStatus();
                if (!SubmissionReviewStatus.REJECTED.name().equalsIgnoreCase(rs)) {
                    nonRejected++;
                }
                if (isSubmissionEarningEligible(s, task, taskHasAllocation)) {
                    totalApproved++;
                    if (cleanPid.equals(s.getParticipantId())) {
                        workerApproved++;
                    }
                }
            }

            double boundedPool = (Double.isFinite(task.getRewardPool()) && task.getRewardPool() > 0.0)
                    ? Math.min(task.getRewardPool(), MAX_BOUNDED_REWARD)
                    : 0.0;
            Double directAlloc = taskHasAllocation ? task.getRewardAllocations().get(cleanPid) : null;

            for (TaskSubmission sub : subs) {
                if (sub == null || !cleanPid.equals(sub.getParticipantId())) {
                    continue;
                }
                String rs = sub.getReviewStatus();
                if (SubmissionReviewStatus.PENDING_REVIEW.name().equalsIgnoreCase(rs)
                        || SubmissionReviewStatus.PENDING_SECOND_REVIEW.name().equalsIgnoreCase(rs)) {
                    int denom = Math.max(1, Math.max(task.getMinSubmissions(), nonRejected));
                    double est = round2(boundedPool / denom);
                    frozenPendingReview = round2(frozenPendingReview + est);

                    V183PayoutModels.WalletLedgerItem item = new V183PayoutModels.WalletLedgerItem();
                    item.setEntryId("LED-FRZ-" + safeSubId(sub));
                    item.setType("SUBMISSION_FROZEN");
                    item.setStatus(rs);
                    item.setAmountCny(est);
                    item.setTaskId(task.getId());
                    item.setTaskTitle(task.getTitle());
                    item.setSubmissionId(sub.getSubmissionId());
                    item.setTimestamp(sub.getTimestamp());
                    item.setNote("Pending QA review");
                    ledger.add(item);
                } else if (isSubmissionEarningEligible(sub, task, taskHasAllocation)) {
                    double share;
                    if (directAlloc != null && Double.isFinite(directAlloc.doubleValue())
                            && directAlloc.doubleValue() > 0.0 && workerApproved > 0) {
                        share = round2(directAlloc.doubleValue() / workerApproved);
                    } else {
                        share = round2(boundedPool / Math.max(1, totalApproved));
                    }

                    String batchId = sub.getPayoutBatchId();
                    if (batchId != null && !batchId.trim().isEmpty()) {
                        V18Models.PayoutBatchRecord batch = batchById.get(batchId.trim());
                        boolean isPaid = batch != null
                                && V18Models.PAYOUT_STATUS_PAID.equalsIgnoreCase(batch.getStatus());
                        V183PayoutModels.WalletLedgerItem item = new V183PayoutModels.WalletLedgerItem();
                        item.setTaskId(task.getId());
                        item.setTaskTitle(task.getTitle());
                        item.setSubmissionId(sub.getSubmissionId());
                        item.setPayoutBatchId(batchId.trim());
                        item.setAmountCny(share);
                        if (isPaid) {
                            paidFromSubmissions = round2(paidFromSubmissions + share);
                            item.setEntryId("LED-PAID-" + safeSubId(sub));
                            item.setType("PAYOUT_PAID");
                            item.setStatus(V18Models.PAYOUT_STATUS_PAID);
                            item.setGatewayId(batch.getGatewayId());
                            item.setGatewayTxId(batch.getGatewayTxId());
                            item.setReceiptMediaId(batch.getReceiptMediaId());
                            item.setTimestamp(batch.getPaidAt() != null ? batch.getPaidAt().longValue() : batch.getCreatedAt());
                            item.setNote("Disbursed in batch " + batch.getBatchId());
                        } else {
                            batchedFromSubmissions = round2(batchedFromSubmissions + share);
                            item.setEntryId("LED-BAT-" + safeSubId(sub));
                            item.setType("PAYOUT_BATCHED");
                            item.setStatus(batch != null ? batch.getStatus() : V18Models.PAYOUT_STATUS_LOCKED);
                            item.setTimestamp(batch != null ? batch.getCreatedAt() : sub.getTimestamp());
                            item.setNote("Frozen in payout batch " + batchId.trim());
                        }
                        ledger.add(item);
                    } else {
                        totalEarnedUnbatched = round2(totalEarnedUnbatched + share);
                        V183PayoutModels.WalletLedgerItem item = new V183PayoutModels.WalletLedgerItem();
                        item.setEntryId("LED-AVL-" + safeSubId(sub));
                        item.setType("EARNED_AVAILABLE");
                        item.setStatus("AVAILABLE");
                        item.setAmountCny(share);
                        item.setTaskId(task.getId());
                        item.setTaskTitle(task.getTitle());
                        item.setSubmissionId(sub.getSubmissionId());
                        item.setTimestamp(sub.getReviewedAt() != null ? sub.getReviewedAt().longValue() : sub.getTimestamp());
                        item.setNote("Approved task reward ready for withdrawal");
                        ledger.add(item);
                    }
                }
            }
        }

        // Account for withdrawal-backed batches whose items have empty submissionIds (no double-counting!)
        double batchedFromWithdrawalBatches = 0.0;
        double paidFromWithdrawalBatches = 0.0;
        for (V18Models.PayoutBatchRecord batch : batchById.values()) {
            if (batch.getItems() == null) {
                continue;
            }
            for (V18Models.PayoutBatchItem item : batch.getItems()) {
                if (item == null || !cleanPid.equals(item.getParticipantId())) {
                    continue;
                }
                if (item.getSubmissionIds() != null && !item.getSubmissionIds().isEmpty()) {
                    continue;
                }
                double amt = round2(Math.max(0.0, item.getTotalReward()));
                if (V18Models.PAYOUT_STATUS_PAID.equalsIgnoreCase(batch.getStatus())) {
                    paidFromWithdrawalBatches = round2(paidFromWithdrawalBatches + amt);
                    V183PayoutModels.WalletLedgerItem led = new V183PayoutModels.WalletLedgerItem();
                    led.setEntryId("LED-WPAY-" + batch.getBatchId());
                    led.setType("PAYOUT_PAID");
                    led.setStatus(V18Models.PAYOUT_STATUS_PAID);
                    led.setAmountCny(amt);
                    led.setPayoutBatchId(batch.getBatchId());
                    led.setGatewayId(batch.getGatewayId());
                    led.setGatewayTxId(batch.getGatewayTxId());
                    led.setReceiptMediaId(batch.getReceiptMediaId());
                    led.setTimestamp(batch.getPaidAt() != null ? batch.getPaidAt().longValue() : batch.getCreatedAt());
                    led.setNote("Withdrawal settled in batch " + batch.getBatchId());
                    ledger.add(led);
                } else {
                    batchedFromWithdrawalBatches = round2(batchedFromWithdrawalBatches + amt);
                }
            }
        }

        double pendingWithdrawalCny = 0.0;
        for (V183PayoutModels.WithdrawalRequestView w : withdrawals) {
            if (V183PayoutModels.WITHDRAWAL_PENDING.equalsIgnoreCase(w.getStatus())) {
                pendingWithdrawalCny = round2(pendingWithdrawalCny + Math.max(0.0, w.getAmountCny()));
            }
        }

        double batchedPendingPayoutCny = round2(batchedFromSubmissions + batchedFromWithdrawalBatches);
        double availableBalanceCny = round2(Math.max(
                0.0,
                totalEarnedUnbatched - batchedFromWithdrawalBatches - paidFromWithdrawalBatches - pendingWithdrawalCny
        ));
        double paidTotalCny = round2(paidFromSubmissions + paidFromWithdrawalBatches);
        double totalEarnedCny = round2(availableBalanceCny + pendingWithdrawalCny + batchedPendingPayoutCny + paidTotalCny);

        ledger.sort((a, b) -> Long.compare(b.getTimestamp(), a.getTimestamp()));

        V183PayoutModels.WorkerWalletView wallet = new V183PayoutModels.WorkerWalletView();
        wallet.setParticipantId(cleanPid);
        wallet.setWorkspaceId(resolvedWs);
        wallet.setDisplayName(displayName);
        wallet.setFrozenPendingReviewCny(frozenPendingReview);
        wallet.setAvailableBalanceCny(availableBalanceCny);
        wallet.setBatchedPendingPayoutCny(batchedPendingPayoutCny);
        wallet.setPendingWithdrawalCny(pendingWithdrawalCny);
        wallet.setPaidTotalCny(paidTotalCny);
        wallet.setTotalEarnedCny(totalEarnedCny);
        wallet.setPayoutProfile(profileView);
        wallet.setLedger(ledger);
        wallet.setWithdrawals(withdrawals);
        wallet.setGeneratedAt(System.currentTimeMillis());
        return wallet;
    }

    // -------------------------------------------------------------------------
    // Withdrawal Requests (POST /api/v1/withdrawals, GET, POST /reject)
    // -------------------------------------------------------------------------

    public V183PayoutModels.WithdrawalRequestView createWithdrawal(
            String workspaceId,
            V183PayoutModels.CreateWithdrawalRequest request,
            UserAccountView actor,
            String clientIp) {
        if (request == null) {
            throw new IllegalArgumentException("CreateWithdrawalRequest must not be null");
        }
        String pid = request.getParticipantId();
        if ((pid == null || pid.trim().isEmpty()) && actor != null && actor.getBoundParticipantId() != null) {
            pid = actor.getBoundParticipantId();
        }
        String cleanPid = requireParticipantId(pid);
        assertParticipantSelfOrAdmin(cleanPid, actor);

        String resolvedWs = (request.getWorkspaceId() != null && !request.getWorkspaceId().trim().isEmpty())
                ? request.getWorkspaceId().trim()
                : normalizeWorkspaceId(workspaceId);

        V183PayoutModels.WorkerWalletView wallet = getWorkerWallet(cleanPid, resolvedWs, actor);
        double requestedAmount;
        if (request.getAmountCny() == null) {
            requestedAmount = wallet.getAvailableBalanceCny();
        } else {
            double raw = request.getAmountCny().doubleValue();
            if (!Double.isFinite(raw) || raw <= 0.0) {
                throw new IllegalArgumentException("Withdrawal amountCny must be a positive finite number");
            }
            requestedAmount = round2(raw);
        }

        if (requestedAmount <= 0.0 || requestedAmount > wallet.getAvailableBalanceCny() + 1e-6) {
            throw new PayoutException(
                    HttpStatus.BAD_REQUEST,
                    CODE_INSUFFICIENT_BALANCE,
                    CODE_INSUFFICIENT_BALANCE + ": Requested "
                            + String.format(Locale.ROOT, "%.2f", requestedAmount)
                            + " CNY exceeds available wallet balance "
                            + String.format(Locale.ROOT, "%.2f", wallet.getAvailableBalanceCny()) + " CNY"
            );
        }

        long now = System.currentTimeMillis();
        V183PayoutModels.WithdrawalRequestView record = new V183PayoutModels.WithdrawalRequestView();
        record.setRequestId("WDR-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
        record.setWorkspaceId(resolvedWs);
        record.setParticipantId(cleanPid);
        record.setAmountCny(requestedAmount);
        record.setStatus(V183PayoutModels.WITHDRAWAL_PENDING);
        record.setNote(request.getNote() == null || request.getNote().trim().isEmpty() ? null : request.getNote().trim());
        record.setCreatedAt(now);

        walletRepository.saveWithdrawalRequest(record);

        Optional<V183PayoutModels.WorkerPayoutProfileRecord> profileOpt = walletRepository.findPayoutProfile(cleanPid);
        enrichWithdrawalView(record, wallet.getDisplayName(), profileOpt.orElse(null), null);

        if (sseEventHub != null) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("requestId", record.getRequestId());
            data.put("workspaceId", record.getWorkspaceId());
            data.put("participantId", record.getParticipantId());
            data.put("amountCny", Double.valueOf(record.getAmountCny()));
            data.put("status", record.getStatus());
            sseEventHub.publish(new ServerEventPayload(
                    null,
                    "WITHDRAWAL_CREATED",
                    now,
                    "Worker " + cleanPid + " requested withdrawal " + record.getRequestId()
                            + " (CNY " + String.format(Locale.ROOT, "%.2f", record.getAmountCny()) + ")",
                    data
            ));
        }

        if (auditLogService != null) {
            auditLogService.record(
                    resolvedWs,
                    actor,
                    "WITHDRAWAL_REQUESTED",
                    "WITHDRAWAL",
                    record.getRequestId(),
                    "Participant " + cleanPid + " requested withdrawal of CNY "
                            + String.format(Locale.ROOT, "%.2f", record.getAmountCny()),
                    clientIp
            );
        }

        return record;
    }

    /**
     * Pure read-only withdrawal listing. Non-ADMIN users under RBAC are strictly scoped to their own
     * bound participant identifier.
     */
    public List<V183PayoutModels.WithdrawalRequestView> listWithdrawals(
            String workspaceId,
            String participantId,
            String status,
            UserAccountView actor) {
        String effectivePid = (participantId == null || participantId.trim().isEmpty()) ? null : participantId.trim();
        if (authProperties.isEnabled() && actor != null && !isAdmin(actor)) {
            String boundPid = actor.getBoundParticipantId();
            if (effectivePid != null && (boundPid == null || !effectivePid.equals(boundPid))) {
                throw new PayoutException(
                        HttpStatus.FORBIDDEN,
                        CODE_FORBIDDEN_PAYOUT_ACCESS,
                        "Non-ADMIN users may only view their own withdrawal requests"
                );
            }
            effectivePid = boundPid != null ? boundPid : ("__UNBOUND_" + actor.getUserId());
        }

        String resolvedWs = (workspaceId == null || workspaceId.trim().isEmpty()) ? null : workspaceId.trim();
        List<V183PayoutModels.WithdrawalRequestView> list =
                walletRepository.listWithdrawalRequests(resolvedWs, effectivePid, status);

        Map<String, V183PayoutModels.WorkerPayoutProfileRecord> profiles =
                walletRepository.listPayoutProfilesByParticipant(resolvedWs);
        List<V18Models.PayoutBatchRecord> batches = (resolvedWs == null || LiveCrowdServiceImpl.isAllWorkspaces(resolvedWs))
                ? stateStore.listPayoutBatches()
                : stateStore.listPayoutBatches(resolvedWs);
        Map<String, V18Models.PayoutBatchRecord> batchById = new LinkedHashMap<>();
        for (V18Models.PayoutBatchRecord b : batches) {
            if (b != null && b.getBatchId() != null) {
                walletRepository.hydratePayoutBatchExtensions(b);
                batchById.put(b.getBatchId(), b);
            }
        }

        for (V183PayoutModels.WithdrawalRequestView w : list) {
            String name = resolveParticipantDisplayName(w.getParticipantId());
            enrichWithdrawalView(w, name, profiles.get(w.getParticipantId()), batchById);
        }
        return list;
    }

    /**
     * Rejects a {@code PENDING} withdrawal request, restoring the reserved amount back to the worker's
     * available balance.
     */
    public V183PayoutModels.WithdrawalRequestView rejectWithdrawal(
            String requestId,
            V183PayoutModels.RejectWithdrawalRequest request,
            UserAccountView actor,
            String clientIp) {
        if (requestId == null || requestId.trim().isEmpty()) {
            throw new NoSuchElementException("Withdrawal request not found: " + requestId);
        }
        V183PayoutModels.WithdrawalRequestView existing = walletRepository.findWithdrawalRequest(requestId.trim())
                .orElseThrow(() -> new NoSuchElementException("Withdrawal request not found: " + requestId.trim()));

        if (!V183PayoutModels.WITHDRAWAL_PENDING.equalsIgnoreCase(existing.getStatus())) {
            throw new IllegalStateException(
                    "Only PENDING withdrawal requests can be rejected (current status: " + existing.getStatus() + ")"
            );
        }

        long now = System.currentTimeMillis();
        String processor = resolveProcessorName(request, actor);
        String reason = null;
        if (request != null) {
            if (request.getReason() != null && !request.getReason().trim().isEmpty()) {
                reason = request.getReason().trim();
            } else if (request.getNote() != null && !request.getNote().trim().isEmpty()) {
                reason = request.getNote().trim();
            }
        }

        existing.setStatus(V183PayoutModels.WITHDRAWAL_REJECTED);
        existing.setProcessedAt(Long.valueOf(now));
        existing.setProcessedBy(processor);
        if (reason != null) {
            existing.setNote(reason);
        }
        walletRepository.saveWithdrawalRequest(existing);

        Optional<V183PayoutModels.WorkerPayoutProfileRecord> profileOpt =
                walletRepository.findPayoutProfile(existing.getParticipantId());
        enrichWithdrawalView(
                existing,
                resolveParticipantDisplayName(existing.getParticipantId()),
                profileOpt.orElse(null),
                null
        );

        if (sseEventHub != null) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("requestId", existing.getRequestId());
            data.put("workspaceId", existing.getWorkspaceId());
            data.put("participantId", existing.getParticipantId());
            data.put("status", existing.getStatus());
            data.put("processedBy", processor);
            data.put("reason", reason);
            sseEventHub.publish(new ServerEventPayload(
                    null,
                    "WITHDRAWAL_REJECTED",
                    now,
                    "Rejected withdrawal request " + existing.getRequestId() + " by " + processor,
                    data
            ));
        }

        if (auditLogService != null) {
            auditLogService.record(
                    existing.getWorkspaceId(),
                    actor,
                    "WITHDRAWAL_REJECTED",
                    "WITHDRAWAL",
                    existing.getRequestId(),
                    "Rejected withdrawal for " + existing.getParticipantId()
                            + (reason != null ? (": " + reason) : ""),
                    clientIp
            );
        }
        return existing;
    }

    // -------------------------------------------------------------------------
    // Read-Only SPI Gateway Discovery
    // -------------------------------------------------------------------------

    /**
     * Strictly read-only listing of all SPI-discovered {@code PayoutGatewayProvider} instances
     * annotated with live {@link PayoutRiskGuard} quota configuration.
     */
    public List<V183PayoutModels.PayoutGatewayView> listPayoutGateways(String workspaceId) {
        String resolvedWs = normalizeWorkspaceId(workspaceId);
        List<V18Models.PayoutBatchRecord> batches = LiveCrowdServiceImpl.isAllWorkspaces(resolvedWs)
                ? stateStore.listPayoutBatches()
                : stateStore.listPayoutBatches(resolvedWs);
        for (V18Models.PayoutBatchRecord b : batches) {
            walletRepository.hydratePayoutBatchExtensions(b);
        }
        V183PayoutModels.PayoutRiskConfigView riskConfig = riskGuard.buildRiskConfigView(batches);
        return gatewayRegistry.listGatewayViews(riskConfig);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void assertParticipantSelfOrAdmin(String participantId, UserAccountView actor) {
        if (!authProperties.isEnabled()) {
            return;
        }
        if (actor == null) {
            throw new PayoutException(
                    HttpStatus.UNAUTHORIZED,
                    "UNAUTHORIZED",
                    "Authentication required to access payout wallet endpoints"
            );
        }
        if (isAdmin(actor)) {
            return;
        }
        String bound = actor.getBoundParticipantId();
        if (bound != null && bound.equals(participantId)) {
            return;
        }
        throw new PayoutException(
                HttpStatus.FORBIDDEN,
                CODE_FORBIDDEN_PAYOUT_ACCESS,
                CODE_FORBIDDEN_PAYOUT_ACCESS + ": User '" + actor.getUsername()
                        + "' cannot access payout profile or wallet for participant '" + participantId + "'"
        );
    }

    private static boolean isAdmin(UserAccountView actor) {
        if (actor == null || actor.getRole() == null) {
            return false;
        }
        return UserRole.ADMIN.name().equalsIgnoreCase(actor.getRole().trim());
    }

    private static boolean isSubmissionEarningEligible(
            TaskSubmission sub,
            LiveTaskView task,
            boolean taskHasAllocation) {
        String rs = sub.getReviewStatus();
        if (SubmissionReviewStatus.APPROVED.name().equalsIgnoreCase(rs)) {
            return true;
        }
        if (SubmissionReviewStatus.AUTO_ACCEPTED.name().equalsIgnoreCase(rs) || rs == null || rs.trim().isEmpty()) {
            return task.isSettled() || taskHasAllocation;
        }
        return false;
    }

    private String resolveParticipantDisplayName(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return "";
        }
        try {
            LiveParticipantView p = liveCrowdService.getParticipant(participantId.trim());
            if (p != null && p.getName() != null && !p.getName().trim().isEmpty()) {
                return p.getName().trim();
            }
        } catch (RuntimeException ignored) {
            // Fall through to persistent profile lookup
        }
        return stateStore.findWorkerProfile(participantId.trim())
                .map(wp -> (wp.getDisplayName() != null && !wp.getDisplayName().trim().isEmpty())
                        ? wp.getDisplayName().trim()
                        : participantId.trim())
                .orElse(participantId.trim());
    }

    private static void enrichWithdrawalView(
            V183PayoutModels.WithdrawalRequestView view,
            String displayName,
            V183PayoutModels.WorkerPayoutProfileRecord profile,
            Map<String, V18Models.PayoutBatchRecord> batchById) {
        if (view == null) {
            return;
        }
        if (displayName != null && !displayName.trim().isEmpty()) {
            view.setParticipantName(displayName.trim());
            view.setDisplayName(displayName.trim());
        }
        if (profile != null) {
            view.setPayoutMethod(profile.getPayoutMethod());
            view.setAccountName(profile.getAccountName());
            view.setAccountMasked(profile.getAccountMasked());
            view.setQrMediaId(profile.getQrMediaId());
        }
        if (batchById != null && view.getPayoutBatchId() != null) {
            V18Models.PayoutBatchRecord batch = batchById.get(view.getPayoutBatchId());
            if (batch != null && batch.getReceiptMediaId() != null && !batch.getReceiptMediaId().trim().isEmpty()) {
                view.setReceiptMediaId(batch.getReceiptMediaId());
            }
        }
    }

    private static String resolveProcessorName(
            V183PayoutModels.RejectWithdrawalRequest request,
            UserAccountView actor) {
        if (request != null && request.getProcessedBy() != null && !request.getProcessedBy().trim().isEmpty()) {
            return request.getProcessedBy().trim();
        }
        if (actor != null) {
            if (actor.getDisplayName() != null && !actor.getDisplayName().trim().isEmpty()) {
                return actor.getDisplayName().trim();
            }
            if (actor.getUsername() != null && !actor.getUsername().trim().isEmpty()) {
                return actor.getUsername().trim();
            }
        }
        return "admin";
    }

    private static String requireParticipantId(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        return participantId.trim();
    }

    private static String normalizeWorkspaceId(String workspaceId) {
        if (workspaceId == null || workspaceId.trim().isEmpty()) {
            return V16Models.DEFAULT_WORKSPACE_ID;
        }
        return workspaceId.trim();
    }

    private static String safeSubId(TaskSubmission sub) {
        return (sub.getSubmissionId() == null || sub.getSubmissionId().trim().isEmpty())
                ? String.valueOf(sub.getTimestamp())
                : sub.getSubmissionId().trim();
    }

    private static double round2(double v) {
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        double bounded = Math.max(-MAX_BOUNDED_REWARD, Math.min(MAX_BOUNDED_REWARD, v));
        return Math.round(bounded * 100.0) / 100.0;
    }
}
