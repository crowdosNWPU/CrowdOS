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

import cn.crowdos.aaas.algorithms.AlgorithmSupport;
import cn.crowdos.aaas.algorithms.PrivacyTruthfulAuctionFactory;
import cn.crowdos.aaas.algorithms.TruthfulAuctionMechanism;
import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.dataservice.feedback.QualityFeedbackService;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.dataservice.repository.InMemorySubmissionRepository;
import cn.crowdos.dataservice.repository.SubmissionRepository;
import cn.crowdos.dataservice.sensor.SensorIngestResult;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.dataservice.sensor.SensorSummary;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentiveImpl;
import cn.crowdos.kernel.algorithms.AlgoFactory;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.sensor.SensorData;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.kernel.system.SystemResourceHandler;
import cn.crowdos.kernel.system.resource.AlgoContainer;
import cn.crowdos.kernel.system.resource.ParticipantPool;
import cn.crowdos.kernel.system.resource.TaskPool;
import cn.crowdos.server.model.ActiveAlgorithmResponse;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DatasetImportRequest;
import cn.crowdos.server.model.DatasetImportResponse;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.EvaluateTaskRequest;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.LeaderboardEntry;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ParameterSweepRequest;
import cn.crowdos.server.model.ParameterSweepResponse;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SensorIngestRequest;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.UpdateParticipantRequest;
import cn.crowdos.server.model.WorkerAssignmentsResponse;
import cn.crowdos.simsys.benchmark.BenchmarkReport;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.benchmark.ReportExporter;
import cn.crowdos.simsys.dataset.DatasetFormat;
import cn.crowdos.simsys.dataset.DatasetImportOptions;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.simsys.dataset.DatasetSummary;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.engine.SimulationResult;
import cn.crowdos.simsys.experiment.AggregatedAlgorithmMetrics;
import cn.crowdos.simsys.experiment.AggregatedBenchmarkReport;
import cn.crowdos.simsys.experiment.MetricKey;
import cn.crowdos.simsys.experiment.MultiSeedBenchmarkRunner;
import cn.crowdos.simsys.experiment.ParameterSweepReport;
import cn.crowdos.simsys.experiment.ParameterSweepRunner;
import cn.crowdos.simsys.experiment.SweepConfig;
import cn.crowdos.simsys.experiment.SweepParameter;
import cn.crowdos.simsys.export.BibTexExporter;
import cn.crowdos.simsys.export.LatexReportExporter;
import cn.crowdos.simsys.export.SvgChartExporter;
import cn.crowdos.simsys.export.SweepReportExporter;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SimulatedParticipantSpec;
import cn.crowdos.simsys.scenario.SimulatedTaskSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import cn.crowdos.starter.CrowdOSProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Thread-safe {@link LiveCrowdService} implementation orchestrating {@link CrowdKernel},
 * {@link AlgorithmCatalog}, TRO {@link QualityEvaluatorRegistry} / {@link QualityFeedbackService},
 * {@link SensorPipelineService}, {@link BenchmarkRunner}, {@link SseEventHub}, and atomic
 * JSON persistence via {@link RuntimeStateStore}.
 */
@Service
public class LiveCrowdServiceImpl implements LiveCrowdService {

    public static final String SERVER_VERSION = "1.0.4";
    public static final double DEFAULT_TASK_RADIUS = 60.0;
    public static final double DEFAULT_REWARD_POOL = 100.0;
    public static final int DEFAULT_MIN_SUBMISSIONS = 3;
    public static final int CREDIBILITY_INLIER_DELTA = 5;
    public static final int CREDIBILITY_OUTLIER_DELTA = -10;

    private static final int MAX_SEED_COUNT = 10;
    private static final List<String> DEFAULT_SWEEP_ALGORITHMS = Collections.unmodifiableList(Arrays.asList(
            "T_Most",
            "STCorrelatedMTA",
            "RobustTA",
            "OnlineMultiSkill",
            "PrivacyTruthfulAuction"
    ));
    private static final List<MetricKey> SWEEP_CHART_METRICS = Collections.unmodifiableList(Arrays.asList(
            MetricKey.COMPLETION_RATE,
            MetricKey.TOTAL_TRAVEL_DISTANCE,
            MetricKey.TOTAL_COST,
            MetricKey.WORKLOAD_GINI,
            MetricKey.TRUTH_MAE,
            MetricKey.RUNTIME_MILLIS
    ));

    private static final Logger LOGGER = LoggerFactory.getLogger(LiveCrowdServiceImpl.class);

    private final CrowdKernel kernel;
    private final AlgorithmCatalog algorithmCatalog;
    private final QualityEvaluatorRegistry evaluatorRegistry;
    private final QualityFeedbackService qualityFeedbackService;
    private final SensorPipelineService sensorPipelineService;
    private final BenchmarkRunner benchmarkRunner;
    private final DatasetRegistry datasetRegistry;
    private final SseEventHub sseEventHub;
    private final RuntimeStateStore stateStore;
    private final CrowdOSProperties properties;

    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final long startedAtMillis = System.currentTimeMillis();

    private final Map<String, LiveTask> tasksById = new LinkedHashMap<>();
    private final Map<String, LiveParticipant> participantsById = new LinkedHashMap<>();
    private final List<AssignmentEdge> assignments = new ArrayList<>();
    private final Map<String, List<TaskSubmission>> submissionsByTask = new LinkedHashMap<>();
    private final Map<String, Integer> completedSubmissionsByParticipant = new LinkedHashMap<>();

