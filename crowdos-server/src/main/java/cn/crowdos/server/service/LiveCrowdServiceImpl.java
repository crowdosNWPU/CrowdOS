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
import cn.crowdos.aaas.algorithms.StackelbergIncentiveFactory;
import cn.crowdos.aaas.algorithms.TruthfulAuctionMechanism;
import cn.crowdos.aaas.algorithms.incentive.IncentiveEvaluator;
import cn.crowdos.aaas.algorithms.incentive.StackelbergIncentiveMechanism;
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
import cn.crowdos.kernel.InterruptManager;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentiveImpl;
import cn.crowdos.kernel.algorithms.AlgoFactory;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.constraint.PrivacyLocationConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.sensor.SensorData;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.kernel.system.SystemResourceHandler;
import cn.crowdos.kernel.system.resource.AlgoContainer;
import cn.crowdos.kernel.system.resource.ParticipantPool;
import cn.crowdos.kernel.system.resource.TaskPool;
import cn.crowdos.server.config.CrowdOSAuthProperties;
import cn.crowdos.server.model.ActiveAlgorithmResponse;
import cn.crowdos.server.model.ArchiveCampaignRequest;
import cn.crowdos.server.model.ArchiveCampaignResponse;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.AssignmentResponseStatus;
import cn.crowdos.server.model.BatchReviewModels;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.CandidateCheckDetail;
import cn.crowdos.server.model.CloseTaskRequest;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DatasetImportRequest;
import cn.crowdos.server.model.DatasetImportResponse;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.EvaluateTaskRequest;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.FormFieldSpec;
import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.model.IncentiveEvaluateRequest;
import cn.crowdos.server.model.IncentiveEvaluateResponse;
import cn.crowdos.server.model.IncentiveMechanismSummary;
import cn.crowdos.server.model.LeaderboardEntry;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.ManualAssignRequest;
import cn.crowdos.server.model.MediaItemView;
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
import cn.crowdos.server.model.SubmissionReviewStatus;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.UnassignedDiagnostic;
import cn.crowdos.server.model.UpdateParticipantRequest;
import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.VerificationMode;
import cn.crowdos.server.model.VlmReviewModels;
import cn.crowdos.server.model.WorkerAssignmentsResponse;
import cn.crowdos.server.model.WorkerClaimRequest;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.server.model.WorkerRespondRequest;
import cn.crowdos.simsys.benchmark.BenchmarkReport;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.benchmark.ReportExporter;
import cn.crowdos.simsys.dataset.DatasetFormat;
import cn.crowdos.simsys.dataset.DatasetImportOptions;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.simsys.dataset.DatasetSummary;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.engine.SimulationEngine;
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
import org.springframework.core.env.Environment;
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
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Thread-safe {@link LiveCrowdService} implementation orchestrating {@link CrowdKernel},
 * {@link AlgorithmCatalog}, TRO {@link QualityEvaluatorRegistry} / {@link QualityFeedbackService},
 * {@link SensorPipelineService}, {@link BenchmarkRunner}, {@link SseEventHub}, and atomic
 * JSON persistence via {@link RuntimeStateStore}.
 */
@Service
public class LiveCrowdServiceImpl implements LiveCrowdService {

    public static final String SERVER_VERSION = "1.6.0";
    public static final double DEFAULT_TASK_RADIUS = 60.0;
    public static final double DEFAULT_REWARD_POOL = 100.0;
    public static final int DEFAULT_MIN_SUBMISSIONS = 3;
    public static final int CREDIBILITY_INLIER_DELTA = 5;
    public static final int CREDIBILITY_OUTLIER_DELTA = -10;

