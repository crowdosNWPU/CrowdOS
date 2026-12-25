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

import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V183PayoutModels;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.payout.ManualOfflinePayoutGateway;
import cn.crowdos.server.payout.PayoutCryptoSupport;
import cn.crowdos.server.payout.PayoutException;
import cn.crowdos.server.payout.PayoutGatewayRegistry;
import cn.crowdos.server.payout.PayoutProperties;
import cn.crowdos.server.payout.PayoutRiskGuard;
import cn.crowdos.server.payout.spi.PayoutBatchExecutionContext;
import cn.crowdos.server.payout.spi.PayoutDispatchResult;
import cn.crowdos.server.payout.spi.PayoutGatewayProvider;
import cn.crowdos.server.persistence.PayoutWalletRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Auditable financial reconciliation service managing frozen worker payout batches
 * ({@code crowdos_payout_batches}), linked withdrawal requests ({@code PENDING -> BATCHED -> PAID}),
 * dual-approval workflows, pluggable {@link PayoutGatewayProvider} SPI execution guarded by
 * {@link PayoutRiskGuard}, payment receipt binding, and 3 UTF-8 BOM CSV financial templates
 * ({@code STANDARD}, {@code CAMPUS_HR}, {@code ALIPAY_BATCH}) with CSV formula-injection neutralization.
 */
@Service
public class PayoutBatchService {

