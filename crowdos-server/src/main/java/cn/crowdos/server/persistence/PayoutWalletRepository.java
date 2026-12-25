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
package cn.crowdos.server.persistence;

import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V183PayoutModels;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.service.H2RuntimeDatabase;
import cn.crowdos.server.service.RuntimeStateStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Schema v9 persistence repository for Milestone 16 worker payout profiles
 * ({@code crowdos_worker_payout_profiles}), withdrawal requests
 * ({@code crowdos_withdrawal_requests}), and extended {@code crowdos_payout_batches}
 * metadata ({@code gateway_id}, {@code idempotency_key}, {@code approved_by},
 * {@code approved_at}, {@code receipt_media_id}, {@code gateway_tx_id}, {@code failure_reason}).
 *
 * <p>Uses {@link JdbcConnectionManager} + {@link JdbcHelper} when H2 or PostgreSQL mode is active,
 * and gracefully falls back to synchronized in-memory maps when {@code storageType} is
 * {@code MEMORY} or {@code JSON}.</p>
 */
@Repository
public class PayoutWalletRepository {

    private final RuntimeStateStore stateStore;
    private final JdbcConnectionManager explicitConnectionManager;

    private final Map<String, V183PayoutModels.WorkerPayoutProfileRecord> memoryProfiles = new LinkedHashMap<>();
    private final Map<String, V183PayoutModels.WithdrawalRequestView> memoryWithdrawals = new LinkedHashMap<>();
    private final Map<String, BatchExtensionRow> memoryBatchExtensions = new LinkedHashMap<>();

    @Autowired
    public PayoutWalletRepository(ObjectProvider<RuntimeStateStore> stateStoreProvider) {
        this.stateStore = stateStoreProvider == null ? null : stateStoreProvider.getIfAvailable();
        this.explicitConnectionManager = null;
    }

    public PayoutWalletRepository(RuntimeStateStore stateStore) {
        this.stateStore = stateStore;
        this.explicitConnectionManager = null;
    }

    public PayoutWalletRepository(JdbcConnectionManager connectionManager) {
        this.stateStore = null;
        this.explicitConnectionManager = connectionManager;
    }

    private JdbcConnectionManager resolveConnectionManager() {
        if (explicitConnectionManager != null) {
            return explicitConnectionManager;
        }
        if (stateStore != null && stateStore.isDatabaseMode()) {
            H2RuntimeDatabase db = stateStore.getH2Database();
            if (db != null) {
                return db.getConnectionManager();
            }
        }
        return null;
    }

    // -------------------------------------------------------------------------
    // crowdos_worker_payout_profiles
    // -------------------------------------------------------------------------

