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
import cn.crowdos.server.model.ActiveAlgorithmResponse;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DatasetImportRequest;
import cn.crowdos.server.model.DatasetImportResponse;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.EvaluateTaskRequest;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.IncentiveEvaluateRequest;
import cn.crowdos.server.model.IncentiveEvaluateResponse;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ParameterSweepRequest;
import cn.crowdos.server.model.ParameterSweepResponse;
import cn.crowdos.server.model.PrivacyConfigRequest;
import cn.crowdos.server.model.PrivacyConfigResponse;
import cn.crowdos.server.model.PrivacyTradeoffRequest;
import cn.crowdos.server.model.PrivacyTradeoffResponse;
import cn.crowdos.server.model.RechargeParticipantRequest;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SensorIngestRequest;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.UpdateParticipantRequest;
import cn.crowdos.server.model.WorkerAssignmentsResponse;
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
     * Lists all live tasks managed by the server.
     *
     * @return ordered list of task views
     */
    List<LiveTaskView> listTasks();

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
}
