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

import cn.crowdos.dataservice.feedback.QualityFeedbackService;
import cn.crowdos.dataservice.sensor.SensorIngestResult;
import cn.crowdos.dataservice.sensor.SensorSummary;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.sensor.SensorData;
import cn.crowdos.kernel.system.resource.ParticipantPool;
import cn.crowdos.kernel.system.resource.TaskPool;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DeleteParticipantResponse;
import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.RechargeParticipantRequest;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SensorIngestRequest;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.UpdateParticipantRequest;
import cn.crowdos.server.model.UpdateTaskRequest;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V183GovernanceModels;
import cn.crowdos.server.model.VerificationMode;
import cn.crowdos.server.model.WorkerAssignmentsResponse;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.server.service.FieldDeploymentService;
import cn.crowdos.server.service.FormTemplateService;
import cn.crowdos.server.service.GeoUtils;
import cn.crowdos.server.service.LiveParticipant;
import cn.crowdos.server.service.LiveTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Domain delegate handling task CRUD, participant registration/update/recharge/assignments,
 * raw sensor ingestion/summary, health/snapshot queries, submission snapshots, and full reset.
 */
public class TaskAndParticipantDelegate {

    private final LiveRuntimeContext ctx;
    private final CampaignAndArchiveDelegate campaignDelegate;

    public TaskAndParticipantDelegate(LiveRuntimeContext ctx, CampaignAndArchiveDelegate campaignDelegate) {
        this.ctx = ctx;
        this.campaignDelegate = campaignDelegate;
    }

