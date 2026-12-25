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
package cn.crowdos.server.service;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.dataservice.feedback.QualityFeedbackService;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.sensor.SensorIngestResult;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.dataservice.sensor.SensorSummary;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.config.CrowdOSAuthProperties;
import cn.crowdos.server.model.ActiveAlgorithmResponse;
import cn.crowdos.server.model.ArchiveCampaignRequest;
import cn.crowdos.server.model.ArchiveCampaignResponse;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.BatchReviewModels;
import cn.crowdos.server.model.BatchTaskActionRequest;
import cn.crowdos.server.model.BatchTaskActionResponse;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.CloseTaskRequest;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DatasetImportRequest;
import cn.crowdos.server.model.DatasetImportResponse;
import cn.crowdos.server.model.DeleteParticipantResponse;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.EvaluateTaskRequest;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.IncentiveEvaluateRequest;
import cn.crowdos.server.model.IncentiveEvaluateResponse;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ManualAssignRequest;
import cn.crowdos.server.model.ParameterSweepRequest;
import cn.crowdos.server.model.ParameterSweepResponse;
import cn.crowdos.server.model.PrivacyConfigRequest;
import cn.crowdos.server.model.PrivacyConfigResponse;
import cn.crowdos.server.model.PrivacyTradeoffRequest;
import cn.crowdos.server.model.PrivacyTradeoffResponse;
import cn.crowdos.server.model.RechargeParticipantRequest;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SensorIngestRequest;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SettleTaskRequest;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.SubmissionReviewRequest;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.UnassignedDiagnostic;
import cn.crowdos.server.model.UpdateParticipantRequest;
import cn.crowdos.server.model.UpdateTaskRequest;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.model.V183GovernanceModels;
import cn.crowdos.server.model.VlmReviewModels;
import cn.crowdos.server.model.WorkerAssignmentsResponse;
import cn.crowdos.server.model.WorkerClaimRequest;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.server.model.WorkerRespondRequest;
import cn.crowdos.server.service.domain.CampaignAndArchiveDelegate;
import cn.crowdos.server.service.domain.DispatchDiagnosticSupport;
import cn.crowdos.server.service.domain.DispatchOrchestrationDelegate;
import cn.crowdos.server.service.domain.LiveRuntimeContext;
import cn.crowdos.server.service.domain.QualityAndReviewDelegate;
import cn.crowdos.server.service.domain.ResearchSimulationDelegate;
import cn.crowdos.server.service.domain.ScenarioPresetSupport;
import cn.crowdos.server.service.domain.SubmissionVerificationSupport;
import cn.crowdos.server.service.domain.TaskAndParticipantDelegate;
import cn.crowdos.server.service.domain.TaskOwnershipGuard;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.simsys.dataset.DatasetSummary;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import cn.crowdos.starter.CrowdOSProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;

/**
 * Thread-safe {@link LiveCrowdService} facade delegating domain orchestration across cohesive
 * collaborators under {@code cn.crowdos.server.service.domain} while preserving full API and
 * constructor backwards compatibility.
 */
@Service
public class LiveCrowdServiceImpl implements LiveCrowdService {

    public static final String SERVER_VERSION = LiveRuntimeContext.SERVER_VERSION;
    public static final double DEFAULT_TASK_RADIUS = LiveRuntimeContext.DEFAULT_TASK_RADIUS;
    public static final double DEFAULT_REWARD_POOL = LiveRuntimeContext.DEFAULT_REWARD_POOL;
    public static final int DEFAULT_MIN_SUBMISSIONS = LiveRuntimeContext.DEFAULT_MIN_SUBMISSIONS;
    public static final int CREDIBILITY_INLIER_DELTA = LiveRuntimeContext.CREDIBILITY_INLIER_DELTA;
    public static final int CREDIBILITY_OUTLIER_DELTA = LiveRuntimeContext.CREDIBILITY_OUTLIER_DELTA;

    private final LiveRuntimeContext context;
    private final CampaignAndArchiveDelegate campaignDelegate;
    private final TaskAndParticipantDelegate taskAndParticipantDelegate;
    private final DispatchOrchestrationDelegate dispatchDelegate;
    private final QualityAndReviewDelegate qualityDelegate;
    private final ResearchSimulationDelegate researchDelegate;