    private long taskSequence = 0L;
    private long participantSequence = 0L;
    private int stepNumber = 0;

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
            ObjectProvider<CrowdOSProperties> propertiesProvider) {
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
                propertiesProvider == null ? null : propertiesProvider.getIfAvailable()
        );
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
                properties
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
        if (kernel == null) {
            throw new IllegalArgumentException("CrowdKernel must not be null");
        }
        if (!kernel.isInitialed()) {
            kernel.initial();
        }
        this.kernel = kernel;
        this.algorithmCatalog = algorithmCatalog != null ? algorithmCatalog : AlgorithmCatalog.fromKernel(kernel);
        this.evaluatorRegistry = evaluatorRegistry != null ? evaluatorRegistry : new QualityEvaluatorRegistry();
        this.qualityFeedbackService = qualityFeedbackService;
        this.sensorPipelineService = sensorPipelineService != null ? sensorPipelineService : new SensorPipelineService();
        this.benchmarkRunner = benchmarkRunner != null ? benchmarkRunner : new BenchmarkRunner();
        this.datasetRegistry = datasetRegistry != null ? datasetRegistry : new DatasetRegistry();
        this.sseEventHub = sseEventHub != null ? sseEventHub : new SseEventHubImpl();
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
        this.properties = properties;

        recoverFromDisk();
    }

    @Override
    public SystemHealthResponse getHealth() {
        lock.readLock().lock();
        try {
            return buildHealthLocked();
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public SystemSnapshotResponse getSnapshot() {
        lock.readLock().lock();
        try {
            return buildSnapshotLocked();
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public List<LiveTaskView> listTasks() {
        lock.readLock().lock();
        try {
            List<LiveTaskView> result = new ArrayList<>(tasksById.size());
            for (LiveTask task : tasksById.values()) {
                result.add(task.toView());
            }
            return result;
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public LiveTaskView getTask(String taskId) {
        lock.readLock().lock();
        try {
            return requireTaskLocked(taskId).toView();
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public LiveTaskView createTask(CreateTaskRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("CreateTaskRequest must not be null");
        }
        LiveTaskView createdView;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            String taskId = nextUniqueTaskIdLocked();
            double x = request.getX() != null ? request.getX().doubleValue() : 50.0;
            double y = request.getY() != null ? request.getY().doubleValue() : 50.0;
            double radius = request.getRadius() != null ? request.getRadius().doubleValue() : DEFAULT_TASK_RADIUS;
            double rewardPool = request.getRewardPool() != null
                    ? request.getRewardPool().doubleValue()
                    : DEFAULT_REWARD_POOL;
            if (!Double.isFinite(rewardPool) || rewardPool < 0.0) {
                throw new IllegalArgumentException("rewardPool must be finite and >= 0");
            }
            int minSubmissions = request.getMinSubmissions() != null
                    ? request.getMinSubmissions().intValue()
                    : DEFAULT_MIN_SUBMISSIONS;
            if (minSubmissions < 1) {
                throw new IllegalArgumentException("minSubmissions must be >= 1");
            }

            List<String> depIds = sanitizeIds(request.getDependencyTaskIds());
            List<Task> predecessors = resolvePredecessorsLocked(depIds, taskId);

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
                    System.currentTimeMillis()
            );

            tasksById.put(taskId, task);
            submissionsByTask.put(taskId, new ArrayList<TaskSubmission>());
            kernel.submitTask(task);
            persistLocked();

            createdView = task.toView();
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", taskId);
            data.put("title", task.getTitle());
            data.put("x", Double.valueOf(x));
            data.put("y", Double.valueOf(y));
            data.put("rewardPool", Double.valueOf(rewardPool));
            events.add(buildEvent("TASK_CREATED", "Created task " + taskId + " (" + task.getTitle() + ")", data));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return createdView;
    }

    @Override
    public boolean deleteTask(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return false;
        }
        String normalizedId = taskId.trim();
        boolean removed;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            LiveTask task = tasksById.remove(normalizedId);
            if (task == null) {
                return false;
            }
            removed = true;

            TaskPool taskPool = getKernelTaskPool();
            if (taskPool != null) {
                taskPool.remove(task);
            }

            List<AssignmentEdge> remainingEdges = new ArrayList<>();
            for (AssignmentEdge edge : assignments) {
                if (!normalizedId.equals(edge.getTaskId())) {
                    remainingEdges.add(edge);
                }
            }
            assignments.clear();
            assignments.addAll(remainingEdges);

            for (LiveParticipant participant : participantsById.values()) {
                participant.removeAssignedTaskId(normalizedId);
            }

            submissionsByTask.remove(normalizedId);
            deleteSubmissionsFromRepo(normalizedId);
            persistLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", normalizedId);
            events.add(buildEvent("TASK_DELETED", "Deleted task " + normalizedId, data));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return removed;
    }

    @Override
    public ActiveAlgorithmResponse getActiveAlgorithm() {
        lock.readLock().lock();
        try {
            String active = kernel.getActiveAlgorithm();
            return new ActiveAlgorithmResponse(active, kernel.getAlgorithmMetadata(active));
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public ActiveAlgorithmResponse setActiveAlgorithm(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Algorithm name must not be null or blank");
        }
        ActiveAlgorithmResponse response;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            String resolved = resolveRegisteredAlgorithmLocked(name);
            String previous = kernel.getActiveAlgorithm();
            kernel.algoSelect(resolved);
            AlgorithmMetadata metadata = kernel.getAlgorithmMetadata(resolved);
            persistLocked();

            response = new ActiveAlgorithmResponse(resolved, metadata);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("previousAlgorithm", previous);
            data.put("activeAlgorithm", resolved);
            if (metadata != null && metadata.hasPaperReference()) {
                data.put("paperTitle", metadata.getPaperTitle());
                data.put("venue", metadata.getVenue());
                data.put("year", Integer.valueOf(metadata.getYear()));
            }
            events.add(buildEvent(
                    "ALGORITHM_CHANGED",
                    "Switched active algorithm from " + previous + " to " + resolved,
                    data
            ));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return response;
    }

    @Override
    public DispatchResponse dispatch(DispatchRequest request) {
        DispatchResponse response;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            response = dispatchLocked(request, events);
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return response;
    }

    private DispatchResponse dispatchLocked(DispatchRequest request, List<ServerEventPayload> events) {
        String previousAlgo = kernel.getActiveAlgorithm();
        String dispatchAlgo = previousAlgo;
        boolean temporarySwitch = false;

        if (request != null && request.getAlgorithm() != null && !request.getAlgorithm().trim().isEmpty()) {
            dispatchAlgo = resolveRegisteredAlgorithmLocked(request.getAlgorithm());
            temporarySwitch = !dispatchAlgo.equals(previousAlgo);
        }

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
                LiveTask task = requireTaskLocked(trimmed);
                if (!"COMPLETED".equals(task.getLiveStatus())) {
                    targetTasks.add(task);
                }
            }
        } else {
            for (LiveTask task : tasksById.values()) {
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
            return response;
        }

        List<List<Participant>> scheme;
        Map<String, Map<String, Double>> auctionPaymentsByTask = new LinkedHashMap<>();

        if (temporarySwitch) {
            kernel.algoSelect(dispatchAlgo);
        }
        try {
            ArrayList<Task> kernelTasks = new ArrayList<Task>(targetTasks);
            AlgoFactory factory = getAlgoFactoryLocked(dispatchAlgo);
            boolean isAuctionAlgo = (factory instanceof PrivacyTruthfulAuctionFactory)
                    || "PrivacyTruthfulAuction".equalsIgnoreCase(dispatchAlgo);

            List<Participant> availableSnapshot = isAuctionAlgo
                    ? AlgorithmSupport.getAvailableParticipants(kernel.getSystemResourceCollection())
                    : Collections.<Participant>emptyList();

            scheme = kernel.getTaskAssignmentScheme(kernelTasks);

            if (isAuctionAlgo && factory instanceof PrivacyTruthfulAuctionFactory) {
                PrivacyTruthfulAuctionFactory auctionFactory = (PrivacyTruthfulAuctionFactory) factory;
                for (LiveTask task : targetTasks) {
                    TruthfulAuctionMechanism.AuctionResult auctionResult = auctionFactory.settleTask(task);
                    Map<String, Double> perTaskPayments = mapAuctionPayments(auctionResult, availableSnapshot);
                    auctionPaymentsByTask.put(task.getId(), perTaskPayments);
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

        for (int i = 0; i < targetTasks.size(); i++) {
            LiveTask task = targetTasks.get(i);
            List<Participant> rawAssigned = (scheme != null && i < scheme.size() && scheme.get(i) != null)
                    ? scheme.get(i)
                    : Collections.<Participant>emptyList();

            List<LiveParticipant> assignedWorkers = new ArrayList<>();
            Set<String> seenWorkers = new LinkedHashSet<>();
            for (Participant p : rawAssigned) {
                if (p instanceof LiveParticipant) {
                    LiveParticipant lp = (LiveParticipant) p;
                    if (participantsById.containsKey(lp.getId()) && seenWorkers.add(lp.getId())) {
                        assignedWorkers.add(lp);
                    }
                }
            }

            if (assignedWorkers.isEmpty()) {
                task.setAssignedParticipantIds(Collections.<String>emptyList());
                continue;
            }

            dispatchedTaskCount++;
            task.setLiveStatus("IN_PROGRESS");
            List<String> assignedIds = new ArrayList<>(assignedWorkers.size());
            Map<String, Double> perTaskAuction = auctionPaymentsByTask.get(task.getId());

            for (LiveParticipant wp : assignedWorkers) {
                assignedIds.add(wp.getId());
                wp.addAssignedTaskId(task.getId());
                wp.touchActive();
                distinctAssignedWorkers.add(wp.getId());

                double dist = wp.getLocation().distanceTo(task.getLocation());
                totalDistance += dist;

                Double payment = null;
                if (perTaskAuction != null) {
                    Double settled = perTaskAuction.get(wp.getId());
                    if (settled != null && Double.isFinite(settled.doubleValue())) {
                        payment = Double.valueOf(round4(settled.doubleValue()));
                    } else {
                        payment = Double.valueOf(round4(wp.getBidCost()));
                    }
                    double prev = cumulativeAuctionPayments.containsKey(wp.getId())
                            ? cumulativeAuctionPayments.get(wp.getId()).doubleValue()
                            : 0.0;
                    cumulativeAuctionPayments.put(wp.getId(), Double.valueOf(round4(prev + payment.doubleValue())));
                    totalCost += payment.doubleValue();
                } else {
                    totalCost += wp.getBidCost();
                }

                AssignmentEdge edge = new AssignmentEdge(
                        task.getId(),
                        wp.getId(),
                        round4(dist),
                        payment
                );
                newEdges.add(edge);
                assignments.add(edge);
            }
            task.setAssignedParticipantIds(assignedIds);
        }

        response.setDispatchedTaskCount(dispatchedTaskCount);
        response.setTotalAssignedWorkers(distinctAssignedWorkers.size());
        response.setTotalTravelDistance(round4(totalDistance));
        response.setTotalEstimatedCost(round4(totalCost));
        response.setEdges(newEdges);
        response.setAuctionPayments(cumulativeAuctionPayments);

        persistLocked();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("algorithm", dispatchAlgo);
        data.put("dispatchedTaskCount", Integer.valueOf(dispatchedTaskCount));
        data.put("totalAssignedWorkers", Integer.valueOf(distinctAssignedWorkers.size()));
        data.put("totalTravelDistance", Double.valueOf(response.getTotalTravelDistance()));
        data.put("totalEstimatedCost", Double.valueOf(response.getTotalEstimatedCost()));
        data.put("edgeCount", Integer.valueOf(newEdges.size()));
        data.put("auctionPaymentCount", Integer.valueOf(cumulativeAuctionPayments.size()));
        events.add(buildEvent(
                "TASKS_DISPATCHED",
                "Dispatched " + dispatchedTaskCount + " task(s) to " + distinctAssignedWorkers.size()
                        + " worker(s) using " + dispatchAlgo,
                data
        ));

        return response;
    }

    @Override
    public EvaluateTaskResponse evaluateTask(String taskId, EvaluateTaskRequest request) {
        String method = (request == null || request.getMethod() == null || request.getMethod().trim().isEmpty())
                ? "truth-discovery"
                : request.getMethod().trim();
        EvaluateTaskResponse response;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            response = evaluateTaskLocked(taskId, method, events);
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return response;
    }

    private EvaluateTaskResponse evaluateTaskLocked(
            String taskId,
            String rawMethod,
            List<ServerEventPayload> events) {
        LiveTask task = requireTaskLocked(taskId);
        String normalizedMethod = normalizeEvaluationMethod(rawMethod);
        // Validate evaluator existence before mutating any state
        evaluatorRegistry.getOrThrow(normalizedMethod);

        List<TaskSubmission> taskSubmissions = submissionsByTask.get(task.getId());
        if (taskSubmissions == null) {
            taskSubmissions = Collections.emptyList();
        }

        QualityReport report;
        if (qualityFeedbackService != null) {
            syncTaskSubmissionsToRepo(task.getId(), taskSubmissions);
            Map<String, Participant> participantMap = new LinkedHashMap<>();
            for (LiveParticipant p : participantsById.values()) {
                participantMap.put(p.getId(), p);
            }
            report = qualityFeedbackService.evaluateAndUpdateCredibility(task.getId(), normalizedMethod, participantMap);
        } else {
            report = evaluatorRegistry.evaluate(normalizedMethod, task.getId(), taskSubmissions);
        }

        // Roll back prior task reward allocations if task is being re-evaluated
        Map<String, Double> previousRewards = task.getRewardAllocations();
        if (!previousRewards.isEmpty()) {
            for (Map.Entry<String, Double> prev : previousRewards.entrySet()) {
                LiveParticipant p = participantsById.get(prev.getKey());
                if (p != null && prev.getValue() != null) {
                    p.addReward(-prev.getValue().doubleValue());
                }
            }
        }

        Set<String> evaluatedPids = new LinkedHashSet<>();
        evaluatedPids.addAll(report.getParticipantQualityScores().keySet());
        evaluatedPids.addAll(report.getAnomalyParticipantIds());

        CredibilityBasedIncentive kernelIncentive = extractKernelIncentive();
        boolean leaderboardUpdated = false;

        for (String pid : evaluatedPids) {
            LiveParticipant participant = participantsById.get(pid);
            if (participant == null) {
                continue;
            }
            boolean isOutlier = report.isAnomaly(pid);
            int delta = isOutlier ? CREDIBILITY_OUTLIER_DELTA : CREDIBILITY_INLIER_DELTA;
            participant.setCredibility(participant.getCredibility() + delta);
            participant.touchActive();
            leaderboardUpdated = true;

            if (kernelIncentive != null) {
                if (participant.isTrusted()) {
                    kernelIncentive.addTrustedParticipant(participant);
                } else {
                    kernelIncentive.removeTrustedParticipant(participant);
                }
            }
        }

        // Distribute rewardPool across non-outlier contributors proportional to quality scores
        Map<String, Double> nonOutlierWeights = new LinkedHashMap<>();
        double totalWeight = 0.0;
        for (Map.Entry<String, Double> entry : report.getParticipantQualityScores().entrySet()) {
            String pid = entry.getKey();
            if (report.isAnomaly(pid)) {
                continue;
            }
            double score = entry.getValue() == null ? 0.0 : Math.max(0.0, entry.getValue().doubleValue());
            nonOutlierWeights.put(pid, Double.valueOf(score));
            totalWeight += score;
        }

        Map<String, Double> rewardAllocations = new LinkedHashMap<>();
        if (task.getRewardPool() > 0.0 && !nonOutlierWeights.isEmpty()) {
            boolean equalFallback = totalWeight <= 1e-12;
            double denom = equalFallback ? nonOutlierWeights.size() : totalWeight;
            for (Map.Entry<String, Double> entry : nonOutlierWeights.entrySet()) {
                String pid = entry.getKey();
                double weight = equalFallback ? 1.0 : entry.getValue().doubleValue();
                double share = round4(task.getRewardPool() * (weight / denom));
                rewardAllocations.put(pid, Double.valueOf(share));
                LiveParticipant p = participantsById.get(pid);
                if (p != null) {
                    p.addReward(share);
                    leaderboardUpdated = true;
                }
            }
        }

        task.setQualityReport(report);
        task.setRewardAllocations(rewardAllocations);
        task.setLiveStatus("COMPLETED");
        persistLocked();

        Map<String, Object> troData = new LinkedHashMap<>();
        troData.put("taskId", task.getId());
        troData.put("method", normalizedMethod);
        troData.put("aggregatedNumericTruth", report.getAggregatedNumericTruth());
        troData.put("aggregatedCategoryTruth", report.getAggregatedCategoryTruth());
        troData.put("submissionCount", Integer.valueOf(report.getSubmissionCount()));
        troData.put("anomalyParticipantIds", new ArrayList<>(report.getAnomalyParticipantIds()));
        events.add(buildEvent(
                "TRO_EVALUATED",
                "TRO evaluated task " + task.getId() + " via " + normalizedMethod
                        + " (" + report.getAnomalyParticipantIds().size() + " outlier(s))",
                troData
        ));

        Map<String, Object> rewardData = new LinkedHashMap<>();
        rewardData.put("taskId", task.getId());
        rewardData.put("rewardPool", Double.valueOf(task.getRewardPool()));
        rewardData.put("rewardAllocations", new LinkedHashMap<>(rewardAllocations));
        events.add(buildEvent(
                "REWARDS_SETTLED",
                "Settled rewards (" + round4(task.getRewardPool()) + ") for task " + task.getId()
                        + " across " + rewardAllocations.size() + " contributor(s)",
                rewardData
        ));

        EvaluateTaskResponse response = new EvaluateTaskResponse();
        response.setTaskId(task.getId());
        response.setMethod(normalizedMethod);
        response.setQualityReport(report);
        response.setRewardAllocations(rewardAllocations);
        response.setLeaderboardUpdated(leaderboardUpdated);
        return response;
    }

    @Override
    public List<LiveParticipantView> listParticipants() {
        lock.readLock().lock();
        try {
            List<LiveParticipantView> result = new ArrayList<>(participantsById.size());
            for (LiveParticipant p : participantsById.values()) {
                result.add(p.toView());
            }
            return result;
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public LiveParticipantView getParticipant(String id) {
        lock.readLock().lock();
        try {
            return requireParticipantLocked(id).toView();
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public LiveParticipantView registerParticipant(RegisterParticipantRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("RegisterParticipantRequest must not be null");
        }
        LiveParticipantView createdView;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            String participantId;
            if (request.getId() != null && !request.getId().trim().isEmpty()) {
                participantId = request.getId().trim();
                if (participantsById.containsKey(participantId)) {
                    throw new IllegalStateException("Participant already exists: " + participantId);
                }
            } else {
                participantId = nextUniqueParticipantIdLocked();
            }

            double x = request.getX() != null ? request.getX().doubleValue() : 50.0;
            double y = request.getY() != null ? request.getY().doubleValue() : 50.0;
            double reliability = request.getReliability() != null ? request.getReliability().doubleValue() : 0.90;
            double bidCost = request.getBidCost() != null ? request.getBidCost().doubleValue() : 10.0;
            boolean malicious = Boolean.TRUE.equals(request.getMalicious());
            String kind = LiveParticipant.normalizeKind(request.getKind());
            String name = (request.getName() == null || request.getName().trim().isEmpty())
                    ? participantId
                    : request.getName().trim();

            int initialCred = LiveParticipant.DEFAULT_INITIAL_CREDIBILITY;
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
                    0.0,
                    Collections.<String>emptyList(),
                    System.currentTimeMillis()
            );

            participantsById.put(participantId, participant);
            completedSubmissionsByParticipant.put(participantId, Integer.valueOf(0));
            kernel.registerParticipant(participant);
            if (qualityFeedbackService != null) {
                qualityFeedbackService.registerParticipant(participantId, participant);
            }
            persistLocked();

            createdView = participant.toView();

            if (!isHubSubscribedToKernelBus()) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("participantId", participantId);
                data.put("name", name);
                data.put("kind", kind);
                data.put("x", Double.valueOf(x));
                data.put("y", Double.valueOf(y));
                events.add(buildEvent("PARTICIPANT_REGISTERED", "Participant registered: " + name + " (" + kind + ")", data));
            }
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return createdView;
    }

    @Override
    public LiveParticipantView updateParticipant(String id, UpdateParticipantRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("UpdateParticipantRequest must not be null");
        }
        LiveParticipantView updatedView;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            LiveParticipant participant = requireParticipantLocked(id);
            if (request.getName() != null && !request.getName().trim().isEmpty()) {
                participant.setName(request.getName().trim());
            }
            if (request.getX() != null || request.getY() != null) {
                double nextX = request.getX() != null ? request.getX().doubleValue() : participant.getX();
                double nextY = request.getY() != null ? request.getY().doubleValue() : participant.getY();
                participant.updateLocation(nextX, nextY);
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
            participant.touchActive();
            persistLocked();

            updatedView = participant.toView();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("participantId", participant.getId());
            data.put("status", participant.getStatus().name());
            data.put("x", Double.valueOf(participant.getX()));
            data.put("y", Double.valueOf(participant.getY()));
            events.add(buildEvent("PARTICIPANT_UPDATED", "Updated participant " + participant.getId(), data));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return updatedView;
    }

    @Override
    public WorkerAssignmentsResponse getWorkerAssignments(String participantId) {
        lock.readLock().lock();
        try {
            LiveParticipant participant = requireParticipantLocked(participantId);
            WorkerAssignmentsResponse response = new WorkerAssignmentsResponse();
            response.setParticipant(participant.toView());

            List<LiveTaskView> assignedTasks = new ArrayList<>();
            for (String taskId : participant.getAssignedTaskIds()) {
                LiveTask task = tasksById.get(taskId);
                if (task != null) {
                    assignedTasks.add(task.toView());
                }
            }
            response.setAssignedTasks(assignedTasks);

            List<TaskSubmission> workerSubs = new ArrayList<>();
            for (List<TaskSubmission> list : submissionsByTask.values()) {
                for (TaskSubmission sub : list) {
                    if (participant.getId().equals(sub.getParticipantId())) {
                        workerSubs.add(copySubmission(sub));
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
            lock.readLock().unlock();
        }
    }

    @Override
    public SubmissionAckResponse submitData(String taskId, SubmitDataRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("SubmitDataRequest must not be null");
        }
        if (request.getParticipantId() == null || request.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        if (request.getNumericValue() == null
                && (request.getCategoryValue() == null || request.getCategoryValue().trim().isEmpty())
                && (request.getPayload() == null || request.getPayload().trim().isEmpty())) {
            throw new IllegalArgumentException("Submission must provide numericValue, categoryValue, or payload");
        }

        SubmissionAckResponse ack;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            ack = submitDataLocked(taskId, request, events);
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return ack;
    }

    private SubmissionAckResponse submitDataLocked(
            String taskId,
            SubmitDataRequest request,
            List<ServerEventPayload> events) {
        LiveTask task = requireTaskLocked(taskId);
        LiveParticipant participant = requireParticipantLocked(request.getParticipantId());

        if (request.getNumericValue() != null && !Double.isFinite(request.getNumericValue().doubleValue())) {
            throw new IllegalArgumentException("numericValue must be finite");
        }

        long now = System.currentTimeMillis();
        TaskSubmission submission = new TaskSubmission(
                task.getId(),
                participant.getId(),
                request.getNumericValue(),
                request.getCategoryValue(),
                request.getPayload(),
                now
        );

        List<TaskSubmission> bucket = submissionsByTask.get(task.getId());
        if (bucket == null) {
            bucket = new ArrayList<>();
            submissionsByTask.put(task.getId(), bucket);
        }
        bucket.add(submission);
        task.setSubmissionCount(bucket.size());

        Integer prevCompleted = completedSubmissionsByParticipant.get(participant.getId());
        completedSubmissionsByParticipant.put(
                participant.getId(),
                Integer.valueOf(prevCompleted == null ? 1 : prevCompleted.intValue() + 1)
        );
        participant.touchActive();

        SubmissionRepository repo = getSubmissionRepository();
        if (repo != null) {
            repo.save(submission);
        }
        persistLocked();

        Map<String, Object> subData = new LinkedHashMap<>();
        subData.put("taskId", task.getId());
        subData.put("participantId", participant.getId());
        subData.put("numericValue", submission.getNumericValue());
        subData.put("categoryValue", submission.getCategoryValue());
        subData.put("taskSubmissionCount", Integer.valueOf(bucket.size()));
        events.add(buildEvent(
                "SUBMISSION_RECEIVED",
                "Submission received from " + participant.getId() + " for task " + task.getId()
                        + " (" + bucket.size() + "/" + task.getMinSubmissions() + ")",
                subData
        ));

        SubmissionAckResponse ack = new SubmissionAckResponse();
        ack.setSubmission(copySubmission(submission));
        ack.setTaskSubmissionCount(bucket.size());

        boolean autoEval = request.getAutoEvaluate() == null || request.getAutoEvaluate().booleanValue();
        if (autoEval && bucket.size() >= task.getMinSubmissions() && !"COMPLETED".equals(task.getLiveStatus())) {
            String method = (request.getEvaluationMethod() == null || request.getEvaluationMethod().trim().isEmpty())
                    ? "truth-discovery"
                    : request.getEvaluationMethod().trim();
            EvaluateTaskResponse evalResponse = evaluateTaskLocked(task.getId(), method, events);
            ack.setAutoEvaluated(true);
            ack.setEvaluation(evalResponse);
        } else {
            ack.setAutoEvaluated(false);
        }
        return ack;
    }

    @Override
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
        SensorIngestResult result = sensorPipelineService.ingest(data, request.getTaskId());

        Map<String, Object> eventData = new LinkedHashMap<>();
        eventData.put("deviceId", request.getDeviceId());
        eventData.put("sensorType", request.getSensorType());
        eventData.put("value", request.getValue());
        eventData.put("timestamp", Long.valueOf(ts));
        eventData.put("taskId", request.getTaskId());
        eventData.put("status", result.getStatus().name());
        eventData.put("accepted", Boolean.valueOf(result.isAccepted()));
        eventData.put("reason", result.getReason());
        sseEventHub.publish(buildEvent(
                "SENSOR_INGESTED",
                "Sensor " + request.getDeviceId() + "/" + request.getSensorType() + " = "
                        + request.getValue() + " (" + result.getStatus().name() + ")",
                eventData
        ));
        return result;
    }

    @Override
    public SensorSummary getSensorSummary(String deviceId, String sensorType, Long from, Long to) {
        if (from == null && to == null) {
            return sensorPipelineService.summarizeAll(deviceId, sensorType);
        }
        long start = from != null ? from.longValue() : Long.MIN_VALUE;
        long end = to != null ? to.longValue() : Long.MAX_VALUE;
        return sensorPipelineService.summarize(deviceId, sensorType, start, end);
    }

    @Override
    public SystemSnapshotResponse resetAll() {
        SystemSnapshotResponse snapshot;
        lock.writeLock().lock();
        try {
            clearLiveStateLocked();
            sensorPipelineService.clearAll();
            sseEventHub.clearHistory();
            stateStore.clear(kernel.getActiveAlgorithm());
            snapshot = buildSnapshotLocked();
        } finally {
            lock.writeLock().unlock();
        }
        return snapshot;
    }

    @Override
    public BenchmarkRunResponse runBenchmark(BenchmarkRunRequest request) {
        BenchmarkRunRequest req = request != null ? request : new BenchmarkRunRequest();
        long seed = req.getSeed() != null ? req.getSeed().longValue() : 42L;
        int rawSeedCount = req.getSeedCount() != null ? req.getSeedCount().intValue() : 1;
        int seedCount = Math.max(1, Math.min(MAX_SEED_COUNT, rawSeedCount));
        int timeSlots = (req.getTimeSlots() != null && req.getTimeSlots().intValue() > 0)
                ? req.getTimeSlots().intValue()
                : 1;
        boolean enableReliability = req.getEnableReliability() == null
                || req.getEnableReliability().booleanValue();
        boolean enableNoise = Boolean.TRUE.equals(req.getEnableNoise());
        MetricKey metricKey = (req.getMetric() == null || req.getMetric().trim().isEmpty())
                ? MetricKey.COMPLETION_RATE
                : MetricKey.fromString(req.getMetric());

        ScenarioSpec fixedScenario = null;
        SyntheticScenarioGenerator.Preset preset = null;
        if (Boolean.TRUE.equals(req.getUseCurrentCanvas())) {
            fixedScenario = buildCurrentCanvasScenario("live-canvas");
        } else if (req.getDataset() != null && !req.getDataset().trim().isEmpty()) {
            fixedScenario = datasetRegistry.loadBuiltInSample(
                    req.getDataset().trim(),
                    DatasetImportOptions.defaultOptions()
            );
        } else if (req.getPreset() != null && datasetRegistry.hasBuiltInSample(req.getPreset())) {
            fixedScenario = datasetRegistry.loadBuiltInSample(
                    req.getPreset().trim(),
                    DatasetImportOptions.defaultOptions()
            );
        } else {
            preset = parsePreset(req.getPreset());
        }

        SimulationConfig config = SimulationConfig.builder()
                .seed(seed)
                .timeSlots(timeSlots)
                .enableReliabilitySimulation(enableReliability)
                .enableNoiseInjection(enableNoise)
                .maliciousWorkerRatio(enableNoise ? 0.2 : 0.0)
                .build();

        List<String> requestedAlgos = sanitizeRequestedAlgorithms(req.getAlgorithms());
        BenchmarkRunResponse response = new BenchmarkRunResponse();

        if (seedCount == 1) {
            ScenarioSpec scenario = fixedScenario != null
                    ? fixedScenario
                    : new SyntheticScenarioGenerator().generate(preset, seed);

            BenchmarkReport report = requestedAlgos.isEmpty()
                    ? benchmarkRunner.runAll(scenario, config)
                    : benchmarkRunner.run(scenario, requestedAlgos, config);

            AggregatedBenchmarkReport aggReport = wrapSingleSeedReport(report);
            List<String> algoNames = extractAlgorithmNames(aggReport.getAggregatedResults());

            response.setScenarioName(report.getScenarioName());
            response.setSeed(report.getSeed());
            response.setSeeds(aggReport.getSeeds());
            response.setResults(report.getResults());
            response.setAggregatedResults(aggReport.getAggregatedResults());
            response.setMarkdown(ReportExporter.toMarkdown(report));
            response.setCsv(ReportExporter.toCsv(report));
            response.setLatex(LatexReportExporter.toLatexTable(aggReport));
            response.setBibtex(BibTexExporter.toBibTex(algoNames, algorithmCatalog));
            response.setSvg(SvgChartExporter.toBenchmarkBarChartSvg(aggReport, metricKey));
        } else {
            MultiSeedBenchmarkRunner multiRunner = new MultiSeedBenchmarkRunner(benchmarkRunner);
            List<Long> seeds = MultiSeedBenchmarkRunner.deriveSeeds(seed, seedCount);
            List<String> algos = requestedAlgos.isEmpty()
                    ? benchmarkRunner.discoverAlgorithms()
                    : requestedAlgos;

            AggregatedBenchmarkReport aggReport = fixedScenario != null
                    ? multiRunner.run(fixedScenario, algos, config, seeds)
                    : multiRunner.runPreset(preset, algos, config, seeds);

            List<String> algoNames = extractAlgorithmNames(aggReport.getAggregatedResults());
            List<SimulationResult> compatResults = toMeanSimulationResults(aggReport);

            response.setScenarioName(aggReport.getScenarioName());
            response.setSeed(seed);
            response.setSeeds(aggReport.getSeeds());
            response.setResults(compatResults);
            response.setAggregatedResults(aggReport.getAggregatedResults());
            response.setMarkdown(SweepReportExporter.toMarkdown(aggReport));
            response.setCsv(SweepReportExporter.toCsv(aggReport));
            response.setLatex(LatexReportExporter.toLatexTable(aggReport));
            response.setBibtex(BibTexExporter.toBibTex(algoNames, algorithmCatalog));
            response.setSvg(SvgChartExporter.toBenchmarkBarChartSvg(aggReport, metricKey));
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("scenarioName", response.getScenarioName());
        data.put("seed", Long.valueOf(response.getSeed()));
        data.put("seedCount", Integer.valueOf(response.getSeeds().size()));
        data.put("algorithmCount", Integer.valueOf(response.getResults().size()));
        sseEventHub.publish(buildEvent(
                "BENCHMARK_COMPLETED",
                "Completed benchmark on " + response.getScenarioName()
                        + " (" + response.getResults().size() + " algorithm(s), seeds="
                        + response.getSeeds().size() + ", baseSeed=" + seed + ")",
                data
        ));

        return response;
    }

    @Override
    public List<DatasetSummary> listDatasets() {
        return datasetRegistry.listBuiltInSamples();
    }

    @Override
    public DatasetImportResponse importDataset(DatasetImportRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("DatasetImportRequest must not be null");
        }
        int maxTasks = request.getMaxTasks() != null ? request.getMaxTasks().intValue() : 15;
        int maxParticipants = request.getMaxParticipants() != null ? request.getMaxParticipants().intValue() : 25;
        int timeSlots = request.getTimeSlots() != null ? request.getTimeSlots().intValue() : 3;
        double taskRadius = request.getTaskRadius() != null ? request.getTaskRadius().doubleValue() : 22.0;
        long seed = request.getSeed() != null ? request.getSeed().longValue() : 42L;
        String scenarioName = (request.getScenarioName() != null && !request.getScenarioName().trim().isEmpty())
                ? request.getScenarioName().trim()
                : null;

        DatasetImportOptions options = DatasetImportOptions.builder()
                .scenarioName(scenarioName)
                .maxTasks(maxTasks)
                .maxParticipants(maxParticipants)
                .timeSlots(timeSlots)
                .taskRadius(taskRadius)
                .seed(seed)
                .build();

        ScenarioSpec scenario;
        DatasetFormat explicitFormat = null;
        if (request.getSampleId() != null && !request.getSampleId().trim().isEmpty()) {
            scenario = datasetRegistry.loadBuiltInSample(request.getSampleId().trim(), options);
        } else {
            if (request.getFormat() == null || request.getFormat().trim().isEmpty()
                    || request.getRawContent() == null || request.getRawContent().trim().isEmpty()) {
                throw new IllegalArgumentException(
                        "Either sampleId or both format and rawContent must be provided"
                );
            }
            explicitFormat = DatasetFormat.fromString(request.getFormat());
            scenario = datasetRegistry.importFromText(explicitFormat, request.getRawContent(), options);
        }

        String datasetId = scenario.getName();
        String formatStr = resolveDatasetFormatString(scenario, explicitFormat);
        boolean loadToCanvas = Boolean.TRUE.equals(request.getLoadToCanvas());
        boolean clearExisting = request.getClearExisting() == null || request.getClearExisting().booleanValue();

        DatasetImportResponse response = new DatasetImportResponse();
        response.setDatasetId(datasetId);
        response.setFormat(formatStr);
        response.setScenario(scenario);
        response.setLoadedToCanvas(loadToCanvas);
        if (loadToCanvas) {
            response.setSnapshot(loadDatasetIntoCanvas(scenario, datasetId, formatStr, seed, clearExisting));
        } else {
            response.setSnapshot(null);
        }
        return response;
    }

    @Override
    public ParameterSweepResponse runParameterSweep(ParameterSweepRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("ParameterSweepRequest must not be null");
        }
        if (request.getParameter() == null || request.getParameter().trim().isEmpty()) {
            throw new IllegalArgumentException("Sweep parameter must not be null or blank");
        }
        SweepParameter param = SweepParameter.fromString(request.getParameter());

        List<Double> values = (request.getValues() == null || request.getValues().isEmpty())
                ? defaultSweepValues(param)
                : new ArrayList<>(request.getValues());

        List<String> algos = sanitizeRequestedAlgorithmsAllowAll(request.getAlgorithms());
        if (algos.isEmpty()) {
            algos = new ArrayList<>(DEFAULT_SWEEP_ALGORITHMS);
        }

        long seed = request.getSeed() != null ? request.getSeed().longValue() : 42L;
        int rawSeedsPerPoint = request.getSeedsPerPoint() != null ? request.getSeedsPerPoint().intValue() : 3;
        int seedsPerPoint = Math.max(1, Math.min(MAX_SEED_COUNT, rawSeedsPerPoint));
        int timeSlots = request.getTimeSlots() != null ? request.getTimeSlots().intValue() : 1;
        if (timeSlots < 0) {
            throw new IllegalArgumentException("timeSlots must be >= 0, got: " + timeSlots);
        }
        boolean enableReliability = request.getEnableReliability() == null
                || request.getEnableReliability().booleanValue();
        boolean enableNoise = Boolean.TRUE.equals(request.getEnableNoise());
        MetricKey primaryMetric = (request.getMetric() == null || request.getMetric().trim().isEmpty())
                ? MetricKey.COMPLETION_RATE
                : MetricKey.fromString(request.getMetric());

        SweepConfig.Builder builder = SweepConfig.builder()
                .parameter(param)
                .values(values)
                .algorithms(algos)
                .baseSeed(seed)
                .seedsPerPoint(seedsPerPoint)
                .timeSlots(timeSlots)
                .enableReliability(enableReliability)
                .enableNoise(enableNoise);

        if (Boolean.TRUE.equals(request.getUseCurrentCanvas())) {
            builder.baseScenario(buildCurrentCanvasScenario("live-canvas"));
        } else if (request.getDataset() != null && !request.getDataset().trim().isEmpty()) {
            builder.baseDataset(request.getDataset().trim());
        } else if (request.getPreset() != null && datasetRegistry.hasBuiltInSample(request.getPreset())) {
            builder.baseDataset(request.getPreset().trim());
        } else {
            SyntheticScenarioGenerator.Preset parsedPreset = parsePreset(request.getPreset());
            builder.basePreset(parsedPreset.name());
        }

        SweepConfig sweepConfig = builder.build();
        ParameterSweepRunner sweepRunner = new ParameterSweepRunner(benchmarkRunner, datasetRegistry);
        ParameterSweepReport report = sweepRunner.run(sweepConfig);

        List<MetricKey> metricsToRender = new ArrayList<>(SWEEP_CHART_METRICS);
        if (!metricsToRender.contains(primaryMetric)) {
            metricsToRender.add(primaryMetric);
        }

        Map<String, String> svgByMetric = new LinkedHashMap<>();
        Map<String, String> latexByMetric = new LinkedHashMap<>();
        for (MetricKey key : metricsToRender) {
            svgByMetric.put(key.getKey(), SvgChartExporter.toSweepLineChartSvg(report, key));
            latexByMetric.put(key.getKey(), LatexReportExporter.toLatexTable(report, key));
        }

        ParameterSweepResponse response = new ParameterSweepResponse();
        response.setReport(report);
        response.setMetric(primaryMetric.getKey());
        response.setMarkdown(SweepReportExporter.toMarkdown(report, primaryMetric));
        response.setCsv(SweepReportExporter.toCsv(report));
        response.setLatex(latexByMetric.get(primaryMetric.getKey()));
        response.setBibtex(BibTexExporter.toBibTex(report.getAlgorithms(), algorithmCatalog));
        response.setSvg(svgByMetric.get(primaryMetric.getKey()));
        response.setSvgByMetric(svgByMetric);
        response.setLatexByMetric(latexByMetric);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("parameter", param.name());
        data.put("scenarioSource", report.getScenarioSource());
        data.put("pointCount", Integer.valueOf(report.getPoints().size()));
        data.put("algorithmCount", Integer.valueOf(report.getAlgorithms().size()));
        data.put("seedsPerPoint", Integer.valueOf(report.getSeeds().size()));
        data.put("metric", primaryMetric.getKey());
        sseEventHub.publish(buildEvent(
                "PARAMETER_SWEEP_COMPLETED",
                "Completed parameter sweep over " + param.getLabel()
                        + " (" + report.getPoints().size() + " points x " + report.getSeeds().size()
                        + " seeds, " + report.getAlgorithms().size() + " algorithm(s))",
                data
        ));

        return response;
    }

    @Override
    public ScenarioSpec buildCurrentCanvasScenario(String name) {
        lock.readLock().lock();
        try {
            String scenarioName = (name == null || name.trim().isEmpty()) ? "live-canvas" : name.trim();
            double maxX = 100.0;
            double maxY = 100.0;

            List<SimulatedParticipantSpec> simParticipants = new ArrayList<>(participantsById.size());
            for (LiveParticipant p : participantsById.values()) {
                maxX = Math.max(maxX, Math.abs(p.getX()) + 10.0);
                maxY = Math.max(maxY, Math.abs(p.getY()) + 10.0);
                simParticipants.add(new SimulatedParticipantSpec(
                        p.getId(),
                        p.getX(),
                        p.getY(),
                        p.getSkills(),
                        p.getReliability(),
                        p.getBidCost(),
                        0,
                        p.available()
                ));
            }

            List<SimulatedTaskSpec> simTasks = new ArrayList<>(tasksById.size());
            for (LiveTask t : tasksById.values()) {
                maxX = Math.max(maxX, Math.abs(t.getX()) + 10.0);
                maxY = Math.max(maxY, Math.abs(t.getY()) + 10.0);
                List<String> validDeps = new ArrayList<>();
                for (String dep : t.getDependencyTaskIds()) {
                    if (tasksById.containsKey(dep) && !t.getId().equals(dep)) {
                        validDeps.add(dep);
                    }
                }
                simTasks.add(new SimulatedTaskSpec(
                        t.getId(),
                        t.getX(),
                        t.getY(),
                        Math.max(1.0, t.getRadius()),
                        t.getRequiredSkills(),
                        t.getMinReliability(),
                        t.getMaxBudget(),
                        validDeps,
                        0,
                        0,
                        t.getTrueValue() != null ? t.getTrueValue() : Double.valueOf(50.0)
                ));
            }

            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("source", "live-canvas");
            metadata.put("activeAlgorithm", kernel.getActiveAlgorithm());

            return new ScenarioSpec(
                    scenarioName,
                    "Live CrowdOS server canvas scenario",
                    42L,
                    1,
                    maxX,
                    maxY,
                    simParticipants,
                    simTasks,
                    metadata
            );
        } finally {
            lock.readLock().unlock();
        }
    }

    // -------------------------------------------------------------------------
    // Package-private helpers for HybridCrowdServiceImpl & AgentChatServiceImpl
    // -------------------------------------------------------------------------

    CrowdKernel getKernel() {
        return kernel;
    }

    AlgorithmCatalog getAlgorithmCatalog() {
        return algorithmCatalog;
    }

    int getStepNumber() {
        lock.readLock().lock();
        try {
            return stepNumber;
        } finally {
            lock.readLock().unlock();
        }
    }

    void resetStepNumber() {
        lock.writeLock().lock();
        try {
            stepNumber = 0;
        } finally {
            lock.writeLock().unlock();
        }
    }

    boolean hasBuiltInDataset(String sampleId) {
        return datasetRegistry.hasBuiltInSample(sampleId);
    }

    SystemSnapshotResponse loadBuiltInDatasetToCanvas(
            String sampleId,
            Integer maxTasks,
            Integer maxParticipants,
            long seed,
            boolean clearExisting) {
        DatasetImportOptions.Builder optBuilder = DatasetImportOptions.builder().seed(seed);
        if (maxTasks != null) {
            optBuilder.maxTasks(maxTasks.intValue());
        }
        if (maxParticipants != null) {
            optBuilder.maxParticipants(maxParticipants.intValue());
        }
        ScenarioSpec scenario = datasetRegistry.loadBuiltInSample(sampleId.trim(), optBuilder.build());
        String formatStr = resolveDatasetFormatString(scenario, null);
        return loadDatasetIntoCanvas(scenario, scenario.getName(), formatStr, seed, clearExisting);
    }

    SystemSnapshotResponse loadScenarioPreset(
            ScenarioSpec scenario,
            SyntheticScenarioGenerator.Preset preset,
            long seed,
            boolean clearExisting) {
        Map<String, Object> extraData = new LinkedHashMap<>();
        extraData.put("preset", preset.name());
        return loadScenarioIntoCanvas(
                scenario,
                preset.name(),
                "PRESET_LOADED",
                "Loaded preset " + preset.name(),
                extraData,
                seed,
                clearExisting
        );
    }

    private SystemSnapshotResponse loadDatasetIntoCanvas(
            ScenarioSpec scenario,
            String datasetId,
            String format,
            long seed,
            boolean clearExisting) {
        Map<String, Object> extraData = new LinkedHashMap<>();
        extraData.put("datasetId", datasetId);
        extraData.put("format", format);
        return loadScenarioIntoCanvas(
                scenario,
                datasetId,
                "DATASET_IMPORTED",
                "Imported dataset " + datasetId + " [" + format + "]",
                extraData,
                seed,
                clearExisting
        );
    }

    private SystemSnapshotResponse loadScenarioIntoCanvas(
            ScenarioSpec scenario,
            String titlePrefix,
            String eventType,
            String summaryPrefix,
            Map<String, Object> extraEventData,
            long seed,
            boolean clearExisting) {
        SystemSnapshotResponse snapshot;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            if (clearExisting) {
                clearLiveStateLocked();
            }

            java.util.Random maliciousRng = new java.util.Random(seed ^ 0x51A7BEEFL);
            List<SimulatedParticipantSpec> pSpecs = scenario.getParticipants();
            int targetMalicious = pSpecs.size() >= 4 ? Math.max(1, (int) Math.round(pSpecs.size() * 0.15)) : 0;
            Set<Integer> maliciousIndices = new HashSet<>();
            if (targetMalicious > 0) {
                List<Integer> idxList = new ArrayList<>(pSpecs.size());
                for (int i = 0; i < pSpecs.size(); i++) {
                    idxList.add(Integer.valueOf(i));
                }
                Collections.shuffle(idxList, maliciousRng);
                for (int i = 0; i < Math.min(targetMalicious, idxList.size()); i++) {
                    maliciousIndices.add(idxList.get(i));
                }
            }

            long now = System.currentTimeMillis();
            int addedParticipants = 0;
            for (int i = 0; i < pSpecs.size(); i++) {
                SimulatedParticipantSpec spec = pSpecs.get(i);
                String pid = resolveNonCollidingParticipantIdLocked(spec.getId());
                boolean isMalicious = maliciousIndices.contains(Integer.valueOf(i));
                int initialCred = LiveParticipant.DEFAULT_INITIAL_CREDIBILITY;
                LiveParticipant lp = new LiveParticipant(
                        pid,
                        "Virtual-" + pid,
                        spec.getX(),
                        spec.getY(),
                        spec.isAvailable()
                                ? Participant.ParticipantStatus.AVAILABLE
                                : Participant.ParticipantStatus.DISABLED,
                        "VIRTUAL",
                        spec.getSkills(),
                        spec.getReliability(),
                        spec.getBidCost(),
                        isMalicious,
                        initialCred,
                        initialCred >= LiveParticipant.TRUSTED_CREDIBILITY_THRESHOLD,
                        0.0,
                        Collections.<String>emptyList(),
                        now
                );
                participantsById.put(pid, lp);
                completedSubmissionsByParticipant.put(pid, Integer.valueOf(0));
                ParticipantPool pPool = getKernelParticipantPool();
                if (pPool != null) {
                    pPool.add(lp);
                } else {
                    kernel.registerParticipant(lp);
                }
                if (qualityFeedbackService != null) {
                    qualityFeedbackService.registerParticipant(pid, lp);
                }
                addedParticipants++;
            }

            Map<String, SimulatedTaskSpec> specByOrigId = new LinkedHashMap<>();
            Map<String, String> origToLiveTaskId = new LinkedHashMap<>();
            for (SimulatedTaskSpec spec : scenario.getTasks()) {
                specByOrigId.put(spec.getId(), spec);
                origToLiveTaskId.put(spec.getId(), resolveNonCollidingTaskIdLocked(spec.getId()));
            }

            List<String> topoOrder = scenario.getTopologicalTaskIds();
            int addedTasks = 0;
            for (String origId : topoOrder) {
                SimulatedTaskSpec spec = specByOrigId.get(origId);
                if (spec == null) {
                    continue;
                }
                String liveId = origToLiveTaskId.get(origId);
                List<String> mappedDeps = new ArrayList<>();
                List<Task> predTasks = new ArrayList<>();
                for (String depOrigId : spec.getDependencyTaskIds()) {
                    String mappedDepId = origToLiveTaskId.get(depOrigId);
                    if (mappedDepId != null && tasksById.containsKey(mappedDepId)) {
                        mappedDeps.add(mappedDepId);
                        predTasks.add(tasksById.get(mappedDepId));
                    }
                }
                Double trueVal = spec.getTrueValue() != null ? spec.getTrueValue() : Double.valueOf(50.0);
                LiveTask liveTask = new LiveTask(
                        liveId,
                        titlePrefix + " " + liveId,
                        scenario.getDescription(),
                        spec.getX(),
                        spec.getY(),
                        spec.getRadius(),
                        "NUMERIC",
                        "READY",
                        spec.getRequiredSkills(),
                        spec.getMinReliability(),
                        spec.getMaxBudget(),
                        DEFAULT_REWARD_POOL,
                        mappedDeps,
                        predTasks,
                        DEFAULT_MIN_SUBMISSIONS,
                        trueVal,
                        now
                );
                tasksById.put(liveId, liveTask);
                submissionsByTask.put(liveId, new ArrayList<TaskSubmission>());
                TaskPool tPool = getKernelTaskPool();
                if (tPool != null) {
                    tPool.add(liveTask);
                } else {
                    kernel.submitTask(liveTask);
                }
                addedTasks++;
            }

            persistLocked();
            snapshot = buildSnapshotLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            if (extraEventData != null) {
                data.putAll(extraEventData);
            }
            data.put("seed", Long.valueOf(seed));
            data.put("tasksAdded", Integer.valueOf(addedTasks));
            data.put("participantsAdded", Integer.valueOf(addedParticipants));
            data.put("clearExisting", Boolean.valueOf(clearExisting));
            events.add(buildEvent(
                    eventType,
                    summaryPrefix + " (" + addedTasks + " tasks, "
                            + addedParticipants + " virtual workers, seed=" + seed + ")",
                    data
            ));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        snapshot.setRecentEvents(sseEventHub.getRecentEvents(50));
        return snapshot;
    }

    List<LiveParticipantView> spawnVirtualWorkersBatch(List<RegisterParticipantRequest> requests) {
        List<LiveParticipantView> created = new ArrayList<>(requests.size());
        List<ServerEventPayload> events = new ArrayList<>();
        int maliciousCount = 0;

        lock.writeLock().lock();
        try {
            long now = System.currentTimeMillis();
            for (RegisterParticipantRequest req : requests) {
                String pid = (req.getId() != null && !req.getId().trim().isEmpty())
                        ? resolveNonCollidingParticipantIdLocked(req.getId().trim())
                        : nextUniqueParticipantIdLocked();
                String name = (req.getName() == null || req.getName().trim().isEmpty())
                        ? ("Virtual-" + pid)
                        : req.getName().trim();
                double x = req.getX() != null ? req.getX().doubleValue() : 50.0;
                double y = req.getY() != null ? req.getY().doubleValue() : 50.0;
                double rel = req.getReliability() != null ? req.getReliability().doubleValue() : 0.85;
                double bid = req.getBidCost() != null ? req.getBidCost().doubleValue() : 10.0;
                boolean malicious = Boolean.TRUE.equals(req.getMalicious());
                if (malicious) {
                    maliciousCount++;
                }
                int initialCred = LiveParticipant.DEFAULT_INITIAL_CREDIBILITY;
                LiveParticipant lp = new LiveParticipant(
                        pid,
                        name,
                        x,
                        y,
                        Participant.ParticipantStatus.AVAILABLE,
                        "VIRTUAL",
                        req.getSkills(),
                        rel,
                        bid,
                        malicious,
                        initialCred,
                        initialCred >= LiveParticipant.TRUSTED_CREDIBILITY_THRESHOLD,
                        0.0,
                        Collections.<String>emptyList(),
                        now
                );
                participantsById.put(pid, lp);
                completedSubmissionsByParticipant.put(pid, Integer.valueOf(0));
                ParticipantPool pPool = getKernelParticipantPool();
                if (pPool != null) {
                    pPool.add(lp);
                } else {
                    kernel.registerParticipant(lp);
                }
                if (qualityFeedbackService != null) {
                    qualityFeedbackService.registerParticipant(pid, lp);
                }
                created.add(lp.toView());
            }
            persistLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("count", Integer.valueOf(created.size()));
            data.put("maliciousCount", Integer.valueOf(maliciousCount));
            events.add(buildEvent(
                    "VIRTUAL_WORKERS_SPAWNED",
                    "Spawned " + created.size() + " virtual worker(s) (" + maliciousCount + " malicious)",
                    data
            ));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return created;
    }

    HybridStepResult executeHybridStep(
            Long requestedSeed,
            boolean autoDispatch,
            boolean autoEvaluate,
            String evaluationMethod) {
        HybridStepResult result;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            stepNumber++;
            int currentStep = stepNumber;
            long effectiveSeed = requestedSeed != null
                    ? requestedSeed.longValue()
                    : (42L + currentStep * 31337L);
            java.util.Random rng = new java.util.Random(effectiveSeed);

            if (autoDispatch) {
                boolean hasReadyTask = false;
                for (LiveTask t : tasksById.values()) {
                    if ("READY".equals(t.getLiveStatus())
                            || ("IN_PROGRESS".equals(t.getLiveStatus())
                            && t.getAssignedParticipantIds().isEmpty())) {
                        hasReadyTask = true;
                        break;
                    }
                }
                if (hasReadyTask) {
                    dispatchLocked(new DispatchRequest(), events);
                }
            }

            int movedWorkers = 0;
            int newSubmissions = 0;
            int dropouts = 0;
            int evaluatedTasks = 0;
            double maxMovePerStep = 25.0;

            for (LiveParticipant worker : participantsById.values()) {
                if (!worker.isVirtual() || worker.getStatus() == Participant.ParticipantStatus.DISABLED) {
                    continue;
                }
                LiveTask activeTask = findNextPendingTaskForWorkerLocked(worker);
                if (activeTask == null) {
                    continue;
                }

                double dist = worker.getLocation().distanceTo(activeTask.getLocation());
                if (dist > 1e-6) {
                    if (dist <= maxMovePerStep) {
                        worker.updateLocation(activeTask.getX(), activeTask.getY());
                    } else {
                        double ratio = maxMovePerStep / dist;
                        double nextX = round4(worker.getX() + (activeTask.getX() - worker.getX()) * ratio);
                        double nextY = round4(worker.getY() + (activeTask.getY() - worker.getY()) * ratio);
                        worker.updateLocation(nextX, nextY);
                    }
                    movedWorkers++;
                }

                double remainingDist = worker.getLocation().distanceTo(activeTask.getLocation());
                double arrivalThreshold = Math.max(20.0, activeTask.getRadius());
                if (remainingDist <= arrivalThreshold) {
                    if (rng.nextDouble() > worker.getReliability()) {
                        dropouts++;
                        continue;
                    }

                    SubmitDataRequest subReq = new SubmitDataRequest();
                    subReq.setParticipantId(worker.getId());
                    subReq.setAutoEvaluate(Boolean.valueOf(autoEvaluate));
                    subReq.setEvaluationMethod(evaluationMethod);

                    if ("CATEGORICAL".equalsIgnoreCase(activeTask.getTaskType())) {
                        subReq.setCategoryValue(worker.isMalicious() ? "ANOMALY" : "NORMAL");
                    } else {
                        double baseTrue = activeTask.getTrueValue() != null
                                ? activeTask.getTrueValue().doubleValue()
                                : 50.0;
                        double reading;
                        if (worker.isMalicious()) {
                            // Deterministic malicious outlier offset in [+30, +45]
                            reading = baseTrue + 30.0 + rng.nextDouble() * 15.0;
                        } else {
                            double jitter = rng.nextGaussian() * 1.0;
                            jitter = Math.max(-2.5, Math.min(2.5, jitter));
                            reading = baseTrue + jitter;
                        }
                        subReq.setNumericValue(Double.valueOf(round4(reading)));
                    }

                    SubmissionAckResponse ack = submitDataLocked(activeTask.getId(), subReq, events);
                    newSubmissions++;
                    if (ack.isAutoEvaluated()) {
                        evaluatedTasks++;
                    }
                }
            }

            if (autoEvaluate) {
                for (LiveTask task : tasksById.values()) {
                    if (!"COMPLETED".equals(task.getLiveStatus())
                            && task.getSubmissionCount() >= task.getMinSubmissions()) {
                        evaluateTaskLocked(task.getId(), evaluationMethod, events);
                        evaluatedTasks++;
                    }
                }
            }

            persistLocked();

            Map<String, Object> stepData = new LinkedHashMap<>();
            stepData.put("stepNumber", Integer.valueOf(currentStep));
            stepData.put("movedWorkers", Integer.valueOf(movedWorkers));
            stepData.put("newSubmissions", Integer.valueOf(newSubmissions));
            stepData.put("dropouts", Integer.valueOf(dropouts));
            stepData.put("evaluatedTasks", Integer.valueOf(evaluatedTasks));
            events.add(buildEvent(
                    "HYBRID_STEP",
                    "Hybrid step #" + currentStep + ": moved=" + movedWorkers
                            + ", submissions=" + newSubmissions
                            + ", dropouts=" + dropouts
                            + ", evaluated=" + evaluatedTasks,
                    stepData
            ));

            result = new HybridStepResult(
                    currentStep,
                    movedWorkers,
                    newSubmissions,
                    dropouts,
                    evaluatedTasks,
                    buildSnapshotLocked()
            );
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        // Ensure returned snapshot reflects recent events including this step
        result.snapshot.setRecentEvents(sseEventHub.getRecentEvents(50));
        return result;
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

    // -------------------------------------------------------------------------
    // Internal state management, recovery, and helpers
    // -------------------------------------------------------------------------

    private void recoverFromDisk() {
        Optional<RuntimeStateStore.PersistedRuntimeState> loadedOpt = stateStore.load();
        if (!loadedOpt.isPresent()) {
            return;
        }
        RuntimeStateStore.PersistedRuntimeState persisted = loadedOpt.get();
        lock.writeLock().lock();
        try {
            clearLiveStateLocked();
            this.taskSequence = persisted.getTaskSequence();
            this.participantSequence = persisted.getParticipantSequence();
            this.stepNumber = persisted.getStepNumber();

            ParticipantPool participantPool = getKernelParticipantPool();
            CredibilityBasedIncentive incentive = extractKernelIncentive();
            for (LiveParticipantView pView : persisted.getParticipants()) {
                if (pView == null || pView.getId() == null || pView.getId().trim().isEmpty()) {
                    continue;
                }
                try {
                    LiveParticipant lp = LiveParticipant.fromView(pView);
                    participantsById.put(lp.getId(), lp);
                    if (participantPool != null) {
                        participantPool.add(lp);
                    }
                    if (qualityFeedbackService != null) {
                        qualityFeedbackService.registerParticipant(lp.getId(), lp);
                    }
                    if (incentive != null && lp.isTrusted()) {
                        incentive.addTrustedParticipant(lp);
                    }
                } catch (RuntimeException ex) {
                    LOGGER.warn("Skipping invalid persisted participant {}: {}", pView.getId(), ex.getMessage());
                }
            }

            Map<String, LiveTaskView> taskViewById = new LinkedHashMap<>();
            for (LiveTaskView tView : persisted.getTasks()) {
                if (tView != null && tView.getId() != null && !tView.getId().trim().isEmpty()) {
                    taskViewById.put(tView.getId().trim(), tView);
                }
            }
            List<String> restoreOrder = computeSafeTopologicalTaskOrder(taskViewById);
            TaskPool taskPool = getKernelTaskPool();
            for (String tid : restoreOrder) {
                LiveTaskView tView = taskViewById.get(tid);
                if (tView == null) {
                    continue;
                }
                try {
                    List<Task> preds = new ArrayList<>();
                    for (String depId : tView.getDependencyTaskIds()) {
                        LiveTask predTask = tasksById.get(depId);
                        if (predTask != null) {
                            preds.add(predTask);
                        }
                    }
                    LiveTask lt = new LiveTask(
                            tView.getId(),
                            tView.getTitle(),
                            tView.getDescription(),
                            tView.getX(),
                            tView.getY(),
                            tView.getRadius() > 0.0 ? tView.getRadius() : DEFAULT_TASK_RADIUS,
                            tView.getTaskType(),
                            tView.getStatus(),
                            tView.getRequiredSkills(),
                            tView.getMinReliability(),
                            tView.getMaxBudget(),
                            tView.getRewardPool(),
                            tView.getDependencyTaskIds(),
                            preds,
                            tView.getMinSubmissions() > 0 ? tView.getMinSubmissions() : DEFAULT_MIN_SUBMISSIONS,
                            tView.getTrueValue(),
                            tView.getCreatedAt()
                    );
                    lt.setAssignedParticipantIds(tView.getAssignedParticipantIds());
                    lt.setSubmissionCount(tView.getSubmissionCount());
                    lt.setQualityReport(tView.getQualityReport());
                    lt.setRewardAllocations(tView.getRewardAllocations());

                    tasksById.put(lt.getId(), lt);
                    submissionsByTask.put(lt.getId(), new ArrayList<TaskSubmission>());
                    if (taskPool != null) {
                        taskPool.add(lt);
                    }
                } catch (RuntimeException ex) {
                    LOGGER.warn("Skipping invalid persisted task {}: {}", tid, ex.getMessage());
                }
            }

            for (AssignmentEdge edge : persisted.getAssignments()) {
                if (edge != null && edge.getTaskId() != null && edge.getParticipantId() != null) {
                    assignments.add(new AssignmentEdge(
                            edge.getTaskId(),
                            edge.getParticipantId(),
                            edge.getDistance(),
                            edge.getPayment()
                    ));
                }
            }

            for (TaskSubmission sub : persisted.getSubmissions()) {
                if (sub != null && sub.getTaskId() != null && sub.getParticipantId() != null) {
                    List<TaskSubmission> bucket = submissionsByTask.get(sub.getTaskId());
                    if (bucket == null) {
                        bucket = new ArrayList<>();
                        submissionsByTask.put(sub.getTaskId(), bucket);
                    }
                    bucket.add(copySubmission(sub));
                }
            }
            for (Map.Entry<String, List<TaskSubmission>> entry : submissionsByTask.entrySet()) {
                LiveTask lt = tasksById.get(entry.getKey());
                if (lt != null) {
                    lt.setSubmissionCount(entry.getValue().size());
                }
                if (!entry.getValue().isEmpty()) {
                    syncTaskSubmissionsToRepo(entry.getKey(), entry.getValue());
                }
            }

            completedSubmissionsByParticipant.putAll(persisted.getCompletedSubmissionsByParticipant());
            if (completedSubmissionsByParticipant.isEmpty()) {
                for (List<TaskSubmission> bucket : submissionsByTask.values()) {
                    for (TaskSubmission sub : bucket) {
                        Integer prev = completedSubmissionsByParticipant.get(sub.getParticipantId());
                        completedSubmissionsByParticipant.put(
                                sub.getParticipantId(),
                                Integer.valueOf(prev == null ? 1 : prev.intValue() + 1)
                        );
                    }
                }
            }

            String savedAlgo = persisted.getActiveAlgorithm();
            if (savedAlgo != null && !savedAlgo.trim().isEmpty()
                    && kernel.getRegisteredAlgorithms().contains(savedAlgo.trim())) {
                kernel.algoSelect(savedAlgo.trim());
            }

            LOGGER.info(
                    "Recovered CrowdOS runtime state: {} tasks, {} participants, {} assignments, activeAlgorithm={}",
                    tasksById.size(),
                    participantsById.size(),
                    assignments.size(),
                    kernel.getActiveAlgorithm()
            );
        } finally {
            lock.writeLock().unlock();
        }
    }

    private void persistLocked() {
        if (!stateStore.isEnabled()) {
            return;
        }
        RuntimeStateStore.PersistedRuntimeState state = new RuntimeStateStore.PersistedRuntimeState();
        state.setActiveAlgorithm(kernel.getActiveAlgorithm());
        state.setStepNumber(stepNumber);
        state.setTaskSequence(taskSequence);
        state.setParticipantSequence(participantSequence);

        List<LiveTaskView> taskViews = new ArrayList<>(tasksById.size());
        for (LiveTask task : tasksById.values()) {
            taskViews.add(task.toView());
        }
        state.setTasks(taskViews);

        List<LiveParticipantView> participantViews = new ArrayList<>(participantsById.size());
        for (LiveParticipant participant : participantsById.values()) {
            participantViews.add(participant.toView());
        }
        state.setParticipants(participantViews);

        List<AssignmentEdge> edgeCopies = new ArrayList<>(assignments.size());
        for (AssignmentEdge edge : assignments) {
            edgeCopies.add(new AssignmentEdge(
                    edge.getTaskId(),
                    edge.getParticipantId(),
                    edge.getDistance(),
                    edge.getPayment()
            ));
        }
        state.setAssignments(edgeCopies);

        List<TaskSubmission> allSubs = new ArrayList<>();
        for (List<TaskSubmission> bucket : submissionsByTask.values()) {
            for (TaskSubmission sub : bucket) {
                allSubs.add(copySubmission(sub));
            }
        }
        state.setSubmissions(allSubs);
        state.setCompletedSubmissionsByParticipant(new LinkedHashMap<>(completedSubmissionsByParticipant));

        stateStore.save(state);
    }

    private void clearLiveStateLocked() {
        Set<String> oldTaskIds = new LinkedHashSet<>(tasksById.keySet());
        Set<String> oldParticipantIds = new LinkedHashSet<>(participantsById.keySet());

        tasksById.clear();
        participantsById.clear();
        assignments.clear();
        submissionsByTask.clear();
        completedSubmissionsByParticipant.clear();
        taskSequence = 0L;
        participantSequence = 0L;
        stepNumber = 0;

        TaskPool taskPool = getKernelTaskPool();
        if (taskPool != null) {
            taskPool.clear();
        }
        ParticipantPool participantPool = getKernelParticipantPool();
        if (participantPool != null) {
            participantPool.clear();
        }

        if (qualityFeedbackService != null) {
            for (String pid : oldParticipantIds) {
                qualityFeedbackService.unregisterParticipant(pid);
            }
        }

        SubmissionRepository repo = getSubmissionRepository();
        if (repo instanceof InMemorySubmissionRepository) {
            ((InMemorySubmissionRepository) repo).clear();
        } else if (repo != null) {
            for (String tid : oldTaskIds) {
                repo.deleteByTaskId(tid);
            }
        }
    }

    private SystemHealthResponse buildHealthLocked() {
        SystemHealthResponse health = new SystemHealthResponse();
        health.setStatus("UP");
        health.setVersion(SERVER_VERSION);
        health.setActiveAlgorithm(kernel.getActiveAlgorithm());
        health.setRegisteredAlgorithmCount(kernel.getRegisteredAlgorithms().size());

        int totalTasks = tasksById.size();
        int completedTasks = 0;
        for (LiveTask task : tasksById.values()) {
            if ("COMPLETED".equals(task.getLiveStatus())) {
                completedTasks++;
            }
        }
        health.setTotalTasks(totalTasks);
        health.setCompletedTasks(completedTasks);
        health.setActiveTasks(totalTasks - completedTasks);

        int totalParticipants = participantsById.size();
        int onlineParticipants = 0;
        int humanParticipants = 0;
        int virtualParticipants = 0;
        for (LiveParticipant p : participantsById.values()) {
            if (p.getStatus() != Participant.ParticipantStatus.DISABLED) {
                onlineParticipants++;
            }
            if (p.isVirtual()) {
                virtualParticipants++;
            } else {
                humanParticipants++;
            }
        }
        health.setTotalParticipants(totalParticipants);
        health.setOnlineParticipants(onlineParticipants);
        health.setHumanParticipants(humanParticipants);
        health.setVirtualParticipants(virtualParticipants);

        String storageType = (properties != null && properties.getStorageType() != null)
                ? properties.getStorageType().name()
                : (stateStore.isEnabled() ? "JSON" : "MEMORY");
        health.setStorageType(storageType);
        health.setStorageDir(stateStore.isEnabled()
                ? stateStore.getStorageDirString()
                : (properties != null ? properties.getStorageDir() : ""));
        health.setSseSubscribers(sseEventHub.getSubscriberCount());
        health.setUptimeMillis(Math.max(0L, System.currentTimeMillis() - startedAtMillis));
        return health;
    }

    private SystemSnapshotResponse buildSnapshotLocked() {
        SystemSnapshotResponse snapshot = new SystemSnapshotResponse();
        snapshot.setHealth(buildHealthLocked());

        List<LiveTaskView> taskViews = new ArrayList<>(tasksById.size());
        for (LiveTask task : tasksById.values()) {
            taskViews.add(task.toView());
        }
        snapshot.setTasks(taskViews);

        List<LiveParticipantView> participantViews = new ArrayList<>(participantsById.size());
        List<LeaderboardEntry> leaderboard = new ArrayList<>(participantsById.size());
        for (LiveParticipant p : participantsById.values()) {
            participantViews.add(p.toView());
            Integer completed = completedSubmissionsByParticipant.get(p.getId());
            leaderboard.add(new LeaderboardEntry(
                    p.getId(),
                    p.getName(),
                    p.getKind(),
                    p.getCredibility(),
                    p.isTrusted(),
                    round4(p.getTotalRewards()),
                    completed == null ? 0 : completed.intValue()
            ));
        }

        Collections.sort(leaderboard, new Comparator<LeaderboardEntry>() {
            @Override
            public int compare(LeaderboardEntry a, LeaderboardEntry b) {
                int cmp = Integer.compare(b.getCredibility(), a.getCredibility());
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Double.compare(b.getTotalRewards(), a.getTotalRewards());
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(b.getCompletedSubmissions(), a.getCompletedSubmissions());
                if (cmp != 0) {
                    return cmp;
                }
                return a.getParticipantId().compareTo(b.getParticipantId());
            }
        });

        snapshot.setParticipants(participantViews);

        List<AssignmentEdge> edgeCopies = new ArrayList<>(assignments.size());
        for (AssignmentEdge edge : assignments) {
            edgeCopies.add(new AssignmentEdge(
                    edge.getTaskId(),
                    edge.getParticipantId(),
                    edge.getDistance(),
                    edge.getPayment()
            ));
        }
        snapshot.setAssignments(edgeCopies);
        snapshot.setLeaderboard(leaderboard);
        snapshot.setRecentEvents(sseEventHub.getRecentEvents(50));
        return snapshot;
    }

    private LiveTask findNextPendingTaskForWorkerLocked(LiveParticipant worker) {
        for (String taskId : worker.getAssignedTaskIds()) {
            LiveTask task = tasksById.get(taskId);
            if (task == null || "COMPLETED".equals(task.getLiveStatus())) {
                continue;
            }
            if (!hasParticipantSubmittedLocked(task.getId(), worker.getId())) {
                return task;
            }
        }
        return null;
    }

    private boolean hasParticipantSubmittedLocked(String taskId, String participantId) {
        List<TaskSubmission> list = submissionsByTask.get(taskId);
        if (list == null || list.isEmpty()) {
            return false;
        }
        for (TaskSubmission sub : list) {
            if (participantId.equals(sub.getParticipantId())) {
                return true;
            }
        }
        return false;
    }

    private LiveTask requireTaskLocked(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            throw new NoSuchElementException("Task not found: " + taskId);
        }
        LiveTask task = tasksById.get(taskId.trim());
        if (task == null) {
            throw new NoSuchElementException("Task not found: " + taskId);
        }
        return task;
    }

    private LiveParticipant requireParticipantLocked(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            throw new NoSuchElementException("Participant not found: " + participantId);
        }
        LiveParticipant participant = participantsById.get(participantId.trim());
        if (participant == null) {
            throw new NoSuchElementException("Participant not found: " + participantId);
        }
        return participant;
    }

    private String resolveRegisteredAlgorithmLocked(String name) {
        String trimmed = name.trim();
        Set<String> registered = kernel.getRegisteredAlgorithms();
        if (registered.contains(trimmed) || (algorithmCatalog != null && algorithmCatalog.contains(trimmed))) {
            return trimmed;
        }
        for (String candidate : registered) {
            if (candidate.equalsIgnoreCase(trimmed)) {
                return candidate;
            }
        }
        throw new IllegalArgumentException(
                "Unknown algorithm '" + name + "'. Registered algorithms: " + registered
        );
    }

    private AlgoFactory getAlgoFactoryLocked(String name) {
        SystemResourceCollection col = kernel.getSystemResourceCollection();
        if (col == null) {
            return null;
        }
        SystemResourceHandler<AlgoFactory> handler = col.getResourceHandler(AlgoContainer.class, name);
        return handler == null ? null : handler.getResource();
    }

    private List<Task> resolvePredecessorsLocked(List<String> depIds, String selfTaskId) {
        if (depIds == null || depIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<Task> predecessors = new ArrayList<>(depIds.size());
        for (String depId : depIds) {
            if (selfTaskId.equals(depId)) {
                throw new IllegalArgumentException("Task cannot depend on itself: " + selfTaskId);
            }
            LiveTask depTask = tasksById.get(depId);
            if (depTask == null) {
                throw new IllegalArgumentException("Unknown dependency task: " + depId);
            }
            predecessors.add(depTask);
        }
        return predecessors;
    }

    private Map<String, Double> mapAuctionPayments(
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

    private String nextUniqueTaskIdLocked() {
        String candidate;
        do {
            taskSequence++;
            candidate = "T-" + taskSequence;
        } while (tasksById.containsKey(candidate));
        return candidate;
    }

    private String nextUniqueParticipantIdLocked() {
        String candidate;
        do {
            participantSequence++;
            candidate = "W-" + participantSequence;
        } while (participantsById.containsKey(candidate));
        return candidate;
    }

    private String resolveNonCollidingTaskIdLocked(String preferred) {
        if (preferred != null && !preferred.trim().isEmpty() && !tasksById.containsKey(preferred.trim())) {
            return preferred.trim();
        }
        return nextUniqueTaskIdLocked();
    }

    private String resolveNonCollidingParticipantIdLocked(String preferred) {
        if (preferred != null && !preferred.trim().isEmpty() && !participantsById.containsKey(preferred.trim())) {
            return preferred.trim();
        }
        return nextUniqueParticipantIdLocked();
    }

    private TaskPool getKernelTaskPool() {
        SystemResourceCollection col = kernel.getSystemResourceCollection();
        if (col == null) {
            return null;
        }
        SystemResourceHandler<TaskPool> handler = col.getResourceHandler(TaskPool.class);
        return handler == null ? null : handler.getResource();
    }

    private ParticipantPool getKernelParticipantPool() {
        SystemResourceCollection col = kernel.getSystemResourceCollection();
        if (col == null) {
            return null;
        }
        SystemResourceHandler<ParticipantPool> handler = col.getResourceHandler(ParticipantPool.class);
        return handler == null ? null : handler.getResource();
    }

    private CredibilityBasedIncentive extractKernelIncentive() {
        SystemResourceCollection col = kernel.getSystemResourceCollection();
        if (col == null) {
            return null;
        }
        SystemResourceHandler<CredibilityBasedIncentive> handler =
                col.getResourceHandler(CredibilityBasedIncentiveImpl.class);
        return handler == null ? null : handler.getResource();
    }

    private SubmissionRepository getSubmissionRepository() {
        return qualityFeedbackService == null ? null : qualityFeedbackService.getSubmissionRepository();
    }

    private void syncTaskSubmissionsToRepo(String taskId, List<TaskSubmission> submissions) {
        SubmissionRepository repo = getSubmissionRepository();
        if (repo == null) {
            return;
        }
        repo.deleteByTaskId(taskId);
        for (TaskSubmission sub : submissions) {
            repo.save(sub);
        }
    }

    private void deleteSubmissionsFromRepo(String taskId) {
        SubmissionRepository repo = getSubmissionRepository();
        if (repo != null) {
            repo.deleteByTaskId(taskId);
        }
    }

    private boolean isHubSubscribedToKernelBus() {
        if (sseEventHub instanceof SseEventHubImpl) {
            return ((SseEventHubImpl) sseEventHub).isSubscribedTo(kernel.getEventBus());
        }
        return false;
    }

    private void publishEvents(List<ServerEventPayload> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        for (ServerEventPayload event : events) {
            sseEventHub.publish(event);
        }
    }

    static ServerEventPayload buildEvent(String type, String summary, Map<String, Object> data) {
        return new ServerEventPayload(null, type, System.currentTimeMillis(), summary, data);
    }

    static String normalizeEvaluationMethod(String rawMethod) {
        if (rawMethod == null || rawMethod.trim().isEmpty()) {
            return "truth-discovery";
        }
        String key = rawMethod.trim().toLowerCase(Locale.ROOT).replace('_', '-');
        if ("truth-discovery".equals(key)
                || "truthdiscovery".equals(key)
                || "crh".equals(key)
                || "weighted".equals(key)
                || "weighted-truth-discovery".equals(key)
                || "tro".equals(key)) {
            return "truth-discovery";
        }
        if ("outlier-mean".equals(key)
                || "outliermean".equals(key)
                || "mad".equals(key)
                || "iqr".equals(key)
                || "filtered-mean".equals(key)) {
            return "outlier-mean";
        }
        if ("majority".equals(key)
                || "majority-voting".equals(key)
                || "vote".equals(key)
                || "voting".equals(key)) {
            return "majority";
        }
        return key;
    }

    static SyntheticScenarioGenerator.Preset parsePreset(String rawPreset) {
        if (rawPreset == null || rawPreset.trim().isEmpty()) {
            return SyntheticScenarioGenerator.Preset.CAMPUS_MCS;
        }
        String normalized = rawPreset.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if ("CAMPUS".equals(normalized) || "CAMPUS_MCS".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.CAMPUS_MCS;
        }
        if ("MULTISKILL".equals(normalized) || "MULTI_SKILL".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.MULTI_SKILL;
        }
        if ("DAG".equals(normalized) || "DAG_WORKFLOW".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.DAG_WORKFLOW;
        }
        if ("ROBUST".equals(normalized) || "ROBUST_STRESS".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.ROBUST_STRESS;
        }
        if ("HOTSPOTS".equals(normalized) || "CLUSTERED_HOTSPOTS".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.CLUSTERED_HOTSPOTS;
        }
        try {
            return SyntheticScenarioGenerator.Preset.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Unknown scenario preset '" + rawPreset
                            + "'. Valid presets: CAMPUS_MCS, MULTI_SKILL, DAG_WORKFLOW, ROBUST_STRESS, CLUSTERED_HOTSPOTS"
            );
        }
    }

    private static List<String> computeSafeTopologicalTaskOrder(Map<String, LiveTaskView> taskById) {
        Map<String, Integer> inDegree = new LinkedHashMap<>();
        Map<String, List<String>> dependents = new LinkedHashMap<>();
        for (String id : taskById.keySet()) {
            inDegree.put(id, Integer.valueOf(0));
            dependents.put(id, new ArrayList<String>());
        }
        for (LiveTaskView view : taskById.values()) {
            Set<String> seen = new LinkedHashSet<>();
            for (String depId : view.getDependencyTaskIds()) {
                if (taskById.containsKey(depId) && !view.getId().equals(depId) && seen.add(depId)) {
                    dependents.get(depId).add(view.getId());
                    inDegree.put(view.getId(), Integer.valueOf(inDegree.get(view.getId()).intValue() + 1));
                }
            }
        }
        List<String> queue = new ArrayList<>();
        for (Map.Entry<String, Integer> e : inDegree.entrySet()) {
            if (e.getValue().intValue() == 0) {
                queue.add(e.getKey());
            }
        }
        List<String> order = new ArrayList<>(taskById.size());
        int idx = 0;
        while (idx < queue.size()) {
            String cur = queue.get(idx++);
            order.add(cur);
            for (String next : dependents.get(cur)) {
                int deg = inDegree.get(next).intValue() - 1;
                inDegree.put(next, Integer.valueOf(deg));
                if (deg == 0) {
                    queue.add(next);
                }
            }
        }
        // Append any cyclic leftovers gracefully
        if (order.size() < taskById.size()) {
            Set<String> added = new HashSet<>(order);
            for (String id : taskById.keySet()) {
                if (!added.contains(id)) {
                    order.add(id);
                }
            }
        }
        return order;
    }

    private static List<String> sanitizeIds(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> cleaned = new LinkedHashSet<>();
        for (String s : raw) {
            if (s != null && !s.trim().isEmpty()) {
                cleaned.add(s.trim());
            }
        }
        return new ArrayList<>(cleaned);
    }

    private static TaskSubmission copySubmission(TaskSubmission sub) {
        return new TaskSubmission(
                sub.getTaskId(),
                sub.getParticipantId(),
                sub.getNumericValue(),
                sub.getCategoryValue(),
                sub.getPayload(),
                sub.getTimestamp()
        );
    }

    static double round4(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        return Math.round(value * 10000.0) / 10000.0;
    }

    private static List<String> sanitizeRequestedAlgorithms(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> cleaned = new LinkedHashSet<>();
        for (String name : raw) {
            if (name == null || name.trim().isEmpty()) {
                continue;
            }
            String trimmed = name.trim();
            if ("all".equalsIgnoreCase(trimmed)) {
                return Collections.emptyList();
            }
            cleaned.add(trimmed);
        }
        return new ArrayList<>(cleaned);
    }

    private static List<String> sanitizeRequestedAlgorithmsAllowAll(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> cleaned = new LinkedHashSet<>();
        for (String name : raw) {
            if (name == null || name.trim().isEmpty()) {
                continue;
            }
            cleaned.add(name.trim());
        }
        return new ArrayList<>(cleaned);
    }

    private static AggregatedBenchmarkReport wrapSingleSeedReport(BenchmarkReport report) {
        List<Long> seeds = Collections.singletonList(Long.valueOf(report.getSeed()));
        List<AggregatedAlgorithmMetrics> aggregated = new ArrayList<>(report.getResults().size());
        for (SimulationResult res : report.getResults()) {
            aggregated.add(AggregatedAlgorithmMetrics.fromRuns(
                    res.getAlgorithmName(),
                    res.getPaperVenue(),
                    Collections.singletonList(res)
            ));
        }
        return new AggregatedBenchmarkReport(
                report.getScenarioName(),
                report.getScenarioDescription(),
                seeds,
                report.getTimeSlots(),
                report.getParticipantCount(),
                report.getTaskCount(),
                report.isReliabilitySimulationEnabled(),
                report.isNoiseInjectionEnabled(),
                report.getGeneratedAt(),
                aggregated,
                report.getResults()
        );
    }

    private static List<SimulationResult> toMeanSimulationResults(AggregatedBenchmarkReport aggReport) {
        List<AggregatedAlgorithmMetrics> rows = aggReport.getAggregatedResults();
        List<SimulationResult> results = new ArrayList<>(rows.size());
        int totalTasks = aggReport.getTaskCount();
        for (AggregatedAlgorithmMetrics m : rows) {
            double assignRate = m.getAssignmentRate() != null ? m.getAssignmentRate().getMean() : 0.0;
            double completeRate = m.getCompletionRate() != null ? m.getCompletionRate().getMean() : 0.0;
            int assignedTasks = (int) Math.round(assignRate * totalTasks);
            int completedTasks = (int) Math.round(completeRate * totalTasks);
            double totalDist = m.getTotalTravelDistance() != null ? m.getTotalTravelDistance().getMean() : 0.0;
            double avgDist = m.getAvgTravelDistance() != null ? m.getAvgTravelDistance().getMean() : 0.0;
            double totalCost = m.getTotalCost() != null ? m.getTotalCost().getMean() : 0.0;
            double runtime = m.getRuntimeMillis() != null ? m.getRuntimeMillis().getMean() : 0.0;
            double stdDev = m.getWorkloadStdDev() != null ? m.getWorkloadStdDev().getMean() : 0.0;
            double gini = m.getWorkloadGini() != null ? m.getWorkloadGini().getMean() : 0.0;
            Double truthMae = m.getTruthMae() != null ? Double.valueOf(m.getTruthMae().getMean()) : null;
            results.add(new SimulationResult(
                    m.getAlgorithmName(),
                    m.getPaperVenue(),
                    totalTasks,
                    assignedTasks,
                    completedTasks,
                    assignRate,
                    completeRate,
                    totalDist,
                    avgDist,
                    totalCost,
                    runtime,
                    stdDev,
                    gini,
                    truthMae
            ));
        }
        return results;
    }

    private static List<String> extractAlgorithmNames(List<AggregatedAlgorithmMetrics> rows) {
        List<String> names = new ArrayList<>(rows.size());
        for (AggregatedAlgorithmMetrics m : rows) {
            if (m != null && m.getAlgorithmName() != null) {
                names.add(m.getAlgorithmName());
            }
        }
        return names;
    }

    private static String resolveDatasetFormatString(ScenarioSpec scenario, DatasetFormat fallback) {
        if (scenario != null && scenario.getMetadata() != null) {
            Object raw = scenario.getMetadata().get("datasetFormat");
            if (raw != null && !raw.toString().trim().isEmpty()) {
                return raw.toString().trim();
            }
        }
        return fallback != null ? fallback.name() : "";
    }

    private static List<Double> defaultSweepValues(SweepParameter parameter) {
        switch (parameter) {
            case PARTICIPANT_COUNT:
                return Arrays.asList(Double.valueOf(10.0), Double.valueOf(20.0), Double.valueOf(30.0), Double.valueOf(40.0));
            case TASK_COUNT:
                return Arrays.asList(Double.valueOf(8.0), Double.valueOf(14.0), Double.valueOf(20.0), Double.valueOf(26.0));
            case MALICIOUS_RATIO:
                return Arrays.asList(Double.valueOf(0.0), Double.valueOf(0.1), Double.valueOf(0.2), Double.valueOf(0.3), Double.valueOf(0.4));
            case RELIABILITY_FLOOR:
                return Arrays.asList(Double.valueOf(0.3), Double.valueOf(0.5), Double.valueOf(0.7), Double.valueOf(0.9));
            case BUDGET_SCALE:
                return Arrays.asList(Double.valueOf(0.6), Double.valueOf(0.8), Double.valueOf(1.0), Double.valueOf(1.3), Double.valueOf(1.6));
            case TIME_SLOTS:
                return Arrays.asList(Double.valueOf(1.0), Double.valueOf(2.0), Double.valueOf(3.0), Double.valueOf(4.0));
            default:
                return Arrays.asList(Double.valueOf(10.0), Double.valueOf(20.0), Double.valueOf(30.0));
        }
    }
}
