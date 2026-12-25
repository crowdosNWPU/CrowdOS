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
 * imitations under the License.
 */
package cn.crowdos.server.service.domain;

import cn.crowdos.aaas.algorithms.AlgorithmSupport;
import cn.crowdos.aaas.algorithms.PrivacyTruthfulAuctionFactory;
import cn.crowdos.aaas.algorithms.StackelbergIncentiveFactory;
import cn.crowdos.aaas.algorithms.TruthfulAuctionMechanism;
import cn.crowdos.aaas.algorithms.incentive.StackelbergIncentiveMechanism;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.InterruptManager;
import cn.crowdos.kernel.algorithms.AlgoFactory;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.server.model.ActiveAlgorithmResponse;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.AssignmentResponseStatus;
import cn.crowdos.server.model.CandidateCheckDetail;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.IncentiveMechanismSummary;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ManualAssignRequest;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.UnassignedDiagnostic;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.WorkerClaimRequest;
import cn.crowdos.server.model.WorkerRespondRequest;
import cn.crowdos.server.service.LiveParticipant;
import cn.crowdos.server.service.LiveTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * Domain delegate orchestrating algorithm selection, task dispatch (with Geo-DP privacy,
 * auction/Stackelberg settlement, worker tier gating, and unassigned diagnostics), manual
 * assignment, self-claim task hall, worker responses, task bundling claims, interrupt &amp;
 * reassignment, and SLA violation sweeps.
 */
public class DispatchOrchestrationDelegate {

    private static final Logger LOGGER = LoggerFactory.getLogger(DispatchOrchestrationDelegate.class);

    private final LiveRuntimeContext ctx;
    private final DispatchDiagnosticSupport diagnosticSupport;

    public DispatchOrchestrationDelegate(
            LiveRuntimeContext ctx,
            DispatchDiagnosticSupport diagnosticSupport) {
        this.ctx = ctx;
        this.diagnosticSupport = diagnosticSupport;
    }

