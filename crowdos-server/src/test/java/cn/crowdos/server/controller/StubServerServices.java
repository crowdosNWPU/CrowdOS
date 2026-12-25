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

import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.dataservice.sensor.SensorIngestResult;
import cn.crowdos.dataservice.sensor.SensorSummary;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.sensor.SensorData;
import cn.crowdos.server.model.ActiveAlgorithmResponse;
import cn.crowdos.server.model.AgentChatRequest;
import cn.crowdos.server.model.AgentChatResponse;
import cn.crowdos.server.model.AgentStatusResponse;
import cn.crowdos.server.model.AgentToolStep;
import cn.crowdos.server.model.ArchiveCampaignRequest;
import cn.crowdos.server.model.ArchiveCampaignResponse;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.BatchTaskActionRequest;
import cn.crowdos.server.model.BatchTaskActionResponse;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.CitedPaperInfo;
import cn.crowdos.server.model.CloseTaskRequest;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DatasetImportRequest;
import cn.crowdos.server.model.DatasetImportResponse;
import cn.crowdos.server.model.DeleteParticipantResponse;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.EvaluateTaskRequest;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.ExperimentAnalysisRequest;
import cn.crowdos.server.model.ExperimentAnalysisResponse;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.HybridPresetRequest;
import cn.crowdos.server.model.HybridSpawnRequest;
import cn.crowdos.server.model.HybridStepRequest;
import cn.crowdos.server.model.HybridStepResponse;
import cn.crowdos.server.model.IncentiveEvaluateRequest;
import cn.crowdos.server.model.IncentiveEvaluateResponse;
import cn.crowdos.server.model.IncentiveMechanismSummary;
import cn.crowdos.server.model.LeaderboardEntry;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ManualAssignRequest;
import cn.crowdos.server.model.ParameterSweepRequest;
import cn.crowdos.server.model.ParameterSweepResponse;
import cn.crowdos.server.model.ParticipantPrivacyOverlay;
import cn.crowdos.server.model.PrivacyConfigRequest;
import cn.crowdos.server.model.PrivacyConfigResponse;
import cn.crowdos.server.model.PrivacyTradeoffPoint;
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
import cn.crowdos.server.model.UpdateParticipantRequest;
import cn.crowdos.server.model.UpdateTaskRequest;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.model.WorkerAssignmentsResponse;
import cn.crowdos.server.model.WorkerClaimRequest;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.server.model.WorkerRespondRequest;
import cn.crowdos.server.service.AgentChatService;
import cn.crowdos.server.service.HybridCrowdService;
import cn.crowdos.server.service.LiveCrowdService;
import cn.crowdos.server.service.SseEventHub;
import cn.crowdos.simsys.dataset.DatasetFormat;
import cn.crowdos.simsys.dataset.DatasetSummary;
import cn.crowdos.simsys.engine.SimulationResult;
import cn.crowdos.simsys.experiment.AggregatedAlgorithmMetrics;
import cn.crowdos.simsys.experiment.MetricKey;
import cn.crowdos.simsys.experiment.ParameterSweepReport;
import cn.crowdos.simsys.experiment.SweepParameter;
import cn.crowdos.simsys.experiment.SweepPointResult;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SimulatedParticipantSpec;
import cn.crowdos.simsys.scenario.SimulatedTaskSpec;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * In-test stub implementations of the four frozen {@code crowdos-server} service contracts,
 * keeping controller tests completely standalone from {@code server-core}.
 */
final class StubServerServices {

    private StubServerServices() {
    }

    static LiveTaskView sampleTask(String taskId) {
        LiveTaskView task = new LiveTaskView();
        task.setId(taskId);
        task.setTitle("Campus Air Quality");
        task.setDescription("Measure PM2.5 near library");
        task.setX(108.91);
        task.setY(34.24);
        task.setRadius(12.5);
        task.setTaskType("NUMERIC");
        task.setStatus("READY");
        task.setRequiredSkills(Arrays.asList("pm25", "gps"));
        task.setMinReliability(Double.valueOf(0.8));
        task.setMaxBudget(Double.valueOf(25.0));
        task.setRewardPool(100.0);
        task.setDependencyTaskIds(Collections.singletonList("task-0"));
        task.setMinSubmissions(3);
        task.setAssignedParticipantIds(Arrays.asList("w-1", "w-2"));
        task.setSubmissionCount(2);
        Map<String, Double> scores = new LinkedHashMap<>();
        scores.put("w-1", Double.valueOf(0.95));
        task.setQualityReport(new QualityReport(
                taskId,
                "truth-discovery",
                Double.valueOf(35.2),
                null,
                scores,
                new LinkedHashSet<>(Collections.singletonList("w-bad")),
                2,
                4
        ));
        Map<String, Double> rewards = new LinkedHashMap<>();
        rewards.put("w-1", Double.valueOf(60.0));
        task.setRewardAllocations(rewards);
        task.setTrueValue(Double.valueOf(35.0));
        task.setCreatedAt(1700000000000L);
        return task;
    }

    static LiveParticipantView sampleParticipant(String id) {
        LiveParticipantView participant = new LiveParticipantView();
        participant.setId(id);
        participant.setName("Worker " + id);
        participant.setX(108.92);
        participant.setY(34.25);
        participant.setStatus("AVAILABLE");
        participant.setKind("HUMAN");
        participant.setSkills(Arrays.asList("pm25", "gps", "camera"));
        participant.setReliability(0.92);
        participant.setBidCost(6.5);
        participant.setMalicious(false);
        participant.setCredibility(85);
        participant.setTrusted(true);
        participant.setTotalRewards(120.5);
        participant.setAssignedTaskIds(Collections.singletonList("task-1"));
        participant.setLastActiveAt(1700000001000L);
        return participant;
    }

    static SystemHealthResponse sampleHealth() {
        SystemHealthResponse health = new SystemHealthResponse();
        health.setStatus("UP");
        health.setVersion("1.8.2");
        health.setActiveAlgorithm("STCorrelatedMTA");
        health.setRegisteredAlgorithmCount(11);
        health.setTotalTasks(4);
        health.setActiveTasks(3);
        health.setCompletedTasks(1);
        health.setTotalParticipants(8);
        health.setOnlineParticipants(7);
        health.setHumanParticipants(3);
        health.setVirtualParticipants(5);
        health.setStorageType("JSON");
        health.setStorageDir("./crowdos-runtime-data");
        health.setSseSubscribers(2);
        health.setUptimeMillis(12345L);
        Map<String, Integer> nodeTypes = new LinkedHashMap<>();
        nodeTypes.put("HUMAN", Integer.valueOf(8));
        nodeTypes.put("UAV", Integer.valueOf(0));
        nodeTypes.put("VEHICLE", Integer.valueOf(0));
        health.setNodeTypeCounts(nodeTypes);
        return health;
    }