    @Autowired
    public LiveCrowdServiceImpl(
            CrowdKernel kernel,
            ObjectProvider<AlgorithmCatalog> algorithmCatalogProvider,
            QualityEvaluatorRegistry evaluatorRegistry,
            ObjectProvider<QualityFeedbackService> qualityFeedbackServiceProvider,
            SensorPipelineService sensorPipelineService,
            ObjectProvider<BenchmarkRunner> benchmarkRunnerProvider,
            ObjectProvider<DatasetRegistry> datasetRegistryProvider,
            SseEventHub sseEventHub,
            RuntimeStateStore stateStore,
            ObjectProvider<CrowdOSProperties> propertiesProvider,
            ObjectProvider<FieldDeploymentService> fieldDeploymentServiceProvider,
            ObjectProvider<FormTemplateService> formTemplateServiceProvider,
            ObjectProvider<CrowdOSAuthProperties> authPropertiesProvider,
            ObjectProvider<VlmVisualReviewService> vlmVisualReviewServiceProvider,
            ObjectProvider<WebhookService> webhookServiceProvider,
            Environment environment) {
        this(
                kernel,
                algorithmCatalogProvider == null ? null : algorithmCatalogProvider.getIfAvailable(),
                evaluatorRegistry,
                qualityFeedbackServiceProvider == null ? null : qualityFeedbackServiceProvider.getIfAvailable(),
                sensorPipelineService,
                benchmarkRunnerProvider == null ? null : benchmarkRunnerProvider.getIfAvailable(),
                datasetRegistryProvider == null ? null : datasetRegistryProvider.getIfAvailable(),
                sseEventHub,
                stateStore,
                propertiesProvider == null ? null : propertiesProvider.getIfAvailable(),
                fieldDeploymentServiceProvider == null ? null : fieldDeploymentServiceProvider.getIfAvailable()
        );
        context.setFormTemplateService(formTemplateServiceProvider == null
                ? null : formTemplateServiceProvider.getIfAvailable());
        context.setAuthProperties(authPropertiesProvider == null
                ? null : authPropertiesProvider.getIfAvailable());
        context.setVlmVisualReviewService(vlmVisualReviewServiceProvider == null
                ? null : vlmVisualReviewServiceProvider.getIfAvailable());
        context.setWebhookService(webhookServiceProvider == null
                ? null : webhookServiceProvider.getIfAvailable());
        context.setEnvironment(environment);
    }

    public void setVlmVisualReviewService(VlmVisualReviewService vlmVisualReviewService) {
        context.setVlmVisualReviewService(vlmVisualReviewService);
    }

    public void setWebhookService(WebhookService webhookService) {
        context.setWebhookService(webhookService);
    }

    public LiveCrowdServiceImpl(
            CrowdKernel kernel,
            AlgorithmCatalog algorithmCatalog,
            QualityEvaluatorRegistry evaluatorRegistry,
            QualityFeedbackService qualityFeedbackService,
            SensorPipelineService sensorPipelineService,
            BenchmarkRunner benchmarkRunner,
            SseEventHub sseEventHub,
            RuntimeStateStore stateStore,
            CrowdOSProperties properties) {
        this(
                kernel,
                algorithmCatalog,
                evaluatorRegistry,
                qualityFeedbackService,
                sensorPipelineService,
                benchmarkRunner,
                null,
                sseEventHub,
                stateStore,
                properties,
                null
        );
    }

    public LiveCrowdServiceImpl(
            CrowdKernel kernel,
            AlgorithmCatalog algorithmCatalog,
            QualityEvaluatorRegistry evaluatorRegistry,
            QualityFeedbackService qualityFeedbackService,
            SensorPipelineService sensorPipelineService,
            BenchmarkRunner benchmarkRunner,
            DatasetRegistry datasetRegistry,
            SseEventHub sseEventHub,
            RuntimeStateStore stateStore,
            CrowdOSProperties properties) {
        this(
                kernel,
                algorithmCatalog,
                evaluatorRegistry,
                qualityFeedbackService,
                sensorPipelineService,
                benchmarkRunner,
                datasetRegistry,
                sseEventHub,
                stateStore,
                properties,
                null
        );
    }

