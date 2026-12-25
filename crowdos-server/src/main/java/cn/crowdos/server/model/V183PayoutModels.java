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
package cn.crowdos.server.model;

import cn.crowdos.server.payout.spi.PayoutDispatchResult;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Shared DTO collection for CrowdOS v1.8.3 Milestone 16:
 * worker encrypted payout profiles, personal wallet &amp; earnings ledger,
 * withdrawal requests, pluggable {@code PayoutGatewayProvider} SPI metadata,
 * dual-approval, sandbox execution, and payment receipt binding.
 */
public final class V183PayoutModels {

    public static final String METHOD_ALIPAY = "ALIPAY";
    public static final String METHOD_WECHAT_QR = "WECHAT_QR";
    public static final String METHOD_BANK_CAMPUS = "BANK_CAMPUS";
    public static final String METHOD_CUSTOM = "CUSTOM";

    public static final String WITHDRAWAL_PENDING = "PENDING";
    public static final String WITHDRAWAL_BATCHED = "BATCHED";
    public static final String WITHDRAWAL_PAID = "PAID";
    public static final String WITHDRAWAL_REJECTED = "REJECTED";

    public static final String CSV_TEMPLATE_STANDARD = "STANDARD";
    public static final String CSV_TEMPLATE_CAMPUS_HR = "CAMPUS_HR";
    public static final String CSV_TEMPLATE_ALIPAY_BATCH = "ALIPAY_BATCH";

    private V183PayoutModels() {
    }

    public static String normalizePayoutMethod(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return METHOD_ALIPAY;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if (METHOD_ALIPAY.equals(upper)
                || METHOD_WECHAT_QR.equals(upper)
                || METHOD_BANK_CAMPUS.equals(upper)
                || METHOD_CUSTOM.equals(upper)) {
            return upper;
        }
        throw new IllegalArgumentException(
                "Unsupported payoutMethod '" + raw
                        + "'. Expected ALIPAY, WECHAT_QR, BANK_CAMPUS, or CUSTOM."
        );
    }

    public static String normalizeWithdrawalStatus(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return WITHDRAWAL_PENDING;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if (WITHDRAWAL_PENDING.equals(upper)
                || WITHDRAWAL_BATCHED.equals(upper)
                || WITHDRAWAL_PAID.equals(upper)
                || WITHDRAWAL_REJECTED.equals(upper)) {
            return upper;
        }
        return WITHDRAWAL_PENDING;
    }

    public static String normalizeCsvTemplate(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return CSV_TEMPLATE_STANDARD;
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if (CSV_TEMPLATE_STANDARD.equals(upper)
                || CSV_TEMPLATE_CAMPUS_HR.equals(upper)
                || CSV_TEMPLATE_ALIPAY_BATCH.equals(upper)) {
            return upper;
        }
        throw new IllegalArgumentException(
                "Unsupported payout CSV template '" + raw
                        + "'. Expected STANDARD, CAMPUS_HR, or ALIPAY_BATCH."
        );
    }