    static SystemSnapshotResponse sampleSnapshot() {
        SystemSnapshotResponse snapshot = new SystemSnapshotResponse();
        snapshot.setHealth(sampleHealth());
        snapshot.setTasks(Collections.singletonList(sampleTask("task-1")));
        snapshot.setParticipants(Collections.singletonList(sampleParticipant("w-1")));
        snapshot.setAssignments(Collections.singletonList(
                new AssignmentEdge("task-1", "w-1", 1.42, Double.valueOf(7.5))
        ));
        snapshot.setLeaderboard(Collections.singletonList(
                new LeaderboardEntry("w-1", "Worker w-1", "HUMAN", 85, true, 120.5, 4)
        ));
        Map<String, Object> eventData = new LinkedHashMap<>();
        eventData.put("taskId", "task-1");
        snapshot.setRecentEvents(Collections.singletonList(
                new ServerEventPayload("evt-1", "TASK_DISPATCHED", 1700000002000L, "Dispatched task-1", eventData)
        ));
        return snapshot;
    }

    static final class StubLiveCrowdService implements LiveCrowdService {

        RuntimeException nextException;
        boolean deleteResult = true;
        String activeAlgorithm = "DefaultAlgo";

        CreateTaskRequest lastCreateTaskRequest;
        String lastUpdatedTaskId;
        UpdateTaskRequest lastUpdateTaskRequest;
        BatchTaskActionRequest lastBatchTaskActionRequest;
        DispatchRequest lastDispatchRequest;
        String lastEvaluatedTaskId;
        EvaluateTaskRequest lastEvaluateTaskRequest;
        String lastSubmissionTaskId;
        SubmitDataRequest lastSubmitDataRequest;
        RegisterParticipantRequest lastRegisterParticipantRequest;
        String lastUpdatedParticipantId;
        UpdateParticipantRequest lastUpdateParticipantRequest;
        String lastDeletedParticipantId;
        boolean lastDeletePurgeProfile;
        SensorIngestRequest lastSensorIngestRequest;
        String lastSensorDeviceId;
        String lastSensorType;
        Long lastSensorFrom;
        Long lastSensorTo;
        BenchmarkRunRequest lastBenchmarkRunRequest;
        DatasetImportRequest lastDatasetImportRequest;
        ParameterSweepRequest lastParameterSweepRequest;
        String lastRechargedParticipantId;
        RechargeParticipantRequest lastRechargeRequest;
        PrivacyConfigRequest lastPrivacyConfigRequest;
        PrivacyTradeoffRequest lastPrivacyTradeoffRequest;
        IncentiveEvaluateRequest lastIncentiveEvaluateRequest;
        boolean privacyEnabled;
        double privacyEpsilon = 0.5;
        long privacySeed = 42L;

        void reset() {
            nextException = null;
            deleteResult = true;
            activeAlgorithm = "DefaultAlgo";
            lastCreateTaskRequest = null;
            lastUpdatedTaskId = null;
            lastUpdateTaskRequest = null;
            lastBatchTaskActionRequest = null;
            lastDispatchRequest = null;
            lastEvaluatedTaskId = null;
            lastEvaluateTaskRequest = null;
            lastSubmissionTaskId = null;
            lastSubmitDataRequest = null;
            lastRegisterParticipantRequest = null;
            lastUpdatedParticipantId = null;
            lastUpdateParticipantRequest = null;
            lastDeletedParticipantId = null;
            lastDeletePurgeProfile = false;
            lastSensorIngestRequest = null;
            lastSensorDeviceId = null;
            lastSensorType = null;
            lastSensorFrom = null;
            lastSensorTo = null;
            lastBenchmarkRunRequest = null;
            lastDatasetImportRequest = null;
            lastParameterSweepRequest = null;
            lastRechargedParticipantId = null;
            lastRechargeRequest = null;
            lastPrivacyConfigRequest = null;
            lastPrivacyTradeoffRequest = null;
            lastIncentiveEvaluateRequest = null;
            privacyEnabled = false;
            privacyEpsilon = 0.5;
            privacySeed = 42L;
        }

        private void maybeThrow() {
            if (nextException != null) {
                RuntimeException toThrow = nextException;
                nextException = null;
                throw toThrow;
            }
        }

        @Override
        public SystemHealthResponse getHealth() {
            maybeThrow();
            SystemHealthResponse health = sampleHealth();
            health.setActiveAlgorithm(activeAlgorithm);
            return health;
        }

        @Override
        public SystemSnapshotResponse getSnapshot() {
            maybeThrow();
            return sampleSnapshot();
        }

        @Override
        public List<LiveTaskView> listTasks() {
            maybeThrow();
            return Arrays.asList(sampleTask("task-1"), sampleTask("task-2"));
        }

        @Override
        public LiveTaskView getTask(String taskId) {
            maybeThrow();
            if ("missing".equals(taskId)) {
                throw new NoSuchElementException("Task not found: " + taskId);
            }
            return sampleTask(taskId);
        }

        @Override
        public LiveTaskView createTask(CreateTaskRequest request) {
            maybeThrow();
            this.lastCreateTaskRequest = request;
            LiveTaskView created = sampleTask("task-created-1");
            if (request.getTitle() != null) {
                created.setTitle(request.getTitle());
            }
            if (request.getDescription() != null) {
                created.setDescription(request.getDescription());
            }
            if (request.getX() != null) {
                created.setX(request.getX().doubleValue());
            }
            if (request.getY() != null) {
                created.setY(request.getY().doubleValue());
            }
            if (request.getRadius() != null) {
                created.setRadius(request.getRadius().doubleValue());
            }
            if (request.getTaskType() != null) {
                created.setTaskType(request.getTaskType());
            }
            if (request.getRequiredSkills() != null) {
                created.setRequiredSkills(request.getRequiredSkills());
            }
            created.setMinReliability(request.getMinReliability());
            created.setMaxBudget(request.getMaxBudget());
            if (request.getRewardPool() != null) {
                created.setRewardPool(request.getRewardPool().doubleValue());
            }
            if (request.getDependencyTaskIds() != null) {
                created.setDependencyTaskIds(request.getDependencyTaskIds());
            }
            if (request.getMinSubmissions() != null) {
                created.setMinSubmissions(request.getMinSubmissions().intValue());
            }
            created.setTrueValue(request.getTrueValue());
            return created;
        }

        @Override
        public boolean deleteTask(String taskId) {
            maybeThrow();
            return deleteResult && !"missing".equals(taskId);
        }