    public LiveCrowdServiceImpl(
            CrowdKernel kernel,
            AlgorithmCatalog algorithmCatalog,
            QualityEvaluatorRegistry evaluatorRegistry,
            QualityFeedbackService qualityFeedbackService,
            SensorPipelineService sensorPipelineService,
            BenchmarkRunner benchmarkRunner,
            DatasetRegistry datasetRegistry,
            SseEventHub sseEventHub,
            RuntimeStateStore stateStore,
            CrowdOSProperties properties,
            FieldDeploymentService fieldDeploymentService) {
        final SseEventHub effectiveHub = sseEventHub != null ? sseEventHub : new SseEventHubImpl();
        this.context = new LiveRuntimeContext(
                kernel,
                algorithmCatalog,
                evaluatorRegistry,
                qualityFeedbackService,
                sensorPipelineService,
                benchmarkRunner,
                datasetRegistry,
                effectiveHub,
                stateStore,
                properties,
                fieldDeploymentService,
                (participant, coordinate) -> participant.setLocationInternal(coordinate),
                () -> (effectiveHub instanceof SseEventHubImpl)
                        && ((SseEventHubImpl) effectiveHub).isSubscribedTo(kernel.getEventBus()),
                (lat, lng) -> FieldDeploymentServiceImpl.mapGpsToCampusCanvas(lat.doubleValue(), lng.doubleValue())
        );

        this.campaignDelegate = new CampaignAndArchiveDelegate(context);
        this.context.setPersistLockedTrigger(campaignDelegate::persistStateLocked);
        this.taskAndParticipantDelegate = new TaskAndParticipantDelegate(context, campaignDelegate);
        DispatchDiagnosticSupport diagnosticSupport = new DispatchDiagnosticSupport(context);
        this.dispatchDelegate = new DispatchOrchestrationDelegate(context, diagnosticSupport);
        SubmissionVerificationSupport verificationSupport =
                new SubmissionVerificationSupport(context, campaignDelegate);
        this.qualityDelegate = new QualityAndReviewDelegate(context, campaignDelegate, verificationSupport);
        ScenarioPresetSupport scenarioPresetSupport = new ScenarioPresetSupport(context);
        this.researchDelegate = new ResearchSimulationDelegate(
                context, campaignDelegate, dispatchDelegate, qualityDelegate, scenarioPresetSupport
        );

        campaignDelegate.recoverFromDisk();
        context.getLock().writeLock().lock();
        try {
            campaignDelegate.ensureActiveCampaignInitializedLocked();
        } finally {
            context.getLock().writeLock().unlock();
        }
    }

    // -------------------------------------------------------------------------
    // Health, Snapshot, Task & Participant CRUD, Sensors, Reset
    // -------------------------------------------------------------------------

    @Override
    public SystemHealthResponse getHealth() {
        return taskAndParticipantDelegate.getHealth();
    }

    @Override
    public SystemSnapshotResponse getSnapshot() {
        return taskAndParticipantDelegate.getSnapshot();
    }

    @Override
    public SystemSnapshotResponse getSnapshot(String workspaceId) {
        return taskAndParticipantDelegate.getSnapshot(workspaceId);
    }

    @Override
    public List<LiveTaskView> listTasks() {
        return taskAndParticipantDelegate.listTasks();
    }

    @Override
    public List<LiveTaskView> listTasks(String workspaceId) {
        return taskAndParticipantDelegate.listTasks(workspaceId);
    }

    @Override
    public LiveTaskView getTask(String taskId) {
        return taskAndParticipantDelegate.getTask(taskId);
    }

    @Override
    public LiveTaskView createTask(CreateTaskRequest request) {
        return taskAndParticipantDelegate.createTask(request);
    }

    @Override
    public LiveTaskView createTask(CreateTaskRequest request, UserAccountView actor) {
        return taskAndParticipantDelegate.createTask(request, actor);
    }

    @Override
    public boolean deleteTask(String taskId) {
        return taskAndParticipantDelegate.deleteTask(taskId);
    }

    @Override
    public V183GovernanceModels.DeleteTaskResponse softDeleteTask(
            String taskId, boolean force, String reason, UserAccountView actor) {
        return taskAndParticipantDelegate.softDeleteTask(taskId, force, reason, actor);
    }

    @Override
    public List<LiveTaskView> listTrashTasks(String workspaceId, UserAccountView actor) {
        return taskAndParticipantDelegate.listTrashTasks(workspaceId, actor);
    }

    @Override
    public LiveTaskView restoreTask(String taskId, UserAccountView actor) {
        return taskAndParticipantDelegate.restoreTask(taskId, actor);
    }

