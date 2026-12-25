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

import cn.crowdos.aaas.algorithms.incentive.IncentiveEvaluator;
import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.dataservice.feedback.QualityFeedbackService;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.repository.InMemorySubmissionRepository;
import cn.crowdos.dataservice.repository.SubmissionRepository;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentiveImpl;
import cn.crowdos.kernel.algorithms.AlgoFactory;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.constraint.PrivacyLocationConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.kernel.system.SystemResourceHandler;
import cn.crowdos.kernel.system.resource.AlgoContainer;
import cn.crowdos.kernel.system.resource.ParticipantPool;
import cn.crowdos.kernel.system.resource.TaskPool;
import cn.crowdos.server.config.CrowdOSAuthProperties;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.LeaderboardEntry;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SubmissionReviewStatus;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.service.FieldDeploymentService;
import cn.crowdos.server.service.FormTemplateService;
import cn.crowdos.server.service.GeoUtils;
import cn.crowdos.server.service.LiveParticipant;
import cn.crowdos.server.service.LiveTask;
import cn.crowdos.server.service.RuntimeStateStore;
import cn.crowdos.server.service.SseEventHub;
import cn.crowdos.server.service.SseEventHubImpl;
import cn.crowdos.server.service.VlmVisualReviewService;
import cn.crowdos.server.service.WebhookService;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.starter.CrowdOSProperties;
import org.springframework.core.env.Environment;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;

/**
 * Shared thread-safe runtime state, service references, view mappers, event publishing,
 * and low-level kernel/repository helpers for {@code cn.crowdos.server.service.domain} collaborators.
 */
public class LiveRuntimeContext {

    public static final String SERVER_VERSION = "1.8.3";
    public static final double DEFAULT_TASK_RADIUS = 60.0;
    public static final double DEFAULT_REWARD_POOL = 100.0;
    public static final int DEFAULT_MIN_SUBMISSIONS = 3;
    public static final int CREDIBILITY_INLIER_DELTA = 5;
    public static final int CREDIBILITY_OUTLIER_DELTA = -10;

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
    private final FieldDeploymentService fieldDeploymentService;

    private FormTemplateService formTemplateService;
    private CrowdOSAuthProperties authProperties;
    private Environment environment;
    private VlmVisualReviewService vlmVisualReviewService;
    private WebhookService webhookService;

    private final BiConsumer<LiveParticipant, Coordinate> locationInternalSetter;
    private final BooleanSupplier hubSubscribedToKernelBusSupplier;
    private final BiFunction<Double, Double, double[]> gpsToCampusCanvasMapper;
    private Runnable persistLockedTrigger;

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
    private boolean privacyEnabled = false;
    private double privacyEpsilon = 0.5;
    private long privacySeed = 42L;
    private CampaignSummary activeCampaign;
    private final IncentiveEvaluator incentiveEvaluator = new IncentiveEvaluator();

    public LiveRuntimeContext(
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
            FieldDeploymentService fieldDeploymentService,
            BiConsumer<LiveParticipant, Coordinate> locationInternalSetter,
            BooleanSupplier hubSubscribedToKernelBusSupplier,
            BiFunction<Double, Double, double[]> gpsToCampusCanvasMapper) {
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
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((Path) null);
        this.properties = properties;
        this.fieldDeploymentService = fieldDeploymentService;
        this.locationInternalSetter = locationInternalSetter;
        this.hubSubscribedToKernelBusSupplier = hubSubscribedToKernelBusSupplier;
        this.gpsToCampusCanvasMapper = gpsToCampusCanvasMapper;
    }

    public CrowdKernel getKernel() {
        return kernel;
    }

    public AlgorithmCatalog getAlgorithmCatalog() {
        return algorithmCatalog;
    }

    public QualityEvaluatorRegistry getEvaluatorRegistry() {
        return evaluatorRegistry;
    }

