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
package cn.crowdos.cli.command;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.cli.agent.CrowdOSAgent;
import cn.crowdos.cli.agent.OpenAiCompatibleClient;
import cn.crowdos.cli.agent.TaskMemoStore;
import cn.crowdos.cli.mcp.McpStdioServer;
import cn.crowdos.cli.service.AssignmentRunResult;
import cn.crowdos.cli.service.BenchmarkRunOutput;
import cn.crowdos.cli.service.CrowdOSFacade;
import cn.crowdos.cli.service.LiveServerHttpClient;
import cn.crowdos.cli.service.PluginScaffolder;
import cn.crowdos.cli.service.ScaffoldResult;
import cn.crowdos.cli.service.SweepRunOutput;
import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.simsys.dataset.DatasetFormat;
import cn.crowdos.simsys.dataset.DatasetImportOptions;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.simsys.dataset.DatasetSummary;
import cn.crowdos.simsys.experiment.AggregatedBenchmarkReport;
import cn.crowdos.simsys.experiment.MetricKey;
import cn.crowdos.simsys.experiment.SweepConfig;
import cn.crowdos.simsys.experiment.SweepParameter;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic zero-dependency command router dispatching all CrowdOS CLI subcommands,
 * the interactive CrowdOS Agent, and the stdio MCP server using injectable I/O streams.
 */
public class CommandRouter {

    public static final String VERSION_TEXT = "CrowdOS CLI v2.0";
    public static final String DEFAULT_MEMO_FILE = ".crowdos/memo.json";