        @Override
        public LiveTaskView updateTask(String taskId, UpdateTaskRequest request) {
            maybeThrow();
            if ("missing".equals(taskId)) {
                throw new NoSuchElementException("Task not found: " + taskId);
            }
            if ("settled".equals(taskId)) {
                throw new IllegalStateException("Cannot edit already settled or completed task: " + taskId);
            }
            this.lastUpdatedTaskId = taskId;
            this.lastUpdateTaskRequest = request;
            LiveTaskView updated = sampleTask(taskId);
            if (request.getTitle() != null) {
                updated.setTitle(request.getTitle());
            }
            if (request.getDescription() != null) {
                updated.setDescription(request.getDescription());
            }
            if (request.getRewardPool() != null) {
                updated.setRewardPool(request.getRewardPool().doubleValue());
            }
            if (request.getMinSubmissions() != null) {
                updated.setMinSubmissions(request.getMinSubmissions().intValue());
            }
            if (request.getOpenForClaim() != null) {
                updated.setOpenForClaim(request.getOpenForClaim().booleanValue());
            }
            if (request.getRequireWatermark() != null) {
                updated.setRequireWatermark(request.getRequireWatermark().booleanValue());
            }
            if (request.getRequireSecondReview() != null) {
                updated.setRequireSecondReview(request.getRequireSecondReview().booleanValue());
            }
            if (request.getVerificationMode() != null) {
                updated.setVerificationMode(request.getVerificationMode());
            }
            if (request.getMinWorkerTier() != null) {
                updated.setMinWorkerTier(request.getMinWorkerTier());
            }
            if (request.getRequiredSkills() != null) {
                updated.setRequiredSkills(request.getRequiredSkills());
            }
            if (request.getAnnotationLabels() != null) {
                updated.setAnnotationLabels(request.getAnnotationLabels());
            }
            if (request.getGeofenceMeters() != null) {
                updated.setGeofenceMeters(request.getGeofenceMeters());
            }
            if (request.getLatitude() != null && request.getLongitude() != null) {
                updated.setLatitude(request.getLatitude());
                updated.setLongitude(request.getLongitude());
                updated.setCoordinateMode("GEO");
            }
            if (request.getSlaMinutes() != null) {
                updated.setSlaMinutes(request.getSlaMinutes());
                updated.setExpiresAt(Long.valueOf(System.currentTimeMillis() + request.getSlaMinutes().longValue() * 60_000L));
            }
            return updated;
        }

        @Override
        public BatchTaskActionResponse batchTaskAction(BatchTaskActionRequest request) {
            maybeThrow();
            this.lastBatchTaskActionRequest = request;
            String action = request.getAction() == null ? "" : request.getAction().trim().toUpperCase();
            if (!"DELETE".equals(action) && !"CLOSE".equals(action) && !"DISPATCH".equals(action)) {
                throw new IllegalArgumentException("Unsupported batch task action: " + request.getAction());
            }
            List<String> ids = request.getTaskIds() == null ? Collections.<String>emptyList() : request.getTaskIds();
            if (ids.isEmpty()) {
                throw new IllegalArgumentException("taskIds must not be empty");
            }
            List<String> failed = new ArrayList<>();
            int ok = 0;
            for (String tid : ids) {
                if ("missing".equals(tid)) {
                    failed.add(tid);
                } else {
                    ok++;
                }
            }
            return new BatchTaskActionResponse(
                    action,
                    ids.size(),
                    ok,
                    failed,
                    "Batch " + action + ": " + ok + "/" + ids.size() + " succeeded"
            );
        }

        @Override
        public ActiveAlgorithmResponse getActiveAlgorithm() {
            maybeThrow();
            AlgorithmMetadata metadata = new AlgorithmMetadata(
                    activeAlgorithm,
                    "Spatio-Temporal Correlated Multi-Task Allocation",
                    "CrowdOS Authors",
                    "IEEE TMC",
                    2024,
                    "Multi-Task Allocation",
                    "Correlated task allocation",
                    true
            );
            return new ActiveAlgorithmResponse(activeAlgorithm, metadata);
        }

        @Override
        public ActiveAlgorithmResponse setActiveAlgorithm(String name) {
            maybeThrow();
            if ("UnknownAlgo".equals(name)) {
                throw new IllegalArgumentException("Unknown algorithm: " + name);
            }
            this.activeAlgorithm = name;
            return getActiveAlgorithm();
        }

        @Override
        public DispatchResponse dispatch(DispatchRequest request) {
            maybeThrow();
            this.lastDispatchRequest = request;
            DispatchResponse response = new DispatchResponse();
            response.setAlgorithm(
                    request != null && request.getAlgorithm() != null ? request.getAlgorithm() : activeAlgorithm
            );
            response.setDispatchedTaskCount(2);
            response.setTotalAssignedWorkers(3);
            response.setTotalTravelDistance(14.75);
            response.setTotalEstimatedCost(22.5);
            response.setEdges(Arrays.asList(
                    new AssignmentEdge("task-1", "w-1", 5.25, Double.valueOf(10.0)),
                    new AssignmentEdge("task-2", "w-2", 9.5, Double.valueOf(12.5))
            ));
            Map<String, Double> payments = new LinkedHashMap<>();
            payments.put("w-1", Double.valueOf(10.0));
            payments.put("w-2", Double.valueOf(12.5));
            response.setAuctionPayments(payments);
            return response;
        }

        @Override
        public EvaluateTaskResponse evaluateTask(String taskId, EvaluateTaskRequest request) {
            maybeThrow();
            if ("missing".equals(taskId)) {
                throw new NoSuchElementException("Task not found: " + taskId);
            }
            this.lastEvaluatedTaskId = taskId;
            this.lastEvaluateTaskRequest = request;
            String method = (request != null && request.getMethod() != null) ? request.getMethod() : "truth-discovery";
            EvaluateTaskResponse response = new EvaluateTaskResponse();
            response.setTaskId(taskId);
            response.setMethod(method);
            Map<String, Double> scores = new LinkedHashMap<>();
            scores.put("w-1", Double.valueOf(0.96));
            response.setQualityReport(new QualityReport(
                    taskId, method, Double.valueOf(24.8), null, scores,
                    Collections.<String>emptySet(), 3, 5
            ));
            Map<String, Double> rewards = new LinkedHashMap<>();
            rewards.put("w-1", Double.valueOf(45.0));
            response.setRewardAllocations(rewards);
            response.setLeaderboardUpdated(true);
            return response;
        }

        @Override
        public List<LiveParticipantView> listParticipants() {
            maybeThrow();
            return Arrays.asList(sampleParticipant("w-1"), sampleParticipant("w-2"));
        }

        @Override
        public LiveParticipantView getParticipant(String id) {
            maybeThrow();
            if ("missing".equals(id)) {
                throw new NoSuchElementException("Participant not found: " + id);
            }
            return sampleParticipant(id);
        }