    public synchronized void savePayoutProfile(V183PayoutModels.WorkerPayoutProfileRecord profile) {
        if (profile == null || profile.getParticipantId() == null || profile.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("WorkerPayoutProfileRecord with non-blank participantId is required");
        }
        String participantId = JdbcHelper.trimToMax(profile.getParticipantId(), 64);
        String workspaceId = JdbcHelper.trimToMax(profile.getWorkspaceId(), 64);
        if (workspaceId == null) {
            workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        }
        String payoutMethod = JdbcHelper.trimToMax(profile.getPayoutMethod(), 32);
        if (payoutMethod == null) {
            payoutMethod = V183PayoutModels.METHOD_ALIPAY;
        } else {
            payoutMethod = payoutMethod.toUpperCase(Locale.ROOT);
        }
        String accountName = JdbcHelper.trimToMax(profile.getAccountName(), 255);
        String accountNumberEnc = profile.getAccountNumberEnc();
        String accountMasked = JdbcHelper.trimToMax(profile.getAccountMasked(), 128);
        String bankOrSchoolUnit = JdbcHelper.trimToMax(profile.getBankOrSchoolUnit(), 255);
        String qrMediaId = JdbcHelper.trimToMax(profile.getQrMediaId(), 64);
        long updatedAt = profile.getUpdatedAt() > 0L ? profile.getUpdatedAt() : System.currentTimeMillis();

        JdbcConnectionManager cm = resolveConnectionManager();
        if (cm == null) {
            V183PayoutModels.WorkerPayoutProfileRecord copy = new V183PayoutModels.WorkerPayoutProfileRecord();
            copy.setParticipantId(participantId);
            copy.setWorkspaceId(workspaceId);
            copy.setPayoutMethod(payoutMethod);
            copy.setAccountName(accountName);
            copy.setAccountNumberEnc(accountNumberEnc);
            copy.setAccountMasked(accountMasked);
            copy.setBankOrSchoolUnit(bankOrSchoolUnit);
            copy.setQrMediaId(qrMediaId);
            copy.setUpdatedAt(updatedAt);
            memoryProfiles.put(participantId, copy);
            return;
        }

        boolean pg = cm.isPostgresDialect();
        try (Connection conn = cm.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_worker_payout_profiles "
                            + "SET workspace_id = ?, payout_method = ?, account_name = ?, "
                            + "account_number_enc = ?, account_masked = ?, bank_or_school_unit = ?, "
                            + "qr_media_id = ?, updated_at = ? "
                            + "WHERE participant_id = ?")) {
                ps.setString(1, workspaceId);
                ps.setString(2, payoutMethod);
                JdbcHelper.setNullableString(ps, 3, accountName);
                JdbcHelper.setNullableClob(ps, 4, accountNumberEnc, pg);
                JdbcHelper.setNullableString(ps, 5, accountMasked);
                JdbcHelper.setNullableString(ps, 6, bankOrSchoolUnit);
                JdbcHelper.setNullableString(ps, 7, qrMediaId);
                ps.setLong(8, updatedAt);
                ps.setString(9, participantId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_worker_payout_profiles "
                                + "(participant_id, workspace_id, payout_method, account_name, "
                                + "account_number_enc, account_masked, bank_or_school_unit, "
                                + "qr_media_id, updated_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, participantId);
                    ps.setString(2, workspaceId);
                    ps.setString(3, payoutMethod);
                    JdbcHelper.setNullableString(ps, 4, accountName);
                    JdbcHelper.setNullableClob(ps, 5, accountNumberEnc, pg);
                    JdbcHelper.setNullableString(ps, 6, accountMasked);
                    JdbcHelper.setNullableString(ps, 7, bankOrSchoolUnit);
                    JdbcHelper.setNullableString(ps, 8, qrMediaId);
                    ps.setLong(9, updatedAt);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save worker payout profile: " + ex.getMessage(), ex);
        }
    }