    @Override
    public V183GovernanceModels.PurgeTaskResponse purgeTask(String taskId, UserAccountView actor) {
        return taskAndParticipantDelegate.purgeTask(taskId, actor);
    }

    @Override
    public int purgeWorkspaceTasks(String workspaceId) {
        return taskAndParticipantDelegate.purgeWorkspaceTasks(workspaceId);
    }

    @Override
    public LiveTaskView updateTask(String taskId, UpdateTaskRequest request) {
        return taskAndParticipantDelegate.updateTask(taskId, request);
    }

    @Override
    public LiveTaskView updateTask(String taskId, UpdateTaskRequest request, UserAccountView actor) {
        return taskAndParticipantDelegate.updateTask(taskId, request, actor);
    }

    @Override
    public BatchTaskActionResponse batchTaskAction(BatchTaskActionRequest request) {
        return batchTaskAction(request, null);
    }

    @Override
    public BatchTaskActionResponse batchTaskAction(BatchTaskActionRequest request, UserAccountView actor) {
        if (request == null) {
            throw new IllegalArgumentException("BatchTaskActionRequest must not be null");
        }
        String rawAction = request.getAction();
        if (rawAction == null || rawAction.trim().isEmpty()) {
            throw new IllegalArgumentException("Batch action is required (DELETE, CLOSE, or DISPATCH)");
        }
        String action = rawAction.trim().toUpperCase(Locale.ROOT);
        if (!"DELETE".equals(action) && !"CLOSE".equals(action) && !"DISPATCH".equals(action)) {
            throw new IllegalArgumentException(
                    "Unsupported batch task action '" + rawAction + "'. Expected DELETE, CLOSE, or DISPATCH."
            );
        }
        List<String> cleanIds = LiveRuntimeContext.sanitizeIds(request.getTaskIds());
        if (cleanIds.isEmpty()) {
            throw new IllegalArgumentException("taskIds must contain at least one non-blank task identifier");
        }

        // Enforce ownership upfront for any non-ADMIN actor across existing targeted tasks
        if (!TaskOwnershipGuard.isAdminOrLocalDemo(actor)) {
            context.getLock().readLock().lock();
            try {
                for (String tid : cleanIds) {
                    LiveTask t = context.getTasksById().get(tid);
                    if (t != null && !t.isDeleted()) {
                        TaskOwnershipGuard.assertCanManageTask(t, actor);
                    }
                }
            } finally {
                context.getLock().readLock().unlock();
            }
        }

        int requestedCount = cleanIds.size();
        int succeededCount = 0;
        List<String> failedTaskIds = new ArrayList<>();

        if ("DELETE".equals(action)) {
            for (String tid : cleanIds) {
                try {
                    V183GovernanceModels.DeleteTaskResponse resp = softDeleteTask(tid, false, null, actor);
                    if (resp != null && resp.isDeleted()) {
                        succeededCount++;
                    } else {
                        failedTaskIds.add(tid);
                    }
                } catch (NoSuchElementException | V183GovernanceModels.ApiStatusException ex) {
                    if (ex instanceof V183GovernanceModels.ApiStatusException
                            && ((V183GovernanceModels.ApiStatusException) ex).getStatus() == 403) {
                        throw ex;
                    }
                    failedTaskIds.add(tid);
                }
            }
        } else if ("CLOSE".equals(action)) {
            CloseTaskRequest closeReq = new CloseTaskRequest(request.getCloseReason());
            for (String tid : cleanIds) {
                try {
                    closeTask(tid, closeReq, actor);
                    succeededCount++;
                } catch (NoSuchElementException | IllegalStateException | IllegalArgumentException ex) {
                    failedTaskIds.add(tid);
                }
            }
        } else {
            // DISPATCH: partition existing active tasks vs missing/terminal tasks gracefully
            List<String> dispatchableIds = new ArrayList<>();
            context.getLock().readLock().lock();
            try {
                for (String tid : cleanIds) {
                    LiveTask t = context.getTasksById().get(tid);
                    if (t == null
                            || t.isDeleted()
                            || "COMPLETED".equalsIgnoreCase(t.getLiveStatus())
                            || "CLOSED".equalsIgnoreCase(t.getLiveStatus())) {
                        failedTaskIds.add(tid);
                    } else {
                        dispatchableIds.add(tid);
                    }
                }
            } finally {
                context.getLock().readLock().unlock();
            }

            if (!dispatchableIds.isEmpty()) {
                DispatchRequest dispatchReq = new DispatchRequest();
                dispatchReq.setTaskIds(dispatchableIds);
                dispatchReq.setAlgorithm(request.getAlgorithm());
                DispatchResponse dispatchResp = dispatch(dispatchReq, actor);
                Set<String> assignedIds = new LinkedHashSet<>();
                if (dispatchResp != null && dispatchResp.getEdges() != null) {
                    for (AssignmentEdge edge : dispatchResp.getEdges()) {
                        if (edge != null && edge.getTaskId() != null) {
                            assignedIds.add(edge.getTaskId());
                        }
                    }
                }
                for (String tid : dispatchableIds) {
                    if (assignedIds.contains(tid)) {
                        succeededCount++;
                    } else {
                        failedTaskIds.add(tid);
                    }
                }
            }
        }

        String message = "Batch " + action + ": " + succeededCount + "/" + requestedCount + " succeeded";
        if (!failedTaskIds.isEmpty()) {
            message += " (" + failedTaskIds.size() + " failed)";
        }
        return new BatchTaskActionResponse(action, requestedCount, succeededCount, failedTaskIds, message);
    }

