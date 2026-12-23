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
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.EvaluateTaskRequest;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.HybridPresetRequest;
import cn.crowdos.server.model.HybridSpawnRequest;
import cn.crowdos.server.model.HybridStepRequest;
import cn.crowdos.server.model.HybridStepResponse;
import cn.crowdos.server.model.LeaderboardEntry;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SensorIngestRequest;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.UpdateParticipantRequest;
import cn.crowdos.server.model.WorkerAssignmentsResponse;
import cn.crowdos.server.service.AgentChatService;
import cn.crowdos.server.service.HybridCrowdService;
import cn.crowdos.server.service.LiveCrowdService;
import cn.crowdos.server.service.SseEventHub;
import cn.crowdos.simsys.engine.SimulationResult;
import cn.crowdos.simsys.scenario.ScenarioSpec;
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
        health.setVersion("1.0.4");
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
        DispatchRequest lastDispatchRequest;
        String lastEvaluatedTaskId;
        EvaluateTaskRequest lastEvaluateTaskRequest;
        String lastSubmissionTaskId;
        SubmitDataRequest lastSubmitDataRequest;
        RegisterParticipantRequest lastRegisterParticipantRequest;
        String lastUpdatedParticipantId;
        UpdateParticipantRequest lastUpdateParticipantRequest;
        SensorIngestRequest lastSensorIngestRequest;
        String lastSensorDeviceId;
        String lastSensorType;
        Long lastSensorFrom;
        Long lastSensorTo;
        BenchmarkRunRequest lastBenchmarkRunRequest;

        void reset() {
            nextException = null;
            deleteResult = true;
            activeAlgorithm = "DefaultAlgo";
            lastCreateTaskRequest = null;
            lastDispatchRequest = null;
            lastEvaluatedTaskId = null;
            lastEvaluateTaskRequest = null;
            lastSubmissionTaskId = null;
            lastSubmitDataRequest = null;
            lastRegisterParticipantRequest = null;
            lastUpdatedParticipantId = null;
            lastUpdateParticipantRequest = null;
            lastSensorIngestRequest = null;
            lastSensorDeviceId = null;
            lastSensorType = null;
            lastSensorFrom = null;
            lastSensorTo = null;
            lastBenchmarkRunRequest = null;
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
            response.setScenarioName(
                    request != null && Boolean.TRUE.equals(request.getUseCurrentCanvas())
                            ? "CURRENT_CANVAS"
                            : (request != null && request.getPreset() != null ? request.getPreset() : "CAMPUS_MCS")
            );
            response.setSeed(request != null && request.getSeed() != null ? request.getSeed().longValue() : 42L);
            response.setResults(Collections.singletonList(new SimulationResult(
                    "STCorrelatedMTA", "IEEE TMC 2024", 10, 9, 8,
                    0.9, 0.8, 42.5, 4.72, 80.0, 12.3, 0.45, 0.12, Double.valueOf(0.35)
            )));
            response.setMarkdown("| Algorithm | Rate |\n|---|---|\n| STCorrelatedMTA | 0.90 |");
            response.setCsv("algorithm,assignmentRate\nSTCorrelatedMTA,0.90\n");
            return response;
        }

        @Override
        public ScenarioSpec buildCurrentCanvasScenario(String name) {
            return null;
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

        void reset() {
            nextException = null;
            lastChatRequest = null;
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
            Map<String, Object> action = new LinkedHashMap<>();
            action.put("algorithm", "STCorrelatedMTA");
            response.setActionResult(action);
            return response;
        }
    }
}
