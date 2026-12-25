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

import cn.crowdos.dataservice.sensor.SensorIngestResult;
import cn.crowdos.dataservice.sensor.SensorSummary;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.model.ActiveAlgorithmResponse;
import cn.crowdos.server.model.ArchiveCampaignRequest;
import cn.crowdos.server.model.ArchiveCampaignResponse;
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
import cn.crowdos.server.model.SettleTaskRequest;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.SubmissionReviewRequest;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.UpdateParticipantRequest;
import cn.crowdos.server.model.UpdateTaskRequest;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.model.V183GovernanceModels;
import cn.crowdos.server.model.VlmReviewModels;
import cn.crowdos.server.model.WorkerAssignmentsResponse;
import cn.crowdos.server.model.WorkerClaimRequest;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.server.model.WorkerRespondRequest;
import cn.crowdos.simsys.dataset.DatasetSummary;
import cn.crowdos.simsys.scenario.ScenarioSpec;

import java.util.List;

/**
 * Frozen orchestration contract for live CrowdOS task lifecycle, participant management,
 * scheduling dispatch, TRO quality evaluation, sensor ingestion, and live benchmark execution.
 */
public interface LiveCrowdService {

    /**
     * Returns current system health metrics and live runtime counters.
     *
     * @return system health response
     */
    SystemHealthResponse getHealth();

    /**
     * Returns a full point-in-time snapshot of the live system state for dashboard rendering.
     *
     * @return system snapshot response
     */
    SystemSnapshotResponse getSnapshot();

    /**
     * Returns a workspace-scoped system snapshot ({@code "all"} or {@code "*"} returns across all workspaces).
     */
    default SystemSnapshotResponse getSnapshot(String workspaceId) {
        return getSnapshot();
    }

    /**
     * Lists all live tasks managed by the server.
     *
     * @return ordered list of task views
     */
    List<LiveTaskView> listTasks();

    /**
     * Lists live tasks filtered by workspace ({@code "all"} or {@code "*"} returns across all workspaces).
     */
    default List<LiveTaskView> listTasks(String workspaceId) {
        return listTasks();
    }

    /**
     * Retrieves a single task by identifier.
     *
     * @param taskId task identifier
     * @return task view
     * @throws java.util.NoSuchElementException if no task exists with {@code taskId}
     */
    LiveTaskView getTask(String taskId);

    /**
     * Creates and persists a new live crowdsensing task.
     *
     * @param request task creation parameters
     * @return newly created task view
     */
    LiveTaskView createTask(CreateTaskRequest request);

    /**
     * Deletes a task by identifier.
     *
     * @param taskId task identifier
     * @return {@code true} if the task existed and was removed, {@code false} otherwise
     */
    boolean deleteTask(String taskId);

    /**
     * Online-edits mutable fields of an active non-settled task.
     *
     * @param taskId  task identifier
     * @param request partial task update payload
     * @return updated task view
     */
    LiveTaskView updateTask(String taskId, UpdateTaskRequest request);

    /**
     * Executes a batch {@code DELETE}, {@code CLOSE}, or {@code DISPATCH} operation across task IDs.
     *
     * @param request batch action payload
     * @return summary of succeeded and failed task IDs
     */
    BatchTaskActionResponse batchTaskAction(BatchTaskActionRequest request);

    /**
     * Returns the currently active scheduling algorithm and its paper metadata.
     *
     * @return active algorithm response
     */
    ActiveAlgorithmResponse getActiveAlgorithm();

    /**
     * Selects the active scheduling algorithm in {@code CrowdKernel}.
     *
     * @param name registered algorithm name
     * @return updated active algorithm response
     */
    ActiveAlgorithmResponse setActiveAlgorithm(String name);

    /**
     * Runs task assignment dispatch for the requested (or all ready) tasks.
     *
     * @param request dispatch parameters (may be {@code null} for defaults)
     * @return dispatch result including assignment edges and cost/distance summary
     */
    DispatchResponse dispatch(DispatchRequest request);