    public static String mediaUrlFor(String mediaId) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            return null;
        }
        return "/api/v1/media/" + mediaId.trim();
    }

    /**
     * Internal persisted record for {@code crowdos_worker_payout_profiles}.
     * Holds AES-256-GCM ciphertext in {@code accountNumberEnc}; never serialized directly to REST responses.
     */
    public static class WorkerPayoutProfileRecord {

        private String participantId;
        private String workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        private String payoutMethod = METHOD_ALIPAY;
        private String accountName;
        private String accountNumberEnc;
        private String accountMasked;
        private String bankOrSchoolUnit;
        private String qrMediaId;
        private long updatedAt;

        public WorkerPayoutProfileRecord() {
        }

        public WorkerPayoutProfileRecord(WorkerPayoutProfileRecord other) {
            if (other != null) {
                this.participantId = other.participantId;
                this.workspaceId = other.workspaceId;
                this.payoutMethod = other.payoutMethod;
                this.accountName = other.accountName;
                this.accountNumberEnc = other.accountNumberEnc;
                this.accountMasked = other.accountMasked;
                this.bankOrSchoolUnit = other.bankOrSchoolUnit;
                this.qrMediaId = other.qrMediaId;
                this.updatedAt = other.updatedAt;
            }
        }

        public String getParticipantId() {
            return participantId;
        }

        public void setParticipantId(String participantId) {
            this.participantId = participantId;
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = (workspaceId == null || workspaceId.trim().isEmpty())
                    ? V16Models.DEFAULT_WORKSPACE_ID
                    : workspaceId.trim();
        }

        public String getPayoutMethod() {
            return payoutMethod;
        }

        public void setPayoutMethod(String payoutMethod) {
            this.payoutMethod = (payoutMethod == null || payoutMethod.trim().isEmpty())
                    ? METHOD_ALIPAY
                    : payoutMethod.trim().toUpperCase(Locale.ROOT);
        }

        public String getAccountName() {
            return accountName;
        }

        public void setAccountName(String accountName) {
            this.accountName = accountName;
        }

        public String getAccountNumberEnc() {
            return accountNumberEnc;
        }

        public void setAccountNumberEnc(String accountNumberEnc) {
            this.accountNumberEnc = accountNumberEnc;
        }

        public String getAccountMasked() {
            return accountMasked;
        }

        public void setAccountMasked(String accountMasked) {
            this.accountMasked = accountMasked;
        }

        public String getBankOrSchoolUnit() {
            return bankOrSchoolUnit;
        }

        public void setBankOrSchoolUnit(String bankOrSchoolUnit) {
            this.bankOrSchoolUnit = bankOrSchoolUnit;
        }

        public String getQrMediaId() {
            return qrMediaId;
        }

        public void setQrMediaId(String qrMediaId) {
            this.qrMediaId = qrMediaId;
        }

        public long getUpdatedAt() {
            return updatedAt;
        }

        public void setUpdatedAt(long updatedAt) {
            this.updatedAt = updatedAt;
        }
    }

    /**
     * Request DTO for {@code PUT /api/v1/participants/{id}/payout-profile}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class UpdatePayoutProfileRequest {

        private String workspaceId;
        private String payoutMethod = METHOD_ALIPAY;
        private String accountName;
        private String accountNumber;
        private String bankOrSchoolUnit;
        private String qrMediaId;

        public UpdatePayoutProfileRequest() {
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = workspaceId;
        }

        public String getPayoutMethod() {
            return payoutMethod;
        }

        public void setPayoutMethod(String payoutMethod) {
            this.payoutMethod = payoutMethod;
        }

        public String getAccountName() {
            return accountName;
        }

        public void setAccountName(String accountName) {
            this.accountName = accountName;
        }

        public String getAccountNumber() {
            return accountNumber;
        }

        public void setAccountNumber(String accountNumber) {
            this.accountNumber = accountNumber;
        }

        public String getBankOrSchoolUnit() {
            return bankOrSchoolUnit;
        }

        public void setBankOrSchoolUnit(String bankOrSchoolUnit) {
            this.bankOrSchoolUnit = bankOrSchoolUnit;
        }

        public String getQrMediaId() {
            return qrMediaId;
        }

        public void setQrMediaId(String qrMediaId) {
            this.qrMediaId = qrMediaId;
        }
    }

    /**
     * Safe masked public view returned by {@code GET / PUT /api/v1/participants/{id}/payout-profile}.
     * Never exposes plaintext or encrypted account numbers.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WorkerPayoutProfileView {

        private String participantId;
        private String workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        private String payoutMethod = METHOD_ALIPAY;
        private String accountName;
        private String accountMasked;
        private boolean hasAccountNumber;
        private String bankOrSchoolUnit;
        private String qrMediaId;
        private String qrMediaUrl;
        private long updatedAt;
        private boolean configured;

        public WorkerPayoutProfileView() {
        }

        public static WorkerPayoutProfileView fromRecord(WorkerPayoutProfileRecord record) {
            WorkerPayoutProfileView view = new WorkerPayoutProfileView();
            if (record == null) {
                return view;
            }
            view.setParticipantId(record.getParticipantId());
            view.setWorkspaceId(record.getWorkspaceId());
            view.setPayoutMethod(record.getPayoutMethod());
            view.setAccountName(record.getAccountName());
            view.setAccountMasked(record.getAccountMasked());
            view.setHasAccountNumber(
                    record.getAccountNumberEnc() != null && !record.getAccountNumberEnc().trim().isEmpty()
            );
            view.setBankOrSchoolUnit(record.getBankOrSchoolUnit());
            view.setQrMediaId(record.getQrMediaId());
            view.setQrMediaUrl(mediaUrlFor(record.getQrMediaId()));
            view.setUpdatedAt(record.getUpdatedAt());
            view.setConfigured(
                    view.isHasAccountNumber()
                            || (record.getQrMediaId() != null && !record.getQrMediaId().trim().isEmpty())
                            || (record.getAccountName() != null && !record.getAccountName().trim().isEmpty())
            );
            return view;
        }

        public String getParticipantId() {
            return participantId;
        }

        public void setParticipantId(String participantId) {
            this.participantId = participantId;
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = workspaceId;
        }

        public String getPayoutMethod() {
            return payoutMethod;
        }

        public void setPayoutMethod(String payoutMethod) {
            this.payoutMethod = payoutMethod;
        }

        public String getAccountName() {
            return accountName;
        }

        public void setAccountName(String accountName) {
            this.accountName = accountName;
        }

        public String getAccountMasked() {
            return accountMasked;
        }

        public void setAccountMasked(String accountMasked) {
            this.accountMasked = accountMasked;
        }

        public boolean isHasAccountNumber() {
            return hasAccountNumber;
        }

        public void setHasAccountNumber(boolean hasAccountNumber) {
            this.hasAccountNumber = hasAccountNumber;
        }

        public String getBankOrSchoolUnit() {
            return bankOrSchoolUnit;
        }

        public void setBankOrSchoolUnit(String bankOrSchoolUnit) {
            this.bankOrSchoolUnit = bankOrSchoolUnit;
        }

        public String getQrMediaId() {
            return qrMediaId;
        }

        public void setQrMediaId(String qrMediaId) {
            this.qrMediaId = qrMediaId;
        }

        public String getQrMediaUrl() {
            return qrMediaUrl;
        }

        public void setQrMediaUrl(String qrMediaUrl) {
            this.qrMediaUrl = qrMediaUrl;
        }

        public long getUpdatedAt() {
            return updatedAt;
        }

        public void setUpdatedAt(long updatedAt) {
            this.updatedAt = updatedAt;
        }

        public boolean isConfigured() {
            return configured;
        }

        public void setConfigured(boolean configured) {
            this.configured = configured;
        }
    }

    /**
     * Single line item in a worker's wallet earnings &amp; payout ledger.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WalletLedgerItem {

        private String entryId;
        private String type;
        private String status;
        private double amountCny;
        private String taskId;
        private String taskTitle;
        private String submissionId;
        private String payoutBatchId;
        private String gatewayId;
        private String gatewayTxId;
        private String receiptMediaId;
        private String receiptMediaUrl;
        private String note;
        private long timestamp;

        public WalletLedgerItem() {
        }

        public String getEntryId() {
            return entryId;
        }

        public void setEntryId(String entryId) {
            this.entryId = entryId;
        }

        public String getType() {
            return type;
        }

        public void setType(String type) {
            this.type = type;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public double getAmountCny() {
            return amountCny;
        }

        public void setAmountCny(double amountCny) {
            this.amountCny = Double.isFinite(amountCny) ? amountCny : 0.0;
        }

        public String getTaskId() {
            return taskId;
        }

        public void setTaskId(String taskId) {
            this.taskId = taskId;
        }

        public String getTaskTitle() {
            return taskTitle;
        }

        public void setTaskTitle(String taskTitle) {
            this.taskTitle = taskTitle;
        }

        public String getSubmissionId() {
            return submissionId;
        }

        public void setSubmissionId(String submissionId) {
            this.submissionId = submissionId;
        }

        public String getPayoutBatchId() {
            return payoutBatchId;
        }

        public void setPayoutBatchId(String payoutBatchId) {
            this.payoutBatchId = payoutBatchId;
        }

        public String getGatewayId() {
            return gatewayId;
        }

        public void setGatewayId(String gatewayId) {
            this.gatewayId = gatewayId;
        }

        public String getGatewayTxId() {
            return gatewayTxId;
        }

        public void setGatewayTxId(String gatewayTxId) {
            this.gatewayTxId = gatewayTxId;
        }

        public String getReceiptMediaId() {
            return receiptMediaId;
        }

        public void setReceiptMediaId(String receiptMediaId) {
            this.receiptMediaId = receiptMediaId;
            this.receiptMediaUrl = mediaUrlFor(receiptMediaId);
        }

        public String getReceiptMediaUrl() {
            return receiptMediaUrl;
        }

        public void setReceiptMediaUrl(String receiptMediaUrl) {
            this.receiptMediaUrl = receiptMediaUrl;
        }

        public String getNote() {
            return note;
        }

        public void setNote(String note) {
            this.note = note;
        }

        public long getTimestamp() {
            return timestamp;
        }

        public void setTimestamp(long timestamp) {
            this.timestamp = timestamp;
        }
    }

    /**
     * Persisted withdrawal request row from {@code crowdos_withdrawal_requests} enriched with
     * masked payout profile details and payment receipt URL for UI display.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WithdrawalRequestView {

        private String requestId;
        private String workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        private String participantId;
        private String participantName;
        private String displayName;
        private double amountCny;
        private String status = WITHDRAWAL_PENDING;
        private String payoutBatchId;
        private String note;
        private long createdAt;
        private Long processedAt;
        private String processedBy;
        private String receiptMediaId;
        private String receiptMediaUrl;
        private String payoutMethod;
        private String accountName;
        private String accountMasked;
        private String qrMediaId;
        private String qrMediaUrl;

        public WithdrawalRequestView() {
        }

        public WithdrawalRequestView(WithdrawalRequestView other) {
            if (other != null) {
                this.requestId = other.requestId;
                this.workspaceId = other.workspaceId;
                this.participantId = other.participantId;
                this.participantName = other.participantName;
                this.displayName = other.displayName;
                this.amountCny = other.amountCny;
                this.status = other.status;
                this.payoutBatchId = other.payoutBatchId;
                this.note = other.note;
                this.createdAt = other.createdAt;
                this.processedAt = other.processedAt;
                this.processedBy = other.processedBy;
                this.receiptMediaId = other.receiptMediaId;
                this.receiptMediaUrl = other.receiptMediaUrl;
                this.payoutMethod = other.payoutMethod;
                this.accountName = other.accountName;
                this.accountMasked = other.accountMasked;
                this.qrMediaId = other.qrMediaId;
                this.qrMediaUrl = other.qrMediaUrl;
            }
        }

        public String getRequestId() {
            return requestId;
        }

        public void setRequestId(String requestId) {
            this.requestId = requestId;
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = (workspaceId == null || workspaceId.trim().isEmpty())
                    ? V16Models.DEFAULT_WORKSPACE_ID
                    : workspaceId.trim();
        }

        public String getParticipantId() {
            return participantId;
        }

        public void setParticipantId(String participantId) {
            this.participantId = participantId;
        }

        public String getParticipantName() {
            return participantName;
        }

        public void setParticipantName(String participantName) {
            this.participantName = participantName;
            if (this.displayName == null) {
                this.displayName = participantName;
            }
        }

        public String getDisplayName() {
            return displayName;
        }

        public void setDisplayName(String displayName) {
            this.displayName = displayName;
            if (this.participantName == null) {
                this.participantName = displayName;
            }
        }

        public double getAmountCny() {
            return amountCny;
        }

        public void setAmountCny(double amountCny) {
            this.amountCny = Double.isFinite(amountCny) ? amountCny : 0.0;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = normalizeWithdrawalStatus(status);
        }

        public String getPayoutBatchId() {
            return payoutBatchId;
        }

        public void setPayoutBatchId(String payoutBatchId) {
            this.payoutBatchId = payoutBatchId;
        }

        public String getNote() {
            return note;
        }

        public void setNote(String note) {
            this.note = note;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long createdAt) {
            this.createdAt = createdAt;
        }

        public Long getProcessedAt() {
            return processedAt;
        }

        public void setProcessedAt(Long processedAt) {
            this.processedAt = processedAt;
        }

        public String getProcessedBy() {
            return processedBy;
        }

        public void setProcessedBy(String processedBy) {
            this.processedBy = processedBy;
        }

        public String getReceiptMediaId() {
            return receiptMediaId;
        }

        public void setReceiptMediaId(String receiptMediaId) {
            this.receiptMediaId = receiptMediaId;
            this.receiptMediaUrl = mediaUrlFor(receiptMediaId);
        }

        public String getReceiptMediaUrl() {
            return receiptMediaUrl;
        }

        public void setReceiptMediaUrl(String receiptMediaUrl) {
            this.receiptMediaUrl = receiptMediaUrl;
        }

        public String getPayoutMethod() {
            return payoutMethod;
        }

        public void setPayoutMethod(String payoutMethod) {
            this.payoutMethod = payoutMethod;
        }

        public String getAccountName() {
            return accountName;
        }

        public void setAccountName(String accountName) {
            this.accountName = accountName;
        }

        public String getAccountMasked() {
            return accountMasked;
        }

        public void setAccountMasked(String accountMasked) {
            this.accountMasked = accountMasked;
        }

        public String getQrMediaId() {
            return qrMediaId;
        }

        public void setQrMediaId(String qrMediaId) {
            this.qrMediaId = qrMediaId;
            this.qrMediaUrl = mediaUrlFor(qrMediaId);
        }

        public String getQrMediaUrl() {
            return qrMediaUrl;
        }

        public void setQrMediaUrl(String qrMediaUrl) {
            this.qrMediaUrl = qrMediaUrl;
        }
    }

    /**
     * Aggregated personal worker wallet snapshot returned by {@code GET /api/v1/participants/{id}/wallet}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WorkerWalletView {

        private String participantId;
        private String workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        private String displayName;
        private double frozenPendingReviewCny;
        private double availableBalanceCny;
        private double batchedPendingPayoutCny;
        private double pendingWithdrawalCny;
        private double paidTotalCny;
        private double totalEarnedCny;
        private WorkerPayoutProfileView payoutProfile;
        private List<WalletLedgerItem> ledger = new ArrayList<>();
        private List<WithdrawalRequestView> withdrawals = new ArrayList<>();
        private long generatedAt;

        public WorkerWalletView() {
        }

        public String getParticipantId() {
            return participantId;
        }

        public void setParticipantId(String participantId) {
            this.participantId = participantId;
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = workspaceId;
        }

        public String getDisplayName() {
            return displayName;
        }

        public void setDisplayName(String displayName) {
            this.displayName = displayName;
        }

        public double getFrozenPendingReviewCny() {
            return frozenPendingReviewCny;
        }

        public void setFrozenPendingReviewCny(double frozenPendingReviewCny) {
            this.frozenPendingReviewCny = Double.isFinite(frozenPendingReviewCny) ? frozenPendingReviewCny : 0.0;
        }

        public double getAvailableBalanceCny() {
            return availableBalanceCny;
        }

        public void setAvailableBalanceCny(double availableBalanceCny) {
            this.availableBalanceCny = Double.isFinite(availableBalanceCny) ? availableBalanceCny : 0.0;
        }

        public double getBatchedPendingPayoutCny() {
            return batchedPendingPayoutCny;
        }

        public void setBatchedPendingPayoutCny(double batchedPendingPayoutCny) {
            this.batchedPendingPayoutCny = Double.isFinite(batchedPendingPayoutCny) ? batchedPendingPayoutCny : 0.0;
        }

        public double getPendingWithdrawalCny() {
            return pendingWithdrawalCny;
        }

        public void setPendingWithdrawalCny(double pendingWithdrawalCny) {
            this.pendingWithdrawalCny = Double.isFinite(pendingWithdrawalCny) ? pendingWithdrawalCny : 0.0;
        }

        public double getPaidTotalCny() {
            return paidTotalCny;
        }

        public void setPaidTotalCny(double paidTotalCny) {
            this.paidTotalCny = Double.isFinite(paidTotalCny) ? paidTotalCny : 0.0;
        }

        public double getTotalEarnedCny() {
            return totalEarnedCny;
        }

        public void setTotalEarnedCny(double totalEarnedCny) {
            this.totalEarnedCny = Double.isFinite(totalEarnedCny) ? totalEarnedCny : 0.0;
        }

        public WorkerPayoutProfileView getPayoutProfile() {
            return payoutProfile;
        }

        public void setPayoutProfile(WorkerPayoutProfileView payoutProfile) {
            this.payoutProfile = payoutProfile;
        }

        public List<WalletLedgerItem> getLedger() {
            return ledger;
        }

        public void setLedger(List<WalletLedgerItem> ledger) {
            this.ledger = ledger == null ? new ArrayList<>() : new ArrayList<>(ledger);
        }

        public List<WithdrawalRequestView> getWithdrawals() {
            return withdrawals;
        }

        public void setWithdrawals(List<WithdrawalRequestView> withdrawals) {
            this.withdrawals = withdrawals == null ? new ArrayList<>() : new ArrayList<>(withdrawals);
        }

        public long getGeneratedAt() {
            return generatedAt;
        }

        public void setGeneratedAt(long generatedAt) {
            this.generatedAt = generatedAt;
        }
    }

    /**
     * Request DTO for {@code POST /api/v1/withdrawals}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CreateWithdrawalRequest {

        private String workspaceId;
        private String participantId;
        private Double amountCny;
        private String note;

        public CreateWithdrawalRequest() {
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = workspaceId;
        }

        public String getParticipantId() {
            return participantId;
        }

        public void setParticipantId(String participantId) {
            this.participantId = participantId;
        }

        public Double getAmountCny() {
            return amountCny;
        }

        public void setAmountCny(Double amountCny) {
            this.amountCny = amountCny;
        }

        public String getNote() {
            return note;
        }

        public void setNote(String note) {
            this.note = note;
        }
    }

    /**
     * Request DTO for {@code POST /api/v1/withdrawals/{id}/reject}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class RejectWithdrawalRequest {

        private String reason;
        private String note;
        @JsonAlias({"rejectedBy", "processedBy"})
        private String processedBy;

        public RejectWithdrawalRequest() {
        }

        public String getReason() {
            return reason;
        }

        public void setReason(String reason) {
            this.reason = reason;
        }

        public String getNote() {
            return note;
        }

        public void setNote(String note) {
            this.note = note;
        }

        public String getProcessedBy() {
            return processedBy;
        }

        public void setProcessedBy(String processedBy) {
            this.processedBy = processedBy;
        }

        public String getRejectedBy() {
            return processedBy;
        }

        public void setRejectedBy(String rejectedBy) {
            this.processedBy = rejectedBy;
        }
    }

    /**
     * Nested capabilities DTO inside {@link PayoutGatewayView}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PayoutGatewayCapabilitiesView {

        private double singleLimitCny;
        private double dailyLimitCny;
        private boolean requiresRbac;
        private boolean requiresDualApproval;
        private boolean supportsAsyncQuery;
        private List<String> supportedMethods = Arrays.asList(
                METHOD_ALIPAY, METHOD_WECHAT_QR, METHOD_BANK_CAMPUS, METHOD_CUSTOM
        );

        public PayoutGatewayCapabilitiesView() {
        }

        public double getSingleLimitCny() {
            return singleLimitCny;
        }

        public void setSingleLimitCny(double singleLimitCny) {
            this.singleLimitCny = singleLimitCny;
        }

        public double getDailyLimitCny() {
            return dailyLimitCny;
        }

        public void setDailyLimitCny(double dailyLimitCny) {
            this.dailyLimitCny = dailyLimitCny;
        }

        public boolean isRequiresRbac() {
            return requiresRbac;
        }

        public void setRequiresRbac(boolean requiresRbac) {
            this.requiresRbac = requiresRbac;
        }

        public boolean isRequiresDualApproval() {
            return requiresDualApproval;
        }

        public void setRequiresDualApproval(boolean requiresDualApproval) {
            this.requiresDualApproval = requiresDualApproval;
        }

        public boolean isSupportsAsyncQuery() {
            return supportsAsyncQuery;
        }

        public void setSupportsAsyncQuery(boolean supportsAsyncQuery) {
            this.supportsAsyncQuery = supportsAsyncQuery;
        }

        public List<String> getSupportedMethods() {
            return supportedMethods;
        }

        public void setSupportedMethods(List<String> supportedMethods) {
            this.supportedMethods = supportedMethods == null
                    ? new ArrayList<>()
                    : new ArrayList<>(supportedMethods);
        }
    }

    /**
     * Read-only view of the active 4-guard {@code PayoutRiskGuard} runtime policy.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PayoutRiskConfigView {

        private boolean authEnabled;
        private double singleLimitCny;
        private double dailyLimitCny;
        private boolean requireDualApproval;
        private double todayDisbursedCny;
        private double remainingDailyLimitCny;

        public PayoutRiskConfigView() {
        }

        public boolean isAuthEnabled() {
            return authEnabled;
        }

        public void setAuthEnabled(boolean authEnabled) {
            this.authEnabled = authEnabled;
        }

        public double getSingleLimitCny() {
            return singleLimitCny;
        }

        public void setSingleLimitCny(double singleLimitCny) {
            this.singleLimitCny = singleLimitCny;
        }

        public double getDailyLimitCny() {
            return dailyLimitCny;
        }

        public void setDailyLimitCny(double dailyLimitCny) {
            this.dailyLimitCny = dailyLimitCny;
        }

        public boolean isRequireDualApproval() {
            return requireDualApproval;
        }

        public void setRequireDualApproval(boolean requireDualApproval) {
            this.requireDualApproval = requireDualApproval;
        }

        public double getTodayDisbursedCny() {
            return todayDisbursedCny;
        }

        public void setTodayDisbursedCny(double todayDisbursedCny) {
            this.todayDisbursedCny = todayDisbursedCny;
        }

        public double getRemainingDailyLimitCny() {
            return remainingDailyLimitCny;
        }

        public void setRemainingDailyLimitCny(double remainingDailyLimitCny) {
            this.remainingDailyLimitCny = remainingDailyLimitCny;
        }
    }

    /**
     * Read-only view of a discovered SPI {@code PayoutGatewayProvider} returned by
     * {@code GET /api/v1/payout-gateways}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PayoutGatewayView {

        private String gatewayId;
        private String displayName;
        private boolean liveMoney;
        private boolean configured;
        private String description;
        private PayoutGatewayCapabilitiesView capabilities = new PayoutGatewayCapabilitiesView();
        private PayoutRiskConfigView riskConfig;
        private double singleLimitCny;
        private double dailyLimitCny;
        private boolean requiresRbac;
        private boolean requiresDualApproval;
        private boolean supportsAsyncCallback;

        public PayoutGatewayView() {
        }

        public String getGatewayId() {
            return gatewayId;
        }

        public void setGatewayId(String gatewayId) {
            this.gatewayId = gatewayId;
        }

        public String getDisplayName() {
            return displayName;
        }

        public void setDisplayName(String displayName) {
            this.displayName = displayName;
        }

        public boolean isLiveMoney() {
            return liveMoney;
        }

        public void setLiveMoney(boolean liveMoney) {
            this.liveMoney = liveMoney;
        }

        public boolean isConfigured() {
            return configured;
        }

        public void setConfigured(boolean configured) {
            this.configured = configured;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public PayoutGatewayCapabilitiesView getCapabilities() {
            return capabilities;
        }

        public void setCapabilities(PayoutGatewayCapabilitiesView capabilities) {
            this.capabilities = capabilities != null ? capabilities : new PayoutGatewayCapabilitiesView();
        }

        public PayoutRiskConfigView getRiskConfig() {
            return riskConfig;
        }

        public void setRiskConfig(PayoutRiskConfigView riskConfig) {
            this.riskConfig = riskConfig;
        }

        public double getSingleLimitCny() {
            return singleLimitCny;
        }

        public void setSingleLimitCny(double singleLimitCny) {
            this.singleLimitCny = singleLimitCny;
        }

        public double getDailyLimitCny() {
            return dailyLimitCny;
        }

        public void setDailyLimitCny(double dailyLimitCny) {
            this.dailyLimitCny = dailyLimitCny;
        }

        public boolean isRequiresRbac() {
            return requiresRbac;
        }

        public void setRequiresRbac(boolean requiresRbac) {
            this.requiresRbac = requiresRbac;
        }

        public boolean isRequiresDualApproval() {
            return requiresDualApproval;
        }

        public void setRequiresDualApproval(boolean requiresDualApproval) {
            this.requiresDualApproval = requiresDualApproval;
        }

        public boolean isSupportsAsyncCallback() {
            return supportsAsyncCallback;
        }

        public void setSupportsAsyncCallback(boolean supportsAsyncCallback) {
            this.supportsAsyncCallback = supportsAsyncCallback;
        }
    }

    /**
     * Request DTO for {@code POST /api/v1/payout-batches/{batchId}/approve}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ApprovePayoutBatchRequest {

        private String approvedBy;
        private String note;
        @JsonAlias({"confirmationCode", "singleAdminConfirmToken"})
        private String singleAdminConfirmToken;

        public ApprovePayoutBatchRequest() {
        }

        public String getApprovedBy() {
            return approvedBy;
        }

        public void setApprovedBy(String approvedBy) {
            this.approvedBy = approvedBy;
        }

        public String getNote() {
            return note;
        }

        public void setNote(String note) {
            this.note = note;
        }

        public String getSingleAdminConfirmToken() {
            return singleAdminConfirmToken;
        }

        public void setSingleAdminConfirmToken(String singleAdminConfirmToken) {
            this.singleAdminConfirmToken = singleAdminConfirmToken;
        }

        public String getConfirmationCode() {
            return singleAdminConfirmToken;
        }

        public void setConfirmationCode(String confirmationCode) {
            this.singleAdminConfirmToken = confirmationCode;
        }
    }

    /**
     * Request DTO for {@code POST /api/v1/payout-batches/{batchId}/execute}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ExecutePayoutBatchRequest {

        private String gatewayId;
        private String idempotencyKey;
        private String executedBy;
        @JsonAlias({"confirmationCode", "singleAdminConfirmToken"})
        private String singleAdminConfirmToken;
        @JsonAlias({"note", "notes"})
        private String notes;

        public ExecutePayoutBatchRequest() {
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

        public String getExecutedBy() {
            return executedBy;
        }

        public void setExecutedBy(String executedBy) {
            this.executedBy = executedBy;
        }

        public String getSingleAdminConfirmToken() {
            return singleAdminConfirmToken;
        }

        public void setSingleAdminConfirmToken(String singleAdminConfirmToken) {
            this.singleAdminConfirmToken = singleAdminConfirmToken;
        }

        public String getConfirmationCode() {
            return singleAdminConfirmToken;
        }

        public void setConfirmationCode(String confirmationCode) {
            this.singleAdminConfirmToken = confirmationCode;
        }

        public String getNotes() {
            return notes;
        }

        public void setNotes(String notes) {
            this.notes = notes;
        }

        public String getNote() {
            return notes;
        }

        public void setNote(String note) {
            this.notes = note;
        }
    }

    /**
     * Response DTO returned by {@code POST /api/v1/payout-batches/{batchId}/execute}.
     * Extends {@link V18Models.PayoutBatchRecord} so callers can read batch fields directly at
     * top level as well as {@code batch}, {@code dispatchResult}, {@code dispatchMessage},
     * {@code idempotentReplay}, and {@code statusTransitions}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ExecutePayoutBatchResponse extends V18Models.PayoutBatchRecord {

        private V18Models.PayoutBatchRecord batch;
        private PayoutDispatchResult dispatchResult;
        private String dispatchMessage;
        private boolean idempotentReplay;
        private List<String> statusTransitions = new ArrayList<>();

        public ExecutePayoutBatchResponse() {
        }

        public ExecutePayoutBatchResponse(V18Models.PayoutBatchRecord batchRecord) {
            super(batchRecord);
            this.batch = batchRecord == null ? null : new V18Models.PayoutBatchRecord(batchRecord);
        }

        public V18Models.PayoutBatchRecord getBatch() {
            return batch;
        }

        public void setBatch(V18Models.PayoutBatchRecord batch) {
            this.batch = batch == null ? null : new V18Models.PayoutBatchRecord(batch);
        }

        public PayoutDispatchResult getDispatchResult() {
            return dispatchResult;
        }

        public void setDispatchResult(PayoutDispatchResult dispatchResult) {
            this.dispatchResult = dispatchResult;
            if (dispatchResult != null && this.dispatchMessage == null) {
                this.dispatchMessage = dispatchResult.getMessage();
            }
        }

        public String getDispatchMessage() {
            return dispatchMessage;
        }

        public void setDispatchMessage(String dispatchMessage) {
            this.dispatchMessage = dispatchMessage;
        }

        public boolean isIdempotentReplay() {
            return idempotentReplay;
        }

        public void setIdempotentReplay(boolean idempotentReplay) {
            this.idempotentReplay = idempotentReplay;
        }

        public List<String> getStatusTransitions() {
            return statusTransitions;
        }

        public void setStatusTransitions(List<String> statusTransitions) {
            this.statusTransitions = statusTransitions == null
                    ? new ArrayList<>()
                    : new ArrayList<>(statusTransitions);
        }
    }

    /**
     * Request DTO for {@code POST /api/v1/payout-batches/{batchId}/receipt}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AttachReceiptRequest {

        private String receiptMediaId;
        @JsonAlias({"note", "notes"})
        private String notes;
        private String uploadedBy;

        public AttachReceiptRequest() {
        }

        public String getReceiptMediaId() {
            return receiptMediaId;
        }

        public void setReceiptMediaId(String receiptMediaId) {
            this.receiptMediaId = receiptMediaId;
        }

        public String getNotes() {
            return notes;
        }

        public void setNotes(String notes) {
            this.notes = notes;
        }

        public String getNote() {
            return notes;
        }

        public void setNote(String note) {
            this.notes = note;
        }

        public String getUploadedBy() {
            return uploadedBy;
        }

        public void setUploadedBy(String uploadedBy) {
            this.uploadedBy = uploadedBy;
        }
    }
}