    private static final Logger LOGGER = LoggerFactory.getLogger(PayoutBatchService.class);
    private static final DateTimeFormatter ISO_UTC = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC);

    private final LiveCrowdService liveCrowdService;
    private final RuntimeStateStore stateStore;
    private final SseEventHub sseEventHub;
    private final PayoutWalletRepository walletRepository;
    private final PayoutCryptoSupport cryptoSupport;
    private final PayoutGatewayRegistry gatewayRegistry;
    private final PayoutRiskGuard riskGuard;
    private final AuditLogService auditLogService;
    private final Object executionLock = new Object();

    @Autowired
    public PayoutBatchService(
            LiveCrowdService liveCrowdService,
            RuntimeStateStore stateStore,
            ObjectProvider<SseEventHub> sseEventHubProvider,
            ObjectProvider<PayoutWalletRepository> walletRepositoryProvider,
            ObjectProvider<PayoutCryptoSupport> cryptoSupportProvider,
            ObjectProvider<PayoutGatewayRegistry> gatewayRegistryProvider,
            ObjectProvider<PayoutRiskGuard> riskGuardProvider,
            ObjectProvider<AuditLogService> auditLogServiceProvider) {
        this(
                liveCrowdService,
                stateStore,
                sseEventHubProvider == null ? null : sseEventHubProvider.getIfAvailable(),
                walletRepositoryProvider == null ? null : walletRepositoryProvider.getIfAvailable(),
                cryptoSupportProvider == null ? null : cryptoSupportProvider.getIfAvailable(),
                gatewayRegistryProvider == null ? null : gatewayRegistryProvider.getIfAvailable(),
                riskGuardProvider == null ? null : riskGuardProvider.getIfAvailable(),
                auditLogServiceProvider == null ? null : auditLogServiceProvider.getIfAvailable()
        );
    }

    public PayoutBatchService(
            LiveCrowdService liveCrowdService,
            RuntimeStateStore stateStore,
            SseEventHub sseEventHub) {
        this(liveCrowdService, stateStore, sseEventHub, null, null, null, null, null);
    }

    public PayoutBatchService(
            LiveCrowdService liveCrowdService,
            RuntimeStateStore stateStore,
            SseEventHub sseEventHub,
            PayoutWalletRepository walletRepository,
            PayoutCryptoSupport cryptoSupport,
            PayoutGatewayRegistry gatewayRegistry,
            PayoutRiskGuard riskGuard,
            AuditLogService auditLogService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
        this.sseEventHub = sseEventHub;
        this.walletRepository = walletRepository != null ? walletRepository : new PayoutWalletRepository(this.stateStore);
        this.cryptoSupport = cryptoSupport != null
                ? cryptoSupport
                : new PayoutCryptoSupport(new PayoutProperties(), this.stateStore.getStorageDir());
        this.gatewayRegistry = gatewayRegistry != null ? gatewayRegistry : new PayoutGatewayRegistry();
        this.riskGuard = riskGuard != null ? riskGuard : new PayoutRiskGuard(null, new PayoutProperties());
        this.auditLogService = auditLogService;
    }

    /**
     * Pure read-only listing of payout batches for the specified workspace (or all workspaces),
     * hydrated with Schema v9 gateway/approval/receipt fields, linked withdrawals, and masked worker profiles.
     */
    public List<V18Models.PayoutBatchRecord> listPayoutBatches(String workspaceId) {
        List<V18Models.PayoutBatchRecord> list = stateStore.listPayoutBatches(workspaceId);
        Map<String, V183PayoutModels.WorkerPayoutProfileRecord> profiles =
                walletRepository.listPayoutProfilesByParticipant(workspaceId);
        List<V18Models.PayoutBatchRecord> hydrated = new ArrayList<>(list.size());
        for (V18Models.PayoutBatchRecord batch : list) {
            hydrated.add(hydrateBatch(batch, profiles));
        }
        return hydrated;
    }

    /**
     * Pure read-only lookup of a single payout batch by identifier.
     */
    public V18Models.PayoutBatchRecord getPayoutBatch(String batchId) {
        if (batchId == null || batchId.trim().isEmpty()) {
            throw new NoSuchElementException("Payout batch not found: " + batchId);
        }
        V18Models.PayoutBatchRecord batch = stateStore.findPayoutBatch(batchId.trim())
                .orElseThrow(() -> new NoSuchElementException("Payout batch not found: " + batchId.trim()));
        Map<String, V183PayoutModels.WorkerPayoutProfileRecord> profiles =
                walletRepository.listPayoutProfilesByParticipant(batch.getWorkspaceId());
        return hydrateBatch(batch, profiles);
    }

    /**
     * Atomically freezes unpaid {@code APPROVED} submissions (or selected {@code PENDING} withdrawal
     * requests) into a {@code LOCKED} payout batch, links matching withdrawal requests
     * ({@code PENDING -> BATCHED}), persists Schema v9 metadata, and emits {@code PAYOUT_BATCH_CREATED}.
     */
    public V18Models.PayoutBatchRecord createPayoutBatch(V18Models.CreatePayoutBatchRequest request) {
        return createPayoutBatch(request, null, null);
    }

    public V18Models.PayoutBatchRecord createPayoutBatch(
            V18Models.CreatePayoutBatchRequest request,
            UserAccountView actor,
            String clientIp) {
        V18Models.CreatePayoutBatchRequest effective = request != null
                ? new V18Models.CreatePayoutBatchRequest(request)
                : new V18Models.CreatePayoutBatchRequest();
        String resolvedWs = (effective.getWorkspaceId() == null || effective.getWorkspaceId().trim().isEmpty())
                ? V16Models.DEFAULT_WORKSPACE_ID
                : effective.getWorkspaceId().trim();
        effective.setWorkspaceId(resolvedWs);
        String gatewayId = (effective.getGatewayId() != null && !effective.getGatewayId().trim().isEmpty())
                ? effective.getGatewayId().trim().toUpperCase(Locale.ROOT)
                : ManualOfflinePayoutGateway.GATEWAY_ID;

        List<String> explicitWithdrawalIds = sanitizeIds(effective.getWithdrawalRequestIds());
        V18Models.PayoutBatchRecord created;

        if (!explicitWithdrawalIds.isEmpty()) {
            created = createBatchFromWithdrawals(effective, explicitWithdrawalIds, gatewayId);
        } else {
            try {
                created = liveCrowdService.freezePayoutBatch(effective);
                created.setGatewayId(gatewayId);
                created.setIdempotencyKey("IDEM-" + created.getBatchId());
                walletRepository.savePayoutBatchExtensions(created);

                // Link any PENDING withdrawal requests belonging to participants included in this batch
                Set<String> participantIds = new LinkedHashSet<>();
                if (created.getItems() != null) {
                    for (V18Models.PayoutBatchItem item : created.getItems()) {
                        if (item != null && item.getParticipantId() != null) {
                            participantIds.add(item.getParticipantId());
                        }
                    }
                }
                List<V183PayoutModels.WithdrawalRequestView> pending = walletRepository.listWithdrawalRequests(
                        resolvedWs, null, V183PayoutModels.WITHDRAWAL_PENDING
                );
                for (V183PayoutModels.WithdrawalRequestView w : pending) {
                    if (participantIds.contains(w.getParticipantId())) {
                        w.setStatus(V183PayoutModels.WITHDRAWAL_BATCHED);
                        w.setPayoutBatchId(created.getBatchId());
                        walletRepository.saveWithdrawalRequest(w);
                    }
                }
            } catch (IllegalArgumentException noUnpaidApprovedEx) {
                List<V183PayoutModels.WithdrawalRequestView> pending = walletRepository.listWithdrawalRequests(
                        resolvedWs, null, V183PayoutModels.WITHDRAWAL_PENDING
                );
                if (pending.isEmpty()) {
                    throw noUnpaidApprovedEx;
                }
                List<String> pendingIds = new ArrayList<>(pending.size());
                for (V183PayoutModels.WithdrawalRequestView w : pending) {
                    pendingIds.add(w.getRequestId());
                }
                created = createBatchFromWithdrawals(effective, pendingIds, gatewayId);
            }
        }

        if (auditLogService != null) {
            auditLogService.record(
                    created.getWorkspaceId(),
                    actor,
                    "PAYOUT_BATCH_CREATED",
                    "PAYOUT_BATCH",
                    created.getBatchId(),
                    "Created LOCKED payout batch " + created.getBatchId()
                            + " (workers=" + created.getWorkerCount()
                            + ", total=CNY " + String.format(Locale.ROOT, "%.2f", created.getTotalAmount()) + ")",
                    clientIp
            );
        }
        return getPayoutBatch(created.getBatchId());
    }

    /**
     * Approves a {@code LOCKED} (or previously {@code FAILED}) payout batch after enforcing Guard 3
     * dual-approval checks ({@code approvedBy != createdBy} unless explicit single-admin confirmation token).
     */
    public V18Models.PayoutBatchRecord approvePayoutBatch(
            String batchId,
            V183PayoutModels.ApprovePayoutBatchRequest request,
            UserAccountView actor,
            String clientIp) {
        V18Models.PayoutBatchRecord batch = getPayoutBatch(batchId);
        if (V18Models.PAYOUT_STATUS_PAID.equalsIgnoreCase(batch.getStatus())) {
            throw new IllegalStateException("Payout batch " + batch.getBatchId() + " is already PAID");
        }
        if (V18Models.PAYOUT_STATUS_PROCESSING.equalsIgnoreCase(batch.getStatus())) {
            throw new IllegalStateException("Payout batch " + batch.getBatchId() + " is currently PROCESSING");
        }

        String approver = resolveActorName(
                request != null ? request.getApprovedBy() : null,
                actor,
                "approver"
        );
        String confirmToken = request != null ? request.getSingleAdminConfirmToken() : null;
        riskGuard.validateApproval(batch, approver, confirmToken);

        long now = System.currentTimeMillis();
        batch.setStatus(V18Models.PAYOUT_STATUS_APPROVED_FOR_PAYOUT);
        batch.setApprovedBy(approver);
        batch.setApprovedAt(Long.valueOf(now));
        batch.setFailureReason(null);

        String creator = batch.getCreatedBy() == null ? "" : batch.getCreatedBy().trim();
        if (!creator.isEmpty() && creator.equalsIgnoreCase(approver)) {
            appendNote(batch, "[SINGLE_ADMIN_CONFIRMED]");
        }
        if (request != null && request.getNote() != null && !request.getNote().trim().isEmpty()) {
            appendNote(batch, request.getNote().trim());
        }

        stateStore.savePayoutBatch(batch);
        walletRepository.savePayoutBatchExtensions(batch);

        if (sseEventHub != null) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("batchId", batch.getBatchId());
            data.put("workspaceId", batch.getWorkspaceId());
            data.put("status", batch.getStatus());
            data.put("approvedBy", approver);
            data.put("approvedAt", Long.valueOf(now));
            data.put("totalAmount", Double.valueOf(batch.getTotalAmount()));
            sseEventHub.publish(new ServerEventPayload(
                    null,
                    "PAYOUT_BATCH_APPROVED",
                    now,
                    "Approved payout batch " + batch.getBatchId() + " for payout by " + approver,
                    data
            ));
        }

        if (auditLogService != null) {
            auditLogService.record(
                    batch.getWorkspaceId(),
                    actor,
                    "PAYOUT_BATCH_APPROVED",
                    "PAYOUT_BATCH",
                    batch.getBatchId(),
                    "Approved payout batch " + batch.getBatchId() + " by " + approver,
                    clientIp
            );
        }
        return getPayoutBatch(batch.getBatchId());
    }

    /**
     * Executes a payout batch through a discovered {@link PayoutGatewayProvider} SPI guarded by all
     * 4 {@link PayoutRiskGuard} checks with strict {@code idempotencyKey} deduplication.
     */
    public V183PayoutModels.ExecutePayoutBatchResponse executePayoutBatch(
            String batchId,
            V183PayoutModels.ExecutePayoutBatchRequest request,
            UserAccountView actor,
            String clientIp) {
        synchronized (executionLock) {
            V18Models.PayoutBatchRecord batch = getPayoutBatch(batchId);
            String requestedIdem = (request != null && request.getIdempotencyKey() != null
                    && !request.getIdempotencyKey().trim().isEmpty())
                    ? request.getIdempotencyKey().trim()
                    : null;
            String effectiveIdemKey = requestedIdem != null
                    ? requestedIdem
                    : (batch.getIdempotencyKey() != null && !batch.getIdempotencyKey().trim().isEmpty()
                    ? batch.getIdempotencyKey().trim()
                    : ("IDEM-" + batch.getBatchId()));

            // Guard 4 (Idempotency): replay on already-PAID batch returns existing result without double payout
            if (V18Models.PAYOUT_STATUS_PAID.equalsIgnoreCase(batch.getStatus())) {
                return buildIdempotentReplayResponse(batch);
            }
            Optional<String> existingByIdem = walletRepository.findBatchIdByIdempotencyKey(effectiveIdemKey);
            if (existingByIdem.isPresent() && !batch.getBatchId().equals(existingByIdem.get())) {
                V18Models.PayoutBatchRecord existingBatch = getPayoutBatch(existingByIdem.get());
                if (V18Models.PAYOUT_STATUS_PAID.equalsIgnoreCase(existingBatch.getStatus())) {
                    return buildIdempotentReplayResponse(existingBatch);
                }
                throw new PayoutException(
                        HttpStatus.CONFLICT,
                        "DUPLICATE_IDEMPOTENCY_KEY",
                        "Idempotency key '" + effectiveIdemKey + "' is already bound to batch " + existingBatch.getBatchId()
                );
            }

            String gatewayId = (request != null && request.getGatewayId() != null && !request.getGatewayId().trim().isEmpty())
                    ? request.getGatewayId().trim()
                    : (batch.getGatewayId() != null && !batch.getGatewayId().trim().isEmpty()
                    ? batch.getGatewayId().trim()
                    : ManualOfflinePayoutGateway.GATEWAY_ID);
            PayoutGatewayProvider provider = gatewayRegistry.getOrThrow(gatewayId);
            String executor = resolveActorName(
                    request != null ? request.getExecutedBy() : null,
                    actor,
                    "admin"
            );
            String confirmToken = request != null ? request.getSingleAdminConfirmToken() : null;

            List<V18Models.PayoutBatchRecord> workspaceBatches = listPayoutBatches(batch.getWorkspaceId());

            // Guards 1, 2, 3 enforced before moving status or invoking provider
            riskGuard.validateBeforeExecution(batch, provider, executor, confirmToken, workspaceBatches);

            List<String> transitions = new ArrayList<>();
            transitions.add(batch.getStatus());

            batch.setGatewayId(provider.getGatewayId());
            batch.setIdempotencyKey(effectiveIdemKey);
            batch.setStatus(V18Models.PAYOUT_STATUS_PROCESSING);
            batch.setFailureReason(null);
            if (request != null && request.getNotes() != null && !request.getNotes().trim().isEmpty()) {
                appendNote(batch, request.getNotes().trim());
            }
            stateStore.savePayoutBatch(batch);
            walletRepository.savePayoutBatchExtensions(batch);
            transitions.add(V18Models.PAYOUT_STATUS_PROCESSING);

            PayoutBatchExecutionContext execCtx = buildExecutionContext(batch, effectiveIdemKey, executor);
            PayoutDispatchResult dispatchResult;
            try {
                dispatchResult = provider.executeBatch(execCtx);
            } catch (RuntimeException ex) {
                LOGGER.warn("Payout gateway {} threw exception for batch {}: {}",
                        sanitizeLog(provider.getGatewayId()),
                        sanitizeLog(batch.getBatchId()),
                        sanitizeLog(ex.getMessage()));
                dispatchResult = PayoutDispatchResult.failed(
                        provider.getGatewayId(),
                        effectiveIdemKey,
                        "Gateway execution failed: " + ex.getMessage(),
                        null
                );
            }

            long now = System.currentTimeMillis();
            if (dispatchResult != null && dispatchResult.isSuccess()
                    && V18Models.PAYOUT_STATUS_PAID.equalsIgnoreCase(dispatchResult.getStatus())) {
                batch.setStatus(V18Models.PAYOUT_STATUS_PAID);
                batch.setPaidAt(Long.valueOf(now));
                batch.setPaidBy(executor);
                batch.setGatewayTxId(dispatchResult.getGatewayTxId());
                batch.setFailureReason(null);
                stateStore.savePayoutBatch(batch);
                walletRepository.savePayoutBatchExtensions(batch);
                walletRepository.markBatchWithdrawalsPaid(batch.getBatchId(), now, executor);
                transitions.add(V18Models.PAYOUT_STATUS_PAID);

                publishBatchPaidEvent(batch, now, executor);
                if (auditLogService != null) {
                    auditLogService.record(
                            batch.getWorkspaceId(),
                            actor,
                            "PAYOUT_BATCH_PAID",
                            "PAYOUT_BATCH",
                            batch.getBatchId(),
                            "Executed payout batch " + batch.getBatchId() + " via " + provider.getGatewayId()
                                    + " (tx=" + batch.getGatewayTxId()
                                    + ", total=CNY " + String.format(Locale.ROOT, "%.2f", batch.getTotalAmount()) + ")",
                            clientIp
                    );
                }
            } else if (dispatchResult != null && dispatchResult.isSuccess()
                    && V18Models.PAYOUT_STATUS_PROCESSING.equalsIgnoreCase(dispatchResult.getStatus())) {
                batch.setStatus(V18Models.PAYOUT_STATUS_PROCESSING);
                batch.setGatewayTxId(dispatchResult.getGatewayTxId());
                stateStore.savePayoutBatch(batch);
                walletRepository.savePayoutBatchExtensions(batch);
            } else {
                String reason = (dispatchResult != null && dispatchResult.getFailureReason() != null)
                        ? dispatchResult.getFailureReason()
                        : "Payout gateway reported failure";
                batch.setStatus(V18Models.PAYOUT_STATUS_FAILED);
                batch.setFailureReason(reason);
                stateStore.savePayoutBatch(batch);
                walletRepository.savePayoutBatchExtensions(batch);
                transitions.add(V18Models.PAYOUT_STATUS_FAILED);

                if (sseEventHub != null) {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("batchId", batch.getBatchId());
                    data.put("workspaceId", batch.getWorkspaceId());
                    data.put("gatewayId", provider.getGatewayId());
                    data.put("status", batch.getStatus());
                    data.put("failureReason", reason);
                    sseEventHub.publish(new ServerEventPayload(
                            null,
                            "PAYOUT_BATCH_FAILED",
                            now,
                            "Payout batch " + batch.getBatchId() + " FAILED on " + provider.getGatewayId(),
                            data
                    ));
                }
                if (auditLogService != null) {
                    auditLogService.record(
                            batch.getWorkspaceId(),
                            actor,
                            "PAYOUT_BATCH_FAILED",
                            "PAYOUT_BATCH",
                            batch.getBatchId(),
                            "Execution failed on " + provider.getGatewayId() + ": " + reason,
                            clientIp
                    );
                }
            }

            V18Models.PayoutBatchRecord fresh = getPayoutBatch(batch.getBatchId());
            V183PayoutModels.ExecutePayoutBatchResponse response = new V183PayoutModels.ExecutePayoutBatchResponse(fresh);
            response.setDispatchResult(dispatchResult);
            response.setDispatchMessage(dispatchResult != null ? dispatchResult.getMessage() : null);
            response.setIdempotentReplay(false);
            response.setStatusTransitions(transitions);
            return response;
        }
    }

    /**
     * Attaches an uploaded payment receipt screenshot ({@code receiptMediaId}) to a payout batch,
     * publishes {@code PAYOUT_RECEIPT_ATTACHED}, and writes an audit entry.
     */
    public V18Models.PayoutBatchRecord attachReceipt(
            String batchId,
            V183PayoutModels.AttachReceiptRequest request,
            UserAccountView actor,
            String clientIp) {
        if (request == null || request.getReceiptMediaId() == null || request.getReceiptMediaId().trim().isEmpty()) {
            throw new IllegalArgumentException("receiptMediaId must not be null or blank");
        }
        V18Models.PayoutBatchRecord batch = getPayoutBatch(batchId);
        String mediaId = request.getReceiptMediaId().trim();
        long now = System.currentTimeMillis();
        String uploader = resolveActorName(request.getUploadedBy(), actor, "admin");

        batch.setReceiptMediaId(mediaId);
        if (request.getNotes() != null && !request.getNotes().trim().isEmpty()) {
            appendNote(batch, request.getNotes().trim());
        }
        stateStore.savePayoutBatch(batch);
        walletRepository.savePayoutBatchExtensions(batch);

        if (sseEventHub != null) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("batchId", batch.getBatchId());
            data.put("workspaceId", batch.getWorkspaceId());
            data.put("receiptMediaId", mediaId);
            data.put("receiptMediaUrl", batch.getReceiptMediaUrl());
            data.put("uploadedBy", uploader);
            sseEventHub.publish(new ServerEventPayload(
                    null,
                    "PAYOUT_BATCH_RECEIPT_ATTACHED",
                    now,
                    "Attached payment receipt " + mediaId + " to payout batch " + batch.getBatchId(),
                    data
            ));
        }

        if (auditLogService != null) {
            auditLogService.record(
                    batch.getWorkspaceId(),
                    actor,
                    "PAYOUT_RECEIPT_ATTACHED",
                    "PAYOUT_BATCH",
                    batch.getBatchId(),
                    "Bound payment receipt media " + mediaId + " to batch " + batch.getBatchId(),
                    clientIp
            );
        }
        return getPayoutBatch(batch.getBatchId());
    }

    /**
     * Transitions a locked payout batch to {@code PAID}, persists audit timestamps, updates linked
     * withdrawals to {@code PAID}, and emits {@code PAYOUT_BATCH_PAID}.
     */
    public V18Models.PayoutBatchRecord markPayoutBatchPaid(
            String batchId,
            V18Models.MarkPayoutBatchPaidRequest request) {
        return markPayoutBatchPaid(batchId, request, null, null);
    }

    public V18Models.PayoutBatchRecord markPayoutBatchPaid(
            String batchId,
            V18Models.MarkPayoutBatchPaidRequest request,
            UserAccountView actor,
            String clientIp) {
        V18Models.PayoutBatchRecord batch = getPayoutBatch(batchId);
        long now = System.currentTimeMillis();
        String paidBy = resolveActorName(
                request != null ? request.getPaidBy() : null,
                actor,
                "admin"
        );
        batch.setStatus(V18Models.PAYOUT_STATUS_PAID);
        batch.setPaidAt(Long.valueOf(now));
        batch.setPaidBy(paidBy);
        if (batch.getGatewayId() == null || batch.getGatewayId().trim().isEmpty()) {
            batch.setGatewayId(ManualOfflinePayoutGateway.GATEWAY_ID);
        }
        if (batch.getIdempotencyKey() == null || batch.getIdempotencyKey().trim().isEmpty()) {
            batch.setIdempotencyKey("IDEM-" + batch.getBatchId());
        }
        if (request != null && request.getNotes() != null && !request.getNotes().trim().isEmpty()) {
            appendNote(batch, request.getNotes().trim());
        }
        stateStore.savePayoutBatch(batch);
        walletRepository.savePayoutBatchExtensions(batch);
        walletRepository.markBatchWithdrawalsPaid(batch.getBatchId(), now, paidBy);

        publishBatchPaidEvent(batch, now, paidBy);
        if (auditLogService != null) {
            auditLogService.record(
                    batch.getWorkspaceId(),
                    actor,
                    "PAYOUT_BATCH_PAID",
                    "PAYOUT_BATCH",
                    batch.getBatchId(),
                    "Marked payout batch " + batch.getBatchId() + " PAID by " + paidBy,
                    clientIp
            );
        }
        return getPayoutBatch(batch.getBatchId());
    }

    /**
     * Pure read-only UTF-8 BOM CSV disbursement export for a frozen payout batch using default
     * {@code STANDARD} template.
     */
    public byte[] exportPayoutBatchCsv(String batchId) {
        return exportPayoutBatchCsv(batchId, V183PayoutModels.CSV_TEMPLATE_STANDARD);
    }

    /**
     * Pure read-only UTF-8 BOM CSV disbursement export supporting 3 financial templates:
     * {@code STANDARD}, {@code CAMPUS_HR}, and {@code ALIPAY_BATCH}, with CSV formula-injection
     * neutralization on every text cell.
     */
    public byte[] exportPayoutBatchCsv(String batchId, String template) {
        String normalizedTemplate = V183PayoutModels.normalizeCsvTemplate(template);
        V18Models.PayoutBatchRecord batch = getPayoutBatch(batchId);
        Map<String, V183PayoutModels.WorkerPayoutProfileRecord> profiles =
                walletRepository.listPayoutProfilesByParticipant(batch.getWorkspaceId());

        if (V183PayoutModels.CSV_TEMPLATE_CAMPUS_HR.equals(normalizedTemplate)) {
            return buildCampusHrCsv(batch, profiles);
        }
        if (V183PayoutModels.CSV_TEMPLATE_ALIPAY_BATCH.equals(normalizedTemplate)) {
            return buildAlipayBatchCsv(batch, profiles);
        }
        return buildStandardCsv(batch);
    }

    // -------------------------------------------------------------------------
    // CSV Template Builders (UTF-8 BOM + Formula Injection Neutralization)
    // -------------------------------------------------------------------------

    private byte[] buildStandardCsv(V18Models.PayoutBatchRecord batch) {
        String createdAtIso = batch.getCreatedAt() > 0L
                ? ISO_UTC.format(Instant.ofEpochMilli(batch.getCreatedAt()))
                : "";
        String paidAtIso = (batch.getPaidAt() != null && batch.getPaidAt().longValue() > 0L)
                ? ISO_UTC.format(Instant.ofEpochMilli(batch.getPaidAt().longValue()))
                : "";

        StringBuilder sb = new StringBuilder(512);
        sb.append('\uFEFF');
        sb.append("batch_id,status,participant_id,display_name,worker_tier,")
                .append("approved_submissions,task_ids,total_reward_cny,created_at,paid_at,")
                .append("payout_method,account_masked,gateway_id,gateway_tx_id\r\n");

        if (batch.getItems() != null) {
            for (V18Models.PayoutBatchItem item : batch.getItems()) {
                if (item == null) {
                    continue;
                }
                String taskIdsJoined = item.getTaskIds() == null ? "" : String.join(";", item.getTaskIds());
                double reward = Double.isFinite(item.getTotalReward()) ? item.getTotalReward() : 0.0;
                sb.append(csvCell(batch.getBatchId())).append(',')
                        .append(csvCell(batch.getStatus())).append(',')
                        .append(csvCell(item.getParticipantId())).append(',')
                        .append(csvCell(item.getDisplayName())).append(',')
                        .append(csvCell(item.getWorkerTier())).append(',')
                        .append(Math.max(0, item.getApprovedCount())).append(',')
                        .append(csvCell(taskIdsJoined)).append(',')
                        .append(String.format(Locale.ROOT, "%.2f", reward)).append(',')
                        .append(csvCell(createdAtIso)).append(',')
                        .append(csvCell(paidAtIso)).append(',')
                        .append(csvCell(item.getPayoutMethod())).append(',')
                        .append(csvCell(item.getAccountMasked())).append(',')
                        .append(csvCell(batch.getGatewayId())).append(',')
                        .append(csvCell(batch.getGatewayTxId())).append("\r\n");
            }
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private byte[] buildCampusHrCsv(
            V18Models.PayoutBatchRecord batch,
            Map<String, V183PayoutModels.WorkerPayoutProfileRecord> profiles) {
        StringBuilder sb = new StringBuilder(512);
        sb.append('\uFEFF');
        sb.append("序号,批次编号,参与者ID,姓名,收款人户名,学号/工号或收款账号,学院/银行单位,收款方式,通过提交数,关联任务,应发劳务费(元),审批人,发放状态,备注\r\n");

        int rowNum = 1;
        if (batch.getItems() != null) {
            for (V18Models.PayoutBatchItem item : batch.getItems()) {
                if (item == null) {
                    continue;
                }
                V183PayoutModels.WorkerPayoutProfileRecord prof = profiles.get(item.getParticipantId());
                String decryptedAccount = decryptAccountForAdminExport(prof);
                String accountName = (prof != null && prof.getAccountName() != null && !prof.getAccountName().trim().isEmpty())
                        ? prof.getAccountName().trim()
                        : item.getDisplayName();
                String unit = prof != null ? prof.getBankOrSchoolUnit() : "";
                String method = prof != null ? prof.getPayoutMethod() : "";
                String taskIdsJoined = item.getTaskIds() == null ? "" : String.join(";", item.getTaskIds());
                double reward = Double.isFinite(item.getTotalReward()) ? item.getTotalReward() : 0.0;

                sb.append(rowNum++).append(',')
                        .append(csvCell(batch.getBatchId())).append(',')
                        .append(csvCell(item.getParticipantId())).append(',')
                        .append(csvCell(item.getDisplayName())).append(',')
                        .append(csvCell(accountName)).append(',')
                        .append(csvCell(decryptedAccount)).append(',')
                        .append(csvCell(unit)).append(',')
                        .append(csvCell(method)).append(',')
                        .append(Math.max(0, item.getApprovedCount())).append(',')
                        .append(csvCell(taskIdsJoined)).append(',')
                        .append(String.format(Locale.ROOT, "%.2f", reward)).append(',')
                        .append(csvCell(batch.getApprovedBy())).append(',')
                        .append(csvCell(batch.getStatus())).append(',')
                        .append(csvCell(batch.getNotes())).append("\r\n");
            }
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private byte[] buildAlipayBatchCsv(
            V18Models.PayoutBatchRecord batch,
            Map<String, V183PayoutModels.WorkerPayoutProfileRecord> profiles) {
        StringBuilder sb = new StringBuilder(512);
        sb.append('\uFEFF');
        sb.append("批次号,商户流水号(out_biz_no),收款方支付宝账号,收款方真实姓名,付款金额(元),备注\r\n");

        String baseBizNo = (batch.getIdempotencyKey() != null && !batch.getIdempotencyKey().trim().isEmpty())
                ? batch.getIdempotencyKey().trim()
                : batch.getBatchId();
        int idx = 1;
        if (batch.getItems() != null) {
            for (V18Models.PayoutBatchItem item : batch.getItems()) {
                if (item == null) {
                    continue;
                }
                V183PayoutModels.WorkerPayoutProfileRecord prof = profiles.get(item.getParticipantId());
                String alipayAccount = decryptAccountForAdminExport(prof);
                String realName = (prof != null && prof.getAccountName() != null && !prof.getAccountName().trim().isEmpty())
                        ? prof.getAccountName().trim()
                        : item.getDisplayName();
                double reward = Double.isFinite(item.getTotalReward()) ? item.getTotalReward() : 0.0;
                String outBizNo = baseBizNo + "-" + String.format(Locale.ROOT, "%03d", idx++);
                String remark = "CrowdOS科研众包劳务费-" + batch.getBatchId();

                sb.append(csvCell(batch.getBatchId())).append(',')
                        .append(csvCell(outBizNo)).append(',')
                        .append(csvCell(alipayAccount)).append(',')
                        .append(csvCell(realName)).append(',')
                        .append(String.format(Locale.ROOT, "%.2f", reward)).append(',')
                        .append(csvCell(remark)).append("\r\n");
            }
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    // -------------------------------------------------------------------------
    // Internal Helpers
    // -------------------------------------------------------------------------

    private V18Models.PayoutBatchRecord createBatchFromWithdrawals(
            V18Models.CreatePayoutBatchRequest request,
            List<String> withdrawalIds,
            String gatewayId) {
        String resolvedWs = request.getWorkspaceId();
        List<V183PayoutModels.WithdrawalRequestView> selected = new ArrayList<>();
        for (String reqId : withdrawalIds) {
            V183PayoutModels.WithdrawalRequestView w = walletRepository.findWithdrawalRequest(reqId)
                    .orElseThrow(() -> new NoSuchElementException("Withdrawal request not found: " + reqId));
            if (!V183PayoutModels.WITHDRAWAL_PENDING.equalsIgnoreCase(w.getStatus())) {
                throw new IllegalArgumentException(
                        "Withdrawal request " + reqId + " is not PENDING (status=" + w.getStatus() + ")"
                );
            }
            if (!LiveCrowdServiceImpl.matchesWorkspace(w.getWorkspaceId(), resolvedWs)) {
                throw new IllegalArgumentException(
                        "Withdrawal request " + reqId + " belongs to workspace " + w.getWorkspaceId()
                );
            }
            selected.add(w);
        }
        if (selected.isEmpty()) {
            throw new IllegalArgumentException("当前工作空间没有可冻结的未结算已通过提交");
        }

        long now = System.currentTimeMillis();
        String batchId = "PAY-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        String createdBy = (request.getCreatedBy() != null && !request.getCreatedBy().trim().isEmpty())
                ? request.getCreatedBy().trim()
                : "admin";
        String title = (request.getTitle() != null && !request.getTitle().trim().isEmpty())
                ? request.getTitle().trim()
                : ("Withdrawal Settlement " + batchId);

        Map<String, V18Models.PayoutBatchItem> byParticipant = new LinkedHashMap<>();
        double grandTotal = 0.0;
        for (V183PayoutModels.WithdrawalRequestView w : selected) {
            String pid = w.getParticipantId();
            V18Models.PayoutBatchItem item = byParticipant.get(pid);
            if (item == null) {
                item = new V18Models.PayoutBatchItem();
                item.setParticipantId(pid);
                item.setDisplayName(resolveParticipantName(pid));
                item.setWorkerTier(resolveParticipantTier(pid));
                item.setApprovedCount(0);
                item.setTaskIds(new ArrayList<>());
                item.setSubmissionIds(new ArrayList<>());
                item.setTotalReward(0.0);
                byParticipant.put(pid, item);
            }
            item.setApprovedCount(item.getApprovedCount() + 1);
            item.setTotalReward(round2(item.getTotalReward() + Math.max(0.0, w.getAmountCny())));
            grandTotal = round2(grandTotal + Math.max(0.0, w.getAmountCny()));
        }

        V18Models.PayoutBatchRecord batch = new V18Models.PayoutBatchRecord();
        batch.setBatchId(batchId);
        batch.setWorkspaceId(resolvedWs);
        batch.setTitle(title);
        batch.setNotes(request.getNotes());
        batch.setStatus(V18Models.PAYOUT_STATUS_LOCKED);
        batch.setCreatedBy(createdBy);
        batch.setCreatedAt(now);
        batch.setWorkerCount(byParticipant.size());
        batch.setSubmissionCount(selected.size());
        batch.setTotalAmount(grandTotal);
        batch.setItems(new ArrayList<>(byParticipant.values()));
        batch.setGatewayId(gatewayId);
        batch.setIdempotencyKey("IDEM-" + batchId);

        stateStore.savePayoutBatch(batch);
        walletRepository.savePayoutBatchExtensions(batch);

        for (V183PayoutModels.WithdrawalRequestView w : selected) {
            w.setStatus(V183PayoutModels.WITHDRAWAL_BATCHED);
            w.setPayoutBatchId(batchId);
            walletRepository.saveWithdrawalRequest(w);
        }

        if (sseEventHub != null) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("batchId", batch.getBatchId());
            data.put("workspaceId", batch.getWorkspaceId());
            data.put("status", batch.getStatus());
            data.put("workerCount", Integer.valueOf(batch.getWorkerCount()));
            data.put("submissionCount", Integer.valueOf(batch.getSubmissionCount()));
            data.put("totalAmount", Double.valueOf(batch.getTotalAmount()));
            data.put("createdBy", batch.getCreatedBy());
            sseEventHub.publish(new ServerEventPayload(
                    null,
                    "PAYOUT_BATCH_CREATED",
                    now,
                    "Created locked payout batch " + batch.getBatchId() + " from "
                            + selected.size() + " withdrawal request(s)",
                    data
            ));
        }
        return batch;
    }

    private V18Models.PayoutBatchRecord hydrateBatch(
            V18Models.PayoutBatchRecord raw,
            Map<String, V183PayoutModels.WorkerPayoutProfileRecord> profiles) {
        V18Models.PayoutBatchRecord copy = new V18Models.PayoutBatchRecord(raw);
        walletRepository.hydratePayoutBatchExtensions(copy);
        if (copy.getGatewayId() == null || copy.getGatewayId().trim().isEmpty()) {
            copy.setGatewayId(ManualOfflinePayoutGateway.GATEWAY_ID);
        }
        if (copy.getIdempotencyKey() == null || copy.getIdempotencyKey().trim().isEmpty()) {
            copy.setIdempotencyKey("IDEM-" + copy.getBatchId());
        }

        List<V183PayoutModels.WithdrawalRequestView> linked =
                walletRepository.listWithdrawalsByBatchId(copy.getBatchId());
        List<String> linkedIds = new ArrayList<>(linked.size());
        for (V183PayoutModels.WithdrawalRequestView w : linked) {
            linkedIds.add(w.getRequestId());
        }
        copy.setWithdrawalRequestIds(linkedIds);

        if (copy.getItems() != null && profiles != null) {
            for (V18Models.PayoutBatchItem item : copy.getItems()) {
                if (item == null || item.getParticipantId() == null) {
                    continue;
                }
                V183PayoutModels.WorkerPayoutProfileRecord prof = profiles.get(item.getParticipantId());
                if (prof != null) {
                    item.setPayoutMethod(prof.getPayoutMethod());
                    item.setAccountName(prof.getAccountName());
                    item.setAccountMasked(prof.getAccountMasked());
                    item.setBankOrSchoolUnit(prof.getBankOrSchoolUnit());
                    item.setQrMediaId(prof.getQrMediaId());
                }
            }
        }
        return copy;
    }

    private PayoutBatchExecutionContext buildExecutionContext(
            V18Models.PayoutBatchRecord batch,
            String idempotencyKey,
            String executor) {
        Map<String, V183PayoutModels.WorkerPayoutProfileRecord> profiles =
                walletRepository.listPayoutProfilesByParticipant(batch.getWorkspaceId());
        List<PayoutBatchExecutionContext.ExecutionItem> items = new ArrayList<>();
        if (batch.getItems() != null) {
            for (V18Models.PayoutBatchItem item : batch.getItems()) {
                if (item == null) {
                    continue;
                }
                V183PayoutModels.WorkerPayoutProfileRecord prof = profiles.get(item.getParticipantId());
                String plaintext = decryptAccountForAdminExport(prof);
                items.add(new PayoutBatchExecutionContext.ExecutionItem(
                        item.getParticipantId(),
                        item.getDisplayName(),
                        item.getTotalReward(),
                        prof != null ? prof.getPayoutMethod() : null,
                        prof != null ? prof.getAccountName() : item.getDisplayName(),
                        plaintext,
                        prof != null ? prof.getAccountMasked() : null,
                        prof != null ? prof.getBankOrSchoolUnit() : null
                ));
            }
        }
        return new PayoutBatchExecutionContext(
                batch.getBatchId(),
                batch.getWorkspaceId(),
                idempotencyKey,
                batch.getTotalAmount(),
                batch.getCreatedBy(),
                batch.getApprovedBy(),
                executor,
                batch.getNotes(),
                items
        );
    }

    private V183PayoutModels.ExecutePayoutBatchResponse buildIdempotentReplayResponse(
            V18Models.PayoutBatchRecord paidBatch) {
        V183PayoutModels.ExecutePayoutBatchResponse response =
                new V183PayoutModels.ExecutePayoutBatchResponse(paidBatch);
        PayoutDispatchResult replayResult = PayoutDispatchResult.paid(
                paidBatch.getGatewayId(),
                paidBatch.getIdempotencyKey(),
                paidBatch.getGatewayTxId(),
                "Idempotent replay: returning existing PAID disbursement without double payout",
                Collections.singletonMap("idempotentReplay", Boolean.TRUE)
        );
        response.setDispatchResult(replayResult);
        response.setDispatchMessage(replayResult.getMessage());
        response.setIdempotentReplay(true);
        response.setStatusTransitions(Arrays.asList(paidBatch.getStatus()));
        return response;
    }

    private void publishBatchPaidEvent(V18Models.PayoutBatchRecord batch, long now, String paidBy) {
        if (sseEventHub == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("batchId", batch.getBatchId());
        data.put("workspaceId", batch.getWorkspaceId());
        data.put("status", batch.getStatus());
        data.put("paidAt", batch.getPaidAt());
        data.put("paidBy", paidBy);
        data.put("gatewayId", batch.getGatewayId());
        data.put("gatewayTxId", batch.getGatewayTxId());
        data.put("idempotencyKey", batch.getIdempotencyKey());
        data.put("receiptMediaId", batch.getReceiptMediaId());
        data.put("receiptMediaUrl", batch.getReceiptMediaUrl());
        data.put("totalAmount", Double.valueOf(batch.getTotalAmount()));
        sseEventHub.publish(new ServerEventPayload(
                null,
                "PAYOUT_BATCH_PAID",
                now,
                "Disbursed payout batch " + batch.getBatchId() + " PAID by " + paidBy,
                data
        ));
    }

    private String decryptAccountForAdminExport(V183PayoutModels.WorkerPayoutProfileRecord prof) {
        if (prof == null) {
            return "";
        }
        if (prof.getAccountNumberEnc() != null && !prof.getAccountNumberEnc().trim().isEmpty()) {
            try {
                String plain = cryptoSupport.decrypt(prof.getAccountNumberEnc());
                return plain == null ? "" : plain;
            } catch (RuntimeException ex) {
                LOGGER.warn("Unable to decrypt payout profile account for participant {}; falling back to masked value",
                        sanitizeLog(prof.getParticipantId()));
            }
        }
        return prof.getAccountMasked() == null ? "" : prof.getAccountMasked();
    }

    private String resolveParticipantName(String participantId) {
        try {
            LiveParticipantView p = liveCrowdService.getParticipant(participantId);
            if (p != null && p.getName() != null && !p.getName().trim().isEmpty()) {
                return p.getName().trim();
            }
        } catch (RuntimeException ignored) {
            // Fallback below
        }
        return stateStore.findWorkerProfile(participantId)
                .map(wp -> wp.getDisplayName() != null ? wp.getDisplayName() : participantId)
                .orElse(participantId);
    }

    private String resolveParticipantTier(String participantId) {
        try {
            LiveParticipantView p = liveCrowdService.getParticipant(participantId);
            if (p != null && p.getWorkerTier() != null) {
                return p.getWorkerTier();
            }
        } catch (RuntimeException ignored) {
            // Fallback below
        }
        return V16Models.WorkerTier.TRAINEE.name();
    }

    private static List<String> sanitizeIds(List<String> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> clean = new LinkedHashSet<>();
        for (String id : ids) {
            if (id != null && !id.trim().isEmpty()) {
                clean.add(id.trim());
            }
        }
        return new ArrayList<>(clean);
    }

    private static String resolveActorName(String explicit, UserAccountView actor, String fallback) {
        if (explicit != null && !explicit.trim().isEmpty()) {
            return explicit.trim();
        }
        if (actor != null) {
            if (actor.getDisplayName() != null && !actor.getDisplayName().trim().isEmpty()) {
                return actor.getDisplayName().trim();
            }
            if (actor.getUsername() != null && !actor.getUsername().trim().isEmpty()) {
                return actor.getUsername().trim();
            }
        }
        return fallback;
    }

    private static void appendNote(V18Models.PayoutBatchRecord batch, String extraNote) {
        if (extraNote == null || extraNote.trim().isEmpty()) {
            return;
        }
        String clean = extraNote.trim();
        if (batch.getNotes() == null || batch.getNotes().trim().isEmpty()) {
            batch.setNotes(clean);
        } else if (!batch.getNotes().contains(clean)) {
            batch.setNotes(batch.getNotes().trim() + " | " + clean);
        }
    }

    private static String sanitizeLog(String raw) {
        if (raw == null) {
            return "";
        }
        String clean = raw.replace('\r', ' ').replace('\n', ' ').trim();
        return clean.length() <= 200 ? clean : clean.substring(0, 200);
    }

    private static double round2(double v) {
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        return Math.round(v * 100.0) / 100.0;
    }

    /**
     * Escapes a CSV cell according to RFC 4180 while neutralizing spreadsheet formula injection
     * payloads starting with {@code =}, {@code +}, {@code -}, {@code @}, tab, or carriage return.
     */
    public static String csvCell(String raw) {
        if (raw == null) {
            return "";
        }
        String safe = raw.replace('\r', ' ').replace('\n', ' ');
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t') {
                safe = "'" + safe;
            }
        }
        boolean needsQuote = safe.indexOf(',') >= 0
                || safe.indexOf('"') >= 0;
        if (!needsQuote) {
            return safe;
        }
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}
