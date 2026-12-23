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
package cn.crowdos.cli.service;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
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
import cn.crowdos.simsys.export.BibTexExporter;
import cn.crowdos.simsys.export.LatexReportExporter;
import cn.crowdos.simsys.export.SvgChartExporter;
import cn.crowdos.simsys.export.SweepReportExporter;
import cn.crowdos.simsys.scenario.CsvScenarioLoader;
import cn.crowdos.simsys.scenario.JsonScenarioIO;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SimParticipant;
import cn.crowdos.simsys.scenario.SimTask;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * In-process service facade unifying CrowdOS kernel, paper-backed algorithm catalog,
 * synthetic/CSV/JSON scenario I/O, simulation &amp; benchmark runner, TRO quality evaluation,
 * and SPI plugin scaffolding for the CLI, Agent, and MCP server.
 */
public class CrowdOSFacade {

    private static final Object KERNEL_EXEC_LOCK = new Object();
    private static final Set<String> BUILT_IN_ALGORITHMS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("DefaultAlgo", "PTMost", "T_Most", "T_Random", "GGA_I"))
    );

    private final SyntheticScenarioGenerator scenarioGenerator;
    private final SimulationEngine simulationEngine;
    private final BenchmarkRunner benchmarkRunner;
    private final DatasetRegistry datasetRegistry;
    private final MultiSeedBenchmarkRunner multiSeedBenchmarkRunner;
    private final ParameterSweepRunner parameterSweepRunner;
    private final QualityEvaluatorRegistry qualityEvaluatorRegistry;
    private final PluginScaffolder pluginScaffolder;
    private final ObjectMapper objectMapper;

    public CrowdOSFacade() {
        this(
                new SyntheticScenarioGenerator(),
                new SimulationEngine(),
                new QualityEvaluatorRegistry(),
                new PluginScaffolder()
        );
    }

    public CrowdOSFacade(
            SyntheticScenarioGenerator scenarioGenerator,
            SimulationEngine simulationEngine,
            QualityEvaluatorRegistry qualityEvaluatorRegistry,
            PluginScaffolder pluginScaffolder) {
        this.scenarioGenerator = scenarioGenerator == null ? new SyntheticScenarioGenerator() : scenarioGenerator;
        this.simulationEngine = simulationEngine == null ? new SimulationEngine() : simulationEngine;
        this.benchmarkRunner = new BenchmarkRunner(this.simulationEngine);
        this.datasetRegistry = new DatasetRegistry();
        this.multiSeedBenchmarkRunner = new MultiSeedBenchmarkRunner(this.benchmarkRunner, this.scenarioGenerator);
        this.parameterSweepRunner = new ParameterSweepRunner(
                this.benchmarkRunner, this.datasetRegistry, this.scenarioGenerator
        );
        this.qualityEvaluatorRegistry = qualityEvaluatorRegistry == null
                ? new QualityEvaluatorRegistry()
                : qualityEvaluatorRegistry;
        this.pluginScaffolder = pluginScaffolder == null ? new PluginScaffolder() : pluginScaffolder;
        this.objectMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    }

    public ObjectMapper getObjectMapper() {
        return objectMapper;
    }

    public DatasetRegistry getDatasetRegistry() {
        return datasetRegistry;
    }

    public QualityEvaluatorRegistry getQualityEvaluatorRegistry() {
        return qualityEvaluatorRegistry;
    }

    /**
     * Lists registered CrowdOS algorithms from an initialized {@link CrowdKernel} via {@link AlgorithmCatalog}.
     *
     * @param papersOnly when {@code true}, returns only algorithms annotated with {@code @PaperReference}
     * @return immutable list of {@link AlgorithmCatalog.AlgorithmEntry}
     */
    public List<AlgorithmCatalog.AlgorithmEntry> listAlgorithms(boolean papersOnly) {
        synchronized (KERNEL_EXEC_LOCK) {
            try {
                Kernel.shutdown();
                CrowdKernel kernel = Kernel.getKernel();
                kernel.initial();
                AlgorithmCatalog catalog = AlgorithmCatalog.fromKernel(kernel);
                return papersOnly ? catalog.listPaperAlgorithms() : catalog.listAll();
            } finally {
                Kernel.shutdown();
            }
        }
    }

    /**
     * Parses a preset string flexibly (accepting e.g. {@code CAMPUS_MCS} or {@code campus-mcs}).
     *
     * @param presetName preset identifier
     * @return matching {@link SyntheticScenarioGenerator.Preset}
     */
    public static SyntheticScenarioGenerator.Preset parsePreset(String presetName) {
        if (presetName == null || presetName.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Preset must not be null or blank. Valid presets: "
                            + Arrays.toString(SyntheticScenarioGenerator.Preset.values())
            );
        }
        String normalized = presetName.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        try {
            return SyntheticScenarioGenerator.Preset.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "Unknown preset '" + presetName + "'. Valid presets: "
                            + Arrays.toString(SyntheticScenarioGenerator.Preset.values()),
                    e
            );
        }
    }

    /**
     * Generates a deterministic synthetic scenario from a preset and optionally writes it to disk.
     *
     * @param presetName       preset identifier
     * @param seed             random seed
     * @param taskCount        optional override for task count
     * @param participantCount optional override for participant count
     * @param outputPath       optional JSON output file path
     * @return generated {@link ScenarioSpec}
     * @throws IOException if writing {@code outputPath} fails
     */
    public ScenarioSpec generateScenario(
            String presetName,
            long seed,
            Integer taskCount,
            Integer participantCount,
            Path outputPath) throws IOException {
        SyntheticScenarioGenerator.Preset preset = parsePreset(presetName);
        SyntheticScenarioGenerator.GeneratorConfig config = SyntheticScenarioGenerator.presetConfig(preset, seed);
        if (taskCount != null) {
            config.taskCount(taskCount.intValue());
        }
        if (participantCount != null) {
            config.participantCount(participantCount.intValue());
        }
        ScenarioSpec spec = scenarioGenerator.generate(config);
        if (outputPath != null) {
            JsonScenarioIO.writeToFile(spec, outputPath);
        }
        return spec;
    }

    /**
     * Loads a {@link ScenarioSpec} from either a JSON file path or raw JSON string.
     *
     * @param scenarioPath optional JSON scenario path
     * @param scenarioJson optional inline JSON scenario string
     * @return validated {@link ScenarioSpec}
     * @throws IOException if reading {@code scenarioPath} fails
     */
    public ScenarioSpec loadScenario(Path scenarioPath, String scenarioJson) throws IOException {
        if (scenarioPath != null) {
            return JsonScenarioIO.readFromFile(scenarioPath);
        }
        if (scenarioJson != null && !scenarioJson.trim().isEmpty()) {
            return JsonScenarioIO.fromJson(scenarioJson);
        }
        throw new IllegalArgumentException("Either scenarioPath or scenarioJson must be provided");
    }

    /**
     * Loads a {@link ScenarioSpec} from participants and tasks CSV files via {@link CsvScenarioLoader}.
     *
     * @param participantsCsv participants CSV path
     * @param tasksCsv        tasks CSV path
     * @param scenarioName    name assigned to loaded scenario
     * @return validated {@link ScenarioSpec}
     * @throws IOException if reading fails
     */
    public ScenarioSpec loadScenarioFromCsv(Path participantsCsv, Path tasksCsv, String scenarioName)
            throws IOException {
        if (scenarioName == null || scenarioName.trim().isEmpty()) {
            return CsvScenarioLoader.load(participantsCsv, tasksCsv);
        }
        return CsvScenarioLoader.load(participantsCsv, tasksCsv, scenarioName);
    }

    /**
     * Lists all built-in anonymized research sample datasets bundled in {@link DatasetRegistry}.
     *
     * @return immutable list of {@link DatasetSummary}
     */
    public List<DatasetSummary> listBuiltInDatasets() {
        return datasetRegistry.listBuiltInSamples();
    }

    /**
     * Formats built-in dataset summaries as an aligned ASCII table, Markdown table, or JSON string.
     *
     * @param datasets dataset summaries
     * @param format   {@code table}, {@code md}, or {@code json}
     * @return formatted string
     * @throws IOException if JSON serialization fails
     */
    public String formatDatasets(List<DatasetSummary> datasets, String format) throws IOException {
        String norm = (format == null || format.trim().isEmpty()) ? "table" : format.trim().toLowerCase(Locale.ROOT);
        if ("json".equals(norm)) {
            return objectMapper.writeValueAsString(datasets);
        }
        if ("md".equals(norm) || "markdown".equals(norm)) {
            StringBuilder sb = new StringBuilder();
            sb.append("| Sample ID | Format | Participants | Tasks | Slots | Records | Description |\n");
            sb.append("|---|---|---:|---:|---:|---:|---|\n");
            for (DatasetSummary d : datasets) {
                sb.append("| ").append(d.getId())
                        .append(" | ").append(d.getFormat() == null ? "-" : d.getFormat().name())
                        .append(" | ").append(d.getParticipantCount())
                        .append(" | ").append(d.getTaskCount())
                        .append(" | ").append(d.getTimeSlots())
                        .append(" | ").append(d.getRecordCount())
                        .append(" | ").append(d.getDescription() == null ? "-" : d.getDescription())
                        .append(" |\n");
            }
            return sb.toString();
        }
        if (!"table".equals(norm)) {
            throw new IllegalArgumentException("Unsupported format '" + format + "'. Expected: table, md, or json");
        }
        int idW = "Sample ID".length();
        int fmtW = "Format".length();
        for (DatasetSummary d : datasets) {
            idW = Math.max(idW, d.getId().length());
            fmtW = Math.max(fmtW, (d.getFormat() == null ? "-" : d.getFormat().name()).length());
        }
        String rowFmt = "%-" + idW + "s  %-" + fmtW + "s  %-12s  %-5s  %-5s  %-7s  %s%n";
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, rowFmt,
                "Sample ID", "Format", "Participants", "Tasks", "Slots", "Records", "Description"));
        sb.append(String.format(Locale.US, rowFmt,
                repeat('-', idW), repeat('-', fmtW), repeat('-', 12),
                repeat('-', 5), repeat('-', 5), repeat('-', 7), repeat('-', 11)));
        for (DatasetSummary d : datasets) {
            sb.append(String.format(Locale.US, rowFmt,
                    d.getId(),
                    d.getFormat() == null ? "-" : d.getFormat().name(),
                    String.valueOf(d.getParticipantCount()),
                    String.valueOf(d.getTaskCount()),
                    String.valueOf(d.getTimeSlots()),
                    String.valueOf(d.getRecordCount()),
                    d.getDescription() == null ? "-" : d.getDescription()));
        }
        return sb.toString();
    }

    /**
     * Imports a real-world dataset from a built-in sample, a local file/directory, or raw UTF-8 text
     * into a validated {@link ScenarioSpec}.
     *
     * @param format     dataset format (required for {@code inputPath} or {@code rawContent}; optional for {@code sampleId})
     * @param inputPath  optional local file or directory path
     * @param sampleId   optional built-in sample identifier (e.g. {@code geolife_sample}, {@code foursquare_sample})
     * @param rawContent optional inline raw dataset text content
     * @param options    optional {@link DatasetImportOptions} (uses defaults when {@code null})
     * @return validated {@link ScenarioSpec}
     * @throws IOException if file reading fails
     */
    public ScenarioSpec importDataset(
            DatasetFormat format,
            Path inputPath,
            String sampleId,
            String rawContent,
            DatasetImportOptions options) throws IOException {
        return importDataset(format, inputPath, sampleId, rawContent, options, null);
    }

    /**
     * Imports a real-world dataset and optionally persists the generated {@link ScenarioSpec} JSON to {@code outputPath}.
     *
     * @param format     dataset format (required for {@code inputPath} or {@code rawContent}; optional for {@code sampleId})
     * @param inputPath  optional local file or directory path
     * @param sampleId   optional built-in sample identifier
     * @param rawContent optional inline raw dataset text content
     * @param options    optional {@link DatasetImportOptions}
     * @param outputPath optional output JSON file path
     * @return validated {@link ScenarioSpec}
     * @throws IOException if reading or writing fails
     */
    public ScenarioSpec importDataset(
            DatasetFormat format,
            Path inputPath,
            String sampleId,
            String rawContent,
            DatasetImportOptions options,
            Path outputPath) throws IOException {
        ScenarioSpec spec;
        if (sampleId != null && !sampleId.trim().isEmpty()) {
            spec = datasetRegistry.loadBuiltInSample(sampleId.trim(), options);
        } else if (inputPath != null) {
            if (format == null) {
                throw new IllegalArgumentException("DatasetFormat is required when importing from inputPath");
            }
            spec = datasetRegistry.importFromFile(format, inputPath, options);
        } else if (rawContent != null && !rawContent.trim().isEmpty()) {
            if (format == null) {
                throw new IllegalArgumentException("DatasetFormat is required when importing from rawContent");
            }
            spec = datasetRegistry.importFromText(format, rawContent, options);
        } else {
            throw new IllegalArgumentException(
                    "One of sampleId, inputPath, or rawContent must be provided to import a dataset"
            );
        }
        spec.validate();
        if (outputPath != null) {
            JsonScenarioIO.writeToFile(spec, outputPath);
        }
        return spec;
    }

    /**
     * Serializes a {@link ScenarioSpec} to formatted JSON via {@link JsonScenarioIO}.
     *
     * @param spec scenario specification
     * @return formatted JSON string
     */
    public String scenarioToJson(ScenarioSpec spec) {
        return JsonScenarioIO.toJson(spec);
    }

    /**
     * Runs task assignment for a single algorithm on a scenario and optionally saves JSON output.
     *
     * @param algorithmName registered CrowdOS algorithm name
     * @param scenario      validated scenario specification
     * @param outputPath    optional output path for JSON result
     * @return {@link AssignmentRunResult}
     * @throws IOException if writing {@code outputPath} fails
     */
    public AssignmentRunResult runAssignment(String algorithmName, ScenarioSpec scenario, Path outputPath)
            throws IOException {
        if (algorithmName == null || algorithmName.trim().isEmpty()) {
            throw new IllegalArgumentException("Algorithm name must not be null or blank");
        }
        if (scenario == null) {
            throw new IllegalArgumentException("ScenarioSpec must not be null");
        }
        scenario.validate();
        String trimmedAlgo = algorithmName.trim();

        AssignmentRunResult result;
        synchronized (KERNEL_EXEC_LOCK) {
            try {
                Kernel.shutdown();
                CrowdKernel kernel = Kernel.getKernel();
                kernel.initial();
                kernel.algoSelect(trimmedAlgo);

                String paperVenue = resolveVenue(trimmedAlgo, kernel.getAlgorithmMetadata(trimmedAlgo));

                List<SimParticipant> participants = scenario.instantiateParticipants();
                List<SimTask> tasks = scenario.instantiateTasks();
                for (SimParticipant p : participants) {
                    kernel.registerParticipant(p);
                }
                for (SimTask t : tasks) {
                    kernel.submitTask(t);
                }

                long startNanos = System.nanoTime();
                List<List<Participant>> scheme = tasks.isEmpty()
                        ? Collections.<List<Participant>>emptyList()
                        : kernel.getTaskAssignmentScheme(new ArrayList<Task>(tasks));
                double runtimeMillis = (System.nanoTime() - startNanos) / 1_000_000.0;

                Map<String, List<String>> assignments = new LinkedHashMap<>();
                Map<String, Coordinate> workerPositions = new LinkedHashMap<>();
                for (SimParticipant p : participants) {
                    workerPositions.put(p.getId(), p.getLocation());
                }

                int assignedTasks = 0;
                double totalTravelDistance = 0.0;
                double totalCost = 0.0;

                for (int i = 0; i < tasks.size(); i++) {
                    SimTask task = tasks.get(i);
                    List<Participant> assigned = (scheme != null && i < scheme.size() && scheme.get(i) != null)
                            ? scheme.get(i)
                            : Collections.<Participant>emptyList();
                    Set<String> workerIds = new LinkedHashSet<>();
                    for (Participant p : assigned) {
                        if (p == null) {
                            continue;
                        }
                        String workerId = (p instanceof SimParticipant)
                                ? ((SimParticipant) p).getId()
                                : ("P@" + System.identityHashCode(p));
                        if (!workerIds.add(workerId)) {
                            continue;
                        }
                        Coordinate current = workerPositions.get(workerId);
                        if (current != null && task.getLocation() != null) {
                            totalTravelDistance += current.distanceTo(task.getLocation());
                            workerPositions.put(workerId, task.getLocation());
                        }
                        if (p instanceof SimParticipant) {
                            totalCost += ((SimParticipant) p).getBidCost();
                        }
                    }
                    if (!workerIds.isEmpty()) {
                        assignedTasks++;
                    }
                    assignments.put(task.getId(), new ArrayList<>(workerIds));
                }

                double assignmentRate = tasks.isEmpty() ? 0.0 : ((double) assignedTasks / (double) tasks.size());
                result = new AssignmentRunResult(
                        trimmedAlgo,
                        paperVenue,
                        scenario.getName(),
                        participants.size(),
                        tasks.size(),
                        assignedTasks,
                        assignmentRate,
                        totalTravelDistance,
                        totalCost,
                        runtimeMillis,
                        assignments
                );
            } finally {
                Kernel.shutdown();
            }
        }

        if (outputPath != null) {
            writeUtf8(outputPath, objectMapper.writeValueAsString(result));
        }
        return result;
    }

    /**
     * Runs a multi-algorithm benchmark comparison on a scenario and renders it in Markdown, CSV,
     * JSON, LaTeX, BibTeX, or SVG format.
     *
     * @param algorithms        algorithm names (empty or containing {@code "all"} runs all discovered algorithms)
     * @param scenario          validated scenario specification
     * @param seed              simulation seed
     * @param timeSlots         number of discrete simulation slots ({@code <= 0} uses scenario's timeSlots)
     * @param enableReliability whether to simulate stochastic worker reliability dropouts
     * @param enableNoise       whether to inject sensing noise &amp; malicious workers for TRO evaluation
     * @param format            output format: {@code md} (default), {@code csv}, {@code json}, {@code latex}, {@code bibtex}, or {@code svg}
     * @param outputPath        optional file path to write the exported report
     * @return {@link BenchmarkRunOutput}
     * @throws IOException if writing {@code outputPath} fails
     */
    public BenchmarkRunOutput runBenchmark(
            List<String> algorithms,
            ScenarioSpec scenario,
            long seed,
            int timeSlots,
            boolean enableReliability,
            boolean enableNoise,
            String format,
            Path outputPath) throws IOException {
        return runBenchmark(
                algorithms, scenario, seed, timeSlots, enableReliability, enableNoise,
                format, MetricKey.COMPLETION_RATE, outputPath
        );
    }

    /**
     * Runs a single-seed multi-algorithm benchmark comparison on a scenario and renders it in
     * Markdown, CSV, JSON, LaTeX, BibTeX, or SVG format (selecting {@code metric} for SVG charts).
     *
     * @param algorithms        algorithm names (empty or containing {@code "all"} runs all discovered algorithms)
     * @param scenario          validated scenario specification
     * @param seed              simulation seed
     * @param timeSlots         number of discrete simulation slots ({@code <= 0} uses scenario's timeSlots)
     * @param enableReliability whether to simulate stochastic worker reliability dropouts
     * @param enableNoise       whether to inject sensing noise &amp; malicious workers for TRO evaluation
     * @param format            output format: {@code md}, {@code csv}, {@code json}, {@code latex}, {@code bibtex}, or {@code svg}
     * @param metric            target metric for SVG chart rendering (defaults to {@link MetricKey#COMPLETION_RATE})
     * @param outputPath        optional file path to write the exported report
     * @return {@link BenchmarkRunOutput}
     * @throws IOException if writing {@code outputPath} fails
     */
    public BenchmarkRunOutput runBenchmark(
            List<String> algorithms,
            ScenarioSpec scenario,
            long seed,
            int timeSlots,
            boolean enableReliability,
            boolean enableNoise,
            String format,
            MetricKey metric,
            Path outputPath) throws IOException {
        if (scenario == null) {
            throw new IllegalArgumentException("ScenarioSpec must not be null");
        }
        scenario.validate();
        String normalizedFormat = normalizePublicationFormat(format);
        MetricKey effectiveMetric = metric == null ? MetricKey.COMPLETION_RATE : metric;
        SimulationConfig config = buildSimulationConfig(seed, timeSlots, enableReliability, enableNoise);

        BenchmarkReport report;
        synchronized (KERNEL_EXEC_LOCK) {
            List<String> resolved = resolveAlgorithmsLocked(algorithms);
            report = benchmarkRunner.run(scenario, resolved, config);
        }

        String formatted;
        if ("csv".equals(normalizedFormat)) {
            formatted = ReportExporter.toCsv(report);
            if (outputPath != null) {
                ReportExporter.exportCsv(report, outputPath);
            }
        } else if ("json".equals(normalizedFormat)) {
            formatted = ReportExporter.toJson(report);
            if (outputPath != null) {
                ReportExporter.exportJson(report, outputPath);
            }
        } else if ("latex".equals(normalizedFormat)) {
            AggregatedBenchmarkReport aggregated = toSingleSeedAggregated(report);
            formatted = LatexReportExporter.toLatexTable(aggregated);
            if (outputPath != null) {
                LatexReportExporter.exportLatex(aggregated, outputPath);
            }
        } else if ("bibtex".equals(normalizedFormat)) {
            formatted = toBibTex(extractAlgorithmNames(report));
            if (outputPath != null) {
                writeUtf8(outputPath, formatted);
            }
        } else if ("svg".equals(normalizedFormat)) {
            AggregatedBenchmarkReport aggregated = toSingleSeedAggregated(report);
            formatted = SvgChartExporter.toBenchmarkBarChartSvg(aggregated, effectiveMetric);
            if (outputPath != null) {
                SvgChartExporter.exportBenchmarkBarChartSvg(aggregated, effectiveMetric, outputPath);
            }
        } else {
            formatted = ReportExporter.toMarkdown(report);
            if (outputPath != null) {
                ReportExporter.exportMarkdown(report, outputPath);
            }
        }

        return new BenchmarkRunOutput(
                report,
                normalizedFormat,
                formatted,
                outputPath == null ? null : outputPath.toAbsolutePath().normalize().toString()
        );
    }

    /**
     * Runs a multi-seed benchmark on a fixed {@link ScenarioSpec} via {@link MultiSeedBenchmarkRunner}
     * and returns an {@link AggregatedBenchmarkReport} with mean &plusmn; unbiased std statistics.
     *
     * @param algorithms        algorithm names (empty or containing {@code "all"} runs all discovered algorithms)
     * @param scenario          fixed validated scenario specification
     * @param baseSeed          starting deterministic random seed
     * @param seedCount         number of seeds (&ge; 1)
     * @param timeSlots         discrete simulation time slots ({@code <= 0} uses scenario's timeSlots)
     * @param enableReliability whether to simulate stochastic worker reliability dropouts
     * @param enableNoise       whether to inject sensing noise &amp; malicious workers for TRO evaluation
     * @return {@link AggregatedBenchmarkReport}
     */
    public AggregatedBenchmarkReport runMultiSeedBenchmark(
            List<String> algorithms,
            ScenarioSpec scenario,
            long baseSeed,
            int seedCount,
            int timeSlots,
            boolean enableReliability,
            boolean enableNoise) {
        if (scenario == null) {
            throw new IllegalArgumentException("ScenarioSpec must not be null");
        }
        if (seedCount < 1) {
            throw new IllegalArgumentException("seedCount must be >= 1, got: " + seedCount);
        }
        scenario.validate();
        SimulationConfig config = buildSimulationConfig(baseSeed, timeSlots, enableReliability, enableNoise);

        synchronized (KERNEL_EXEC_LOCK) {
            List<String> resolved = resolveAlgorithmsLocked(algorithms);
            return multiSeedBenchmarkRunner.run(scenario, resolved, config, baseSeed, seedCount);
        }
    }

    /**
     * Runs a multi-seed benchmark regenerating a synthetic preset scenario independently for each seed.
     *
     * @param algorithms        algorithm names (empty or containing {@code "all"} runs all discovered algorithms)
     * @param presetName        preset identifier
     * @param baseSeed          starting deterministic random seed
     * @param seedCount         number of seeds (&ge; 1)
     * @param timeSlots         discrete simulation time slots ({@code <= 0} uses scenario's timeSlots)
     * @param enableReliability whether to simulate stochastic worker reliability dropouts
     * @param enableNoise       whether to inject sensing noise &amp; malicious workers for TRO evaluation
     * @return {@link AggregatedBenchmarkReport}
     */
    public AggregatedBenchmarkReport runMultiSeedPresetBenchmark(
            List<String> algorithms,
            String presetName,
            long baseSeed,
            int seedCount,
            int timeSlots,
            boolean enableReliability,
            boolean enableNoise) {
        if (seedCount < 1) {
            throw new IllegalArgumentException("seedCount must be >= 1, got: " + seedCount);
        }
        SyntheticScenarioGenerator.Preset preset = parsePreset(presetName);
        SimulationConfig config = buildSimulationConfig(baseSeed, timeSlots, enableReliability, enableNoise);

        synchronized (KERNEL_EXEC_LOCK) {
            List<String> resolved = resolveAlgorithmsLocked(algorithms);
            return multiSeedBenchmarkRunner.runPreset(preset, resolved, config, baseSeed, seedCount);
        }
    }

    /**
     * Formats a multi-seed {@link AggregatedBenchmarkReport} in {@code md}, {@code csv}, {@code json},
     * {@code latex}, {@code bibtex}, or {@code svg} format.
     *
     * @param report aggregated benchmark report
     * @param format target output format
     * @param metric target metric for SVG bar chart (defaults to {@link MetricKey#COMPLETION_RATE})
     * @return formatted report string
     */
    public String formatAggregatedBenchmark(
            AggregatedBenchmarkReport report,
            String format,
            MetricKey metric) {
        if (report == null) {
            throw new IllegalArgumentException("AggregatedBenchmarkReport must not be null");
        }
        String normalizedFormat = normalizePublicationFormat(format);
        MetricKey effectiveMetric = metric == null ? MetricKey.COMPLETION_RATE : metric;
        switch (normalizedFormat) {
            case "csv":
                return SweepReportExporter.toCsv(report);
            case "json":
                return SweepReportExporter.toJson(report);
            case "latex":
                return LatexReportExporter.toLatexTable(report);
            case "bibtex":
                return toBibTex(extractAlgorithmNames(report));
            case "svg":
                return SvgChartExporter.toBenchmarkBarChartSvg(report, effectiveMetric);
            case "md":
            default:
                return SweepReportExporter.toMarkdown(report);
        }
    }

    /**
     * Formats and optionally writes a multi-seed {@link AggregatedBenchmarkReport} to {@code outputPath}.
     *
     * @param report     aggregated benchmark report
     * @param format     target output format ({@code md|csv|json|latex|bibtex|svg})
     * @param metric     target metric for SVG bar chart
     * @param outputPath optional file path to persist formatted content
     * @return formatted report string
     * @throws IOException if writing {@code outputPath} fails
     */
    public String exportAggregatedBenchmark(
            AggregatedBenchmarkReport report,
            String format,
            MetricKey metric,
            Path outputPath) throws IOException {
        String content = formatAggregatedBenchmark(report, format, metric);
        if (outputPath != null) {
            writeUtf8(outputPath, content);
        }
        return content;
    }

    /**
     * Generates verified BibTeX entries for the specified algorithms using runtime {@code @PaperReference} metadata.
     *
     * @param algorithmNames algorithm names (when {@code null}, cites all paper-backed algorithms)
     * @return BibTeX bibliography string
     */
    public String toBibTex(Collection<String> algorithmNames) {
        synchronized (KERNEL_EXEC_LOCK) {
            try {
                Kernel.shutdown();
                CrowdKernel kernel = Kernel.getKernel();
                kernel.initial();
                AlgorithmCatalog catalog = AlgorithmCatalog.fromKernel(kernel);
                return BibTexExporter.toBibTex(algorithmNames, catalog);
            } finally {
                Kernel.shutdown();
            }
        }
    }

    /**
     * Runs a multi-seed 1D parameter sensitivity sweep via {@link ParameterSweepRunner} and builds
     * all publication export formats (Markdown, CSV, LaTeX, BibTeX, SVG) plus the requested primary format.
     *
     * @param config sweep configuration
     * @param metric primary metric for Markdown, LaTeX, and SVG exports (defaults to {@link MetricKey#COMPLETION_RATE})
     * @param format primary output format ({@code md|csv|json|latex|bibtex|svg}, default {@code md})
     * @return {@link SweepRunOutput}
     */
    public SweepRunOutput runParameterSweep(SweepConfig config, MetricKey metric, String format) {
        if (config == null) {
            throw new IllegalArgumentException("SweepConfig must not be null");
        }
        config.validate();
        MetricKey effectiveMetric = metric == null ? MetricKey.COMPLETION_RATE : metric;
        String normalizedFormat = normalizePublicationFormat(format);

        ParameterSweepReport report;
        String bibtex;
        synchronized (KERNEL_EXEC_LOCK) {
            report = parameterSweepRunner.run(config);
            try {
                Kernel.shutdown();
                CrowdKernel kernel = Kernel.getKernel();
                kernel.initial();
                AlgorithmCatalog catalog = AlgorithmCatalog.fromKernel(kernel);
                bibtex = BibTexExporter.toBibTex(report.getAlgorithms(), catalog);
            } finally {
                Kernel.shutdown();
            }
        }

        String markdown = SweepReportExporter.toMarkdown(report, effectiveMetric);
        String csv = SweepReportExporter.toCsv(report);
        String json = SweepReportExporter.toJson(report);
        String latex = LatexReportExporter.toLatexTable(report, effectiveMetric);
        String svg = SvgChartExporter.toSweepLineChartSvg(report, effectiveMetric);

        String formattedText;
        switch (normalizedFormat) {
            case "csv":
                formattedText = csv;
                break;
            case "json":
                formattedText = json;
                break;
            case "latex":
                formattedText = latex;
                break;
            case "bibtex":
                formattedText = bibtex;
                break;
            case "svg":
                formattedText = svg;
                break;
            case "md":
            default:
                formattedText = markdown;
                break;
        }

        return new SweepRunOutput(
                report,
                effectiveMetric,
                normalizedFormat,
                formattedText,
                markdown,
                csv,
                latex,
                bibtex,
                svg,
                null
        );
    }

    /**
     * Runs a multi-seed 1D parameter sensitivity sweep and optionally writes the formatted report to {@code outputPath}.
     *
     * @param config     sweep configuration
     * @param metric     primary metric for Markdown, LaTeX, and SVG exports
     * @param format     primary output format ({@code md|csv|json|latex|bibtex|svg})
     * @param outputPath optional file path to write {@code formattedText}
     * @return {@link SweepRunOutput}
     * @throws IOException if writing {@code outputPath} fails
     */
    public SweepRunOutput runParameterSweep(
            SweepConfig config,
            MetricKey metric,
            String format,
            Path outputPath) throws IOException {
        SweepRunOutput raw = runParameterSweep(config, metric, format);
        if (outputPath == null) {
            return raw;
        }
        writeUtf8(outputPath, raw.getFormattedText());
        return new SweepRunOutput(
                raw.getReport(),
                raw.getMetric(),
                raw.getFormat(),
                raw.getFormattedText(),
                raw.getMarkdown(),
                raw.getCsv(),
                raw.getLatex(),
                raw.getBibtex(),
                raw.getSvg(),
                outputPath.toAbsolutePath().normalize().toString()
        );
    }

    /**
     * Evaluates task submission quality via {@link QualityEvaluatorRegistry}.
     *
     * @param taskId          task identifier (optional if inferable from submissions)
     * @param method          evaluator method ({@code truth-discovery}, {@code majority}, {@code outlier-mean})
     * @param inputPath       optional JSON file containing submissions
     * @param submissionsJson optional inline JSON string containing submissions
     * @return immutable {@link QualityReport}
     * @throws IOException if reading or parsing fails
     */
    public QualityReport evaluateQuality(
            String taskId,
            String method,
            Path inputPath,
            String submissionsJson) throws IOException {
        String rawJson;
        if (inputPath != null) {
            rawJson = new String(Files.readAllBytes(inputPath), StandardCharsets.UTF_8);
        } else if (submissionsJson != null && !submissionsJson.trim().isEmpty()) {
            rawJson = submissionsJson;
        } else {
            throw new IllegalArgumentException("Either inputPath or submissionsJson must be provided");
        }

        String resolvedMethod = (method == null || method.trim().isEmpty()) ? "truth-discovery" : method.trim();
        ParsedSubmissions parsed = parseSubmissionsJson(rawJson, taskId);
        return qualityEvaluatorRegistry.evaluate(resolvedMethod, parsed.taskId, parsed.submissions);
    }

    /**
     * Evaluates already-constructed {@link TaskSubmission} objects.
     *
     * @param taskId      task identifier
     * @param method      evaluator method name
     * @param submissions submission list
     * @return {@link QualityReport}
     */
    public QualityReport evaluateQuality(String taskId, String method, List<TaskSubmission> submissions) {
        String resolvedMethod = (method == null || method.trim().isEmpty()) ? "truth-discovery" : method.trim();
        String resolvedTaskId = (taskId == null || taskId.trim().isEmpty()) ? "t1" : taskId.trim();
        return qualityEvaluatorRegistry.evaluate(resolvedMethod, resolvedTaskId, submissions);
    }

    /**
     * Scaffolds a standalone CrowdOS SPI algorithm plugin Maven project.
     *
     * @param name        algorithm/plugin name
     * @param packageName Java package name (defaults to {@link PluginScaffolder#DEFAULT_PACKAGE})
     * @param outputDir   target directory
     * @return {@link ScaffoldResult}
     * @throws IOException if file creation fails
     */
    public ScaffoldResult scaffoldPlugin(String name, String packageName, Path outputDir) throws IOException {
        return pluginScaffolder.scaffold(name, packageName, outputDir);
    }

    /**
     * Formats an algorithm list as a human-readable table, Markdown table, or JSON string.
     *
     * @param entries algorithm entries
     * @param format  {@code table}, {@code md}, or {@code json}
     * @return rendered string
     * @throws IOException if JSON serialization fails
     */
    public String formatAlgorithms(List<AlgorithmCatalog.AlgorithmEntry> entries, String format) throws IOException {
        String norm = (format == null || format.trim().isEmpty()) ? "table" : format.trim().toLowerCase(Locale.ROOT);
        if ("json".equals(norm)) {
            return objectMapper.writeValueAsString(entries);
        }
        if ("md".equals(norm) || "markdown".equals(norm)) {
            StringBuilder sb = new StringBuilder();
            sb.append("| Algorithm | Source | Venue | Year | Category | Paper Title |\n");
            sb.append("|---|---|---|---|---|---|\n");
            for (AlgorithmCatalog.AlgorithmEntry e : entries) {
                sb.append("| ").append(e.getName())
                        .append(" | ").append(e.isBuiltIn() ? "Built-in" : "SPI")
                        .append(" | ").append(e.getVenue().isEmpty() ? "-" : e.getVenue())
                        .append(" | ").append(e.getYear() > 0 ? e.getYear() : "-")
                        .append(" | ").append(e.getCategory().isEmpty() ? "-" : e.getCategory())
                        .append(" | ").append(e.getPaperTitle().isEmpty() ? "-" : e.getPaperTitle())
                        .append(" |\n");
            }
            return sb.toString();
        }
        if (!"table".equals(norm)) {
            throw new IllegalArgumentException("Unsupported format '" + format + "'. Expected: table, md, or json");
        }
        int nameW = "Algorithm".length();
        int srcW = "Source".length();
        int venueW = "Venue".length();
        int yearW = "Year".length();
        int catW = "Category".length();
        for (AlgorithmCatalog.AlgorithmEntry e : entries) {
            nameW = Math.max(nameW, e.getName().length());
            srcW = Math.max(srcW, (e.isBuiltIn() ? "Built-in" : "SPI").length());
            venueW = Math.max(venueW, (e.getVenue().isEmpty() ? "-" : e.getVenue()).length());
            yearW = Math.max(yearW, (e.getYear() > 0 ? String.valueOf(e.getYear()) : "-").length());
            catW = Math.max(catW, (e.getCategory().isEmpty() ? "-" : e.getCategory()).length());
        }
        String rowFmt = "%-" + nameW + "s  %-" + srcW + "s  %-" + venueW + "s  %-" + yearW + "s  %-" + catW + "s  %s%n";
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, rowFmt, "Algorithm", "Source", "Venue", "Year", "Category", "Paper Title"));
        sb.append(String.format(Locale.US, rowFmt,
                repeat('-', nameW), repeat('-', srcW), repeat('-', venueW),
                repeat('-', yearW), repeat('-', catW), repeat('-', 11)));
        for (AlgorithmCatalog.AlgorithmEntry e : entries) {
            sb.append(String.format(Locale.US, rowFmt,
                    e.getName(),
                    e.isBuiltIn() ? "Built-in" : "SPI",
                    e.getVenue().isEmpty() ? "-" : e.getVenue(),
                    e.getYear() > 0 ? String.valueOf(e.getYear()) : "-",
                    e.getCategory().isEmpty() ? "-" : e.getCategory(),
                    e.getPaperTitle().isEmpty() ? "-" : e.getPaperTitle()));
        }
        return sb.toString();
    }

    private ParsedSubmissions parseSubmissionsJson(String rawJson, String requestedTaskId) throws IOException {
        JsonNode root;
        try {
            root = objectMapper.readTree(rawJson);
        } catch (IOException e) {
            throw new IllegalArgumentException("Invalid submissions JSON: " + e.getMessage(), e);
        }
        if (root == null) {
            throw new IllegalArgumentException("Submissions JSON must not be empty");
        }

        String wrapperTaskId = null;
        JsonNode arrayNode;
        if (root.isArray()) {
            arrayNode = root;
        } else if (root.isObject() && root.has("submissions") && root.get("submissions").isArray()) {
            arrayNode = root.get("submissions");
            if (root.hasNonNull("taskId")) {
                wrapperTaskId = root.get("taskId").asText();
            }
        } else {
            throw new IllegalArgumentException(
                    "Submissions JSON must be a JSON array or an object with a 'submissions' array"
            );
        }

        String explicitTaskId = (requestedTaskId != null && !requestedTaskId.trim().isEmpty())
                ? requestedTaskId.trim()
                : (wrapperTaskId != null && !wrapperTaskId.trim().isEmpty() ? wrapperTaskId.trim() : null);

        List<TaskSubmission> all = new ArrayList<>();
        String inferredTaskId = explicitTaskId;
        int idx = 0;
        for (JsonNode item : arrayNode) {
            idx++;
            if (!item.isObject()) {
                throw new IllegalArgumentException("Submission item #" + idx + " must be a JSON object");
            }
            String itemTaskId = textOrNull(item, "taskId");
            if (itemTaskId == null || itemTaskId.trim().isEmpty()) {
                itemTaskId = (inferredTaskId != null) ? inferredTaskId : "t1";
            } else {
                itemTaskId = itemTaskId.trim();
                if (inferredTaskId == null) {
                    inferredTaskId = itemTaskId;
                }
            }
            String participantId = textOrNull(item, "participantId");
            if (participantId == null || participantId.trim().isEmpty()) {
                participantId = textOrNull(item, "workerId");
            }
            if (participantId == null || participantId.trim().isEmpty()) {
                throw new IllegalArgumentException("Submission item #" + idx + " is missing 'participantId'");
            }
            Double numericValue = null;
            if (item.hasNonNull("numericValue")) {
                numericValue = Double.valueOf(item.get("numericValue").asDouble());
            } else if (item.hasNonNull("value") && item.get("value").isNumber()) {
                numericValue = Double.valueOf(item.get("value").asDouble());
            }
            String categoryValue = textOrNull(item, "categoryValue");
            if (categoryValue == null && item.hasNonNull("label")) {
                categoryValue = item.get("label").asText();
            } else if (categoryValue == null && item.hasNonNull("value") && item.get("value").isTextual()) {
                categoryValue = item.get("value").asText();
            }
            String payload = textOrNull(item, "payload");
            long timestamp = item.hasNonNull("timestamp") ? item.get("timestamp").asLong() : System.currentTimeMillis();

            all.add(new TaskSubmission(itemTaskId, participantId.trim(), numericValue, categoryValue, payload, timestamp));
        }

        String finalTaskId = (inferredTaskId != null) ? inferredTaskId : "t1";
        if (explicitTaskId != null && !all.isEmpty()) {
            List<TaskSubmission> filtered = new ArrayList<>();
            for (TaskSubmission s : all) {
                if (explicitTaskId.equals(s.getTaskId())) {
                    filtered.add(s);
                }
            }
            if (!filtered.isEmpty()) {
                return new ParsedSubmissions(explicitTaskId, filtered);
            }
        }
        return new ParsedSubmissions(finalTaskId, all);
    }

    private static String textOrNull(JsonNode node, String field) {
        if (node == null || !node.hasNonNull(field)) {
            return null;
        }
        return node.get(field).asText();
    }

    private List<String> resolveAlgorithmsLocked(List<String> algorithms) {
        if (isAllAlgorithms(algorithms)) {
            return benchmarkRunner.discoverAlgorithms();
        }
        List<String> cleaned = new ArrayList<>();
        for (String algo : algorithms) {
            if (algo != null && !algo.trim().isEmpty()) {
                cleaned.add(algo.trim());
            }
        }
        return cleaned.isEmpty() ? benchmarkRunner.discoverAlgorithms() : cleaned;
    }

    private static SimulationConfig buildSimulationConfig(
            long seed,
            int timeSlots,
            boolean enableReliability,
            boolean enableNoise) {
        SimulationConfig.Builder cfgBuilder = SimulationConfig.builder()
                .seed(seed)
                .timeSlots(Math.max(0, timeSlots))
                .enableReliabilitySimulation(enableReliability)
                .enableNoiseInjection(enableNoise);
        if (enableNoise) {
            cfgBuilder.maliciousWorkerRatio(0.20).noiseStdDev(1.0).maliciousBias(25.0);
        }
        return cfgBuilder.build();
    }

    private static AggregatedBenchmarkReport toSingleSeedAggregated(BenchmarkReport report) {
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
                Collections.singletonList(Long.valueOf(report.getSeed())),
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

    private static List<String> extractAlgorithmNames(BenchmarkReport report) {
        List<String> names = new ArrayList<>(report.getResults().size());
        for (SimulationResult res : report.getResults()) {
            names.add(res.getAlgorithmName());
        }
        return names;
    }

    private static List<String> extractAlgorithmNames(AggregatedBenchmarkReport report) {
        List<String> names = new ArrayList<>(report.getAggregatedResults().size());
        for (AggregatedAlgorithmMetrics row : report.getAggregatedResults()) {
            names.add(row.getAlgorithmName());
        }
        return names;
    }

    private static boolean isAllAlgorithms(List<String> algorithms) {
        if (algorithms == null || algorithms.isEmpty()) {
            return true;
        }
        for (String algo : algorithms) {
            if (algo != null && "all".equalsIgnoreCase(algo.trim())) {
                return true;
            }
        }
        return false;
    }

    public static String normalizePublicationFormat(String format) {
        if (format == null || format.trim().isEmpty()) {
            return "md";
        }
        String norm = format.trim().toLowerCase(Locale.ROOT);
        if ("markdown".equals(norm) || "md".equals(norm)) {
            return "md";
        }
        if ("csv".equals(norm) || "json".equals(norm) || "svg".equals(norm)) {
            return norm;
        }
        if ("latex".equals(norm) || "tex".equals(norm)) {
            return "latex";
        }
        if ("bibtex".equals(norm) || "bib".equals(norm)) {
            return "bibtex";
        }
        throw new IllegalArgumentException(
                "Unsupported report format '" + format + "'. Expected: md, csv, json, latex, bibtex, or svg"
        );
    }

    private static String resolveVenue(String algorithmName, AlgorithmMetadata metadata) {
        if (metadata != null && metadata.hasPaperReference()) {
            String venue = metadata.getVenue() == null ? "" : metadata.getVenue().trim();
            int year = metadata.getYear();
            if (!venue.isEmpty() && year > 0) {
                String y = String.valueOf(year);
                return venue.contains(y) ? venue : (venue + " " + y);
            }
            if (!venue.isEmpty()) {
                return venue;
            }
            if (year > 0) {
                return String.valueOf(year);
            }
        }
        return BUILT_IN_ALGORITHMS.contains(algorithmName) ? "Built-in" : "Custom";
    }

    private static void writeUtf8(Path path, String content) throws IOException {
        Path parent = path.getParent();
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent);
        }
        Files.write(path, content.getBytes(StandardCharsets.UTF_8));
    }

    private static String repeat(char c, int count) {
        StringBuilder sb = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            sb.append(c);
        }
        return sb.toString();
    }

    private static final class ParsedSubmissions {
        final String taskId;
        final List<TaskSubmission> submissions;

        ParsedSubmissions(String taskId, List<TaskSubmission> submissions) {
            this.taskId = taskId;
            this.submissions = submissions;
        }
    }
}
