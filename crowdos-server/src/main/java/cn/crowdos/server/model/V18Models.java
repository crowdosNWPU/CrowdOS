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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Shared DTO collection for CrowdOS v1.8.0 Field-to-Dataset capabilities:
 * <ul>
 *   <li>2D normalized bounding-box annotations ({@link AnnotationBox},
 *       {@link SaveAnnotationsRequest});</li>
 *   <li>Dual-review &amp; worker appeal resolution ({@link SubmitAppealRequest},
 *       {@link ResolveAppealRequest});</li>
 *   <li>Auditable worker payout batches ({@link PayoutBatchItem}, {@link PayoutBatchRecord},
 *       {@link CreatePayoutBatchRequest}, {@link MarkPayoutBatchPaidRequest}).</li>
 * </ul>
 */
public final class V18Models {

    public static final String APPEAL_NONE = "NONE";
    public static final String APPEAL_PENDING = "PENDING";
    public static final String APPEAL_UPHELD = "UPHELD";
    public static final String APPEAL_DENIED = "DENIED";

    public static final String PAYOUT_STATUS_LOCKED = "LOCKED";
    public static final String PAYOUT_STATUS_APPROVED_FOR_PAYOUT = "APPROVED_FOR_PAYOUT";
    public static final String PAYOUT_STATUS_PROCESSING = "PROCESSING";
    public static final String PAYOUT_STATUS_PAID = "PAID";
    public static final String PAYOUT_STATUS_FAILED = "FAILED";

    private V18Models() {
    }

