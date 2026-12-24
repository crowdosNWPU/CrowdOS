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
import cn.crowdos.aaas.algorithms.incentive.StackelbergIncentiveMechanism;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.constraint.PrivacyLocationConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.DatasetImportRequest;
import cn.crowdos.server.model.DatasetImportResponse;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.IncentiveEvaluateRequest;
import cn.crowdos.server.model.IncentiveEvaluateResponse;
import cn.crowdos.server.model.IncentiveMechanismSummary;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.ParameterSweepRequest;
import cn.crowdos.server.model.ParameterSweepResponse;
import cn.crowdos.server.model.ParticipantPrivacyOverlay;
import cn.crowdos.server.model.PrivacyConfigRequest;
import cn.crowdos.server.model.PrivacyConfigResponse;
import cn.crowdos.server.model.PrivacyTradeoffPoint;
import cn.crowdos.server.model.PrivacyTradeoffRequest;
import cn.crowdos.server.model.PrivacyTradeoffResponse;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.VerificationMode;
import cn.crowdos.server.service.FieldDeploymentService;
import cn.crowdos.server.service.LiveParticipant;
import cn.crowdos.server.service.LiveTask;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Domain delegate handling benchmarks, real-world datasets, parameter sweeps, Geo-DP privacy
 * configuration and tradeoff analysis, incentive mechanism audits, live canvas scenario
 * serialization, and hybrid simulation stepping.
 */
public class ResearchSimulationDelegate {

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

    private final LiveRuntimeContext ctx;
    private final CampaignAndArchiveDelegate campaignDelegate;
    private final DispatchOrchestrationDelegate dispatchDelegate;
    private final QualityAndReviewDelegate qualityDelegate;
    private final ScenarioPresetSupport scenarioPresetSupport;

    public ResearchSimulationDelegate(
            LiveRuntimeContext ctx,
            CampaignAndArchiveDelegate campaignDelegate,
            DispatchOrchestrationDelegate dispatchDelegate,
            QualityAndReviewDelegate qualityDelegate,
            ScenarioPresetSupport scenarioPresetSupport) {
        this.ctx = ctx;
        this.campaignDelegate = campaignDelegate;
        this.dispatchDelegate = dispatchDelegate;
        this.qualityDelegate = qualityDelegate;
        this.scenarioPresetSupport = scenarioPresetSupport;
    }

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

        DatasetRegistry datasetRegistry = ctx.getDatasetRegistry();
        BenchmarkRunner benchmarkRunner = ctx.getBenchmarkRunner();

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
            preset = ScenarioPresetSupport.parsePreset(req.getPreset());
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
            response.setBibtex(BibTexExporter.toBibTex(algoNames, ctx.getAlgorithmCatalog()));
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
            response.setBibtex(BibTexExporter.toBibTex(algoNames, ctx.getAlgorithmCatalog()));
            response.setSvg(SvgChartExporter.toBenchmarkBarChartSvg(aggReport, metricKey));
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("scenarioName", response.getScenarioName());
        data.put("seed", Long.valueOf(response.getSeed()));
        data.put("seedCount", Integer.valueOf(response.getSeeds().size()));
        data.put("algorithmCount", Integer.valueOf(response.getResults().size()));
        ctx.getSseEventHub().publish(LiveRuntimeContext.buildEvent(
                "BENCHMARK_COMPLETED",
                "Completed benchmark on " + response.getScenarioName()
                        + " (" + response.getResults().size() + " algorithm(s), seeds="
                        + response.getSeeds().size() + ", baseSeed=" + seed + ")",
                data
        ));

        Map<String, Object> expSummary = new LinkedHashMap<>(data);
        expSummary.put("metric", metricKey.getKey());
        expSummary.put("algorithms", extractAlgorithmNames(response.getAggregatedResults()));
        campaignDelegate.recordExperimentRun(
                "BENCHMARK",
                "Benchmark: " + response.getScenarioName() + " (" + response.getResults().size() + " algos)",
                expSummary
        );