    @Override
    public List<LiveParticipantView> listParticipants() {
        return taskAndParticipantDelegate.listParticipants();
    }

    @Override
    public LiveParticipantView getParticipant(String id) {
        return taskAndParticipantDelegate.getParticipant(id);
    }

    @Override
    public LiveParticipantView registerParticipant(RegisterParticipantRequest request) {
        return taskAndParticipantDelegate.registerParticipant(request);
    }

    @Override
    public LiveParticipantView updateParticipant(String id, UpdateParticipantRequest request) {
        return taskAndParticipantDelegate.updateParticipant(id, request);
    }

    @Override
    public DeleteParticipantResponse deleteParticipant(String id, boolean purgeProfile) {
        return taskAndParticipantDelegate.deleteParticipant(id, purgeProfile);
    }

    @Override
    public LiveParticipantView rechargeParticipant(String participantId, RechargeParticipantRequest request) {
        return taskAndParticipantDelegate.rechargeParticipant(participantId, request);
    }

    @Override
    public WorkerAssignmentsResponse getWorkerAssignments(String participantId) {
        return taskAndParticipantDelegate.getWorkerAssignments(participantId);
    }

    @Override
    public SensorIngestResult ingestSensor(SensorIngestRequest request) {
        return taskAndParticipantDelegate.ingestSensor(request);
    }

    @Override
    public SensorSummary getSensorSummary(String deviceId, String sensorType, Long from, Long to) {
        return taskAndParticipantDelegate.getSensorSummary(deviceId, sensorType, from, to);
    }

    @Override
    public SystemSnapshotResponse resetAll() {
        return taskAndParticipantDelegate.resetAll();
    }

    // -------------------------------------------------------------------------
    // Dispatch, Algorithms, Manual Assign, Claim, Respond, Bundles, SLA
    // -------------------------------------------------------------------------

    @Override
    public ActiveAlgorithmResponse getActiveAlgorithm() {
        return dispatchDelegate.getActiveAlgorithm();
    }

    @Override
    public ActiveAlgorithmResponse setActiveAlgorithm(String name) {
        return dispatchDelegate.setActiveAlgorithm(name);
    }

    @Override
    public DispatchResponse dispatch(DispatchRequest request) {
        return dispatchDelegate.dispatch(request);
    }

    @Override
    public DispatchResponse dispatch(DispatchRequest request, UserAccountView actor) {
        return dispatchDelegate.dispatch(request, actor);
    }

    @Override
    public LiveTaskView manualAssign(String taskId, ManualAssignRequest request) {
        return dispatchDelegate.assignTaskManually(taskId, request);
    }

    @Override
    public LiveTaskView manualAssign(String taskId, ManualAssignRequest request, UserAccountView actor) {
        return dispatchDelegate.assignTaskManually(taskId, request, actor);
    }

    @Override
    public List<LiveTaskView> listOpenTasks(String participantId) {
        return dispatchDelegate.listOpenTasks(participantId);
    }

    @Override
    public List<LiveTaskView> listOpenTasks(String participantId, String workspaceId) {
        return dispatchDelegate.listOpenTasks(participantId, workspaceId);
    }

    @Override
    public LiveTaskView claimTask(String taskId, WorkerClaimRequest request) {
        return dispatchDelegate.claimTask(taskId, request);
    }