    public synchronized Optional<V183PayoutModels.WorkerPayoutProfileRecord> findPayoutProfile(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = participantId.trim();
        JdbcConnectionManager cm = resolveConnectionManager();
        if (cm == null) {
            V183PayoutModels.WorkerPayoutProfileRecord found = memoryProfiles.get(trimmed);
            return found == null ? Optional.empty() : Optional.of(new V183PayoutModels.WorkerPayoutProfileRecord(found));
        }

        try (Connection conn = cm.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT participant_id, workspace_id, payout_method, account_name, "
                             + "account_number_enc, account_masked, bank_or_school_unit, "
                             + "qr_media_id, updated_at "
                             + "FROM crowdos_worker_payout_profiles WHERE participant_id = ?")) {
            ps.setString(1, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapPayoutProfile(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find worker payout profile: " + ex.getMessage(), ex);
        }
    }

    public synchronized Map<String, V183PayoutModels.WorkerPayoutProfileRecord> listPayoutProfilesByParticipant(
            String workspaceId) {
        String cleanWs = JdbcHelper.trimToMax(workspaceId, 64);
        boolean filterWs = cleanWs != null && !"all".equalsIgnoreCase(cleanWs) && !"*".equals(cleanWs);
        Map<String, V183PayoutModels.WorkerPayoutProfileRecord> map = new LinkedHashMap<>();

        JdbcConnectionManager cm = resolveConnectionManager();
        if (cm == null) {
            for (V183PayoutModels.WorkerPayoutProfileRecord r : memoryProfiles.values()) {
                if (filterWs && !cleanWs.equals(r.getWorkspaceId())) {
                    continue;
                }
                map.put(r.getParticipantId(), new V183PayoutModels.WorkerPayoutProfileRecord(r));
            }
            return map;
        }

        String sql = filterWs
                ? "SELECT participant_id, workspace_id, payout_method, account_name, "
                        + "account_number_enc, account_masked, bank_or_school_unit, "
                        + "qr_media_id, updated_at "
                        + "FROM crowdos_worker_payout_profiles WHERE workspace_id = ?"
                : "SELECT participant_id, workspace_id, payout_method, account_name, "
                        + "account_number_enc, account_masked, bank_or_school_unit, "
                        + "qr_media_id, updated_at "
                        + "FROM crowdos_worker_payout_profiles";
        try (Connection conn = cm.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (filterWs) {
                ps.setString(1, cleanWs);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    V183PayoutModels.WorkerPayoutProfileRecord rec = mapPayoutProfile(rs);
                    map.put(rec.getParticipantId(), rec);
                }
            }
            return map;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list worker payout profiles: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // crowdos_withdrawal_requests
    // -------------------------------------------------------------------------

    public synchronized void saveWithdrawalRequest(V183PayoutModels.WithdrawalRequestView req) {
        if (req == null || req.getRequestId() == null || req.getRequestId().trim().isEmpty()) {
            throw new IllegalArgumentException("WithdrawalRequestView with non-blank requestId is required");
        }
        String requestId = JdbcHelper.trimToMax(req.getRequestId(), 64);
        String workspaceId = JdbcHelper.trimToMax(req.getWorkspaceId(), 64);
        if (workspaceId == null) {
            workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        }
        String participantId = JdbcHelper.trimToMax(req.getParticipantId(), 64);
        if (participantId == null) {
            throw new IllegalArgumentException("participantId must not be blank");
        }
        double amountCny = JdbcHelper.safeFinite(req.getAmountCny(), 0.0);
        String status = V183PayoutModels.normalizeWithdrawalStatus(req.getStatus());
        String payoutBatchId = JdbcHelper.trimToMax(req.getPayoutBatchId(), 64);
        String note = JdbcHelper.trimToMax(req.getNote(), 1024);
        long createdAt = req.getCreatedAt() > 0L ? req.getCreatedAt() : System.currentTimeMillis();
        Long processedAt = req.getProcessedAt();
        String processedBy = JdbcHelper.trimToMax(req.getProcessedBy(), 128);

        JdbcConnectionManager cm = resolveConnectionManager();
        if (cm == null) {
            V183PayoutModels.WithdrawalRequestView copy = new V183PayoutModels.WithdrawalRequestView(req);
            copy.setRequestId(requestId);
            copy.setWorkspaceId(workspaceId);
            copy.setParticipantId(participantId);
            copy.setAmountCny(amountCny);
            copy.setStatus(status);
            copy.setPayoutBatchId(payoutBatchId);
            copy.setNote(note);
            copy.setCreatedAt(createdAt);
            copy.setProcessedAt(processedAt);
            copy.setProcessedBy(processedBy);
            memoryWithdrawals.put(requestId, copy);
            return;
        }

        try (Connection conn = cm.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_withdrawal_requests "
                            + "SET workspace_id = ?, participant_id = ?, amount_cny = ?, status = ?, "
                            + "payout_batch_id = ?, note = ?, created_at = ?, processed_at = ?, processed_by = ? "
                            + "WHERE request_id = ?")) {
                ps.setString(1, workspaceId);
                ps.setString(2, participantId);
                ps.setDouble(3, amountCny);
                ps.setString(4, status);
                JdbcHelper.setNullableString(ps, 5, payoutBatchId);
                JdbcHelper.setNullableString(ps, 6, note);
                ps.setLong(7, createdAt);
                JdbcHelper.setNullableLong(ps, 8, processedAt);
                JdbcHelper.setNullableString(ps, 9, processedBy);
                ps.setString(10, requestId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_withdrawal_requests "
                                + "(request_id, workspace_id, participant_id, amount_cny, status, "
                                + "payout_batch_id, note, created_at, processed_at, processed_by) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, requestId);
                    ps.setString(2, workspaceId);
                    ps.setString(3, participantId);
                    ps.setDouble(4, amountCny);
                    ps.setString(5, status);
                    JdbcHelper.setNullableString(ps, 6, payoutBatchId);
                    JdbcHelper.setNullableString(ps, 7, note);
                    ps.setLong(8, createdAt);
                    JdbcHelper.setNullableLong(ps, 9, processedAt);
                    JdbcHelper.setNullableString(ps, 10, processedBy);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save withdrawal request " + requestId + ": " + ex.getMessage(), ex);
        }
    }

    public synchronized Optional<V183PayoutModels.WithdrawalRequestView> findWithdrawalRequest(String requestId) {
        if (requestId == null || requestId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = requestId.trim();
        JdbcConnectionManager cm = resolveConnectionManager();
        if (cm == null) {
            V183PayoutModels.WithdrawalRequestView found = memoryWithdrawals.get(trimmed);
            return found == null ? Optional.empty() : Optional.of(new V183PayoutModels.WithdrawalRequestView(found));
        }

        try (Connection conn = cm.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT request_id, workspace_id, participant_id, amount_cny, status, "
                             + "payout_batch_id, note, created_at, processed_at, processed_by "
                             + "FROM crowdos_withdrawal_requests WHERE request_id = ?")) {
            ps.setString(1, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapWithdrawal(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find withdrawal request: " + ex.getMessage(), ex);
        }
    }

    public synchronized List<V183PayoutModels.WithdrawalRequestView> listWithdrawalRequests(
            String workspaceId,
            String participantId,
            String status) {
        String cleanWs = JdbcHelper.trimToMax(workspaceId, 64);
        boolean filterWs = cleanWs != null && !"all".equalsIgnoreCase(cleanWs) && !"*".equals(cleanWs);
        String cleanPid = JdbcHelper.trimToMax(participantId, 64);
        String cleanStatus = JdbcHelper.trimToMax(status, 32);
        if (cleanStatus != null) {
            cleanStatus = cleanStatus.toUpperCase(Locale.ROOT);
        }

        JdbcConnectionManager cm = resolveConnectionManager();
        if (cm == null) {
            List<V183PayoutModels.WithdrawalRequestView> out = new ArrayList<>();
            for (V183PayoutModels.WithdrawalRequestView w : memoryWithdrawals.values()) {
                if (filterWs && !cleanWs.equals(w.getWorkspaceId())) {
                    continue;
                }
                if (cleanPid != null && !cleanPid.equals(w.getParticipantId())) {
                    continue;
                }
                if (cleanStatus != null && !cleanStatus.equalsIgnoreCase(w.getStatus())) {
                    continue;
                }
                out.add(new V183PayoutModels.WithdrawalRequestView(w));
            }
            out.sort((a, b) -> {
                int cmp = Long.compare(b.getCreatedAt(), a.getCreatedAt());
                if (cmp != 0) {
                    return cmp;
                }
                String ia = a.getRequestId() == null ? "" : a.getRequestId();
                String ib = b.getRequestId() == null ? "" : b.getRequestId();
                return ib.compareTo(ia);
            });
            return out;
        }

        StringBuilder sql = new StringBuilder(
                "SELECT request_id, workspace_id, participant_id, amount_cny, status, "
                        + "payout_batch_id, note, created_at, processed_at, processed_by "
                        + "FROM crowdos_withdrawal_requests WHERE 1=1"
        );
        List<String> params = new ArrayList<>();
        if (filterWs) {
            sql.append(" AND workspace_id = ?");
            params.add(cleanWs);
        }
        if (cleanPid != null) {
            sql.append(" AND participant_id = ?");
            params.add(cleanPid);
        }
        if (cleanStatus != null) {
            sql.append(" AND status = ?");
            params.add(cleanStatus);
        }
        sql.append(" ORDER BY created_at DESC, request_id DESC");

        List<V183PayoutModels.WithdrawalRequestView> list = new ArrayList<>();
        try (Connection conn = cm.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapWithdrawal(rs));
                }
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list withdrawal requests: " + ex.getMessage(), ex);
        }
    }

    public synchronized List<V183PayoutModels.WithdrawalRequestView> listWithdrawalsByBatchId(String batchId) {
        String cleanBatchId = JdbcHelper.trimToMax(batchId, 64);
        if (cleanBatchId == null) {
            return new ArrayList<>();
        }
        JdbcConnectionManager cm = resolveConnectionManager();
        if (cm == null) {
            List<V183PayoutModels.WithdrawalRequestView> out = new ArrayList<>();
            for (V183PayoutModels.WithdrawalRequestView w : memoryWithdrawals.values()) {
                if (cleanBatchId.equals(w.getPayoutBatchId())) {
                    out.add(new V183PayoutModels.WithdrawalRequestView(w));
                }
            }
            return out;
        }

        List<V183PayoutModels.WithdrawalRequestView> list = new ArrayList<>();
        try (Connection conn = cm.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT request_id, workspace_id, participant_id, amount_cny, status, "
                             + "payout_batch_id, note, created_at, processed_at, processed_by "
                             + "FROM crowdos_withdrawal_requests WHERE payout_batch_id = ? "
                             + "ORDER BY created_at ASC, request_id ASC")) {
            ps.setString(1, cleanBatchId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapWithdrawal(rs));
                }
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list withdrawals for batch " + cleanBatchId + ": " + ex.getMessage(), ex);
        }
    }

