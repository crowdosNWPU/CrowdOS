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
package cn.crowdos.server.controller;

import cn.crowdos.server.config.FieldPasscodeFilter;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.V183PayoutModels;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.service.PayoutBatchService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * REST controller exposing CrowdOS v1.8.0–v1.8.3 frozen payout batch reconciliation,
 * dual-approval, pluggable SPI gateway execution, payment receipt binding, and 3-template
 * UTF-8 BOM CSV export endpoints ({@code STANDARD}, {@code CAMPUS_HR}, {@code ALIPAY_BATCH}).
 *
 * <p>All {@code GET} handlers are strictly read-only.</p>
 */
@RestController
@RequestMapping("/api/v1/payout-batches")
public class PayoutBatchController {

    private final PayoutBatchService payoutBatchService;

    public PayoutBatchController(PayoutBatchService payoutBatchService) {
        this.payoutBatchService = Objects.requireNonNull(payoutBatchService, "payoutBatchService must not be null");
    }

    /**
     * Lists frozen payout batches for the resolved workspace (pure read-only).
     */
    @GetMapping
    public List<V18Models.PayoutBatchRecord> listPayoutBatches(
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String resolvedWorkspace = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        return payoutBatchService.listPayoutBatches(resolvedWorkspace);
    }

    /**
     * Retrieves a single payout batch record by ID (pure read-only, HTTP 404 if missing).
     */
    @GetMapping("/{batchId}")
    public V18Models.PayoutBatchRecord getPayoutBatch(@PathVariable("batchId") String batchId) {
        return payoutBatchService.getPayoutBatch(batchId);
    }

    /**
     * Atomically freezes all unpaid {@code APPROVED} submissions (or selected pending withdrawal
     * requests) in the workspace into a locked payout batch.
     */
    @PostMapping
    public ResponseEntity<V18Models.PayoutBatchRecord> createPayoutBatch(
            @RequestBody(required = false) V18Models.CreatePayoutBatchRequest request,
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        V18Models.CreatePayoutBatchRequest effective = request != null
                ? new V18Models.CreatePayoutBatchRequest(request)
                : new V18Models.CreatePayoutBatchRequest();
        if (effective.getWorkspaceId() == null || effective.getWorkspaceId().trim().isEmpty()) {
            effective.setWorkspaceId(WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest));
        }
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        if (effective.getCreatedBy() == null || effective.getCreatedBy().trim().isEmpty()) {
            String actorName = resolveActorDisplayName(actor);
            if (actorName != null) {
                effective.setCreatedBy(actorName);
            }
        }
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        V18Models.PayoutBatchRecord created = payoutBatchService.createPayoutBatch(effective, actor, clientIp);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Approves a {@code LOCKED} payout batch after dual-approval validation ({@code approvedBy != createdBy}
     * unless explicit single-admin confirmation token is supplied).
     */
    @PostMapping("/{batchId}/approve")
    public V18Models.PayoutBatchRecord approvePayoutBatch(
            @PathVariable("batchId") String batchId,
            @RequestBody(required = false) V183PayoutModels.ApprovePayoutBatchRequest request,
            HttpServletRequest httpRequest) {
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        return payoutBatchService.approvePayoutBatch(batchId, request, actor, clientIp);
    }

    /**
     * Executes disbursement for a payout batch via a discovered SPI {@code PayoutGatewayProvider}
     * protected by all 4 {@code PayoutRiskGuard} checks and strict {@code idempotencyKey} deduplication.
     */
    @PostMapping("/{batchId}/execute")
    public V183PayoutModels.ExecutePayoutBatchResponse executePayoutBatch(
            @PathVariable("batchId") String batchId,
            @RequestBody(required = false) V183PayoutModels.ExecutePayoutBatchRequest request,
            HttpServletRequest httpRequest) {
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        return payoutBatchService.executePayoutBatch(batchId, request, actor, clientIp);
    }

    /**
     * Binds an uploaded payment receipt screenshot ({@code receiptMediaId}) to a payout batch.
     */
    @PostMapping("/{batchId}/receipt")
    public V18Models.PayoutBatchRecord attachReceipt(
            @PathVariable("batchId") String batchId,
            @RequestBody V183PayoutModels.AttachReceiptRequest request,
            HttpServletRequest httpRequest) {
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        return payoutBatchService.attachReceipt(batchId, request, actor, clientIp);
    }

    /**
     * Marks a locked payout batch as {@code PAID} with manual reconciliation metadata.
     */
    @PostMapping("/{batchId}/mark-paid")
    public V18Models.PayoutBatchRecord markPayoutBatchPaid(
            @PathVariable("batchId") String batchId,
            @RequestBody(required = false) V18Models.MarkPayoutBatchPaidRequest request,
            HttpServletRequest httpRequest) {
        V18Models.MarkPayoutBatchPaidRequest effective = request != null
                ? new V18Models.MarkPayoutBatchPaidRequest(request)
                : new V18Models.MarkPayoutBatchPaidRequest();
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        if (effective.getPaidBy() == null || effective.getPaidBy().trim().isEmpty()) {
            String actorName = resolveActorDisplayName(actor);
            if (actorName != null) {
                effective.setPaidBy(actorName);
            }
        }
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        return payoutBatchService.markPayoutBatchPaid(batchId, effective, actor, clientIp);
    }

    /**
     * Exports a UTF-8 BOM CSV disbursement table for a frozen payout batch (pure read-only)
     * in {@code STANDARD}, {@code CAMPUS_HR}, or {@code ALIPAY_BATCH} template format.
     */
    @GetMapping(
            value = {"/{batchId}/export.csv", "/{batchId}/payout.csv"},
            produces = "text/csv;charset=UTF-8"
    )
    public ResponseEntity<byte[]> exportPayoutBatchCsv(
            @PathVariable("batchId") String batchId,
            @RequestParam(value = "template", required = false, defaultValue = "STANDARD") String template) {
        String normalizedTemplate = V183PayoutModels.normalizeCsvTemplate(template);
        byte[] csvBytes = payoutBatchService.exportPayoutBatchCsv(batchId, normalizedTemplate);
        String safeBatchId = (batchId == null || batchId.trim().isEmpty())
                ? "batch"
                : batchId.trim().replaceAll("[^a-zA-Z0-9_\\-]", "_");
        String suffix = V183PayoutModels.CSV_TEMPLATE_STANDARD.equals(normalizedTemplate)
                ? ""
                : ("-" + normalizedTemplate.toLowerCase(Locale.ROOT));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv; charset=UTF-8"));
        headers.setContentLength(csvBytes.length);
        headers.set(
                HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"crowdos-payout-" + safeBatchId + suffix + ".csv\""
        );
        headers.set("X-Content-Type-Options", "nosniff");
        return new ResponseEntity<>(csvBytes, headers, HttpStatus.OK);
    }

    private static String resolveActorDisplayName(UserAccountView user) {
        if (user == null) {
            return null;
        }
        if (user.getDisplayName() != null && !user.getDisplayName().trim().isEmpty()) {
            return user.getDisplayName().trim();
        }
        if (user.getUsername() != null && !user.getUsername().trim().isEmpty()) {
            return user.getUsername().trim();
        }
        return null;
    }
}