    /**
     * Evaluates submissions for the specified task using a TRO quality evaluator,
     * updates participant credibility, and allocates task rewards.
     *
     * @param taskId  task identifier
     * @param request evaluation parameters (may be {@code null} for default method)
     * @return evaluation response
     */
    EvaluateTaskResponse evaluateTask(String taskId, EvaluateTaskRequest request);

    /**
     * Lists all registered human and virtual participants.
     *
     * @return ordered list of participant views
     */
    List<LiveParticipantView> listParticipants();

    /**
     * Retrieves a single participant by identifier.
     *
     * @param id participant identifier
     * @return participant view
     * @throws java.util.NoSuchElementException if no participant exists with {@code id}
     */
    LiveParticipantView getParticipant(String id);

    /**
     * Registers a new human or virtual participant.
     *
     * @param request registration parameters
     * @return registered participant view
     */
    LiveParticipantView registerParticipant(RegisterParticipantRequest request);

    /**
     * Updates mutable attributes (location, status, skills, reliability, bid cost, name) of a participant.
     *
     * @param id      participant identifier
     * @param request fields to update (non-null fields are applied)
     * @return updated participant view
     */
    LiveParticipantView updateParticipant(String id, UpdateParticipantRequest request);

    /**
     * Evicts a participant from the active runtime pool, releases unassigned active tasks back to
     * {@code READY}, clears live trajectories, and optionally purges their persistent worker profile.
     *
     * @param id           participant identifier
     * @param purgeProfile whether to also delete the persistent cross-campaign worker profile
     * @return eviction summary response
     */
    DeleteParticipantResponse deleteParticipant(String id, boolean purgeProfile);

    /**
     * Retrieves assigned tasks and recent submissions for a specific worker.
     *
     * @param participantId participant identifier
     * @return worker assignments response
     */
    WorkerAssignmentsResponse getWorkerAssignments(String participantId);

    /**
     * Submits a sensing result for a task and optionally triggers automatic TRO evaluation
     * once minimum submissions are met.
     *
     * @param taskId  task identifier
     * @param request submission payload
     * @return submission acknowledgement and optional evaluation result
     */
    SubmissionAckResponse submitData(String taskId, SubmitDataRequest request);

    /**
     * Ingests a raw sensor reading through {@code SensorPipelineService}.
     *
     * @param request sensor ingest payload
     * @return ingest result indicating acceptance or rejection
     */
    SensorIngestResult ingestSensor(SensorIngestRequest request);

    /**
     * Computes summary statistics for a device sensor stream over an optional time window.
     *
     * @param deviceId   device identifier
     * @param sensorType sensor type identifier
     * @param from       optional inclusive window start timestamp (millis)
     * @param to         optional inclusive window end timestamp (millis)
     * @return aggregated sensor summary
     */
    SensorSummary getSensorSummary(String deviceId, String sensorType, Long from, Long to);

    /**
     * Resets all tasks, participants, submissions, assignments, sensor history, and event history.
     *
     * @return fresh empty system snapshot
     */
    SystemSnapshotResponse resetAll();

    /**
     * Executes a multi-algorithm benchmark either against a preset, a real-world dataset sample,
     * or the current live canvas, including optional multi-seed statistical aggregation and
     * LaTeX/BibTeX/SVG publication exports.
     *
     * @param request benchmark configuration (may be {@code null} for defaults)
     * @return benchmark results with Markdown, CSV, LaTeX, BibTeX, and SVG exports
     */
    BenchmarkRunResponse runBenchmark(BenchmarkRunRequest request);

    /**
     * Lists all built-in anonymized real-world dataset samples available for one-click import.
     *
     * @return ordered list of built-in dataset summaries
     */
    List<DatasetSummary> listDatasets();

    /**
     * Imports a built-in real-world dataset sample or parses raw dataset text into a
     * {@link ScenarioSpec}, optionally loading it directly into the live canvas.
     *
     * @param request dataset import configuration
     * @return imported scenario metadata and optional updated live snapshot
     */
    DatasetImportResponse importDataset(DatasetImportRequest request);