        @Override
        public LiveParticipantView registerParticipant(RegisterParticipantRequest request) {
            maybeThrow();
            this.lastRegisterParticipantRequest = request;
            String id = (request.getId() != null && !request.getId().trim().isEmpty())
                    ? request.getId().trim()
                    : "w-new";
            LiveParticipantView view = sampleParticipant(id);
            if (request.getName() != null) {
                view.setName(request.getName());
            }
            if (request.getX() != null) {
                view.setX(request.getX().doubleValue());
            }
            if (request.getY() != null) {
                view.setY(request.getY().doubleValue());
            }
            if (request.getSkills() != null) {
                view.setSkills(request.getSkills());
            }
            if (request.getReliability() != null) {
                view.setReliability(request.getReliability().doubleValue());
            }
            if (request.getBidCost() != null) {
                view.setBidCost(request.getBidCost().doubleValue());
            }
            if (request.getKind() != null) {
                view.setKind(request.getKind());
            }
            if (request.getMalicious() != null) {
                view.setMalicious(request.getMalicious().booleanValue());
            }
            return view;
        }

        @Override
        public LiveParticipantView updateParticipant(String id, UpdateParticipantRequest request) {
            maybeThrow();
            if ("missing".equals(id)) {
                throw new NoSuchElementException("Participant not found: " + id);
            }
            this.lastUpdatedParticipantId = id;
            this.lastUpdateParticipantRequest = request;
            LiveParticipantView view = sampleParticipant(id);
            if (request.getName() != null) {
                view.setName(request.getName());
            }
            if (request.getX() != null) {
                view.setX(request.getX().doubleValue());
            }
            if (request.getY() != null) {
                view.setY(request.getY().doubleValue());
            }
            if (request.getStatus() != null) {
                view.setStatus(request.getStatus());
            }
            if (request.getSkills() != null) {
                view.setSkills(request.getSkills());
            }
            if (request.getReliability() != null) {
                view.setReliability(request.getReliability().doubleValue());
            }
            if (request.getBidCost() != null) {
                view.setBidCost(request.getBidCost().doubleValue());
            }
            return view;
        }

        @Override
        public DeleteParticipantResponse deleteParticipant(String id, boolean purgeProfile) {
            maybeThrow();
            if ("missing".equals(id)) {
                throw new NoSuchElementException("Participant not found: " + id);
            }
            this.lastDeletedParticipantId = id;
            this.lastDeletePurgeProfile = purgeProfile;
            return new DeleteParticipantResponse(
                    true,
                    id,
                    purgeProfile,
                    Collections.singletonList("task-1"),
                    1
            );
        }

        @Override
        public WorkerAssignmentsResponse getWorkerAssignments(String participantId) {
            maybeThrow();
            if ("missing".equals(participantId)) {
                throw new NoSuchElementException("Participant not found: " + participantId);
            }
            WorkerAssignmentsResponse response = new WorkerAssignmentsResponse();
            response.setParticipant(sampleParticipant(participantId));
            response.setAssignedTasks(Collections.singletonList(sampleTask("task-1")));
            response.setRecentSubmissions(Collections.singletonList(
                    TaskSubmission.numeric("task-1", participantId, 23.4, 1700000005000L)
            ));
            return response;
        }

        @Override
        public SubmissionAckResponse submitData(String taskId, SubmitDataRequest request) {
            maybeThrow();
            if ("missing".equals(taskId)) {
                throw new NoSuchElementException("Task not found: " + taskId);
            }
            this.lastSubmissionTaskId = taskId;
            this.lastSubmitDataRequest = request;
            SubmissionAckResponse ack = new SubmissionAckResponse();
            ack.setSubmission(new TaskSubmission(
                    taskId,
                    request.getParticipantId() != null ? request.getParticipantId() : "w-1",
                    request.getNumericValue(),
                    request.getCategoryValue(),
                    request.getPayload(),
                    1700000006000L
            ));
            ack.setTaskSubmissionCount(3);
            boolean autoEval = request.getAutoEvaluate() == null || request.getAutoEvaluate().booleanValue();
            ack.setAutoEvaluated(autoEval);
            if (autoEval) {
                ack.setEvaluation(evaluateTask(taskId, new EvaluateTaskRequest(request.getEvaluationMethod())));
            }
            return ack;
        }

        @Override
        public SensorIngestResult ingestSensor(SensorIngestRequest request) {
            maybeThrow();
            this.lastSensorIngestRequest = request;
            float val = request.getValue() != null ? request.getValue().floatValue() : 0.0f;
            long ts = request.getTimestamp() != null ? request.getTimestamp().longValue() : 1700000007000L;
            SensorData data = new SensorData(request.getDeviceId(), request.getSensorType(), val, ts);
            return SensorIngestResult.accepted(data);
        }

        @Override
        public SensorSummary getSensorSummary(String deviceId, String sensorType, Long from, Long to) {
            maybeThrow();
            this.lastSensorDeviceId = deviceId;
            this.lastSensorType = sensorType;
            this.lastSensorFrom = from;
            this.lastSensorTo = to;
            long start = from != null ? from.longValue() : 0L;
            long end = to != null ? to.longValue() : 1700000010000L;
            return new SensorSummary(
                    deviceId, sensorType, start, end, 3,
                    Double.valueOf(21.0), Double.valueOf(25.0), Double.valueOf(23.0),
                    Double.valueOf(24.5), Long.valueOf(1700000009000L)
            );
        }

        @Override
        public SystemSnapshotResponse resetAll() {
            maybeThrow();
            return sampleSnapshot();
        }

        @Override
        public BenchmarkRunResponse runBenchmark(BenchmarkRunRequest request) {
            maybeThrow();
            this.lastBenchmarkRunRequest = request;
            BenchmarkRunResponse response = new BenchmarkRunResponse();
            String scenarioName;
            if (request != null && Boolean.TRUE.equals(request.getUseCurrentCanvas())) {
                scenarioName = "CURRENT_CANVAS";
            } else if (request != null && request.getDataset() != null && !request.getDataset().trim().isEmpty()) {
                scenarioName = request.getDataset().trim();
            } else if (request != null && request.getPreset() != null) {
                scenarioName = request.getPreset();
            } else {
                scenarioName = "CAMPUS_MCS";
            }
            long baseSeed = request != null && request.getSeed() != null ? request.getSeed().longValue() : 42L;
            int seedCount = request != null && request.getSeedCount() != null
                    ? Math.max(1, Math.min(10, request.getSeedCount().intValue()))
                    : 1;
            List<Long> seeds = new ArrayList<>();
            for (int i = 0; i < seedCount; i++) {
                seeds.add(Long.valueOf(baseSeed + i));
            }
            SimulationResult simRes = new SimulationResult(
                    "STCorrelatedMTA", "IEEE TMC 2024", 10, 9, 8,
                    0.9, 0.8, 42.5, 4.72, 80.0, 12.3, 0.45, 0.12, Double.valueOf(0.35)
            );
            response.setScenarioName(scenarioName);
            response.setSeed(baseSeed);
            response.setSeeds(seeds);
            response.setResults(Collections.singletonList(simRes));
            response.setAggregatedResults(Collections.singletonList(
                    AggregatedAlgorithmMetrics.fromRuns(
                            "STCorrelatedMTA", "IEEE TMC 2024", Collections.singletonList(simRes)
                    )
            ));
            response.setMarkdown("| Algorithm | Rate |\n|---|---|\n| STCorrelatedMTA | 0.90 |");
            response.setCsv("algorithm,assignmentRate\nSTCorrelatedMTA,0.90\n");
            response.setLatex("\\begin{table*}[t]\n\\toprule\nSTCorrelatedMTA \\\\\n\\bottomrule\n\\end{table*}\n");
            response.setBibtex("@misc{crowdos_nwpu,\n  title = {{CrowdOS}}\n}\n");
            response.setSvg("<svg xmlns=\"http://www.w3.org/2000/svg\"><rect width=\"10\" height=\"10\"/></svg>");
            return response;
        }