    @Override
    public LiveTaskView claimTask(String taskId, WorkerClaimRequest request, String actorUserId) {
        return dispatchDelegate.claimTask(taskId, request, actorUserId);
    }

    @Override
    public LiveTaskView respondToAssignment(String taskId, WorkerRespondRequest request) {
        return dispatchDelegate.respondToAssignment(taskId, request);
    }

    public void assignBundleIdToTasks(List<String> taskIds, String bundleId) {
        dispatchDelegate.assignBundleIdToTasks(taskIds, bundleId);
    }

    public void clearBundleIdFromTasks(String bundleId) {
        dispatchDelegate.clearBundleIdFromTasks(bundleId);
    }

    public List<LiveTaskView> claimBundleTasksAtomically(List<String> taskIds, String participantId) {
        return dispatchDelegate.claimBundleTasksAtomically(taskIds, participantId);
    }

    public V15Models.InterruptTaskResponse interruptAndReassignTask(
            String taskId,
            V15Models.InterruptTaskRequest request) {
        return dispatchDelegate.interruptAndReassignTask(taskId, request);
    }

    public V15Models.SlaSweepResponse sweepSlaViolations() {
        return dispatchDelegate.sweepSlaViolations();
    }

    // -------------------------------------------------------------------------
    // Submissions, TRO Evaluation, Review, VLM Pre-Review, Settle, Close, Reuse
    // -------------------------------------------------------------------------

    @Override
    public SubmissionAckResponse submitData(String taskId, SubmitDataRequest request) {
        return qualityDelegate.submitData(taskId, request);
    }

    @Override
    public EvaluateTaskResponse evaluateTask(String taskId, EvaluateTaskRequest request) {
        return qualityDelegate.evaluateTask(taskId, request);
    }

    @Override
    public EvaluateTaskResponse evaluateTask(
            String taskId, EvaluateTaskRequest request, UserAccountView actor) {
        return qualityDelegate.evaluateTask(taskId, request, actor);
    }

    @Override
    public SubmissionReviewRecord reviewSubmission(
            String taskId, String submissionId, SubmissionReviewRequest request) {
        return qualityDelegate.reviewSubmission(taskId, submissionId, request);
    }

    @Override
    public SubmissionReviewRecord reviewSubmission(
            String taskId, String submissionId, SubmissionReviewRequest request, UserAccountView actor) {
        return qualityDelegate.reviewSubmission(taskId, submissionId, request, actor);
    }

    @Override
    public VlmReviewModels.AiReviewResult runAiPreReview(String taskId, String submissionId) {
        return qualityDelegate.runAiPreReview(taskId, submissionId);
    }

    @Override
    public BatchReviewModels.BatchReviewResponse batchReviewSubmissions(
            BatchReviewModels.BatchReviewRequest request) {
        return qualityDelegate.batchReviewSubmissions(request);
    }

    @Override
    public TaskSubmission saveSubmissionAnnotations(
            String taskId, String submissionId, V18Models.SaveAnnotationsRequest request) {
        return qualityDelegate.saveSubmissionAnnotations(taskId, submissionId, request);
    }

    @Override
    public TaskSubmission saveSubmissionAnnotations(
            String taskId, String submissionId, V18Models.SaveAnnotationsRequest request, UserAccountView actor) {
        return qualityDelegate.saveSubmissionAnnotations(taskId, submissionId, request, actor);
    }

    @Override
    public TaskSubmission submitAppeal(
            String taskId, String submissionId, V18Models.SubmitAppealRequest request) {
        return qualityDelegate.submitAppeal(taskId, submissionId, request);
    }

    @Override
    public TaskSubmission resolveAppeal(
            String taskId, String submissionId, V18Models.ResolveAppealRequest request) {
        return qualityDelegate.resolveAppeal(taskId, submissionId, request);
    }

    @Override
    public TaskSubmission resolveAppeal(
            String taskId, String submissionId, V18Models.ResolveAppealRequest request, UserAccountView actor) {
        return qualityDelegate.resolveAppeal(taskId, submissionId, request, actor);
    }

    @Override
    public V18Models.PayoutBatchRecord freezePayoutBatch(V18Models.CreatePayoutBatchRequest request) {
        return qualityDelegate.freezePayoutBatch(request);
    }

    @Override
    public LiveTaskView settleTask(String taskId, SettleTaskRequest request) {
        return qualityDelegate.settleTask(taskId, request);
    }

