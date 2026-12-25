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
package cn.crowdos.server.payout.spi;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Immutable execution context handed to a {@link PayoutGatewayProvider} when dispatching a
 * frozen and risk-checked payout batch.
 */
public class PayoutBatchExecutionContext {

    private final String batchId;
    private final String workspaceId;
    private final String idempotencyKey;
    private final double totalAmountCny;
    private final String createdBy;
    private final String approvedBy;
    private final String executedBy;
    private final String notes;
    private final List<ExecutionItem> items;

    public PayoutBatchExecutionContext(
            String batchId,
            String workspaceId,
            String idempotencyKey,
            double totalAmountCny,
            String createdBy,
            String approvedBy,
            String executedBy,
            String notes,
            List<ExecutionItem> items) {
        this.batchId = batchId;
        this.workspaceId = workspaceId;
        this.idempotencyKey = idempotencyKey;
        this.totalAmountCny = Double.isFinite(totalAmountCny) ? totalAmountCny : 0.0;
        this.createdBy = createdBy;
        this.approvedBy = approvedBy;
        this.executedBy = executedBy;
        this.notes = notes;
        this.items = items == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new ArrayList<>(items));
    }

    public String getBatchId() {
        return batchId;
    }

    public String getWorkspaceId() {
        return workspaceId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public double getTotalAmountCny() {
        return totalAmountCny;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public String getApprovedBy() {
        return approvedBy;
    }

    public String getExecutedBy() {
        return executedBy;
    }

    public String getNotes() {
        return notes;
    }

    public List<ExecutionItem> getItems() {
        return items;
    }

    /**
     * Per-worker disbursement entry inside a batch execution context.
     * Implementations MUST NEVER log {@link #getAccountNumberPlaintext()}.
     */
    public static final class ExecutionItem {

        private final String participantId;
        private final String displayName;
        private final double amountCny;
        private final String payoutMethod;
        private final String accountName;
        private final String accountNumberPlaintext;
        private final String accountMasked;
        private final String bankOrSchoolUnit;

        public ExecutionItem(
                String participantId,
                String displayName,
                double amountCny,
                String payoutMethod,
                String accountName,
                String accountNumberPlaintext,
                String accountMasked,
                String bankOrSchoolUnit) {
            this.participantId = participantId;
            this.displayName = displayName;
            this.amountCny = Double.isFinite(amountCny) ? amountCny : 0.0;
            this.payoutMethod = payoutMethod;
            this.accountName = accountName;
            this.accountNumberPlaintext = accountNumberPlaintext;
            this.accountMasked = accountMasked;
            this.bankOrSchoolUnit = bankOrSchoolUnit;
        }

        public String getParticipantId() {
            return participantId;
        }

        public String getDisplayName() {
            return displayName;
        }

        public double getAmountCny() {
            return amountCny;
        }

        public String getPayoutMethod() {
            return payoutMethod;
        }

        public String getAccountName() {
            return accountName;
        }

        public String getAccountNumberPlaintext() {
            return accountNumberPlaintext;
        }

        public String getAccountMasked() {
            return accountMasked;
        }

        public String getBankOrSchoolUnit() {
            return bankOrSchoolUnit;
        }
    }
}