        @Override
        public List<DatasetSummary> listDatasets() {
            maybeThrow();
            return Arrays.asList(
                    new DatasetSummary(
                            "geolife_sample",
                            "GeoLife Beijing Haidian Sample",
                            DatasetFormat.GEOLIFE,
                            "Anonymized GeoLife GPS trajectory sample",
                            "/datasets/geolife_sample.plt",
                            16, 12, 3, 128
                    ),
                    new DatasetSummary(
                            "foursquare_sample",
                            "Foursquare Urban POI Check-in Sample",
                            DatasetFormat.FOURSQUARE,
                            "Anonymized Foursquare check-in sample",
                            "/datasets/foursquare_sample.tsv",
                            20, 14, 3, 150
                    )
            );
        }

        @Override
        public DatasetImportResponse importDataset(DatasetImportRequest request) {
            maybeThrow();
            this.lastDatasetImportRequest = request;
            if (request == null) {
                throw new IllegalArgumentException("DatasetImportRequest must not be null");
            }
            boolean hasSample = request.getSampleId() != null && !request.getSampleId().trim().isEmpty();
            boolean hasRaw = request.getFormat() != null && !request.getFormat().trim().isEmpty()
                    && request.getRawContent() != null && !request.getRawContent().trim().isEmpty();
            if (!hasSample && !hasRaw) {
                throw new IllegalArgumentException(
                        "Either sampleId or both format and rawContent must be provided"
                );
            }
            String datasetId = hasSample
                    ? request.getSampleId().trim()
                    : (request.getScenarioName() != null && !request.getScenarioName().trim().isEmpty()
                    ? request.getScenarioName().trim()
                    : "imported-dataset");
            String format = hasSample
                    ? ("foursquare_sample".equalsIgnoreCase(datasetId) ? "FOURSQUARE" : "GEOLIFE")
                    : DatasetFormat.fromString(request.getFormat()).name();

            ScenarioSpec spec = new ScenarioSpec(
                    datasetId,
                    "Stub imported dataset",
                    request.getSeed() != null ? request.getSeed().longValue() : 42L,
                    request.getTimeSlots() != null ? request.getTimeSlots().intValue() : 3,
                    100.0,
                    100.0,
                    Collections.singletonList(new SimulatedParticipantSpec(
                            "P1", 10.0, 20.0, Arrays.asList("gps", "camera"), 0.9, 10.0, 0, true
                    )),
                    Collections.singletonList(new SimulatedTaskSpec(
                            "T1", 15.0, 25.0, 22.0, Collections.singletonList("gps"),
                            null, Double.valueOf(25.0), Collections.<String>emptyList(), 0, 2, Double.valueOf(50.0)
                    )),
                    Collections.<String, Object>singletonMap("datasetFormat", format)
            );

            boolean loadToCanvas = Boolean.TRUE.equals(request.getLoadToCanvas());
            DatasetImportResponse response = new DatasetImportResponse();
            response.setDatasetId(datasetId);
            response.setFormat(format);
            response.setScenario(spec);
            response.setLoadedToCanvas(loadToCanvas);
            response.setSnapshot(loadToCanvas ? sampleSnapshot() : null);
            return response;
        }

        @Override
        public ParameterSweepResponse runParameterSweep(ParameterSweepRequest request) {
            maybeThrow();
            this.lastParameterSweepRequest = request;
            if (request == null || request.getParameter() == null || request.getParameter().trim().isEmpty()) {
                throw new IllegalArgumentException("Sweep parameter must not be null or blank");
            }
            SweepParameter param = SweepParameter.fromString(request.getParameter());
            MetricKey metric = (request.getMetric() == null || request.getMetric().trim().isEmpty())
                    ? MetricKey.COMPLETION_RATE
                    : MetricKey.fromString(request.getMetric());
            SimulationResult simRes = new SimulationResult(
                    "RobustTA", "IEEE TMC 2023", 10, 10, 9,
                    1.0, 0.9, 30.0, 3.0, 50.0, 4.5, 0.3, 0.1, Double.valueOf(0.4)
            );
            AggregatedAlgorithmMetrics agg = AggregatedAlgorithmMetrics.fromRuns(
                    "RobustTA", "IEEE TMC 2023", Collections.singletonList(simRes)
            );
            SweepPointResult pt = new SweepPointResult(
                    10.0, param.formatValue(10.0), 10, 10, 1, Collections.singletonList(agg)
            );
            ParameterSweepReport report = new ParameterSweepReport(
                    param,
                    param.getLabel(),
                    param.getUnit(),
                    "preset:CAMPUS_MCS",
                    Arrays.asList(Long.valueOf(42L), Long.valueOf(43L)),
                    Collections.singletonList("RobustTA"),
                    Collections.singletonList(pt),
                    "2026-01-01T00:00:00Z"
            );

            Map<String, String> svgByMetric = new LinkedHashMap<>();
            Map<String, String> latexByMetric = new LinkedHashMap<>();
            for (String key : Arrays.asList(
                    "completionRate", "totalTravelDistance", "totalCost",
                    "workloadGini", "truthMae", "runtimeMillis")) {
                svgByMetric.put(key, "<svg xmlns=\"http://www.w3.org/2000/svg\" data-metric=\"" + key + "\"/>");
                latexByMetric.put(key, "\\begin{table*}[t]\n% " + key + "\n\\end{table*}\n");
            }
            if (!svgByMetric.containsKey(metric.getKey())) {
                svgByMetric.put(metric.getKey(),
                        "<svg xmlns=\"http://www.w3.org/2000/svg\" data-metric=\"" + metric.getKey() + "\"/>");
                latexByMetric.put(metric.getKey(), "\\begin{table*}[t]\n% " + metric.getKey() + "\n\\end{table*}\n");
            }

            ParameterSweepResponse response = new ParameterSweepResponse();
            response.setReport(report);
            response.setMetric(metric.getKey());
            response.setMarkdown("# Sweep Report\n| Algorithm | 10 |\n| --- | ---: |\n| RobustTA | 90.00 ± 0.00 |\n");
            response.setCsv("parameter,parameter_value,algorithm_name\nPARTICIPANT_COUNT,10.0,RobustTA\n");
            response.setLatex(latexByMetric.get(metric.getKey()));
            response.setBibtex("@misc{crowdos_nwpu,\n  title = {{CrowdOS}}\n}\n");
            response.setSvg(svgByMetric.get(metric.getKey()));
            response.setSvgByMetric(svgByMetric);
            response.setLatexByMetric(latexByMetric);
            return response;
        }