    @Override
    public LiveTaskView settleTask(String taskId, SettleTaskRequest request, UserAccountView actor) {
        return qualityDelegate.settleTask(taskId, request, actor);
    }

    @Override
    public LiveTaskView closeTask(String taskId, CloseTaskRequest request) {
        return qualityDelegate.closeTask(taskId, request);
    }

    @Override
    public LiveTaskView closeTask(String taskId, CloseTaskRequest request, UserAccountView actor) {
        return qualityDelegate.closeTask(taskId, request, actor);
    }

    public SubmissionAckResponse applyReusedSubmission(
            String targetTaskId,
            String sourceTaskId,
            String sourceSubmissionId,
            String note) {
        return qualityDelegate.applyReusedSubmission(targetTaskId, sourceTaskId, sourceSubmissionId, note);
    }

    // -------------------------------------------------------------------------
    // Campaigns, Worker Profiles & Experiment Runs
    // -------------------------------------------------------------------------

    @Override
    public List<CampaignSummary> listCampaigns() {
        return campaignDelegate.listCampaigns();
    }

    @Override
    public List<CampaignSummary> listCampaigns(String workspaceId) {
        return campaignDelegate.listCampaigns(workspaceId);
    }

    @Override
    public CampaignDetail getCampaign(String campaignId) {
        return campaignDelegate.getCampaign(campaignId);
    }

    @Override
    public ArchiveCampaignResponse archiveAndStartNewCampaign(ArchiveCampaignRequest request) {
        return campaignDelegate.archiveAndStartNewCampaign(request);
    }

    @Override
    public List<WorkerProfileResponse> listWorkerProfiles() {
        return campaignDelegate.listWorkerProfiles();
    }

    @Override
    public List<ExperimentRunRecord> listExperimentRuns() {
        return campaignDelegate.listExperimentRuns();
    }

    public List<ExperimentRunRecord> listExperimentRuns(String campaignId, String kind, int limit) {
        return campaignDelegate.listExperimentRuns(campaignId, kind, limit);
    }

    @Override
    public ExperimentRunRecord recordExperimentRun(String kind, String title, Object summary) {
        return campaignDelegate.recordExperimentRun(kind, title, summary);
    }

    public String getActiveCampaignId() {
        return campaignDelegate.getActiveCampaignId();
    }

    // -------------------------------------------------------------------------
    // Research, Benchmarks, Datasets, Sweeps, Privacy & Incentives
    // -------------------------------------------------------------------------

    @Override
    public BenchmarkRunResponse runBenchmark(BenchmarkRunRequest request) {
        return researchDelegate.runBenchmark(request);
    }

    @Override
    public List<DatasetSummary> listDatasets() {
        return researchDelegate.listDatasets();
    }

    @Override
    public DatasetImportResponse importDataset(DatasetImportRequest request) {
        return researchDelegate.importDataset(request);
    }

    @Override
    public ParameterSweepResponse runParameterSweep(ParameterSweepRequest request) {
        return researchDelegate.runParameterSweep(request);
    }

    @Override
    public PrivacyConfigResponse getPrivacyConfig() {
        return researchDelegate.getPrivacyConfig();
    }

    @Override
    public PrivacyConfigResponse updatePrivacyConfig(PrivacyConfigRequest request) {
        return researchDelegate.updatePrivacyConfig(request);
    }

    @Override
    public PrivacyTradeoffResponse evaluatePrivacyTradeoff(PrivacyTradeoffRequest request) {
        return researchDelegate.evaluatePrivacyTradeoff(request);
    }

    @Override
    public IncentiveEvaluateResponse evaluateIncentives(IncentiveEvaluateRequest request) {
        return researchDelegate.evaluateIncentives(request);
    }

    @Override
    public ScenarioSpec buildCurrentCanvasScenario(String name) {
        return researchDelegate.buildCurrentCanvasScenario(name);
    }

    // -------------------------------------------------------------------------
    // Public & Package-Private Coordination Helpers
    // -------------------------------------------------------------------------

    public CrowdKernel getKernel() {
        return context.getKernel();
    }

    public void publishServerEvent(String type, String summary, Map<String, Object> data) {
        context.publishServerEvent(type, summary, data);
    }

    public List<TaskSubmission> listAllSubmissionsSnapshot() {
        return taskAndParticipantDelegate.listAllSubmissionsSnapshot();
    }