    private static final Set<String> ALGO_LIST_FLAGS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("papers", "help"))
    );
    private static final Set<String> SIM_IMPORT_FLAGS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("sample", "list-samples", "help"))
    );
    private static final Set<String> SIM_BENCHMARK_FLAGS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("reliability", "noise", "help"))
    );
    private static final Set<String> SIM_SWEEP_FLAGS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("reliability", "noise", "help"))
    );
    private static final Set<String> COMMON_HELP_FLAGS = Collections.unmodifiableSet(
            new HashSet<>(Collections.singletonList("help"))
    );

    private final CrowdOSFacade facade;
    private final OpenAiCompatibleClient llmClientOverride;
    private final LiveServerHttpClient liveClient;

    public CommandRouter() {
        this(new CrowdOSFacade(), null, null);
    }

    public CommandRouter(CrowdOSFacade facade) {
        this(facade, null, null);
    }

    public CommandRouter(CrowdOSFacade facade, OpenAiCompatibleClient llmClientOverride) {
        this(facade, llmClientOverride, null);
    }

    public CommandRouter(
            CrowdOSFacade facade,
            OpenAiCompatibleClient llmClientOverride,
            LiveServerHttpClient liveClient) {
        if (facade == null) {
            throw new IllegalArgumentException("CrowdOSFacade must not be null");
        }
        this.facade = facade;
        this.llmClientOverride = llmClientOverride;
        this.liveClient = liveClient == null ? new LiveServerHttpClient(facade.getObjectMapper()) : liveClient;
    }

    /**
     * Executes CLI arguments against injectable input/output/error streams.
     *
     * @param args CLI arguments
     * @param in   input stream (used by {@code agent} REPL and {@code mcp})
     * @param out  standard output print stream
     * @param err  error output print stream
     * @return process exit code ({@code 0} on success, non-zero on error)
     */
    public int execute(String[] args, InputStream in, PrintStream out, PrintStream err) {
        if (out == null || err == null) {
            throw new IllegalArgumentException("Output streams must not be null");
        }
        if (args == null || args.length == 0) {
            printHelp(out);
            return 0;
        }

        String cmd = args[0] == null ? "" : args[0].trim();
        if ("--version".equals(cmd) || "-v".equals(cmd) || "version".equalsIgnoreCase(cmd)) {
            out.println(VERSION_TEXT);
            return 0;
        }
        if ("--help".equals(cmd) || "-h".equals(cmd) || "help".equalsIgnoreCase(cmd)) {
            printHelp(out);
            return 0;
        }

        try {
            switch (cmd.toLowerCase(Locale.ROOT)) {
                case "algo":
                    return handleAlgo(args, out);
                case "sim":
                    return handleSim(args, out);
                case "task":
                    return handleTask(args, out);
                case "data":
                    return handleData(args, out);
                case "plugin":
                    return handlePlugin(args, out);
                case "live":
                    return handleLive(args, out);
                case "agent":
                    return handleAgent(args, in, out);
                case "mcp":
                    return handleMcp(in, out, err);
                default:
                    err.println("Unknown command: " + cmd);
                    err.println("Run 'crowdos --help' for usage.");
                    return 2;
            }
        } catch (CliParseException e) {
            err.println("Argument error: " + e.getMessage());
            return 2;
        } catch (IllegalArgumentException e) {
            err.println("Error: " + e.getMessage());
            return 1;
        } catch (Exception e) {
            err.println("Execution error: " + e.getMessage());
            return 1;
        }
    }

    private int handleAlgo(String[] args, PrintStream out) throws IOException {
        if (args.length < 2 || "--help".equals(args[1]) || "-h".equals(args[1])) {
            out.println("Usage: crowdos algo list [--papers] [--format table|md|json]");
            return 0;
        }
        if (!"list".equalsIgnoreCase(args[1])) {
            throw new CliParseException("Unknown subcommand 'algo " + args[1] + "'. Expected: list");
        }
        CliArgs parsed = CliArgs.parse(args, 2, ALGO_LIST_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage: crowdos algo list [--papers] [--format table|md|json]");
            return 0;
        }
        boolean papersOnly = parsed.getFlag("papers", false);
        String format = parsed.getOption("format", "table");
        List<AlgorithmCatalog.AlgorithmEntry> entries = facade.listAlgorithms(papersOnly);
        String rendered = facade.formatAlgorithms(entries, format);
        out.print(rendered);
        if (!rendered.endsWith("\n")) {
            out.println();
        }
        return 0;
    }

    private int handleSim(String[] args, PrintStream out) throws IOException {
        if (args.length < 2 || "--help".equals(args[1]) || "-h".equals(args[1])) {
            out.println("Usage:");
            out.println("  crowdos sim generate --preset <CAMPUS_MCS|MULTI_SKILL|DAG_WORKFLOW|ROBUST_STRESS|CLUSTERED_HOTSPOTS|HETERO_COLLAB> [--seed 42] [--tasks N] [--participants N] [--out file.json]");
            out.println("  crowdos sim import --format geolife|foursquare|taxi [--input <file> | --sample] [--tasks N] [--participants N] [--slots S] [--seed 42] [--out scenario.json]");
            out.println("  crowdos sim import --list-samples [--format table|md|json]");
            out.println("  crowdos sim benchmark --algos <a,b|all> [--scenario <file.json> | --preset <name> | --dataset geolife_sample|foursquare_sample] [--seed 42] [--seeds 1] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md|csv|json|latex|bibtex|svg] [--out file]");
            out.println("  crowdos sim sweep --param <PARTICIPANT_COUNT|TASK_COUNT|MALICIOUS_RATIO|RELIABILITY_FLOOR|BUDGET_SCALE|TIME_SLOTS|PRIVACY_EPSILON> --values <v1,v2,...> --algos <a,b|all> [--preset <P> | --dataset geolife_sample|foursquare_sample | --scenario <file.json>] [--seed 42] [--seeds 3] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md|csv|json|latex|svg|bibtex] [--out <file>]");
            return 0;
        }
        String sub = args[1].toLowerCase(Locale.ROOT);
        if ("generate".equals(sub)) {
            return handleSimGenerate(args, out);
        }
        if ("import".equals(sub)) {
            return handleSimImport(args, out);
        }
        if ("benchmark".equals(sub)) {
            return handleSimBenchmark(args, out);
        }
        if ("sweep".equals(sub)) {
            return handleSimSweep(args, out);
        }
        throw new CliParseException("Unknown subcommand 'sim " + args[1] + "'. Expected: generate, import, benchmark, or sweep");
    }

    private int handleSimImport(String[] args, PrintStream out) throws IOException {
        CliArgs parsed = CliArgs.parse(args, 2, SIM_IMPORT_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage:");
            out.println("  crowdos sim import --format geolife|foursquare|taxi [--input <file> | --sample] [--tasks N] [--participants N] [--slots S] [--seed 42] [--out scenario.json]");
            out.println("  crowdos sim import --list-samples [--format table|md|json]");
            return 0;
        }
        if (parsed.getFlag("list-samples", false)) {
            String listFormat = parsed.getOption("format", "table");
            List<DatasetSummary> samples = facade.listBuiltInDatasets();
            String rendered = facade.formatDatasets(samples, listFormat);
            out.print(rendered);
            if (!rendered.endsWith("\n")) {
                out.println();
            }
            return 0;
        }

        String rawSample = parsed.getOption("sample");
        String inputStr = parsed.getOption("input");
        String formatRaw = parsed.getOption("format");

        boolean sampleRequested = rawSample != null
                && !"false".equalsIgnoreCase(rawSample.trim())
                && !"0".equals(rawSample.trim())
                && !"no".equalsIgnoreCase(rawSample.trim());
        boolean inputRequested = inputStr != null && !inputStr.trim().isEmpty();

        if (sampleRequested && inputRequested) {
            throw new CliParseException("Options '--input' and '--sample' are mutually exclusive");
        }
        if (!sampleRequested && !inputRequested) {
            throw new CliParseException("Either '--input <file>' or '--sample' must be provided (or use '--list-samples')");
        }

        DatasetFormat format = null;
        String sampleId = null;
        Path inputPath = null;

        if (sampleRequested) {
            String trimmedSample = rawSample.trim();
            boolean isBooleanTrue = "true".equalsIgnoreCase(trimmedSample)
                    || "1".equals(trimmedSample)
                    || "yes".equalsIgnoreCase(trimmedSample);
            if (isBooleanTrue) {
                if (formatRaw != null && !formatRaw.trim().isEmpty()) {
                    format = DatasetFormat.fromString(formatRaw);
                    if (format == DatasetFormat.GEOLIFE) {
                        sampleId = DatasetRegistry.GEOLIFE_SAMPLE_ID;
                    } else if (format == DatasetFormat.FOURSQUARE) {
                        sampleId = DatasetRegistry.FOURSQUARE_SAMPLE_ID;
                    } else {
                        throw new IllegalArgumentException(
                                "No built-in sample dataset is bundled for format " + format.name()
                                        + ". Built-in samples: geolife_sample, foursquare_sample. Provide '--input <file>' for TAXI."
                        );
                    }
                } else {
                    format = DatasetFormat.GEOLIFE;
                    sampleId = DatasetRegistry.GEOLIFE_SAMPLE_ID;
                }
            } else {
                sampleId = trimmedSample;
                if (formatRaw != null && !formatRaw.trim().isEmpty()) {
                    format = DatasetFormat.fromString(formatRaw);
                }
            }
        } else {
            format = DatasetFormat.fromString(parsed.getRequiredOption("format"));
            inputPath = Paths.get(inputStr.trim());
        }

        DatasetImportOptions.Builder optBuilder = DatasetImportOptions.builder();
        Integer tasks = parsed.getOptionalIntOption("tasks");
        Integer participants = parsed.getOptionalIntOption("participants");
        Integer slots = parsed.getOptionalIntOption("slots");
        if (tasks != null) {
            optBuilder.maxTasks(tasks.intValue());
        }
        if (participants != null) {
            optBuilder.maxParticipants(participants.intValue());
        }
        if (slots != null) {
            optBuilder.timeSlots(slots.intValue());
        }
        if (parsed.hasOption("seed")) {
            optBuilder.seed(parsed.getLongOption("seed", 42L));
        }
        String customName = parsed.getOption("name");
        if (customName != null && !customName.trim().isEmpty()) {
            optBuilder.scenarioName(customName.trim());
        }
        DatasetImportOptions options = optBuilder.build();

        String outFile = parsed.getOption("out");
        Path outPath = (outFile == null || outFile.trim().isEmpty()) ? null : Paths.get(outFile.trim());

        ScenarioSpec spec = facade.importDataset(format, inputPath, sampleId, null, options, outPath);
        if (outPath != null) {
            out.println("Imported dataset scenario '" + spec.getName() + "' -> " + outPath.toAbsolutePath().normalize()
                    + " (seed=" + spec.getSeed()
                    + ", tasks=" + spec.getTasks().size()
                    + ", participants=" + spec.getParticipants().size()
                    + ", slots=" + spec.getTimeSlots() + ")");
        } else {
            out.println(facade.scenarioToJson(spec));
        }
        return 0;
    }

    private int handleSimGenerate(String[] args, PrintStream out) throws IOException {
        CliArgs parsed = CliArgs.parse(args, 2, COMMON_HELP_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage: crowdos sim generate --preset <CAMPUS_MCS|MULTI_SKILL|DAG_WORKFLOW|ROBUST_STRESS|CLUSTERED_HOTSPOTS|HETERO_COLLAB> [--seed 42] [--tasks N] [--participants N] [--out file.json]");
            return 0;
        }
        String preset = parsed.getRequiredOption("preset");
        long seed = parsed.getLongOption("seed", 42L);
        Integer tasks = parsed.getOptionalIntOption("tasks");
        Integer participants = parsed.getOptionalIntOption("participants");
        String outFile = parsed.getOption("out");
        Path outPath = (outFile == null || outFile.trim().isEmpty()) ? null : Paths.get(outFile.trim());

        ScenarioSpec spec = facade.generateScenario(preset, seed, tasks, participants, outPath);
        if (outPath != null) {
            out.println("Generated scenario '" + spec.getName() + "' -> " + outPath.toAbsolutePath().normalize()
                    + " (preset=" + CrowdOSFacade.parsePreset(preset).name()
                    + ", seed=" + spec.getSeed()
                    + ", tasks=" + spec.getTasks().size()
                    + ", participants=" + spec.getParticipants().size() + ")");
        } else {
            out.println(facade.scenarioToJson(spec));
        }
        return 0;
    }

    private int handleSimBenchmark(String[] args, PrintStream out) throws IOException {
        CliArgs parsed = CliArgs.parse(args, 2, SIM_BENCHMARK_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage: crowdos sim benchmark --algos <a,b|all> [--scenario <file.json> | --preset <name> | --dataset geolife_sample|foursquare_sample] [--seed 42] [--seeds 1] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md|csv|json|latex|bibtex|svg] [--out file]");
            return 0;
        }
        String algosRaw = parsed.getOption("algos", "all");
        List<String> algos = parseCommaList(algosRaw);
        String scenarioPathStr = parsed.getOption("scenario");
        String preset = parsed.getOption("preset");
        String dataset = parsed.getOption("dataset");
        long seed = parsed.getLongOption("seed", 42L);
        int seeds = parsed.getIntOption("seeds", 1);
        if (seeds < 1) {
            throw new CliParseException("Option '--seeds' must be >= 1, got: " + seeds);
        }
        int slots = parsed.getIntOption("slots", 1);
        boolean reliability = parsed.getFlag("reliability", false);
        boolean noise = parsed.getFlag("noise", false);
        String metricRaw = parsed.getOption("metric");
        MetricKey metric = (metricRaw == null || metricRaw.trim().isEmpty())
                ? MetricKey.COMPLETION_RATE
                : MetricKey.fromString(metricRaw);
        String format = parsed.getOption("format", "md");
        String outFile = parsed.getOption("out");
        Path outPath = (outFile == null || outFile.trim().isEmpty()) ? null : Paths.get(outFile.trim());

        boolean hasScenario = scenarioPathStr != null && !scenarioPathStr.trim().isEmpty();
        boolean hasPreset = preset != null && !preset.trim().isEmpty();
        boolean hasDataset = dataset != null && !dataset.trim().isEmpty();
        int sourceCount = (hasScenario ? 1 : 0) + (hasPreset ? 1 : 0) + (hasDataset ? 1 : 0);
        if (sourceCount == 0) {
            throw new CliParseException(
                    "One of '--scenario <file.json>', '--preset <name>', or '--dataset <geolife_sample|foursquare_sample>' must be provided"
            );
        }
        if (sourceCount > 1) {
            throw new CliParseException("Options '--scenario', '--preset', and '--dataset' are mutually exclusive");
        }

        String content;
        if (seeds > 1) {
            AggregatedBenchmarkReport report;
            if (hasScenario) {
                ScenarioSpec scenario = facade.loadScenario(Paths.get(scenarioPathStr.trim()), null);
                report = facade.runMultiSeedBenchmark(algos, scenario, seed, seeds, slots, reliability, noise);
            } else if (hasDataset) {
                ScenarioSpec scenario = facade.importDataset(null, null, dataset.trim(), null, null);
                report = facade.runMultiSeedBenchmark(algos, scenario, seed, seeds, slots, reliability, noise);
            } else {
                report = facade.runMultiSeedPresetBenchmark(algos, preset.trim(), seed, seeds, slots, reliability, noise);
            }
            content = facade.exportAggregatedBenchmark(report, format, metric, outPath);
        } else {
            ScenarioSpec scenario;
            if (hasScenario) {
                scenario = facade.loadScenario(Paths.get(scenarioPathStr.trim()), null);
            } else if (hasDataset) {
                scenario = facade.importDataset(null, null, dataset.trim(), null, null);
            } else {
                scenario = facade.generateScenario(preset.trim(), seed, null, null, null);
            }
            BenchmarkRunOutput result = facade.runBenchmark(
                    algos, scenario, seed, slots, reliability, noise, format, metric, outPath
            );
            content = result.getFormattedContent();
        }

        out.print(content);
        if (!content.endsWith("\n")) {
            out.println();
        }
        return 0;
    }

    private int handleSimSweep(String[] args, PrintStream out) throws IOException {
        CliArgs parsed = CliArgs.parse(args, 2, SIM_SWEEP_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage: crowdos sim sweep --param <PARTICIPANT_COUNT|TASK_COUNT|MALICIOUS_RATIO|RELIABILITY_FLOOR|BUDGET_SCALE|TIME_SLOTS|PRIVACY_EPSILON> --values <v1,v2,...> --algos <a,b|all> [--preset <P> | --dataset geolife_sample|foursquare_sample | --scenario <file.json>] [--seed 42] [--seeds 3] [--slots 1] [--reliability] [--noise] [--metric completionRate] [--format md|csv|json|latex|svg|bibtex] [--out <file>]");
            return 0;
        }
        SweepParameter param = SweepParameter.fromString(parsed.getRequiredOption("param"));
        List<Double> values = parseDoubleList(parsed.getRequiredOption("values"), "values");
        List<String> algos = parseCommaList(parsed.getOption("algos", "all"));
        String preset = parsed.getOption("preset");
        String dataset = parsed.getOption("dataset");
        String scenarioPathStr = parsed.getOption("scenario");

        boolean hasScenario = scenarioPathStr != null && !scenarioPathStr.trim().isEmpty();
        boolean hasPreset = preset != null && !preset.trim().isEmpty();
        boolean hasDataset = dataset != null && !dataset.trim().isEmpty();
        int sourceCount = (hasScenario ? 1 : 0) + (hasPreset ? 1 : 0) + (hasDataset ? 1 : 0);
        if (sourceCount > 1) {
            throw new CliParseException("Options '--preset', '--dataset', and '--scenario' are mutually exclusive");
        }

        long seed = parsed.getLongOption("seed", 42L);
        int seeds = parsed.getIntOption("seeds", 3);
        int slots = parsed.getIntOption("slots", 1);
        boolean reliability = parsed.getFlag("reliability", false);
        boolean noise = parsed.getFlag("noise", false);
        MetricKey metric = MetricKey.fromString(parsed.getOption("metric", "completionRate"));
        String format = parsed.getOption("format", "md");
        String outFile = parsed.getOption("out");
        Path outPath = (outFile == null || outFile.trim().isEmpty()) ? null : Paths.get(outFile.trim());

        SweepConfig.Builder builder = SweepConfig.builder()
                .parameter(param)
                .values(values)
                .algorithms(algos)
                .baseSeed(seed)
                .seedsPerPoint(seeds)
                .timeSlots(slots)
                .enableReliability(reliability)
                .enableNoise(noise);

        if (hasScenario) {
            builder.baseScenario(facade.loadScenario(Paths.get(scenarioPathStr.trim()), null));
        } else if (hasDataset) {
            builder.baseDataset(dataset.trim());
        } else if (hasPreset) {
            builder.basePreset(CrowdOSFacade.parsePreset(preset.trim()).name());
        } else {
            builder.basePreset("CAMPUS_MCS");
        }

        SweepRunOutput output = facade.runParameterSweep(builder.build(), metric, format, outPath);
        String content = output.getFormattedText();
        out.print(content);
        if (!content.endsWith("\n")) {
            out.println();
        }
        return 0;
    }

    private int handleTask(String[] args, PrintStream out) throws IOException {
        if (args.length < 2 || "--help".equals(args[1]) || "-h".equals(args[1])) {
            out.println("Usage: crowdos task assign --algo <name> --scenario <file.json> [--out file.json]");
            return 0;
        }
        if (!"assign".equalsIgnoreCase(args[1])) {
            throw new CliParseException("Unknown subcommand 'task " + args[1] + "'. Expected: assign");
        }
        CliArgs parsed = CliArgs.parse(args, 2, COMMON_HELP_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage: crowdos task assign --algo <name> --scenario <file.json> [--out file.json]");
            return 0;
        }
        String algo = parsed.getRequiredOption("algo");
        String scenarioPath = parsed.getRequiredOption("scenario");
        String outFile = parsed.getOption("out");
        Path outPath = (outFile == null || outFile.trim().isEmpty()) ? null : Paths.get(outFile.trim());

        ScenarioSpec scenario = facade.loadScenario(Paths.get(scenarioPath), null);
        AssignmentRunResult result = facade.runAssignment(algo, scenario, outPath);
        out.println(facade.getObjectMapper().writeValueAsString(result));
        return 0;
    }

    private int handleData(String[] args, PrintStream out) throws IOException {
        if (args.length < 2 || "--help".equals(args[1]) || "-h".equals(args[1])) {
            out.println("Usage: crowdos data quality --input <submissions.json> [--method truth-discovery|majority|outlier-mean] [--task-id t1] [--format json|text]");
            return 0;
        }
        if (!"quality".equalsIgnoreCase(args[1])) {
            throw new CliParseException("Unknown subcommand 'data " + args[1] + "'. Expected: quality");
        }
        CliArgs parsed = CliArgs.parse(args, 2, COMMON_HELP_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage: crowdos data quality --input <submissions.json> [--method truth-discovery|majority|outlier-mean] [--task-id t1] [--format json|text]");
            return 0;
        }
        String inputPath = parsed.getRequiredOption("input");
        String method = parsed.getOption("method", "truth-discovery");
        String taskId = parsed.getOption("task-id");
        String format = parsed.getOption("format", "text").trim().toLowerCase(Locale.ROOT);

        QualityReport report = facade.evaluateQuality(taskId, method, Paths.get(inputPath), null);
        if ("json".equals(format)) {
            out.println(facade.getObjectMapper().writeValueAsString(report));
        } else if ("text".equals(format)) {
            out.print(formatQualityText(report));
        } else {
            throw new CliParseException("Unsupported quality format '" + format + "'. Expected: json or text");
        }
        return 0;
    }

    private int handlePlugin(String[] args, PrintStream out) throws IOException {
        if (args.length < 2 || "--help".equals(args[1]) || "-h".equals(args[1])) {
            out.println("Usage: crowdos plugin scaffold --name <MyAlgo> [--package cn.example.crowdos] --out <dir>");
            return 0;
        }
        if (!"scaffold".equalsIgnoreCase(args[1])) {
            throw new CliParseException("Unknown subcommand 'plugin " + args[1] + "'. Expected: scaffold");
        }
        CliArgs parsed = CliArgs.parse(args, 2, COMMON_HELP_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage: crowdos plugin scaffold --name <MyAlgo> [--package cn.example.crowdos] --out <dir>");
            return 0;
        }
        String name = parsed.getRequiredOption("name");
        String pkg = parsed.getOption("package", PluginScaffolder.DEFAULT_PACKAGE);
        String outDir = parsed.getRequiredOption("out");

        ScaffoldResult result = facade.scaffoldPlugin(name, pkg, Paths.get(outDir));
        out.println("Scaffolded CrowdOS SPI plugin '" + result.getAlgorithmName() + "'");
        out.println("  Package : " + result.getPackageName());
        out.println("  Location: " + result.getOutputDir());
        out.println("  Files   :");
        for (String file : result.getGeneratedFiles()) {
            out.println("    - " + file);
        }
        return 0;
    }

    private int handleLive(String[] args, PrintStream out) throws IOException {
        if (args.length < 2 || "--help".equals(args[1]) || "-h".equals(args[1])) {
            printLiveHelp(out);
            return 0;
        }
        String sub = args[1].toLowerCase(Locale.ROOT);
        if ("status".equals(sub)) {
            return handleLiveStatus(args, out);
        }
        if ("snapshot".equals(sub)) {
            return handleLiveSnapshot(args, out);
        }
        if ("action".equals(sub)) {
            return handleLiveAction(args, out);
        }
        throw new CliParseException("Unknown subcommand 'live " + args[1] + "'. Expected: status, snapshot, or action");
    }

    private int handleLiveStatus(String[] args, PrintStream out) throws IOException {
        CliArgs parsed = CliArgs.parse(args, 2, COMMON_HELP_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage: crowdos live status [--server-url <url>] [--passcode <secret>] [--format json|text]");
            return 0;
        }
        String serverUrl = parsed.getOption("server-url");
        String passcode = parsed.getOption("passcode");
        String format = parsed.getOption("format", "text").trim().toLowerCase(Locale.ROOT);
        if (!"json".equals(format) && !"text".equals(format)) {
            throw new CliParseException("Unsupported live status format '" + format + "'. Expected: json or text");
        }

        JsonNode health = liveClient.fetchHealth(serverUrl, passcode);
        if ("json".equals(format)) {
            out.println(facade.getObjectMapper().writeValueAsString(health));
        } else {
            out.print(formatLiveStatusText(health, LiveServerHttpClient.resolveServerUrl(serverUrl)));
        }
        return 0;
    }

    private int handleLiveSnapshot(String[] args, PrintStream out) throws IOException {
        CliArgs parsed = CliArgs.parse(args, 2, COMMON_HELP_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage: crowdos live snapshot [--server-url <url>] [--passcode <secret>] [--format json|text]");
            return 0;
        }
        String serverUrl = parsed.getOption("server-url");
        String passcode = parsed.getOption("passcode");
        String format = parsed.getOption("format", "text").trim().toLowerCase(Locale.ROOT);
        if (!"json".equals(format) && !"text".equals(format)) {
            throw new CliParseException("Unsupported live snapshot format '" + format + "'. Expected: json or text");
        }

        JsonNode snapshot = liveClient.fetchSnapshot(serverUrl, passcode, true);
        if ("json".equals(format)) {
            out.println(facade.getObjectMapper().writeValueAsString(snapshot));
        } else {
            out.print(formatLiveSnapshotText(snapshot, LiveServerHttpClient.resolveServerUrl(serverUrl)));
        }
        return 0;
    }

    private int handleLiveAction(String[] args, PrintStream out) throws IOException {
        CliArgs parsed = CliArgs.parse(args, 2, COMMON_HELP_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage: crowdos live action --action <name> [--params '<json>' | --params-file <path>] [--server-url <url>] [--passcode <secret>]");
            out.println("Actions: " + LiveServerHttpClient.SUPPORTED_ACTIONS);
            return 0;
        }
        String action = parsed.getRequiredOption("action");
        String paramsRaw = parsed.getOption("params");
        String paramsFile = parsed.getOption("params-file");
        boolean hasParams = paramsRaw != null && !paramsRaw.trim().isEmpty();
        boolean hasParamsFile = paramsFile != null && !paramsFile.trim().isEmpty();
        if (hasParams && hasParamsFile) {
            throw new CliParseException("Options '--params' and '--params-file' are mutually exclusive");
        }

        JsonNode paramsNode = null;
        if (hasParams) {
            paramsNode = parseJsonObjectOption(paramsRaw, "--params");
        } else if (hasParamsFile) {
            Path path = Paths.get(paramsFile.trim());
            if (!Files.exists(path)) {
                throw new CliParseException("Params file not found: " + path.toAbsolutePath().normalize());
            }
            String fileText = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            paramsNode = parseJsonObjectOption(fileText, "--params-file");
        }

        String serverUrl = parsed.getOption("server-url");
        String passcode = parsed.getOption("passcode");
        JsonNode response = liveClient.executeAction(action, paramsNode, serverUrl, passcode);
        out.println(facade.getObjectMapper().writeValueAsString(response));
        return 0;
    }

    private JsonNode parseJsonObjectOption(String rawJson, String optionName) {
        try {
            JsonNode node = facade.getObjectMapper().readTree(rawJson);
            if (node == null || !node.isObject()) {
                throw new CliParseException("Option '" + optionName + "' must be a JSON object");
            }
            return node;
        } catch (CliParseException e) {
            throw e;
        } catch (IOException e) {
            throw new CliParseException("Invalid JSON for option '" + optionName + "': " + e.getMessage(), e);
        }
    }

    private static void printLiveHelp(PrintStream out) {
        out.println("Usage:");
        out.println("  crowdos live status [--server-url <url>] [--passcode <secret>] [--format json|text]");
        out.println("  crowdos live snapshot [--server-url <url>] [--passcode <secret>] [--format json|text]");
        out.println("  crowdos live action --action <name> [--params '<json>' | --params-file <path>] [--server-url <url>] [--passcode <secret>]");
        out.println();
        out.println("Supported actions: " + LiveServerHttpClient.SUPPORTED_ACTIONS);
    }

    private static String formatLiveStatusText(JsonNode health, String resolvedUrl) {
        StringBuilder sb = new StringBuilder();
        sb.append("CrowdOS Live Server Status (").append(resolvedUrl).append(")\n");
        sb.append("  Status          : ").append(health.path("status").asText("UNKNOWN")).append('\n');
        sb.append("  Version         : ").append(health.path("version").asText("-")).append('\n');
        sb.append("  Active Algorithm: ").append(health.path("activeAlgorithm").asText("-")).append('\n');
        sb.append("  Algorithms      : ").append(health.path("registeredAlgorithmCount").asInt(0)).append('\n');
        sb.append("  Tasks           : total=").append(health.path("totalTasks").asInt(0))
                .append(", active=").append(health.path("activeTasks").asInt(0))
                .append(", completed=").append(health.path("completedTasks").asInt(0)).append('\n');
        sb.append("  Participants    : total=").append(health.path("totalParticipants").asInt(0))
                .append(", online=").append(health.path("onlineParticipants").asInt(0))
                .append(", human=").append(health.path("humanParticipants").asInt(0))
                .append(", virtual=").append(health.path("virtualParticipants").asInt(0)).append('\n');
        JsonNode nodeTypes = health.get("nodeTypeCounts");
        if (nodeTypes != null && nodeTypes.isObject() && nodeTypes.size() > 0) {
            sb.append("  Node Types      : ").append(nodeTypes.toString()).append('\n');
        }
        sb.append("  Storage         : ").append(health.path("storageType").asText("-")).append('\n');
        sb.append("  Uptime (ms)     : ").append(health.path("uptimeMillis").asLong(0L)).append('\n');
        return sb.toString();
    }

    private static String formatLiveSnapshotText(JsonNode snapshot, String resolvedUrl) {
        StringBuilder sb = new StringBuilder();
        JsonNode health = snapshot.path("health");
        if (health.isObject() && health.size() > 0) {
            sb.append(formatLiveStatusText(health, resolvedUrl));
        } else {
            sb.append("CrowdOS Live System Snapshot (").append(resolvedUrl).append(")\n");
        }
        JsonNode tasks = snapshot.path("tasks");
        JsonNode participants = snapshot.path("participants");
        JsonNode assignments = snapshot.path("assignments");
        JsonNode events = snapshot.path("recentEvents");
        sb.append("  Snapshot Counts : tasks=").append(tasks.isArray() ? tasks.size() : 0)
                .append(", participants=").append(participants.isArray() ? participants.size() : 0)
                .append(", assignments=").append(assignments.isArray() ? assignments.size() : 0)
                .append(", recentEvents=").append(events.isArray() ? events.size() : 0).append('\n');
        if (tasks.isArray() && tasks.size() > 0) {
            sb.append("  Tasks Preview   :\n");
            int limit = Math.min(5, tasks.size());
            for (int i = 0; i < limit; i++) {
                JsonNode t = tasks.get(i);
                sb.append("    - ").append(t.path("id").asText("t" + (i + 1)))
                        .append(" [").append(t.path("status").asText("-")).append("] ")
                        .append(t.path("title").asText("")).append('\n');
            }
        }
        return sb.toString();
    }

    private int handleAgent(String[] args, InputStream in, PrintStream out) throws IOException {
        CliArgs parsed = CliArgs.parse(args, 1, COMMON_HELP_FLAGS);
        if (parsed.getFlag("help", false)) {
            out.println("Usage: crowdos agent [--prompt \"...\"] [--memo-file .crowdos/memo.json]");
            return 0;
        }
        String memoPathStr = parsed.getOption("memo-file", DEFAULT_MEMO_FILE);
        String prompt = parsed.getOption("prompt");
        TaskMemoStore memoStore = new TaskMemoStore(Paths.get(memoPathStr));
        OpenAiCompatibleClient client = llmClientOverride != null
                ? llmClientOverride
                : OpenAiCompatibleClient.fromEnvironment();
        CrowdOSAgent agent = new CrowdOSAgent(facade, memoStore, client);

        if (prompt != null && !prompt.trim().isEmpty()) {
            out.println(agent.handlePrompt(prompt));
            return 0;
        }
        if (in == null) {
            throw new IllegalArgumentException("Input stream is required for interactive agent mode");
        }
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        agent.runInteractive(reader, out);
        return 0;
    }

    private int handleMcp(InputStream in, PrintStream out, PrintStream err) {
        if (in == null) {
            throw new IllegalArgumentException("Input stream is required for MCP stdio server");
        }
        McpStdioServer server = new McpStdioServer(facade, in, out, err);
        server.run();
        return 0;
    }

    private static String formatQualityText(QualityReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("TRO Quality Evaluation Report\n");
        sb.append("  Task ID         : ").append(report.getTaskId()).append('\n');
        sb.append("  Method          : ").append(report.getMethodName()).append('\n');
        sb.append("  Submissions     : ").append(report.getSubmissionCount()).append('\n');
        sb.append("  Iterations      : ").append(report.getIterations()).append('\n');
        if (report.getAggregatedNumericTruth() != null) {
            sb.append(String.format(Locale.US, "  Numeric Truth   : %.4f%n",
                    report.getAggregatedNumericTruth().doubleValue()));
        }
        if (report.getAggregatedCategoryTruth() != null) {
            sb.append("  Category Truth  : ").append(report.getAggregatedCategoryTruth()).append('\n');
        }
        sb.append("  Anomalies       : ").append(
                report.getAnomalyParticipantIds().isEmpty() ? "none" : report.getAnomalyParticipantIds()
        ).append('\n');
        sb.append("  Quality Scores  :\n");
        for (Map.Entry<String, Double> e : report.getParticipantQualityScores().entrySet()) {
            sb.append(String.format(Locale.US, "    - %s: %.4f%n", e.getKey(), e.getValue().doubleValue()));
        }
        return sb.toString();
    }

    private static List<String> parseCommaList(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return Collections.emptyList();
        }
        List<String> items = new ArrayList<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                items.add(trimmed);
            }
        }
        return items;
    }

    private static List<Double> parseDoubleList(String raw, String optionName) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new CliParseException("Option '--" + optionName + "' must contain at least one numeric value");
        }
        List<Double> values = new ArrayList<>();
        for (String part : raw.split(",")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            try {
                double val = Double.parseDouble(trimmed);
                if (!Double.isFinite(val)) {
                    throw new CliParseException("Non-finite number in '--" + optionName + "': " + trimmed);
                }
                values.add(Double.valueOf(val));
            } catch (NumberFormatException e) {
                throw new CliParseException("Invalid numeric value in '--" + optionName + "': " + trimmed, e);
            }
        }
        if (values.isEmpty()) {
            throw new CliParseException("Option '--" + optionName + "' must contain at least one numeric value");
        }
        return values;
    }

    public static void printHelp(PrintStream out) {
        out.println(VERSION_TEXT + " - Ubiquitous Crowdsourcing & Mobile Crowdsensing Toolkit");
        out.println();
        out.println("Usage:");
        out.println("  crowdos --version");
        out.println("  crowdos --help");
        out.println("  crowdos algo list [--papers] [--format table|md|json]");
        out.println("  crowdos sim generate --preset <CAMPUS_MCS|MULTI_SKILL|DAG_WORKFLOW|ROBUST_STRESS|CLUSTERED_HOTSPOTS|HETERO_COLLAB>");
        out.println("                       [--seed 42] [--tasks N] [--participants N] [--out file.json]");
        out.println("  crowdos sim import --format geolife|foursquare|taxi [--input <file> | --sample]");
        out.println("                     [--tasks N] [--participants N] [--slots S] [--seed 42] [--out scenario.json]");
        out.println("  crowdos sim import --list-samples [--format table|md|json]");
        out.println("  crowdos task assign --algo <name> --scenario <file.json> [--out file.json]");
        out.println("  crowdos sim benchmark --algos <a,b|all> [--scenario <file.json> | --preset <name> | --dataset geolife_sample|foursquare_sample]");
        out.println("                        [--seed 42] [--seeds 1] [--slots 1] [--reliability] [--noise]");
        out.println("                        [--metric completionRate] [--format md|csv|json|latex|bibtex|svg] [--out file]");
        out.println("  crowdos sim sweep --param <PARTICIPANT_COUNT|TASK_COUNT|MALICIOUS_RATIO|RELIABILITY_FLOOR|BUDGET_SCALE|TIME_SLOTS|PRIVACY_EPSILON>");
        out.println("                    --values <v1,v2,...> --algos <a,b|all>");
        out.println("                    [--preset <P> | --dataset geolife_sample|foursquare_sample | --scenario <file.json>]");
        out.println("                    [--seed 42] [--seeds 3] [--slots 1] [--reliability] [--noise]");
        out.println("                    [--metric completionRate] [--format md|csv|json|latex|svg|bibtex] [--out <file>]");
        out.println("  crowdos data quality --input <submissions.json> [--method truth-discovery|majority|outlier-mean]");
        out.println("                       [--task-id t1] [--format json|text]");
        out.println("  crowdos plugin scaffold --name <MyAlgo> [--package cn.example.crowdos] --out <dir>");
        out.println("  crowdos live status [--server-url <url>] [--passcode <secret>] [--format json|text]");
        out.println("  crowdos live snapshot [--server-url <url>] [--passcode <secret>] [--format json|text]");
        out.println("  crowdos live action --action <name> [--params '<json>' | --params-file <path>]");
        out.println("                      [--server-url <url>] [--passcode <secret>]");
        out.println("  crowdos agent [--prompt \"...\"] [--memo-file .crowdos/memo.json]");
        out.println("  crowdos mcp");
    }
}