    public QualityFeedbackService getQualityFeedbackService() {
        return qualityFeedbackService;
    }

    public SensorPipelineService getSensorPipelineService() {
        return sensorPipelineService;
    }

    public BenchmarkRunner getBenchmarkRunner() {
        return benchmarkRunner;
    }

    public DatasetRegistry getDatasetRegistry() {
        return datasetRegistry;
    }

    public SseEventHub getSseEventHub() {
        return sseEventHub;
    }

    public RuntimeStateStore getStateStore() {
        return stateStore;
    }

    public CrowdOSProperties getProperties() {
        return properties;
    }

    public FieldDeploymentService getFieldDeploymentService() {
        return fieldDeploymentService;
    }

    public FormTemplateService getFormTemplateService() {
        return formTemplateService;
    }

    public void setFormTemplateService(FormTemplateService formTemplateService) {
        this.formTemplateService = formTemplateService;
    }

    public CrowdOSAuthProperties getAuthProperties() {
        return authProperties;
    }

    public void setAuthProperties(CrowdOSAuthProperties authProperties) {
        this.authProperties = authProperties;
    }

    public Environment getEnvironment() {
        return environment;
    }

    public void setEnvironment(Environment environment) {
        this.environment = environment;
    }

    public VlmVisualReviewService getVlmVisualReviewService() {
        return vlmVisualReviewService;
    }

    public void setVlmVisualReviewService(VlmVisualReviewService vlmVisualReviewService) {
        this.vlmVisualReviewService = vlmVisualReviewService;
    }

    public WebhookService getWebhookService() {
        return webhookService;
    }

    public void setWebhookService(WebhookService webhookService) {
        this.webhookService = webhookService;
    }

    public void setPersistLockedTrigger(Runnable persistLockedTrigger) {
        this.persistLockedTrigger = persistLockedTrigger;
    }

    public ReentrantReadWriteLock getLock() {
        return lock;
    }

    public long getStartedAtMillis() {
        return startedAtMillis;
    }

    public Map<String, LiveTask> getTasksById() {
        return tasksById;
    }

    public Map<String, LiveParticipant> getParticipantsById() {
        return participantsById;
    }

    public List<AssignmentEdge> getAssignments() {
        return assignments;
    }

    public Map<String, List<TaskSubmission>> getSubmissionsByTask() {
        return submissionsByTask;
    }

    public Map<String, Integer> getCompletedSubmissionsByParticipant() {
        return completedSubmissionsByParticipant;
    }

    public long getTaskSequence() {
        return taskSequence;
    }

    public void setTaskSequence(long taskSequence) {
        this.taskSequence = taskSequence;
    }

    public long getParticipantSequence() {
        return participantSequence;
    }

    public void setParticipantSequence(long participantSequence) {
        this.participantSequence = participantSequence;
    }

    public int getStepNumber() {
        return stepNumber;
    }

    public void setStepNumber(int stepNumber) {
        this.stepNumber = stepNumber;
    }

    public int incrementAndGetStepNumber() {
        this.stepNumber++;
        return this.stepNumber;
    }

    public boolean isPrivacyEnabled() {
        return privacyEnabled;
    }

    public void setPrivacyEnabled(boolean privacyEnabled) {
        this.privacyEnabled = privacyEnabled;
    }

    public double getPrivacyEpsilon() {
        return privacyEpsilon;
    }

    public void setPrivacyEpsilon(double privacyEpsilon) {
        this.privacyEpsilon = privacyEpsilon;
    }

    public long getPrivacySeed() {
        return privacySeed;
    }

    public void setPrivacySeed(long privacySeed) {
        this.privacySeed = privacySeed;
    }

    public CampaignSummary getActiveCampaign() {
        return activeCampaign;
    }

    public void setActiveCampaign(CampaignSummary activeCampaign) {
        this.activeCampaign = activeCampaign;
    }