        @Override
        public LiveParticipantView rechargeParticipant(String participantId, RechargeParticipantRequest request) {
            maybeThrow();
            if ("missing".equals(participantId)) {
                throw new NoSuchElementException("Participant not found: " + participantId);
            }
            this.lastRechargedParticipantId = participantId;
            this.lastRechargeRequest = request;
            LiveParticipantView view = sampleParticipant(participantId);
            double target = (request != null && request.getTargetBattery() != null)
                    ? request.getTargetBattery().doubleValue()
                    : 100.0;
            view.setBatteryLevel(Math.max(0.0, Math.min(100.0, target)));
            return view;
        }

        @Override
        public PrivacyConfigResponse getPrivacyConfig() {
            maybeThrow();
            PrivacyConfigResponse resp = new PrivacyConfigResponse();
            resp.setEnabled(privacyEnabled);
            resp.setEpsilon(privacyEpsilon);
            resp.setSeed(privacySeed);
            resp.setExpectedPerturbationDistance(2.0 / privacyEpsilon);
            if (privacyEnabled) {
                resp.setMeanPerturbationDistance(2.5);
                resp.setMaxPerturbationDistance(3.1);
                resp.setOverlays(Collections.singletonList(
                        new ParticipantPrivacyOverlay("w-1", "Worker w-1", "HUMAN", 10.0, 20.0, 12.0, 21.5, 2.5)
                ));
            }
            return resp;
        }

        @Override
        public PrivacyConfigResponse updatePrivacyConfig(PrivacyConfigRequest request) {
            maybeThrow();
            this.lastPrivacyConfigRequest = request;
            if (request != null) {
                if (request.getEpsilon() != null) {
                    if (request.getEpsilon().doubleValue() <= 0.0) {
                        throw new IllegalArgumentException("epsilon must be > 0");
                    }
                    privacyEpsilon = request.getEpsilon().doubleValue();
                }
                if (request.getEnabled() != null) {
                    privacyEnabled = request.getEnabled().booleanValue();
                }
                if (request.getSeed() != null) {
                    privacySeed = request.getSeed().longValue();
                }
            }
            return getPrivacyConfig();
        }

        @Override
        public PrivacyTradeoffResponse evaluatePrivacyTradeoff(PrivacyTradeoffRequest request) {
            maybeThrow();
            this.lastPrivacyTradeoffRequest = request;
            PrivacyTradeoffResponse resp = new PrivacyTradeoffResponse();
            resp.setAlgorithm(request != null && request.getAlgorithm() != null ? request.getAlgorithm() : "HeteroCollab");
            resp.setPreset(request != null && request.getPreset() != null ? request.getPreset() : "HETERO_COLLAB");
            resp.setSeed(request != null && request.getSeed() != null ? request.getSeed().longValue() : 42L);
            resp.setSeedsPerPoint(request != null && request.getSeedsPerPoint() != null ? request.getSeedsPerPoint().intValue() : 2);
            resp.setPoints(Arrays.asList(
                    new PrivacyTradeoffPoint(0.2, 10.0, 9.8, 0.85, 210.0, 0.12),
                    new PrivacyTradeoffPoint(2.0, 1.0, 1.05, 0.92, 190.0, 0.01)
            ));
            resp.setSvg("<svg xmlns=\"http://www.w3.org/2000/svg\"><rect width=\"10\" height=\"10\"/></svg>");
            return resp;
        }

        @Override
        public IncentiveEvaluateResponse evaluateIncentives(IncentiveEvaluateRequest request) {
            maybeThrow();
            this.lastIncentiveEvaluateRequest = request;
            double budget = (request != null && request.getBudgetLimit() != null)
                    ? request.getBudgetLimit().doubleValue()
                    : 60.0;
            if (budget <= 0.0) {
                throw new IllegalArgumentException("budgetLimit must be > 0");
            }
            IncentiveMechanismSummary s1 = new IncentiveMechanismSummary();
            s1.setMechanismName("StackelbergIncentive");
            s1.setWinnerCount(4);
            s1.setTotalPayment(48.0);
            s1.setTotalValue(4.2);
            s1.setBudgetUtilization(0.8);
            s1.setBudgetFeasible(true);
            s1.setPlatformUtility(36.0);
            s1.setTotalWorkerUtility(14.0);
            s1.setAvgWorkerUtility(3.5);
            s1.setIrSatisfactionRate(1.0);
            s1.setMaxTruthfulnessRegret(0.0);
            s1.setAvgTruthfulnessRegret(0.0);
            s1.setTruthfulnessPassRate(1.0);
            s1.setIncentiveCompatible(true);

            IncentiveEvaluateResponse resp = new IncentiveEvaluateResponse();
            resp.setBudgetLimit(budget);
            resp.setBidderCount(12);
            resp.setSource("SYNTHETIC_POOL");
            resp.setMechanisms(Collections.singletonList(s1));
            resp.setSvg("<svg xmlns=\"http://www.w3.org/2000/svg\"><rect width=\"10\" height=\"10\"/></svg>");
            return resp;
        }

        @Override
        public ScenarioSpec buildCurrentCanvasScenario(String name) {
            return null;
        }

        @Override
        public LiveTaskView manualAssign(String taskId, ManualAssignRequest request) {
            maybeThrow();
            LiveTaskView task = sampleTask(taskId);
            if (request != null && request.getParticipantIds() != null) {
                task.setAssignedParticipantIds(request.getParticipantIds());
            }
            return task;
        }

        @Override
        public List<LiveTaskView> listOpenTasks(String participantId) {
            maybeThrow();
            return Collections.singletonList(sampleTask("task-1"));
        }

        @Override
        public LiveTaskView claimTask(String taskId, WorkerClaimRequest request) {
            maybeThrow();
            return sampleTask(taskId);
        }

        @Override
        public LiveTaskView respondToAssignment(String taskId, WorkerRespondRequest request) {
            maybeThrow();
            return sampleTask(taskId);
        }

