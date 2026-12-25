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
import cn.crowdos.server.service.WorkerWalletService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Objects;

/**
 * REST controller exposing Milestone 16 worker payout profiles (encrypted at rest, masked on read),
 * personal electronic wallets, withdrawal requests, and read-only SPI gateway discovery.
 *
 * <p>All {@code GET} handlers are strictly read-only.</p>
 */
@RestController
@RequestMapping("/api/v1")
public class WorkerWalletController {

    private final WorkerWalletService workerWalletService;

    public WorkerWalletController(WorkerWalletService workerWalletService) {
        this.workerWalletService = Objects.requireNonNull(
                workerWalletService, "workerWalletService must not be null"
        );
    }

    /**
     * Pure read-only retrieval of a participant's masked payout profile &amp; QR attachment URL.
     */
    @GetMapping("/participants/{id}/payout-profile")
    public V183PayoutModels.WorkerPayoutProfileView getPayoutProfile(
            @PathVariable("id") String participantId,
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String resolvedWs = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        return workerWalletService.getPayoutProfile(participantId, resolvedWs, actor);
    }

    /**
     * Updates a participant's encrypted payout profile (worker self or ADMIN).
     */
    @PutMapping("/participants/{id}/payout-profile")
    public V183PayoutModels.WorkerPayoutProfileView updatePayoutProfile(
            @PathVariable("id") String participantId,
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            @RequestBody V183PayoutModels.UpdatePayoutProfileRequest request,
            HttpServletRequest httpRequest) {
        String resolvedWs = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        return workerWalletService.updatePayoutProfile(participantId, resolvedWs, request, actor, clientIp);
    }

    /**
     * Pure read-only electronic wallet summary (frozen, available, batched, paid, ledger, withdrawals).
     */
    @GetMapping("/participants/{id}/wallet")
    public V183PayoutModels.WorkerWalletView getWorkerWallet(
            @PathVariable("id") String participantId,
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String resolvedWs = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        return workerWalletService.getWorkerWallet(participantId, resolvedWs, actor);
    }

    /**
     * Submits a new worker withdrawal/settlement request against available wallet balance.
     */
    @PostMapping("/withdrawals")
    public ResponseEntity<V183PayoutModels.WithdrawalRequestView> createWithdrawal(
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            @RequestBody(required = false) V183PayoutModels.CreateWithdrawalRequest request,
            HttpServletRequest httpRequest) {
        String resolvedWs = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        V183PayoutModels.CreateWithdrawalRequest effective = request != null
                ? request
                : new V183PayoutModels.CreateWithdrawalRequest();
        V183PayoutModels.WithdrawalRequestView created =
                workerWalletService.createWithdrawal(resolvedWs, effective, actor, clientIp);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Pure read-only listing of withdrawal requests (ADMIN sees workspace; worker/member sees own).
     */
    @GetMapping("/withdrawals")
    public List<V183PayoutModels.WithdrawalRequestView> listWithdrawals(
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            @RequestParam(value = "participantId", required = false) String participantId,
            @RequestParam(value = "status", required = false) String status,
            HttpServletRequest httpRequest) {
        String resolvedWs = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        return workerWalletService.listWithdrawals(resolvedWs, participantId, status, actor);
    }

    /**
     * Rejects a {@code PENDING} withdrawal request (ADMIN only under RBAC).
     */
    @PostMapping("/withdrawals/{id}/reject")
    public V183PayoutModels.WithdrawalRequestView rejectWithdrawal(
            @PathVariable("id") String requestId,
            @RequestBody(required = false) V183PayoutModels.RejectWithdrawalRequest request,
            HttpServletRequest httpRequest) {
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        String clientIp = FieldPasscodeFilter.resolveClientIp(httpRequest);
        return workerWalletService.rejectWithdrawal(requestId, request, actor, clientIp);
    }

    /**
     * Strictly read-only listing of all discovered SPI {@code PayoutGatewayProvider} instances
     * and live {@code PayoutRiskGuard} policy limits.
     */
    @GetMapping("/payout-gateways")
    public List<V183PayoutModels.PayoutGatewayView> listPayoutGateways(
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String resolvedWs = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        return workerWalletService.listPayoutGateways(resolvedWs);
    }
}