    /**
     * Executes a multi-seed 1D parameter sensitivity sweep across synthetic presets, real-world
     * datasets, or the current live canvas, returning publication-ready Markdown, CSV, LaTeX,
     * BibTeX, and SVG exports.
     *
     * @param request parameter sweep configuration
     * @return sweep report and multi-format publication exports
     */
    ParameterSweepResponse runParameterSweep(ParameterSweepRequest request);

    /**
     * Recharges a participant's battery to the requested target level (clamped to {@code [0, 100]},
     * defaulting to {@code 100.0}), persists state, and publishes {@code PARTICIPANT_RECHARGED}.
     *
     * @param participantId participant identifier
     * @param request       optional recharge request
     * @return updated participant view
     */
    LiveParticipantView rechargeParticipant(String participantId, RechargeParticipantRequest request);

    /**
     * Returns current Geo-Indistinguishability (Geo-DP) privacy configuration and per-participant overlays.
     *
     * @return privacy configuration response
     */
    PrivacyConfigResponse getPrivacyConfig();

    /**
     * Updates live Geo-DP privacy settings, persists state, and publishes {@code PRIVACY_CONFIG_UPDATED}.
     *
     * @param request privacy config update parameters
     * @return updated privacy configuration response with refreshed overlays
     */
    PrivacyConfigResponse updatePrivacyConfig(PrivacyConfigRequest request);

    /**
     * Evaluates the Geo-DP privacy-utility tradeoff curve across privacy budgets {@code epsilons}
     * and renders a standalone XML SVG chart.
     *
     * @param request tradeoff evaluation configuration
     * @return privacy-utility tradeoff points and SVG chart
     */
    PrivacyTradeoffResponse evaluatePrivacyTradeoff(PrivacyTradeoffRequest request);

    /**
     * Evaluates and compares {@code StackelbergIncentive}, {@code PrivacyTruthfulAuction},
     * and {@code FirstPriceBaseline} on live or synthetic bidders, auditing IR and DSIC truthfulness.
     *
     * @param request incentive evaluation parameters
     * @return incentive comparison summaries and SVG chart
     */
    IncentiveEvaluateResponse evaluateIncentives(IncentiveEvaluateRequest request);

    /**
     * Converts the current live canvas (tasks and participants) into a {@link ScenarioSpec}
     * compatible with {@code crowdos-simsys}.
     *
     * @param name scenario name
     * @return constructed scenario specification
     */
    ScenarioSpec buildCurrentCanvasScenario(String name);

    // -------------------------------------------------------------------------
    // Milestone 9: Field Ops Dispatch/Claim/Review/Settle & Campaign Archival
    // -------------------------------------------------------------------------

    /**
     * Manually assigns one or more participants to a live task.
     *
     * @param taskId  task identifier
     * @param request manual assignment payload
     * @return updated task view
     */
    LiveTaskView manualAssign(String taskId, ManualAssignRequest request);

    /**
     * Lists active tasks open for worker self-claim in the public task hall.
     *
     * @param participantId optional worker identifier for filtering/ordering
     * @return ordered list of claimable task views
     */
    List<LiveTaskView> listOpenTasks(String participantId);

    /**
     * Lists active open tasks scoped to a workspace ({@code "all"} or {@code "*"} for all workspaces).
     */
    default List<LiveTaskView> listOpenTasks(String participantId, String workspaceId) {
        return listOpenTasks(participantId);
    }

    /**
     * Allows a worker to self-claim an open task from the public task hall.
     *
     * @param taskId  task identifier
     * @param request claim request identifying the participant
     * @return updated task view
     */
    LiveTaskView claimTask(String taskId, WorkerClaimRequest request);

    /**
     * Records a worker's {@code ACCEPT} or {@code DECLINE} response to an assigned task.
     *
     * @param taskId  task identifier
     * @param request worker response payload
     * @return updated task view
     */
    LiveTaskView respondToAssignment(String taskId, WorkerRespondRequest request);