    public IncentiveEvaluator getIncentiveEvaluator() {
        return incentiveEvaluator;
    }

    public void setParticipantLocationInternal(LiveParticipant participant, Coordinate coordinate) {
        if (locationInternalSetter != null) {
            locationInternalSetter.accept(participant, coordinate);
        } else if (participant != null && coordinate != null) {
            participant.updateLocation(coordinate.getLongitude(), coordinate.getLatitude());
        }
    }

    public boolean isHubSubscribedToKernelBus() {
        return hubSubscribedToKernelBusSupplier != null && hubSubscribedToKernelBusSupplier.getAsBoolean();
    }

    public double[] mapGpsToCampusCanvas(double lat, double lng) {
        return gpsToCampusCanvasMapper == null
                ? null
                : gpsToCampusCanvasMapper.apply(Double.valueOf(lat), Double.valueOf(lng));
    }

    public void persistLocked() {
        if (persistLockedTrigger != null) {
            persistLockedTrigger.run();
        }
    }

    public void clearLiveStateLocked() {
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
        privacyEnabled = false;
        privacyEpsilon = 0.5;
        privacySeed = 42L;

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

    public SystemHealthResponse buildHealthLocked() {
        SystemHealthResponse health = new SystemHealthResponse();
        health.setStatus("UP");
        health.setVersion(SERVER_VERSION);
        health.setActiveAlgorithm(kernel.getActiveAlgorithm());
        health.setRegisteredAlgorithmCount(kernel.getRegisteredAlgorithms().size());

        int totalTasks = 0;
        int completedTasks = 0;
        int closedTasks = 0;
        for (LiveTask task : tasksById.values()) {
            if (task.isDeleted()) {
                continue;
            }
            totalTasks++;
            if ("COMPLETED".equals(task.getLiveStatus())) {
                completedTasks++;
            } else if ("CLOSED".equals(task.getLiveStatus())) {
                closedTasks++;
            }
        }
        health.setTotalTasks(totalTasks);
        health.setCompletedTasks(completedTasks);
        health.setActiveTasks(Math.max(0, totalTasks - completedTasks - closedTasks));

        int totalParticipants = participantsById.size();
        int onlineParticipants = 0;
        int humanParticipants = 0;
        int virtualParticipants = 0;
        Map<String, Integer> nodeTypeCounts = new LinkedHashMap<>();
        nodeTypeCounts.put(NodeType.HUMAN.name(), Integer.valueOf(0));
        nodeTypeCounts.put(NodeType.UAV.name(), Integer.valueOf(0));
        nodeTypeCounts.put(NodeType.VEHICLE.name(), Integer.valueOf(0));
        for (LiveParticipant p : participantsById.values()) {
            if (p.getStatus() != Participant.ParticipantStatus.DISABLED) {
                onlineParticipants++;
            }
            if (p.isVirtual()) {
                virtualParticipants++;
            } else {
                humanParticipants++;
            }
            String ntKey = p.getNodeType().name();
            Integer prev = nodeTypeCounts.get(ntKey);
            nodeTypeCounts.put(ntKey, Integer.valueOf(prev == null ? 1 : prev.intValue() + 1));
        }
        health.setTotalParticipants(totalParticipants);
        health.setOnlineParticipants(onlineParticipants);
        health.setHumanParticipants(humanParticipants);
        health.setVirtualParticipants(virtualParticipants);
        health.setNodeTypeCounts(nodeTypeCounts);

        String storageType = (properties != null && properties.getStorageType() != null)
                ? properties.getStorageType().name()
                : (stateStore.getStorageType() != null
                        ? stateStore.getStorageType().name()
                        : (stateStore.isEnabled() ? "JSON" : "MEMORY"));
        health.setStorageType(storageType);
        health.setStorageDir(stateStore.isEnabled()
                ? stateStore.getStorageDirString()
                : (properties != null ? properties.getStorageDir() : ""));
        health.setSseSubscribers(sseEventHub.getSubscriberCount());
        health.setUptimeMillis(Math.max(0L, System.currentTimeMillis() - startedAtMillis));
        boolean researchEnabled = environment == null
                || !"false".equalsIgnoreCase(environment.getProperty("crowdos.ui.research-enabled", "true"));
        health.setResearchEnabled(researchEnabled);
        health.setAuthEnabled(authProperties != null && authProperties.isEnabled());
        return health;
    }

    public double[] resolveGeoAnchorLocked(double fallbackLat, double fallbackLng) {
        for (LiveTask t : tasksById.values()) {
            if (t.isDeleted()) {
                continue;
            }
            if (GeoUtils.isValidLatLng(t.getLatitude(), t.getLongitude())) {
                return new double[]{t.getLatitude().doubleValue(), t.getLongitude().doubleValue()};
            }
        }
        return new double[]{fallbackLat, fallbackLng};
    }

    public SystemSnapshotResponse buildSnapshotLocked() {
        return buildSnapshotLocked(null);
    }

    public SystemSnapshotResponse buildSnapshotLocked(String workspaceId) {
        SystemSnapshotResponse snapshot = new SystemSnapshotResponse();
        SystemHealthResponse health = buildHealthLocked();

        List<LiveTaskView> taskViews = new ArrayList<>(tasksById.size());
        Set<String> visibleTaskIds = new LinkedHashSet<>();
        int wsTotalTasks = 0;
        int wsCompletedTasks = 0;
        int wsClosedTasks = 0;
        for (LiveTask task : tasksById.values()) {
            if (task.isDeleted()) {
                continue;
            }
            if (!matchesWorkspace(task.getWorkspaceId(), workspaceId)) {
                continue;
            }
            taskViews.add(toTaskViewLocked(task));
            visibleTaskIds.add(task.getId());
            wsTotalTasks++;
            if ("COMPLETED".equals(task.getLiveStatus())) {
                wsCompletedTasks++;
            } else if ("CLOSED".equals(task.getLiveStatus())) {
                wsClosedTasks++;
            }
        }
        if (workspaceId != null && !workspaceId.trim().isEmpty() && !isAllWorkspaces(workspaceId)) {
            health.setTotalTasks(wsTotalTasks);
            health.setCompletedTasks(wsCompletedTasks);
            health.setActiveTasks(Math.max(0, wsTotalTasks - wsCompletedTasks - wsClosedTasks));
        }
        snapshot.setHealth(health);
        snapshot.setTasks(taskViews);

        List<LiveParticipantView> participantViews = new ArrayList<>(participantsById.size());
        List<LeaderboardEntry> leaderboard = new ArrayList<>(participantsById.size());
        for (LiveParticipant p : participantsById.values()) {
            participantViews.add(toParticipantViewLocked(p));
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

        boolean filterEdges = workspaceId != null && !workspaceId.trim().isEmpty() && !isAllWorkspaces(workspaceId);
        List<AssignmentEdge> edgeCopies = new ArrayList<>(assignments.size());
        for (AssignmentEdge edge : assignments) {
            if (filterEdges && !visibleTaskIds.contains(edge.getTaskId())) {
                continue;
            }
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
        if (activeCampaign != null) {
            CampaignSummary summaryCopy = buildActiveCampaignSummaryCopyLocked();
            snapshot.setActiveCampaign(summaryCopy);
        }
        return snapshot;
    }

    public CampaignSummary buildActiveCampaignSummaryCopyLocked() {
        CampaignSummary copy = new CampaignSummary(activeCampaign);
        int totalTasks = 0;
        int completed = 0;
        int totalSubs = 0;
        double totalPaid = 0.0;
        for (LiveTask task : tasksById.values()) {
            if (task.isDeleted()) {
                continue;
            }
            totalTasks++;
            if ("COMPLETED".equals(task.getLiveStatus())) {
                completed++;
            }
            List<TaskSubmission> bucket = submissionsByTask.get(task.getId());
            if (bucket != null) {
                totalSubs += bucket.size();
            }
            for (Double reward : task.getRewardAllocations().values()) {
                if (reward != null && Double.isFinite(reward.doubleValue())) {
                    totalPaid += reward.doubleValue();
                }
            }
        }
        copy.setTaskCount(totalTasks);
        copy.setCompletedTaskCount(completed);
        copy.setSubmissionCount(totalSubs);
        copy.setTotalRewardPaid(round4(totalPaid));
        return copy;
    }

    public LiveTask requireTaskLocked(String taskId) {
        LiveTask task = requireTaskIncludingDeletedLocked(taskId);
        if (task.isDeleted()) {
            throw new NoSuchElementException("Task not found: " + taskId);
        }
        return task;
    }

    public LiveTask requireTaskIncludingDeletedLocked(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            throw new NoSuchElementException("Task not found: " + taskId);
        }
        LiveTask task = tasksById.get(taskId.trim());
        if (task == null) {
            throw new NoSuchElementException("Task not found: " + taskId);
        }
        return task;
    }

    public LiveParticipant requireParticipantLocked(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            throw new NoSuchElementException("Participant not found: " + participantId);
        }
        LiveParticipant participant = participantsById.get(participantId.trim());
        if (participant == null) {
            throw new NoSuchElementException("Participant not found: " + participantId);
        }
        return participant;
    }

    public String resolveRegisteredAlgorithmLocked(String name) {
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

    public AlgoFactory getAlgoFactoryLocked(String name) {
        SystemResourceCollection col = kernel.getSystemResourceCollection();
        if (col == null) {
            return null;
        }
        SystemResourceHandler<AlgoFactory> handler = col.getResourceHandler(AlgoContainer.class, name);
        return handler == null ? null : handler.getResource();
    }

    public List<Task> resolvePredecessorsLocked(List<String> depIds, String selfTaskId) {
        if (depIds == null || depIds.isEmpty()) {
            return Collections.emptyList();
        }
        List<Task> predecessors = new ArrayList<>(depIds.size());
        for (String depId : depIds) {
            if (selfTaskId.equals(depId)) {
                throw new IllegalArgumentException("Task cannot depend on itself: " + selfTaskId);
            }
            LiveTask depTask = tasksById.get(depId);
            if (depTask == null || depTask.isDeleted()) {
                throw new IllegalArgumentException("Unknown dependency task: " + depId);
            }
            predecessors.add(depTask);
        }
        return predecessors;
    }

    public String nextUniqueTaskIdLocked() {
        String candidate;
        do {
            taskSequence++;
            candidate = "T-" + taskSequence;
        } while (tasksById.containsKey(candidate));
        return candidate;
    }

    public String nextUniqueParticipantIdLocked() {
        String candidate;
        do {
            participantSequence++;
            candidate = "W-" + participantSequence;
        } while (participantsById.containsKey(candidate));
        return candidate;
    }

    public String resolveNonCollidingTaskIdLocked(String preferred) {
        if (preferred != null && !preferred.trim().isEmpty() && !tasksById.containsKey(preferred.trim())) {
            return preferred.trim();
        }
        return nextUniqueTaskIdLocked();
    }

    public String resolveNonCollidingParticipantIdLocked(String preferred) {
        if (preferred != null && !preferred.trim().isEmpty() && !participantsById.containsKey(preferred.trim())) {
            return preferred.trim();
        }
        return nextUniqueParticipantIdLocked();
    }

    public TaskPool getKernelTaskPool() {
        SystemResourceCollection col = kernel.getSystemResourceCollection();
        if (col == null) {
            return null;
        }
        SystemResourceHandler<TaskPool> handler = col.getResourceHandler(TaskPool.class);
        return handler == null ? null : handler.getResource();
    }

    public ParticipantPool getKernelParticipantPool() {
        SystemResourceCollection col = kernel.getSystemResourceCollection();
        if (col == null) {
            return null;
        }
        SystemResourceHandler<ParticipantPool> handler = col.getResourceHandler(ParticipantPool.class);
        return handler == null ? null : handler.getResource();
    }

    public CredibilityBasedIncentive extractKernelIncentive() {
        SystemResourceCollection col = kernel.getSystemResourceCollection();
        if (col == null) {
            return null;
        }
        SystemResourceHandler<CredibilityBasedIncentive> handler =
                col.getResourceHandler(CredibilityBasedIncentiveImpl.class);
        return handler == null ? null : handler.getResource();
    }

    public SubmissionRepository getSubmissionRepository() {
        return qualityFeedbackService == null ? null : qualityFeedbackService.getSubmissionRepository();
    }

    public void syncTaskSubmissionsToRepo(String taskId, List<TaskSubmission> submissions) {
        SubmissionRepository repo = getSubmissionRepository();
        if (repo == null) {
            return;
        }
        repo.deleteByTaskId(taskId);
        for (TaskSubmission sub : submissions) {
            repo.save(sub);
        }
    }

    public void deleteSubmissionsFromRepo(String taskId) {
        SubmissionRepository repo = getSubmissionRepository();
        if (repo != null) {
            repo.deleteByTaskId(taskId);
        }
    }

    public void upsertAssignmentEdgeLocked(LiveTask task, LiveParticipant worker, Double payment) {
        double dist = round4(worker.getLocation().distanceTo(task.getLocation()));
        for (int i = 0; i < assignments.size(); i++) {
            AssignmentEdge existing = assignments.get(i);
            if (task.getId().equals(existing.getTaskId()) && worker.getId().equals(existing.getParticipantId())) {
                assignments.set(i, new AssignmentEdge(
                        task.getId(),
                        worker.getId(),
                        dist,
                        payment != null ? payment : existing.getPayment()
                ));
                return;
            }
        }
        assignments.add(new AssignmentEdge(task.getId(), worker.getId(), dist, payment));
    }

    public void removeAssignmentEdgeLocked(String taskId, String participantId) {
        List<AssignmentEdge> kept = new ArrayList<>(assignments.size());
        for (AssignmentEdge edge : assignments) {
            if (!(taskId.equals(edge.getTaskId()) && participantId.equals(edge.getParticipantId()))) {
                kept.add(edge);
            }
        }
        assignments.clear();
        assignments.addAll(kept);
    }

    public LiveTaskView toTaskViewLocked(LiveTask task) {
        LiveTaskView view = task.toView();
        if (fieldDeploymentService != null) {
            view.setMediaAttachments(fieldDeploymentService.getMediaForTask(task.getId()));
        }
        List<TaskSubmission> subs = submissionsByTask.get(task.getId());
        if (subs != null && !subs.isEmpty()) {
            List<TaskSubmission> copies = new ArrayList<>(subs.size());
            int pending = 0;
            int approved = 0;
            int rejected = 0;
            for (TaskSubmission sub : subs) {
                if (sub == null) {
                    continue;
                }
                copies.add(copySubmission(sub));
                String status = sub.getReviewStatus();
                if (SubmissionReviewStatus.PENDING_REVIEW.name().equalsIgnoreCase(status)
                        || SubmissionReviewStatus.PENDING_SECOND_REVIEW.name().equalsIgnoreCase(status)) {
                    pending++;
                } else if (SubmissionReviewStatus.APPROVED.name().equalsIgnoreCase(status)
                        || SubmissionReviewStatus.AUTO_ACCEPTED.name().equalsIgnoreCase(status)) {
                    approved++;
                } else if (SubmissionReviewStatus.REJECTED.name().equalsIgnoreCase(status)) {
                    rejected++;
                }
            }
            view.setSubmissions(copies);
            view.setPendingReviewCount(pending);
            view.setApprovedSubmissionCount(approved);
            view.setRejectedSubmissionCount(rejected);
        }
        return view;
    }

    public LiveParticipantView toParticipantViewLocked(LiveParticipant participant) {
        LiveParticipantView view = participant.toView();
        if (privacyEnabled) {
            Coordinate trueCoord = participant.getLocation();
            Coordinate perturbed = computePerturbedCoordinate(
                    trueCoord, participant.getId(), privacyEpsilon, privacySeed
            );
            view.setPerturbedX(Double.valueOf(round4(perturbed.getLongitude())));
            view.setPerturbedY(Double.valueOf(round4(perturbed.getLatitude())));
            view.setPerturbationDistance(Double.valueOf(round4(trueCoord.distanceTo(perturbed))));
        } else {
            view.setPerturbedX(null);
            view.setPerturbedY(null);
            view.setPerturbationDistance(null);
        }
        return view;
    }

    public void publishEvents(List<ServerEventPayload> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        for (ServerEventPayload event : events) {
            sseEventHub.publish(event);
            forwardToWebhooks(event);
        }
    }

    public void publishServerEvent(String type, String summary, Map<String, Object> data) {
        if (type == null || type.trim().isEmpty()) {
            return;
        }
        publishEvents(Collections.singletonList(buildEvent(type.trim(), summary, data)));
    }

    private void forwardToWebhooks(ServerEventPayload event) {
        if (webhookService == null || event == null || event.getType() == null) {
            return;
        }
        String type = event.getType();
        String webhookEvent = null;
        if ("TASKS_DISPATCHED".equals(type)) {
            webhookEvent = "TASK_DISPATCHED";
        } else if ("SUBMISSION_RECEIVED".equals(type)) {
            webhookEvent = "SUBMISSION_RECEIVED";
        } else if ("TASK_SETTLED".equals(type)) {
            webhookEvent = "TASK_SETTLED";
        } else if ("SUBMISSION_REVIEWED".equals(type)) {
            Object decisionObj = event.getData() == null ? null : event.getData().get("decision");
            String dec = decisionObj == null ? "" : String.valueOf(decisionObj).toUpperCase(Locale.ROOT);
            webhookEvent = "REJECT".equals(dec) ? "REVIEW_REJECTED" : "REVIEW_APPROVED";
        } else if ("TASK_INTERRUPTED".equals(type)) {
            webhookEvent = "TASK_INTERRUPTED";
        } else if ("TASK_REASSIGNED".equals(type)) {
            webhookEvent = "TASK_REASSIGNED";
        }
        if (webhookEvent != null) {
            webhookService.dispatchEvent(webhookEvent, event.getSummary(), event.getData());
        }
    }

    public static ServerEventPayload buildEvent(String type, String summary, Map<String, Object> data) {
        return new ServerEventPayload(null, type, System.currentTimeMillis(), summary, data);
    }

    public static Coordinate computePerturbedCoordinate(
            Coordinate trueCoord, String participantId, double epsilon, long seed) {
        long effectiveSeed = seed ^ (participantId == null ? 0L : (long) participantId.hashCode());
        return PrivacyLocationConstraint.perturb(trueCoord, epsilon, new Random(effectiveSeed));
    }

    public static List<String> sanitizeIds(List<String> raw) {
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

    public static TaskSubmission copySubmission(TaskSubmission sub) {
        TaskSubmission copy = new TaskSubmission(
                sub.getTaskId(),
                sub.getParticipantId(),
                sub.getNumericValue(),
                sub.getCategoryValue(),
                sub.getPayload(),
                sub.getTimestamp()
        );
        copy.setSubmissionId(sub.getSubmissionId());
        copy.setMediaId(sub.getMediaId());
        copy.setReviewStatus(sub.getReviewStatus());
        copy.setReviewReason(sub.getReviewReason());
        copy.setReviewedAt(sub.getReviewedAt());
        copy.setReviewedBy(sub.getReviewedBy());
        copy.setDistanceToTask(sub.getDistanceToTask());
        copy.setDistanceWarning(sub.getDistanceWarning());
        copy.setSubmittedX(sub.getSubmittedX());
        copy.setSubmittedY(sub.getSubmittedY());
        copy.setSubmittedLat(sub.getSubmittedLat());
        copy.setSubmittedLng(sub.getSubmittedLng());
        copy.setDistanceMeters(sub.getDistanceMeters());
        copy.setGpsAccuracyMeters(sub.getGpsAccuracyMeters());
        copy.setFormAnswers(sub.getFormAnswers());
        copy.setMediaIds(sub.getMediaIds());
        copy.setAntiCheatFlags(sub.getAntiCheatFlags());
        copy.setDuplicateMediaId(sub.getDuplicateMediaId());
        copy.setDuplicateTaskId(sub.getDuplicateTaskId());
        copy.setStalePhotoWarning(sub.getStalePhotoWarning());
        copy.setExifSource(sub.getExifSource());
        copy.setExifDevice(sub.getExifDevice());
        copy.setExifTakenAt(sub.getExifTakenAt());
        copy.setAiReviewStatus(sub.getAiReviewStatus());
        copy.setAiReviewScore(sub.getAiReviewScore());
        copy.setAiReviewSummary(sub.getAiReviewSummary());
        copy.setAiReviewIssues(sub.getAiReviewIssues());
        copy.setSensorReadings(sub.getSensorReadings());
        copy.setReusedFromSubmissionId(sub.getReusedFromSubmissionId());
        copy.setGoldEvaluated(sub.getGoldEvaluated());
        copy.setGoldPassed(sub.getGoldPassed());
        copy.setGoldScore(sub.getGoldScore());
        copy.setAnnotations(sub.getAnnotations());
        copy.setAppealStatus(sub.getAppealStatus());
        copy.setAppealReason(sub.getAppealReason());
        copy.setAppealedAt(sub.getAppealedAt());
        copy.setAppealResolutionNote(sub.getAppealResolutionNote());
        copy.setAppealResolvedAt(sub.getAppealResolvedAt());
        copy.setAppealResolvedBy(sub.getAppealResolvedBy());
        copy.setFirstReviewedBy(sub.getFirstReviewedBy());
        copy.setFirstReviewedAt(sub.getFirstReviewedAt());
        copy.setPayoutBatchId(sub.getPayoutBatchId());
        return copy;
    }

    private static final double ROUND4_MAX_ABS = 1.0e14;

    public static double round4(double value) {
        if (!Double.isFinite(value)) {
            return 0.0;
        }
        if (value > ROUND4_MAX_ABS) {
            return ROUND4_MAX_ABS;
        }
        if (value < -ROUND4_MAX_ABS) {
            return -ROUND4_MAX_ABS;
        }
        return Math.round(value * 10000.0) / 10000.0;
    }

    public static boolean isAllWorkspaces(String workspaceId) {
        if (workspaceId == null) {
            return false;
        }
        String trimmed = workspaceId.trim();
        return "all".equalsIgnoreCase(trimmed) || "*".equals(trimmed);
    }

    public static String normalizeWorkspaceId(String workspaceId) {
        return (workspaceId == null || workspaceId.trim().isEmpty())
                ? V16Models.DEFAULT_WORKSPACE_ID
                : workspaceId.trim();
    }

    public static boolean matchesWorkspace(String itemWorkspaceId, String requestedWorkspaceId) {
        if (requestedWorkspaceId == null || requestedWorkspaceId.trim().isEmpty()
                || isAllWorkspaces(requestedWorkspaceId)) {
            return true;
        }
        return normalizeWorkspaceId(itemWorkspaceId).equals(requestedWorkspaceId.trim());
    }
}