    /**
     * Normalized 2D bounding-box annotation in image coordinates {@code [0, 1]}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AnnotationBox {

        private String id;
        private String label;
        private double x;
        private double y;
        private double width;
        private double height;
        private Double confidence;
        private String annotatedBy;
        private Long annotatedAt;

        public AnnotationBox() {
        }

        public AnnotationBox(AnnotationBox other) {
            if (other != null) {
                this.id = other.id;
                this.label = other.label;
                this.x = other.x;
                this.y = other.y;
                this.width = other.width;
                this.height = other.height;
                this.confidence = other.confidence;
                this.annotatedBy = other.annotatedBy;
                this.annotatedAt = other.annotatedAt;
            }
        }

        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", id);
            map.put("label", label);
            map.put("x", Double.valueOf(x));
            map.put("y", Double.valueOf(y));
            map.put("width", Double.valueOf(width));
            map.put("height", Double.valueOf(height));
            map.put("confidence", confidence);
            map.put("annotatedBy", annotatedBy);
            map.put("annotatedAt", annotatedAt);
            return map;
        }

        public static AnnotationBox fromMap(Map<String, Object> map) {
            if (map == null) {
                return null;
            }
            AnnotationBox box = new AnnotationBox();
            box.setId(asString(map.get("id")));
            box.setLabel(asString(map.get("label")));
            box.setX(asDouble(map.get("x"), 0.0));
            box.setY(asDouble(map.get("y"), 0.0));
            box.setWidth(asDouble(map.get("width"), 0.0));
            box.setHeight(asDouble(map.get("height"), 0.0));
            box.setConfidence(asNullableDouble(map.get("confidence")));
            box.setAnnotatedBy(asString(map.get("annotatedBy")));
            box.setAnnotatedAt(asNullableLong(map.get("annotatedAt")));
            return box;
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getLabel() {
            return label;
        }

        public void setLabel(String label) {
            this.label = label;
        }

        public double getX() {
            return x;
        }

        public void setX(double x) {
            this.x = Double.isFinite(x) ? x : 0.0;
        }

        public double getY() {
            return y;
        }

        public void setY(double y) {
            this.y = Double.isFinite(y) ? y : 0.0;
        }

        public double getWidth() {
            return width;
        }

        public void setWidth(double width) {
            this.width = Double.isFinite(width) ? width : 0.0;
        }

        public double getHeight() {
            return height;
        }

        public void setHeight(double height) {
            this.height = Double.isFinite(height) ? height : 0.0;
        }

        public Double getConfidence() {
            return confidence;
        }

        public void setConfidence(Double confidence) {
            this.confidence = (confidence != null && Double.isFinite(confidence.doubleValue()))
                    ? confidence
                    : null;
        }

        public String getAnnotatedBy() {
            return annotatedBy;
        }

        public void setAnnotatedBy(String annotatedBy) {
            this.annotatedBy = annotatedBy;
        }

        public Long getAnnotatedAt() {
            return annotatedAt;
        }

        public void setAnnotatedAt(Long annotatedAt) {
            this.annotatedAt = annotatedAt;
        }
    }

    /**
     * Request DTO for saving 2D bounding-box annotations on a submission.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SaveAnnotationsRequest {

        private List<AnnotationBox> annotations = new ArrayList<>();
        private String reviewer;

        public SaveAnnotationsRequest() {
        }

        public SaveAnnotationsRequest(SaveAnnotationsRequest other) {
            if (other != null) {
                setAnnotations(other.annotations);
                this.reviewer = other.reviewer;
            }
        }

        public SaveAnnotationsRequest(List<AnnotationBox> annotations, String reviewer) {
            setAnnotations(annotations);
            this.reviewer = reviewer;
        }

        public List<AnnotationBox> getAnnotations() {
            return annotations;
        }

        public void setAnnotations(List<AnnotationBox> annotations) {
            List<AnnotationBox> copied = new ArrayList<>();
            if (annotations != null) {
                for (AnnotationBox box : annotations) {
                    if (box != null) {
                        copied.add(new AnnotationBox(box));
                    }
                }
            }
            this.annotations = copied;
        }

        public String getReviewer() {
            return reviewer;
        }

        public void setReviewer(String reviewer) {
            this.reviewer = reviewer;
        }
    }

    /**
     * Request DTO submitted by a worker to appeal a rejected submission.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SubmitAppealRequest {

        private String participantId;
        private String reason;

        public SubmitAppealRequest() {
        }

        public SubmitAppealRequest(SubmitAppealRequest other) {
            if (other != null) {
                this.participantId = other.participantId;
                this.reason = other.reason;
            }
        }

        public SubmitAppealRequest(String participantId, String reason) {
            this.participantId = participantId;
            this.reason = reason;
        }

        public String getParticipantId() {
            return participantId;
        }

        public void setParticipantId(String participantId) {
            this.participantId = participantId;
        }

        public String getReason() {
            return reason;
        }

        public void setReason(String reason) {
            this.reason = reason;
        }
    }

    /**
     * Request DTO submitted by a reviewer/admin to resolve a pending worker appeal.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ResolveAppealRequest {

        private String decision;
        private String note;
        private String reviewer;
        private Boolean restoreCredibility;

        public ResolveAppealRequest() {
        }

        public ResolveAppealRequest(ResolveAppealRequest other) {
            if (other != null) {
                this.decision = other.decision;
                this.note = other.note;
                this.reviewer = other.reviewer;
                this.restoreCredibility = other.restoreCredibility;
            }
        }

        public ResolveAppealRequest(
                String decision,
                String note,
                String reviewer,
                Boolean restoreCredibility) {
            this.decision = decision;
            this.note = note;
            this.reviewer = reviewer;
            this.restoreCredibility = restoreCredibility;
        }

        public String getDecision() {
            return decision;
        }

        public void setDecision(String decision) {
            this.decision = decision;
        }

        public String getNote() {
            return note;
        }

        public void setNote(String note) {
            this.note = note;
        }

        public String getReviewer() {
            return reviewer;
        }

        public void setReviewer(String reviewer) {
            this.reviewer = reviewer;
        }

        public Boolean getRestoreCredibility() {
            return restoreCredibility;
        }

        public void setRestoreCredibility(Boolean restoreCredibility) {
            this.restoreCredibility = restoreCredibility;
        }
    }

    /**
     * Per-participant aggregated line item inside a {@link PayoutBatchRecord}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PayoutBatchItem {

        private String participantId;
        private String displayName;
        private String workerTier = V16Models.WorkerTier.TRAINEE.name();
        private int approvedCount;
        private List<String> taskIds = new ArrayList<>();
        private List<String> submissionIds = new ArrayList<>();
        private double totalReward;
        private String payoutMethod;
        private String accountName;
        private String accountMasked;
        private String bankOrSchoolUnit;
        private String qrMediaId;
        private String qrMediaUrl;

        public PayoutBatchItem() {
        }

        public PayoutBatchItem(PayoutBatchItem other) {
            if (other != null) {
                this.participantId = other.participantId;
                this.displayName = other.displayName;
                this.workerTier = other.workerTier;
                this.approvedCount = other.approvedCount;
                this.taskIds = other.taskIds == null ? new ArrayList<>() : new ArrayList<>(other.taskIds);
                this.submissionIds = other.submissionIds == null
                        ? new ArrayList<>()
                        : new ArrayList<>(other.submissionIds);
                this.totalReward = other.totalReward;
                this.payoutMethod = other.payoutMethod;
                this.accountName = other.accountName;
                this.accountMasked = other.accountMasked;
                this.bankOrSchoolUnit = other.bankOrSchoolUnit;
                this.qrMediaId = other.qrMediaId;
                this.qrMediaUrl = other.qrMediaUrl;
            }
        }

        public String getParticipantId() {
            return participantId;
        }

        public void setParticipantId(String participantId) {
            this.participantId = participantId;
        }

        public String getDisplayName() {
            return displayName;
        }

        public void setDisplayName(String displayName) {
            this.displayName = displayName;
        }

        public String getWorkerTier() {
            return workerTier;
        }

        public void setWorkerTier(String workerTier) {
            this.workerTier = V16Models.WorkerTier
                    .fromString(workerTier, V16Models.WorkerTier.TRAINEE)
                    .name();
        }

        public int getApprovedCount() {
            return approvedCount;
        }

        public void setApprovedCount(int approvedCount) {
            this.approvedCount = Math.max(0, approvedCount);
        }

        public List<String> getTaskIds() {
            return taskIds;
        }

        public void setTaskIds(List<String> taskIds) {
            this.taskIds = taskIds == null ? new ArrayList<>() : new ArrayList<>(taskIds);
        }

        public List<String> getSubmissionIds() {
            return submissionIds;
        }

        public void setSubmissionIds(List<String> submissionIds) {
            this.submissionIds = submissionIds == null ? new ArrayList<>() : new ArrayList<>(submissionIds);
        }

        public double getTotalReward() {
            return totalReward;
        }

        public void setTotalReward(double totalReward) {
            this.totalReward = Double.isFinite(totalReward) ? totalReward : 0.0;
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
            this.qrMediaUrl = (qrMediaId == null || qrMediaId.trim().isEmpty())
                    ? null
                    : ("/api/v1/media/" + qrMediaId.trim());
        }

        public String getQrMediaUrl() {
            return qrMediaUrl;
        }

        public void setQrMediaUrl(String qrMediaUrl) {
            this.qrMediaUrl = qrMediaUrl;
        }
    }

    /**
     * Persisted auditable payout batch record stored in {@code crowdos_payout_batches}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PayoutBatchRecord {

        private String batchId;
        private String workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        private String campaignId;
        private String title;
        private String notes;
        private String status = PAYOUT_STATUS_LOCKED;
        private String createdBy;
        private long createdAt;
        private Long paidAt;
        private String paidBy;
        private int workerCount;
        private int submissionCount;
        private double totalAmount;
        private List<PayoutBatchItem> items = new ArrayList<>();
        private String gatewayId;
        private String idempotencyKey;
        private String approvedBy;
        private Long approvedAt;
        private String receiptMediaId;
        private String receiptMediaUrl;
        private String gatewayTxId;
        private String failureReason;
        private List<String> withdrawalRequestIds = new ArrayList<>();

        public PayoutBatchRecord() {
        }

        public PayoutBatchRecord(PayoutBatchRecord other) {
            if (other != null) {
                this.batchId = other.batchId;
                this.workspaceId = other.workspaceId;
                this.campaignId = other.campaignId;
                this.title = other.title;
                this.notes = other.notes;
                this.status = other.status;
                this.createdBy = other.createdBy;
                this.createdAt = other.createdAt;
                this.paidAt = other.paidAt;
                this.paidBy = other.paidBy;
                this.workerCount = other.workerCount;
                this.submissionCount = other.submissionCount;
                this.totalAmount = other.totalAmount;
                setItems(other.items);
                this.gatewayId = other.gatewayId;
                this.idempotencyKey = other.idempotencyKey;
                this.approvedBy = other.approvedBy;
                this.approvedAt = other.approvedAt;
                this.receiptMediaId = other.receiptMediaId;
                this.receiptMediaUrl = other.receiptMediaUrl;
                this.gatewayTxId = other.gatewayTxId;
                this.failureReason = other.failureReason;
                setWithdrawalRequestIds(other.withdrawalRequestIds);
            }
        }

        public String getBatchId() {
            return batchId;
        }

        public void setBatchId(String batchId) {
            this.batchId = batchId;
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = (workspaceId == null || workspaceId.trim().isEmpty())
                    ? V16Models.DEFAULT_WORKSPACE_ID
                    : workspaceId.trim();
        }

        public String getCampaignId() {
            return campaignId;
        }

        public void setCampaignId(String campaignId) {
            this.campaignId = campaignId;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getNotes() {
            return notes;
        }

        public void setNotes(String notes) {
            this.notes = notes;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = (status == null || status.trim().isEmpty())
                    ? PAYOUT_STATUS_LOCKED
                    : status.trim().toUpperCase(Locale.ROOT);
        }

        public String getCreatedBy() {
            return createdBy;
        }

        public void setCreatedBy(String createdBy) {
            this.createdBy = createdBy;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long createdAt) {
            this.createdAt = createdAt;
        }

        public Long getPaidAt() {
            return paidAt;
        }

        public void setPaidAt(Long paidAt) {
            this.paidAt = paidAt;
        }

        public String getPaidBy() {
            return paidBy;
        }

        public void setPaidBy(String paidBy) {
            this.paidBy = paidBy;
        }

        public int getWorkerCount() {
            return workerCount;
        }

        public void setWorkerCount(int workerCount) {
            this.workerCount = Math.max(0, workerCount);
        }

        public int getSubmissionCount() {
            return submissionCount;
        }

        public void setSubmissionCount(int submissionCount) {
            this.submissionCount = Math.max(0, submissionCount);
        }

        public double getTotalAmount() {
            return totalAmount;
        }

        public void setTotalAmount(double totalAmount) {
            this.totalAmount = Double.isFinite(totalAmount) ? totalAmount : 0.0;
        }

        public List<PayoutBatchItem> getItems() {
            return items;
        }

        public void setItems(List<PayoutBatchItem> items) {
            List<PayoutBatchItem> copied = new ArrayList<>();
            if (items != null) {
                for (PayoutBatchItem item : items) {
                    if (item != null) {
                        copied.add(new PayoutBatchItem(item));
                    }
                }
            }
            this.items = copied;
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

        public String getApprovedBy() {
            return approvedBy;
        }

        public void setApprovedBy(String approvedBy) {
            this.approvedBy = approvedBy;
        }

        public Long getApprovedAt() {
            return approvedAt;
        }

        public void setApprovedAt(Long approvedAt) {
            this.approvedAt = approvedAt;
        }

        public String getReceiptMediaId() {
            return receiptMediaId;
        }

        public void setReceiptMediaId(String receiptMediaId) {
            this.receiptMediaId = receiptMediaId;
            this.receiptMediaUrl = (receiptMediaId == null || receiptMediaId.trim().isEmpty())
                    ? null
                    : ("/api/v1/media/" + receiptMediaId.trim());
        }

        public String getReceiptMediaUrl() {
            return receiptMediaUrl;
        }

        public void setReceiptMediaUrl(String receiptMediaUrl) {
            this.receiptMediaUrl = receiptMediaUrl;
        }

        public String getGatewayTxId() {
            return gatewayTxId;
        }

        public void setGatewayTxId(String gatewayTxId) {
            this.gatewayTxId = gatewayTxId;
        }

        public String getFailureReason() {
            return failureReason;
        }

        public void setFailureReason(String failureReason) {
            this.failureReason = failureReason;
        }

        public List<String> getWithdrawalRequestIds() {
            return withdrawalRequestIds;
        }

        public void setWithdrawalRequestIds(List<String> withdrawalRequestIds) {
            this.withdrawalRequestIds = withdrawalRequestIds == null
                    ? new ArrayList<>()
                    : new ArrayList<>(withdrawalRequestIds);
        }
    }

    /**
     * Request DTO for locking a new payout batch from unpaid approved submissions.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CreatePayoutBatchRequest {

        private String workspaceId;
        private String title;
        private String notes;
        private String createdBy;
        private List<String> withdrawalRequestIds = new ArrayList<>();
        private String gatewayId;

        public CreatePayoutBatchRequest() {
        }

        public CreatePayoutBatchRequest(CreatePayoutBatchRequest other) {
            if (other != null) {
                this.workspaceId = other.workspaceId;
                this.title = other.title;
                this.notes = other.notes;
                this.createdBy = other.createdBy;
                this.withdrawalRequestIds = other.withdrawalRequestIds == null
                        ? new ArrayList<>()
                        : new ArrayList<>(other.withdrawalRequestIds);
                this.gatewayId = other.gatewayId;
            }
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = workspaceId;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getNotes() {
            return notes;
        }

        public void setNotes(String notes) {
            this.notes = notes;
        }

        public String getCreatedBy() {
            return createdBy;
        }

        public void setCreatedBy(String createdBy) {
            this.createdBy = createdBy;
        }

        public List<String> getWithdrawalRequestIds() {
            return withdrawalRequestIds;
        }

        public void setWithdrawalRequestIds(List<String> withdrawalRequestIds) {
            this.withdrawalRequestIds = withdrawalRequestIds == null
                    ? new ArrayList<>()
                    : new ArrayList<>(withdrawalRequestIds);
        }

        public String getGatewayId() {
            return gatewayId;
        }

        public void setGatewayId(String gatewayId) {
            this.gatewayId = gatewayId;
        }
    }

    /**
     * Request DTO for marking a locked payout batch as {@code PAID}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MarkPayoutBatchPaidRequest {

        private String paidBy;
        private String notes;

        public MarkPayoutBatchPaidRequest() {
        }

        public MarkPayoutBatchPaidRequest(MarkPayoutBatchPaidRequest other) {
            if (other != null) {
                this.paidBy = other.paidBy;
                this.notes = other.notes;
            }
        }

        public MarkPayoutBatchPaidRequest(String paidBy, String notes) {
            this.paidBy = paidBy;
            this.notes = notes;
        }

        public String getPaidBy() {
            return paidBy;
        }

        public void setPaidBy(String paidBy) {
            this.paidBy = paidBy;
        }

        public String getNotes() {
            return notes;
        }

        public void setNotes(String notes) {
            this.notes = notes;
        }
    }

    private static String asString(Object raw) {
        return raw == null ? null : String.valueOf(raw);
    }

    private static double asDouble(Object raw, double fallback) {
        Double parsed = asNullableDouble(raw);
        return parsed == null ? fallback : parsed.doubleValue();
    }

    private static Double asNullableDouble(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number) {
            double val = ((Number) raw).doubleValue();
            return Double.isFinite(val) ? Double.valueOf(val) : null;
        }
        try {
            double val = Double.parseDouble(String.valueOf(raw).trim());
            return Double.isFinite(val) ? Double.valueOf(val) : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static Long asNullableLong(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number) {
            return Long.valueOf(((Number) raw).longValue());
        }
        try {
            return Long.valueOf(Long.parseLong(String.valueOf(raw).trim()));
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