        return response;
    }

    public List<DatasetSummary> listDatasets() {
        return ctx.getDatasetRegistry().listBuiltInSamples();
    }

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

        DatasetRegistry datasetRegistry = ctx.getDatasetRegistry();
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
        String formatStr = ScenarioPresetSupport.resolveDatasetFormatString(scenario, explicitFormat);
        boolean loadToCanvas = Boolean.TRUE.equals(request.getLoadToCanvas());
        boolean clearExisting = request.getClearExisting() == null || request.getClearExisting().booleanValue();

        DatasetImportResponse response = new DatasetImportResponse();
        response.setDatasetId(datasetId);
        response.setFormat(formatStr);
        response.setScenario(scenario);
        response.setLoadedToCanvas(loadToCanvas);
        if (loadToCanvas) {
            response.setSnapshot(scenarioPresetSupport.loadDatasetIntoCanvas(
                    scenario, datasetId, formatStr, seed, clearExisting
            ));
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
        campaignDelegate.recordExperimentRun("REAL_DATASET", "Dataset Import: " + datasetId + " [" + formatStr + "]", dsSummary);

        return response;
    }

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

        DatasetRegistry datasetRegistry = ctx.getDatasetRegistry();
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
            SyntheticScenarioGenerator.Preset parsedPreset = ScenarioPresetSupport.parsePreset(request.getPreset());
            builder.basePreset(parsedPreset.name());
        }

        SweepConfig sweepConfig = builder.build();
        ParameterSweepRunner sweepRunner = new ParameterSweepRunner(ctx.getBenchmarkRunner(), datasetRegistry);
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
        response.setBibtex(BibTexExporter.toBibTex(report.getAlgorithms(), ctx.getAlgorithmCatalog()));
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
        ctx.getSseEventHub().publish(LiveRuntimeContext.buildEvent(
                "PARAMETER_SWEEP_COMPLETED",
                "Completed parameter sweep over " + param.getLabel()
                        + " (" + report.getPoints().size() + " points x " + report.getSeeds().size()
                        + " seeds, " + report.getAlgorithms().size() + " algorithm(s))",
                data
        ));

        Map<String, Object> sweepSummary = new LinkedHashMap<>(data);
        sweepSummary.put("algorithms", new ArrayList<>(report.getAlgorithms()));
        campaignDelegate.recordExperimentRun(
                "SWEEP",
                "Parameter Sweep: " + param.getLabel() + " (" + report.getScenarioSource() + ")",
                sweepSummary
        );

        return response;
    }

    public PrivacyConfigResponse getPrivacyConfig() {
        ctx.getLock().readLock().lock();
        try {
            return buildPrivacyConfigLocked();
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public PrivacyConfigResponse updatePrivacyConfig(PrivacyConfigRequest request) {
        PrivacyConfigResponse response;
        List<ServerEventPayload> events = new ArrayList<>();

        ctx.getLock().writeLock().lock();
        try {
            if (request != null) {
                if (request.getEpsilon() != null) {
                    double eps = request.getEpsilon().doubleValue();
                    if (!Double.isFinite(eps) || eps <= 0.0) {
                        throw new IllegalArgumentException("epsilon must be finite and > 0, got: " + eps);
                    }
                    ctx.setPrivacyEpsilon(eps);
                }
                if (request.getEnabled() != null) {
                    ctx.setPrivacyEnabled(request.getEnabled().booleanValue());
                }
                if (request.getSeed() != null) {
                    ctx.setPrivacySeed(request.getSeed().longValue());
                }
            }
            ctx.persistLocked();
            response = buildPrivacyConfigLocked();

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("enabled", Boolean.valueOf(response.isEnabled()));
            data.put("epsilon", Double.valueOf(response.getEpsilon()));
            data.put("seed", Long.valueOf(response.getSeed()));
            data.put("expectedPerturbationDistance", Double.valueOf(response.getExpectedPerturbationDistance()));
            data.put("meanPerturbationDistance", Double.valueOf(response.getMeanPerturbationDistance()));
            data.put("maxPerturbationDistance", Double.valueOf(response.getMaxPerturbationDistance()));
            data.put("overlayCount", Integer.valueOf(response.getOverlays().size()));
            events.add(LiveRuntimeContext.buildEvent(
                    "PRIVACY_CONFIG_UPDATED",
                    "Geo-DP privacy " + (response.isEnabled() ? "enabled" : "disabled")
                            + " (epsilon=" + LiveRuntimeContext.round4(response.getEpsilon())
                            + ", E[r]=" + LiveRuntimeContext.round4(response.getExpectedPerturbationDistance()) + ")",
                    data
            ));
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        return response;
    }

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
        ctx.getLock().readLock().lock();
        try {
            algorithm = ctx.resolveRegisteredAlgorithmLocked(requestedAlgo);
        } finally {
            ctx.getLock().readLock().unlock();
        }

        String rawPreset = (req.getPreset() == null || req.getPreset().trim().isEmpty())
                ? "HETERO_COLLAB"
                : req.getPreset().trim();
        long rawBaseSeed = req.getSeed() != null ? req.getSeed().longValue() : 42L;
        long baseSeed = rawBaseSeed;
        if (baseSeed > Long.MAX_VALUE - 1000L) {
            baseSeed = Long.MAX_VALUE - 1000L;
        } else if (baseSeed < Long.MIN_VALUE + 1000L) {
            baseSeed = Long.MIN_VALUE + 1000L;
        }
        int rawSeedsPerPoint = req.getSeedsPerPoint() != null ? req.getSeedsPerPoint().intValue() : 2;
        if (rawSeedsPerPoint < 1) {
            throw new IllegalArgumentException("seedsPerPoint must be >= 1, got: " + rawSeedsPerPoint);
        }
        int seedsPerPoint = Math.min(5, rawSeedsPerPoint);

        DatasetRegistry datasetRegistry = ctx.getDatasetRegistry();
        boolean useDataset = datasetRegistry.hasBuiltInSample(rawPreset);
        SyntheticScenarioGenerator.Preset parsedPreset = useDataset ? null : ScenarioPresetSupport.parsePreset(rawPreset);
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
                    LiveRuntimeContext.round4(eps),
                    LiveRuntimeContext.round4(theoretical),
                    LiveRuntimeContext.round4(avgPert),
                    LiveRuntimeContext.round4(avgComp),
                    LiveRuntimeContext.round4(avgDist),
                    LiveRuntimeContext.round4(overhead)
            ));
        }

        PrivacyTradeoffResponse response = new PrivacyTradeoffResponse();
        response.setAlgorithm(algorithm);
        response.setPreset(resolvedPresetLabel);
        response.setSeed(baseSeed);
        response.setSeedsPerPoint(seedsPerPoint);
        response.setPoints(points);
        response.setSvg(ResearchSvgSupport.renderPrivacyTradeoffSvg(
                algorithm, resolvedPresetLabel, baseSeed, seedsPerPoint, points
        ));

        Map<String, Object> ptSummary = new LinkedHashMap<>();
        ptSummary.put("algorithm", algorithm);
        ptSummary.put("preset", resolvedPresetLabel);
        ptSummary.put("seed", Long.valueOf(baseSeed));
        ptSummary.put("seedsPerPoint", Integer.valueOf(seedsPerPoint));
        ptSummary.put("pointCount", Integer.valueOf(points.size()));
        campaignDelegate.recordExperimentRun(
                "PRIVACY_TRADEOFF",
                "Geo-DP Tradeoff: " + algorithm + " on " + resolvedPresetLabel,
                ptSummary
        );

        return response;
    }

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

        ctx.getLock().readLock().lock();
        try {
            Coordinate refLoc = new Coordinate(50.0, 50.0);
            if (req.getTaskId() != null && !req.getTaskId().trim().isEmpty()) {
                LiveTask targetTask = ctx.requireTaskLocked(req.getTaskId());
                refLoc = targetTask.getLocation();
            } else if (!ctx.getTasksById().isEmpty()) {
                double sx = 0.0;
                double sy = 0.0;
                for (LiveTask t : ctx.getTasksById().values()) {
                    sx += t.getX();
                    sy += t.getY();
                }
                refLoc = new Coordinate(sx / ctx.getTasksById().size(), sy / ctx.getTasksById().size());
            }

            if (preferLive && ctx.getParticipantsById().size() >= 2) {
                for (LiveParticipant p : ctx.getParticipantsById().values()) {
                    double cost = Math.max(1.0, p.getBidCost());
                    double dist = p.getLocation().distanceTo(refLoc);
                    double coverageFactor = 1.0 + 0.01 * p.getSensingRadius();
                    double qualityValue = Math.max(0.1, p.getReliability() * coverageFactor)
                            / (1.0 + 0.02 * dist);
                    bidders.add(new StackelbergIncentiveMechanism.Bidder(
                            p.getId(), cost, cost, LiveRuntimeContext.round4(qualityValue), p.getReliability()
                    ));
                }
                source = "LIVE_PARTICIPANTS";
            } else {
                Random rng = new Random(seed ^ 0x494E43454E54L);
                for (int i = 0; i < participantCount; i++) {
                    double cost = LiveRuntimeContext.round4(4.0 + rng.nextDouble() * 18.0);
                    double rel = LiveRuntimeContext.round4(0.65 + rng.nextDouble() * 0.33);
                    double qualityValue = LiveRuntimeContext.round4(0.4 + rng.nextDouble() * 1.4);
                    bidders.add(new StackelbergIncentiveMechanism.Bidder(
                            "B-" + (i + 1), cost, cost, qualityValue, rel
                    ));
                }
                source = "SYNTHETIC_POOL";
            }
        } finally {
            ctx.getLock().readLock().unlock();
        }

        List<IncentiveEvaluator.IncentiveEvaluationReport> reports =
                ctx.getIncentiveEvaluator().compareAllMechanisms(bidders, budgetLimit);
        List<IncentiveMechanismSummary> summaries = new ArrayList<>(reports.size());
        for (IncentiveEvaluator.IncentiveEvaluationReport r : reports) {
            summaries.add(IncentiveMechanismSummary.fromReport(r));
        }

        IncentiveEvaluateResponse response = new IncentiveEvaluateResponse();
        response.setBudgetLimit(LiveRuntimeContext.round4(budgetLimit));
        response.setBidderCount(bidders.size());
        response.setSource(source);
        response.setMechanisms(summaries);
        response.setSvg(ResearchSvgSupport.renderIncentiveComparisonSvg(
                budgetLimit, bidders.size(), source, summaries
        ));

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("budgetLimit", Double.valueOf(response.getBudgetLimit()));
        data.put("bidderCount", Integer.valueOf(response.getBidderCount()));
        data.put("source", source);
        data.put("mechanismCount", Integer.valueOf(summaries.size()));
        ctx.getSseEventHub().publish(LiveRuntimeContext.buildEvent(
                "INCENTIVE_EVALUATED",
                "Evaluated " + summaries.size() + " incentive mechanisms (B=" + LiveRuntimeContext.round4(budgetLimit)
                        + ", bidders=" + bidders.size() + ", source=" + source + ")",
                data
        ));

        Map<String, Object> incSummary = new LinkedHashMap<>(data);
        List<String> mechNames = new ArrayList<>(summaries.size());
        for (IncentiveMechanismSummary s : summaries) {
            mechNames.add(s.getMechanismName());
        }
        incSummary.put("mechanisms", mechNames);
        campaignDelegate.recordExperimentRun(
                "INCENTIVE_AUDIT",
                "Incentive Audit (" + source + ", B=" + LiveRuntimeContext.round4(budgetLimit) + ")",
                incSummary
        );

        return response;
    }

    public ScenarioSpec buildCurrentCanvasScenario(String name) {
        ctx.getLock().readLock().lock();
        try {
            String scenarioName = (name == null || name.trim().isEmpty()) ? "live-canvas" : name.trim();
            double maxX = 100.0;
            double maxY = 100.0;

            List<SimulatedParticipantSpec> simParticipants = new ArrayList<>(ctx.getParticipantsById().size());
            for (LiveParticipant p : ctx.getParticipantsById().values()) {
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

            List<SimulatedTaskSpec> simTasks = new ArrayList<>(ctx.getTasksById().size());
            for (LiveTask t : ctx.getTasksById().values()) {
                maxX = Math.max(maxX, Math.abs(t.getX()) + 10.0);
                maxY = Math.max(maxY, Math.abs(t.getY()) + 10.0);
                List<String> validDeps = new ArrayList<>();
                for (String dep : t.getDependencyTaskIds()) {
                    if (ctx.getTasksById().containsKey(dep) && !t.getId().equals(dep)) {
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
            metadata.put("activeAlgorithm", ctx.getKernel().getActiveAlgorithm());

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
            ctx.getLock().readLock().unlock();
        }
    }

    public int getStepNumber() {
        ctx.getLock().readLock().lock();
        try {
            return ctx.getStepNumber();
        } finally {
            ctx.getLock().readLock().unlock();
        }
    }

    public void resetStepNumber() {
        ctx.getLock().writeLock().lock();
        try {
            ctx.setStepNumber(0);
        } finally {
            ctx.getLock().writeLock().unlock();
        }
    }

    public boolean hasBuiltInDataset(String sampleId) {
        return ctx.getDatasetRegistry().hasBuiltInSample(sampleId);
    }

    public SystemSnapshotResponse loadBuiltInDatasetToCanvas(
            String sampleId,
            Integer maxTasks,
            Integer maxParticipants,
            long seed,
            boolean clearExisting) {
        return scenarioPresetSupport.loadBuiltInDatasetToCanvas(
                sampleId, maxTasks, maxParticipants, seed, clearExisting
        );
    }

    public SystemSnapshotResponse loadScenarioPreset(
            ScenarioSpec scenario,
            SyntheticScenarioGenerator.Preset preset,
            long seed,
            boolean clearExisting) {
        return scenarioPresetSupport.loadScenarioPreset(scenario, preset, seed, clearExisting);
    }

    public List<LiveParticipantView> spawnVirtualWorkersBatch(List<RegisterParticipantRequest> requests) {
        return scenarioPresetSupport.spawnVirtualWorkersBatch(requests);
    }

    public HybridStepOutcome executeHybridStep(
            Long requestedSeed,
            boolean autoDispatch,
            boolean autoEvaluate,
            String evaluationMethod) {
        HybridStepOutcome result;
        List<ServerEventPayload> events = new ArrayList<>();
        FieldDeploymentService fieldDeploymentService = ctx.getFieldDeploymentService();

        ctx.getLock().writeLock().lock();
        try {
            int currentStep = ctx.incrementAndGetStepNumber();
            long effectiveSeed = requestedSeed != null
                    ? requestedSeed.longValue()
                    : (42L + currentStep * 31337L);
            Random rng = new Random(effectiveSeed);

            if (autoDispatch) {
                boolean hasReadyTask = false;
                for (LiveTask t : ctx.getTasksById().values()) {
                    if ("READY".equals(t.getLiveStatus())
                            || ("IN_PROGRESS".equals(t.getLiveStatus())
                            && t.getAssignedParticipantIds().isEmpty())) {
                        hasReadyTask = true;
                        break;
                    }
                }
                if (hasReadyTask) {
                    dispatchDelegate.dispatchLocked(new DispatchRequest(), events);
                }
            }

            int movedWorkers = 0;
            int newSubmissions = 0;
            int dropouts = 0;
            int evaluatedTasks = 0;

            for (LiveParticipant worker : ctx.getParticipantsById().values()) {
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
                        double nextX = LiveRuntimeContext.round4(worker.getX() + (activeTask.getX() - worker.getX()) * ratio);
                        double nextY = LiveRuntimeContext.round4(worker.getY() + (activeTask.getY() - worker.getY()) * ratio);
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
                        subReq.setNumericValue(Double.valueOf(LiveRuntimeContext.round4(reading)));
                    }

                    SubmissionAckResponse ack = qualityDelegate.submitDataLocked(activeTask.getId(), subReq, events);
                    newSubmissions++;
                    if (ack.isAutoEvaluated()) {
                        evaluatedTasks++;
                    }
                }
            }

            if (autoEvaluate) {
                for (LiveTask task : ctx.getTasksById().values()) {
                    if (!"COMPLETED".equals(task.getLiveStatus())
                            && !"CLOSED".equals(task.getLiveStatus())
                            && task.getVerificationMode() != VerificationMode.MANUAL_REVIEW
                            && task.isAutoSettleOnMinSubmissions()
                            && task.getSubmissionCount() >= task.getMinSubmissions()) {
                        qualityDelegate.evaluateTaskLocked(task.getId(), evaluationMethod, false, events);
                        evaluatedTasks++;
                    }
                }
            }

            ctx.persistLocked();

            Map<String, Object> stepData = new LinkedHashMap<>();
            stepData.put("stepNumber", Integer.valueOf(currentStep));
            stepData.put("movedWorkers", Integer.valueOf(movedWorkers));
            stepData.put("newSubmissions", Integer.valueOf(newSubmissions));
            stepData.put("dropouts", Integer.valueOf(dropouts));
            stepData.put("evaluatedTasks", Integer.valueOf(evaluatedTasks));
            events.add(LiveRuntimeContext.buildEvent(
                    "HYBRID_STEP",
                    "Hybrid step #" + currentStep + ": moved=" + movedWorkers
                            + ", submissions=" + newSubmissions
                            + ", dropouts=" + dropouts
                            + ", evaluated=" + evaluatedTasks,
                    stepData
            ));

            result = new HybridStepOutcome(
                    currentStep,
                    movedWorkers,
                    newSubmissions,
                    dropouts,
                    evaluatedTasks,
                    ctx.buildSnapshotLocked()
            );
        } finally {
            ctx.getLock().writeLock().unlock();
        }

        ctx.publishEvents(events);
        result.getSnapshot().setRecentEvents(ctx.getSseEventHub().getRecentEvents(50));
        return result;
    }

    public static final class HybridStepOutcome {
        private final int stepNumber;
        private final int movedWorkers;
        private final int newSubmissions;
        private final int dropouts;
        private final int evaluatedTasks;
        private final SystemSnapshotResponse snapshot;

        public HybridStepOutcome(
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

        public int getStepNumber() {
            return stepNumber;
        }

        public int getMovedWorkers() {
            return movedWorkers;
        }

        public int getNewSubmissions() {
            return newSubmissions;
        }

        public int getDropouts() {
            return dropouts;
        }

        public int getEvaluatedTasks() {
            return evaluatedTasks;
        }

        public SystemSnapshotResponse getSnapshot() {
            return snapshot;
        }
    }

    private PrivacyConfigResponse buildPrivacyConfigLocked() {
        PrivacyConfigResponse resp = new PrivacyConfigResponse();
        boolean privacyEnabled = ctx.isPrivacyEnabled();
        double privacyEpsilon = ctx.getPrivacyEpsilon();
        long privacySeed = ctx.getPrivacySeed();

        resp.setEnabled(privacyEnabled);
        resp.setEpsilon(LiveRuntimeContext.round4(privacyEpsilon));
        resp.setSeed(privacySeed);
        resp.setExpectedPerturbationDistance(
                LiveRuntimeContext.round4(PrivacyLocationConstraint.expectedPerturbationDistance(privacyEpsilon))
        );

        if (!privacyEnabled) {
            resp.setMeanPerturbationDistance(0.0);
            resp.setMaxPerturbationDistance(0.0);
            resp.setOverlays(Collections.<ParticipantPrivacyOverlay>emptyList());
            return resp;
        }

        List<ParticipantPrivacyOverlay> overlays = new ArrayList<>(ctx.getParticipantsById().size());
        double sumDist = 0.0;
        double maxDist = 0.0;
        for (LiveParticipant p : ctx.getParticipantsById().values()) {
            Coordinate trueCoord = p.getLocation();
            Coordinate perturbed = LiveRuntimeContext.computePerturbedCoordinate(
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
                    LiveRuntimeContext.round4(trueCoord.getLongitude()),
                    LiveRuntimeContext.round4(trueCoord.getLatitude()),
                    LiveRuntimeContext.round4(perturbed.getLongitude()),
                    LiveRuntimeContext.round4(perturbed.getLatitude()),
                    LiveRuntimeContext.round4(dist)
            ));
        }
        resp.setMeanPerturbationDistance(overlays.isEmpty() ? 0.0 : LiveRuntimeContext.round4(sumDist / overlays.size()));
        resp.setMaxPerturbationDistance(LiveRuntimeContext.round4(maxDist));
        resp.setOverlays(overlays);
        return resp;
    }

    private LiveTask findNextPendingTaskForWorkerLocked(LiveParticipant worker) {
        for (String taskId : worker.getAssignedTaskIds()) {
            LiveTask task = ctx.getTasksById().get(taskId);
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
        List<TaskSubmission> list = ctx.getSubmissionsByTask().get(taskId);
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
}