    public SystemHealthResponse getHealth() {
        ctx.getLock().readLock().lock();
        try {
            return ctx.buildHealthLocked();
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public SystemSnapshotResponse getSnapshot() {
        return getSnapshot(null);
    }

    public SystemSnapshotResponse getSnapshot(String workspaceId) {
        ctx.getLock().readLock().lock();
        try {
            return ctx.buildSnapshotLocked(workspaceId);
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public List<LiveTaskView> listTasks() {
        return listTasks(null);
    }

    public List<LiveTaskView> listTasks(String workspaceId) {
        ctx.getLock().readLock().lock();
        try {
            List<LiveTaskView> result = new ArrayList<>(ctx.getTasksById().size());
            for (LiveTask task : ctx.getTasksById().values()) {
                if (task.isDeleted()) {
                    continue;
                }
                if (!LiveRuntimeContext.matchesWorkspace(task.getWorkspaceId(), workspaceId)) {
                    continue;
                }
                result.add(ctx.toTaskViewLocked(task));
            }
            return result;
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public List<LiveTaskView> listTrashTasks(String workspaceId, UserAccountView actor) {
        ctx.getLock().readLock().lock();
        try {
            boolean adminOrLocal = TaskOwnershipGuard.isAdminOrLocalDemo(actor);
            String actorUserId = actor == null ? null : actor.getUserId();
            List<LiveTaskView> result = new ArrayList<>();
            for (LiveTask task : ctx.getTasksById().values()) {
                if (!task.isDeleted()) {
                    continue;
                }
                if (!LiveRuntimeContext.matchesWorkspace(task.getWorkspaceId(), workspaceId)) {
                    continue;
                }
                if (!adminOrLocal) {
                    if (actorUserId == null || !actorUserId.equals(task.getCreatorUserId())) {
                        continue;
                    }
                }
                result.add(ctx.toTaskViewLocked(task));
            }
            result.sort((a, b) -> Long.compare(
                    b.getDeletedAt() == null ? 0L : b.getDeletedAt().longValue(),
                    a.getDeletedAt() == null ? 0L : a.getDeletedAt().longValue()
            ));
            return result;
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public LiveTaskView getTask(String taskId) {
        ctx.getLock().readLock().lock();
        try {
            return ctx.toTaskViewLocked(ctx.requireTaskLocked(taskId));
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public LiveTaskView createTask(CreateTaskRequest request) {
        return createTask(request, null);
    }

    public LiveTaskView createTask(CreateTaskRequest request, UserAccountView actor) {
        if (request == null) {
            throw new IllegalArgumentException("CreateTaskRequest must not be null");
        }
        LiveTaskView createdView;
        List<ServerEventPayload> events = new ArrayList<>();
        FormTemplateService formTemplateService = ctx.getFormTemplateService();

        ctx.getLock().writeLock().lock();
        try {
            String taskId = ctx.nextUniqueTaskIdLocked();
            boolean hasGeo = GeoUtils.isValidLatLng(request.getLatitude(), request.getLongitude());
            FormTemplate resolvedTemplate = request.getFormSchema();
            String resolvedTemplateId = (request.getFormTemplateId() == null || request.getFormTemplateId().trim().isEmpty())
                    ? (resolvedTemplate != null ? resolvedTemplate.getId() : null)
                    : request.getFormTemplateId().trim();
            if (resolvedTemplate == null && resolvedTemplateId != null && formTemplateService != null) {
                resolvedTemplate = formTemplateService.findTemplate(resolvedTemplateId).orElse(null);
            }

            Double geofenceMeters = null;
            if (hasGeo || request.getGeofenceMeters() != null) {
                Double requestedFence = request.getGeofenceMeters();
                if (requestedFence == null && resolvedTemplate != null) {
                    requestedFence = Double.valueOf(resolvedTemplate.getDefaultGeofenceMeters());
                }
                geofenceMeters = Double.valueOf(GeoUtils.normalizeGeofenceMeters(requestedFence));
            }

            double x;
            double y;
            if (request.getX() != null && request.getY() != null) {
                x = request.getX().doubleValue();
                y = request.getY().doubleValue();
            } else if (hasGeo) {
                double[] anchor = ctx.resolveGeoAnchorLocked(request.getLatitude().doubleValue(), request.getLongitude().doubleValue());
                double[] projected = GeoUtils.projectToLogicalGrid(
                        request.getLatitude().doubleValue(),
                        request.getLongitude().doubleValue(),
                        anchor[0],
                        anchor[1]
                );
                x = projected[0];
                y = projected[1];
            } else {
                x = request.getX() != null ? request.getX().doubleValue() : 50.0;
                y = request.getY() != null ? request.getY().doubleValue() : 50.0;
            }
            double radius = request.getRadius() != null
                    ? request.getRadius().doubleValue()
                    : (geofenceMeters != null
                            ? GeoUtils.metersToLogicalRadius(geofenceMeters.doubleValue())
                            : LiveRuntimeContext.DEFAULT_TASK_RADIUS);
            double rewardPool = request.getRewardPool() != null
                    ? request.getRewardPool().doubleValue()
                    : LiveRuntimeContext.DEFAULT_REWARD_POOL;
            if (!Double.isFinite(rewardPool) || rewardPool < 0.0) {
                throw new IllegalArgumentException("rewardPool must be finite and >= 0");
            }
            int minSubmissions = request.getMinSubmissions() != null
                    ? request.getMinSubmissions().intValue()
                    : LiveRuntimeContext.DEFAULT_MIN_SUBMISSIONS;
            if (minSubmissions < 1) {
                throw new IllegalArgumentException("minSubmissions must be >= 1");
            }

            List<String> depIds = LiveRuntimeContext.sanitizeIds(request.getDependencyTaskIds());
            List<Task> predecessors = ctx.resolvePredecessorsLocked(depIds, taskId);

            String title = (request.getTitle() == null || request.getTitle().trim().isEmpty())
                    ? ("Task " + taskId)
                    : request.getTitle().trim();

            LiveTask task = new LiveTask(
                    taskId,
                    title,
                    request.getDescription(),
                    x,
                    y,
                    radius,
                    request.getTaskType(),
                    "READY",
                    request.getRequiredSkills(),
                    request.getMinReliability(),
                    request.getMaxBudget(),
                    rewardPool,
                    depIds,
                    predecessors,
                    minSubmissions,
                    request.getTrueValue(),
                    System.currentTimeMillis(),
                    request.getAllowedNodeTypes(),
                    request.getMinBatteryLevel(),
                    request.getMinSpeed(),
                    request.getMinSensingRadius(),
                    request.getMinPayloadCapacity(),
                    request.getRequiredRange()
            );

            VerificationMode verificationMode = VerificationMode.fromString(
                    request.getVerificationMode(), VerificationMode.TRO_CONSENSUS
            );
            boolean autoSettle = request.getAutoSettleOnMinSubmissions() != null
                    ? request.getAutoSettleOnMinSubmissions().booleanValue()
                    : (verificationMode != VerificationMode.MANUAL_REVIEW);
            boolean openForClaim = request.getOpenForClaim() == null
                    || request.getOpenForClaim().booleanValue();

            task.setVerificationMode(verificationMode);
            task.setAutoSettleOnMinSubmissions(autoSettle);
            task.setOpenForClaim(openForClaim);
            if (hasGeo) {
                task.setLatitude(Double.valueOf(GeoUtils.round6(request.getLatitude().doubleValue())));
                task.setLongitude(Double.valueOf(GeoUtils.round6(request.getLongitude().doubleValue())));
                task.setGeofenceMeters(geofenceMeters);
                task.setCoordinateMode("GEO");
            } else if (request.getCoordinateMode() != null && !request.getCoordinateMode().trim().isEmpty()) {
                task.setCoordinateMode(request.getCoordinateMode());
                task.setGeofenceMeters(geofenceMeters);
            }
            task.setFormTemplateId(resolvedTemplateId);
            task.setFormSchema(resolvedTemplate);
            if (request.getReferenceMediaId() != null && !request.getReferenceMediaId().trim().isEmpty()) {
                String refId = request.getReferenceMediaId().trim();
                task.setReferenceMediaId(refId);
                task.setReferenceImageUrl("/api/v1/media/" + refId);
            } else if (request.getReferenceImageUrl() != null && !request.getReferenceImageUrl().trim().isEmpty()) {
                task.setReferenceImageUrl(request.getReferenceImageUrl().trim());
            }
            if (Boolean.TRUE.equals(request.getRequireWatermark())) {
                task.setRequireWatermark(true);
            }
            task.setParentTaskId(request.getParentTaskId());
            task.setGroupId(request.getGroupId());
            if (request.getGroupType() != null && !request.getGroupType().trim().isEmpty()) {
                task.setGroupType(request.getGroupType());
            }
            task.setBundleId(request.getBundleId());
            if (request.getSlaMinutes() != null && request.getSlaMinutes().intValue() > 0) {
                task.setSlaMinutes(request.getSlaMinutes());
            }
            if (request.getExpiresAt() != null && request.getExpiresAt().longValue() > 0L) {
                task.setExpiresAt(request.getExpiresAt());
            } else if (task.getSlaMinutes() != null && task.getSlaMinutes().intValue() > 0) {
                task.setExpiresAt(Long.valueOf(task.getCreatedAt() + task.getSlaMinutes().longValue() * 60_000L));
            }
            int maxReassign = (request.getMaxReassignCount() != null && request.getMaxReassignCount().intValue() >= 0)
                    ? request.getMaxReassignCount().intValue()
                    : 3;
            task.setMaxReassignCount(Integer.valueOf(maxReassign));
            task.setWorkspaceId(request.getWorkspaceId());
            boolean isGold = Boolean.TRUE.equals(request.getGoldStandard());
            if (request.getGoldExpectedNumeric() != null
                    && !Double.isFinite(request.getGoldExpectedNumeric().doubleValue())) {
                throw new IllegalArgumentException("goldExpectedNumeric must be finite");
            }
            if (request.getGoldNumericTolerance() != null
                    && (!Double.isFinite(request.getGoldNumericTolerance().doubleValue())
                    || request.getGoldNumericTolerance().doubleValue() < 0.0)) {
                throw new IllegalArgumentException("goldNumericTolerance must be finite and >= 0");
            }
            task.setGoldStandard(isGold);
            task.setGoldExpectedNumeric(request.getGoldExpectedNumeric());
            task.setGoldNumericTolerance(request.getGoldNumericTolerance());
            task.setGoldExpectedCategory(request.getGoldExpectedCategory());
            task.setMinWorkerTier(request.getMinWorkerTier());
            task.setRequireSecondReview(request.isRequireSecondReview());
            task.setAnnotationLabels(request.getAnnotationLabels());
            if (actor != null) {
                task.setCreatorUserId(actor.getUserId());
                String display = (actor.getDisplayName() != null && !actor.getDisplayName().trim().isEmpty())
                        ? actor.getDisplayName().trim()
                        : actor.getUsername();
                task.setCreatorDisplayName(display);
            }
            campaignDelegate.ensureActiveCampaignInitializedLocked();
            task.setCampaignId(ctx.getActiveCampaign().getCampaignId());

            ctx.getTasksById().put(taskId, task);
            ctx.getSubmissionsByTask().put(taskId, new ArrayList<TaskSubmission>());
            ctx.getKernel().submitTask(task);
            ctx.persistLocked();

            createdView = ctx.toTaskViewLocked(task);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", taskId);
            data.put("title", task.getTitle());
            data.put("x", Double.valueOf(x));
            data.put("y", Double.valueOf(y));
            data.put("rewardPool", Double.valueOf(rewardPool));
            data.put("verificationMode", verificationMode.name());
            data.put("openForClaim", Boolean.valueOf(openForClaim));
            data.put("workspaceId", task.getWorkspaceId());
            data.put("goldStandard", Boolean.valueOf(task.isGoldStandard()));
            data.put("minWorkerTier", task.getMinWorkerTier());
            if (task.getCreatorUserId() != null) {
                data.put("creatorUserId", task.getCreatorUserId());
                data.put("creatorDisplayName", task.getCreatorDisplayName());
            }
            events.add(LiveRuntimeContext.buildEvent("TASK_CREATED", "Created task " + taskId + " (" + task.getTitle() + ")", data));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return createdView;
    }

    public boolean deleteTask(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return false;
        }
        try {
            V183GovernanceModels.DeleteTaskResponse resp = softDeleteTask(taskId, true, null, null);
            return resp != null && resp.isDeleted();
        } catch (java.util.NoSuchElementException ignored) {
            return false;
        }
    }

    public V183GovernanceModels.DeleteTaskResponse softDeleteTask(
            String taskId,
            boolean force,
            String reason,
            UserAccountView actor) {
        if (taskId == null || taskId.trim().isEmpty()) {
            throw new java.util.NoSuchElementException("Task not found: " + taskId);
        }
        String normalizedId = taskId.trim();
        V183GovernanceModels.DeleteTaskResponse response;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(normalizedId);
            TaskOwnershipGuard.assertCanManageTask(task, actor);

            List<TaskSubmission> subs = ctx.getSubmissionsByTask().get(normalizedId);
            boolean hasSubmissions = (subs != null && !subs.isEmpty()) || task.getSubmissionCount() > 0;
            String st = task.getLiveStatus();
            boolean protectedStatus = task.isSettled()
                    || "SUBMITTED".equalsIgnoreCase(st)
                    || "APPROVED".equalsIgnoreCase(st)
                    || "COMPLETED".equalsIgnoreCase(st);

            if (hasSubmissions || protectedStatus) {
                if (!force) {
                    throw new V183GovernanceModels.ApiStatusException(
                            409,
                            V183GovernanceModels.CODE_TASK_HAS_SUBMISSIONS,
                            "任务 " + normalizedId + " 已有提交记录或已审核/结算，禁止默认删除，请改用关闭/归档或由管理员强制移入回收站 / Task "
                                    + normalizedId + " has submissions or protected status; pass ?force=true as ADMIN"
                    );
                }
                TaskOwnershipGuard.assertAdmin(actor, "force-delete task with submissions (" + normalizedId + ")");
            }

            long now = System.currentTimeMillis();
            String deletedBy = resolveActorLabel(actor);
            String cleanReason = (reason == null || reason.trim().isEmpty()) ? null : reason.trim();

            task.setDeletedAt(Long.valueOf(now));
            task.setDeletedBy(deletedBy);
            task.setDeleteReason(cleanReason);

            TaskPool taskPool = ctx.getKernelTaskPool();
            if (taskPool != null) {
                taskPool.remove(task);
            }

            List<AssignmentEdge> remainingEdges = new ArrayList<>();
            for (AssignmentEdge edge : ctx.getAssignments()) {
                if (!normalizedId.equals(edge.getTaskId())) {
                    remainingEdges.add(edge);
                }
            }
            ctx.getAssignments().clear();
            ctx.getAssignments().addAll(remainingEdges);

            for (LiveParticipant participant : ctx.getParticipantsById().values()) {
                participant.removeAssignedTaskId(normalizedId);
            }

            ctx.persistLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", normalizedId);
            data.put("softDeleted", Boolean.TRUE);
            data.put("deletedAt", Long.valueOf(now));
            data.put("deletedBy", deletedBy);
            data.put("deleteReason", cleanReason);
            data.put("workspaceId", task.getWorkspaceId());
            events.add(LiveRuntimeContext.buildEvent("TASK_DELETED", "Soft-deleted task " + normalizedId, data));

            response = new V183GovernanceModels.DeleteTaskResponse(
                    normalizedId,
                    true,
                    true,
                    Long.valueOf(now),
                    deletedBy,
                    cleanReason
            );
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return response;
    }

    public LiveTaskView restoreTask(String taskId, UserAccountView actor) {
        LiveTaskView restoredView;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskIncludingDeletedLocked(taskId);
            if (!task.isDeleted()) {
                throw new IllegalStateException("Task is not in recycle bin: " + task.getId());
            }
            TaskOwnershipGuard.assertCanManageTask(task, actor);

            task.setDeletedAt(null);
            task.setDeletedBy(null);
            task.setDeleteReason(null);

            TaskPool taskPool = ctx.getKernelTaskPool();
            if (taskPool != null && !taskPool.contains(task)) {
                taskPool.add(task);
            }
            ctx.persistLocked();
            restoredView = ctx.toTaskViewLocked(task);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("title", task.getTitle());
            data.put("status", task.getLiveStatus());
            data.put("workspaceId", task.getWorkspaceId());
            data.put("restoredBy", resolveActorLabel(actor));
            events.add(LiveRuntimeContext.buildEvent(
                    "TASK_RESTORED",
                    "Restored task " + task.getId() + " (" + task.getTitle() + ") from recycle bin",
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return restoredView;
    }

    public V183GovernanceModels.PurgeTaskResponse purgeTask(String taskId, UserAccountView actor) {
        TaskOwnershipGuard.assertAdmin(actor, "permanently purge task");
        if (taskId == null || taskId.trim().isEmpty()) {
            throw new java.util.NoSuchElementException("Task not found: " + taskId);
        }
        String normalizedId = taskId.trim();
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskIncludingDeletedLocked(normalizedId);
            ctx.getTasksById().remove(normalizedId);

            TaskPool taskPool = ctx.getKernelTaskPool();
            if (taskPool != null) {
                taskPool.remove(task);
            }

            List<AssignmentEdge> remainingEdges = new ArrayList<>();
            for (AssignmentEdge edge : ctx.getAssignments()) {
                if (!normalizedId.equals(edge.getTaskId())) {
                    remainingEdges.add(edge);
                }
            }
            ctx.getAssignments().clear();
            ctx.getAssignments().addAll(remainingEdges);

            for (LiveParticipant participant : ctx.getParticipantsById().values()) {
                participant.removeAssignedTaskId(normalizedId);
            }

            ctx.getSubmissionsByTask().remove(normalizedId);
            ctx.deleteSubmissionsFromRepo(normalizedId);
            ctx.persistLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", normalizedId);
            data.put("workspaceId", task.getWorkspaceId());
            data.put("purgedBy", resolveActorLabel(actor));
            events.add(LiveRuntimeContext.buildEvent(
                    "TASK_PURGED",
                    "Permanently purged task " + normalizedId,
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return new V183GovernanceModels.PurgeTaskResponse(normalizedId, true);
    }

    /**
     * Permanently removes all tasks (both active and soft-deleted) belonging to a workspace
     * (used by {@code AutoSandboxService} TTL cleanup and guest sandbox reset).
     */
    public int purgeWorkspaceTasks(String workspaceId) {
        if (workspaceId == null || workspaceId.trim().isEmpty()) {
            return 0;
        }
        String cleanWs = workspaceId.trim();
        int removedCount = 0;
        ctx.getLock().writeLock().lock();
        try {
            List<String> targetIds = new ArrayList<>();
            for (LiveTask t : ctx.getTasksById().values()) {
                if (cleanWs.equals(t.getWorkspaceId())) {
                    targetIds.add(t.getId());
                }
            }
            if (targetIds.isEmpty()) {
                return 0;
            }
            TaskPool taskPool = ctx.getKernelTaskPool();
            java.util.Set<String> targetSet = new java.util.LinkedHashSet<>(targetIds);
            for (String tid : targetIds) {
                LiveTask removed = ctx.getTasksById().remove(tid);
                if (removed != null) {
                    removedCount++;
                    if (taskPool != null) {
                        taskPool.remove(removed);
                    }
                    ctx.getSubmissionsByTask().remove(tid);
                    ctx.deleteSubmissionsFromRepo(tid);
                }
            }
            List<AssignmentEdge> remainingEdges = new ArrayList<>();
            for (AssignmentEdge edge : ctx.getAssignments()) {
                if (!targetSet.contains(edge.getTaskId())) {
                    remainingEdges.add(edge);
                }
            }
            ctx.getAssignments().clear();
            ctx.getAssignments().addAll(remainingEdges);
            for (LiveParticipant participant : ctx.getParticipantsById().values()) {
                for (String tid : targetIds) {
                    participant.removeAssignedTaskId(tid);
                }
            }
            ctx.persistLocked();
        } finally {
            ctx.getLock().writeLock().unlock();
        }
        return removedCount;
    }

    public LiveTaskView updateTask(String taskId, UpdateTaskRequest request) {
        return updateTask(taskId, request, null);
    }

    public LiveTaskView updateTask(String taskId, UpdateTaskRequest request, UserAccountView actor) {
        if (request == null) {
            throw new IllegalArgumentException("UpdateTaskRequest must not be null");
        }
        LiveTaskView updatedView;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            TaskOwnershipGuard.assertCanManageTask(task, actor);
            if (task.isSettled() || "COMPLETED".equalsIgnoreCase(task.getLiveStatus())) {
                throw new IllegalStateException(
                        "Cannot edit already settled or completed task: " + task.getId()
                );
            }

            // Validate all non-null fields before mutating
            String nextTitle = null;
            if (request.getTitle() != null) {
                String trimmedTitle = request.getTitle().trim();
                if (trimmedTitle.isEmpty()) {
                    throw new IllegalArgumentException("title must not be blank");
                }
                nextTitle = trimmedTitle;
            }
            if (request.getRewardPool() != null) {
                double rp = request.getRewardPool().doubleValue();
                if (!Double.isFinite(rp) || rp < 0.0) {
                    throw new IllegalArgumentException("rewardPool must be finite and >= 0");
                }
            }
            if (request.getMinSubmissions() != null && request.getMinSubmissions().intValue() < 1) {
                throw new IllegalArgumentException("minSubmissions must be >= 1");
            }
            Double normalizedFence = null;
            if (request.getGeofenceMeters() != null) {
                double fence = request.getGeofenceMeters().doubleValue();
                if (!Double.isFinite(fence) || fence <= 0.0) {
                    throw new IllegalArgumentException("geofenceMeters must be finite and > 0");
                }
                normalizedFence = Double.valueOf(GeoUtils.normalizeGeofenceMeters(request.getGeofenceMeters()));
            }
            VerificationMode nextMode = null;
            if (request.getVerificationMode() != null && !request.getVerificationMode().trim().isEmpty()) {
                nextMode = VerificationMode.fromString(request.getVerificationMode(), null);
            }

            Double targetLat = request.getLatitude();
            Double targetLng = request.getLongitude();
            boolean updateGeo = targetLat != null || targetLng != null;
            if (updateGeo) {
                Double effectiveLat = targetLat != null ? targetLat : task.getLatitude();
                Double effectiveLng = targetLng != null ? targetLng : task.getLongitude();
                if (!GeoUtils.isValidLatLng(effectiveLat, effectiveLng)) {
                    throw new IllegalArgumentException("Valid latitude and longitude are required");
                }
                targetLat = effectiveLat;
                targetLng = effectiveLng;
            }

            // Apply validated updates
            if (nextTitle != null) {
                task.setTitle(nextTitle);
            }
            if (request.getDescription() != null) {
                task.setDescription(request.getDescription());
            }
            if (request.getRewardPool() != null) {
                task.setRewardPool(request.getRewardPool().doubleValue());
            }
            if (request.getMinSubmissions() != null) {
                task.setMinSubmissions(request.getMinSubmissions().intValue());
            }
            if (request.getSlaMinutes() != null) {
                int sla = request.getSlaMinutes().intValue();
                if (sla <= 0) {
                    task.setSlaMinutes(null);
                    task.setExpiresAt(null);
                } else {
                    task.setSlaMinutes(Integer.valueOf(sla));
                    task.setExpiresAt(Long.valueOf(System.currentTimeMillis() + (long) sla * 60_000L));
                }
            }
            if (request.getOpenForClaim() != null) {
                task.setOpenForClaim(request.getOpenForClaim().booleanValue());
            }
            if (request.getRequireWatermark() != null) {
                task.setRequireWatermark(request.getRequireWatermark().booleanValue());
            }
            if (request.getRequireSecondReview() != null) {
                task.setRequireSecondReview(request.getRequireSecondReview().booleanValue());
            }
            if (nextMode != null) {
                task.setVerificationMode(nextMode);
            }
            if (request.getMinWorkerTier() != null && !request.getMinWorkerTier().trim().isEmpty()) {
                task.setMinWorkerTier(request.getMinWorkerTier());
            }
            if (request.getAnnotationLabels() != null) {
                task.setAnnotationLabels(request.getAnnotationLabels());
            }

            double nextX = task.getX();
            double nextY = task.getY();
            double nextRadius = task.getRadius();
            List<String> nextSkills = request.getRequiredSkills() != null
                    ? request.getRequiredSkills()
                    : task.getRequiredSkills();
            boolean spatialOrSkillChanged = request.getRequiredSkills() != null;

            if (updateGeo) {
                double latVal = targetLat.doubleValue();
                double lngVal = targetLng.doubleValue();
                task.setLatitude(Double.valueOf(GeoUtils.round6(latVal)));
                task.setLongitude(Double.valueOf(GeoUtils.round6(lngVal)));
                task.setCoordinateMode("GEO");
                double[] anchor = ctx.resolveGeoAnchorLocked(latVal, lngVal);
                double[] projected = GeoUtils.projectToLogicalGrid(latVal, lngVal, anchor[0], anchor[1]);
                nextX = projected[0];
                nextY = projected[1];
                if (normalizedFence == null && task.getGeofenceMeters() == null) {
                    normalizedFence = Double.valueOf(GeoUtils.normalizeGeofenceMeters(null));
                }
                spatialOrSkillChanged = true;
            }
            if (normalizedFence != null) {
                task.setGeofenceMeters(normalizedFence);
                nextRadius = GeoUtils.metersToLogicalRadius(normalizedFence.doubleValue());
                spatialOrSkillChanged = true;
            }
            if (spatialOrSkillChanged) {
                task.updateSpatialAndSkillConstraints(nextX, nextY, nextRadius, nextSkills);
                if (updateGeo) {
                    for (String pid : task.getAssignedParticipantIds()) {
                        LiveParticipant worker = ctx.getParticipantsById().get(pid);
                        if (worker != null) {
                            ctx.upsertAssignmentEdgeLocked(task, worker, null);
                        }
                    }
                }
            }

            ctx.persistLocked();
            updatedView = ctx.toTaskViewLocked(task);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("title", task.getTitle());
            data.put("status", task.getLiveStatus());
            data.put("x", Double.valueOf(task.getX()));
            data.put("y", Double.valueOf(task.getY()));
            data.put("rewardPool", Double.valueOf(task.getRewardPool()));
            data.put("openForClaim", Boolean.valueOf(task.isOpenForClaim()));
            data.put("verificationMode", task.getVerificationMode().name());
            data.put("workspaceId", task.getWorkspaceId());
            events.add(LiveRuntimeContext.buildEvent(
                    "TASK_UPDATED",
                    "Updated task " + task.getId() + " (" + task.getTitle() + ")",
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return updatedView;
    }

    public List<LiveParticipantView> listParticipants() {
        ctx.getLock().readLock().lock();
        try {
            List<LiveParticipantView> result = new ArrayList<>(ctx.getParticipantsById().size());
            for (LiveParticipant p : ctx.getParticipantsById().values()) {
                result.add(ctx.toParticipantViewLocked(p));
            }
            return result;
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public LiveParticipantView getParticipant(String id) {
        ctx.getLock().readLock().lock();
        try {
            return ctx.toParticipantViewLocked(ctx.requireParticipantLocked(id));
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public LiveParticipantView registerParticipant(RegisterParticipantRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("RegisterParticipantRequest must not be null");
        }
        LiveParticipantView createdView;
        List<ServerEventPayload> events = new ArrayList<>();
        QualityFeedbackService qualityFeedbackService = ctx.getQualityFeedbackService();

        ctx.getLock().writeLock().lock();
        try {
            String participantId;
            if (request.getId() != null && !request.getId().trim().isEmpty()) {
                participantId = request.getId().trim();
                if (ctx.getParticipantsById().containsKey(participantId)) {
                    throw new IllegalStateException("Participant already exists: " + participantId);
                }
            } else {
                participantId = ctx.nextUniqueParticipantIdLocked();
            }

            boolean hasPartGeo = GeoUtils.isValidLatLng(request.getLatitude(), request.getLongitude());
            double x;
            double y;
            if (request.getX() != null && request.getY() != null) {
                x = request.getX().doubleValue();
                y = request.getY().doubleValue();
            } else if (hasPartGeo) {
                double[] anchor = ctx.resolveGeoAnchorLocked(
                        request.getLatitude().doubleValue(), request.getLongitude().doubleValue()
                );
                double[] projected = GeoUtils.projectToLogicalGrid(
                        request.getLatitude().doubleValue(),
                        request.getLongitude().doubleValue(),
                        anchor[0],
                        anchor[1]
                );
                x = projected[0];
                y = projected[1];
            } else {
                x = request.getX() != null ? request.getX().doubleValue() : 50.0;
                y = request.getY() != null ? request.getY().doubleValue() : 50.0;
            }
            double reliability = request.getReliability() != null ? request.getReliability().doubleValue() : 0.90;
            double bidCost = request.getBidCost() != null ? request.getBidCost().doubleValue() : 10.0;
            boolean malicious = Boolean.TRUE.equals(request.getMalicious());
            String kind = LiveParticipant.normalizeKind(request.getKind());
            String name = (request.getName() == null || request.getName().trim().isEmpty())
                    ? participantId
                    : request.getName().trim();
            NodeCapabilityCondition capability = LiveParticipant.resolveCapability(
                    request.getNodeType(),
                    request.getBatteryLevel(),
                    request.getMaxRange(),
                    request.getSpeed(),
                    request.getSensingRadius(),
                    request.getEnergyPerDistance(),
                    request.getPayloadCapacity()
            );

            int initialCred = LiveParticipant.DEFAULT_INITIAL_CREDIBILITY;
            double initialRewards = 0.0;
            String initialTier = V16Models.WorkerTier.TRAINEE.name();
            int initialGoldAttempts = 0;
            int initialGoldPassed = 0;
            if ("HUMAN".equalsIgnoreCase(kind)) {
                Optional<WorkerProfileResponse> existingProfile = ctx.getStateStore().findWorkerProfile(participantId);
                if (existingProfile.isPresent()) {
                    WorkerProfileResponse prof = existingProfile.get();
                    if (prof.getTotalCompletedTasks() > 0
                            || prof.getTotalApprovedSubmissions() > 0
                            || prof.getTotalRejectedSubmissions() > 0
                            || prof.getGoldAttempts() > 0
                            || prof.getCumulativeReward() > 0.0) {
                        initialCred = LiveParticipant.clampCredibility(
                                (int) Math.round(prof.getCumulativeCredibility())
                        );
                        initialRewards = Math.max(0.0, prof.getCumulativeReward());
                    }
                    initialTier = prof.getWorkerTier();
                    initialGoldAttempts = prof.getGoldAttempts();
                    initialGoldPassed = prof.getGoldPassed();
                }
            }

            LiveParticipant participant = new LiveParticipant(
                    participantId,
                    name,
                    x,
                    y,
                    Participant.ParticipantStatus.AVAILABLE,
                    kind,
                    request.getSkills(),
                    reliability,
                    bidCost,
                    malicious,
                    initialCred,
                    initialCred >= LiveParticipant.TRUSTED_CREDIBILITY_THRESHOLD,
                    initialRewards,
                    Collections.<String>emptyList(),
                    System.currentTimeMillis(),
                    capability
            );
            participant.setWorkerTier(initialTier);
            participant.setGoldAttempts(initialGoldAttempts);
            participant.setGoldPassed(initialGoldPassed);
            if (hasPartGeo) {
                participant.setLatitude(Double.valueOf(GeoUtils.round6(request.getLatitude().doubleValue())));
                participant.setLongitude(Double.valueOf(GeoUtils.round6(request.getLongitude().doubleValue())));
                participant.setLocationAccuracyMeters(request.getLocationAccuracyMeters());
            }
            participant.setUserId(request.getUserId());

            ctx.getParticipantsById().put(participantId, participant);
            ctx.getCompletedSubmissionsByParticipant().put(participantId, Integer.valueOf(0));
            ctx.getKernel().registerParticipant(participant);
            if (qualityFeedbackService != null) {
                qualityFeedbackService.registerParticipant(participantId, participant);
            }
            if (participant.isHuman()) {
                campaignDelegate.syncHumanWorkerProfileLocked(participant, 0, 0, 0);
            }
            ctx.persistLocked();

            createdView = ctx.toParticipantViewLocked(participant);

            if (!ctx.isHubSubscribedToKernelBus()) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("participantId", participantId);
                data.put("name", name);
                data.put("kind", kind);
                data.put("nodeType", participant.getNodeType().name());
                data.put("x", Double.valueOf(x));
                data.put("y", Double.valueOf(y));
                events.add(LiveRuntimeContext.buildEvent("PARTICIPANT_REGISTERED", "Participant registered: " + name + " (" + kind + ")", data));
            }
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return createdView;
    }

    public LiveParticipantView updateParticipant(String id, UpdateParticipantRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("UpdateParticipantRequest must not be null");
        }
        LiveParticipantView updatedView;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveParticipant participant = ctx.requireParticipantLocked(id);
            if (request.getName() != null && !request.getName().trim().isEmpty()) {
                participant.setName(request.getName().trim());
            }
            if (request.getX() != null || request.getY() != null) {
                double nextX = request.getX() != null ? request.getX().doubleValue() : participant.getX();
                double nextY = request.getY() != null ? request.getY().doubleValue() : participant.getY();
                participant.updateLocation(nextX, nextY);
            }
            if (GeoUtils.isValidLatLng(request.getLatitude(), request.getLongitude())) {
                participant.setLatitude(Double.valueOf(GeoUtils.round6(request.getLatitude().doubleValue())));
                participant.setLongitude(Double.valueOf(GeoUtils.round6(request.getLongitude().doubleValue())));
                participant.setLocationAccuracyMeters(request.getLocationAccuracyMeters());
                if (request.getX() == null && request.getY() == null) {
                    double[] anchor = ctx.resolveGeoAnchorLocked(
                            request.getLatitude().doubleValue(), request.getLongitude().doubleValue()
                    );
                    double[] projected = GeoUtils.projectToLogicalGrid(
                            request.getLatitude().doubleValue(),
                            request.getLongitude().doubleValue(),
                            anchor[0],
                            anchor[1]
                    );
                    participant.updateLocation(projected[0], projected[1]);
                }
            }
            if (request.getStatus() != null && !request.getStatus().trim().isEmpty()) {
                participant.setStatus(LiveParticipant.parseStatus(request.getStatus()));
            }
            if (request.getSkills() != null) {
                participant.updateSkills(request.getSkills());
            }
            if (request.getReliability() != null) {
                participant.updateReliability(request.getReliability().doubleValue());
            }
            if (request.getBidCost() != null) {
                participant.updateBidCost(request.getBidCost().doubleValue());
            }
            if (hasCapabilityUpdate(request)) {
                NodeCapabilityCondition cur = participant.getNodeCapability();
                NodeType nextType = (request.getNodeType() != null && !request.getNodeType().trim().isEmpty())
                        ? NodeType.fromString(request.getNodeType())
                        : cur.getNodeType();
                NodeCapabilityCondition base = (nextType != cur.getNodeType())
                        ? NodeCapabilityCondition.defaultFor(nextType)
                        : cur;
                double nextBatt = request.getBatteryLevel() != null
                        ? request.getBatteryLevel().doubleValue()
                        : cur.getBatteryLevel();
                double nextRange = request.getMaxRange() != null
                        ? request.getMaxRange().doubleValue()
                        : base.getMaxRange();
                double nextSpeed = request.getSpeed() != null
                        ? request.getSpeed().doubleValue()
                        : base.getSpeed();
                double nextSensing = request.getSensingRadius() != null
                        ? request.getSensingRadius().doubleValue()
                        : base.getSensingRadius();
                double nextEpd = request.getEnergyPerDistance() != null
                        ? request.getEnergyPerDistance().doubleValue()
                        : base.getEnergyPerDistance();
                double nextPayload = request.getPayloadCapacity() != null
                        ? request.getPayloadCapacity().doubleValue()
                        : base.getPayloadCapacity();
                participant.updateNodeCapability(new NodeCapabilityCondition(
                        nextType, nextBatt, nextRange, nextSpeed, nextSensing, nextEpd, nextPayload
                ));
            }
            participant.touchActive();
            if (participant.isHuman()) {
                campaignDelegate.syncHumanWorkerProfileLocked(participant, 0, 0, 0);
            }
            ctx.persistLocked();

            updatedView = ctx.toParticipantViewLocked(participant);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("participantId", participant.getId());
            data.put("status", participant.getStatus().name());
            data.put("nodeType", participant.getNodeType().name());
            data.put("batteryLevel", Double.valueOf(LiveRuntimeContext.round4(participant.getBatteryLevel())));
            data.put("x", Double.valueOf(participant.getX()));
            data.put("y", Double.valueOf(participant.getY()));
            events.add(LiveRuntimeContext.buildEvent("PARTICIPANT_UPDATED", "Updated participant " + participant.getId(), data));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return updatedView;
    }

    public DeleteParticipantResponse deleteParticipant(String id, boolean purgeProfile) {
        DeleteParticipantResponse response;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveParticipant participant = ctx.requireParticipantLocked(id);
            String normalizedId = participant.getId();

            ctx.getParticipantsById().remove(normalizedId);
            ctx.getCompletedSubmissionsByParticipant().remove(normalizedId);

            ParticipantPool participantPool = ctx.getKernelParticipantPool();
            if (participantPool != null) {
                participantPool.remove(participant);
            }

            QualityFeedbackService qualityFeedbackService = ctx.getQualityFeedbackService();
            if (qualityFeedbackService != null) {
                qualityFeedbackService.unregisterParticipant(normalizedId);
            }

            int removedEdgeCount = 0;
            List<AssignmentEdge> remainingEdges = new ArrayList<>(ctx.getAssignments().size());
            for (AssignmentEdge edge : ctx.getAssignments()) {
                if (normalizedId.equals(edge.getParticipantId())) {
                    removedEdgeCount++;
                } else {
                    remainingEdges.add(edge);
                }
            }
            ctx.getAssignments().clear();
            ctx.getAssignments().addAll(remainingEdges);

            List<String> releasedTaskIds = new ArrayList<>();
            for (LiveTask task : ctx.getTasksById().values()) {
                if (task.isDeleted()
                        || task.isSettled()
                        || "COMPLETED".equalsIgnoreCase(task.getLiveStatus())
                        || "CLOSED".equalsIgnoreCase(task.getLiveStatus())) {
                    continue;
                }
                List<String> currentAssignees = task.getAssignedParticipantIds();
                boolean hadAssignee = currentAssignees.contains(normalizedId);
                boolean hadResponse = task.getAssignmentResponses().containsKey(normalizedId);
                if (!hadAssignee && !hadResponse) {
                    continue;
                }
                List<String> remainingAssignees = new ArrayList<>(currentAssignees.size());
                for (String assignedPid : currentAssignees) {
                    if (!normalizedId.equals(assignedPid)) {
                        remainingAssignees.add(assignedPid);
                    }
                }
                task.setAssignedParticipantIds(remainingAssignees);
                task.setAssignmentResponse(normalizedId, null);
                if (remainingAssignees.isEmpty()) {
                    task.setLiveStatus("READY");
                    releasedTaskIds.add(task.getId());
                }
            }

            FieldDeploymentService fieldDeploymentService = ctx.getFieldDeploymentService();
            if (fieldDeploymentService != null) {
                fieldDeploymentService.clearParticipantTrajectory(normalizedId);
            }

            boolean purged = false;
            if (purgeProfile) {
                purged = ctx.getStateStore().deleteWorkerProfile(normalizedId);
            }

            ctx.persistLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("participantId", normalizedId);
            data.put("name", participant.getName());
            data.put("kind", participant.getKind());
            data.put("purgedProfile", Boolean.valueOf(purged));
            data.put("releasedTaskIds", new ArrayList<>(releasedTaskIds));
            data.put("removedEdgeCount", Integer.valueOf(removedEdgeCount));
            events.add(LiveRuntimeContext.buildEvent(
                    "PARTICIPANT_DELETED",
                    "Evicted participant " + participant.getName() + " (" + normalizedId + ")",
                    data
            ));

            response = new DeleteParticipantResponse(
                    true,
                    normalizedId,
                    purged,
                    releasedTaskIds,
                    removedEdgeCount
            );
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return response;
    }

    public LiveParticipantView rechargeParticipant(String participantId, RechargeParticipantRequest request) {
        double rawTarget = (request == null || request.getTargetBattery() == null)
                ? 100.0
                : request.getTargetBattery().doubleValue();
        if (!Double.isFinite(rawTarget)) {
            throw new IllegalArgumentException("targetBattery must be finite");
        }
        double clampedTarget = Math.max(0.0, Math.min(100.0, rawTarget));

        LiveParticipantView updatedView;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            LiveParticipant participant = ctx.requireParticipantLocked(participantId);
            double previousBattery = participant.getBatteryLevel();
            participant.setBatteryLevel(clampedTarget);
            participant.touchActive();
            if (participant.isHuman()) {
                campaignDelegate.syncHumanWorkerProfileLocked(participant, 0, 0, 0);
            }
            ctx.persistLocked();

            updatedView = ctx.toParticipantViewLocked(participant);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("participantId", participant.getId());
            data.put("name", participant.getName());
            data.put("nodeType", participant.getNodeType().name());
            data.put("previousBattery", Double.valueOf(LiveRuntimeContext.round4(previousBattery)));
            data.put("batteryLevel", Double.valueOf(LiveRuntimeContext.round4(participant.getBatteryLevel())));
            events.add(LiveRuntimeContext.buildEvent(
                    "PARTICIPANT_RECHARGED",
                    "Recharged " + participant.getName() + " (" + participant.getNodeType().name()
                            + ") battery from " + LiveRuntimeContext.round4(previousBattery) + "% to "
                            + LiveRuntimeContext.round4(participant.getBatteryLevel()) + "%",
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return updatedView;
    }

    public WorkerAssignmentsResponse getWorkerAssignments(String participantId) {
        ctx.getLock().readLock().lock();
        try {
            LiveParticipant participant = ctx.requireParticipantLocked(participantId);
            WorkerAssignmentsResponse response = new WorkerAssignmentsResponse();
            response.setParticipant(ctx.toParticipantViewLocked(participant));

            List<LiveTaskView> assignedTasks = new ArrayList<>();
            for (String taskId : participant.getAssignedTaskIds()) {
                LiveTask task = ctx.getTasksById().get(taskId);
                if (task != null && !task.isDeleted()) {
                    assignedTasks.add(ctx.toTaskViewLocked(task));
                }
            }
            response.setAssignedTasks(assignedTasks);

            List<TaskSubmission> workerSubs = new ArrayList<>();
            for (List<TaskSubmission> list : ctx.getSubmissionsByTask().values()) {
                for (TaskSubmission sub : list) {
                    if (participant.getId().equals(sub.getParticipantId())) {
                        workerSubs.add(LiveRuntimeContext.copySubmission(sub));
                    }
                }
            }
            Collections.sort(workerSubs, new Comparator<TaskSubmission>() {
                @Override
                public int compare(TaskSubmission a, TaskSubmission b) {
                    return Long.compare(b.getTimestamp(), a.getTimestamp());
                }
            });
            if (workerSubs.size() > 50) {
                workerSubs = new ArrayList<>(workerSubs.subList(0, 50));
            }
            response.setRecentSubmissions(workerSubs);
            return response;
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public SensorIngestResult ingestSensor(SensorIngestRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("SensorIngestRequest must not be null");
        }
        if (request.getValue() == null || !Double.isFinite(request.getValue().doubleValue())) {
            throw new IllegalArgumentException("Sensor value must not be null and must be finite");
        }
        long ts = (request.getTimestamp() != null && request.getTimestamp().longValue() > 0L)
                ? request.getTimestamp().longValue()
                : System.currentTimeMillis();
        SensorData data = new SensorData(
                request.getDeviceId(),
                request.getSensorType(),
                request.getValue().floatValue(),
                ts
        );
        SensorIngestResult result = ctx.getSensorPipelineService().ingest(data, request.getTaskId());

        Map<String, Object> eventData = new LinkedHashMap<>();
        eventData.put("deviceId", request.getDeviceId());
        eventData.put("sensorType", request.getSensorType());
        eventData.put("value", request.getValue());
        eventData.put("timestamp", Long.valueOf(ts));
        eventData.put("taskId", request.getTaskId());
        eventData.put("status", result.getStatus().name());
        eventData.put("accepted", Boolean.valueOf(result.isAccepted()));
        eventData.put("reason", result.getReason());
        ctx.getSseEventHub().publish(LiveRuntimeContext.buildEvent(
                "SENSOR_INGESTED",
                "Sensor " + request.getDeviceId() + "/" + request.getSensorType() + " = "
                        + request.getValue() + " (" + result.getStatus().name() + ")",
                eventData
        ));
        return result;
    }

    public SensorSummary getSensorSummary(String deviceId, String sensorType, Long from, Long to) {
        if (from == null && to == null) {
            return ctx.getSensorPipelineService().summarizeAll(deviceId, sensorType);
        }
        long start = from != null ? from.longValue() : Long.MIN_VALUE;
        long end = to != null ? to.longValue() : Long.MAX_VALUE;
        return ctx.getSensorPipelineService().summarize(deviceId, sensorType, start, end);
    }

    public SystemSnapshotResponse resetAll() {
        SystemSnapshotResponse snapshot;
        FieldDeploymentService fieldDeploymentService = ctx.getFieldDeploymentService();
        ctx.getLock().writeLock().lock();
        try {
            ctx.clearLiveStateLocked();
            if (fieldDeploymentService != null) {
                fieldDeploymentService.clearAllFieldData();
            }
            ctx.getSensorPipelineService().clearAll();
            ctx.getSseEventHub().clearHistory();
            ctx.getStateStore().clear(ctx.getKernel().getActiveAlgorithm());
            snapshot = ctx.buildSnapshotLocked();
        } finally {
            ctx.getLock().writeLock().unlock();
        }
        return snapshot;
    }

    public List<TaskSubmission> listAllSubmissionsSnapshot() {
        ctx.getLock().readLock().lock();
        try {
            List<TaskSubmission> out = new ArrayList<>();
            for (List<TaskSubmission> bucket : ctx.getSubmissionsByTask().values()) {
                if (bucket != null) {
                    for (TaskSubmission sub : bucket) {
                        if (sub != null) {
                            out.add(LiveRuntimeContext.copySubmission(sub));
                        }
                    }
                }
            }
            return out;
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public List<TaskSubmission> listTaskSubmissions(String taskId) {
        ctx.getLock().readLock().lock();
        try {
            LiveTask task = ctx.requireTaskLocked(taskId);
            List<TaskSubmission> bucket = ctx.getSubmissionsByTask().get(task.getId());
            if (bucket == null || bucket.isEmpty()) {
                return new ArrayList<>();
            }
            List<TaskSubmission> out = new ArrayList<>(bucket.size());
            for (TaskSubmission sub : bucket) {
                if (sub != null) {
                    out.add(LiveRuntimeContext.copySubmission(sub));
                }
            }
            return out;
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    private static String resolveActorLabel(UserAccountView actor) {
        if (actor == null) {
            return "local-operator";
        }
        if (actor.getUsername() != null && !actor.getUsername().trim().isEmpty()) {
            return actor.getUsername().trim();
        }
        if (actor.getDisplayName() != null && !actor.getDisplayName().trim().isEmpty()) {
            return actor.getDisplayName().trim();
        }
        return actor.getUserId() != null ? actor.getUserId() : "local-operator";
    }

    private static boolean hasCapabilityUpdate(UpdateParticipantRequest request) {
        return (request.getNodeType() != null && !request.getNodeType().trim().isEmpty())
                || request.getBatteryLevel() != null
                || request.getMaxRange() != null
                || request.getSpeed() != null
                || request.getSensingRadius() != null
                || request.getEnergyPerDistance() != null
                || request.getPayloadCapacity() != null;
    }
}