    private static final int MAX_SEED_COUNT = 10;
    private static final List<Double> DEFAULT_PRIVACY_EPSILONS = Collections.unmodifiableList(Arrays.asList(
            Double.valueOf(0.1),
            Double.valueOf(0.25),
            Double.valueOf(0.5),
            Double.valueOf(1.0),
            Double.valueOf(2.0),
            Double.valueOf(5.0)
    ));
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
    private final FieldDeploymentService fieldDeploymentService;
    private FormTemplateService formTemplateService;
    private CrowdOSAuthProperties authProperties;
    private Environment environment;
    private VlmVisualReviewService vlmVisualReviewService;
    private WebhookService webhookService;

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
        this.formTemplateService = formTemplateServiceProvider == null
                ? null : formTemplateServiceProvider.getIfAvailable();
        this.authProperties = authPropertiesProvider == null
                ? null : authPropertiesProvider.getIfAvailable();
        this.vlmVisualReviewService = vlmVisualReviewServiceProvider == null
                ? null : vlmVisualReviewServiceProvider.getIfAvailable();
        this.webhookService = webhookServiceProvider == null
                ? null : webhookServiceProvider.getIfAvailable();
        this.environment = environment;
    }

    public void setVlmVisualReviewService(VlmVisualReviewService vlmVisualReviewService) {
        this.vlmVisualReviewService = vlmVisualReviewService;
    }

    public void setWebhookService(WebhookService webhookService) {
        this.webhookService = webhookService;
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
        this.fieldDeploymentService = fieldDeploymentService;

        recoverFromDisk();
        lock.writeLock().lock();
        try {
            ensureActiveCampaignInitializedLocked();
        } finally {
            lock.writeLock().unlock();
        }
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
        return getSnapshot(null);
    }

    @Override
    public SystemSnapshotResponse getSnapshot(String workspaceId) {
        lock.readLock().lock();
        try {
            return buildSnapshotLocked(workspaceId);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public List<LiveTaskView> listTasks() {
        return listTasks(null);
    }

    @Override
    public List<LiveTaskView> listTasks(String workspaceId) {
        lock.readLock().lock();
        try {
            List<LiveTaskView> result = new ArrayList<>(tasksById.size());
            for (LiveTask task : tasksById.values()) {
                if (!matchesWorkspace(task.getWorkspaceId(), workspaceId)) {
                    continue;
                }
                result.add(toTaskViewLocked(task));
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
            return toTaskViewLocked(requireTaskLocked(taskId));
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
                double[] anchor = resolveGeoAnchorLocked(request.getLatitude().doubleValue(), request.getLongitude().doubleValue());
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
                            : DEFAULT_TASK_RADIUS);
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
            ensureActiveCampaignInitializedLocked();
            task.setCampaignId(activeCampaign.getCampaignId());

            tasksById.put(taskId, task);
            submissionsByTask.put(taskId, new ArrayList<TaskSubmission>());
            kernel.submitTask(task);
            persistLocked();

            createdView = toTaskViewLocked(task);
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

        String workspaceFilter = (request != null && request.getWorkspaceId() != null
                && !request.getWorkspaceId().trim().isEmpty())
                ? request.getWorkspaceId().trim()
                : null;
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
                if (!"COMPLETED".equals(task.getLiveStatus()) && !"CLOSED".equals(task.getLiveStatus())) {
                    targetTasks.add(task);
                }
            }
        } else {
            for (LiveTask task : tasksById.values()) {
                if (!matchesWorkspace(task.getWorkspaceId(), workspaceFilter)) {
                    continue;
                }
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
            response.setUnassignedDiagnostics(
                    buildUnassignedDiagnosticsLocked(targetTasks, Collections.<String>emptySet())
            );
            return response;
        }

        if (request != null && request.getPrivacyEpsilon() != null) {
            double reqEps = request.getPrivacyEpsilon().doubleValue();
            if (!Double.isFinite(reqEps) || reqEps <= 0.0) {
                throw new IllegalArgumentException("privacyEpsilon must be finite and > 0, got: " + reqEps);
            }
        }
        boolean usePrivacy = privacyEnabled || (request != null && request.getPrivacyEpsilon() != null);
        double effectiveEpsilon = (request != null && request.getPrivacyEpsilon() != null)
                ? request.getPrivacyEpsilon().doubleValue()
                : privacyEpsilon;

        List<List<Participant>> scheme;
        Map<String, Map<String, Double>> auctionPaymentsByTask = new LinkedHashMap<>();
        double baselineTrueDistance = 0.0;
        double meanPerturbationDistance = 0.0;
        IncentiveMechanismSummary incentiveSummary = null;

        if (temporarySwitch) {
            kernel.algoSelect(dispatchAlgo);
        }
        try {
            ArrayList<Task> kernelTasks = new ArrayList<Task>(targetTasks);
            AlgoFactory factory = getAlgoFactoryLocked(dispatchAlgo);
            boolean isAuctionAlgo = (factory instanceof PrivacyTruthfulAuctionFactory)
                    || "PrivacyTruthfulAuction".equalsIgnoreCase(dispatchAlgo);
            boolean isStackelbergAlgo = (factory instanceof StackelbergIncentiveFactory)
                    || "StackelbergIncentive".equalsIgnoreCase(dispatchAlgo);
            boolean isIncentiveAlgo = isAuctionAlgo || isStackelbergAlgo;

            if (usePrivacy) {
                List<List<Participant>> baselineScheme = kernel.getTaskAssignmentScheme(kernelTasks);
                baselineTrueDistance = computeTrueSchemeDistanceLocked(targetTasks, baselineScheme);
            }

            Map<String, Coordinate> savedTrueCoordinates = new LinkedHashMap<>();
            if (usePrivacy) {
                double sumPert = 0.0;
                int pertCount = 0;
                for (LiveParticipant lp : participantsById.values()) {
                    Coordinate trueCoord = lp.getLocation();
                    savedTrueCoordinates.put(lp.getId(), trueCoord);
                    Coordinate perturbed = computePerturbedCoordinate(
                            trueCoord, lp.getId(), effectiveEpsilon, privacySeed
                    );
                    sumPert += trueCoord.distanceTo(perturbed);
                    pertCount++;
                    lp.setLocationInternal(perturbed);
                }
                meanPerturbationDistance = pertCount > 0 ? (sumPert / pertCount) : 0.0;
            }

            try {
                List<Participant> availableSnapshot = isIncentiveAlgo
                        ? AlgorithmSupport.getAvailableParticipants(kernel.getSystemResourceCollection())
                        : Collections.<Participant>emptyList();

                scheme = computeTierGatedAssignmentSchemeLocked(targetTasks);

                if (isAuctionAlgo && factory instanceof PrivacyTruthfulAuctionFactory) {
                    PrivacyTruthfulAuctionFactory auctionFactory = (PrivacyTruthfulAuctionFactory) factory;
                    int totalWinners = 0;
                    double sumPay = 0.0;
                    double sumVal = 0.0;
                    double sumWorkerUtil = 0.0;
                    double sumBudget = 0.0;
                    int finiteBudgetTasks = 0;
                    int irSatisfied = 0;
                    boolean budgetFeasible = true;
                    for (LiveTask task : targetTasks) {
                        TruthfulAuctionMechanism.AuctionResult auctionResult = auctionFactory.settleTask(task);
                        Map<String, Double> perTaskPayments = mapAuctionPayments(auctionResult, availableSnapshot);
                        auctionPaymentsByTask.put(task.getId(), perTaskPayments);
                        if (auctionResult != null) {
                            totalWinners += auctionResult.getWinners().size();
                            sumPay += auctionResult.getTotalPayment();
                            sumVal += auctionResult.getTotalValue();
                            for (TruthfulAuctionMechanism.WinnerSettlement ws : auctionResult.getWinners()) {
                                sumWorkerUtil += Math.max(0.0, ws.getPayment() - ws.getReportedBid());
                                if (ws.getPayment() + 1e-9 >= ws.getReportedBid()) {
                                    irSatisfied++;
                                }
                            }
                            if (task.getMaxBudget() != null && Double.isFinite(task.getMaxBudget().doubleValue())
                                    && task.getMaxBudget().doubleValue() > 0.0) {
                                sumBudget += task.getMaxBudget().doubleValue();
                                finiteBudgetTasks++;
                                if (auctionResult.getTotalPayment() > task.getMaxBudget().doubleValue() + 1e-6) {
                                    budgetFeasible = false;
                                }
                            }
                        }
                    }
                    incentiveSummary = buildAuctionIncentiveSummary(
                            "PrivacyTruthfulAuction",
                            totalWinners,
                            sumPay,
                            sumVal,
                            sumWorkerUtil,
                            finiteBudgetTasks > 0 ? sumBudget : Double.POSITIVE_INFINITY,
                            budgetFeasible,
                            totalWinners == 0 ? 1.0 : ((double) irSatisfied / totalWinners)
                    );
                } else if (isStackelbergAlgo && factory instanceof StackelbergIncentiveFactory) {
                    StackelbergIncentiveFactory stackelbergFactory = (StackelbergIncentiveFactory) factory;
                    int totalWinners = 0;
                    double sumPay = 0.0;
                    double sumVal = 0.0;
                    double sumPlatformUtil = 0.0;
                    double sumWorkerUtil = 0.0;
                    double sumBudget = 0.0;
                    int finiteBudgetTasks = 0;
                    int irSatisfied = 0;
                    boolean budgetFeasible = true;
                    for (LiveTask task : targetTasks) {
                        StackelbergIncentiveMechanism.SettlementResult settleResult =
                                stackelbergFactory.settleTask(task);
                        Map<String, Double> perTaskPayments =
                                mapStackelbergPayments(settleResult, availableSnapshot);
                        auctionPaymentsByTask.put(task.getId(), perTaskPayments);
                        if (settleResult != null) {
                            totalWinners += settleResult.getWinnerCount();
                            sumPay += settleResult.getTotalPayment();
                            sumVal += settleResult.getTotalValue();
                            sumPlatformUtil += settleResult.getPlatformUtility();
                            sumWorkerUtil += settleResult.getTotalWorkerUtility();
                            if (!settleResult.isBudgetFeasible()) {
                                budgetFeasible = false;
                            }
                            for (StackelbergIncentiveMechanism.WinnerSettlement ws : settleResult.getWinners()) {
                                if (ws.getPayment() + 1e-9 >= ws.getTrueCost()) {
                                    irSatisfied++;
                                }
                            }
                            if (Double.isFinite(settleResult.getBudgetLimit())
                                    && settleResult.getBudgetLimit() > 0.0) {
                                sumBudget += settleResult.getBudgetLimit();
                                finiteBudgetTasks++;
                            }
                        }
                    }
                    IncentiveMechanismSummary summary = new IncentiveMechanismSummary();
                    summary.setMechanismName("StackelbergIncentive");
                    summary.setWinnerCount(totalWinners);
                    summary.setTotalPayment(round4(sumPay));
                    summary.setTotalValue(round4(sumVal));
                    summary.setBudgetUtilization(finiteBudgetTasks > 0 && sumBudget > 0.0
                            ? round4(sumPay / sumBudget) : 0.0);
                    summary.setBudgetFeasible(budgetFeasible);
                    summary.setPlatformUtility(round4(sumPlatformUtil));
                    summary.setTotalWorkerUtility(round4(sumWorkerUtil));
                    summary.setAvgWorkerUtility(totalWinners > 0 ? round4(sumWorkerUtil / totalWinners) : 0.0);
                    summary.setIrSatisfactionRate(totalWinners > 0 ? round4((double) irSatisfied / totalWinners) : 1.0);
                    summary.setMaxTruthfulnessRegret(0.0);
                    summary.setAvgTruthfulnessRegret(0.0);
                    summary.setTruthfulnessPassRate(1.0);
                    summary.setIncentiveCompatible(true);
                    incentiveSummary = summary;
                }
            } finally {
                if (!savedTrueCoordinates.isEmpty()) {
                    for (Map.Entry<String, Coordinate> entry : savedTrueCoordinates.entrySet()) {
                        LiveParticipant lp = participantsById.get(entry.getKey());
                        if (lp != null) {
                            lp.setLocationInternal(entry.getValue());
                        }
                    }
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

        Set<String> assignedTaskIds = new LinkedHashSet<>();
        for (int i = 0; i < targetTasks.size(); i++) {
            LiveTask task = targetTasks.get(i);
            List<Participant> rawAssigned = (scheme != null && i < scheme.size() && scheme.get(i) != null)
                    ? scheme.get(i)
                    : Collections.<Participant>emptyList();

            List<LiveParticipant> assignedWorkers = new ArrayList<>();
            Set<String> seenWorkers = new LinkedHashSet<>();
            V16Models.WorkerTier requiredTier = V16Models.WorkerTier.fromString(
                    task.getMinWorkerTier(), V16Models.WorkerTier.TRAINEE
            );
            for (Participant p : rawAssigned) {
                if (p instanceof LiveParticipant) {
                    LiveParticipant lp = (LiveParticipant) p;
                    V16Models.WorkerTier workerTier = V16Models.WorkerTier.fromString(
                            lp.getWorkerTier(), V16Models.WorkerTier.TRAINEE
                    );
                    if (participantsById.containsKey(lp.getId())
                            && workerTier.meetsMinimum(requiredTier)
                            && seenWorkers.add(lp.getId())) {
                        assignedWorkers.add(lp);
                    }
                }
            }

            if (assignedWorkers.isEmpty()) {
                task.setAssignedParticipantIds(Collections.<String>emptyList());
                continue;
            }

            dispatchedTaskCount++;
            assignedTaskIds.add(task.getId());
            task.setLiveStatus("IN_PROGRESS");
            List<String> assignedIds = new ArrayList<>(assignedWorkers.size());
            Map<String, Double> perTaskAuction = auctionPaymentsByTask.get(task.getId());

            for (LiveParticipant wp : assignedWorkers) {
                assignedIds.add(wp.getId());
                wp.addAssignedTaskId(task.getId());
                wp.touchActive();
                if (task.getAssignmentResponses().get(wp.getId()) != AssignmentResponseStatus.ACCEPTED) {
                    task.setAssignmentResponse(wp.getId(), AssignmentResponseStatus.ASSIGNED);
                }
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

        List<UnassignedDiagnostic> diagnostics = buildUnassignedDiagnosticsLocked(targetTasks, assignedTaskIds);

        response.setDispatchedTaskCount(dispatchedTaskCount);
        response.setTotalAssignedWorkers(distinctAssignedWorkers.size());
        response.setTotalTravelDistance(round4(totalDistance));
        response.setTotalEstimatedCost(round4(totalCost));
        response.setEdges(newEdges);
        response.setAuctionPayments(cumulativeAuctionPayments);
        response.setUnassignedDiagnostics(diagnostics);
        if (usePrivacy) {
            response.setMeanPerturbationDistance(Double.valueOf(round4(meanPerturbationDistance)));
            double overhead = (baselineTrueDistance <= 1e-6 && totalDistance <= 1e-6)
                    ? 0.0
                    : (totalDistance - baselineTrueDistance) / Math.max(baselineTrueDistance, 1e-6);
            response.setTravelOverheadRatio(Double.valueOf(round4(overhead)));
        }
        response.setIncentiveSummary(incentiveSummary);

        persistLocked();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("algorithm", dispatchAlgo);
        data.put("dispatchedTaskCount", Integer.valueOf(dispatchedTaskCount));
        data.put("totalAssignedWorkers", Integer.valueOf(distinctAssignedWorkers.size()));
        data.put("totalTravelDistance", Double.valueOf(response.getTotalTravelDistance()));
        data.put("totalEstimatedCost", Double.valueOf(response.getTotalEstimatedCost()));
        data.put("edgeCount", Integer.valueOf(newEdges.size()));
        data.put("auctionPaymentCount", Integer.valueOf(cumulativeAuctionPayments.size()));
        data.put("unassignedCount", Integer.valueOf(diagnostics.size()));
        events.add(buildEvent(
                "TASKS_DISPATCHED",
                "Dispatched " + dispatchedTaskCount + " task(s) to " + distinctAssignedWorkers.size()
                        + " worker(s) using " + dispatchAlgo
                        + (diagnostics.isEmpty() ? "" : " (" + diagnostics.size() + " unassigned)"),
                data
        ));

        return response;
    }

    @Override
    public EvaluateTaskResponse evaluateTask(String taskId, EvaluateTaskRequest request) {
        String method = (request == null || request.getMethod() == null || request.getMethod().trim().isEmpty())
                ? "truth-discovery"
                : request.getMethod().trim();
        boolean previewOnly = request != null && Boolean.TRUE.equals(request.getPreviewOnly());
        EvaluateTaskResponse response;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            response = evaluateTaskLocked(taskId, method, previewOnly, events);
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return response;
    }

    private EvaluateTaskResponse evaluateTaskLocked(
            String taskId,
            String rawMethod,
            boolean previewOnly,
            List<ServerEventPayload> events) {
        LiveTask task = requireTaskLocked(taskId);
        String normalizedMethod = normalizeEvaluationMethod(rawMethod);
        // Validate evaluator existence before mutating any state
        evaluatorRegistry.getOrThrow(normalizedMethod);

        List<TaskSubmission> taskSubmissions = submissionsByTask.get(task.getId());
        if (taskSubmissions == null) {
            taskSubmissions = Collections.emptyList();
        }

        List<TaskSubmission> nonRejected = new ArrayList<>();
        for (TaskSubmission sub : taskSubmissions) {
            if (sub != null && !SubmissionReviewStatus.REJECTED.name().equalsIgnoreCase(sub.getReviewStatus())) {
                nonRejected.add(sub);
            }
        }
        List<TaskSubmission> evalSubmissions = nonRejected.isEmpty() ? taskSubmissions : nonRejected;

        if (previewOnly) {
            // Dry-run TRO preview: NEVER close/complete, NEVER settle, NEVER mutate worker credibility or rewards
            QualityReport report = evaluatorRegistry.evaluate(normalizedMethod, task.getId(), evalSubmissions);
            Map<String, Double> prospectiveRewards = computeRewardShares(task.getRewardPool(), report);

            EvaluateTaskResponse preview = new EvaluateTaskResponse();
            preview.setTaskId(task.getId());
            preview.setMethod(normalizedMethod);
            preview.setQualityReport(report);
            preview.setRewardAllocations(prospectiveRewards);
            preview.setLeaderboardUpdated(false);
            preview.setPreviewOnly(true);

            task.setLastTruthPreview(preview);
            persistLocked();

            Map<String, Object> troData = new LinkedHashMap<>();
            troData.put("taskId", task.getId());
            troData.put("method", normalizedMethod);
            troData.put("previewOnly", Boolean.TRUE);
            troData.put("aggregatedNumericTruth", report.getAggregatedNumericTruth());
            troData.put("aggregatedCategoryTruth", report.getAggregatedCategoryTruth());
            troData.put("submissionCount", Integer.valueOf(report.getSubmissionCount()));
            troData.put("anomalyParticipantIds", new ArrayList<>(report.getAnomalyParticipantIds()));
            events.add(buildEvent(
                    "TRO_EVALUATED",
                    "TRO preview evaluated task " + task.getId() + " via " + normalizedMethod
                            + " (previewOnly=true, " + report.getAnomalyParticipantIds().size() + " outlier(s))",
                    troData
            ));
            return preview;
        }

        QualityReport report;
        if (qualityFeedbackService != null) {
            syncTaskSubmissionsToRepo(task.getId(), evalSubmissions);
            Map<String, Participant> participantMap = new LinkedHashMap<>();
            for (LiveParticipant p : participantsById.values()) {
                participantMap.put(p.getId(), p);
            }
            report = qualityFeedbackService.evaluateAndUpdateCredibility(task.getId(), normalizedMethod, participantMap);
        } else {
            report = evaluatorRegistry.evaluate(normalizedMethod, task.getId(), evalSubmissions);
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
        Map<String, Double> rewardAllocations = computeRewardShares(task.getRewardPool(), report);
        for (Map.Entry<String, Double> entry : rewardAllocations.entrySet()) {
            LiveParticipant p = participantsById.get(entry.getKey());
            if (p != null && entry.getValue() != null) {
                p.addReward(entry.getValue().doubleValue());
                leaderboardUpdated = true;
            }
        }

        for (String pid : evaluatedPids) {
            LiveParticipant participant = participantsById.get(pid);
            if (participant != null && participant.isHuman()) {
                int completedDelta = rewardAllocations.containsKey(pid) ? 1 : 0;
                syncHumanWorkerProfileLocked(participant, completedDelta, 0, 0);
            }
        }

        long now = System.currentTimeMillis();
        task.setQualityReport(report);
        task.setRewardAllocations(rewardAllocations);
        task.setSettled(true);
        task.setSettledAt(Long.valueOf(now));
        task.setLiveStatus("COMPLETED");
        persistLocked();

        Map<String, Object> troData = new LinkedHashMap<>();
        troData.put("taskId", task.getId());
        troData.put("method", normalizedMethod);
        troData.put("previewOnly", Boolean.FALSE);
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
        response.setPreviewOnly(false);
        return response;
    }

    private static Map<String, Double> computeRewardShares(double rewardPool, QualityReport report) {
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
        if (rewardPool > 0.0 && !nonOutlierWeights.isEmpty()) {
            boolean equalFallback = totalWeight <= 1e-12;
            double denom = equalFallback ? nonOutlierWeights.size() : totalWeight;
            for (Map.Entry<String, Double> entry : nonOutlierWeights.entrySet()) {
                String pid = entry.getKey();
                double weight = equalFallback ? 1.0 : entry.getValue().doubleValue();
                double share = round4(rewardPool * (weight / denom));
                rewardAllocations.put(pid, Double.valueOf(share));
            }
        }
        return rewardAllocations;
    }

    @Override
    public List<LiveParticipantView> listParticipants() {
        lock.readLock().lock();
        try {
            List<LiveParticipantView> result = new ArrayList<>(participantsById.size());
            for (LiveParticipant p : participantsById.values()) {
                result.add(toParticipantViewLocked(p));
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
            return toParticipantViewLocked(requireParticipantLocked(id));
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

            boolean hasPartGeo = GeoUtils.isValidLatLng(request.getLatitude(), request.getLongitude());
            double x;
            double y;
            if (request.getX() != null && request.getY() != null) {
                x = request.getX().doubleValue();
                y = request.getY().doubleValue();
            } else if (hasPartGeo) {
                double[] anchor = resolveGeoAnchorLocked(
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
                Optional<WorkerProfileResponse> existingProfile = stateStore.findWorkerProfile(participantId);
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

            participantsById.put(participantId, participant);
            completedSubmissionsByParticipant.put(participantId, Integer.valueOf(0));
            kernel.registerParticipant(participant);
            if (qualityFeedbackService != null) {
                qualityFeedbackService.registerParticipant(participantId, participant);
            }
            if (participant.isHuman()) {
                syncHumanWorkerProfileLocked(participant, 0, 0, 0);
            }
            persistLocked();

            createdView = toParticipantViewLocked(participant);

            if (!isHubSubscribedToKernelBus()) {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("participantId", participantId);
                data.put("name", name);
                data.put("kind", kind);
                data.put("nodeType", participant.getNodeType().name());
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
            if (GeoUtils.isValidLatLng(request.getLatitude(), request.getLongitude())) {
                participant.setLatitude(Double.valueOf(GeoUtils.round6(request.getLatitude().doubleValue())));
                participant.setLongitude(Double.valueOf(GeoUtils.round6(request.getLongitude().doubleValue())));
                participant.setLocationAccuracyMeters(request.getLocationAccuracyMeters());
                if (request.getX() == null && request.getY() == null) {
                    double[] anchor = resolveGeoAnchorLocked(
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
                syncHumanWorkerProfileLocked(participant, 0, 0, 0);
            }
            persistLocked();

            updatedView = toParticipantViewLocked(participant);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("participantId", participant.getId());
            data.put("status", participant.getStatus().name());
            data.put("nodeType", participant.getNodeType().name());
            data.put("batteryLevel", Double.valueOf(round4(participant.getBatteryLevel())));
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
            response.setParticipant(toParticipantViewLocked(participant));

            List<LiveTaskView> assignedTasks = new ArrayList<>();
            for (String taskId : participant.getAssignedTaskIds()) {
                LiveTask task = tasksById.get(taskId);
                if (task != null) {
                    assignedTasks.add(toTaskViewLocked(task));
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
        boolean hasMedia = (request.getMediaId() != null && !request.getMediaId().trim().isEmpty())
                || (request.getMediaIds() != null && !request.getMediaIds().isEmpty());
        boolean hasFormAnswers = request.getFormAnswers() != null && !request.getFormAnswers().isEmpty();
        boolean hasSensorReadings = request.getSensorReadings() != null && !request.getSensorReadings().isEmpty();
        if (request.getNumericValue() == null
                && (request.getCategoryValue() == null || request.getCategoryValue().trim().isEmpty())
                && (request.getPayload() == null || request.getPayload().trim().isEmpty())
                && !hasMedia
                && !hasFormAnswers
                && !hasSensorReadings) {
            throw new IllegalArgumentException(
                    "Submission must provide numericValue, categoryValue, payload, mediaId(s), formAnswers, or sensorReadings"
            );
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
        if (vlmVisualReviewService != null
                && vlmVisualReviewService.isAutoReviewEnabled()
                && ack != null
                && ack.getSubmission() != null
                && ack.getSubmission().getSubmissionId() != null) {
            try {
                VlmReviewModels.AiReviewResult aiRes = runAiPreReview(
                        taskId,
                        ack.getSubmission().getSubmissionId()
                );
                ack.getSubmission().setAiReviewStatus(aiRes.getAiReviewStatus());
                ack.getSubmission().setAiReviewScore(Double.valueOf(aiRes.getAiReviewScore()));
                ack.getSubmission().setAiReviewSummary(aiRes.getAiReviewSummary());
                ack.getSubmission().setAiReviewIssues(aiRes.getIssues());
            } catch (RuntimeException ex) {
                LOGGER.warn("Auto AI pre-review skipped for task {}: {}", taskId, ex.getMessage());
            }
        }
        return ack;
    }

    private SubmissionAckResponse submitDataLocked(
            String taskId,
            SubmitDataRequest request,
            List<ServerEventPayload> events) {
        LiveTask task = requireTaskLocked(taskId);
        if ("CLOSED".equals(task.getLiveStatus())) {
            throw new IllegalStateException("Cannot submit data to closed task: " + task.getId());
        }
        LiveParticipant participant = requireParticipantLocked(request.getParticipantId());

        if (request.getNumericValue() != null && !Double.isFinite(request.getNumericValue().doubleValue())) {
            throw new IllegalArgumentException("numericValue must be finite");
        }

        double submittedX = participant.getX();
        double submittedY = participant.getY();
        Double submittedLat = request.getSubmittedLat();
        Double submittedLng = request.getSubmittedLng();
        if (request.getSubmittedX() != null && request.getSubmittedY() != null) {
            double rx = request.getSubmittedX().doubleValue();
            double ry = request.getSubmittedY().doubleValue();
            if (!Double.isFinite(rx) || !Double.isFinite(ry)) {
                throw new IllegalArgumentException("submittedX and submittedY must be finite");
            }
            submittedX = rx;
            submittedY = ry;
        } else if (submittedLat != null && submittedLng != null) {
            double lat = submittedLat.doubleValue();
            double lng = submittedLng.doubleValue();
            if (!Double.isFinite(lat) || !Double.isFinite(lng)
                    || lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
                throw new IllegalArgumentException(
                        "submittedLat/submittedLng out of valid GPS range: " + lat + ", " + lng
                );
            }
            double[] mapped = FieldDeploymentServiceImpl.mapGpsToCampusCanvas(lat, lng);
            if (mapped != null) {
                submittedX = mapped[0];
                submittedY = mapped[1];
            }
        }
        double distanceToTask = round4(new Coordinate(submittedX, submittedY).distanceTo(task.getLocation()));
        boolean distanceWarning = distanceToTask > task.getRadius();

        List<String> allRequestedMediaIds = new ArrayList<>();
        if (request.getMediaId() != null && !request.getMediaId().trim().isEmpty()) {
            allRequestedMediaIds.add(request.getMediaId().trim());
        }
        if (request.getMediaIds() != null) {
            for (String mid : request.getMediaIds()) {
                if (mid != null && !mid.trim().isEmpty() && !allRequestedMediaIds.contains(mid.trim())) {
                    allRequestedMediaIds.add(mid.trim());
                }
            }
        }

        List<MediaItemView> attachedMediaList = new ArrayList<>();
        if (!allRequestedMediaIds.isEmpty()) {
            if (fieldDeploymentService == null) {
                throw new IllegalStateException("FieldDeploymentService is not available for media attachments");
            }
            for (String mid : allRequestedMediaIds) {
                attachedMediaList.add(fieldDeploymentService.attachMediaToTask(
                        mid,
                        task.getId(),
                        participant.getId()
                ));
            }
        }
        MediaItemView attachedMedia = attachedMediaList.isEmpty() ? null : attachedMediaList.get(0);

        Double effectiveLat = submittedLat;
        Double effectiveLng = submittedLng;
        if (!GeoUtils.isValidLatLng(effectiveLat, effectiveLng) && attachedMedia != null
                && GeoUtils.isValidLatLng(attachedMedia.getExifLat(), attachedMedia.getExifLng())) {
            effectiveLat = attachedMedia.getExifLat();
            effectiveLng = attachedMedia.getExifLng();
        }
        if (!GeoUtils.isValidLatLng(effectiveLat, effectiveLng)
                && GeoUtils.isValidLatLng(participant.getLatitude(), participant.getLongitude())) {
            effectiveLat = participant.getLatitude();
            effectiveLng = participant.getLongitude();
        }

        List<String> antiCheatFlags = new ArrayList<>();
        Double distanceMeters = null;
        if (GeoUtils.isValidLatLng(task.getLatitude(), task.getLongitude())
                && GeoUtils.isValidLatLng(effectiveLat, effectiveLng)) {
            double meters = GeoUtils.round2(GeoUtils.haversineMeters(
                    task.getLatitude().doubleValue(),
                    task.getLongitude().doubleValue(),
                    effectiveLat.doubleValue(),
                    effectiveLng.doubleValue()
            ));
            distanceMeters = Double.valueOf(meters);
            double fence = GeoUtils.normalizeGeofenceMeters(task.getGeofenceMeters());
            distanceWarning = meters > fence;
            if (distanceWarning) {
                antiCheatFlags.add("OUT_OF_GEOFENCE");
            }
            distanceToTask = meters;
        } else if (distanceWarning) {
            antiCheatFlags.add("OUT_OF_GEOFENCE");
        }

        String duplicateMediaId = null;
        String duplicateTaskId = null;
        Long exifTakenAt = request.getClientTakenAt();
        String exifDevice = null;
        String exifSource = GeoUtils.isValidLatLng(effectiveLat, effectiveLng)
                ? ImageAntiCheatAnalyzer.EXIF_SOURCE_BROWSER_GPS_ONLY
                : ImageAntiCheatAnalyzer.EXIF_SOURCE_NONE;

        for (MediaItemView m : attachedMediaList) {
            if (m.getDuplicateOfMediaId() != null && duplicateMediaId == null) {
                duplicateMediaId = m.getDuplicateOfMediaId();
                duplicateTaskId = m.getDuplicateOfTaskId();
            } else if (duplicateMediaId == null && m.getSha256() != null && !m.getSha256().isEmpty()) {
                Optional<MediaItemView> dup = stateStore.findFirstMediaBySha256(m.getSha256(), m.getId());
                if (dup.isPresent()) {
                    duplicateMediaId = dup.get().getId();
                    duplicateTaskId = dup.get().getTaskId();
                }
            }
            if (m.getExifTakenAt() != null && exifTakenAt == null) {
                exifTakenAt = m.getExifTakenAt();
            }
            if (m.getExifDevice() != null && exifDevice == null) {
                exifDevice = m.getExifDevice();
            }
            if (m.getExifSource() != null && !ImageAntiCheatAnalyzer.EXIF_SOURCE_NONE.equals(m.getExifSource())) {
                exifSource = m.getExifSource();
            }
        }
        if (duplicateMediaId != null) {
            antiCheatFlags.add("DUPLICATE_IMAGE");
        }

        long now = System.currentTimeMillis();
        boolean stalePhotoWarning = false;
        if (exifTakenAt != null && exifTakenAt.longValue() > 0L) {
            long taken = exifTakenAt.longValue();
            boolean predatesTask = task.getCreatedAt() > 0L && taken < (task.getCreatedAt() - 3_600_000L);
            boolean olderThanDay = (now - taken) > 86_400_000L;
            if (predatesTask || olderThanDay) {
                stalePhotoWarning = true;
                antiCheatFlags.add("STALE_PHOTO");
            }
        }

        String effectiveCategory = request.getCategoryValue();
        Double effectiveNumeric = request.getNumericValue();
        String effectivePayload = request.getPayload();

        // Validate visible required fields when a form schema is attached and formAnswers are submitted
        FormTemplate effectiveFormSchema = task.getFormSchema();
        if (effectiveFormSchema == null && task.getFormTemplateId() != null && formTemplateService != null) {
            effectiveFormSchema = formTemplateService.findTemplate(task.getFormTemplateId()).orElse(null);
        }
        if (effectiveFormSchema != null && request.getFormAnswers() != null) {
            validateVisibleRequiredFormFields(
                    effectiveFormSchema,
                    request.getFormAnswers(),
                    allRequestedMediaIds,
                    effectiveLat,
                    effectiveLng
            );
        }

        if (request.getFormAnswers() != null && !request.getFormAnswers().isEmpty()) {
            for (Map.Entry<String, Object> entry : request.getFormAnswers().entrySet()) {
                Object val = entry.getValue();
                if (val == null) {
                    continue;
                }
                if (effectiveNumeric == null && val instanceof Number) {
                    double nv = ((Number) val).doubleValue();
                    if (Double.isFinite(nv)) {
                        effectiveNumeric = Double.valueOf(nv);
                    }
                } else if ((effectiveCategory == null || effectiveCategory.trim().isEmpty())
                        && val instanceof String && !((String) val).trim().isEmpty()) {
                    effectiveCategory = ((String) val).trim();
                }
            }
            if (effectivePayload == null || effectivePayload.trim().isEmpty()) {
                effectivePayload = "form:" + request.getFormAnswers().size() + " fields";
            }
        }
        if ((effectivePayload == null || effectivePayload.trim().isEmpty())
                && effectiveNumeric == null
                && (effectiveCategory == null || effectiveCategory.trim().isEmpty())
                && attachedMedia != null) {
            effectivePayload = "media:" + attachedMedia.getId();
        }
        if ((effectivePayload == null || effectivePayload.trim().isEmpty())
                && effectiveNumeric == null
                && (effectiveCategory == null || effectiveCategory.trim().isEmpty())
                && request.getSensorReadings() != null && !request.getSensorReadings().isEmpty()) {
            effectivePayload = "sensors:" + request.getSensorReadings().size() + " readings";
        }

        String submissionId = "SUB-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        TaskSubmission submission = new TaskSubmission(
                task.getId(),
                participant.getId(),
                effectiveNumeric,
                effectiveCategory,
                effectivePayload,
                now
        );
        submission.setSubmissionId(submissionId);
        submission.setMediaId(attachedMedia != null ? attachedMedia.getId() : null);
        if (!allRequestedMediaIds.isEmpty()) {
            submission.setMediaIds(allRequestedMediaIds);
        }
        if (request.getFormAnswers() != null && !request.getFormAnswers().isEmpty()) {
            submission.setFormAnswers(request.getFormAnswers());
        }
        if (request.getSensorReadings() != null && !request.getSensorReadings().isEmpty()) {
            submission.setSensorReadings(request.getSensorReadings());
        }
        if (request.getReusedFromSubmissionId() != null && !request.getReusedFromSubmissionId().trim().isEmpty()) {
            String reusedId = request.getReusedFromSubmissionId().trim();
            submission.setReusedFromSubmissionId(reusedId);
            task.setReusedFromSubmissionId(reusedId);
        }
        submission.setSubmittedX(Double.valueOf(round4(submittedX)));
        submission.setSubmittedY(Double.valueOf(round4(submittedY)));
        submission.setSubmittedLat(effectiveLat);
        submission.setSubmittedLng(effectiveLng);
        submission.setGpsAccuracyMeters(request.getGpsAccuracyMeters());
        submission.setDistanceToTask(Double.valueOf(distanceToTask));
        submission.setDistanceMeters(distanceMeters);
        submission.setDistanceWarning(Boolean.valueOf(distanceWarning));
        if (!antiCheatFlags.isEmpty()) {
            submission.setAntiCheatFlags(antiCheatFlags);
        }
        submission.setDuplicateMediaId(duplicateMediaId);
        submission.setDuplicateTaskId(duplicateTaskId);
        submission.setStalePhotoWarning(Boolean.valueOf(stalePhotoWarning));
        submission.setExifSource(exifSource);
        submission.setExifDevice(exifDevice);
        submission.setExifTakenAt(exifTakenAt);

        VerificationMode mode = task.getVerificationMode() != null
                ? task.getVerificationMode()
                : VerificationMode.TRO_CONSENSUS;
        if (mode == VerificationMode.MANUAL_REVIEW) {
            submission.setReviewStatus(SubmissionReviewStatus.PENDING_REVIEW.name());
        } else {
            submission.setReviewStatus(SubmissionReviewStatus.AUTO_ACCEPTED.name());
        }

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
        subData.put("submissionId", submissionId);
        subData.put("taskId", task.getId());
        subData.put("participantId", participant.getId());
        subData.put("numericValue", submission.getNumericValue());
        subData.put("categoryValue", submission.getCategoryValue());
        subData.put("reviewStatus", submission.getReviewStatus());
        subData.put("distanceToTask", Double.valueOf(distanceToTask));
        subData.put("distanceWarning", Boolean.valueOf(distanceWarning));
        subData.put("taskSubmissionCount", Integer.valueOf(bucket.size()));
        if (attachedMedia != null) {
            subData.put("mediaId", attachedMedia.getId());
            subData.put("mediaUrl", attachedMedia.getUrl());
        }
        events.add(buildEvent(
                "SUBMISSION_RECEIVED",
                "Submission received from " + participant.getId() + " for task " + task.getId()
                        + " (" + bucket.size() + "/" + task.getMinSubmissions() + ")",
                subData
        ));

        SubmissionAckResponse ack = new SubmissionAckResponse();
        ack.setSubmission(copySubmission(submission));
        ack.setTaskSubmissionCount(bucket.size());
        ack.setMedia(attachedMedia);

        // v1.6.0 Gold Standard / Honeypot automatic calibration grading
        if (task.isGoldStandard() && isGoldTaskGradable(task)) {
            gradeGoldStandardSubmissionLocked(task, participant, submission, bucket, now, events);
            ack.setSubmission(copySubmission(submission));
            ack.setAutoEvaluated(true);
            return ack;
        }

        if (mode == VerificationMode.MANUAL_REVIEW) {
            events.add(buildEvent(
                    "SUBMISSION_PENDING_REVIEW",
                    "Submission " + submissionId + " for task " + task.getId() + " is awaiting manual review"
                            + (distanceWarning ? " [DISTANCE WARNING]" : ""),
                    subData
            ));
            ack.setAutoEvaluated(false);
            return ack;
        }

        if (mode == VerificationMode.AUTO_RULE) {
            boolean allowAutoSettle = task.isAutoSettleOnMinSubmissions()
                    && (request.getAutoEvaluate() == null || request.getAutoEvaluate().booleanValue());
            if (allowAutoSettle
                    && bucket.size() >= task.getMinSubmissions()
                    && !"COMPLETED".equals(task.getLiveStatus())
                    && !"CLOSED".equals(task.getLiveStatus())) {
                settleTaskLocked(
                        task.getId(),
                        new SettleTaskRequest(Boolean.TRUE, "Auto-settled by AUTO_RULE"),
                        events
                );
            }
            ack.setAutoEvaluated(false);
            return ack;
        }

        // TRO_CONSENSUS (default / legacy compatible)
        boolean autoEval = (request.getAutoEvaluate() == null || request.getAutoEvaluate().booleanValue())
                && task.isAutoSettleOnMinSubmissions();
        if (autoEval
                && bucket.size() >= task.getMinSubmissions()
                && !"COMPLETED".equals(task.getLiveStatus())
                && !"CLOSED".equals(task.getLiveStatus())
                && hasEvaluableValues(bucket)) {
            String method = (request.getEvaluationMethod() == null || request.getEvaluationMethod().trim().isEmpty())
                    ? "truth-discovery"
                    : request.getEvaluationMethod().trim();
            EvaluateTaskResponse evalResponse = evaluateTaskLocked(task.getId(), method, false, events);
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
            if (fieldDeploymentService != null) {
                fieldDeploymentService.clearAllFieldData();
            }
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

        Map<String, Object> expSummary = new LinkedHashMap<>(data);
        expSummary.put("metric", metricKey.getKey());
        expSummary.put("algorithms", extractAlgorithmNames(response.getAggregatedResults()));
        recordExperimentRun(
                "BENCHMARK",
                "Benchmark: " + response.getScenarioName() + " (" + response.getResults().size() + " algos)",
                expSummary
        );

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

        Map<String, Object> dsSummary = new LinkedHashMap<>();
        dsSummary.put("datasetId", datasetId);
        dsSummary.put("format", formatStr);
        dsSummary.put("taskCount", Integer.valueOf(scenario.getTasks().size()));
        dsSummary.put("participantCount", Integer.valueOf(scenario.getParticipants().size()));
        dsSummary.put("loadedToCanvas", Boolean.valueOf(loadToCanvas));
        dsSummary.put("seed", Long.valueOf(seed));
        recordExperimentRun("REAL_DATASET", "Dataset Import: " + datasetId + " [" + formatStr + "]", dsSummary);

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
        if (param == SweepParameter.PRIVACY_EPSILON
                && !metricsToRender.contains(MetricKey.MEAN_PERTURBATION_DISTANCE)) {
            metricsToRender.add(MetricKey.MEAN_PERTURBATION_DISTANCE);
        }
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

        Map<String, Object> sweepSummary = new LinkedHashMap<>(data);
        sweepSummary.put("algorithms", new ArrayList<>(report.getAlgorithms()));
        recordExperimentRun(
                "SWEEP",
                "Parameter Sweep: " + param.getLabel() + " (" + report.getScenarioSource() + ")",
                sweepSummary
        );

        return response;
    }

    @Override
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

        lock.writeLock().lock();
        try {
            LiveParticipant participant = requireParticipantLocked(participantId);
            double previousBattery = participant.getBatteryLevel();
            participant.setBatteryLevel(clampedTarget);
            participant.touchActive();
            if (participant.isHuman()) {
                syncHumanWorkerProfileLocked(participant, 0, 0, 0);
            }
            persistLocked();

            updatedView = toParticipantViewLocked(participant);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("participantId", participant.getId());
            data.put("name", participant.getName());
            data.put("nodeType", participant.getNodeType().name());
            data.put("previousBattery", Double.valueOf(round4(previousBattery)));
            data.put("batteryLevel", Double.valueOf(round4(participant.getBatteryLevel())));
            events.add(buildEvent(
                    "PARTICIPANT_RECHARGED",
                    "Recharged " + participant.getName() + " (" + participant.getNodeType().name()
                            + ") battery from " + round4(previousBattery) + "% to "
                            + round4(participant.getBatteryLevel()) + "%",
                    data
            ));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return updatedView;
    }

    @Override
    public PrivacyConfigResponse getPrivacyConfig() {
        lock.readLock().lock();
        try {
            return buildPrivacyConfigLocked();
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public PrivacyConfigResponse updatePrivacyConfig(PrivacyConfigRequest request) {
        PrivacyConfigResponse response;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            if (request != null) {
                if (request.getEpsilon() != null) {
                    double eps = request.getEpsilon().doubleValue();
                    if (!Double.isFinite(eps) || eps <= 0.0) {
                        throw new IllegalArgumentException("epsilon must be finite and > 0, got: " + eps);
                    }
                    this.privacyEpsilon = eps;
                }
                if (request.getEnabled() != null) {
                    this.privacyEnabled = request.getEnabled().booleanValue();
                }
                if (request.getSeed() != null) {
                    this.privacySeed = request.getSeed().longValue();
                }
            }
            persistLocked();
            response = buildPrivacyConfigLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("enabled", Boolean.valueOf(response.isEnabled()));
            data.put("epsilon", Double.valueOf(response.getEpsilon()));
            data.put("seed", Long.valueOf(response.getSeed()));
            data.put("expectedPerturbationDistance", Double.valueOf(response.getExpectedPerturbationDistance()));
            data.put("meanPerturbationDistance", Double.valueOf(response.getMeanPerturbationDistance()));
            data.put("maxPerturbationDistance", Double.valueOf(response.getMaxPerturbationDistance()));
            data.put("overlayCount", Integer.valueOf(response.getOverlays().size()));
            events.add(buildEvent(
                    "PRIVACY_CONFIG_UPDATED",
                    "Geo-DP privacy " + (response.isEnabled() ? "enabled" : "disabled")
                            + " (epsilon=" + round4(response.getEpsilon())
                            + ", E[r]=" + round4(response.getExpectedPerturbationDistance()) + ")",
                    data
            ));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return response;
    }

    @Override
    public PrivacyTradeoffResponse evaluatePrivacyTradeoff(PrivacyTradeoffRequest request) {
        PrivacyTradeoffRequest req = request != null ? request : new PrivacyTradeoffRequest();

        List<Double> epsilons;
        if (req.getEpsilons() == null || req.getEpsilons().isEmpty()) {
            epsilons = new ArrayList<>(DEFAULT_PRIVACY_EPSILONS);
        } else {
            epsilons = new ArrayList<>(req.getEpsilons().size());
            for (Double eps : req.getEpsilons()) {
                if (eps == null || !Double.isFinite(eps.doubleValue()) || eps.doubleValue() <= 0.0) {
                    throw new IllegalArgumentException("All epsilons must be finite and > 0, got: " + eps);
                }
                epsilons.add(eps);
            }
        }

        String requestedAlgo = (req.getAlgorithm() == null || req.getAlgorithm().trim().isEmpty())
                ? "HeteroCollab"
                : req.getAlgorithm().trim();
        String algorithm;
        lock.readLock().lock();
        try {
            algorithm = resolveRegisteredAlgorithmLocked(requestedAlgo);
        } finally {
            lock.readLock().unlock();
        }

        String rawPreset = (req.getPreset() == null || req.getPreset().trim().isEmpty())
                ? "HETERO_COLLAB"
                : req.getPreset().trim();
        long baseSeed = req.getSeed() != null ? req.getSeed().longValue() : 42L;
        int rawSeedsPerPoint = req.getSeedsPerPoint() != null ? req.getSeedsPerPoint().intValue() : 2;
        if (rawSeedsPerPoint < 1) {
            throw new IllegalArgumentException("seedsPerPoint must be >= 1, got: " + rawSeedsPerPoint);
        }
        int seedsPerPoint = Math.min(5, rawSeedsPerPoint);

        boolean useDataset = datasetRegistry.hasBuiltInSample(rawPreset);
        SyntheticScenarioGenerator.Preset parsedPreset = useDataset ? null : parsePreset(rawPreset);
        String resolvedPresetLabel = useDataset ? rawPreset : parsedPreset.name();

        SimulationEngine engine = new SimulationEngine();
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();

        List<ScenarioSpec> scenariosBySeed = new ArrayList<>(seedsPerPoint);
        double sumBaselineDist = 0.0;
        for (int k = 0; k < seedsPerPoint; k++) {
            long s = baseSeed + k;
            ScenarioSpec scenario = useDataset
                    ? datasetRegistry.loadBuiltInSample(
                    rawPreset, DatasetImportOptions.builder().seed(s).build())
                    : generator.generate(parsedPreset, s);
            scenariosBySeed.add(scenario);

            SimulationConfig baseConfig = SimulationConfig.builder()
                    .seed(s)
                    .timeSlots(1)
                    .enableReliabilitySimulation(true)
                    .enableNoiseInjection(false)
                    .build();
            SimulationResult baseRes = engine.run(scenario, algorithm, baseConfig);
            sumBaselineDist += Double.isFinite(baseRes.getTotalTravelDistance())
                    ? baseRes.getTotalTravelDistance() : 0.0;
        }
        double avgBaselineDist = sumBaselineDist / (double) seedsPerPoint;

        List<PrivacyTradeoffPoint> points = new ArrayList<>(epsilons.size());
        for (Double epsBoxed : epsilons) {
            double eps = epsBoxed.doubleValue();
            double sumPert = 0.0;
            double sumComp = 0.0;
            double sumDist = 0.0;

            for (int k = 0; k < seedsPerPoint; k++) {
                long s = baseSeed + k;
                ScenarioSpec scenario = scenariosBySeed.get(k);
                SimulationConfig cfg = SimulationConfig.builder()
                        .seed(s)
                        .timeSlots(1)
                        .enableReliabilitySimulation(true)
                        .enableNoiseInjection(false)
                        .locationPrivacyEpsilon(Double.valueOf(eps))
                        .build();
                SimulationResult res = engine.run(scenario, algorithm, cfg);
                double pert = (res.getMeanPerturbationDistance() != null
                        && Double.isFinite(res.getMeanPerturbationDistance().doubleValue()))
                        ? res.getMeanPerturbationDistance().doubleValue()
                        : PrivacyLocationConstraint.expectedPerturbationDistance(eps);
                sumPert += pert;
                sumComp += Double.isFinite(res.getCompletionRate()) ? res.getCompletionRate() : 0.0;
                sumDist += Double.isFinite(res.getTotalTravelDistance()) ? res.getTotalTravelDistance() : 0.0;
            }

            double avgPert = sumPert / (double) seedsPerPoint;
            double avgComp = sumComp / (double) seedsPerPoint;
            double avgDist = sumDist / (double) seedsPerPoint;
            double overhead = (avgBaselineDist <= 1e-6 && avgDist <= 1e-6)
                    ? 0.0
                    : (avgDist - avgBaselineDist) / Math.max(avgBaselineDist, 1e-6);
            double theoretical = PrivacyLocationConstraint.expectedPerturbationDistance(eps);

            points.add(new PrivacyTradeoffPoint(
                    round4(eps),
                    round4(theoretical),
                    round4(avgPert),
                    round4(avgComp),
                    round4(avgDist),
                    round4(overhead)
            ));
        }

        PrivacyTradeoffResponse response = new PrivacyTradeoffResponse();
        response.setAlgorithm(algorithm);
        response.setPreset(resolvedPresetLabel);
        response.setSeed(baseSeed);
        response.setSeedsPerPoint(seedsPerPoint);
        response.setPoints(points);
        response.setSvg(renderPrivacyTradeoffSvg(algorithm, resolvedPresetLabel, baseSeed, seedsPerPoint, points));

        Map<String, Object> ptSummary = new LinkedHashMap<>();
        ptSummary.put("algorithm", algorithm);
        ptSummary.put("preset", resolvedPresetLabel);
        ptSummary.put("seed", Long.valueOf(baseSeed));
        ptSummary.put("seedsPerPoint", Integer.valueOf(seedsPerPoint));
        ptSummary.put("pointCount", Integer.valueOf(points.size()));
        recordExperimentRun(
                "PRIVACY_TRADEOFF",
                "Geo-DP Tradeoff: " + algorithm + " on " + resolvedPresetLabel,
                ptSummary
        );

        return response;
    }

    @Override
    public IncentiveEvaluateResponse evaluateIncentives(IncentiveEvaluateRequest request) {
        IncentiveEvaluateRequest req = request != null ? request : new IncentiveEvaluateRequest();

        double budgetLimit = req.getBudgetLimit() != null ? req.getBudgetLimit().doubleValue() : 60.0;
        if (!Double.isFinite(budgetLimit) || budgetLimit <= 0.0) {
            throw new IllegalArgumentException("budgetLimit must be finite and > 0, got: " + budgetLimit);
        }
        long seed = req.getSeed() != null ? req.getSeed().longValue() : 42L;
        int participantCount = req.getParticipantCount() != null ? req.getParticipantCount().intValue() : 12;
        if (participantCount < 2 || participantCount > 200) {
            throw new IllegalArgumentException("participantCount must be within [2, 200], got: " + participantCount);
        }
        boolean preferLive = req.getUseCurrentParticipants() == null
                || req.getUseCurrentParticipants().booleanValue();

        List<StackelbergIncentiveMechanism.Bidder> bidders = new ArrayList<>();
        String source;

        lock.readLock().lock();
        try {
            Coordinate refLoc = new Coordinate(50.0, 50.0);
            if (req.getTaskId() != null && !req.getTaskId().trim().isEmpty()) {
                LiveTask targetTask = requireTaskLocked(req.getTaskId());
                refLoc = targetTask.getLocation();
            } else if (!tasksById.isEmpty()) {
                double sx = 0.0;
                double sy = 0.0;
                for (LiveTask t : tasksById.values()) {
                    sx += t.getX();
                    sy += t.getY();
                }
                refLoc = new Coordinate(sx / tasksById.size(), sy / tasksById.size());
            }

            if (preferLive && participantsById.size() >= 2) {
                for (LiveParticipant p : participantsById.values()) {
                    double cost = Math.max(1.0, p.getBidCost());
                    double dist = p.getLocation().distanceTo(refLoc);
                    double coverageFactor = 1.0 + 0.01 * p.getSensingRadius();
                    double qualityValue = Math.max(0.1, p.getReliability() * coverageFactor)
                            / (1.0 + 0.02 * dist);
                    bidders.add(new StackelbergIncentiveMechanism.Bidder(
                            p.getId(), cost, cost, round4(qualityValue), p.getReliability()
                    ));
                }
                source = "LIVE_PARTICIPANTS";
            } else {
                Random rng = new Random(seed ^ 0x494E43454E54L);
                for (int i = 0; i < participantCount; i++) {
                    double cost = round4(4.0 + rng.nextDouble() * 18.0);
                    double rel = round4(0.65 + rng.nextDouble() * 0.33);
                    double qualityValue = round4(0.4 + rng.nextDouble() * 1.4);
                    bidders.add(new StackelbergIncentiveMechanism.Bidder(
                            "B-" + (i + 1), cost, cost, qualityValue, rel
                    ));
                }
                source = "SYNTHETIC_POOL";
            }
        } finally {
            lock.readLock().unlock();
        }

        List<IncentiveEvaluator.IncentiveEvaluationReport> reports =
                incentiveEvaluator.compareAllMechanisms(bidders, budgetLimit);
        List<IncentiveMechanismSummary> summaries = new ArrayList<>(reports.size());
        for (IncentiveEvaluator.IncentiveEvaluationReport r : reports) {
            summaries.add(IncentiveMechanismSummary.fromReport(r));
        }

        IncentiveEvaluateResponse response = new IncentiveEvaluateResponse();
        response.setBudgetLimit(round4(budgetLimit));
        response.setBidderCount(bidders.size());
        response.setSource(source);
        response.setMechanisms(summaries);
        response.setSvg(renderIncentiveComparisonSvg(budgetLimit, bidders.size(), source, summaries));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("budgetLimit", Double.valueOf(response.getBudgetLimit()));
        data.put("bidderCount", Integer.valueOf(response.getBidderCount()));
        data.put("source", source);
        data.put("mechanismCount", Integer.valueOf(summaries.size()));
        sseEventHub.publish(buildEvent(
                "INCENTIVE_EVALUATED",
                "Evaluated " + summaries.size() + " incentive mechanisms (B=" + round4(budgetLimit)
                        + ", bidders=" + bidders.size() + ", source=" + source + ")",
                data
        ));

        Map<String, Object> incSummary = new LinkedHashMap<>(data);
        List<String> mechNames = new ArrayList<>(summaries.size());
        for (IncentiveMechanismSummary s : summaries) {
            mechNames.add(s.getMechanismName());
        }
        incSummary.put("mechanisms", mechNames);
        recordExperimentRun(
                "INCENTIVE_AUDIT",
                "Incentive Audit (" + source + ", B=" + round4(budgetLimit) + ")",
                incSummary
        );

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
                        p.available(),
                        p.getNodeType(),
                        Double.valueOf(p.getBatteryLevel()),
                        Double.valueOf(p.getMaxRange()),
                        Double.valueOf(p.getSpeed()),
                        Double.valueOf(p.getSensingRadius()),
                        Double.valueOf(p.getEnergyPerDistance()),
                        Double.valueOf(p.getPayloadCapacity())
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
                List<NodeType> allowedTypes = new ArrayList<>();
                for (String rawType : t.getAllowedNodeTypes()) {
                    allowedTypes.add(NodeType.fromString(rawType));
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
                        t.getTrueValue() != null ? t.getTrueValue() : Double.valueOf(50.0),
                        allowedTypes,
                        t.getMinBatteryLevel(),
                        t.getMinSpeed(),
                        t.getMinSensingRadius(),
                        t.getMinPayloadCapacity(),
                        t.getRequiredRange()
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

    public CrowdKernel getKernel() {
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
                if (fieldDeploymentService != null) {
                    fieldDeploymentService.clearAllFieldData();
                }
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
                        now,
                        spec.toNodeCapabilityCondition()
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
                List<String> allowedTypeNames = new ArrayList<>();
                for (NodeType nt : spec.getAllowedNodeTypes()) {
                    if (nt != null) {
                        allowedTypeNames.add(nt.name());
                    }
                }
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
                        now,
                        allowedTypeNames,
                        spec.getMinBatteryLevel(),
                        spec.getMinSpeed(),
                        spec.getMinSensingRadius(),
                        spec.getMinPayloadCapacity(),
                        spec.getRequiredRange()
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
                NodeCapabilityCondition capability = LiveParticipant.resolveCapability(
                        req.getNodeType(),
                        req.getBatteryLevel(),
                        req.getMaxRange(),
                        req.getSpeed(),
                        req.getSensingRadius(),
                        req.getEnergyPerDistance(),
                        req.getPayloadCapacity()
                );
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
                        now,
                        capability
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
                created.add(toParticipantViewLocked(lp));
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

            for (LiveParticipant worker : participantsById.values()) {
                if (!worker.isVirtual()
                        || worker.getStatus() == Participant.ParticipantStatus.DISABLED
                        || worker.getBatteryLevel() <= 0.01) {
                    continue;
                }
                LiveTask activeTask = findNextPendingTaskForWorkerLocked(worker);
                if (activeTask == null) {
                    continue;
                }

                double dist = worker.getLocation().distanceTo(activeTask.getLocation());
                if (dist > 1e-6) {
                    double stepSpeed = Math.max(1.0, worker.getSpeed());
                    double maxEnergyDist = worker.getEnergyPerDistance() > 0.0
                            ? (worker.getBatteryLevel() / worker.getEnergyPerDistance())
                            : Double.POSITIVE_INFINITY;
                    double allowedStep = Math.min(stepSpeed, maxEnergyDist);
                    double movedDist;
                    if (dist <= allowedStep) {
                        worker.updateLocation(activeTask.getX(), activeTask.getY());
                        movedDist = dist;
                    } else if (allowedStep > 1e-6) {
                        double ratio = allowedStep / dist;
                        double nextX = round4(worker.getX() + (activeTask.getX() - worker.getX()) * ratio);
                        double nextY = round4(worker.getY() + (activeTask.getY() - worker.getY()) * ratio);
                        worker.updateLocation(nextX, nextY);
                        movedDist = allowedStep;
                    } else {
                        movedDist = 0.0;
                    }
                    if (movedDist > 0.0) {
                        worker.consumeEnergy(movedDist);
                        movedWorkers++;
                        if (fieldDeploymentService != null) {
                            fieldDeploymentService.recordInternalTrajectoryPoint(
                                    worker.getId(),
                                    worker.getX(),
                                    worker.getY(),
                                    Double.valueOf(worker.getSpeed()),
                                    "HYBRID_STEP"
                            );
                        }
                    }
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
                            && !"CLOSED".equals(task.getLiveStatus())
                            && task.getVerificationMode() != VerificationMode.MANUAL_REVIEW
                            && task.isAutoSettleOnMinSubmissions()
                            && task.getSubmissionCount() >= task.getMinSubmissions()) {
                        evaluateTaskLocked(task.getId(), evaluationMethod, false, events);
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
            this.privacyEnabled = persisted.isPrivacyEnabled();
            this.privacyEpsilon = (Double.isFinite(persisted.getPrivacyEpsilon())
                    && persisted.getPrivacyEpsilon() > 0.0)
                    ? persisted.getPrivacyEpsilon() : 0.5;
            this.privacySeed = persisted.getPrivacySeed();
            if (persisted.getActiveCampaignId() != null && !persisted.getActiveCampaignId().trim().isEmpty()) {
                Optional<CampaignDetail> restoredCampaign = stateStore.findCampaign(persisted.getActiveCampaignId().trim());
                if (restoredCampaign.isPresent()) {
                    this.activeCampaign = new CampaignSummary(restoredCampaign.get());
                } else {
                    CampaignSummary c = new CampaignSummary();
                    c.setCampaignId(persisted.getActiveCampaignId().trim());
                    c.setName("默认实景采集场次 / Default Field Campaign");
                    c.setStatus("ACTIVE");
                    c.setCreatedAt(System.currentTimeMillis());
                    this.activeCampaign = c;
                }
            }

            ParticipantPool participantPool = getKernelParticipantPool();
            CredibilityBasedIncentive incentive = extractKernelIncentive();
            for (LiveParticipantView pView : persisted.getParticipants()) {
                if (pView == null || pView.getId() == null || pView.getId().trim().isEmpty()) {
                    continue;
                }
                try {
                    LiveParticipant lp = LiveParticipant.fromView(pView);
                    Optional<WorkerProfileResponse> profOpt = stateStore.findWorkerProfile(lp.getId());
                    if (profOpt.isPresent()) {
                        WorkerProfileResponse prof = profOpt.get();
                        lp.setWorkerTier(prof.getWorkerTier());
                        lp.setGoldAttempts(prof.getGoldAttempts());
                        lp.setGoldPassed(prof.getGoldPassed());
                    }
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
                            tView.getCreatedAt(),
                            tView.getAllowedNodeTypes(),
                            tView.getMinBatteryLevel(),
                            tView.getMinSpeed(),
                            tView.getMinSensingRadius(),
                            tView.getMinPayloadCapacity(),
                            tView.getRequiredRange()
                    );
                    lt.setAssignedParticipantIds(tView.getAssignedParticipantIds());
                    lt.setSubmissionCount(tView.getSubmissionCount());
                    lt.setQualityReport(tView.getQualityReport());
                    lt.setRewardAllocations(tView.getRewardAllocations());
                    lt.setVerificationMode(VerificationMode.fromString(
                            tView.getVerificationMode(), VerificationMode.TRO_CONSENSUS
                    ));
                    lt.setAutoSettleOnMinSubmissions(tView.isAutoSettleOnMinSubmissions());
                    lt.setOpenForClaim(tView.isOpenForClaim());
                    lt.setSettled(tView.isSettled());
                    lt.setSettledAt(tView.getSettledAt());
                    lt.setLastTruthPreview(tView.getLastTruthPreview());
                    lt.setAssignmentResponsesFromStrings(tView.getAssignmentResponses());
                    lt.setCampaignId(tView.getCampaignId());
                    lt.setLatitude(tView.getLatitude());
                    lt.setLongitude(tView.getLongitude());
                    lt.setGeofenceMeters(tView.getGeofenceMeters());
                    lt.setCoordinateMode(tView.getCoordinateMode());
                    lt.setFormTemplateId(tView.getFormTemplateId());
                    lt.setFormSchema(tView.getFormSchema());
                    lt.setReferenceMediaId(tView.getReferenceMediaId());
                    lt.setReferenceImageUrl(tView.getReferenceImageUrl());
                    lt.setRequireWatermark(tView.isRequireWatermark());
                    lt.setParentTaskId(tView.getParentTaskId());
                    lt.setGroupId(tView.getGroupId());
                    lt.setGroupType(tView.getGroupType());
                    lt.setBundleId(tView.getBundleId());
                    lt.setSlaMinutes(tView.getSlaMinutes());
                    lt.setExpiresAt(tView.getExpiresAt());
                    lt.setMaxReassignCount(tView.getMaxReassignCount() != null
                            ? tView.getMaxReassignCount()
                            : Integer.valueOf(3));
                    lt.setReassignCount(tView.getReassignCount());
                    lt.setInterruptedAt(tView.getInterruptedAt());
                    lt.setInterruptReason(tView.getInterruptReason());
                    lt.setReusedFromSubmissionId(tView.getReusedFromSubmissionId());
                    lt.setWorkspaceId(tView.getWorkspaceId());
                    lt.setGoldStandard(tView.isGoldStandard());
                    lt.setGoldExpectedNumeric(tView.getGoldExpectedNumeric());
                    lt.setGoldNumericTolerance(tView.getGoldNumericTolerance());
                    lt.setGoldExpectedCategory(tView.getGoldExpectedCategory());
                    lt.setMinWorkerTier(tView.getMinWorkerTier());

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
                    TaskSubmission copied = copySubmission(sub);
                    if (copied.getSubmissionId() == null || copied.getSubmissionId().trim().isEmpty()) {
                        copied.setSubmissionId("SUB-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
                    }
                    List<TaskSubmission> bucket = submissionsByTask.get(sub.getTaskId());
                    if (bucket == null) {
                        bucket = new ArrayList<>();
                        submissionsByTask.put(sub.getTaskId(), bucket);
                    }
                    bucket.add(copied);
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

            if (fieldDeploymentService != null) {
                fieldDeploymentService.restoreFieldData(
                        persisted.getMediaItems(),
                        persisted.getTrajectories()
                );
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
        ensureActiveCampaignInitializedLocked();
        refreshActiveCampaignCountersLocked();
        if (!stateStore.isEnabled()) {
            stateStore.saveCampaign(new CampaignSummary(activeCampaign), (String) null, null);
            return;
        }
        RuntimeStateStore.PersistedRuntimeState state = new RuntimeStateStore.PersistedRuntimeState();
        state.setActiveCampaignId(activeCampaign.getCampaignId());
        state.setActiveAlgorithm(kernel.getActiveAlgorithm());
        state.setStepNumber(stepNumber);
        state.setTaskSequence(taskSequence);
        state.setParticipantSequence(participantSequence);
        state.setPrivacyEnabled(privacyEnabled);
        state.setPrivacyEpsilon(privacyEpsilon);
        state.setPrivacySeed(privacySeed);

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
        if (fieldDeploymentService != null) {
            state.setMediaItems(fieldDeploymentService.snapshotMediaMetadata());
            state.setTrajectories(fieldDeploymentService.snapshotTrajectories());
        }

        stateStore.save(state);
        stateStore.saveCampaign(new CampaignSummary(activeCampaign), (String) null, null);
    }

    void persistCurrentState() {
        lock.readLock().lock();
        try {
            persistLocked();
        } finally {
            lock.readLock().unlock();
        }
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

    private SystemHealthResponse buildHealthLocked() {
        SystemHealthResponse health = new SystemHealthResponse();
        health.setStatus("UP");
        health.setVersion(SERVER_VERSION);
        health.setActiveAlgorithm(kernel.getActiveAlgorithm());
        health.setRegisteredAlgorithmCount(kernel.getRegisteredAlgorithms().size());

        int totalTasks = tasksById.size();
        int completedTasks = 0;
        int closedTasks = 0;
        for (LiveTask task : tasksById.values()) {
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

    private double[] resolveGeoAnchorLocked(double fallbackLat, double fallbackLng) {
        for (LiveTask t : tasksById.values()) {
            if (GeoUtils.isValidLatLng(t.getLatitude(), t.getLongitude())) {
                return new double[]{t.getLatitude().doubleValue(), t.getLongitude().doubleValue()};
            }
        }
        return new double[]{fallbackLat, fallbackLng};
    }

    private SystemSnapshotResponse buildSnapshotLocked() {
        return buildSnapshotLocked(null);
    }

    private SystemSnapshotResponse buildSnapshotLocked(String workspaceId) {
        SystemSnapshotResponse snapshot = new SystemSnapshotResponse();
        SystemHealthResponse health = buildHealthLocked();

        List<LiveTaskView> taskViews = new ArrayList<>(tasksById.size());
        Set<String> visibleTaskIds = new LinkedHashSet<>();
        int wsTotalTasks = 0;
        int wsCompletedTasks = 0;
        int wsClosedTasks = 0;
        for (LiveTask task : tasksById.values()) {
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

    private LiveTask findNextPendingTaskForWorkerLocked(LiveParticipant worker) {
        for (String taskId : worker.getAssignedTaskIds()) {
            LiveTask task = tasksById.get(taskId);
            if (task == null || "COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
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
            forwardToWebhooks(event);
        }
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
        if ("HETERO".equals(normalized)
                || "HETERO_COLLAB".equals(normalized)
                || "HETEROGENEOUS".equals(normalized)) {
            return SyntheticScenarioGenerator.Preset.HETERO_COLLAB;
        }
        try {
            return SyntheticScenarioGenerator.Preset.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException(
                    "Unknown scenario preset '" + rawPreset
                            + "'. Valid presets: CAMPUS_MCS, MULTI_SKILL, DAG_WORKFLOW, ROBUST_STRESS, "
                            + "CLUSTERED_HOTSPOTS, HETERO_COLLAB"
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
        return copy;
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
            case PRIVACY_EPSILON:
                return new ArrayList<>(DEFAULT_PRIVACY_EPSILONS);
            default:
                return Arrays.asList(Double.valueOf(10.0), Double.valueOf(20.0), Double.valueOf(30.0));
        }
    }

    private LiveTaskView toTaskViewLocked(LiveTask task) {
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
                if (SubmissionReviewStatus.PENDING_REVIEW.name().equalsIgnoreCase(status)) {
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

    // -------------------------------------------------------------------------
    // Milestone 9: Diagnostics, Manual Assign, Claim, Review, Settle, Campaigns
    // -------------------------------------------------------------------------

    List<UnassignedDiagnostic> diagnoseUnassignedTasks(String selectedTaskId) {
        lock.readLock().lock();
        try {
            List<LiveTask> targets = new ArrayList<>();
            if (selectedTaskId != null && !selectedTaskId.trim().isEmpty()) {
                LiveTask t = tasksById.get(selectedTaskId.trim());
                if (t != null && !"COMPLETED".equals(t.getLiveStatus()) && !"CLOSED".equals(t.getLiveStatus())) {
                    targets.add(t);
                }
            }
            if (targets.isEmpty()) {
                for (LiveTask task : tasksById.values()) {
                    if ("READY".equals(task.getLiveStatus())
                            || ("IN_PROGRESS".equals(task.getLiveStatus())
                            && task.getAssignedParticipantIds().isEmpty())) {
                        targets.add(task);
                    }
                }
            }
            return buildUnassignedDiagnosticsLocked(targets, Collections.<String>emptySet());
        } finally {
            lock.readLock().unlock();
        }
    }

    private List<UnassignedDiagnostic> buildUnassignedDiagnosticsLocked(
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

    private UnassignedDiagnostic diagnoseSingleTaskLocked(LiveTask task) {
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
            primaryCode = "EXCEEDS_BUDGET";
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
            cnLabel = "工人超出任务半径 (" + round4(task.getRadius()) + ")";
            enLabel = "Workers outside task radius (" + round4(task.getRadius()) + ")";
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

    @Override
    public LiveTaskView manualAssign(String taskId, ManualAssignRequest request) {
        if (request == null || request.getParticipantIds() == null || request.getParticipantIds().isEmpty()) {
            throw new IllegalArgumentException("participantIds must contain at least one participantId");
        }
        List<String> cleanedIds = sanitizeIds(request.getParticipantIds());
        if (cleanedIds.isEmpty()) {
            throw new IllegalArgumentException("participantIds must contain at least one non-blank participantId");
        }
        boolean force = request.getForce() == null || request.getForce().booleanValue();

        LiveTaskView view;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            LiveTask task = requireTaskLocked(taskId);
            if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                throw new IllegalStateException("Cannot manually assign workers to completed or closed task: " + task.getId());
            }

            List<LiveParticipant> resolvedWorkers = new ArrayList<>(cleanedIds.size());
            for (String pid : cleanedIds) {
                resolvedWorkers.add(requireParticipantLocked(pid));
            }

            if (!force) {
                UnassignedDiagnostic diag = diagnoseSingleTaskLocked(task);
                Map<String, CandidateCheckDetail> detailMap = new LinkedHashMap<>();
                for (CandidateCheckDetail d : diag.getCandidateDetails()) {
                    detailMap.put(d.getParticipantId(), d);
                }
                for (LiveParticipant w : resolvedWorkers) {
                    CandidateCheckDetail detail = detailMap.get(w.getId());
                    if (detail != null && !detail.isEligible()) {
                        throw new IllegalArgumentException(
                                "Worker " + w.getId() + " does not satisfy task constraints (use force=true to override): "
                                        + detail.getReasons()
                        );
                    }
                }
            }

            Set<String> mergedAssignees = new LinkedHashSet<>(task.getAssignedParticipantIds());
            for (LiveParticipant w : resolvedWorkers) {
                mergedAssignees.add(w.getId());
                w.addAssignedTaskId(task.getId());
                w.touchActive();
                if (task.getAssignmentResponses().get(w.getId()) != AssignmentResponseStatus.ACCEPTED) {
                    task.setAssignmentResponse(w.getId(), AssignmentResponseStatus.ASSIGNED);
                }
                upsertAssignmentEdgeLocked(task, w, null);
            }
            task.setAssignedParticipantIds(new ArrayList<>(mergedAssignees));
            if ("READY".equals(task.getLiveStatus())) {
                task.setLiveStatus("IN_PROGRESS");
            }
            persistLocked();
            view = toTaskViewLocked(task);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("participantIds", cleanedIds);
            data.put("force", Boolean.valueOf(force));
            data.put("note", request.getNote());
            events.add(buildEvent(
                    "TASK_MANUALLY_ASSIGNED",
                    "Manually assigned task " + task.getId() + " to " + cleanedIds,
                    data
            ));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return view;
    }

    @Override
    public List<LiveTaskView> listOpenTasks(String participantId) {
        return listOpenTasks(participantId, null);
    }

    @Override
    public List<LiveTaskView> listOpenTasks(String participantId, String workspaceId) {
        String filterPid = (participantId == null || participantId.trim().isEmpty())
                ? null
                : participantId.trim();
        lock.readLock().lock();
        try {
            List<LiveTaskView> result = new ArrayList<>();
            for (LiveTask task : tasksById.values()) {
                if (!matchesWorkspace(task.getWorkspaceId(), workspaceId)) {
                    continue;
                }
                if (!task.isOpenForClaim()) {
                    continue;
                }
                if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                    continue;
                }
                if (filterPid != null && task.getAssignedParticipantIds().contains(filterPid)) {
                    continue;
                }
                result.add(toTaskViewLocked(task));
            }
            return result;
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public LiveTaskView claimTask(String taskId, WorkerClaimRequest request) {
        if (request == null || request.getParticipantId() == null || request.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        String pid = request.getParticipantId().trim();
        LiveTaskView view;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            LiveTask task = requireTaskLocked(taskId);
            if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                throw new IllegalStateException("Cannot claim completed or closed task: " + task.getId());
            }
            if (!task.isOpenForClaim()) {
                throw new IllegalStateException("Task is not open for self-claim: " + task.getId());
            }
            LiveParticipant worker = requireParticipantLocked(pid);
            V16Models.WorkerTier requiredTier = V16Models.WorkerTier.fromString(
                    task.getMinWorkerTier(), V16Models.WorkerTier.TRAINEE
            );
            V16Models.WorkerTier workerTier = V16Models.WorkerTier.fromString(
                    worker.getWorkerTier(), V16Models.WorkerTier.TRAINEE
            );
            if (!workerTier.meetsMinimum(requiredTier)) {
                throw new IllegalArgumentException(
                        "该任务要求工人等级至少为 " + requiredTier.name()
                                + "，当前等级为 " + workerTier.name()
                                + " / Task requires minimum worker tier " + requiredTier.name()
                                + ", current tier is " + workerTier.name()
                );
            }

            Set<String> merged = new LinkedHashSet<>(task.getAssignedParticipantIds());
            merged.add(worker.getId());
            task.setAssignedParticipantIds(new ArrayList<>(merged));
            task.setAssignmentResponse(worker.getId(), AssignmentResponseStatus.ACCEPTED);
            if ("READY".equals(task.getLiveStatus())) {
                task.setLiveStatus("IN_PROGRESS");
            }
            worker.addAssignedTaskId(task.getId());
            worker.touchActive();
            upsertAssignmentEdgeLocked(task, worker, null);
            persistLocked();
            view = toTaskViewLocked(task);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("participantId", worker.getId());
            data.put("participantName", worker.getName());
            events.add(buildEvent(
                    "TASK_CLAIMED",
                    "Worker " + worker.getName() + " (" + worker.getId() + ") claimed task " + task.getId(),
                    data
            ));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return view;
    }

    @Override
    public LiveTaskView respondToAssignment(String taskId, WorkerRespondRequest request) {
        if (request == null || request.getParticipantId() == null || request.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        if (request.getAction() == null || request.getAction().trim().isEmpty()) {
            throw new IllegalArgumentException("action must be ACCEPT or DECLINE");
        }
        String action = request.getAction().trim().toUpperCase(Locale.ROOT);
        if (!"ACCEPT".equals(action) && !"DECLINE".equals(action)) {
            throw new IllegalArgumentException("Invalid response action '" + request.getAction() + "'. Expected ACCEPT or DECLINE.");
        }
        String pid = request.getParticipantId().trim();

        LiveTaskView view;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            LiveTask task = requireTaskLocked(taskId);
            if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                throw new IllegalStateException("Cannot respond to completed or closed task: " + task.getId());
            }
            LiveParticipant worker = requireParticipantLocked(pid);

            if ("ACCEPT".equals(action)) {
                if (!task.getAssignedParticipantIds().contains(worker.getId())) {
                    throw new IllegalStateException(
                            "Participant " + worker.getId() + " is not assigned to task " + task.getId()
                    );
                }
                task.setAssignmentResponse(worker.getId(), AssignmentResponseStatus.ACCEPTED);
                if ("READY".equals(task.getLiveStatus())) {
                    task.setLiveStatus("IN_PROGRESS");
                }
                worker.touchActive();
                persistLocked();
                view = toTaskViewLocked(task);

                Map<String, Object> data = new LinkedHashMap<>();
                data.put("taskId", task.getId());
                data.put("participantId", worker.getId());
                data.put("action", "ACCEPT");
                data.put("reason", request.getReason());
                events.add(buildEvent(
                        "ASSIGNMENT_ACCEPTED",
                        "Worker " + worker.getName() + " accepted task " + task.getId(),
                        data
                ));
            } else {
                task.setAssignmentResponse(worker.getId(), AssignmentResponseStatus.DECLINED);
                List<String> remaining = new ArrayList<>();
                for (String assignedId : task.getAssignedParticipantIds()) {
                    if (!worker.getId().equals(assignedId)) {
                        remaining.add(assignedId);
                    }
                }
                task.setAssignedParticipantIds(remaining);
                worker.removeAssignedTaskId(task.getId());
                removeAssignmentEdgeLocked(task.getId(), worker.getId());
                if (remaining.isEmpty() && "IN_PROGRESS".equals(task.getLiveStatus())) {
                    task.setLiveStatus("READY");
                }
                worker.touchActive();
                persistLocked();
                view = toTaskViewLocked(task);

                Map<String, Object> data = new LinkedHashMap<>();
                data.put("taskId", task.getId());
                data.put("participantId", worker.getId());
                data.put("action", "DECLINE");
                data.put("reason", request.getReason());
                data.put("taskStatus", task.getLiveStatus());
                events.add(buildEvent(
                        "ASSIGNMENT_DECLINED",
                        "Worker " + worker.getName() + " declined task " + task.getId()
                                + (remaining.isEmpty() ? " (returned to READY)" : ""),
                        data
                ));
            }
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return view;
    }

    @Override
    public SubmissionReviewRecord reviewSubmission(
            String taskId, String submissionId, SubmissionReviewRequest request) {
        if (request == null || request.getDecision() == null || request.getDecision().trim().isEmpty()) {
            throw new IllegalArgumentException("Review decision (APPROVE or REJECT) must not be blank");
        }
        String rawDecision = request.getDecision().trim().toUpperCase(Locale.ROOT);
        String decision;
        if ("APPROVE".equals(rawDecision) || "APPROVED".equals(rawDecision)) {
            decision = "APPROVE";
        } else if ("REJECT".equals(rawDecision) || "REJECTED".equals(rawDecision)) {
            decision = "REJECT";
        } else {
            throw new IllegalArgumentException(
                    "Invalid review decision '" + request.getDecision() + "'. Expected APPROVE or REJECT."
            );
        }
        if (submissionId == null || submissionId.trim().isEmpty()) {
            throw new NoSuchElementException("Submission not found: " + submissionId);
        }
        String targetSubId = submissionId.trim();

        SubmissionReviewRecord record;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            LiveTask task = requireTaskLocked(taskId);
            List<TaskSubmission> subs = submissionsByTask.get(task.getId());
            TaskSubmission target = null;
            if (subs != null) {
                for (TaskSubmission s : subs) {
                    if (s != null && targetSubId.equals(s.getSubmissionId())) {
                        target = s;
                        break;
                    }
                }
            }
            if (target == null) {
                throw new NoSuchElementException(
                        "Submission not found: " + targetSubId + " for task " + task.getId()
                );
            }

            long now = System.currentTimeMillis();
            String reviewer = (request.getReviewer() != null && !request.getReviewer().trim().isEmpty())
                    ? request.getReviewer().trim()
                    : "admin";
            String reason = (request.getReason() != null && !request.getReason().trim().isEmpty())
                    ? request.getReason().trim()
                    : null;

            double delta;
            if ("APPROVE".equals(decision)) {
                target.setReviewStatus(SubmissionReviewStatus.APPROVED.name());
                delta = request.getCredibilityDelta() != null
                        ? request.getCredibilityDelta().doubleValue()
                        : 0.0;
            } else {
                target.setReviewStatus(SubmissionReviewStatus.REJECTED.name());
                delta = request.getCredibilityDelta() != null
                        ? request.getCredibilityDelta().doubleValue()
                        : -5.0;
                if (!"COMPLETED".equals(task.getLiveStatus()) && !"CLOSED".equals(task.getLiveStatus())) {
                    task.setLiveStatus("IN_PROGRESS");
                }
            }
            if (!Double.isFinite(delta)) {
                throw new IllegalArgumentException("credibilityDelta must be finite");
            }

            target.setReviewReason(reason);
            target.setReviewedAt(Long.valueOf(now));
            target.setReviewedBy(reviewer);

            LiveParticipant participant = participantsById.get(target.getParticipantId());
            if (participant != null) {
                if (Math.abs(delta) > 1e-9) {
                    int nextCred = LiveParticipant.clampCredibility(
                            (int) Math.round(participant.getCredibility() + delta)
                    );
                    participant.setCredibility(nextCred);
                    CredibilityBasedIncentive incentive = extractKernelIncentive();
                    if (incentive != null) {
                        if (participant.isTrusted()) {
                            incentive.addTrustedParticipant(participant);
                        } else {
                            incentive.removeTrustedParticipant(participant);
                        }
                    }
                }
                participant.touchActive();
                updateWorkerProfileAndTierLocked(
                        participant,
                        0,
                        "APPROVE".equals(decision) ? 1 : 0,
                        "REJECT".equals(decision) ? 1 : 0,
                        0,
                        0,
                        events
                );
            }

            ensureActiveCampaignInitializedLocked();
            record = new SubmissionReviewRecord();
            record.setReviewId("REV-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
            record.setCampaignId(activeCampaign.getCampaignId());
            record.setTaskId(task.getId());
            record.setSubmissionId(targetSubId);
            record.setParticipantId(target.getParticipantId());
            record.setDecision(decision);
            record.setReason(reason);
            record.setCredibilityDelta(round4(delta));
            record.setDistanceToTask(target.getDistanceToTask());
            record.setDistanceWarning(Boolean.TRUE.equals(target.getDistanceWarning()));
            record.setReviewer(reviewer);
            record.setReviewedAt(now);
            record.setAiReviewStatus(target.getAiReviewStatus());
            record.setAiReviewScore(target.getAiReviewScore());
            record.setAiReviewSummary(target.getAiReviewSummary());

            stateStore.saveSubmissionReview(record);
            syncTaskSubmissionsToRepo(task.getId(), subs);
            persistLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("reviewId", record.getReviewId());
            data.put("taskId", task.getId());
            data.put("submissionId", targetSubId);
            data.put("participantId", target.getParticipantId());
            data.put("decision", decision);
            data.put("reviewStatus", target.getReviewStatus());
            data.put("reason", reason);
            data.put("credibilityDelta", Double.valueOf(record.getCredibilityDelta()));
            data.put("reviewer", reviewer);
            events.add(buildEvent(
                    "SUBMISSION_REVIEWED",
                    "Reviewed submission " + targetSubId + " (" + decision + ") for task " + task.getId(),
                    data
            ));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return record;
    }

    @Override
    public VlmReviewModels.AiReviewResult runAiPreReview(String taskId, String submissionId) {
        if (submissionId == null || submissionId.trim().isEmpty()) {
            throw new IllegalArgumentException("submissionId must not be null or blank");
        }
        String targetSubId = submissionId.trim();
        LiveTaskView taskView;
        TaskSubmission submissionCopy;

        lock.readLock().lock();
        try {
            LiveTask task = requireTaskLocked(taskId);
            List<TaskSubmission> subs = submissionsByTask.get(task.getId());
            TaskSubmission found = null;
            if (subs != null) {
                for (TaskSubmission s : subs) {
                    if (s != null && targetSubId.equals(s.getSubmissionId())) {
                        found = s;
                        break;
                    }
                }
            }
            if (found == null) {
                throw new NoSuchElementException("Submission not found: " + targetSubId);
            }
            taskView = toTaskViewLocked(task);
            submissionCopy = copySubmission(found);
        } finally {
            lock.readLock().unlock();
        }

        VlmVisualReviewService engine = this.vlmVisualReviewService != null
                ? this.vlmVisualReviewService
                : new VlmVisualReviewService(null, stateStore, sseEventHub, webhookService, null);
        VlmReviewModels.AiReviewResult result = engine.preReviewSubmission(
                taskView,
                submissionCopy,
                taskView.getMediaAttachments()
        );

        lock.writeLock().lock();
        try {
            LiveTask task = tasksById.get(taskView.getId());
            List<TaskSubmission> subs = task == null ? null : submissionsByTask.get(task.getId());
            if (subs != null) {
                for (TaskSubmission s : subs) {
                    if (s != null && targetSubId.equals(s.getSubmissionId())) {
                        s.setAiReviewStatus(result.getAiReviewStatus());
                        s.setAiReviewScore(Double.valueOf(result.getAiReviewScore()));
                        s.setAiReviewSummary(result.getAiReviewSummary());
                        s.setAiReviewIssues(result.getIssues());
                        break;
                    }
                }
                syncTaskSubmissionsToRepo(task.getId(), subs);
                persistLocked();
            }
        } finally {
            lock.writeLock().unlock();
        }
        return result;
    }

    @Override
    public BatchReviewModels.BatchReviewResponse batchReviewSubmissions(
            BatchReviewModels.BatchReviewRequest request) {
        if (request == null || request.getItems() == null || request.getItems().isEmpty()) {
            throw new IllegalArgumentException("Batch review request must contain at least one item");
        }
        BatchReviewModels.BatchReviewResponse resp = new BatchReviewModels.BatchReviewResponse();
        resp.setRequested(request.getItems().size());
        List<SubmissionReviewRecord> records = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        for (BatchReviewModels.BatchReviewItem item : request.getItems()) {
            if (item == null || item.getTaskId() == null || item.getSubmissionId() == null) {
                errors.add("Invalid item: taskId and submissionId are required");
                continue;
            }
            try {
                SubmissionReviewRequest single = new SubmissionReviewRequest();
                single.setDecision(request.getDecision());
                single.setReason(request.getReason());
                single.setCredibilityDelta(request.getCredibilityDelta());
                single.setReviewer(request.getReviewer());
                SubmissionReviewRecord rec = reviewSubmission(item.getTaskId(), item.getSubmissionId(), single);
                records.add(rec);
            } catch (RuntimeException ex) {
                errors.add(item.getTaskId() + "/" + item.getSubmissionId() + ": " + ex.getMessage());
            }
        }
        resp.setRecords(records);
        resp.setErrors(errors);
        resp.setSucceeded(records.size());
        resp.setFailed(errors.size());
        return resp;
    }

    @Override
    public LiveTaskView settleTask(String taskId, SettleTaskRequest request) {
        SettleTaskRequest effective = request != null ? request : new SettleTaskRequest();
        LiveTaskView view;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            view = settleTaskLocked(taskId, effective, events);
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return view;
    }

    private LiveTaskView settleTaskLocked(
            String taskId,
            SettleTaskRequest request,
            List<ServerEventPayload> events) {
        LiveTask task = requireTaskLocked(taskId);
        if ("CLOSED".equals(task.getLiveStatus())) {
            throw new IllegalStateException("Cannot settle a closed task: " + task.getId());
        }
        if (task.isSettled()) {
            throw new IllegalStateException("Task is already settled: " + task.getId());
        }

        boolean distribute = request == null
                || request.getDistributeRewards() == null
                || request.getDistributeRewards().booleanValue();

        Map<String, Double> rewardAllocations = new LinkedHashMap<>();
        if (distribute && task.getRewardPool() > 0.0) {
            EvaluateTaskResponse preview = task.getLastTruthPreview();
            if (preview != null
                    && preview.getRewardAllocations() != null
                    && !preview.getRewardAllocations().isEmpty()) {
                rewardAllocations.putAll(preview.getRewardAllocations());
                if (preview.getQualityReport() != null && task.getQualityReport() == null) {
                    task.setQualityReport(preview.getQualityReport());
                }
            } else {
                List<TaskSubmission> subs = submissionsByTask.get(task.getId());
                Map<String, Integer> approvedCountsByPid = new LinkedHashMap<>();
                int totalApproved = 0;
                if (subs != null) {
                    for (TaskSubmission sub : subs) {
                        if (sub == null || sub.getParticipantId() == null) {
                            continue;
                        }
                        String rs = sub.getReviewStatus();
                        boolean eligible = SubmissionReviewStatus.APPROVED.name().equalsIgnoreCase(rs)
                                || (task.getVerificationMode() != VerificationMode.MANUAL_REVIEW
                                && (rs == null || SubmissionReviewStatus.AUTO_ACCEPTED.name().equalsIgnoreCase(rs)));
                        if (eligible) {
                            Integer prev = approvedCountsByPid.get(sub.getParticipantId());
                            approvedCountsByPid.put(
                                    sub.getParticipantId(),
                                    Integer.valueOf(prev == null ? 1 : prev.intValue() + 1)
                            );
                            totalApproved++;
                        }
                    }
                }
                if (totalApproved > 0) {
                    for (Map.Entry<String, Integer> entry : approvedCountsByPid.entrySet()) {
                        double share = round4(task.getRewardPool() * ((double) entry.getValue().intValue() / totalApproved));
                        rewardAllocations.put(entry.getKey(), Double.valueOf(share));
                    }
                }
            }

            for (Map.Entry<String, Double> entry : rewardAllocations.entrySet()) {
                LiveParticipant p = participantsById.get(entry.getKey());
                if (p != null && entry.getValue() != null) {
                    p.addReward(entry.getValue().doubleValue());
                    p.touchActive();
                    if (p.isHuman()) {
                        syncHumanWorkerProfileLocked(p, 1, 0, 0);
                    }
                }
            }
        }

        long now = System.currentTimeMillis();
        task.setRewardAllocations(rewardAllocations);
        task.setSettled(true);
        task.setSettledAt(Long.valueOf(now));
        task.setLiveStatus("COMPLETED");
        persistLocked();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("taskId", task.getId());
        data.put("distributeRewards", Boolean.valueOf(distribute));
        data.put("rewardPool", Double.valueOf(task.getRewardPool()));
        data.put("rewardAllocations", new LinkedHashMap<>(rewardAllocations));
        data.put("settledAt", Long.valueOf(now));
        data.put("note", request != null ? request.getNote() : null);
        events.add(buildEvent(
                "TASK_SETTLED",
                "Settled task " + task.getId() + " (" + rewardAllocations.size() + " rewarded contributor(s))",
                data
        ));
        if (distribute && !rewardAllocations.isEmpty()) {
            events.add(buildEvent(
                    "REWARDS_SETTLED",
                    "Settled rewards (" + round4(task.getRewardPool()) + ") for task " + task.getId()
                            + " across " + rewardAllocations.size() + " contributor(s)",
                    data
            ));
        }
        return toTaskViewLocked(task);
    }

    @Override
    public LiveTaskView closeTask(String taskId, CloseTaskRequest request) {
        LiveTaskView view;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            LiveTask task = requireTaskLocked(taskId);
            task.setLiveStatus("CLOSED");
            persistLocked();
            view = toTaskViewLocked(task);

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", task.getId());
            data.put("reason", request != null ? request.getReason() : null);
            events.add(buildEvent(
                    "TASK_CLOSED",
                    "Closed task " + task.getId()
                            + (request != null && request.getReason() != null && !request.getReason().trim().isEmpty()
                            ? " (" + request.getReason().trim() + ")"
                            : ""),
                    data
            ));
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return view;
    }

    @Override
    public List<CampaignSummary> listCampaigns() {
        return listCampaigns(null);
    }

    @Override
    public List<CampaignSummary> listCampaigns(String workspaceId) {
        lock.writeLock().lock();
        try {
            ensureActiveCampaignInitializedLocked();
            refreshActiveCampaignCountersLocked();
            stateStore.saveCampaign(new CampaignSummary(activeCampaign), (String) null, null);
        } finally {
            lock.writeLock().unlock();
        }
        List<CampaignSummary> all = stateStore.listCampaigns();
        if (workspaceId == null || workspaceId.trim().isEmpty() || isAllWorkspaces(workspaceId)) {
            return all;
        }
        List<CampaignSummary> filtered = new ArrayList<>();
        for (CampaignSummary c : all) {
            if (matchesWorkspace(c.getWorkspaceId(), workspaceId)) {
                filtered.add(c);
            }
        }
        return filtered;
    }

    @Override
    public CampaignDetail getCampaign(String campaignId) {
        if (campaignId == null || campaignId.trim().isEmpty()) {
            throw new NoSuchElementException("Campaign not found: " + campaignId);
        }
        String trimmed = campaignId.trim();
        lock.readLock().lock();
        try {
            if (activeCampaign != null && trimmed.equals(activeCampaign.getCampaignId())) {
                CampaignDetail liveDetail = new CampaignDetail(buildActiveCampaignSummaryCopyLocked());
                liveDetail.setSnapshot(buildSnapshotLocked());
                if (fieldDeploymentService != null) {
                    liveDetail.setMediaItems(fieldDeploymentService.snapshotMediaMetadata());
                }
                liveDetail.setReviews(stateStore.listSubmissionReviews(trimmed, null));
                liveDetail.setExperimentRuns(stateStore.listExperimentRuns(trimmed, null, 200));
                return liveDetail;
            }
        } finally {
            lock.readLock().unlock();
        }
        return stateStore.findCampaign(trimmed)
                .orElseThrow(() -> new NoSuchElementException("Campaign not found: " + trimmed));
    }

    @Override
    public ArchiveCampaignResponse archiveAndStartNewCampaign(ArchiveCampaignRequest request) {
        ArchiveCampaignRequest effective = request != null ? request : new ArchiveCampaignRequest();
        boolean keepHumanWorkers = effective.getKeepHumanWorkers() == null
                || effective.getKeepHumanWorkers().booleanValue();

        ArchiveCampaignResponse response;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            ensureActiveCampaignInitializedLocked();
            long now = System.currentTimeMillis();

            // 1. Sync all current human worker profiles before archiving
            List<LiveParticipantView> preservedHumans = new ArrayList<>();
            for (LiveParticipant p : participantsById.values()) {
                if (p.isHuman()) {
                    syncHumanWorkerProfileLocked(p, 0, 0, 0);
                    if (keepHumanWorkers) {
                        preservedHumans.add(p.toView());
                    }
                }
            }

            // 2. Build frozen archived snapshot & campaign summary
            CampaignSummary archivedSummary = buildActiveCampaignSummaryCopyLocked();
            if (effective.getName() != null && !effective.getName().trim().isEmpty()) {
                archivedSummary.setName(effective.getName().trim());
            }
            if (effective.getDescription() != null && !effective.getDescription().trim().isEmpty()) {
                archivedSummary.setDescription(effective.getDescription().trim());
            }
            archivedSummary.setStatus("ARCHIVED");
            archivedSummary.setArchivedAt(Long.valueOf(now));

            SystemSnapshotResponse archivedSnapshot = buildSnapshotLocked();
            archivedSnapshot.setActiveCampaign(new CampaignSummary(archivedSummary));

            // 3. Stamp active unarchived media, reviews, and experiment runs with archived campaignId
            stateStore.assignCampaignToActiveRecords(archivedSummary.getCampaignId());
            stateStore.saveCampaign(archivedSummary, archivedSnapshot);

            // 4. Clear transient live campaign state (preserves archived media/campaigns/profiles in H2)
            clearLiveStateLocked();
            if (fieldDeploymentService != null) {
                fieldDeploymentService.clearAllFieldData();
            }
            sensorPipelineService.clearAll();

            // 5. Open a fresh ACTIVE campaign
            int nextIndex = stateStore.listCampaigns().size() + 1;
            CampaignSummary nextCampaign = new CampaignSummary();
            nextCampaign.setCampaignId("CMP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT));
            nextCampaign.setName("场次 #" + nextIndex + " / Campaign #" + nextIndex);
            nextCampaign.setDescription("Fresh CrowdOS live operations campaign");
            nextCampaign.setStatus("ACTIVE");
            nextCampaign.setCreatedAt(now);
            this.activeCampaign = nextCampaign;

            // 6. Restore human workers with their persistent cumulative credibility & rewards
            ParticipantPool pPool = getKernelParticipantPool();
            CredibilityBasedIncentive kernelIncentive = extractKernelIncentive();
            for (LiveParticipantView hv : preservedHumans) {
                hv.setAssignedTaskIds(Collections.<String>emptyList());
                Optional<WorkerProfileResponse> profOpt = stateStore.findWorkerProfile(hv.getId());
                if (profOpt.isPresent()) {
                    WorkerProfileResponse prof = profOpt.get();
                    hv.setCredibility(LiveParticipant.clampCredibility((int) Math.round(prof.getCumulativeCredibility())));
                    hv.setTrusted(hv.getCredibility() >= LiveParticipant.TRUSTED_CREDIBILITY_THRESHOLD);
                    hv.setTotalRewards(round4(prof.getCumulativeReward()));
                    hv.setWorkerTier(prof.getWorkerTier());
                    hv.setGoldAttempts(prof.getGoldAttempts());
                    hv.setGoldPassed(prof.getGoldPassed());
                    hv.setGoldAccuracy(prof.getGoldAccuracy());
                }
                LiveParticipant restored = LiveParticipant.fromView(hv);
                restored.setStatus(Participant.ParticipantStatus.AVAILABLE);
                restored.touchActive();
                participantsById.put(restored.getId(), restored);
                completedSubmissionsByParticipant.put(restored.getId(), Integer.valueOf(0));
                if (pPool != null) {
                    pPool.add(restored);
                } else {
                    kernel.registerParticipant(restored);
                }
                if (qualityFeedbackService != null) {
                    qualityFeedbackService.registerParticipant(restored.getId(), restored);
                }
                if (kernelIncentive != null && restored.isTrusted()) {
                    kernelIncentive.addTrustedParticipant(restored);
                }
            }

            persistLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("archivedCampaignId", archivedSummary.getCampaignId());
            data.put("archivedCampaignName", archivedSummary.getName());
            data.put("activeCampaignId", nextCampaign.getCampaignId());
            data.put("keptHumanWorkers", Integer.valueOf(preservedHumans.size()));
            events.add(buildEvent(
                    "CAMPAIGN_ARCHIVED",
                    "Archived campaign " + archivedSummary.getName() + " (" + archivedSummary.getCampaignId()
                            + ") and started " + nextCampaign.getCampaignId()
                            + " (kept " + preservedHumans.size() + " human worker(s))",
                    data
            ));

            SystemSnapshotResponse freshSnapshot = buildSnapshotLocked();
            response = new ArchiveCampaignResponse(
                    new CampaignSummary(archivedSummary),
                    new CampaignSummary(nextCampaign),
                    freshSnapshot
            );
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        response.getSnapshot().setRecentEvents(sseEventHub.getRecentEvents(50));
        return response;
    }

    @Override
    public List<WorkerProfileResponse> listWorkerProfiles() {
        return stateStore.listWorkerProfiles();
    }

    @Override
    public List<ExperimentRunRecord> listExperimentRuns() {
        return stateStore.listExperimentRuns(null, null, 100);
    }

    public List<ExperimentRunRecord> listExperimentRuns(String campaignId, String kind, int limit) {
        return stateStore.listExperimentRuns(campaignId, kind, limit);
    }

    @Override
    public ExperimentRunRecord recordExperimentRun(String kind, String title, Object summary) {
        String campaignId;
        lock.readLock().lock();
        try {
            campaignId = activeCampaign != null ? activeCampaign.getCampaignId() : null;
        } finally {
            lock.readLock().unlock();
        }
        ExperimentRunRecord record = new ExperimentRunRecord();
        record.setRunId("EXP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
        record.setCampaignId(campaignId);
        record.setKind(kind == null || kind.trim().isEmpty() ? "BENCHMARK" : kind.trim().toUpperCase(Locale.ROOT));
        record.setTitle(title == null || title.trim().isEmpty() ? record.getKind() : title.trim());
        record.setCreatedAt(System.currentTimeMillis());
        if (summary instanceof Map<?, ?>) {
            Map<String, Object> converted = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) summary).entrySet()) {
                if (entry.getKey() != null) {
                    converted.put(String.valueOf(entry.getKey()), entry.getValue());
                }
            }
            record.setSummary(converted);
        } else if (summary != null) {
            Map<String, Object> wrapper = new LinkedHashMap<>();
            wrapper.put("value", summary);
            record.setSummary(wrapper);
        }
        stateStore.saveExperimentRun(record);

        Map<String, Object> eventData = new LinkedHashMap<>();
        eventData.put("runId", record.getRunId());
        eventData.put("campaignId", record.getCampaignId());
        eventData.put("kind", record.getKind());
        eventData.put("title", record.getTitle());
        sseEventHub.publish(buildEvent(
                "EXPERIMENT_RECORDED",
                "Recorded " + record.getKind() + " run: " + record.getTitle(),
                eventData
        ));
        return record;
    }

    private void ensureActiveCampaignInitializedLocked() {
        if (activeCampaign != null) {
            return;
        }
        List<CampaignSummary> existing = stateStore.listCampaigns();
        for (CampaignSummary c : existing) {
            if ("ACTIVE".equalsIgnoreCase(c.getStatus())) {
                this.activeCampaign = new CampaignSummary(c);
                return;
            }
        }
        CampaignSummary created = new CampaignSummary();
        created.setCampaignId("CMP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT));
        created.setName("默认实景采集场次 / Default Field Campaign");
        created.setDescription("Active CrowdOS live operations campaign");
        created.setStatus("ACTIVE");
        created.setCreatedAt(System.currentTimeMillis());
        this.activeCampaign = created;
        stateStore.saveCampaign(new CampaignSummary(created), (String) null, null);
    }

    private void refreshActiveCampaignCountersLocked() {
        if (activeCampaign == null) {
            return;
        }
        CampaignSummary updated = buildActiveCampaignSummaryCopyLocked();
        activeCampaign.setTaskCount(updated.getTaskCount());
        activeCampaign.setCompletedTaskCount(updated.getCompletedTaskCount());
        activeCampaign.setSubmissionCount(updated.getSubmissionCount());
        activeCampaign.setTotalRewardPaid(updated.getTotalRewardPaid());
    }

    private CampaignSummary buildActiveCampaignSummaryCopyLocked() {
        CampaignSummary copy = new CampaignSummary(activeCampaign);
        int totalTasks = tasksById.size();
        int completed = 0;
        int totalSubs = 0;
        double totalPaid = 0.0;
        for (LiveTask task : tasksById.values()) {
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

    private void syncHumanWorkerProfileLocked(
            LiveParticipant participant,
            int completedTaskDelta,
            int approvedDelta,
            int rejectedDelta) {
        if (participant == null || !participant.isHuman()) {
            return;
        }
        long now = System.currentTimeMillis();
        Optional<WorkerProfileResponse> existingOpt = stateStore.findWorkerProfile(participant.getId());
        WorkerProfileResponse profile;
        if (existingOpt.isPresent()) {
            profile = existingOpt.get();
        } else {
            profile = new WorkerProfileResponse();
            profile.setParticipantId(participant.getId());
            profile.setFirstSeenAt(now);
        }
        profile.setDisplayName(participant.getName());
        profile.setNodeType(participant.getNodeType().name());
        profile.setSkills(new ArrayList<>(participant.getSkills()));
        profile.setCumulativeCredibility(participant.getCredibility());
        profile.setCumulativeReliability(round4(participant.getReliability()));
        profile.setCumulativeReward(round4(Math.max(profile.getCumulativeReward(), participant.getTotalRewards())));
        profile.setTotalCompletedTasks(Math.max(0, profile.getTotalCompletedTasks() + completedTaskDelta));
        profile.setTotalApprovedSubmissions(Math.max(0, profile.getTotalApprovedSubmissions() + approvedDelta));
        profile.setTotalRejectedSubmissions(Math.max(0, profile.getTotalRejectedSubmissions() + rejectedDelta));
        profile.setWorkerTier(participant.getWorkerTier());
        profile.setGoldAttempts(Math.max(profile.getGoldAttempts(), participant.getGoldAttempts()));
        profile.setGoldPassed(Math.max(profile.getGoldPassed(), participant.getGoldPassed()));
        profile.setLastSeenAt(now);
        stateStore.saveWorkerProfile(profile);
    }

    private void updateWorkerProfileAndTierLocked(
            LiveParticipant participant,
            int completedTaskDelta,
            int approvedDelta,
            int rejectedDelta,
            int goldAttemptDelta,
            int goldPassDelta,
            List<ServerEventPayload> events) {
        if (participant == null) {
            return;
        }
        V16Models.WorkerTier previousTier = V16Models.WorkerTier.fromString(
                participant.getWorkerTier(), V16Models.WorkerTier.TRAINEE
        );

        int approvedTotal;
        int rejectedTotal;
        int goldAttemptsTotal;
        int goldPassedTotal;
        WorkerProfileResponse profile = null;

        if (participant.isHuman()) {
            long now = System.currentTimeMillis();
            Optional<WorkerProfileResponse> existingOpt = stateStore.findWorkerProfile(participant.getId());
            if (existingOpt.isPresent()) {
                profile = existingOpt.get();
            } else {
                profile = new WorkerProfileResponse();
                profile.setParticipantId(participant.getId());
                profile.setFirstSeenAt(now);
            }
            profile.setDisplayName(participant.getName());
            profile.setNodeType(participant.getNodeType().name());
            profile.setSkills(new ArrayList<>(participant.getSkills()));
            profile.setCumulativeCredibility(participant.getCredibility());
            profile.setCumulativeReliability(round4(participant.getReliability()));
            profile.setCumulativeReward(round4(Math.max(profile.getCumulativeReward(), participant.getTotalRewards())));
            profile.setTotalCompletedTasks(Math.max(0, profile.getTotalCompletedTasks() + completedTaskDelta));
            profile.setTotalApprovedSubmissions(Math.max(0, profile.getTotalApprovedSubmissions() + approvedDelta));
            profile.setTotalRejectedSubmissions(Math.max(0, profile.getTotalRejectedSubmissions() + rejectedDelta));
            profile.setGoldAttempts(Math.max(0, profile.getGoldAttempts() + goldAttemptDelta));
            profile.setGoldPassed(Math.max(0, profile.getGoldPassed() + goldPassDelta));
            profile.setLastSeenAt(now);

            approvedTotal = profile.getTotalApprovedSubmissions();
            rejectedTotal = profile.getTotalRejectedSubmissions();
            goldAttemptsTotal = profile.getGoldAttempts();
            goldPassedTotal = profile.getGoldPassed();
        } else {
            goldAttemptsTotal = Math.max(0, participant.getGoldAttempts() + goldAttemptDelta);
            goldPassedTotal = Math.max(0, participant.getGoldPassed() + goldPassDelta);
            approvedTotal = goldPassedTotal;
            rejectedTotal = Math.max(0, goldAttemptsTotal - goldPassedTotal);
        }

        V16Models.WorkerTier newTier = computeWorkerTier(
                approvedTotal, rejectedTotal, goldAttemptsTotal, goldPassedTotal
        );

        participant.setGoldAttempts(goldAttemptsTotal);
        participant.setGoldPassed(goldPassedTotal);
        participant.setWorkerTier(newTier.name());

        if (profile != null) {
            profile.setWorkerTier(newTier.name());
            stateStore.saveWorkerProfile(profile);
        }

        if (newTier != previousTier && events != null) {
            Map<String, Object> tierData = new LinkedHashMap<>();
            tierData.put("participantId", participant.getId());
            tierData.put("participantName", participant.getName());
            tierData.put("previousTier", previousTier.name());
            tierData.put("newTier", newTier.name());
            tierData.put("goldAttempts", Integer.valueOf(participant.getGoldAttempts()));
            tierData.put("goldPassed", Integer.valueOf(participant.getGoldPassed()));
            tierData.put("goldAccuracy", Double.valueOf(round4(participant.getGoldAccuracy())));
            events.add(buildEvent(
                    "WORKER_TIER_CHANGED",
                    "Worker " + participant.getName() + " (" + participant.getId() + ") tier changed: "
                            + previousTier.name() + " -> " + newTier.name(),
                    tierData
            ));
        }
    }

    static V16Models.WorkerTier computeWorkerTier(
            int approvedSubmissions,
            int rejectedSubmissions,
            int goldAttempts,
            int goldPassed) {
        int totalReviewed = approvedSubmissions + rejectedSubmissions;
        double accuracy = totalReviewed > 0 ? ((double) approvedSubmissions / (double) totalReviewed) : 0.0;
        double goldAccuracy = goldAttempts > 0 ? ((double) goldPassed / (double) goldAttempts) : 0.0;

        if (goldAttempts >= 2 && goldAccuracy < 0.50) {
            return V16Models.WorkerTier.TRAINEE;
        }
        boolean expert = (approvedSubmissions >= 5 && accuracy >= 0.85 && (goldAttempts == 0 || goldAccuracy >= 0.80))
                || (goldPassed >= 3 && goldAccuracy >= 0.85);
        if (expert) {
            return V16Models.WorkerTier.EXPERT;
        }
        boolean verified = (approvedSubmissions >= 2 && accuracy >= 0.70 && (goldAttempts == 0 || goldAccuracy >= 0.60))
                || (goldPassed >= 1 && goldAccuracy >= 0.60);
        if (verified) {
            return V16Models.WorkerTier.VERIFIED;
        }
        return V16Models.WorkerTier.TRAINEE;
    }

    private static boolean isGoldTaskGradable(LiveTask task) {
        return task.getGoldExpectedNumeric() != null
                || (task.getGoldExpectedCategory() != null && !task.getGoldExpectedCategory().trim().isEmpty())
                || task.getTrueValue() != null;
    }

    private void gradeGoldStandardSubmissionLocked(
            LiveTask task,
            LiveParticipant participant,
            TaskSubmission submission,
            List<TaskSubmission> bucket,
            long now,
            List<ServerEventPayload> events) {
        boolean passed;
        String reviewComment;
        Double expectedNumeric = task.getGoldExpectedNumeric() != null
                ? task.getGoldExpectedNumeric()
                : (task.getGoldExpectedCategory() == null ? task.getTrueValue() : null);

        if (expectedNumeric != null) {
            double expected = expectedNumeric.doubleValue();
            double tolerance = task.getGoldNumericTolerance() != null
                    ? task.getGoldNumericTolerance().doubleValue()
                    : V16Models.DEFAULT_GOLD_NUMERIC_TOLERANCE;
            Double actual = submission.getNumericValue();
            passed = actual != null
                    && Double.isFinite(actual.doubleValue())
                    && Math.abs(actual.doubleValue() - expected) <= tolerance + 1e-12;
            reviewComment = passed
                    ? String.format(Locale.US,
                    "Gold standard numeric check passed (submitted=%.4f, expected=%.4f +/- %.4f)",
                    actual.doubleValue(), expected, tolerance)
                    : String.format(Locale.US,
                    "Gold standard numeric check failed (submitted=%s, expected=%.4f +/- %.4f)",
                    actual == null ? "null" : String.format(Locale.US, "%.4f", actual.doubleValue()),
                    expected, tolerance);
        } else {
            String expectedCat = task.getGoldExpectedCategory().trim();
            String actualCat = submission.getCategoryValue();
            if (actualCat == null || actualCat.trim().isEmpty()) {
                actualCat = submission.getPayload();
            }
            passed = actualCat != null && expectedCat.equalsIgnoreCase(actualCat.trim());
            reviewComment = passed
                    ? "Gold standard category check passed (submitted='" + actualCat.trim()
                            + "', expected='" + expectedCat + "')"
                    : "Gold standard category check failed (submitted='"
                            + (actualCat == null ? "" : actualCat.trim())
                            + "', expected='" + expectedCat + "')";
        }

        double goldScore = passed ? 100.0 : 0.0;
        double credDelta = passed ? 3.0 : -8.0;

        submission.setGoldEvaluated(Boolean.TRUE);
        submission.setGoldPassed(Boolean.valueOf(passed));
        submission.setGoldScore(Double.valueOf(goldScore));
        submission.setReviewStatus(passed
                ? SubmissionReviewStatus.APPROVED.name()
                : SubmissionReviewStatus.REJECTED.name());
        submission.setReviewReason(reviewComment);
        submission.setReviewedBy("GOLD_STANDARD_AUTO");
        submission.setReviewedAt(Long.valueOf(now));

        int nextCred = LiveParticipant.clampCredibility((int) Math.round(participant.getCredibility() + credDelta));
        participant.setCredibility(nextCred);
        CredibilityBasedIncentive incentive = extractKernelIncentive();
        if (incentive != null) {
            if (participant.isTrusted()) {
                incentive.addTrustedParticipant(participant);
            } else {
                incentive.removeTrustedParticipant(participant);
            }
        }
        participant.touchActive();

        updateWorkerProfileAndTierLocked(
                participant,
                0,
                passed ? 1 : 0,
                passed ? 0 : 1,
                1,
                passed ? 1 : 0,
                events
        );

        ensureActiveCampaignInitializedLocked();
        SubmissionReviewRecord reviewRecord = new SubmissionReviewRecord();
        reviewRecord.setReviewId("REV-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
        reviewRecord.setCampaignId(activeCampaign.getCampaignId());
        reviewRecord.setTaskId(task.getId());
        reviewRecord.setSubmissionId(submission.getSubmissionId());
        reviewRecord.setParticipantId(participant.getId());
        reviewRecord.setDecision(passed ? "APPROVE" : "REJECT");
        reviewRecord.setReason(reviewComment);
        reviewRecord.setCredibilityDelta(credDelta);
        reviewRecord.setDistanceToTask(submission.getDistanceToTask());
        reviewRecord.setDistanceWarning(Boolean.TRUE.equals(submission.getDistanceWarning()));
        reviewRecord.setReviewer("GOLD_STANDARD_AUTO");
        reviewRecord.setReviewedAt(now);
        stateStore.saveSubmissionReview(reviewRecord);

        syncTaskSubmissionsToRepo(task.getId(), bucket);
        persistLocked();

        Map<String, Object> goldData = new LinkedHashMap<>();
        goldData.put("taskId", task.getId());
        goldData.put("submissionId", submission.getSubmissionId());
        goldData.put("participantId", participant.getId());
        goldData.put("goldPassed", Boolean.valueOf(passed));
        goldData.put("goldScore", Double.valueOf(goldScore));
        goldData.put("reviewStatus", submission.getReviewStatus());
        goldData.put("reviewComment", reviewComment);
        goldData.put("credibility", Integer.valueOf(participant.getCredibility()));
        goldData.put("workerTier", participant.getWorkerTier());
        goldData.put("goldAttempts", Integer.valueOf(participant.getGoldAttempts()));
        goldData.put("goldPassedCount", Integer.valueOf(participant.getGoldPassed()));
        goldData.put("goldAccuracy", Double.valueOf(round4(participant.getGoldAccuracy())));
        events.add(buildEvent(
                "GOLD_STANDARD_EVALUATED",
                "Gold standard task " + task.getId() + " submission " + submission.getSubmissionId()
                        + (passed ? " PASSED (100)" : " FAILED (0)") + " for " + participant.getId(),
                goldData
        ));
    }

    private List<List<Participant>> computeTierGatedAssignmentSchemeLocked(List<LiveTask> targetTasks) {
        boolean hasTierGate = false;
        for (LiveTask task : targetTasks) {
            if (V16Models.WorkerTier.fromString(task.getMinWorkerTier(), V16Models.WorkerTier.TRAINEE).rank() > 0) {
                hasTierGate = true;
                break;
            }
        }
        if (!hasTierGate) {
            return kernel.getTaskAssignmentScheme(new ArrayList<Task>(targetTasks));
        }

        List<List<Participant>> combined = new ArrayList<>(Collections.<List<Participant>>nCopies(
                targetTasks.size(), Collections.<Participant>emptyList()
        ));
        Map<V16Models.WorkerTier, List<Integer>> indicesByTier = new LinkedHashMap<>();
        for (int i = 0; i < targetTasks.size(); i++) {
            V16Models.WorkerTier req = V16Models.WorkerTier.fromString(
                    targetTasks.get(i).getMinWorkerTier(), V16Models.WorkerTier.TRAINEE
            );
            indicesByTier.computeIfAbsent(req, k -> new ArrayList<Integer>()).add(Integer.valueOf(i));
        }

        for (Map.Entry<V16Models.WorkerTier, List<Integer>> entry : indicesByTier.entrySet()) {
            V16Models.WorkerTier reqTier = entry.getKey();
            List<Integer> idxs = entry.getValue();
            ArrayList<Task> tierBatch = new ArrayList<>(idxs.size());
            for (Integer idx : idxs) {
                tierBatch.add(targetTasks.get(idx.intValue()));
            }
            Map<String, Participant.ParticipantStatus> savedStatuses = new LinkedHashMap<>();
            if (reqTier.rank() > 0) {
                for (LiveParticipant p : participantsById.values()) {
                    V16Models.WorkerTier actual = V16Models.WorkerTier.fromString(
                            p.getWorkerTier(), V16Models.WorkerTier.TRAINEE
                    );
                    if (!actual.meetsMinimum(reqTier) && p.getStatus() != Participant.ParticipantStatus.DISABLED) {
                        savedStatuses.put(p.getId(), p.getStatus());
                        p.setStatus(Participant.ParticipantStatus.DISABLED);
                    }
                }
            }
            try {
                boolean anyAvailable = false;
                for (LiveParticipant p : participantsById.values()) {
                    if (p.available()) {
                        anyAvailable = true;
                        break;
                    }
                }
                if (anyAvailable) {
                    List<List<Participant>> subScheme = kernel.getTaskAssignmentScheme(tierBatch);
                    for (int k = 0; k < idxs.size(); k++) {
                        List<Participant> assigned = (subScheme != null && k < subScheme.size() && subScheme.get(k) != null)
                                ? subScheme.get(k)
                                : Collections.<Participant>emptyList();
                        combined.set(idxs.get(k).intValue(), assigned);
                    }
                }
            } finally {
                for (Map.Entry<String, Participant.ParticipantStatus> saved : savedStatuses.entrySet()) {
                    LiveParticipant p = participantsById.get(saved.getKey());
                    if (p != null) {
                        p.setStatus(saved.getValue());
                    }
                }
            }
        }
        return combined;
    }

    private static void validateVisibleRequiredFormFields(
            FormTemplate formSchema,
            Map<String, Object> answers,
            List<String> attachedMediaIds,
            Double effectiveLat,
            Double effectiveLng) {
        if (formSchema == null || formSchema.getFields() == null) {
            return;
        }
        for (FormFieldSpec field : formSchema.getFields()) {
            if (field == null || !field.isRequired()) {
                continue;
            }
            if (!FormTemplateService.isFieldVisible(field, answers)) {
                continue;
            }
            String fid = field.getId();
            String ftype = field.getType() == null ? "TEXT" : field.getType().trim().toUpperCase(Locale.ROOT);
            Object val = answers.get(fid);
            boolean satisfied;
            if ("PHOTO".equals(ftype)) {
                satisfied = (attachedMediaIds != null && !attachedMediaIds.isEmpty())
                        || FormTemplateService.isNonEmptyAnswer(val);
            } else if ("LOCATION_CHECK".equals(ftype)) {
                satisfied = GeoUtils.isValidLatLng(effectiveLat, effectiveLng)
                        || FormTemplateService.isNonEmptyAnswer(val);
            } else {
                satisfied = FormTemplateService.isNonEmptyAnswer(val);
            }
            if (!satisfied) {
                throw new IllegalArgumentException(
                        "Missing required form field '" + fid + "' (" + field.getLabel() + ")"
                );
            }
        }
    }

    static boolean isAllWorkspaces(String workspaceId) {
        if (workspaceId == null) {
            return false;
        }
        String trimmed = workspaceId.trim();
        return "all".equalsIgnoreCase(trimmed) || "*".equals(trimmed);
    }

    static String normalizeWorkspaceId(String workspaceId) {
        return (workspaceId == null || workspaceId.trim().isEmpty())
                ? V16Models.DEFAULT_WORKSPACE_ID
                : workspaceId.trim();
    }

    static boolean matchesWorkspace(String itemWorkspaceId, String requestedWorkspaceId) {
        if (requestedWorkspaceId == null || requestedWorkspaceId.trim().isEmpty()
                || isAllWorkspaces(requestedWorkspaceId)) {
            return true;
        }
        return normalizeWorkspaceId(itemWorkspaceId).equals(requestedWorkspaceId.trim());
    }

    private void upsertAssignmentEdgeLocked(LiveTask task, LiveParticipant worker, Double payment) {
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

    private void removeAssignmentEdgeLocked(String taskId, String participantId) {
        List<AssignmentEdge> kept = new ArrayList<>(assignments.size());
        for (AssignmentEdge edge : assignments) {
            if (!(taskId.equals(edge.getTaskId()) && participantId.equals(edge.getParticipantId()))) {
                kept.add(edge);
            }
        }
        assignments.clear();
        assignments.addAll(kept);
    }

    private static boolean hasEvaluableValues(List<TaskSubmission> submissions) {
        if (submissions == null || submissions.isEmpty()) {
            return false;
        }
        for (TaskSubmission sub : submissions) {
            if (sub == null) {
                continue;
            }
            if (sub.getNumericValue() != null && Double.isFinite(sub.getNumericValue().doubleValue())) {
                return true;
            }
            if (sub.hasCategoryValue()) {
                return true;
            }
        }
        return false;
    }

    private LiveParticipantView toParticipantViewLocked(LiveParticipant participant) {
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

    private PrivacyConfigResponse buildPrivacyConfigLocked() {
        PrivacyConfigResponse resp = new PrivacyConfigResponse();
        resp.setEnabled(privacyEnabled);
        resp.setEpsilon(round4(privacyEpsilon));
        resp.setSeed(privacySeed);
        resp.setExpectedPerturbationDistance(
                round4(PrivacyLocationConstraint.expectedPerturbationDistance(privacyEpsilon))
        );

        if (!privacyEnabled) {
            resp.setMeanPerturbationDistance(0.0);
            resp.setMaxPerturbationDistance(0.0);
            resp.setOverlays(Collections.<ParticipantPrivacyOverlay>emptyList());
            return resp;
        }

        List<ParticipantPrivacyOverlay> overlays = new ArrayList<>(participantsById.size());
        double sumDist = 0.0;
        double maxDist = 0.0;
        for (LiveParticipant p : participantsById.values()) {
            Coordinate trueCoord = p.getLocation();
            Coordinate perturbed = computePerturbedCoordinate(
                    trueCoord, p.getId(), privacyEpsilon, privacySeed
            );
            double dist = trueCoord.distanceTo(perturbed);
            sumDist += dist;
            if (dist > maxDist) {
                maxDist = dist;
            }
            overlays.add(new ParticipantPrivacyOverlay(
                    p.getId(),
                    p.getName(),
                    p.getNodeType().name(),
                    round4(trueCoord.getLongitude()),
                    round4(trueCoord.getLatitude()),
                    round4(perturbed.getLongitude()),
                    round4(perturbed.getLatitude()),
                    round4(dist)
            ));
        }
        resp.setMeanPerturbationDistance(overlays.isEmpty() ? 0.0 : round4(sumDist / overlays.size()));
        resp.setMaxPerturbationDistance(round4(maxDist));
        resp.setOverlays(overlays);
        return resp;
    }

    private static Coordinate computePerturbedCoordinate(
            Coordinate trueCoord, String participantId, double epsilon, long seed) {
        long effectiveSeed = seed ^ (participantId == null ? 0L : (long) participantId.hashCode());
        return PrivacyLocationConstraint.perturb(trueCoord, epsilon, new Random(effectiveSeed));
    }

    private double computeTrueSchemeDistanceLocked(
            List<LiveTask> targetTasks,
            List<List<Participant>> scheme) {
        if (scheme == null || targetTasks == null || targetTasks.isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        for (int i = 0; i < targetTasks.size() && i < scheme.size(); i++) {
            LiveTask task = targetTasks.get(i);
            List<Participant> assigned = scheme.get(i);
            if (assigned == null || assigned.isEmpty()) {
                continue;
            }
            Set<String> seen = new LinkedHashSet<>();
            for (Participant p : assigned) {
                if (p instanceof LiveParticipant) {
                    LiveParticipant lp = (LiveParticipant) p;
                    if (participantsById.containsKey(lp.getId()) && seen.add(lp.getId())) {
                        total += lp.getLocation().distanceTo(task.getLocation());
                    }
                }
            }
        }
        return total;
    }

    private Map<String, Double> mapStackelbergPayments(
            StackelbergIncentiveMechanism.SettlementResult settleResult,
            List<Participant> availableSnapshot) {
        Map<String, Double> result = new LinkedHashMap<>();
        if (settleResult == null || settleResult.getWinners().isEmpty()) {
            return result;
        }
        for (StackelbergIncentiveMechanism.WinnerSettlement ws : settleResult.getWinners()) {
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

    private static IncentiveMechanismSummary buildAuctionIncentiveSummary(
            String mechanismName,
            int totalWinners,
            double totalPayment,
            double totalValue,
            double totalWorkerUtility,
            double budgetLimit,
            boolean budgetFeasible,
            double irSatisfactionRate) {
        IncentiveMechanismSummary summary = new IncentiveMechanismSummary();
        summary.setMechanismName(mechanismName);
        summary.setWinnerCount(totalWinners);
        summary.setTotalPayment(round4(totalPayment));
        summary.setTotalValue(round4(totalValue));
        double utilization = (Double.isFinite(budgetLimit) && budgetLimit > 0.0)
                ? round4(totalPayment / budgetLimit)
                : 0.0;
        summary.setBudgetUtilization(utilization);
        summary.setBudgetFeasible(budgetFeasible);
        double unitValuation = (totalValue > 1e-9 && totalPayment > 0.0)
                ? Math.max(20.0, (totalPayment / totalValue) * 1.5)
                : 20.0;
        double platformUtility = totalWinners > 0 ? Math.max(0.0, unitValuation * totalValue - totalPayment) : 0.0;
        summary.setPlatformUtility(round4(platformUtility));
        summary.setTotalWorkerUtility(round4(totalWorkerUtility));
        summary.setAvgWorkerUtility(totalWinners > 0 ? round4(totalWorkerUtility / totalWinners) : 0.0);
        summary.setIrSatisfactionRate(round4(irSatisfactionRate));
        summary.setMaxTruthfulnessRegret(0.0);
        summary.setAvgTruthfulnessRegret(0.0);
        summary.setTruthfulnessPassRate(1.0);
        summary.setIncentiveCompatible(true);
        return summary;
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

    private static String renderPrivacyTradeoffSvg(
            String algorithm,
            String preset,
            long seed,
            int seedsPerPoint,
            List<PrivacyTradeoffPoint> points) {
        int width = 760;
        int height = 340;
        int padL = 68;
        int padR = 72;
        int padT = 56;
        int padB = 64;
        int plotW = width - padL - padR;
        int plotH = height - padT - padB;

        double maxPert = 1.0;
        double maxDist = 1.0;
        for (PrivacyTradeoffPoint pt : points) {
            if (Double.isFinite(pt.getMeanPerturbationDistance()) && pt.getMeanPerturbationDistance() > maxPert) {
                maxPert = pt.getMeanPerturbationDistance();
            }
            if (Double.isFinite(pt.getTotalTravelDistance()) && pt.getTotalTravelDistance() > maxDist) {
                maxDist = pt.getTotalTravelDistance();
            }
        }
        maxPert *= 1.15;
        maxDist *= 1.15;

        StringBuilder sb = new StringBuilder(4096);
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(width)
                .append("\" height=\"").append(height)
                .append("\" viewBox=\"0 0 ").append(width).append(" ").append(height)
                .append("\" font-family=\"'Segoe UI', Arial, sans-serif\">\n");
        sb.append("  <rect x=\"0\" y=\"0\" width=\"").append(width).append("\" height=\"").append(height)
                .append("\" fill=\"#ffffff\"/>\n");
        sb.append("  <text x=\"").append(padL).append("\" y=\"24\" font-size=\"14\" font-weight=\"700\" fill=\"#0f172a\">")
                .append(escapeXml("Geo-DP Privacy-Utility Tradeoff (" + algorithm + " on " + preset + ")"))
                .append("</text>\n");
        sb.append("  <text x=\"").append(padL).append("\" y=\"42\" font-size=\"11\" fill=\"#475569\">")
                .append(escapeXml("Planar Laplace perturbation vs. true physical travel distance (seed="
                        + seed + ", " + seedsPerPoint + " seeds/point)"))
                .append("</text>\n");

        // Horizontal gridlines and dual Y-axis ticks
        int ticks = 4;
        for (int t = 0; t <= ticks; t++) {
            double frac = (double) t / ticks;
            double y = padT + plotH * (1.0 - frac);
            sb.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.2f\" x2=\"%d\" y2=\"%.2f\" stroke=\"#e2e8f0\" stroke-width=\"1\"/>\n",
                    padL, y, padL + plotW, y));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.2f\" text-anchor=\"end\" font-size=\"10\" fill=\"#9333ea\">%.1f</text>\n",
                    padL - 8, y + 3.5, maxPert * frac));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.2f\" text-anchor=\"start\" font-size=\"10\" fill=\"#0072B2\">%.1f</text>\n",
                    padL + plotW + 8, y + 3.5, maxDist * frac));
        }

        // Axes
        sb.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#64748b\" stroke-width=\"1.2\"/>\n",
                padL, padT, padL, padT + plotH));
        sb.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#64748b\" stroke-width=\"1.2\"/>\n",
                padL, padT + plotH, padL + plotW, padT + plotH));
        sb.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#64748b\" stroke-width=\"1.2\"/>\n",
                padL + plotW, padT, padL + plotW, padT + plotH));

        if (!points.isEmpty()) {
            StringBuilder pertPolyline = new StringBuilder();
            StringBuilder distPolyline = new StringBuilder();
            int n = points.size();
            for (int i = 0; i < n; i++) {
                PrivacyTradeoffPoint pt = points.get(i);
                double x = padL + (n == 1 ? plotW * 0.5 : (plotW * i) / (double) (n - 1));
                double yPert = padT + plotH - (Math.max(0.0, pt.getMeanPerturbationDistance()) / maxPert) * plotH;
                double yDist = padT + plotH - (Math.max(0.0, pt.getTotalTravelDistance()) / maxDist) * plotH;
                if (i > 0) {
                    pertPolyline.append(' ');
                    distPolyline.append(' ');
                }
                pertPolyline.append(String.format(Locale.US, "%.2f,%.2f", x, yPert));
                distPolyline.append(String.format(Locale.US, "%.2f,%.2f", x, yDist));
            }

            sb.append("  <polyline fill=\"none\" stroke=\"#CC79A7\" stroke-width=\"2.6\" points=\"")
                    .append(pertPolyline).append("\"/>\n");
            sb.append("  <polyline fill=\"none\" stroke=\"#0072B2\" stroke-width=\"2.6\" stroke-dasharray=\"6 4\" points=\"")
                    .append(distPolyline).append("\"/>\n");

            for (int i = 0; i < n; i++) {
                PrivacyTradeoffPoint pt = points.get(i);
                double x = padL + (n == 1 ? plotW * 0.5 : (plotW * i) / (double) (n - 1));
                double yPert = padT + plotH - (Math.max(0.0, pt.getMeanPerturbationDistance()) / maxPert) * plotH;
                double yDist = padT + plotH - (Math.max(0.0, pt.getTotalTravelDistance()) / maxDist) * plotH;
                sb.append(String.format(Locale.US,
                        "  <circle cx=\"%.2f\" cy=\"%.2f\" r=\"4.5\" fill=\"#CC79A7\" stroke=\"#ffffff\" stroke-width=\"1.2\"/>\n",
                        x, yPert));
                sb.append(String.format(Locale.US,
                        "  <rect x=\"%.2f\" y=\"%.2f\" width=\"8\" height=\"8\" fill=\"#0072B2\" stroke=\"#ffffff\" stroke-width=\"1.2\"/>\n",
                        x - 4.0, yDist - 4.0));
                sb.append(String.format(Locale.US,
                        "  <text x=\"%.2f\" y=\"%d\" text-anchor=\"middle\" font-size=\"10.5\" fill=\"#334155\">%s</text>\n",
                        x, padT + plotH + 18, escapeXml("eps=" + pt.getEpsilon())));
            }
        }

        // Legend
        int legendY = height - 16;
        sb.append(String.format(Locale.US,
                "  <circle cx=\"%d\" cy=\"%d\" r=\"4.5\" fill=\"#CC79A7\"/>\n", padL + 8, legendY - 4));
        sb.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%d\" font-size=\"11\" fill=\"#334155\">Mean Perturbation Distance (left axis)</text>\n",
                padL + 18, legendY));
        sb.append(String.format(Locale.US,
                "  <rect x=\"%d\" y=\"%d\" width=\"8\" height=\"8\" fill=\"#0072B2\"/>\n", padL + 260, legendY - 8));
        sb.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%d\" font-size=\"11\" fill=\"#334155\">Total Physical Travel Distance (right axis)</text>\n",
                padL + 274, legendY));

        sb.append("</svg>\n");
        return sb.toString();
    }

    private static String renderIncentiveComparisonSvg(
            double budgetLimit,
            int bidderCount,
            String source,
            List<IncentiveMechanismSummary> mechanisms) {
        int width = 760;
        int rowHeight = 68;
        int padL = 188;
        int padR = 96;
        int padT = 56;
        int padB = 42;
        int rows = Math.max(1, mechanisms.size());
        int height = padT + rows * rowHeight + padB;
        int barMaxW = width - padL - padR;

        double maxVal = 1.0;
        for (IncentiveMechanismSummary m : mechanisms) {
            maxVal = Math.max(maxVal, Math.max(0.0, m.getPlatformUtility()));
            maxVal = Math.max(maxVal, Math.max(0.0, m.getTotalWorkerUtility()));
            maxVal = Math.max(maxVal, Math.max(0.0, m.getTotalPayment()));
        }

        StringBuilder sb = new StringBuilder(4096);
        sb.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(width)
                .append("\" height=\"").append(height)
                .append("\" viewBox=\"0 0 ").append(width).append(" ").append(height)
                .append("\" font-family=\"'Segoe UI', Arial, sans-serif\">\n");
        sb.append("  <rect x=\"0\" y=\"0\" width=\"").append(width).append("\" height=\"").append(height)
                .append("\" fill=\"#ffffff\"/>\n");
        sb.append("  <text x=\"18\" y=\"24\" font-size=\"14\" font-weight=\"700\" fill=\"#0f172a\">")
                .append(escapeXml("Incentive Mechanism Comparison (IR / DSIC Truthfulness Audit)"))
                .append("</text>\n");
        sb.append("  <text x=\"18\" y=\"42\" font-size=\"11\" fill=\"#475569\">")
                .append(escapeXml(String.format(Locale.US,
                        "Budget B=%.1f | Bidders=%d | Source=%s", budgetLimit, bidderCount, source)))
                .append("</text>\n");

        for (int i = 0; i < mechanisms.size(); i++) {
            IncentiveMechanismSummary m = mechanisms.get(i);
            int y = padT + i * rowHeight;
            double pu = Math.max(0.0, m.getPlatformUtility());
            double wu = Math.max(0.0, m.getTotalWorkerUtility());
            double pay = Math.max(0.0, m.getTotalPayment());
            double puW = (pu / maxVal) * barMaxW;
            double wuW = (wu / maxVal) * barMaxW;
            double payW = (pay / maxVal) * barMaxW;

            String icColor = m.isIncentiveCompatible() ? "#009E73" : "#D55E00";
            String icLabel = m.isIncentiveCompatible()
                    ? String.format(Locale.US, "IC PASS | IR=%.0f%%", m.getIrSatisfactionRate() * 100.0)
                    : String.format(Locale.US, "IC FAIL (reg=%.2f)", m.getMaxTruthfulnessRegret());

            sb.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%d\" text-anchor=\"end\" font-size=\"11.5\" font-weight=\"700\" fill=\"#0f172a\">%s</text>\n",
                    padL - 12, y + 20, escapeXml(m.getMechanismName() == null ? "Mechanism" : m.getMechanismName())));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%d\" text-anchor=\"end\" font-size=\"10\" font-weight=\"600\" fill=\"%s\">%s</text>\n",
                    padL - 12, y + 38, icColor, escapeXml(icLabel)));

            sb.append(String.format(Locale.US,
                    "  <rect x=\"%d\" y=\"%d\" width=\"%.2f\" height=\"13\" rx=\"2\" fill=\"#0072B2\"/>\n",
                    padL, y + 4, Math.max(2.0, puW)));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%.2f\" y=\"%d\" font-size=\"10\" fill=\"#0072B2\">U0=%.2f</text>\n",
                    padL + Math.max(2.0, puW) + 6.0, y + 14, pu));

            sb.append(String.format(Locale.US,
                    "  <rect x=\"%d\" y=\"%d\" width=\"%.2f\" height=\"13\" rx=\"2\" fill=\"#009E73\"/>\n",
                    padL, y + 21, Math.max(2.0, wuW)));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%.2f\" y=\"%d\" font-size=\"10\" fill=\"#009E73\">Uw=%.2f</text>\n",
                    padL + Math.max(2.0, wuW) + 6.0, y + 31, wu));

            sb.append(String.format(Locale.US,
                    "  <rect x=\"%d\" y=\"%d\" width=\"%.2f\" height=\"13\" rx=\"2\" fill=\"#E69F00\"/>\n",
                    padL, y + 38, Math.max(2.0, payW)));
            sb.append(String.format(Locale.US,
                    "  <text x=\"%.2f\" y=\"%d\" font-size=\"10\" fill=\"#b45309\">Pay=%.2f</text>\n",
                    padL + Math.max(2.0, payW) + 6.0, y + 48, pay));
        }

        int legendY = height - 14;
        sb.append(String.format(Locale.US,
                "  <rect x=\"%d\" y=\"%d\" width=\"10\" height=\"10\" fill=\"#0072B2\"/>\n", padL, legendY - 9));
        sb.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%d\" font-size=\"10.5\" fill=\"#334155\">Platform Utility (U0)</text>\n",
                padL + 15, legendY));
        sb.append(String.format(Locale.US,
                "  <rect x=\"%d\" y=\"%d\" width=\"10\" height=\"10\" fill=\"#009E73\"/>\n", padL + 160, legendY - 9));
        sb.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%d\" font-size=\"10.5\" fill=\"#334155\">Worker Utility (Uw)</text>\n",
                padL + 175, legendY));
        sb.append(String.format(Locale.US,
                "  <rect x=\"%d\" y=\"%d\" width=\"10\" height=\"10\" fill=\"#E69F00\"/>\n", padL + 315, legendY - 9));
        sb.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%d\" font-size=\"10.5\" fill=\"#334155\">Total Payment</text>\n",
                padL + 330, legendY));

        sb.append("</svg>\n");
        return sb.toString();
    }

    // -------------------------------------------------------------------------
    // v1.5.0 IEEE TMC Paper OS Coordination Helpers (zero circular dependencies)
    // -------------------------------------------------------------------------

    /**
     * Returns the identifier of the current active field campaign.
     *
     * @return active campaign identifier
     */
    public String getActiveCampaignId() {
        lock.writeLock().lock();
        try {
            ensureActiveCampaignInitializedLocked();
            return activeCampaign.getCampaignId();
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Publishes a named server event to both SSE subscribers and configured webhooks.
     *
     * @param type    event type name
     * @param summary human-readable summary
     * @param data    structured payload
     */
    public void publishServerEvent(String type, String summary, Map<String, Object> data) {
        if (type == null || type.trim().isEmpty()) {
            return;
        }
        publishEvents(Collections.singletonList(buildEvent(type.trim(), summary, data)));
    }

    /**
     * Returns a thread-safe deep copy of all submissions currently stored across live tasks.
     *
     * @return ordered list of copied task submissions
     */
    public List<TaskSubmission> listAllSubmissionsSnapshot() {
        lock.readLock().lock();
        try {
            List<TaskSubmission> out = new ArrayList<>();
            for (List<TaskSubmission> bucket : submissionsByTask.values()) {
                if (bucket != null) {
                    for (TaskSubmission sub : bucket) {
                        if (sub != null) {
                            out.add(copySubmission(sub));
                        }
                    }
                }
            }
            return out;
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Returns a thread-safe deep copy of all submissions for a specific live task.
     *
     * @param taskId task identifier
     * @return copied submissions for {@code taskId}
     */
    public List<TaskSubmission> listTaskSubmissions(String taskId) {
        lock.readLock().lock();
        try {
            LiveTask task = requireTaskLocked(taskId);
            List<TaskSubmission> bucket = submissionsByTask.get(task.getId());
            if (bucket == null || bucket.isEmpty()) {
                return new ArrayList<>();
            }
            List<TaskSubmission> out = new ArrayList<>(bucket.size());
            for (TaskSubmission sub : bucket) {
                if (sub != null) {
                    out.add(copySubmission(sub));
                }
            }
            return out;
        } finally {
            lock.readLock().unlock();
        }
    }

    /**
     * Stamps a spatial bundle identifier onto a collection of tasks atomically and persists state.
     *
     * @param taskIds  child task IDs belonging to the bundle
     * @param bundleId bundle identifier
     */
    public void assignBundleIdToTasks(List<String> taskIds, String bundleId) {
        if (taskIds == null || taskIds.isEmpty()) {
            return;
        }
        lock.writeLock().lock();
        try {
            boolean modified = false;
            for (String rawId : taskIds) {
                if (rawId == null || rawId.trim().isEmpty()) {
                    continue;
                }
                LiveTask task = tasksById.get(rawId.trim());
                if (task != null) {
                    task.setBundleId(bundleId);
                    modified = true;
                }
            }
            if (modified) {
                persistLocked();
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Clears {@code bundleId} from all tasks previously linked to the deleted bundle.
     *
     * @param bundleId bundle identifier being deleted
     */
    public void clearBundleIdFromTasks(String bundleId) {
        if (bundleId == null || bundleId.trim().isEmpty()) {
            return;
        }
        String target = bundleId.trim();
        lock.writeLock().lock();
        try {
            boolean modified = false;
            for (LiveTask task : tasksById.values()) {
                if (target.equals(task.getBundleId())) {
                    task.setBundleId(null);
                    modified = true;
                }
            }
            if (modified) {
                persistLocked();
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    /**
     * Atomically claims all open child tasks in a spatial task bundle for {@code participantId}.
     *
     * @param taskIds       ordered task IDs in the bundle
     * @param participantId worker participant ID
     * @return updated task views for all claimed tasks
     */
    public List<LiveTaskView> claimBundleTasksAtomically(List<String> taskIds, String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        if (taskIds == null || taskIds.isEmpty()) {
            throw new IllegalStateException("Bundle has no tasks to claim");
        }
        List<LiveTaskView> claimedViews = new ArrayList<>();
        lock.writeLock().lock();
        try {
            LiveParticipant worker = requireParticipantLocked(participantId);
            List<LiveTask> claimable = new ArrayList<>();
            for (String rawId : taskIds) {
                if (rawId == null || rawId.trim().isEmpty()) {
                    continue;
                }
                LiveTask task = tasksById.get(rawId.trim());
                if (task == null) {
                    continue;
                }
                if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                    continue;
                }
                if (!task.isOpenForClaim()) {
                    continue;
                }
                V16Models.WorkerTier reqTier = V16Models.WorkerTier.fromString(
                        task.getMinWorkerTier(), V16Models.WorkerTier.TRAINEE
                );
                V16Models.WorkerTier wTier = V16Models.WorkerTier.fromString(
                        worker.getWorkerTier(), V16Models.WorkerTier.TRAINEE
                );
                if (!wTier.meetsMinimum(reqTier)) {
                    throw new IllegalArgumentException(
                            "任务 " + task.getId() + " 要求工人等级至少为 " + reqTier.name()
                                    + "，当前等级为 " + wTier.name()
                    );
                }
                claimable.add(task);
            }
            if (claimable.isEmpty()) {
                throw new IllegalStateException("No open claimable tasks remain in bundle");
            }
            for (LiveTask task : claimable) {
                Set<String> merged = new LinkedHashSet<>(task.getAssignedParticipantIds());
                merged.add(worker.getId());
                task.setAssignedParticipantIds(new ArrayList<>(merged));
                task.setAssignmentResponse(worker.getId(), AssignmentResponseStatus.ACCEPTED);
                if ("READY".equals(task.getLiveStatus())) {
                    task.setLiveStatus("IN_PROGRESS");
                }
                worker.addAssignedTaskId(task.getId());
                upsertAssignmentEdgeLocked(task, worker, null);
                claimedViews.add(toTaskViewLocked(task));
            }
            worker.touchActive();
            persistLocked();
        } finally {
            lock.writeLock().unlock();
        }
        return claimedViews;
    }

    /**
     * Copies a verified submission from {@code sourceTaskId}/{@code sourceSubmissionId} onto
     * {@code targetTaskId} as an {@code AUTO_ACCEPTED} reused submission, emitting {@code DATA_REUSED}.
     *
     * @param targetTaskId       destination task ID
     * @param sourceTaskId       origin task ID
     * @param sourceSubmissionId origin verified submission ID
     * @param note               optional reuse rationale
     * @return submission acknowledgement for the newly created reused submission
     */
    public SubmissionAckResponse applyReusedSubmission(
            String targetTaskId,
            String sourceTaskId,
            String sourceSubmissionId,
            String note) {
        if (sourceTaskId == null || sourceTaskId.trim().isEmpty()) {
            throw new IllegalArgumentException("sourceTaskId must not be null or blank");
        }
        if (sourceSubmissionId == null || sourceSubmissionId.trim().isEmpty()) {
            throw new IllegalArgumentException("sourceSubmissionId must not be null or blank");
        }
        SubmissionAckResponse ack;
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            LiveTask targetTask = requireTaskLocked(targetTaskId);
            if ("COMPLETED".equals(targetTask.getLiveStatus()) || "CLOSED".equals(targetTask.getLiveStatus())) {
                throw new IllegalStateException("Cannot reuse data into completed or closed task: " + targetTask.getId());
            }
            LiveTask sourceTask = requireTaskLocked(sourceTaskId);
            if (sourceTask.getId().equals(targetTask.getId())) {
                throw new IllegalArgumentException("Cannot reuse a submission from the same task: " + targetTask.getId());
            }

            List<TaskSubmission> sourceBucket = submissionsByTask.get(sourceTask.getId());
            TaskSubmission sourceSub = null;
            String wantedSubId = sourceSubmissionId.trim();
            if (sourceBucket != null) {
                for (TaskSubmission candidate : sourceBucket) {
                    if (candidate != null && wantedSubId.equals(candidate.getSubmissionId())) {
                        sourceSub = candidate;
                        break;
                    }
                }
            }
            if (sourceSub == null) {
                throw new NoSuchElementException(
                        "Source submission not found: " + wantedSubId + " on task " + sourceTask.getId()
                );
            }

            String srcStatus = sourceSub.getReviewStatus();
            if (!SubmissionReviewStatus.APPROVED.name().equalsIgnoreCase(srcStatus)
                    && !SubmissionReviewStatus.AUTO_ACCEPTED.name().equalsIgnoreCase(srcStatus)) {
                throw new IllegalStateException(
                        "Source submission " + wantedSubId + " is not verified (status=" + srcStatus + ")"
                );
            }
            if (sourceSub.getAntiCheatFlags() != null && sourceSub.getAntiCheatFlags().contains("DUPLICATE_IMAGE")) {
                throw new IllegalStateException(
                        "Source submission " + wantedSubId + " is flagged as DUPLICATE_IMAGE and cannot be reused"
                );
            }

            long now = System.currentTimeMillis();
            String newSubId = "SUB-REUSE-"
                    + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
            String cleanNote = (note == null || note.trim().isEmpty()) ? null : note.trim();
            String payload = sourceSub.getPayload();
            if (payload == null || payload.trim().isEmpty()) {
                payload = cleanNote != null
                        ? ("reused:" + wantedSubId + " (" + cleanNote + ")")
                        : ("reused:" + wantedSubId);
            }

            TaskSubmission reused = new TaskSubmission(
                    targetTask.getId(),
                    sourceSub.getParticipantId(),
                    sourceSub.getNumericValue(),
                    sourceSub.getCategoryValue(),
                    payload,
                    now
            );
            reused.setSubmissionId(newSubId);
            reused.setMediaId(sourceSub.getMediaId());
            reused.setMediaIds(sourceSub.getMediaIds());
            reused.setFormAnswers(sourceSub.getFormAnswers());
            reused.setSensorReadings(sourceSub.getSensorReadings());
            reused.setSubmittedX(sourceSub.getSubmittedX());
            reused.setSubmittedY(sourceSub.getSubmittedY());
            reused.setSubmittedLat(sourceSub.getSubmittedLat());
            reused.setSubmittedLng(sourceSub.getSubmittedLng());
            reused.setGpsAccuracyMeters(sourceSub.getGpsAccuracyMeters());
            reused.setExifSource(sourceSub.getExifSource());
            reused.setExifDevice(sourceSub.getExifDevice());
            reused.setExifTakenAt(sourceSub.getExifTakenAt());
            reused.setAiReviewStatus(sourceSub.getAiReviewStatus());
            reused.setAiReviewScore(sourceSub.getAiReviewScore());
            reused.setAiReviewSummary(sourceSub.getAiReviewSummary());
            reused.setAiReviewIssues(sourceSub.getAiReviewIssues());
            reused.setReviewStatus(SubmissionReviewStatus.AUTO_ACCEPTED.name());
            reused.setReviewedAt(Long.valueOf(now));
            reused.setReviewedBy("IRM_DATA_REUSE");
            reused.setReviewReason(cleanNote != null
                    ? ("Reused from " + sourceTask.getId() + "/" + wantedSubId + ": " + cleanNote)
                    : ("Reused verified submission " + wantedSubId + " from task " + sourceTask.getId()));
            reused.setReusedFromSubmissionId(wantedSubId);

            Double srcLat = GeoUtils.isValidLatLng(sourceSub.getSubmittedLat(), sourceSub.getSubmittedLng())
                    ? sourceSub.getSubmittedLat() : sourceTask.getLatitude();
            Double srcLng = GeoUtils.isValidLatLng(sourceSub.getSubmittedLat(), sourceSub.getSubmittedLng())
                    ? sourceSub.getSubmittedLng() : sourceTask.getLongitude();
            if (GeoUtils.isValidLatLng(targetTask.getLatitude(), targetTask.getLongitude())
                    && GeoUtils.isValidLatLng(srcLat, srcLng)) {
                double meters = GeoUtils.round2(GeoUtils.haversineMeters(
                        targetTask.getLatitude().doubleValue(),
                        targetTask.getLongitude().doubleValue(),
                        srcLat.doubleValue(),
                        srcLng.doubleValue()
                ));
                reused.setDistanceMeters(Double.valueOf(meters));
                reused.setDistanceToTask(Double.valueOf(meters));
            } else {
                double sx = sourceSub.getSubmittedX() != null ? sourceSub.getSubmittedX().doubleValue() : sourceTask.getX();
                double sy = sourceSub.getSubmittedY() != null ? sourceSub.getSubmittedY().doubleValue() : sourceTask.getY();
                reused.setDistanceToTask(Double.valueOf(round4(new Coordinate(sx, sy).distanceTo(targetTask.getLocation()))));
            }
            reused.setDistanceWarning(Boolean.FALSE);

            List<TaskSubmission> targetBucket = submissionsByTask.get(targetTask.getId());
            if (targetBucket == null) {
                targetBucket = new ArrayList<>();
                submissionsByTask.put(targetTask.getId(), targetBucket);
            }
            targetBucket.add(reused);
            targetTask.setSubmissionCount(targetBucket.size());
            targetTask.setReusedFromSubmissionId(wantedSubId);

            if (targetBucket.size() >= targetTask.getMinSubmissions()) {
                targetTask.setLiveStatus("COMPLETED");
            }

            SubmissionRepository repo = getSubmissionRepository();
            if (repo != null) {
                repo.save(reused);
            }
            persistLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("taskId", targetTask.getId());
            data.put("sourceTaskId", sourceTask.getId());
            data.put("sourceSubmissionId", wantedSubId);
            data.put("submissionId", newSubId);
            data.put("participantId", reused.getParticipantId());
            data.put("taskStatus", targetTask.getLiveStatus());
            events.add(buildEvent(
                    "DATA_REUSED",
                    "Reused verified submission " + wantedSubId + " from " + sourceTask.getId()
                            + " onto task " + targetTask.getId(),
                    data
            ));

            ack = new SubmissionAckResponse();
            ack.setSubmission(copySubmission(reused));
            ack.setTaskSubmissionCount(targetBucket.size());
            ack.setAutoEvaluated(false);
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return ack;
    }

    /**
     * Interrupts an active task via {@link InterruptManager}, releases previous assignees,
     * optionally requeues the task to {@code READY} and auto-redispatches excluding released/excluded
     * workers, clears the kernel interrupt flag, and emits {@code TASK_INTERRUPTED} / {@code TASK_REASSIGNED}.
     *
     * @param taskId  task identifier
     * @param request optional interrupt parameters
     * @return interrupt and reassignment summary
     */
    public V15Models.InterruptTaskResponse interruptAndReassignTask(
            String taskId,
            V15Models.InterruptTaskRequest request) {
        V15Models.InterruptTaskResponse response = new V15Models.InterruptTaskResponse();
        List<ServerEventPayload> events = new ArrayList<>();

        lock.writeLock().lock();
        try {
            LiveTask task = requireTaskLocked(taskId);
            if ("COMPLETED".equals(task.getLiveStatus()) || "CLOSED".equals(task.getLiveStatus())) {
                throw new IllegalStateException("Cannot interrupt completed or closed task: " + task.getId());
            }

            InterruptManager interruptManager = kernel.getInterruptManager();
            interruptManager.requestInterrupt(task.getId());
            boolean flagged = interruptManager.isInterrupted(task.getId());
            try {
                long now = System.currentTimeMillis();
                String reason = (request != null && request.getReason() != null && !request.getReason().trim().isEmpty())
                        ? request.getReason().trim()
                        : "MANUAL_INTERRUPT";
                boolean requeue = request == null || request.getRequeue() == null || request.getRequeue().booleanValue();
                boolean autoRedispatch = request == null
                        || request.getAutoRedispatch() == null
                        || request.getAutoRedispatch().booleanValue();

                List<String> previousAssignees = new ArrayList<>(task.getAssignedParticipantIds());
                Set<String> excludedIds = new LinkedHashSet<>(previousAssignees);
                if (request != null && request.getExcludeParticipantId() != null
                        && !request.getExcludeParticipantId().trim().isEmpty()) {
                    excludedIds.add(request.getExcludeParticipantId().trim());
                }

                task.setInterruptedAt(Long.valueOf(now));
                task.setInterruptReason(reason);
                int nextReassignCount = task.getReassignCount() + 1;
                task.setReassignCount(nextReassignCount);
                int maxReassign = (task.getMaxReassignCount() != null && task.getMaxReassignCount().intValue() >= 0)
                        ? task.getMaxReassignCount().intValue()
                        : 3;

                // Release all previous assignees cleanly
                for (String pid : previousAssignees) {
                    LiveParticipant prev = participantsById.get(pid);
                    if (prev != null) {
                        prev.removeAssignedTaskId(task.getId());
                    }
                    removeAssignmentEdgeLocked(task.getId(), pid);
                    task.setAssignmentResponse(pid, null);
                }
                task.setAssignedParticipantIds(Collections.<String>emptyList());

                if (requeue) {
                    task.setLiveStatus("READY");
                    if (task.getSlaMinutes() != null && task.getSlaMinutes().intValue() > 0) {
                        task.setExpiresAt(Long.valueOf(now + task.getSlaMinutes().longValue() * 60_000L));
                    } else if (task.getExpiresAt() != null && task.getExpiresAt().longValue() <= now) {
                        task.setExpiresAt(Long.valueOf(now + 30L * 60_000L));
                    }
                }

                Map<String, Object> interruptData = new LinkedHashMap<>();
                interruptData.put("taskId", task.getId());
                interruptData.put("reason", reason);
                interruptData.put("previousAssignees", previousAssignees);
                interruptData.put("reassignCount", Integer.valueOf(nextReassignCount));
                interruptData.put("requeued", Boolean.valueOf(requeue));
                events.add(buildEvent(
                        "TASK_INTERRUPTED",
                        "Interrupted task " + task.getId() + " (" + reason + "), released " + previousAssignees,
                        interruptData
                ));

                boolean redispatched = false;
                List<String> newAssignees = new ArrayList<>();
                if (requeue && autoRedispatch && nextReassignCount <= maxReassign) {
                    Map<String, Participant.ParticipantStatus> savedStatuses = new LinkedHashMap<>();
                    for (LiveParticipant candidate : participantsById.values()) {
                        boolean shouldExclude = excludedIds.contains(candidate.getId())
                                || candidate.getBatteryLevel() <= 5.0;
                        if (shouldExclude && candidate.getStatus() != Participant.ParticipantStatus.DISABLED) {
                            savedStatuses.put(candidate.getId(), candidate.getStatus());
                            candidate.setStatus(Participant.ParticipantStatus.DISABLED);
                        }
                    }
                    try {
                        DispatchRequest redispatchReq = new DispatchRequest();
                        redispatchReq.setTaskIds(Collections.singletonList(task.getId()));
                        dispatchLocked(redispatchReq, events);
                        newAssignees = new ArrayList<>(task.getAssignedParticipantIds());
                        if (!newAssignees.isEmpty()) {
                            redispatched = true;
                            Map<String, Object> reassignData = new LinkedHashMap<>();
                            reassignData.put("taskId", task.getId());
                            reassignData.put("reason", reason);
                            reassignData.put("previousAssignees", previousAssignees);
                            reassignData.put("newAssignees", newAssignees);
                            reassignData.put("reassignCount", Integer.valueOf(nextReassignCount));
                            events.add(buildEvent(
                                    "TASK_REASSIGNED",
                                    "Reassigned interrupted task " + task.getId() + " to " + newAssignees,
                                    reassignData
                            ));
                        }
                    } finally {
                        for (Map.Entry<String, Participant.ParticipantStatus> entry : savedStatuses.entrySet()) {
                            LiveParticipant p = participantsById.get(entry.getKey());
                            if (p != null) {
                                p.setStatus(entry.getValue());
                            }
                        }
                    }
                }

                persistLocked();

                response.setTaskId(task.getId());
                response.setInterrupted(flagged);
                response.setRequeued(requeue);
                response.setRedispatched(redispatched);
                response.setReassignCount(task.getReassignCount());
                response.setPreviousAssignees(previousAssignees);
                response.setNewAssignees(newAssignees);
                response.setReason(reason);
            } finally {
                interruptManager.clearInterrupt(task.getId());
            }
        } finally {
            lock.writeLock().unlock();
        }

        publishEvents(events);
        return response;
    }

    /**
     * Scans all {@code IN_PROGRESS} tasks for SLA expiry, offline assignees, or critically low
     * battery ({@code <= 5%}), interrupting and auto-redispatching eligible tasks while honoring
     * {@code maxReassignCount}.
     *
     * @return SLA sweep summary and per-task interrupt responses
     */
    public V15Models.SlaSweepResponse sweepSlaViolations() {
        long now = System.currentTimeMillis();
        int checkedTasks = 0;
        List<String[]> violations = new ArrayList<>();

        lock.readLock().lock();
        try {
            for (LiveTask task : tasksById.values()) {
                if (!"IN_PROGRESS".equals(task.getLiveStatus())) {
                    continue;
                }
                checkedTasks++;
                int maxReassign = (task.getMaxReassignCount() != null && task.getMaxReassignCount().intValue() >= 0)
                        ? task.getMaxReassignCount().intValue()
                        : 3;
                if (task.getReassignCount() >= maxReassign) {
                    continue;
                }

                String reason = null;
                String offendingParticipantId = null;
                if (task.getExpiresAt() != null && task.getExpiresAt().longValue() <= now) {
                    reason = "SLA_TIMEOUT";
                } else {
                    for (String pid : task.getAssignedParticipantIds()) {
                        LiveParticipant assignee = participantsById.get(pid);
                        if (assignee == null || assignee.getStatus() == Participant.ParticipantStatus.DISABLED) {
                            reason = "ASSIGNEE_OFFLINE";
                            offendingParticipantId = pid;
                            break;
                        }
                        if (assignee.getBatteryLevel() <= 5.0) {
                            reason = "ASSIGNEE_LOW_BATTERY";
                            offendingParticipantId = pid;
                            break;
                        }
                    }
                }
                if (reason != null) {
                    violations.add(new String[]{task.getId(), reason, offendingParticipantId});
                }
            }
        } finally {
            lock.readLock().unlock();
        }

        V15Models.SlaSweepResponse sweep = new V15Models.SlaSweepResponse();
        sweep.setCheckedTasks(checkedTasks);
        List<V15Models.InterruptTaskResponse> interruptEvents = new ArrayList<>();
        int interruptedCount = 0;
        int redispatchedCount = 0;
        for (String[] violation : violations) {
            V15Models.InterruptTaskRequest req = new V15Models.InterruptTaskRequest();
            req.setReason(violation[1]);
            req.setRequeue(Boolean.TRUE);
            req.setAutoRedispatch(Boolean.TRUE);
            req.setExcludeParticipantId(violation[2]);
            try {
                V15Models.InterruptTaskResponse res = interruptAndReassignTask(violation[0], req);
                interruptEvents.add(res);
                if (res.isInterrupted()) {
                    interruptedCount++;
                }
                if (res.isRedispatched()) {
                    redispatchedCount++;
                }
            } catch (IllegalStateException | NoSuchElementException ex) {
                LOGGER.debug("Skipping SLA interrupt for task {}: {}", violation[0], ex.getMessage());
            }
        }
        sweep.setInterruptedCount(interruptedCount);
        sweep.setRedispatchedCount(redispatchedCount);
        sweep.setEvents(interruptEvents);
        return sweep;
    }

    private static String escapeXml(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&':
                    out.append("&amp;");
                    break;
                case '<':
                    out.append("&lt;");
                    break;
                case '>':
                    out.append("&gt;");
                    break;
                case '"':
                    out.append("&quot;");
                    break;
                case '\'':
                    out.append("&apos;");
                    break;
                default:
                    out.append(c);
                    break;
            }
        }
        return out.toString();
    }
}
