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

import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.V18Models;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Auditable financial reconciliation service managing frozen worker payout batches
 * ({@code crowdos_payout_batches}) and UTF-8 BOM CSV disbursement exports.
 */
@Service
public class PayoutBatchService {

    private static final DateTimeFormatter ISO_UTC = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC);

    private final LiveCrowdService liveCrowdService;
    private final RuntimeStateStore stateStore;
    private final SseEventHub sseEventHub;

    @Autowired
    public PayoutBatchService(
            LiveCrowdService liveCrowdService,
            RuntimeStateStore stateStore,
            ObjectProvider<SseEventHub> sseEventHubProvider) {
        this(
                liveCrowdService,
                stateStore,
                sseEventHubProvider == null ? null : sseEventHubProvider.getIfAvailable()
        );
    }

    public PayoutBatchService(
            LiveCrowdService liveCrowdService,
            RuntimeStateStore stateStore,
            SseEventHub sseEventHub) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
        this.sseEventHub = sseEventHub;
    }

    /**
     * Pure read-only listing of payout batches for the specified workspace (or all workspaces).
     */
    public List<V18Models.PayoutBatchRecord> listPayoutBatches(String workspaceId) {
        return stateStore.listPayoutBatches(workspaceId);
    }

    /**
     * Pure read-only lookup of a single payout batch by identifier.
     */
    public V18Models.PayoutBatchRecord getPayoutBatch(String batchId) {
        if (batchId == null || batchId.trim().isEmpty()) {
            throw new NoSuchElementException("Payout batch not found: " + batchId);
        }
        return stateStore.findPayoutBatch(batchId.trim())
                .orElseThrow(() -> new NoSuchElementException("Payout batch not found: " + batchId.trim()));
    }

    /**
     * Atomically scans unpaid {@code APPROVED} submissions in the workspace, stamps {@code payoutBatchId},
     * persists state + {@code crowdos_payout_batches}, and emits {@code PAYOUT_BATCH_CREATED}.
     */
    public V18Models.PayoutBatchRecord createPayoutBatch(V18Models.CreatePayoutBatchRequest request) {
        return liveCrowdService.freezePayoutBatch(request);
    }

    /**
     * Transitions a locked payout batch to {@code PAID}, persists audit timestamps, and emits
     * {@code PAYOUT_BATCH_PAID}.
     */
    public V18Models.PayoutBatchRecord markPayoutBatchPaid(
            String batchId,
            V18Models.MarkPayoutBatchPaidRequest request) {
        V18Models.PayoutBatchRecord batch = getPayoutBatch(batchId);
        long now = System.currentTimeMillis();
        String paidBy = (request != null && request.getPaidBy() != null && !request.getPaidBy().trim().isEmpty())
                ? request.getPaidBy().trim()
                : "admin";
        batch.setStatus(V18Models.PAYOUT_STATUS_PAID);
        batch.setPaidAt(Long.valueOf(now));
        batch.setPaidBy(paidBy);
        if (request != null && request.getNotes() != null && !request.getNotes().trim().isEmpty()) {
            String extraNote = request.getNotes().trim();
            if (batch.getNotes() == null || batch.getNotes().trim().isEmpty()) {
                batch.setNotes(extraNote);
            } else if (!batch.getNotes().contains(extraNote)) {
                batch.setNotes(batch.getNotes().trim() + " | " + extraNote);
            }
        }
        stateStore.savePayoutBatch(batch);

        if (sseEventHub != null) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("batchId", batch.getBatchId());
            data.put("workspaceId", batch.getWorkspaceId());
            data.put("status", batch.getStatus());
            data.put("paidAt", batch.getPaidAt());
            data.put("paidBy", batch.getPaidBy());
            data.put("totalAmount", Double.valueOf(batch.getTotalAmount()));
            sseEventHub.publish(new ServerEventPayload(
                    null,
                    "PAYOUT_BATCH_PAID",
                    now,
                    "Marked payout batch " + batch.getBatchId() + " PAID by " + paidBy,
                    data
            ));
        }
        return new V18Models.PayoutBatchRecord(batch);
    }

    /**
     * Pure read-only UTF-8 BOM CSV disbursement export for a frozen payout batch.
     */
    public byte[] exportPayoutBatchCsv(String batchId) {
        V18Models.PayoutBatchRecord batch = getPayoutBatch(batchId);
        String createdAtIso = batch.getCreatedAt() > 0L
                ? ISO_UTC.format(Instant.ofEpochMilli(batch.getCreatedAt()))
                : "";
        String paidAtIso = (batch.getPaidAt() != null && batch.getPaidAt().longValue() > 0L)
                ? ISO_UTC.format(Instant.ofEpochMilli(batch.getPaidAt().longValue()))
                : "";

        StringBuilder sb = new StringBuilder(512);
        sb.append('\uFEFF');
        sb.append("batch_id,status,participant_id,display_name,worker_tier,")
                .append("approved_submissions,task_ids,total_reward_cny,created_at,paid_at\r\n");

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
                        .append(csvCell(paidAtIso)).append("\r\n");
            }
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String csvCell(String raw) {
        if (raw == null) {
            return "";
        }
        boolean needsQuote = raw.indexOf(',') >= 0
                || raw.indexOf('"') >= 0
                || raw.indexOf('\n') >= 0
                || raw.indexOf('\r') >= 0;
        if (!needsQuote) {
            return raw;
        }
        return "\"" + raw.replace("\"", "\"\"") + "\"";
    }
}