    /**
     * Reviews an individual task submission ({@code APPROVE} or {@code REJECT}), updates
     * participant credibility and persistent profile statistics, and records a permanent audit row.
     *
     * @param taskId       task identifier
     * @param submissionId submission identifier
     * @param request      review decision payload
     * @return persisted submission review audit record
     */
    SubmissionReviewRecord reviewSubmission(String taskId, String submissionId, SubmissionReviewRequest request);

    /**
     * Explicitly settles a task, marking it {@code COMPLETED} and optionally distributing rewards.
     *
     * @param taskId  task identifier
     * @param request settle configuration (may be {@code null} for defaults)
     * @return settled task view
     */
    LiveTaskView settleTask(String taskId, SettleTaskRequest request);

    /**
     * Manually closes a task without forcing truth discovery or reward settlement.
     *
     * @param taskId  task identifier
     * @param request close request with optional reason
     * @return closed task view
     */
    LiveTaskView closeTask(String taskId, CloseTaskRequest request);

    /**
     * Lists all active and archived field collection campaigns newest first.
     *
     * @return list of campaign summaries
     */
    List<CampaignSummary> listCampaigns();

    /**
     * Lists campaigns filtered by workspace ({@code "all"} or {@code "*"} returns across all workspaces).
     */
    default List<CampaignSummary> listCampaigns(String workspaceId) {
        return listCampaigns();
    }

    /**
     * Retrieves full details (snapshot, media, reviews, experiment runs) for a single campaign.
     *
     * @param campaignId campaign identifier
     * @return campaign detail
     * @throws java.util.NoSuchElementException if no campaign exists with {@code campaignId}
     */
    CampaignDetail getCampaign(String campaignId);

    /**
     * Archives the current active campaign (preserving tasks, photos, reviews, and experiment runs)
     * and starts a fresh campaign while optionally keeping human worker profiles online.
     *
     * @param request archive request parameters (may be {@code null} for defaults)
     * @return archived campaign summary, new active campaign summary, and fresh live snapshot
     */
    ArchiveCampaignResponse archiveAndStartNewCampaign(ArchiveCampaignRequest request);

    /**
     * Lists permanent cross-campaign worker profiles ordered by cumulative reward and credibility.
     *
     * @return ordered list of worker profiles
     */
    List<WorkerProfileResponse> listWorkerProfiles();

    /**
     * Lists recorded research experiment runs newest first.
     *
     * @return ordered list of experiment run records
     */
    List<ExperimentRunRecord> listExperimentRuns();

    /**
     * Persists a permanent summary record for a completed research experiment run.
     *
     * @param kind    experiment kind (e.g. {@code BENCHMARK}, {@code SWEEP}, {@code PRIVACY_TRADEOFF}, {@code INCENTIVE_AUDIT})
     * @param title   human-readable run title
     * @param summary structured summary object or map
     * @return persisted experiment run record
     */
    ExperimentRunRecord recordExperimentRun(String kind, String title, Object summary);

    /**
     * Triggers on-demand VLM multimodal visual pre-review (or built-in forensics heuristics)
     * for a specific task submission and persists the result.
     */
    default VlmReviewModels.AiReviewResult runAiPreReview(String taskId, String submissionId) {
        throw new UnsupportedOperationException("AI pre-review is not supported by this implementation");
    }

    /**
     * Reviews multiple submissions in a single batch request ({@code APPROVE} or {@code REJECT}).
     */
    default BatchReviewModels.BatchReviewResponse batchReviewSubmissions(BatchReviewModels.BatchReviewRequest request) {
        throw new UnsupportedOperationException("Batch review is not supported by this implementation");
    }

    // -------------------------------------------------------------------------
    // v1.8.0 Field-to-Dataset: 2D Annotations, Worker Appeals & Payout Batches
    // -------------------------------------------------------------------------

    /**
     * Saves normalized 2D bounding-box annotations onto a task submission and emits {@code SUBMISSION_ANNOTATED}.
     */
    default TaskSubmission saveSubmissionAnnotations(
            String taskId, String submissionId, V18Models.SaveAnnotationsRequest request) {
        throw new UnsupportedOperationException("Submission annotations are not supported by this implementation");
    }