        @Override
        public SubmissionReviewRecord reviewSubmission(
                String taskId, String submissionId, SubmissionReviewRequest request) {
            maybeThrow();
            SubmissionReviewRecord rec = new SubmissionReviewRecord();
            rec.setReviewId("REV-1");
            rec.setTaskId(taskId);
            rec.setSubmissionId(submissionId);
            rec.setParticipantId("w-1");
            rec.setDecision(request != null && request.getDecision() != null ? request.getDecision() : "APPROVE");
            rec.setReason(request != null ? request.getReason() : null);
            rec.setReviewedAt(1700000010000L);
            return rec;
        }

        @Override
        public LiveTaskView settleTask(String taskId, SettleTaskRequest request) {
            maybeThrow();
            LiveTaskView task = sampleTask(taskId);
            task.setStatus("COMPLETED");
            task.setSettled(true);
            task.setSettledAt(Long.valueOf(1700000010000L));
            return task;
        }

        @Override
        public LiveTaskView closeTask(String taskId, CloseTaskRequest request) {
            maybeThrow();
            LiveTaskView task = sampleTask(taskId);
            task.setStatus("CLOSED");
            return task;
        }

        @Override
        public List<CampaignSummary> listCampaigns() {
            maybeThrow();
            CampaignSummary s = new CampaignSummary();
            s.setCampaignId("CMP-1");
            s.setName("Default Campaign");
            s.setStatus("ACTIVE");
            s.setCreatedAt(1700000000000L);
            return Collections.singletonList(s);
        }

        @Override
        public CampaignDetail getCampaign(String campaignId) {
            maybeThrow();
            if ("missing".equals(campaignId)) {
                throw new NoSuchElementException("Campaign not found: " + campaignId);
            }
            CampaignDetail d = new CampaignDetail();
            d.setCampaignId(campaignId);
            d.setName("Campaign " + campaignId);
            d.setStatus("ARCHIVED");
            d.setSnapshot(sampleSnapshot());
            return d;
        }

        @Override
        public ArchiveCampaignResponse archiveAndStartNewCampaign(ArchiveCampaignRequest request) {
            maybeThrow();
            CampaignSummary archived = new CampaignSummary();
            archived.setCampaignId("CMP-OLD");
            archived.setName(request != null && request.getName() != null ? request.getName() : "Archived Campaign");
            archived.setStatus("ARCHIVED");
            CampaignSummary next = new CampaignSummary();
            next.setCampaignId("CMP-NEW");
            next.setName("New Campaign");
            next.setStatus("ACTIVE");
            return new ArchiveCampaignResponse(archived, next, sampleSnapshot());
        }

        @Override
        public List<WorkerProfileResponse> listWorkerProfiles() {
            maybeThrow();
            WorkerProfileResponse p = new WorkerProfileResponse();
            p.setParticipantId("w-1");
            p.setDisplayName("Worker w-1");
            p.setCumulativeCredibility(85.0);
            p.setCumulativeReliability(0.92);
            p.setCumulativeReward(120.5);
            return Collections.singletonList(p);
        }

        @Override
        public List<ExperimentRunRecord> listExperimentRuns() {
            maybeThrow();
            ExperimentRunRecord r = new ExperimentRunRecord();
            r.setRunId("EXP-1");
            r.setKind("BENCHMARK");
            r.setTitle("Stub Benchmark");
            r.setCreatedAt(1700000005000L);
            return Collections.singletonList(r);
        }

        @Override
        public ExperimentRunRecord recordExperimentRun(String kind, String title, Object summary) {
            maybeThrow();
            ExperimentRunRecord r = new ExperimentRunRecord();
            r.setRunId("EXP-NEW");
            r.setKind(kind);
            r.setTitle(title);
            r.setCreatedAt(1700000006000L);
            return r;
        }

        @Override
        public TaskSubmission saveSubmissionAnnotations(
                String taskId, String submissionId, V18Models.SaveAnnotationsRequest request) {
            maybeThrow();
            TaskSubmission sub = TaskSubmission.categorical(taskId, "w-1", "annotated", 1700000006000L);
            sub.setSubmissionId(submissionId);
            List<Map<String, Object>> maps = new ArrayList<>();
            if (request != null && request.getAnnotations() != null) {
                for (V18Models.AnnotationBox box : request.getAnnotations()) {
                    if (box != null) {
                        maps.add(box.toMap());
                    }
                }
            }
            sub.setAnnotations(maps);
            return sub;
        }

        @Override
        public TaskSubmission submitAppeal(
                String taskId, String submissionId, V18Models.SubmitAppealRequest request) {
            maybeThrow();
            String pid = (request != null && request.getParticipantId() != null) ? request.getParticipantId() : "w-1";
            TaskSubmission sub = TaskSubmission.categorical(taskId, pid, "appealed", 1700000006000L);
            sub.setSubmissionId(submissionId);
            sub.setReviewStatus("REJECTED");
            sub.setAppealStatus(V18Models.APPEAL_PENDING);
            sub.setAppealReason(request != null ? request.getReason() : null);
            sub.setAppealedAt(Long.valueOf(1700000007000L));
            return sub;
        }

        @Override
        public TaskSubmission resolveAppeal(
                String taskId, String submissionId, V18Models.ResolveAppealRequest request) {
            maybeThrow();
            TaskSubmission sub = TaskSubmission.categorical(taskId, "w-1", "resolved", 1700000006000L);
            sub.setSubmissionId(submissionId);
            boolean uphold = request != null && "UPHOLD".equalsIgnoreCase(request.getDecision());
            sub.setAppealStatus(uphold ? V18Models.APPEAL_UPHELD : V18Models.APPEAL_DENIED);
            sub.setReviewStatus(uphold ? "APPROVED" : "REJECTED");
            sub.setAppealResolutionNote(request != null ? request.getNote() : null);
            sub.setAppealResolvedBy(request != null ? request.getReviewer() : "admin");
            sub.setAppealResolvedAt(Long.valueOf(1700000008000L));
            return sub;
        }

        @Override
        public V18Models.PayoutBatchRecord freezePayoutBatch(V18Models.CreatePayoutBatchRequest request) {
            maybeThrow();
            V18Models.PayoutBatchRecord rec = new V18Models.PayoutBatchRecord();
            rec.setBatchId("PAY-STUB-1");
            rec.setWorkspaceId(request != null && request.getWorkspaceId() != null ? request.getWorkspaceId() : "ws-default");
            rec.setTitle(request != null && request.getTitle() != null ? request.getTitle() : "Stub Batch");
            rec.setStatus(V18Models.PAYOUT_STATUS_LOCKED);
            rec.setCreatedAt(1700000009000L);
            return rec;
        }
    }

    static final class StubHybridCrowdService implements HybridCrowdService {

        RuntimeException nextException;
        HybridPresetRequest lastPresetRequest;
        HybridSpawnRequest lastSpawnRequest;
        HybridStepRequest lastStepRequest;
        int resetCallCount;

        void clearState() {
            nextException = null;
            lastPresetRequest = null;
            lastSpawnRequest = null;
            lastStepRequest = null;
            resetCallCount = 0;
        }