    public ActiveAlgorithmResponse getActiveAlgorithm() {
        ctx.getLock().readLock().lock();
        try {
            String active = ctx.getKernel().getActiveAlgorithm();
            return new ActiveAlgorithmResponse(active, ctx.getKernel().getAlgorithmMetadata(active));
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public ActiveAlgorithmResponse setActiveAlgorithm(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Algorithm name must not be null or blank");
        }
        ActiveAlgorithmResponse response;
        List<ServerEventPayload> events = new ArrayList<>();
        CrowdKernel kernel = ctx.getKernel();

        ctx.getLock().writeLock().lock();
        try {
            String resolved = ctx.resolveRegisteredAlgorithmLocked(name);
            String previous = kernel.getActiveAlgorithm();
            kernel.algoSelect(resolved);
            AlgorithmMetadata metadata = kernel.getAlgorithmMetadata(resolved);
            ctx.persistLocked();

            response = new ActiveAlgorithmResponse(resolved, metadata);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("previousAlgorithm", previous);
            data.put("activeAlgorithm", resolved);
            if (metadata != null && metadata.hasPaperReference()) {
                data.put("paperTitle", metadata.getPaperTitle());
                data.put("venue", metadata.getVenue());
                data.put("year", Integer.valueOf(metadata.getYear()));
            }
            events.add(LiveRuntimeContext.buildEvent(
                    "ALGORITHM_CHANGED",
                    "Switched active algorithm from " + previous + " to " + resolved,
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return response;
    }

    public DispatchResponse dispatch(DispatchRequest request) {
        return dispatch(request, null);
    }

    public DispatchResponse dispatch(DispatchRequest request, UserAccountView actor) {
        DispatchResponse response;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            response = dispatchLocked(request, events, actor);
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return response;
    }

    public DispatchResponse dispatchLocked(DispatchRequest request, List<ServerEventPayload> events) {
        return dispatchLocked(request, events, null);
    }

    public DispatchResponse dispatchLocked(
            DispatchRequest request,
            List<ServerEventPayload> events,
            UserAccountView actor) {
        CrowdKernel kernel = ctx.getKernel();
        Map<String, LiveTask> tasksById = ctx.getTasksById();
        Map<String, LiveParticipant> participantsById = ctx.getParticipantsById();
        List<AssignmentEdge> assignments = ctx.getAssignments();

        String previousAlgo = kernel.getActiveAlgorithm();
        String dispatchAlgo = previousAlgo;
        boolean temporarySwitch = false;

        if (request != null && request.getAlgorithm() != null && !request.getAlgorithm().trim().isEmpty()) {
            dispatchAlgo = ctx.resolveRegisteredAlgorithmLocked(request.getAlgorithm());
            temporarySwitch = !dispatchAlgo.equals(previousAlgo);
        }

        String workspaceFilter = (request != null && request.getWorkspaceId() != null
                && !request.getWorkspaceId().trim().isEmpty())
                ? request.getWorkspaceId().trim()
                : null;
        List<LiveTask> targetTasks = new ArrayList<>();
        if (request != null && request.getTaskIds() != null && !request.getTaskIds().isEmpty()) {
            Set<String> seen = new LinkedHashSet<>();
            for (String rawId : request.getTaskIds()) {
                if (rawId == null || rawId.trim().isEmpty()) {
                    continue;
                }
                String trimmed = rawId.trim();
                if (!seen.add(trimmed)) {
                    continue;
                }
                LiveTask task = ctx.requireTaskLocked(trimmed);
                TaskOwnershipGuard.assertCanManageTask(task, actor);
                if (!"COMPLETED".equals(task.getLiveStatus()) && !"CLOSED".equals(task.getLiveStatus())) {
                    targetTasks.add(task);
                }
            }
        } else {
            boolean adminOrLocal = TaskOwnershipGuard.isAdminOrLocalDemo(actor);
            String actorUserId = actor == null ? null : actor.getUserId();
            for (LiveTask task : tasksById.values()) {
                if (task.isDeleted()) {
                    continue;
                }
                if (!LiveRuntimeContext.matchesWorkspace(task.getWorkspaceId(), workspaceFilter)) {
                    continue;
                }
                if (!adminOrLocal && (actorUserId == null || !actorUserId.equals(task.getCreatorUserId()))) {
                    continue;
                }
                if ("READY".equals(task.getLiveStatus())
                        || ("IN_PROGRESS".equals(task.getLiveStatus())
                        && task.getAssignedParticipantIds().isEmpty())) {
                    targetTasks.add(task);
                }
            }
        }

        DispatchResponse response = new DispatchResponse();
        response.setAlgorithm(dispatchAlgo);

        if (targetTasks.isEmpty()) {
            return response;
        }

        int availableCount = 0;
        for (LiveParticipant p : participantsById.values()) {
            if (p.available()) {
                availableCount++;
            }
        }
        if (availableCount == 0) {
            response.setUnassignedDiagnostics(
                    diagnosticSupport.buildUnassignedDiagnosticsLocked(targetTasks, Collections.<String>emptySet())
            );
            return response;
        }

        if (request != null && request.getPrivacyEpsilon() != null) {
            double reqEps = request.getPrivacyEpsilon().doubleValue();
            if (!Double.isFinite(reqEps) || reqEps <= 0.0) {
                throw new IllegalArgumentException("privacyEpsilon must be finite and > 0, got: " + reqEps);
            }
        }
        boolean usePrivacy = ctx.isPrivacyEnabled() || (request != null && request.getPrivacyEpsilon() != null);
        double effectiveEpsilon = (request != null && request.getPrivacyEpsilon() != null)
                ? request.getPrivacyEpsilon().doubleValue()
                : ctx.getPrivacyEpsilon();

        List<List<Participant>> scheme;
        Map<String, Map<String, Double>> auctionPaymentsByTask = new LinkedHashMap<>();
        double baselineTrueDistance = 0.0;
        double meanPerturbationDistance = 0.0;
        IncentiveMechanismSummary incentiveSummary = null;

        if (temporarySwitch) {
            kernel.algoSelect(dispatchAlgo);
        }
        try {
            ArrayList<Task> kernelTasks = new ArrayList<Task>(targetTasks);
            AlgoFactory factory = ctx.getAlgoFactoryLocked(dispatchAlgo);
            boolean isAuctionAlgo = (factory instanceof PrivacyTruthfulAuctionFactory)
                    || "PrivacyTruthfulAuction".equalsIgnoreCase(dispatchAlgo);
            boolean isStackelbergAlgo = (factory instanceof StackelbergIncentiveFactory)
                    || "StackelbergIncentive".equalsIgnoreCase(dispatchAlgo);
            boolean isIncentiveAlgo = isAuctionAlgo || isStackelbergAlgo;

            if (usePrivacy) {
                List<List<Participant>> baselineScheme = kernel.getTaskAssignmentScheme(kernelTasks);
                baselineTrueDistance = computeTrueSchemeDistanceLocked(targetTasks, baselineScheme);
            }

            Map<String, Coordinate> savedTrueCoordinates = new LinkedHashMap<>();
            if (usePrivacy) {
                double sumPert = 0.0;
                int pertCount = 0;
                for (LiveParticipant lp : participantsById.values()) {
                    Coordinate trueCoord = lp.getLocation();
                    savedTrueCoordinates.put(lp.getId(), trueCoord);
                    Coordinate perturbed = LiveRuntimeContext.computePerturbedCoordinate(
                            trueCoord, lp.getId(), effectiveEpsilon, ctx.getPrivacySeed()
                    );
                    sumPert += trueCoord.distanceTo(perturbed);
                    pertCount++;
                    ctx.setParticipantLocationInternal(lp, perturbed);
                }
                meanPerturbationDistance = pertCount > 0 ? (sumPert / pertCount) : 0.0;
            }

            try {
                List<Participant> availableSnapshot = isIncentiveAlgo
                        ? AlgorithmSupport.getAvailableParticipants(kernel.getSystemResourceCollection())
                        : Collections.<Participant>emptyList();

                scheme = computeTierGatedAssignmentSchemeLocked(targetTasks);

                if (isAuctionAlgo && factory instanceof PrivacyTruthfulAuctionFactory) {
                    PrivacyTruthfulAuctionFactory auctionFactory = (PrivacyTruthfulAuctionFactory) factory;
                    int totalWinners = 0;
                    double sumPay = 0.0;
                    double sumVal = 0.0;
                    double sumWorkerUtil = 0.0;
                    double sumBudget = 0.0;
                    int finiteBudgetTasks = 0;
                    int irSatisfied = 0;
                    boolean budgetFeasible = true;
                    for (LiveTask task : targetTasks) {
                        TruthfulAuctionMechanism.AuctionResult auctionResult = auctionFactory.settleTask(task);
                        Map<String, Double> perTaskPayments = mapAuctionPayments(auctionResult, availableSnapshot);
                        auctionPaymentsByTask.put(task.getId(), perTaskPayments);
                        if (auctionResult != null) {
                            totalWinners += auctionResult.getWinners().size();
                            sumPay += auctionResult.getTotalPayment();
                            sumVal += auctionResult.getTotalValue();
                            for (TruthfulAuctionMechanism.WinnerSettlement ws : auctionResult.getWinners()) {
                                sumWorkerUtil += Math.max(0.0, ws.getPayment() - ws.getReportedBid());
                                if (ws.getPayment() + 1e-9 >= ws.getReportedBid()) {
                                    irSatisfied++;
                                }
                            }
                            if (task.getMaxBudget() != null && Double.isFinite(task.getMaxBudget().doubleValue())
                                    && task.getMaxBudget().doubleValue() > 0.0) {
                                sumBudget += task.getMaxBudget().doubleValue();
                                finiteBudgetTasks++;
                                if (auctionResult.getTotalPayment() > task.getMaxBudget().doubleValue() + 1e-6) {
                                    budgetFeasible = false;
                                }
                            }
                        }
                    }
                    incentiveSummary = buildAuctionIncentiveSummary(
                            "PrivacyTruthfulAuction",
                            totalWinners,
                            sumPay,
                            sumVal,
                            sumWorkerUtil,
                            finiteBudgetTasks > 0 ? sumBudget : Double.POSITIVE_INFINITY,
                            budgetFeasible,
                            totalWinners == 0 ? 1.0 : ((double) irSatisfied / totalWinners)
                    );
                } else if (isStackelbergAlgo && factory instanceof StackelbergIncentiveFactory) {
                    StackelbergIncentiveFactory stackelbergFactory = (StackelbergIncentiveFactory) factory;
                    int totalWinners = 0;
                    double sumPay = 0.0;
                    double sumVal = 0.0;
                    double sumPlatformUtil = 0.0;
                    double sumWorkerUtil = 0.0;
                    double sumBudget = 0.0;
                    int finiteBudgetTasks = 0;
                    int irSatisfied = 0;
                    boolean budgetFeasible = true;
                    for (LiveTask task : targetTasks) {
                        StackelbergIncentiveMechanism.SettlementResult settleResult =
                                stackelbergFactory.settleTask(task);
                        Map<String, Double> perTaskPayments =
                                mapStackelbergPayments(settleResult, availableSnapshot);
                        auctionPaymentsByTask.put(task.getId(), perTaskPayments);
                        if (settleResult != null) {
                            totalWinners += settleResult.getWinnerCount();
                            sumPay += settleResult.getTotalPayment();
                            sumVal += settleResult.getTotalValue();
                            sumPlatformUtil += settleResult.getPlatformUtility();
                            sumWorkerUtil += settleResult.getTotalWorkerUtility();
                            if (!settleResult.isBudgetFeasible()) {
                                budgetFeasible = false;
                            }
                            for (StackelbergIncentiveMechanism.WinnerSettlement ws : settleResult.getWinners()) {
                                if (ws.getPayment() + 1e-9 >= ws.getTrueCost()) {
                                    irSatisfied++;
                                }
                            }
                            if (Double.isFinite(settleResult.getBudgetLimit())
                                    && settleResult.getBudgetLimit() > 0.0) {
                                sumBudget += settleResult.getBudgetLimit();
                                finiteBudgetTasks++;
                            }
                        }
                    }
                    IncentiveMechanismSummary summary = new IncentiveMechanismSummary();
                    summary.setMechanismName("StackelbergIncentive");
                    summary.setWinnerCount(totalWinners);
                    summary.setTotalPayment(LiveRuntimeContext.round4(sumPay));
                    summary.setTotalValue(LiveRuntimeContext.round4(sumVal));
                    summary.setBudgetUtilization(finiteBudgetTasks > 0 && sumBudget > 0.0
                            ? LiveRuntimeContext.round4(sumPay / sumBudget) : 0.0);
                    summary.setBudgetFeasible(budgetFeasible);
                    summary.setPlatformUtility(LiveRuntimeContext.round4(sumPlatformUtil));
                    summary.setTotalWorkerUtility(LiveRuntimeContext.round4(sumWorkerUtil));
                    summary.setAvgWorkerUtility(totalWinners > 0
                            ? LiveRuntimeContext.round4(sumWorkerUtil / totalWinners) : 0.0);
                    summary.setIrSatisfactionRate(totalWinners > 0
                            ? LiveRuntimeContext.round4((double) irSatisfied / totalWinners) : 1.0);
                    summary.setMaxTruthfulnessRegret(0.0);
                    summary.setAvgTruthfulnessRegret(0.0);
                    summary.setTruthfulnessPassRate(1.0);
                    summary.setIncentiveCompatible(true);
                    incentiveSummary = summary;
                }
            } finally {
                if (!savedTrueCoordinates.isEmpty()) {
                    for (Map.Entry<String, Coordinate> entry : savedTrueCoordinates.entrySet()) {
                        LiveParticipant lp = participantsById.get(entry.getKey());
                        if (lp != null) {
                            ctx.setParticipantLocationInternal(lp, entry.getValue());
                        }
                    }
                }
            }
        } finally {
            if (temporarySwitch) {
                kernel.algoSelect(previousAlgo);
            }
        }

        Set<String> dispatchedIdSet = new HashSet<>();
        for (LiveTask t : targetTasks) {
            dispatchedIdSet.add(t.getId());
        }

        // Remove stale edges/assignments for tasks being (re)dispatched
        List<AssignmentEdge> keptEdges = new ArrayList<>();
        for (AssignmentEdge edge : assignments) {
            if (!dispatchedIdSet.contains(edge.getTaskId())) {
                keptEdges.add(edge);
            }
        }
        assignments.clear();
        assignments.addAll(keptEdges);

        for (LiveParticipant p : participantsById.values()) {
            for (String tid : dispatchedIdSet) {
                p.removeAssignedTaskId(tid);
            }
        }

        List<AssignmentEdge> newEdges = new ArrayList<>();
        Map<String, Double> cumulativeAuctionPayments = new LinkedHashMap<>();
        Set<String> distinctAssignedWorkers = new LinkedHashSet<>();
        int dispatchedTaskCount = 0;
        double totalDistance = 0.0;
        double totalCost = 0.0;

        Set<String> assignedTaskIds = new LinkedHashSet<>();
        for (int i = 0; i < targetTasks.size(); i++) {
            LiveTask task = targetTasks.get(i);
            List<Participant> rawAssigned = (scheme != null && i < scheme.size() && scheme.get(i) != null)
                    ? scheme.get(i)
                    : Collections.<Participant>emptyList();

            List<LiveParticipant> assignedWorkers = new ArrayList<>();
            Set<String> seenWorkers = new LinkedHashSet<>();
            V16Models.WorkerTier requiredTier = V16Models.WorkerTier.fromString(
                    task.getMinWorkerTier(), V16Models.WorkerTier.TRAINEE
            );
            for (Participant p : rawAssigned) {
                if (p instanceof LiveParticipant) {
                    LiveParticipant lp = (LiveParticipant) p;
                    V16Models.WorkerTier workerTier = V16Models.WorkerTier.fromString(
                            lp.getWorkerTier(), V16Models.WorkerTier.TRAINEE
                    );
                    if (participantsById.containsKey(lp.getId())
                            && workerTier.meetsMinimum(requiredTier)
                            && seenWorkers.add(lp.getId())) {
                        assignedWorkers.add(lp);
                    }
                }
            }

            if (assignedWorkers.isEmpty()) {
                task.setAssignedParticipantIds(Collections.<String>emptyList());
                continue;
            }

            dispatchedTaskCount++;
            assignedTaskIds.add(task.getId());
            task.setLiveStatus("IN_PROGRESS");
            List<String> assignedIds = new ArrayList<>(assignedWorkers.size());
            Map<String, Double> perTaskAuction = auctionPaymentsByTask.get(task.getId());

            for (LiveParticipant wp : assignedWorkers) {
                assignedIds.add(wp.getId());
                wp.addAssignedTaskId(task.getId());
                wp.touchActive();
                if (task.getAssignmentResponses().get(wp.getId()) != AssignmentResponseStatus.ACCEPTED) {
                    task.setAssignmentResponse(wp.getId(), AssignmentResponseStatus.ASSIGNED);
                }
                distinctAssignedWorkers.add(wp.getId());

                double dist = wp.getLocation().distanceTo(task.getLocation());
                totalDistance += dist;

                Double payment = null;
                if (perTaskAuction != null) {
                    Double settled = perTaskAuction.get(wp.getId());
                    if (settled != null && Double.isFinite(settled.doubleValue())) {
                        payment = Double.valueOf(LiveRuntimeContext.round4(settled.doubleValue()));
                    } else {
                        payment = Double.valueOf(LiveRuntimeContext.round4(wp.getBidCost()));
                    }
                    double prev = cumulativeAuctionPayments.containsKey(wp.getId())
                            ? cumulativeAuctionPayments.get(wp.getId()).doubleValue()
                            : 0.0;
                    cumulativeAuctionPayments.put(
                            wp.getId(),
                            Double.valueOf(LiveRuntimeContext.round4(prev + payment.doubleValue()))
                    );
                    totalCost += payment.doubleValue();
                } else {
                    totalCost += wp.getBidCost();
                }

                AssignmentEdge edge = new AssignmentEdge(
                        task.getId(),
                        wp.getId(),
                        LiveRuntimeContext.round4(dist),
                        payment
                );
                newEdges.add(edge);
                assignments.add(edge);
            }
            task.setAssignedParticipantIds(assignedIds);
        }

        List<UnassignedDiagnostic> diagnostics =
                diagnosticSupport.buildUnassignedDiagnosticsLocked(targetTasks, assignedTaskIds);

        response.setDispatchedTaskCount(dispatchedTaskCount);
        response.setTotalAssignedWorkers(distinctAssignedWorkers.size());
        response.setTotalTravelDistance(LiveRuntimeContext.round4(totalDistance));
        response.setTotalEstimatedCost(LiveRuntimeContext.round4(totalCost));
        response.setEdges(newEdges);
        response.setAuctionPayments(cumulativeAuctionPayments);
        response.setUnassignedDiagnostics(diagnostics);
        if (usePrivacy) {
            response.setMeanPerturbationDistance(Double.valueOf(LiveRuntimeContext.round4(meanPerturbationDistance)));
            double overhead = (baselineTrueDistance <= 1e-6 && totalDistance <= 1e-6)
                    ? 0.0
                    : (totalDistance - baselineTrueDistance) / Math.max(baselineTrueDistance, 1e-6);
            response.setTravelOverheadRatio(Double.valueOf(LiveRuntimeContext.round4(overhead)));
        }
        response.setIncentiveSummary(incentiveSummary);

        ctx.persistLocked();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("algorithm", dispatchAlgo);
        data.put("dispatchedTaskCount", Integer.valueOf(dispatchedTaskCount));
        data.put("totalAssignedWorkers", Integer.valueOf(distinctAssignedWorkers.size()));
        data.put("totalTravelDistance", Double.valueOf(response.getTotalTravelDistance()));
        data.put("totalEstimatedCost", Double.valueOf(response.getTotalEstimatedCost()));
        data.put("edgeCount", Integer.valueOf(newEdges.size()));
        data.put("auctionPaymentCount", Integer.valueOf(cumulativeAuctionPayments.size()));
        data.put("unassignedCount", Integer.valueOf(diagnostics.size()));
        events.add(LiveRuntimeContext.buildEvent(
                "TASKS_DISPATCHED",
                "Dispatched " + dispatchedTaskCount + " task(s) to " + distinctAssignedWorkers.size()
                        + " worker(s) using " + dispatchAlgo
                        + (diagnostics.isEmpty() ? "" : " (" + diagnostics.size() + " unassigned)"),
                data
        ));

        return response;
    }

    public List<UnassignedDiagnostic> diagnoseUnassignedTasks(String selectedTaskId) {
        return diagnosticSupport.diagnoseUnassignedTasks(selectedTaskId);
    }

    public LiveTaskView assignTaskManually(String taskId, ManualAssignRequest request) {
        return assignTaskManually(taskId, request, null);
    }

    public LiveTaskView assignTaskManually(
            String taskId,
            ManualAssignRequest request,
            UserAccountView actor) {
        if (request == null || request.getParticipantIds() == null || request.getParticipantIds().isEmpty()) {
            throw new IllegalArgumentException("participantIds must contain at least one participantId");
        }
        List<String> cleanedIds = LiveRuntimeContext.sanitizeIds(request.getParticipantIds());
        if (cleanedIds.isEmpty()) {
            throw new IllegalArgumentException("participantIds must contain at least one non-blank participantId");
        }
        boolean force = request.getForce() == null || request.getForce().booleanValue();

        LiveTaskView view;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            TaskOwnershipGuard.assertCanManageTask(task, actor);
            if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                throw new IllegalStateException("Cannot manually assign workers to completed or closed task: " + task.getId());
            }

            List<LiveParticipant> resolvedWorkers = new ArrayList<>(cleanedIds.size());
            for (String pid : cleanedIds) {
                resolvedWorkers.add(ctx.requireParticipantLocked(pid));
            }

            if (!force) {
                UnassignedDiagnostic diag = diagnosticSupport.diagnoseSingleTaskLocked(task);
                Map<String, CandidateCheckDetail> detailMap = new LinkedHashMap<>();
                for (CandidateCheckDetail d : diag.getCandidateDetails()) {
                    detailMap.put(d.getParticipantId(), d);
                }
                for (LiveParticipant w : resolvedWorkers) {
                    CandidateCheckDetail detail = detailMap.get(w.getId());
                    if (detail != null && !detail.isEligible()) {
                        throw new IllegalArgumentException(
                                "Worker " + w.getId() + " does not satisfy task constraints (use force=true to override): "
                                        + detail.getReasons()
                        );
                    }
                }
            }

            Set<String> mergedAssignees = new LinkedHashSet<>(task.getAssignedParticipantIds());
            for (LiveParticipant w : resolvedWorkers) {
                mergedAssignees.add(w.getId());
                w.addAssignedTaskId(task.getId());
                w.touchActive();
                if (task.getAssignmentResponses().get(w.getId()) != AssignmentResponseStatus.ACCEPTED) {
                    task.setAssignmentResponse(w.getId(), AssignmentResponseStatus.ASSIGNED);
                }
                ctx.upsertAssignmentEdgeLocked(task, w, null);
            }
            task.setAssignedParticipantIds(new ArrayList<>(mergedAssignees));
            if ("READY".equals(task.getLiveStatus())) {
                task.setLiveStatus("IN_PROGRESS");
            }
            ctx.persistLocked();
            view = ctx.toTaskViewLocked(task);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("participantIds", cleanedIds);
            data.put("force", Boolean.valueOf(force));
            data.put("note", request.getNote());
            events.add(LiveRuntimeContext.buildEvent(
                    "TASK_MANUALLY_ASSIGNED",
                    "Manually assigned task " + task.getId() + " to " + cleanedIds,
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return view;
    }

    public List<LiveTaskView> listOpenTasks(String participantId) {
        return listOpenTasks(participantId, null);
    }

    public List<LiveTaskView> listOpenTasks(String participantId, String workspaceId) {
        String filterPid = (participantId == null || participantId.trim().isEmpty())
                ? null
                : participantId.trim();
        ctx.getLock().readLock().lock();
        try {
            List<LiveTaskView> result = new ArrayList<>();
            for (LiveTask task : ctx.getTasksById().values()) {
                if (task.isDeleted()) {
                    continue;
                }
                if (!LiveRuntimeContext.matchesWorkspace(task.getWorkspaceId(), workspaceId)) {
                    continue;
                }
                if (!task.isOpenForClaim()) {
                    continue;
                }
                if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                    continue;
                }
                if (filterPid != null && task.getAssignedParticipantIds().contains(filterPid)) {
                    continue;
                }
                result.add(ctx.toTaskViewLocked(task));
            }
            return result;
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public LiveTaskView claimTask(String taskId, WorkerClaimRequest request) {
        return claimTask(taskId, request, null);
    }

    public LiveTaskView claimTask(String taskId, WorkerClaimRequest request, String actorUserId) {
        if (request == null || request.getParticipantId() == null || request.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        String pid = request.getParticipantId().trim();
        LiveTaskView view;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                throw new IllegalStateException("Cannot claim completed or closed task: " + task.getId());
            }
            if (!task.isOpenForClaim()) {
                throw new IllegalStateException("Task is not open for self-claim: " + task.getId());
            }
            LiveParticipant worker = ctx.requireParticipantLocked(pid);
            TaskOwnershipGuard.assertNotSelfClaim(task, worker, actorUserId);
            V16Models.WorkerTier requiredTier = V16Models.WorkerTier.fromString(
                    task.getMinWorkerTier(), V16Models.WorkerTier.TRAINEE
            );
            V16Models.WorkerTier workerTier = V16Models.WorkerTier.fromString(
                    worker.getWorkerTier(), V16Models.WorkerTier.TRAINEE
            );
            if (!workerTier.meetsMinimum(requiredTier)) {
                throw new IllegalArgumentException(
                        "该任务要求工人等级至少为 " + requiredTier.name()
                                + "，当前等级为 " + workerTier.name()
                                + " / Task requires minimum worker tier " + requiredTier.name()
                                + ", current tier is " + workerTier.name()
                );
            }

            Set<String> merged = new LinkedHashSet<>(task.getAssignedParticipantIds());
            merged.add(worker.getId());
            task.setAssignedParticipantIds(new ArrayList<>(merged));
            task.setAssignmentResponse(worker.getId(), AssignmentResponseStatus.ACCEPTED);
            if ("READY".equals(task.getLiveStatus())) {
                task.setLiveStatus("IN_PROGRESS");
            }
            worker.addAssignedTaskId(task.getId());
            worker.touchActive();
            ctx.upsertAssignmentEdgeLocked(task, worker, null);
            ctx.persistLocked();
            view = ctx.toTaskViewLocked(task);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("participantId", worker.getId());
            data.put("participantName", worker.getName());
            events.add(LiveRuntimeContext.buildEvent(
                    "TASK_CLAIMED",
                    "Worker " + worker.getName() + " (" + worker.getId() + ") claimed task " + task.getId(),
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return view;
    }

    public LiveTaskView respondToAssignment(String taskId, WorkerRespondRequest request) {
        if (request == null || request.getParticipantId() == null || request.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        if (request.getAction() == null || request.getAction().trim().isEmpty()) {
            throw new IllegalArgumentException("action must be ACCEPT or DECLINE");
        }
        String action = request.getAction().trim().toUpperCase(Locale.ROOT);
        if (!"ACCEPT".equals(action) && !"DECLINE".equals(action)) {
            throw new IllegalArgumentException("Invalid response action '" + request.getAction() + "'. Expected ACCEPT or DECLINE.");
        }
        String pid = request.getParticipantId().trim();

        LiveTaskView view;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                throw new IllegalStateException("Cannot respond to completed or closed task: " + task.getId());
            }
            LiveParticipant worker = ctx.requireParticipantLocked(pid);

            if ("ACCEPT".equals(action)) {
                if (!task.getAssignedParticipantIds().contains(worker.getId())) {
                    throw new IllegalStateException(
                            "Participant " + worker.getId() + " is not assigned to task " + task.getId()
                    );
                }
                task.setAssignmentResponse(worker.getId(), AssignmentResponseStatus.ACCEPTED);
                if ("READY".equals(task.getLiveStatus())) {
                    task.setLiveStatus("IN_PROGRESS");
                }
                worker.touchActive();
                ctx.persistLocked();
                view = ctx.toTaskViewLocked(task);

                Map<String, Object> data = new LinkedHashMap<>();
                data.put("taskId", task.getId());
                data.put("participantId", worker.getId());
                data.put("action", "ACCEPT");
                data.put("reason", request.getReason());
                events.add(LiveRuntimeContext.buildEvent(
                        "ASSIGNMENT_ACCEPTED",
                        "Worker " + worker.getName() + " accepted task " + task.getId(),
                        data
                ));
            } else {
                task.setAssignmentResponse(worker.getId(), AssignmentResponseStatus.DECLINED);
                List<String> remaining = new ArrayList<>();
                for (String assignedId : task.getAssignedParticipantIds()) {
                    if (!worker.getId().equals(assignedId)) {
                        remaining.add(assignedId);
                    }
                }
                task.setAssignedParticipantIds(remaining);
                worker.removeAssignedTaskId(task.getId());
                ctx.removeAssignmentEdgeLocked(task.getId(), worker.getId());
                if (remaining.isEmpty() && "IN_PROGRESS".equals(task.getLiveStatus())) {
                    task.setLiveStatus("READY");
                }
                worker.touchActive();
                ctx.persistLocked();
                view = ctx.toTaskViewLocked(task);

                Map<String, Object> data = new LinkedHashMap<>();
                data.put("taskId", task.getId());
                data.put("participantId", worker.getId());
                data.put("action", "DECLINE");
                data.put("reason", request.getReason());
                data.put("taskStatus", task.getLiveStatus());
                events.add(LiveRuntimeContext.buildEvent(
                        "ASSIGNMENT_DECLINED",
                        "Worker " + worker.getName() + " declined task " + task.getId()
                                + (remaining.isEmpty() ? " (returned to READY)" : ""),
                        data
                ));
            }
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return view;
    }

    public void assignBundleIdToTasks(List<String> taskIds, String bundleId) {
        if (taskIds == null || taskIds.isEmpty()) {
            return;
        }
        ctx.getLock().writeLock().lock();
        try {
            boolean modified = false;
            for (String rawId : taskIds) {
                if (rawId == null || rawId.trim().isEmpty()) {
                    continue;
                }
                LiveTask task = ctx.getTasksById().get(rawId.trim());
                if (task != null) {
                    task.setBundleId(bundleId);
                    modified = true;
                }
            }
            if (modified) {
                ctx.persistLocked();
            }
        } finally {
            ctx.getLock().writeLock().unlock();
        }
    }

    public void clearBundleIdFromTasks(String bundleId) {
        if (bundleId == null || bundleId.trim().isEmpty()) {
            return;
        }
        String target = bundleId.trim();
        ctx.getLock().writeLock().lock();
        try {
            boolean modified = false;
            for (LiveTask task : ctx.getTasksById().values()) {
                if (target.equals(task.getBundleId())) {
                    task.setBundleId(null);
                    modified = true;
                }
            }
            if (modified) {
                ctx.persistLocked();
            }
        } finally {
            ctx.getLock().writeLock().unlock();
        }
    }

    public List<LiveTaskView> claimBundleTasksAtomically(List<String> taskIds, String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        if (taskIds == null || taskIds.isEmpty()) {
            throw new IllegalStateException("Bundle has no tasks to claim");
        }
        List<LiveTaskView> claimedViews = new ArrayList<>();
        ctx.getLock().writeLock().lock();
        try {
            LiveParticipant worker = ctx.requireParticipantLocked(participantId);
            List<LiveTask> claimable = new ArrayList<>();
            for (String rawId : taskIds) {
                if (rawId == null || rawId.trim().isEmpty()) {
                    continue;
                }
                LiveTask task = ctx.getTasksById().get(rawId.trim());
                if (task == null) {
                    continue;
                }
                if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                    continue;
                }
                if (!task.isOpenForClaim()) {
                    continue;
                }
                V16Models.WorkerTier reqTier = V16Models.WorkerTier.fromString(
                        task.getMinWorkerTier(), V16Models.WorkerTier.TRAINEE
                );
                V16Models.WorkerTier wTier = V16Models.WorkerTier.fromString(
                        worker.getWorkerTier(), V16Models.WorkerTier.TRAINEE
                );
                if (!wTier.meetsMinimum(reqTier)) {
                    throw new IllegalArgumentException(
                            "任务 " + task.getId() + " 要求工人等级至少为 " + reqTier.name()
                                    + "，当前等级为 " + wTier.name()
                    );
                }
                claimable.add(task);
            }
            if (claimable.isEmpty()) {
                throw new IllegalStateException("No open claimable tasks remain in bundle");
            }
            for (LiveTask task : claimable) {
                Set<String> merged = new LinkedHashSet<>(task.getAssignedParticipantIds());
                merged.add(worker.getId());
                task.setAssignedParticipantIds(new ArrayList<>(merged));
                task.setAssignmentResponse(worker.getId(), AssignmentResponseStatus.ACCEPTED);
                if ("READY".equals(task.getLiveStatus())) {
                    task.setLiveStatus("IN_PROGRESS");
                }
                worker.addAssignedTaskId(task.getId());
                ctx.upsertAssignmentEdgeLocked(task, worker, null);
                claimedViews.add(ctx.toTaskViewLocked(task));
            }
            worker.touchActive();
            ctx.persistLocked();
        } finally {
            ctx.getLock().writeLock().unlock();
        }
        return claimedViews;
    }

    public V15Models.InterruptTaskResponse interruptAndReassignTask(
            String taskId,
            V15Models.InterruptTaskRequest request) {
        V15Models.InterruptTaskResponse response = new V15Models.InterruptTaskResponse();
        List<ServerEventPayload> events = new ArrayList<>();
        Map<String, LiveParticipant> participantsById = ctx.getParticipantsById();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                throw new IllegalStateException("Cannot interrupt completed or closed task: " + task.getId());
            }

            InterruptManager interruptManager = ctx.getKernel().getInterruptManager();
            interruptManager.requestInterrupt(task.getId());
            boolean flagged = interruptManager.isInterrupted(task.getId());
            try {
                long now = System.currentTimeMillis();
                String reason = (request != null && request.getReason() != null && !request.getReason().trim().isEmpty())
                        ? request.getReason().trim()
                        : "MANUAL_INTERRUPT";
                boolean requeue = request == null || request.getRequeue() == null || request.getRequeue().booleanValue();
                boolean autoRedispatch = request == null
                        || request.getAutoRedispatch() == null
                        || request.getAutoRedispatch().booleanValue();

                List<String> previousAssignees = new ArrayList<>(task.getAssignedParticipantIds());
                Set<String> excludedIds = new LinkedHashSet<>(previousAssignees);
                if (request != null && request.getExcludeParticipantId() != null
                        && !request.getExcludeParticipantId().trim().isEmpty()) {
                    excludedIds.add(request.getExcludeParticipantId().trim());
                }

                task.setInterruptedAt(Long.valueOf(now));
                task.setInterruptReason(reason);
                int nextReassignCount = task.getReassignCount() + 1;
                task.setReassignCount(nextReassignCount);
                int maxReassign = (task.getMaxReassignCount() != null && task.getMaxReassignCount().intValue() >= 0)
                        ? task.getMaxReassignCount().intValue()
                        : 3;

                // Release all previous assignees cleanly
                for (String pid : previousAssignees) {
                    LiveParticipant prev = participantsById.get(pid);
                    if (prev != null) {
                        prev.removeAssignedTaskId(task.getId());
                    }
                    ctx.removeAssignmentEdgeLocked(task.getId(), pid);
                    task.setAssignmentResponse(pid, null);
                }
                task.setAssignedParticipantIds(Collections.<String>emptyList());

                if (requeue) {
                    task.setLiveStatus("READY");
                    if (task.getSlaMinutes() != null && task.getSlaMinutes().intValue() > 0) {
                        task.setExpiresAt(Long.valueOf(now + task.getSlaMinutes().longValue() * 60_000L));
                    } else if (task.getExpiresAt() != null && task.getExpiresAt().longValue() <= now) {
                        task.setExpiresAt(Long.valueOf(now + 30L * 60_000L));
                    }
                }

                Map<String, Object> interruptData = new LinkedHashMap<>();
                interruptData.put("taskId", task.getId());
                interruptData.put("reason", reason);
                interruptData.put("previousAssignees", previousAssignees);
                interruptData.put("reassignCount", Integer.valueOf(nextReassignCount));
                interruptData.put("requeued", Boolean.valueOf(requeue));
                events.add(LiveRuntimeContext.buildEvent(
                        "TASK_INTERRUPTED",
                        "Interrupted task " + task.getId() + " (" + reason + "), released " + previousAssignees,
                        interruptData
                ));

                boolean redispatched = false;
                List<String> newAssignees = new ArrayList<>();
                if (requeue && autoRedispatch && nextReassignCount <= maxReassign) {
                    Map<String, Participant.ParticipantStatus> savedStatuses = new LinkedHashMap<>();
                    for (LiveParticipant candidate : participantsById.values()) {
                        boolean shouldExclude = excludedIds.contains(candidate.getId())
                                || candidate.getBatteryLevel() <= 5.0;
                        if (shouldExclude && candidate.getStatus() != Participant.ParticipantStatus.DISABLED) {
                            savedStatuses.put(candidate.getId(), candidate.getStatus());
                            candidate.setStatus(Participant.ParticipantStatus.DISABLED);
                        }
                    }
                    try {
                        DispatchRequest redispatchReq = new DispatchRequest();
                        redispatchReq.setTaskIds(Collections.singletonList(task.getId()));
                        dispatchLocked(redispatchReq, events);
                        newAssignees = new ArrayList<>(task.getAssignedParticipantIds());
                        if (!newAssignees.isEmpty()) {
                            redispatched = true;
                            Map<String, Object> reassignData = new LinkedHashMap<>();
                            reassignData.put("taskId", task.getId());
                            reassignData.put("reason", reason);
                            reassignData.put("previousAssignees", previousAssignees);
                            reassignData.put("newAssignees", newAssignees);
                            reassignData.put("reassignCount", Integer.valueOf(nextReassignCount));
                            events.add(LiveRuntimeContext.buildEvent(
                                    "TASK_REASSIGNED",
                                    "Reassigned interrupted task " + task.getId() + " to " + newAssignees,
                                    reassignData
                            ));
                        }
                    } finally {
                        for (Map.Entry<String, Participant.ParticipantStatus> entry : savedStatuses.entrySet()) {
                            LiveParticipant p = participantsById.get(entry.getKey());
                            if (p != null) {
                                p.setStatus(entry.getValue());
                            }
                        }
                    }
                }

                ctx.persistLocked();

                response.setTaskId(task.getId());
                response.setInterrupted(flagged);
                response.setRequeued(requeue);
                response.setRedispatched(redispatched);
                response.setReassignCount(task.getReassignCount());
                response.setPreviousAssignees(previousAssignees);
                response.setNewAssignees(newAssignees);
                response.setReason(reason);
            } finally {
                interruptManager.clearInterrupt(task.getId());
            }
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return response;
    }

    public V15Models.SlaSweepResponse sweepSlaViolations() {
        long now = System.currentTimeMillis();
        int checkedTasks = 0;
        List<String[]> violations = new ArrayList<>();

        ctx.getLock().readLock().lock();
        try {
            for (LiveTask task : ctx.getTasksById().values()) {
                if (!"IN_PROGRESS".equals(task.getLiveStatus())) {
                    continue;
                }
                checkedTasks++;
                int maxReassign = (task.getMaxReassignCount() != null && task.getMaxReassignCount().intValue() >= 0)
                        ? task.getMaxReassignCount().intValue()
                        : 3;
                if (task.getReassignCount() >= maxReassign) {
                    continue;
                }

                String reason = null;
                String offendingParticipantId = null;
                if (task.getExpiresAt() != null && task.getExpiresAt().longValue() <= now) {
                    reason = "SLA_TIMEOUT";
                } else {
                    for (String pid : task.getAssignedParticipantIds()) {
                        LiveParticipant assignee = ctx.getParticipantsById().get(pid);
                        if (assignee == null || assignee.getStatus() == Participant.ParticipantStatus.DISABLED) {
                            reason = "ASSIGNEE_OFFLINE";
                            offendingParticipantId = pid;
                            break;
                        }
                        if (assignee.getBatteryLevel() <= 5.0) {
                            reason = "ASSIGNEE_LOW_BATTERY";
                            offendingParticipantId = pid;
                            break;
                        }
                    }
                }
                if (reason != null) {
                    violations.add(new String[]{task.getId(), reason, offendingParticipantId});
                }
            }
        } finally {
            ctx.getLock().readLock().unlock();
        }

        V15Models.SlaSweepResponse sweep = new V15Models.SlaSweepResponse();
        sweep.setCheckedTasks(checkedTasks);
        List<V15Models.InterruptTaskResponse> interruptEvents = new ArrayList<>();
        int interruptedCount = 0;
        int redispatchedCount = 0;
        for (String[] violation : violations) {
            V15Models.InterruptTaskRequest req = new V15Models.InterruptTaskRequest();
            req.setReason(violation[1]);
            req.setRequeue(Boolean.TRUE);
            req.setAutoRedispatch(Boolean.TRUE);
            req.setExcludeParticipantId(violation[2]);
            try {
                V15Models.InterruptTaskResponse res = interruptAndReassignTask(violation[0], req);
                interruptEvents.add(res);
                if (res.isInterrupted()) {
                    interruptedCount++;
                }
                if (res.isRedispatched()) {
                    redispatchedCount++;
                }
            } catch (IllegalStateException | NoSuchElementException ex) {
                LOGGER.debug("Skipping SLA interrupt for task {}: {}", violation[0], ex.getMessage());
            }
        }
        sweep.setInterruptedCount(interruptedCount);
        sweep.setRedispatchedCount(redispatchedCount);
        sweep.setEvents(interruptEvents);
        return sweep;
    }

    private List<List<Participant>> computeTierGatedAssignmentSchemeLocked(List<LiveTask> targetTasks) {
        CrowdKernel kernel = ctx.getKernel();
        Map<String, LiveParticipant> participantsById = ctx.getParticipantsById();
        boolean hasTierGate = false;
        for (LiveTask task : targetTasks) {
            if (V16Models.WorkerTier.fromString(task.getMinWorkerTier(), V16Models.WorkerTier.TRAINEE).rank() > 0) {
                hasTierGate = true;
                break;
            }
        }
        if (!hasTierGate) {
            return kernel.getTaskAssignmentScheme(new ArrayList<Task>(targetTasks));
        }

        List<List<Participant>> combined = new ArrayList<>(Collections.<List<Participant>>nCopies(
                targetTasks.size(), Collections.<Participant>emptyList()
        ));
        Map<V16Models.WorkerTier, List<Integer>> indicesByTier = new LinkedHashMap<>();
        for (int i = 0; i < targetTasks.size(); i++) {
            V16Models.WorkerTier req = V16Models.WorkerTier.fromString(
                    targetTasks.get(i).getMinWorkerTier(), V16Models.WorkerTier.TRAINEE
            );
            indicesByTier.computeIfAbsent(req, k -> new ArrayList<Integer>()).add(Integer.valueOf(i));
        }

        for (Map.Entry<V16Models.WorkerTier, List<Integer>> entry : indicesByTier.entrySet()) {
            V16Models.WorkerTier reqTier = entry.getKey();
            List<Integer> idxs = entry.getValue();
            ArrayList<Task> tierBatch = new ArrayList<>(idxs.size());
            for (Integer idx : idxs) {
                tierBatch.add(targetTasks.get(idx.intValue()));
            }
            Map<String, Participant.ParticipantStatus> savedStatuses = new LinkedHashMap<>();
            if (reqTier.rank() > 0) {
                for (LiveParticipant p : participantsById.values()) {
                    V16Models.WorkerTier actual = V16Models.WorkerTier.fromString(
                            p.getWorkerTier(), V16Models.WorkerTier.TRAINEE
                    );
                    if (!actual.meetsMinimum(reqTier) && p.getStatus() != Participant.ParticipantStatus.DISABLED) {
                        savedStatuses.put(p.getId(), p.getStatus());
                        p.setStatus(Participant.ParticipantStatus.DISABLED);
                    }
                }
            }
            try {
                boolean anyAvailable = false;
                for (LiveParticipant p : participantsById.values()) {
                    if (p.available()) {
                        anyAvailable = true;
                        break;
                    }
                }
                if (anyAvailable) {
                    List<List<Participant>> subScheme = kernel.getTaskAssignmentScheme(tierBatch);
                    for (int k = 0; k < idxs.size(); k++) {
                        List<Participant> assigned = (subScheme != null && k < subScheme.size() && subScheme.get(k) != null)
                                ? subScheme.get(k)
                                : Collections.<Participant>emptyList();
                        combined.set(idxs.get(k).intValue(), assigned);
                    }
                }
            } finally {
                for (Map.Entry<String, Participant.ParticipantStatus> saved : savedStatuses.entrySet()) {
                    LiveParticipant p = participantsById.get(saved.getKey());
                    if (p != null) {
                        p.setStatus(saved.getValue());
                    }
                }
            }
        }
        return combined;
    }

    private double computeTrueSchemeDistanceLocked(
            List<LiveTask> targetTasks,
            List<List<Participant>> scheme) {
        if (scheme == null || targetTasks == null || targetTasks.isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        for (int i = 0; i < targetTasks.size() && i < scheme.size(); i++) {
            LiveTask task = targetTasks.get(i);
            List<Participant> assigned = scheme.get(i);
            if (assigned == null || assigned.isEmpty()) {
                continue;
            }
            Set<String> seen = new LinkedHashSet<>();
            for (Participant p : assigned) {
                if (p instanceof LiveParticipant) {
                    LiveParticipant lp = (LiveParticipant) p;
                    if (ctx.getParticipantsById().containsKey(lp.getId()) && seen.add(lp.getId())) {
                        total += lp.getLocation().distanceTo(task.getLocation());
                    }
                }
            }
        }
        return total;
    }

    private static Map<String, Double> mapAuctionPayments(
            TruthfulAuctionMechanism.AuctionResult auctionResult,
            List<Participant> availableSnapshot) {
        Map<String, Double> result = new LinkedHashMap<>();
        if (auctionResult == null || auctionResult.getWinners().isEmpty()) {
            return result;
        }
        for (TruthfulAuctionMechanism.WinnerSettlement ws : auctionResult.getWinners()) {
            String bidderId = ws.getBidderId();
            if (bidderId != null && bidderId.startsWith("worker-")) {
                try {
                    int idx = Integer.parseInt(bidderId.substring("worker-".length()));
                    if (idx >= 1 && idx <= availableSnapshot.size()) {
                        Participant p = availableSnapshot.get(idx - 1);
                        if (p instanceof LiveParticipant) {
                            result.put(((LiveParticipant) p).getId(), Double.valueOf(ws.getPayment()));
                        }
                    }
                } catch (NumberFormatException ignored) {
                    // Ignore non-numeric bidder id
                }
            }
        }
        return result;
    }

    private static Map<String, Double> mapStackelbergPayments(
            StackelbergIncentiveMechanism.SettlementResult settleResult,
            List<Participant> availableSnapshot) {
        Map<String, Double> result = new LinkedHashMap<>();
        if (settleResult == null || settleResult.getWinners().isEmpty()) {
            return result;
        }
        for (StackelbergIncentiveMechanism.WinnerSettlement ws : settleResult.getWinners()) {
            String bidderId = ws.getBidderId();
            if (bidderId != null && bidderId.startsWith("worker-")) {
                try {
                    int idx = Integer.parseInt(bidderId.substring("worker-".length()));
                    if (idx >= 1 && idx <= availableSnapshot.size()) {
                        Participant p = availableSnapshot.get(idx - 1);
                        if (p instanceof LiveParticipant) {
                            result.put(((LiveParticipant) p).getId(), Double.valueOf(ws.getPayment()));
                        }
                    }
                } catch (NumberFormatException ignored) {
                    // Ignore non-numeric bidder id
                }
            }
        }
        return result;
    }

    private static IncentiveMechanismSummary buildAuctionIncentiveSummary(
            String mechanismName,
            int totalWinners,
            double totalPayment,
            double totalValue,
            double totalWorkerUtility,
            double budgetLimit,
            boolean budgetFeasible,
            double irSatisfactionRate) {
        IncentiveMechanismSummary summary = new IncentiveMechanismSummary();
        summary.setMechanismName(mechanismName);
        summary.setWinnerCount(totalWinners);
        summary.setTotalPayment(LiveRuntimeContext.round4(totalPayment));
        summary.setTotalValue(LiveRuntimeContext.round4(totalValue));
        double utilization = (Double.isFinite(budgetLimit) && budgetLimit > 0.0)
                ? LiveRuntimeContext.round4(totalPayment / budgetLimit)
                : 0.0;
        summary.setBudgetUtilization(utilization);
        summary.setBudgetFeasible(budgetFeasible);
        double unitValuation = (totalValue > 1e-9 && totalPayment > 0.0)
                ? Math.max(20.0, (totalPayment / totalValue) * 1.5)
                : 20.0;
        double platformUtility = totalWinners > 0 ? Math.max(0.0, unitValuation * totalValue - totalPayment) : 0.0;
        summary.setPlatformUtility(LiveRuntimeContext.round4(platformUtility));
        summary.setTotalWorkerUtility(LiveRuntimeContext.round4(totalWorkerUtility));
        summary.setAvgWorkerUtility(totalWinners > 0 ? LiveRuntimeContext.round4(totalWorkerUtility / totalWinners) : 0.0);
        summary.setIrSatisfactionRate(LiveRuntimeContext.round4(irSatisfactionRate));
        summary.setMaxTruthfulnessRegret(0.0);
        summary.setAvgTruthfulnessRegret(0.0);
        summary.setTruthfulnessPassRate(1.0);
        summary.setIncentiveCompatible(true);
        return summary;
    }
}