    public synchronized int markBatchWithdrawalsPaid(String batchId, long processedAt, String processedBy) {
        String cleanBatchId = JdbcHelper.trimToMax(batchId, 64);
        if (cleanBatchId == null) {
            return 0;
        }
        String cleanActor = JdbcHelper.trimToMax(processedBy, 128);
        JdbcConnectionManager cm = resolveConnectionManager();
        if (cm == null) {
            int count = 0;
            for (V183PayoutModels.WithdrawalRequestView w : memoryWithdrawals.values()) {
                if (cleanBatchId.equals(w.getPayoutBatchId())
                        && !V183PayoutModels.WITHDRAWAL_REJECTED.equalsIgnoreCase(w.getStatus())) {
                    w.setStatus(V183PayoutModels.WITHDRAWAL_PAID);
                    w.setProcessedAt(Long.valueOf(processedAt));
                    w.setProcessedBy(cleanActor);
                    count++;
                }
            }
            return count;
        }

        try (Connection conn = cm.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_withdrawal_requests "
                             + "SET status = ?, processed_at = ?, processed_by = ? "
                             + "WHERE payout_batch_id = ? AND status <> ?")) {
            ps.setString(1, V183PayoutModels.WITHDRAWAL_PAID);
            ps.setLong(2, processedAt);
            JdbcHelper.setNullableString(ps, 3, cleanActor);
            ps.setString(4, cleanBatchId);
            ps.setString(5, V183PayoutModels.WITHDRAWAL_REJECTED);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to mark batch withdrawals PAID: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // crowdos_payout_batches Schema v9 extension columns
    // -------------------------------------------------------------------------

    public synchronized void savePayoutBatchExtensions(V18Models.PayoutBatchRecord batch) {
        if (batch == null || batch.getBatchId() == null || batch.getBatchId().trim().isEmpty()) {
            return;
        }
        String batchId = JdbcHelper.trimToMax(batch.getBatchId(), 64);
        String gatewayId = JdbcHelper.trimToMax(batch.getGatewayId(), 64);
        String idempotencyKey = JdbcHelper.trimToMax(batch.getIdempotencyKey(), 128);
        String approvedBy = JdbcHelper.trimToMax(batch.getApprovedBy(), 128);
        Long approvedAt = batch.getApprovedAt();
        String receiptMediaId = JdbcHelper.trimToMax(batch.getReceiptMediaId(), 64);
        String gatewayTxId = JdbcHelper.trimToMax(batch.getGatewayTxId(), 128);
        String failureReason = JdbcHelper.trimToMax(batch.getFailureReason(), 1024);

        JdbcConnectionManager cm = resolveConnectionManager();
        if (cm == null) {
            BatchExtensionRow row = new BatchExtensionRow();
            row.gatewayId = gatewayId;
            row.idempotencyKey = idempotencyKey;
            row.approvedBy = approvedBy;
            row.approvedAt = approvedAt;
            row.receiptMediaId = receiptMediaId;
            row.gatewayTxId = gatewayTxId;
            row.failureReason = failureReason;
            memoryBatchExtensions.put(batchId, row);
            return;
        }

        try (Connection conn = cm.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_payout_batches "
                             + "SET gateway_id = ?, idempotency_key = ?, approved_by = ?, approved_at = ?, "
                             + "receipt_media_id = ?, gateway_tx_id = ?, failure_reason = ? "
                             + "WHERE batch_id = ?")) {
            JdbcHelper.setNullableString(ps, 1, gatewayId);
            JdbcHelper.setNullableString(ps, 2, idempotencyKey);
            JdbcHelper.setNullableString(ps, 3, approvedBy);
            JdbcHelper.setNullableLong(ps, 4, approvedAt);
            JdbcHelper.setNullableString(ps, 5, receiptMediaId);
            JdbcHelper.setNullableString(ps, 6, gatewayTxId);
            JdbcHelper.setNullableString(ps, 7, failureReason);
            ps.setString(8, batchId);
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to save payout batch v9 extensions for " + batchId + ": " + ex.getMessage(), ex
            );
        }
    }

    public synchronized void hydratePayoutBatchExtensions(V18Models.PayoutBatchRecord batch) {
        if (batch == null || batch.getBatchId() == null || batch.getBatchId().trim().isEmpty()) {
            return;
        }
        String batchId = batch.getBatchId().trim();
        JdbcConnectionManager cm = resolveConnectionManager();
        if (cm == null) {
            BatchExtensionRow row = memoryBatchExtensions.get(batchId);
            if (row != null) {
                applyExtensionRow(batch, row);
            }
            return;
        }

        try (Connection conn = cm.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT gateway_id, idempotency_key, approved_by, approved_at, "
                             + "receipt_media_id, gateway_tx_id, failure_reason "
                             + "FROM crowdos_payout_batches WHERE batch_id = ?")) {
            ps.setString(1, batchId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BatchExtensionRow row = new BatchExtensionRow();
                    row.gatewayId = rs.getString("gateway_id");
                    row.idempotencyKey = rs.getString("idempotency_key");
                    row.approvedBy = rs.getString("approved_by");
                    row.approvedAt = JdbcHelper.readNullableLong(rs, "approved_at");
                    row.receiptMediaId = rs.getString("receipt_media_id");
                    row.gatewayTxId = rs.getString("gateway_tx_id");
                    row.failureReason = rs.getString("failure_reason");
                    applyExtensionRow(batch, row);
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to hydrate payout batch v9 extensions for " + batchId + ": " + ex.getMessage(), ex
            );
        }
    }

    public synchronized Optional<String> findBatchIdByIdempotencyKey(String idempotencyKey) {
        String cleanKey = JdbcHelper.trimToMax(idempotencyKey, 128);
        if (cleanKey == null) {
            return Optional.empty();
        }
        JdbcConnectionManager cm = resolveConnectionManager();
        if (cm == null) {
            for (Map.Entry<String, BatchExtensionRow> entry : memoryBatchExtensions.entrySet()) {
                if (entry.getValue() != null && cleanKey.equals(entry.getValue().idempotencyKey)) {
                    return Optional.of(entry.getKey());
                }
            }
            return Optional.empty();
        }

        try (Connection conn = cm.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT batch_id FROM crowdos_payout_batches WHERE idempotency_key = ?")) {
            ps.setString(1, cleanKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.ofNullable(rs.getString("batch_id"));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to look up batch by idempotency key: " + ex.getMessage(), ex);
        }
    }

    private static void applyExtensionRow(V18Models.PayoutBatchRecord batch, BatchExtensionRow row) {
        if (row.gatewayId != null) {
            batch.setGatewayId(row.gatewayId);
        }
        if (row.idempotencyKey != null) {
            batch.setIdempotencyKey(row.idempotencyKey);
        }
        if (row.approvedBy != null) {
            batch.setApprovedBy(row.approvedBy);
        }
        if (row.approvedAt != null) {
            batch.setApprovedAt(row.approvedAt);
        }
        if (row.receiptMediaId != null) {
            batch.setReceiptMediaId(row.receiptMediaId);
        }
        if (row.gatewayTxId != null) {
            batch.setGatewayTxId(row.gatewayTxId);
        }
        if (row.failureReason != null) {
            batch.setFailureReason(row.failureReason);
        }
    }

    private static V183PayoutModels.WorkerPayoutProfileRecord mapPayoutProfile(ResultSet rs) throws SQLException {
        V183PayoutModels.WorkerPayoutProfileRecord r = new V183PayoutModels.WorkerPayoutProfileRecord();
        r.setParticipantId(rs.getString("participant_id"));
        r.setWorkspaceId(rs.getString("workspace_id"));
        r.setPayoutMethod(rs.getString("payout_method"));
        r.setAccountName(rs.getString("account_name"));
        r.setAccountNumberEnc(rs.getString("account_number_enc"));
        r.setAccountMasked(rs.getString("account_masked"));
        r.setBankOrSchoolUnit(rs.getString("bank_or_school_unit"));
        r.setQrMediaId(rs.getString("qr_media_id"));
        r.setUpdatedAt(rs.getLong("updated_at"));
        return r;
    }

    private static V183PayoutModels.WithdrawalRequestView mapWithdrawal(ResultSet rs) throws SQLException {
        V183PayoutModels.WithdrawalRequestView w = new V183PayoutModels.WithdrawalRequestView();
        w.setRequestId(rs.getString("request_id"));
        w.setWorkspaceId(rs.getString("workspace_id"));
        w.setParticipantId(rs.getString("participant_id"));
        w.setAmountCny(rs.getDouble("amount_cny"));
        w.setStatus(rs.getString("status"));
        w.setPayoutBatchId(rs.getString("payout_batch_id"));
        w.setNote(rs.getString("note"));
        w.setCreatedAt(rs.getLong("created_at"));
        w.setProcessedAt(JdbcHelper.readNullableLong(rs, "processed_at"));
        w.setProcessedBy(rs.getString("processed_by"));
        return w;
    }

    private static final class BatchExtensionRow {
        String gatewayId;
        String idempotencyKey;
        String approvedBy;
        Long approvedAt;
        String receiptMediaId;
        String gatewayTxId;
        String failureReason;
    }
}
