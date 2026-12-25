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
package cn.crowdos.server.controller;

import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.config.FieldPasscodeFilter;
import cn.crowdos.server.model.BatchTaskActionRequest;
import cn.crowdos.server.model.BatchTaskActionResponse;
import cn.crowdos.server.model.BulkImportModels;
import cn.crowdos.server.model.CloseTaskRequest;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.EvaluateTaskRequest;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ManualAssignRequest;
import cn.crowdos.server.model.SettleTaskRequest;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.SubmissionReviewRequest;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.UpdateTaskRequest;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.model.V183GovernanceModels;
import cn.crowdos.server.model.WorkerClaimRequest;
import cn.crowdos.server.model.WorkerRespondRequest;
import cn.crowdos.server.service.AuditLogService;
import cn.crowdos.server.service.BulkTaskImportService;
import cn.crowdos.server.service.LiveCrowdService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * REST controller managing live crowdsensing tasks, scheduling dispatch,
 * TRO quality evaluation, and participant task submissions.
 */
@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private final LiveCrowdService liveCrowdService;
    private final BulkTaskImportService bulkTaskImportService;
    private final AuditLogService auditLogService;

    @Autowired
    public TaskController(
            LiveCrowdService liveCrowdService,
            ObjectProvider<BulkTaskImportService> bulkTaskImportServiceProvider,
            ObjectProvider<AuditLogService> auditLogServiceProvider) {
        this(
                liveCrowdService,
                bulkTaskImportServiceProvider == null ? null : bulkTaskImportServiceProvider.getIfAvailable(),
                auditLogServiceProvider == null ? null : auditLogServiceProvider.getIfAvailable()
        );
    }

    public TaskController(LiveCrowdService liveCrowdService) {
        this(liveCrowdService, (BulkTaskImportService) null, (AuditLogService) null);
    }

    public TaskController(LiveCrowdService liveCrowdService, BulkTaskImportService bulkTaskImportService) {
        this(liveCrowdService, bulkTaskImportService, (AuditLogService) null);
    }

    public TaskController(
            LiveCrowdService liveCrowdService,
            BulkTaskImportService bulkTaskImportService,
            AuditLogService auditLogService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.bulkTaskImportService = bulkTaskImportService != null
                ? bulkTaskImportService
                : new BulkTaskImportService(this.liveCrowdService);
        this.auditLogService = auditLogService;
    }

    /**
     * Lists live tasks managed by the server, scoped to the active workspace
     * ({@code ?workspaceId=}, {@code X-CrowdOS-Workspace}, API key workspace, or {@code ws-default}).
     *
     * @param workspaceId optional workspace filter ({@code "all"} or {@code "*"} for all workspaces)
     * @param httpRequest servlet request for header / API key workspace resolution
     * @return ordered list of task views
     */
    @GetMapping
    public List<LiveTaskView> listTasks(
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String resolvedWorkspace = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        return liveCrowdService.listTasks(resolvedWorkspace);
    }

    /**
     * Lists active tasks open for worker self-claim in the public task hall.
     *
     * @param participantId optional worker identifier to exclude already assigned tasks
     * @param workspaceId   optional workspace filter
     * @param httpRequest   servlet request for workspace resolution
     * @return ordered list of claimable task views
     */
    @GetMapping("/open")
    public List<LiveTaskView> listOpenTasks(
            @RequestParam(value = "participantId", required = false) String participantId,
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String resolvedWorkspace = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        return liveCrowdService.listOpenTasks(participantId, resolvedWorkspace);
    }

    /**
     * Lists soft-deleted tasks in the Recycle Bin (strictly read-only).
     * {@code ADMIN} sees all trashed tasks in the workspace; {@code MEMBER} sees only their own.
     */
    @GetMapping("/trash")
    public List<LiveTaskView> listTaskTrash(
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String resolvedWorkspace = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        return liveCrowdService.listTrashTasks(resolvedWorkspace, actor);
    }

    /**
     * Retrieves a single live task by identifier.
     *
     * @param taskId task identifier
     * @return task view
     */
    @GetMapping("/{taskId}")
    public LiveTaskView getTask(@PathVariable("taskId") String taskId) {
        return liveCrowdService.getTask(taskId);
    }

    /**
     * Creates a new live crowdsensing task and returns HTTP 201 Created.
     *
     * @param request     task creation payload
     * @param workspaceId optional query parameter workspace override
     * @param httpRequest servlet request for workspace resolution
     * @return 201 Created response containing the created task view
     */
    public ResponseEntity<LiveTaskView> createTask(CreateTaskRequest request) {
        return createTask(request, null, null);
    }

    @PostMapping
    public ResponseEntity<LiveTaskView> createTask(
            @RequestBody CreateTaskRequest request,
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        if (request == null) {
            throw new IllegalArgumentException("Task creation request body must not be null");
        }
        if (request.getWorkspaceId() == null || request.getWorkspaceId().trim().isEmpty()) {
            request.setWorkspaceId(WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest));
        }
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        LiveTaskView created = liveCrowdService.createTask(request, actor);
        recordAudit(
                httpRequest,
                created.getWorkspaceId(),
                "TASK_CREATE",
                "TASK",
                created.getId(),
                "Created task " + created.getId() + " (" + created.getTitle() + ")"
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Soft-deletes a task into the Recycle Bin (protected by ownership guard and submission guard).
     */
    public V183GovernanceModels.DeleteTaskResponse deleteTask(String taskId) {
        return deleteTask(taskId, false, null, null);
    }

    @DeleteMapping("/{taskId}")
    public V183GovernanceModels.DeleteTaskResponse deleteTask(
            @PathVariable("taskId") String taskId,
            @RequestParam(value = "force", required = false, defaultValue = "false") boolean force,
            @RequestParam(value = "reason", required = false) String reason,
            HttpServletRequest httpRequest) {
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        V183GovernanceModels.DeleteTaskResponse resp = liveCrowdService.softDeleteTask(taskId, force, reason, actor);
        if (resp == null || !resp.isDeleted()) {
            throw new NoSuchElementException("Task not found: " + taskId);
        }
        String ws = WorkspaceRequestResolver.resolveWorkspaceId(null, httpRequest);
        recordAudit(
                httpRequest,
                ws,
                "TASK_DELETE",
                "TASK",
                taskId,
                "Soft-deleted task " + taskId + (force ? " (force=true)" : "")
        );
        return resp;
    }

    /**
     * Restores a soft-deleted task from the Recycle Bin back to active state and emits {@code TASK_RESTORED}.
     */
    @PostMapping("/{taskId}/restore")
    public LiveTaskView restoreTask(
            @PathVariable("taskId") String taskId,
            HttpServletRequest httpRequest) {
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        LiveTaskView restored = liveCrowdService.restoreTask(taskId, actor);
        recordAudit(
                httpRequest,
                restored.getWorkspaceId(),
                "TASK_RESTORE",
                "TASK",
                restored.getId(),
                "Restored task " + restored.getId() + " from recycle bin"
        );
        return restored;
    }

    /**
     * Permanently purges a task from the Recycle Bin (ADMIN only).
     */
    @DeleteMapping("/{taskId}/purge")
    public V183GovernanceModels.PurgeTaskResponse purgeTask(
            @PathVariable("taskId") String taskId,
            HttpServletRequest httpRequest) {
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        V183GovernanceModels.PurgeTaskResponse resp = liveCrowdService.purgeTask(taskId, actor);
        String ws = WorkspaceRequestResolver.resolveWorkspaceId(null, httpRequest);
        recordAudit(
                httpRequest,
                ws,
                "TASK_PURGE",
                "TASK",
                taskId,
                "Permanently purged task " + taskId
        );
        return resp;
    }

    /**
     * Online-edits mutable properties of an active non-settled task (rejects settled/completed tasks with HTTP 409).
     *
     * @param taskId  task identifier
     * @param request partial update payload
     * @return updated task view
     */
    @PutMapping("/{taskId}")
    public LiveTaskView updateTask(
            @PathVariable("taskId") String taskId,
            @RequestBody UpdateTaskRequest request,
            HttpServletRequest httpRequest) {
        if (request == null) {
            throw new IllegalArgumentException("Task update request body must not be null");
        }
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        LiveTaskView updated = liveCrowdService.updateTask(taskId, request, actor);
        recordAudit(
                httpRequest,
                updated.getWorkspaceId(),
                "TASK_EDIT",
                "TASK",
                updated.getId(),
                "Updated task " + updated.getId() + " (" + updated.getTitle() + ")"
        );
        return updated;
    }

    /**
     * Executes a batch {@code DELETE}, {@code CLOSE}, or {@code DISPATCH} operation across multiple task IDs.
     *
     * @param request batch task action payload
     * @return batch execution summary with succeeded count and failed task IDs
     */
    @PostMapping("/batch")
    public BatchTaskActionResponse batchTaskAction(
            @RequestBody BatchTaskActionRequest request,
            HttpServletRequest httpRequest) {
        if (request == null) {
            throw new IllegalArgumentException("Batch task action request body must not be null");
        }
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        BatchTaskActionResponse resp = liveCrowdService.batchTaskAction(request, actor);
        String ws = WorkspaceRequestResolver.resolveWorkspaceId(null, httpRequest);
        recordAudit(
                httpRequest,
                ws,
                "TASK_BATCH_" + resp.getAction(),
                "TASK",
                String.join(",", request.getTaskIds() == null ? java.util.Collections.emptyList() : request.getTaskIds()),
                resp.getMessage()
        );
        return resp;
    }

    /**
     * Dispatches requested or ready live tasks using the active or requested scheduling algorithm.
     *
     * @param request     optional dispatch payload (defaults to empty {@link DispatchRequest} when omitted)
     * @param workspaceId optional workspace filter
     * @param httpRequest servlet request for workspace resolution
     * @return dispatch summary and assignment edges
     */
    @PostMapping("/dispatch")
    public DispatchResponse dispatch(
            @RequestBody(required = false) DispatchRequest request,
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        DispatchRequest effective = (request != null) ? request : new DispatchRequest();
        if (effective.getWorkspaceId() == null || effective.getWorkspaceId().trim().isEmpty()) {
            effective.setWorkspaceId(WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest));
        }
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        return liveCrowdService.dispatch(effective, actor);
    }

    /**
     * Evaluates submissions for a task via TRO quality evaluation and settles task rewards.
     *
     * @param taskId  task identifier
     * @param request optional evaluation payload (defaults to empty {@link EvaluateTaskRequest} when omitted)
     * @return evaluation response
     */
    @PostMapping("/{taskId}/evaluate")
    public EvaluateTaskResponse evaluateTask(
            @PathVariable("taskId") String taskId,
            @RequestBody(required = false) EvaluateTaskRequest request,
            HttpServletRequest httpRequest) {
        EvaluateTaskRequest effective = (request != null) ? request : new EvaluateTaskRequest();
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        return liveCrowdService.evaluateTask(taskId, effective, actor);
    }

    /**
     * Submits a participant sensing result for the specified task and returns HTTP 201 Created.
     *
     * @param taskId  task identifier
     * @param request submission payload
     * @return 201 Created response containing submission acknowledgement and optional evaluation
     */
    @PostMapping("/{taskId}/submissions")
    public ResponseEntity<SubmissionAckResponse> submitData(
            @PathVariable("taskId") String taskId,
            @RequestBody SubmitDataRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Submission request body must not be null");
        }
        SubmissionAckResponse ack = liveCrowdService.submitData(taskId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ack);
    }

    /**
     * Manually assigns one or more participants to a live task.
     *
     * @param taskId  task identifier
     * @param request manual assignment payload
     * @return updated task view
     */
    @PostMapping("/{taskId}/assign-manual")
    public LiveTaskView manualAssign(
            @PathVariable("taskId") String taskId,
            @RequestBody ManualAssignRequest request,
            HttpServletRequest httpRequest) {
        if (request == null) {
            throw new IllegalArgumentException("Manual assignment request body must not be null");
        }
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        return liveCrowdService.manualAssign(taskId, request, actor);
    }

    /**
     * Allows a worker to self-claim an open task from the public task hall (rejects self-claim on own task with 400).
     *
     * @param taskId  task identifier
     * @param request claim payload identifying the participant
     * @return updated task view
     */
    @PostMapping("/{taskId}/claim")
    public LiveTaskView claimTask(
            @PathVariable("taskId") String taskId,
            @RequestBody WorkerClaimRequest request,
            HttpServletRequest httpRequest) {
        if (request == null) {
            throw new IllegalArgumentException("Claim request body must not be null");
        }
        String actorUserId = FieldPasscodeFilter.getAuthenticatedUserId(httpRequest);
        return liveCrowdService.claimTask(taskId, request, actorUserId);
    }

    /**
     * Records a worker's {@code ACCEPT} or {@code DECLINE} response to an assigned task.
     *
     * @param taskId  task identifier
     * @param request worker response payload
     * @return updated task view
     */
    @PostMapping("/{taskId}/respond")
    public LiveTaskView respondToAssignment(
            @PathVariable("taskId") String taskId,
            @RequestBody WorkerRespondRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Worker response request body must not be null");
        }
        return liveCrowdService.respondToAssignment(taskId, request);
    }

    /**
     * Reviews an individual task submission ({@code APPROVE} or {@code REJECT}), persists an
     * audit row, and updates worker credibility and profile statistics.
     *
     * @param taskId       task identifier
     * @param submissionId submission identifier
     * @param request      review decision payload
     * @return persisted submission review record
     */
    @PostMapping("/{taskId}/submissions/{submissionId}/review")
    public SubmissionReviewRecord reviewSubmission(
            @PathVariable("taskId") String taskId,
            @PathVariable("submissionId") String submissionId,
            @RequestBody SubmissionReviewRequest request,
            HttpServletRequest httpRequest) {
        if (request == null) {
            throw new IllegalArgumentException("Submission review request body must not be null");
        }
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        return liveCrowdService.reviewSubmission(taskId, submissionId, request, actor);
    }

    /**
     * Saves normalized 2D bounding-box annotations onto an individual task submission.
     *
     * @param taskId       task identifier
     * @param submissionId submission identifier
     * @param request      annotation payload
     * @param httpRequest  servlet request for optional caller identity fallback
     * @return updated task submission
     */
    @PutMapping("/{taskId}/submissions/{submissionId}/annotations")
    public TaskSubmission saveSubmissionAnnotations(
            @PathVariable("taskId") String taskId,
            @PathVariable("submissionId") String submissionId,
            @RequestBody V18Models.SaveAnnotationsRequest request,
            HttpServletRequest httpRequest) {
        if (request == null) {
            throw new IllegalArgumentException("Annotations request body must not be null");
        }
        if (request.getReviewer() == null || request.getReviewer().trim().isEmpty()) {
            String actorName = resolveAuthenticatedActor(httpRequest);
            if (actorName != null) {
                request.setReviewer(actorName);
            }
        }
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        return liveCrowdService.saveSubmissionAnnotations(taskId, submissionId, request, actor);
    }

    /**
     * Submits a worker appeal challenging a rejected submission.
     *
     * @param taskId       task identifier
     * @param submissionId submission identifier
     * @param request      appeal payload
     * @param httpRequest  servlet request for optional bound participant resolution
     * @return updated task submission
     */
    @PostMapping("/{taskId}/submissions/{submissionId}/appeal")
    public TaskSubmission submitAppeal(
            @PathVariable("taskId") String taskId,
            @PathVariable("submissionId") String submissionId,
            @RequestBody V18Models.SubmitAppealRequest request,
            HttpServletRequest httpRequest) {
        if (request == null) {
            throw new IllegalArgumentException("Appeal request body must not be null");
        }
        if (httpRequest != null) {
            Object attr = httpRequest.getAttribute(FieldPasscodeFilter.ATTR_AUTH_USER);
            if (attr instanceof UserAccountView) {
                UserAccountView user = (UserAccountView) attr;
                if (("WORKER".equalsIgnoreCase(user.getRole()) || "MEMBER".equalsIgnoreCase(user.getRole()))
                        && user.getBoundParticipantId() != null
                        && !user.getBoundParticipantId().trim().isEmpty()
                        && (request.getParticipantId() == null || request.getParticipantId().trim().isEmpty())) {
                    request.setParticipantId(user.getBoundParticipantId().trim());
                }
            }
        }
        return liveCrowdService.submitAppeal(taskId, submissionId, request);
    }

    /**
     * Resolves a pending worker appeal ({@code UPHOLD} or {@code DENY}).
     *
     * @param taskId       task identifier
     * @param submissionId submission identifier
     * @param request      appeal resolution payload
     * @param httpRequest  servlet request for optional reviewer identity fallback
     * @return updated task submission
     */
    @PostMapping("/{taskId}/submissions/{submissionId}/appeal/resolve")
    public TaskSubmission resolveAppeal(
            @PathVariable("taskId") String taskId,
            @PathVariable("submissionId") String submissionId,
            @RequestBody V18Models.ResolveAppealRequest request,
            HttpServletRequest httpRequest) {
        if (request == null) {
            throw new IllegalArgumentException("Appeal resolution request body must not be null");
        }
        if (request.getReviewer() == null || request.getReviewer().trim().isEmpty()) {
            String actorName = resolveAuthenticatedActor(httpRequest);
            if (actorName != null) {
                request.setReviewer(actorName);
            }
        }
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        return liveCrowdService.resolveAppeal(taskId, submissionId, request, actor);
    }

    private void recordAudit(
            HttpServletRequest httpRequest,
            String workspaceId,
            String action,
            String targetType,
            String targetId,
            String summary) {
        if (auditLogService != null) {
            auditLogService.recordFromRequest(httpRequest, workspaceId, action, targetType, targetId, summary);
        }
    }

    private static String resolveAuthenticatedActor(HttpServletRequest httpRequest) {
        if (httpRequest == null) {
            return null;
        }
        Object attr = httpRequest.getAttribute(FieldPasscodeFilter.ATTR_AUTH_USER);
        if (attr instanceof UserAccountView) {
            UserAccountView user = (UserAccountView) attr;
            if (user.getDisplayName() != null && !user.getDisplayName().trim().isEmpty()) {
                return user.getDisplayName().trim();
            }
            if (user.getUsername() != null && !user.getUsername().trim().isEmpty()) {
                return user.getUsername().trim();
            }
        }
        return null;
    }

    /**
     * Explicitly settles a task, marking it {@code COMPLETED} and optionally distributing rewards.
     *
     * @param taskId  task identifier
     * @param request optional settlement options
     * @return settled task view
     */
    @PostMapping("/{taskId}/settle")
    public LiveTaskView settleTask(
            @PathVariable("taskId") String taskId,
            @RequestBody(required = false) SettleTaskRequest request,
            HttpServletRequest httpRequest) {
        SettleTaskRequest effective = request != null ? request : new SettleTaskRequest();
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        return liveCrowdService.settleTask(taskId, effective, actor);
    }

    /**
     * Manually closes a task without forcing truth discovery or reward settlement.
     *
     * @param taskId  task identifier
     * @param request optional close reason payload
     * @return closed task view
     */
    @PostMapping("/{taskId}/close")
    public LiveTaskView closeTask(
            @PathVariable("taskId") String taskId,
            @RequestBody(required = false) CloseTaskRequest request,
            HttpServletRequest httpRequest) {
        CloseTaskRequest effective = request != null ? request : new CloseTaskRequest();
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        LiveTaskView closed = liveCrowdService.closeTask(taskId, effective, actor);
        recordAudit(
                httpRequest,
                closed.getWorkspaceId(),
                "TASK_CLOSE",
                "TASK",
                closed.getId(),
                "Closed task " + closed.getId()
        );
        return closed;
    }

    @PostMapping("/import-csv")
    public ResponseEntity<BulkImportModels.BulkImportResponse> importCsv(
            @RequestBody BulkImportModels.BulkImportRequest request) {
        BulkImportModels.BulkImportResponse resp = bulkTaskImportService.importCsv(request);
        HttpStatus status = resp.isDryRun() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(resp);
    }

    @PostMapping("/import-geojson")
    public ResponseEntity<BulkImportModels.BulkImportResponse> importGeoJson(
            @RequestBody BulkImportModels.BulkImportRequest request) {
        BulkImportModels.BulkImportResponse resp = bulkTaskImportService.importGeoJson(request);
        HttpStatus status = resp.isDryRun() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(resp);
    }

    @GetMapping(value = "/import-template.csv", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> downloadCsvTemplate() {
        byte[] bytes = bulkTaskImportService.sampleCsvTemplate().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv;charset=UTF-8"));
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"crowdos-tasks-template.csv\"");
        return new ResponseEntity<>(bytes, headers, HttpStatus.OK);
    }

    @GetMapping(value = "/import-template.geojson", produces = "application/geo+json;charset=UTF-8")
    public ResponseEntity<byte[]> downloadGeoJsonTemplate() {
        byte[] bytes = bulkTaskImportService.sampleGeoJsonTemplate().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("application/geo+json;charset=UTF-8"));
        headers.set(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"crowdos-tasks-template.geojson\"");
        return new ResponseEntity<>(bytes, headers, HttpStatus.OK);
    }
}