    /**
     * Records a worker appeal against a rejected submission and emits {@code SUBMISSION_APPEALED}.
     */
    default TaskSubmission submitAppeal(
            String taskId, String submissionId, V18Models.SubmitAppealRequest request) {
        throw new UnsupportedOperationException("Submission appeals are not supported by this implementation");
    }

    /**
     * Resolves a pending worker appeal ({@code UPHOLD} or {@code DENY}) and emits {@code APPEAL_RESOLVED}.
     */
    default TaskSubmission resolveAppeal(
            String taskId, String submissionId, V18Models.ResolveAppealRequest request) {
        throw new UnsupportedOperationException("Appeal resolution is not supported by this implementation");
    }

    /**
     * Atomically freezes all unpaid {@code APPROVED} submissions in the requested workspace into a locked payout batch.
     */
    default V18Models.PayoutBatchRecord freezePayoutBatch(V18Models.CreatePayoutBatchRequest request) {
        throw new UnsupportedOperationException("Payout batch freezing is not supported by this implementation");
    }

    // -------------------------------------------------------------------------
    // v1.8.3 Milestone 15: Bilateral Ownership, Anti-Self-Claim & Recycle Bin
    // -------------------------------------------------------------------------

    default LiveTaskView createTask(CreateTaskRequest request, UserAccountView actor) {
        return createTask(request);
    }

    default LiveTaskView updateTask(String taskId, UpdateTaskRequest request, UserAccountView actor) {
        return updateTask(taskId, request);
    }

    default V183GovernanceModels.DeleteTaskResponse softDeleteTask(
            String taskId, boolean force, String reason, UserAccountView actor) {
        boolean removed = deleteTask(taskId);
        return new V183GovernanceModels.DeleteTaskResponse(taskId, removed, removed, null, null, reason);
    }

    default List<LiveTaskView> listTrashTasks(String workspaceId, UserAccountView actor) {
        return java.util.Collections.emptyList();
    }

    default LiveTaskView restoreTask(String taskId, UserAccountView actor) {
        throw new UnsupportedOperationException("Task recycle bin restore is not supported by this implementation");
    }

    default V183GovernanceModels.PurgeTaskResponse purgeTask(String taskId, UserAccountView actor) {
        throw new UnsupportedOperationException("Task permanent purge is not supported by this implementation");
    }

    default int purgeWorkspaceTasks(String workspaceId) {
        return 0;
    }

    default BatchTaskActionResponse batchTaskAction(BatchTaskActionRequest request, UserAccountView actor) {
        return batchTaskAction(request);
    }

    default DispatchResponse dispatch(DispatchRequest request, UserAccountView actor) {
        return dispatch(request);
    }

    default LiveTaskView manualAssign(String taskId, ManualAssignRequest request, UserAccountView actor) {
        return manualAssign(taskId, request);
    }

    default LiveTaskView claimTask(String taskId, WorkerClaimRequest request, String actorUserId) {
        return claimTask(taskId, request);
    }

    default EvaluateTaskResponse evaluateTask(
            String taskId, EvaluateTaskRequest request, UserAccountView actor) {
        return evaluateTask(taskId, request);
    }

    default SubmissionReviewRecord reviewSubmission(
            String taskId, String submissionId, SubmissionReviewRequest request, UserAccountView actor) {
        return reviewSubmission(taskId, submissionId, request);
    }

    default TaskSubmission saveSubmissionAnnotations(
            String taskId, String submissionId, V18Models.SaveAnnotationsRequest request, UserAccountView actor) {
        return saveSubmissionAnnotations(taskId, submissionId, request);
    }

    default TaskSubmission resolveAppeal(
            String taskId, String submissionId, V18Models.ResolveAppealRequest request, UserAccountView actor) {
        return resolveAppeal(taskId, submissionId, request);
    }

    default LiveTaskView settleTask(String taskId, SettleTaskRequest request, UserAccountView actor) {
        return settleTask(taskId, request);
    }

    default LiveTaskView closeTask(String taskId, CloseTaskRequest request, UserAccountView actor) {
        return closeTask(taskId, request);
    }
}