        private void maybeThrow() {
            if (nextException != null) {
                RuntimeException toThrow = nextException;
                nextException = null;
                throw toThrow;
            }
        }

        @Override
        public SystemSnapshotResponse loadPreset(HybridPresetRequest request) {
            maybeThrow();
            this.lastPresetRequest = request;
            return sampleSnapshot();
        }

        @Override
        public List<LiveParticipantView> spawnVirtualWorkers(HybridSpawnRequest request) {
            maybeThrow();
            this.lastSpawnRequest = request;
            LiveParticipantView virtualWorker = sampleParticipant("v-1");
            virtualWorker.setKind("VIRTUAL");
            return Collections.singletonList(virtualWorker);
        }

        @Override
        public HybridStepResponse step(HybridStepRequest request) {
            maybeThrow();
            this.lastStepRequest = request;
            HybridStepResponse response = new HybridStepResponse();
            response.setStepNumber(1);
            response.setMovedWorkers(5);
            response.setNewSubmissions(3);
            response.setDropouts(1);
            response.setEvaluatedTasks(2);
            response.setSnapshot(sampleSnapshot());
            return response;
        }

        @Override
        public SystemSnapshotResponse reset() {
            maybeThrow();
            this.resetCallCount++;
            return sampleSnapshot();
        }
    }

    static final class StubSseEventHub implements SseEventHub {

        int subscribeCalls;
        final List<ServerEventPayload> history = new ArrayList<>();

        void reset() {
            subscribeCalls = 0;
            history.clear();
        }

        @Override
        public SseEmitter subscribe() {
            subscribeCalls++;
            SseEmitter emitter = new SseEmitter(5000L);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("subscriberIndex", Integer.valueOf(subscribeCalls));
            ServerEventPayload welcome = new ServerEventPayload(
                    "evt-welcome-" + subscribeCalls,
                    "CONNECTED",
                    1700000011000L,
                    "Connected to CrowdOS SSE stream",
                    data
            );
            try {
                emitter.send(SseEmitter.event()
                        .id(welcome.getEventId())
                        .name(welcome.getType())
                        .data(welcome));
                emitter.complete();
            } catch (IOException ex) {
                emitter.completeWithError(ex);
            }
            return emitter;
        }

        @Override
        public void publish(ServerEventPayload event) {
            history.add(event);
        }

        @Override
        public List<ServerEventPayload> getRecentEvents(int limit) {
            return new ArrayList<>(history);
        }

        @Override
        public int getSubscriberCount() {
            return subscribeCalls;
        }

        @Override
        public void clearHistory() {
            history.clear();
        }
    }

    static final class StubAgentChatService implements AgentChatService {

        RuntimeException nextException;
        AgentChatRequest lastChatRequest;
        ExperimentAnalysisRequest lastAnalysisRequest;

        void reset() {
            nextException = null;
            lastChatRequest = null;
            lastAnalysisRequest = null;
        }

        @Override
        public AgentChatResponse chat(AgentChatRequest request) {
            if (nextException != null) {
                RuntimeException toThrow = nextException;
                nextException = null;
                throw toThrow;
            }
            this.lastChatRequest = request;
            AgentChatResponse response = new AgentChatResponse();
            response.setReply("Recommended STCorrelatedMTA for correlated campus sensing.");
            response.setRecommendedAlgorithm("STCorrelatedMTA");
            response.setMemoHit(true);
            response.setMemoHits(3);
            response.setToolUsed("recommend_algorithm");
            response.setMode("OFFLINE_SINGLE");
            response.setUsedLlm(false);
            response.setStateChanged(false);
            Map<String, Object> stepArgs = new LinkedHashMap<>();
            stepArgs.put("prompt", request != null ? request.getPrompt() : "");
            response.setToolSteps(Collections.singletonList(
                    new AgentToolStep(1, "recommend_algorithm", stepArgs, true, "Recommended STCorrelatedMTA", 2L)
            ));
            Map<String, Object> action = new LinkedHashMap<>();
            action.put("algorithm", "STCorrelatedMTA");
            response.setActionResult(action);
            return response;
        }

        @Override
        public ExperimentAnalysisResponse analyzeExperiment(ExperimentAnalysisRequest request) {
            if (nextException != null) {
                RuntimeException toThrow = nextException;
                nextException = null;
                throw toThrow;
            }
            this.lastAnalysisRequest = request;
            String sourceType = (request != null && request.getSourceType() != null && !request.getSourceType().trim().isEmpty())
                    ? request.getSourceType().trim().toUpperCase(java.util.Locale.ROOT)
                    : "LIVE_SNAPSHOT";
            String lang = (request != null && request.getLanguage() != null && request.getLanguage().trim().toLowerCase(java.util.Locale.ROOT).startsWith("en"))
                    ? "en"
                    : "zh";
            ExperimentAnalysisResponse resp = new ExperimentAnalysisResponse();
            resp.setSourceType(sourceType);
            resp.setLanguage(lang);
            resp.setTitle(request != null && request.getTitle() != null ? request.getTitle() : ("Stub Analysis: " + sourceType));
            resp.setExecutiveSummary("Stub grounded summary for " + sourceType);
            resp.setKeyFindings(Arrays.asList("Finding 1: STCorrelatedMTA leads.", "Finding 2: Zero fabricated citations."));
            resp.setLatexDiscussionSnippet("In our evaluation, STCorrelatedMTA~\\cite{wang2018_stcorrelatedmta} achieves 90.00\\% completion.");
            resp.setMarkdownReport("# Stub Analysis\n\n- Finding 1\n");
            resp.setCitedPapers(Collections.singletonList(new CitedPaperInfo(
                    "STCorrelatedMTA",
                    "wang2018_stcorrelatedmta",
                    "Task Allocation with Geographic Partition in Spatial Crowdsourcing",
                    "Jiangtao Wang, Yasha Wang, Daqing Zhang, Feng Wang, Yuanduo He, Leye Wang",
                    "IEEE TMC",
                    2018
            )));
            resp.setUsedLlm(false);
            Map<String, Object> metrics = new LinkedHashMap<>();
            metrics.put("topAlgorithm", "STCorrelatedMTA");
            resp.setGroundedMetrics(metrics);
            return resp;
        }

        @Override
        public AgentStatusResponse getStatus() {
            AgentStatusResponse status = new AgentStatusResponse();
            status.setServerLlmConfigured(false);
            status.setRagProxyConfigured(false);
            status.setDefaultMode("OFFLINE_WORKFLOW");
            status.setMemoEntryCount(1);
            status.setTotalTools(12);
            return status;
        }

        @Override
        public AgentStatusResponse resetSession(String sessionId) {
            AgentStatusResponse status = getStatus();
            status.setMemoEntryCount(0);
            return status;
        }
    }
}