    public List<TaskSubmission> listTaskSubmissions(String taskId) {
        return taskAndParticipantDelegate.listTaskSubmissions(taskId);
    }

    AlgorithmCatalog getAlgorithmCatalog() {
        return context.getAlgorithmCatalog();
    }

    int getStepNumber() {
        return researchDelegate.getStepNumber();
    }

    void resetStepNumber() {
        researchDelegate.resetStepNumber();
    }

    boolean hasBuiltInDataset(String sampleId) {
        return researchDelegate.hasBuiltInDataset(sampleId);
    }

    SystemSnapshotResponse loadBuiltInDatasetToCanvas(
            String sampleId,
            Integer maxTasks,
            Integer maxParticipants,
            long seed,
            boolean clearExisting) {
        return researchDelegate.loadBuiltInDatasetToCanvas(
                sampleId, maxTasks, maxParticipants, seed, clearExisting
        );
    }

    SystemSnapshotResponse loadScenarioPreset(
            ScenarioSpec scenario,
            SyntheticScenarioGenerator.Preset preset,
            long seed,
            boolean clearExisting) {
        return researchDelegate.loadScenarioPreset(scenario, preset, seed, clearExisting);
    }

    List<LiveParticipantView> spawnVirtualWorkersBatch(List<RegisterParticipantRequest> requests) {
        return researchDelegate.spawnVirtualWorkersBatch(requests);
    }

    HybridStepResult executeHybridStep(
            Long requestedSeed,
            boolean autoDispatch,
            boolean autoEvaluate,
            String evaluationMethod) {
        ResearchSimulationDelegate.HybridStepOutcome outcome =
                researchDelegate.executeHybridStep(requestedSeed, autoDispatch, autoEvaluate, evaluationMethod);
        return new HybridStepResult(
                outcome.getStepNumber(),
                outcome.getMovedWorkers(),
                outcome.getNewSubmissions(),
                outcome.getDropouts(),
                outcome.getEvaluatedTasks(),
                outcome.getSnapshot()
        );
    }

    void persistCurrentState() {
        campaignDelegate.persistCurrentState();
    }

    List<UnassignedDiagnostic> diagnoseUnassignedTasks(String selectedTaskId) {
        return dispatchDelegate.diagnoseUnassignedTasks(selectedTaskId);
    }

    static ServerEventPayload buildEvent(String type, String summary, Map<String, Object> data) {
        return LiveRuntimeContext.buildEvent(type, summary, data);
    }

    static String normalizeEvaluationMethod(String rawMethod) {
        return QualityAndReviewDelegate.normalizeEvaluationMethod(rawMethod);
    }

    static SyntheticScenarioGenerator.Preset parsePreset(String rawPreset) {
        return ScenarioPresetSupport.parsePreset(rawPreset);
    }

    static double round4(double value) {
        return LiveRuntimeContext.round4(value);
    }

    static V16Models.WorkerTier computeWorkerTier(
            int approvedSubmissions,
            int rejectedSubmissions,
            int goldAttempts,
            int goldPassed) {
        return CampaignAndArchiveDelegate.computeWorkerTier(
                approvedSubmissions, rejectedSubmissions, goldAttempts, goldPassed
        );
    }

    static boolean isAllWorkspaces(String workspaceId) {
        return LiveRuntimeContext.isAllWorkspaces(workspaceId);
    }

    static String normalizeWorkspaceId(String workspaceId) {
        return LiveRuntimeContext.normalizeWorkspaceId(workspaceId);
    }

    static boolean matchesWorkspace(String itemWorkspaceId, String requestedWorkspaceId) {
        return LiveRuntimeContext.matchesWorkspace(itemWorkspaceId, requestedWorkspaceId);
    }

    static final class HybridStepResult {
        final int stepNumber;
        final int movedWorkers;
        final int newSubmissions;
        final int dropouts;
        final int evaluatedTasks;
        final SystemSnapshotResponse snapshot;

        HybridStepResult(
                int stepNumber,
                int movedWorkers,
                int newSubmissions,
                int dropouts,
                int evaluatedTasks,
                SystemSnapshotResponse snapshot) {
            this.stepNumber = stepNumber;
            this.movedWorkers = movedWorkers;
            this.newSubmissions = newSubmissions;
            this.dropouts = dropouts;
            this.evaluatedTasks = evaluatedTasks;
            this.snapshot = snapshot;
        }
    }
}
