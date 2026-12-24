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

import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.server.model.CandidateCheckDetail;
import cn.crowdos.server.model.UnassignedDiagnostic;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.service.LiveParticipant;
import cn.crowdos.server.service.LiveTask;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Constraint eligibility evaluator and unassigned-task diagnostic builder supporting
 * {@link DispatchOrchestrationDelegate}.
 */
public class DispatchDiagnosticSupport {

    private final LiveRuntimeContext ctx;

    public DispatchDiagnosticSupport(LiveRuntimeContext ctx) {
        this.ctx = ctx;
    }

    public List<UnassignedDiagnostic> diagnoseUnassignedTasks(String selectedTaskId) {
        ctx.getLock().readLock().lock();
        try {
            List<LiveTask> targets = new ArrayList<>();
            if (selectedTaskId != null && !selectedTaskId.trim().isEmpty()) {
                LiveTask t = ctx.getTasksById().get(selectedTaskId.trim());
                if (t != null && !"COMPLETED".equals(t.getLiveStatus()) && !"CLOSED".equals(t.getLiveStatus())) {
                    targets.add(t);
                }
            }
            if (targets.isEmpty()) {
                for (LiveTask task : ctx.getTasksById().values()) {
                    if ("READY".equals(task.getLiveStatus())
                            || ("IN_PROGRESS".equals(task.getLiveStatus())
                            && task.getAssignedParticipantIds().isEmpty())) {
                        targets.add(task);
                    }
                }
            }
            return buildUnassignedDiagnosticsLocked(targets, Collections.<String>emptySet());
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public List<UnassignedDiagnostic> buildUnassignedDiagnosticsLocked(
            List<LiveTask> targetTasks,
            Set<String> assignedTaskIds) {
        List<UnassignedDiagnostic> diagnostics = new ArrayList<>();
        if (targetTasks == null || targetTasks.isEmpty()) {
            return diagnostics;
        }
        for (LiveTask task : targetTasks) {
            if (task == null || assignedTaskIds.contains(task.getId())) {
                continue;
            }
            diagnostics.add(diagnoseSingleTaskLocked(task));
        }
        return diagnostics;
    }

    public UnassignedDiagnostic diagnoseSingleTaskLocked(LiveTask task) {
        Map<String, LiveTask> tasksById = ctx.getTasksById();
        Map<String, LiveParticipant> participantsById = ctx.getParticipantsById();

        // 1. Check unmet task dependencies
        List<String> unmetDeps = new ArrayList<>();
        for (String depId : task.getDependencyTaskIds()) {
            LiveTask dep = tasksById.get(depId);
            if (dep == null || (!"COMPLETED".equals(dep.getLiveStatus()) && !"CLOSED".equals(dep.getLiveStatus()))) {
                unmetDeps.add(depId);
            }
        }
        if (!unmetDeps.isEmpty()) {
            String summary = "前置依赖未完成 " + unmetDeps + "，请先完成前置任务。/ Unmet task dependencies "
                    + unmetDeps + ".";
            return new UnassignedDiagnostic(
                    task.getId(),
                    task.getTitle(),
                    "DEPENDENCY_UNMET",
                    summary,
                    Collections.<CandidateCheckDetail>emptyList()
            );
        }

        // 2. Check worker availability & per-worker constraint eligibility
        int onlineCount = 0;
        for (LiveParticipant w : participantsById.values()) {
            if (w.getStatus() != Participant.ParticipantStatus.DISABLED) {
                onlineCount++;
            }
        }
        if (participantsById.isEmpty() || onlineCount == 0) {
            List<CandidateCheckDetail> details = new ArrayList<>(participantsById.size());
            for (LiveParticipant w : participantsById.values()) {
                details.add(new CandidateCheckDetail(
                        w.getId(),
                        w.getName(),
                        false,
                        Collections.singletonList("WORKER_NOT_AVAILABLE: 工人当前离线 (" + w.getStatus().name()
                                + ") / Worker is offline")
                ));
            }
            String summary = "当前没有在线工人（在线 0/" + participantsById.size()
                    + "），请先扫码接入真人或投放虚拟工人。/ No online workers available (0/"
                    + participantsById.size() + ").";
            return new UnassignedDiagnostic(task.getId(), task.getTitle(), "NO_WORKERS_ONLINE", summary, details);
        }

        List<CandidateCheckDetail> candidateDetails = new ArrayList<>(participantsById.size());
        Map<String, Integer> reasonCounts = new LinkedHashMap<>();
        int eligibleCount = 0;

        for (LiveParticipant w : participantsById.values()) {
            List<String> reasons = new ArrayList<>();
            List<String> codes = new ArrayList<>();

            if (!w.available()) {
                codes.add("WORKER_NOT_AVAILABLE");
                reasons.add("WORKER_NOT_AVAILABLE: 状态为 " + w.getStatus().name()
                        + " / Worker status is " + w.getStatus().name());
            }

            V16Models.WorkerTier requiredTier = V16Models.WorkerTier.fromString(
                    task.getMinWorkerTier(), V16Models.WorkerTier.TRAINEE
            );
            V16Models.WorkerTier actualTier = V16Models.WorkerTier.fromString(
                    w.getWorkerTier(), V16Models.WorkerTier.TRAINEE
            );
            if (!actualTier.meetsMinimum(requiredTier)) {
                codes.add("WORKER_TIER_TOO_LOW");
                reasons.add("WORKER_TIER_TOO_LOW: 工人等级不足 (" + actualTier.name()
                        + " < " + requiredTier.name() + ") / Worker tier too low");
            }

            if (!task.getAllowedNodeTypes().isEmpty()
                    && !task.getAllowedNodeTypes().contains(w.getNodeType().name())) {
                codes.add("NODE_TYPE_MISMATCH");
                reasons.add("NODE_TYPE_MISMATCH: 需要节点类型 " + task.getAllowedNodeTypes()
                        + "，当前为 " + w.getNodeType().name()
                        + " / Requires " + task.getAllowedNodeTypes() + ", got " + w.getNodeType().name());
            }

            if (w.isDepleted()
                    || (task.getMinBatteryLevel() != null
                    && w.getBatteryLevel() + 1e-9 < task.getMinBatteryLevel().doubleValue())) {
                double reqBatt = task.getMinBatteryLevel() != null ? task.getMinBatteryLevel().doubleValue() : 1.0;
                codes.add("LOW_BATTERY");
                reasons.add(String.format(Locale.US,
                        "LOW_BATTERY: 电量不足 (%.1f%% < %.1f%%) / Battery too low",
                        w.getBatteryLevel(), reqBatt));
            } else if (task.getRequiredRange() != null) {
                double remainingRange = w.getMaxRange() * (w.getBatteryLevel() / 100.0);
                if (remainingRange + 1e-9 < task.getRequiredRange().doubleValue()) {
                    codes.add("LOW_BATTERY");
                    reasons.add(String.format(Locale.US,
                            "LOW_BATTERY: 剩余航程不足 (%.1f < %.1f) / Insufficient remaining range",
                            remainingRange, task.getRequiredRange().doubleValue()));
                }
            }

            if (!task.getRequiredSkills().isEmpty()) {
                Set<String> workerSkills = new HashSet<>(w.getSkills());
                List<String> missing = new ArrayList<>();
                for (String reqSkill : task.getRequiredSkills()) {
                    if (!workerSkills.contains(reqSkill)) {
                        missing.add(reqSkill);
                    }
                }
                if (!missing.isEmpty()) {
                    codes.add("MISSING_SKILLS");
                    reasons.add("MISSING_SKILLS: 缺少技能 " + missing + " / Missing required skills " + missing);
                }
            }

            double dist = w.getLocation().distanceTo(task.getLocation());
            if (dist > task.getRadius() + 1e-9) {
                codes.add("OUT_OF_RANGE");
                reasons.add(String.format(Locale.US,
                        "OUT_OF_RANGE: 距离超范围 (%.2f > 半径 %.2f) / Distance exceeds radius",
                        dist, task.getRadius()));
            }

            if (task.getMaxBudget() != null && w.getBidCost() > task.getMaxBudget().doubleValue() + 1e-9) {
                codes.add("EXCEEDS_BUDGET");
                reasons.add(String.format(Locale.US,
                        "EXCEEDS_BUDGET: 报价超预算 (%.2f > %.2f) / Bid exceeds budget",
                        w.getBidCost(), task.getMaxBudget().doubleValue()));
            }

            if (task.getMinReliability() != null
                    && w.getReliability() + 1e-9 < task.getMinReliability().doubleValue()) {
                codes.add("LOW_RELIABILITY");
                reasons.add(String.format(Locale.US,
                        "LOW_RELIABILITY: 可靠度不足 (%.2f < %.2f) / Reliability below minimum",
                        w.getReliability(), task.getMinReliability().doubleValue()));
            }

            if (task.getMinSpeed() != null && w.getSpeed() + 1e-9 < task.getMinSpeed().doubleValue()) {
                codes.add("NODE_TYPE_MISMATCH");
                reasons.add(String.format(Locale.US,
                        "NODE_TYPE_MISMATCH: 移动速度不足 (%.1f < %.1f) / Speed below minimum",
                        w.getSpeed(), task.getMinSpeed().doubleValue()));
            }
            if (task.getMinSensingRadius() != null
                    && w.getSensingRadius() + 1e-9 < task.getMinSensingRadius().doubleValue()) {
                codes.add("NODE_TYPE_MISMATCH");
                reasons.add(String.format(Locale.US,
                        "NODE_TYPE_MISMATCH: 感知半径不足 (%.1f < %.1f) / Sensing radius below minimum",
                        w.getSensingRadius(), task.getMinSensingRadius().doubleValue()));
            }
            if (task.getMinPayloadCapacity() != null
                    && w.getPayloadCapacity() + 1e-9 < task.getMinPayloadCapacity().doubleValue()) {
                codes.add("NODE_TYPE_MISMATCH");
                reasons.add(String.format(Locale.US,
                        "NODE_TYPE_MISMATCH: 载荷能力不足 (%.1f < %.1f) / Payload capacity below minimum",
                        w.getPayloadCapacity(), task.getMinPayloadCapacity().doubleValue()));
            }

            boolean eligible = reasons.isEmpty();
            if (eligible) {
                eligibleCount++;
            } else {
                Set<String> uniqueCodes = new LinkedHashSet<>(codes);
                for (String code : uniqueCodes) {
                    Integer prev = reasonCounts.get(code);
                    reasonCounts.put(code, Integer.valueOf(prev == null ? 1 : prev.intValue() + 1));
                }
            }
            candidateDetails.add(new CandidateCheckDetail(w.getId(), w.getName(), eligible, reasons));
        }

        String primaryCode;
        if (eligibleCount > 0) {
            if (!reasonCounts.isEmpty()) {
                primaryCode = pickPrimaryReasonCode(reasonCounts);
            } else {
                primaryCode = "ALGORITHM_UNSELECTED";
            }
        } else {
            primaryCode = pickPrimaryReasonCode(reasonCounts);
        }

        String summary = buildDiagnosticSummary(primaryCode, eligibleCount, participantsById.size(), task);
        return new UnassignedDiagnostic(task.getId(), task.getTitle(), primaryCode, summary, candidateDetails);
    }

    private static String pickPrimaryReasonCode(Map<String, Integer> counts) {
        if (counts.isEmpty()) {
            return "NO_WORKERS_ONLINE";
        }
        List<String> priority = Arrays.asList(
                "WORKER_TIER_TOO_LOW",
                "MISSING_SKILLS",
                "OUT_OF_RANGE",
                "NODE_TYPE_MISMATCH",
                "LOW_BATTERY",
                "EXCEEDS_BUDGET",
                "LOW_RELIABILITY",
                "WORKER_NOT_AVAILABLE"
        );
        String bestCode = null;
        int bestCount = -1;
        for (String code : priority) {
            Integer c = counts.get(code);
            if (c != null && c.intValue() > bestCount) {
                bestCount = c.intValue();
                bestCode = code;
            }
        }
        return bestCode != null ? bestCode : counts.keySet().iterator().next();
    }

    private static String buildDiagnosticSummary(String reasonCode, int eligibleCount, int totalWorkers, LiveTask task) {
        String cnLabel;
        String enLabel;
        if ("WORKER_TIER_TOO_LOW".equals(reasonCode)) {
            cnLabel = "工人资质等级低于任务门槛 (" + task.getMinWorkerTier() + ")";
            enLabel = "Worker qualification tier below task minimum (" + task.getMinWorkerTier() + ")";
        } else if ("MISSING_SKILLS".equals(reasonCode)) {
            cnLabel = "缺少所需技能 " + task.getRequiredSkills();
            enLabel = "Missing required skills " + task.getRequiredSkills();
        } else if ("OUT_OF_RANGE".equals(reasonCode)) {
            cnLabel = "工人超出任务半径 (" + LiveRuntimeContext.round4(task.getRadius()) + ")";
            enLabel = "Workers outside task radius (" + LiveRuntimeContext.round4(task.getRadius()) + ")";
        } else if ("WORKER_NOT_AVAILABLE".equals(reasonCode)) {
            cnLabel = "工人状态不可用（忙碌/离线）";
            enLabel = "Workers unavailable (BUSY/DISABLED)";
        } else if ("EXCEEDS_BUDGET".equals(reasonCode)) {
            cnLabel = "工人报价超出预算上限";
            enLabel = "Worker bids exceed max budget";
        } else if ("LOW_RELIABILITY".equals(reasonCode)) {
            cnLabel = "工人可靠度低于门槛 (" + task.getMinReliability() + ")";
            enLabel = "Worker reliability below threshold (" + task.getMinReliability() + ")";
        } else if ("NODE_TYPE_MISMATCH".equals(reasonCode)) {
            cnLabel = "节点类型/能力不匹配 " + task.getAllowedNodeTypes();
            enLabel = "Node type or capability mismatch " + task.getAllowedNodeTypes();
        } else if ("LOW_BATTERY".equals(reasonCode)) {
            cnLabel = "节点电量或航程不足";
            enLabel = "Insufficient node battery or range";
        } else if ("ALGORITHM_UNSELECTED".equals(reasonCode)) {
            cnLabel = "当前算法未选中此任务（存在符合条件工人，可尝试切换算法或手动指派）";
            enLabel = "Not selected by active algorithm (eligible workers exist; try switching algorithm or Manual Assign)";
        } else {
            cnLabel = "暂无可用工人";
            enLabel = "No eligible workers available";
        }
        return String.format(
                Locale.US,
                "未派单（%s）：共检查 %d 名工人，%d 名符合条件。/ Unassigned (%s): %d/%d workers eligible — %s.",
                cnLabel, totalWorkers, eligibleCount, reasonCode, eligibleCount, totalWorkers, enLabel
        );
    }
}
