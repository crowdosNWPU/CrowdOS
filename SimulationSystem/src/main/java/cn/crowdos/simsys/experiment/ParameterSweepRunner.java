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
 * limitations under the License.
 */
package cn.crowdos.simsys.experiment;

import cn.crowdos.simsys.benchmark.BenchmarkReport;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetImportOptions;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.engine.SimulationResult;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SimulatedParticipantSpec;
import cn.crowdos.simsys.scenario.SimulatedTaskSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Executes 7-dimension parameter sensitivity sweeps ({@link SweepParameter}) across multiple
 * deterministic seeds on both synthetic presets and real-world {@link ScenarioSpec}s.
 */
public class ParameterSweepRunner {

    private static final double DEFAULT_RELIABILITY_CEILING = 0.98;
    private static final double DEFAULT_FALLBACK_BUDGET = 25.0;
    private static final long TRANSFORM_SEED_SALT = 0x517CC1B727220A95L;

    private final BenchmarkRunner benchmarkRunner;
    private final DatasetRegistry datasetRegistry;
    private final SyntheticScenarioGenerator scenarioGenerator;

    public ParameterSweepRunner() {
        this(new BenchmarkRunner(), new DatasetRegistry(), new SyntheticScenarioGenerator());
    }

    public ParameterSweepRunner(BenchmarkRunner benchmarkRunner) {
        this(benchmarkRunner, new DatasetRegistry(), new SyntheticScenarioGenerator());
    }

    public ParameterSweepRunner(BenchmarkRunner benchmarkRunner, DatasetRegistry datasetRegistry) {
        this(benchmarkRunner, datasetRegistry, new SyntheticScenarioGenerator());
    }

    public ParameterSweepRunner(
            BenchmarkRunner benchmarkRunner,
            DatasetRegistry datasetRegistry,
            SyntheticScenarioGenerator scenarioGenerator) {
        if (benchmarkRunner == null) {
            throw new IllegalArgumentException("BenchmarkRunner must not be null");
        }
        this.benchmarkRunner = benchmarkRunner;
        this.datasetRegistry = datasetRegistry == null ? new DatasetRegistry() : datasetRegistry;
        this.scenarioGenerator = scenarioGenerator == null ? new SyntheticScenarioGenerator() : scenarioGenerator;
    }

    public BenchmarkRunner getBenchmarkRunner() {
        return benchmarkRunner;
    }

    public DatasetRegistry getDatasetRegistry() {
        return datasetRegistry;
    }

    /**
     * Runs the configured parameter sweep across all sweep values and seeds.
     *
     * @param config sweep configuration
     * @return {@link ParameterSweepReport}
     */
    public ParameterSweepReport run(SweepConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("SweepConfig must not be null");
        }
        config.validate();

        List<String> algorithms = resolveAlgorithms(config.getAlgorithms());
        List<Long> seeds = MultiSeedBenchmarkRunner.deriveSeeds(config.getBaseSeed(), config.getSeedsPerPoint());

        ScenarioSpec fixedBaseScenario = null;
        SyntheticScenarioGenerator.Preset preset = null;
        String scenarioSource;

        if (config.getBaseScenario() != null) {
            fixedBaseScenario = config.getBaseScenario();
            scenarioSource = "scenario:" + fixedBaseScenario.getName();
        } else if (config.getBaseDataset() != null && !config.getBaseDataset().trim().isEmpty()) {
            String dsId = config.getBaseDataset().trim();
            fixedBaseScenario = datasetRegistry.loadBuiltInSample(dsId, DatasetImportOptions.defaultOptions());
            scenarioSource = "dataset:" + dsId;
        } else {
            preset = parsePreset(config.getBasePreset());
            scenarioSource = "preset:" + preset.name();
        }

        List<SweepPointResult> pointResults = new ArrayList<>(config.getValues().size());
        SweepParameter param = config.getParameter();

        for (Double valObj : config.getValues()) {
            double paramVal = valObj.doubleValue();
            Map<String, List<SimulationResult>> runsByAlgo = new LinkedHashMap<>();
            for (String algo : algorithms) {
                runsByAlgo.put(algo, new ArrayList<SimulationResult>());
            }

            int pointParticipants = 0;
            int pointTasks = 0;
            int pointSlots = 1;

            for (Long seedObj : seeds) {
                long seed = seedObj.longValue();
                ScenarioSpec pointScenario;
                if (fixedBaseScenario != null) {
                    pointScenario = transformFixedScenario(fixedBaseScenario, param, paramVal, config, seed);
                } else {
                    pointScenario = generatePresetScenario(preset, param, paramVal, config, seed);
                }
                SimulationConfig simConfig = buildSimulationConfig(param, paramVal, config, pointScenario, seed);

                pointParticipants = pointScenario.getParticipants().size();
                pointTasks = pointScenario.getTasks().size();
                pointSlots = simConfig.getTimeSlots() > 0
                        ? simConfig.getTimeSlots()
                        : Math.max(1, pointScenario.getTimeSlots());

                BenchmarkReport single = benchmarkRunner.run(pointScenario, algorithms, simConfig);
                for (SimulationResult res : single.getResults()) {
                    runsByAlgo.get(res.getAlgorithmName()).add(res);
                }
            }

            List<AggregatedAlgorithmMetrics> aggregated = new ArrayList<>(algorithms.size());
            for (String algo : algorithms) {
                List<SimulationResult> algoRuns = runsByAlgo.get(algo);
                String venue = (algoRuns != null && !algoRuns.isEmpty()) ? algoRuns.get(0).getPaperVenue() : "";
                aggregated.add(AggregatedAlgorithmMetrics.fromRuns(algo, venue, algoRuns));
            }

            pointResults.add(new SweepPointResult(
                    paramVal,
                    param.formatValue(paramVal),
                    pointParticipants,
                    pointTasks,
                    pointSlots,
                    aggregated
            ));
        }

        return new ParameterSweepReport(
                param,
                param.getLabel(),
                param.getUnit(),
                scenarioSource,
                seeds,
                algorithms,
                pointResults,
                Instant.now().toString()
        );
    }

    private List<String> resolveAlgorithms(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            return benchmarkRunner.discoverAlgorithms();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String name : requested) {
            if (name == null || name.trim().isEmpty()) {
                continue;
            }
            String trimmed = name.trim();
            if ("all".equalsIgnoreCase(trimmed)) {
                return benchmarkRunner.discoverAlgorithms();
            }
            unique.add(trimmed);
        }
        if (unique.isEmpty()) {
            return benchmarkRunner.discoverAlgorithms();
        }
        return new ArrayList<>(unique);
    }

    private static SyntheticScenarioGenerator.Preset parsePreset(String rawPreset) {
        String candidate = (rawPreset == null || rawPreset.trim().isEmpty()) ? "CAMPUS_MCS" : rawPreset.trim();
        String normalized = candidate.toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        try {
            return SyntheticScenarioGenerator.Preset.valueOf(normalized);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unsupported base preset: " + rawPreset, e);
        }
    }

    private ScenarioSpec generatePresetScenario(
            SyntheticScenarioGenerator.Preset preset,
            SweepParameter param,
            double paramVal,
            SweepConfig config,
            long seed) {
        SyntheticScenarioGenerator.GeneratorConfig gen = SyntheticScenarioGenerator.presetConfig(preset, seed);

        switch (param) {
            case PARTICIPANT_COUNT:
                gen.participantCount(Math.max(1, (int) Math.round(paramVal)));
                break;
            case TASK_COUNT:
                gen.taskCount(Math.max(1, (int) Math.round(paramVal)));
                break;
            case RELIABILITY_FLOOR: {
                double floor = clamp01(paramVal);
                double ceiling = Math.max(floor, DEFAULT_RELIABILITY_CEILING);
                gen.minReliability(floor).maxReliability(ceiling);
                if (gen.getTaskMinReliability() != null && gen.getTaskMinReliability().doubleValue() > ceiling) {
                    gen.taskMinReliability(Double.valueOf(floor));
                }
                break;
            }
            case BUDGET_SCALE: {
                double scale = paramVal;
                gen.enableBudgetConstraint(true)
                        .minTaskBudget(round4(gen.getMinTaskBudget() * scale))
                        .maxTaskBudget(round4(gen.getMaxTaskBudget() * scale));
                break;
            }
            case TIME_SLOTS: {
                int slots = Math.max(1, (int) Math.round(paramVal));
                gen.timeSlots(slots)
                        .enableDynamicArrivals(slots > 1)
                        .taskLifetimeSlots(Math.max(1, slots / 2));
                break;
            }
            case MALICIOUS_RATIO:
            case PRIVACY_EPSILON:
            default:
                break;
        }
        return scenarioGenerator.generate(gen);
    }

    private static ScenarioSpec transformFixedScenario(
            ScenarioSpec base,
            SweepParameter param,
            double paramVal,
            SweepConfig config,
            long seed) {
        Random rng = new Random(seed ^ TRANSFORM_SEED_SALT);
        List<SimulatedParticipantSpec> participants = cloneParticipants(base.getParticipants());
        List<SimulatedTaskSpec> tasks = cloneTasks(base.getTasks());
        int timeSlots = base.getTimeSlots();

        switch (param) {
            case PARTICIPANT_COUNT: {
                int target = Math.max(1, (int) Math.round(paramVal));
                participants = adjustParticipantCount(participants, target, base.getAreaWidth(), base.getAreaHeight(), rng);
                break;
            }
            case TASK_COUNT: {
                int target = Math.max(1, (int) Math.round(paramVal));
                tasks = adjustTaskCount(base, tasks, target, base.getAreaWidth(), base.getAreaHeight(), rng);
                break;
            }
            case MALICIOUS_RATIO: {
                // Ensure every task has a ground-truth value so TRO truth MAE is evaluated
                List<SimulatedTaskSpec> updated = new ArrayList<>(tasks.size());
                for (SimulatedTaskSpec t : tasks) {
                    Double trueVal = t.getTrueValue() != null
                            ? t.getTrueValue()
                            : Double.valueOf(round4(20.0 + rng.nextDouble() * 60.0));
                    updated.add(copyTaskWith(
                            t, t.getId(), t.getX(), t.getY(), t.getMinReliability(),
                            t.getMaxBudget(), t.getDependencyTaskIds(),
                            t.getArrivalSlot(), t.getDeadlineSlot(), trueVal
                    ));
                }
                tasks = updated;
                break;
            }
            case RELIABILITY_FLOOR: {
                double floor = clamp01(paramVal);
                double ceiling = Math.max(floor, DEFAULT_RELIABILITY_CEILING);
                participants = scaleParticipantReliabilities(participants, floor, ceiling);
                List<SimulatedTaskSpec> updatedTasks = new ArrayList<>(tasks.size());
                for (SimulatedTaskSpec t : tasks) {
                    Double minRel = t.getMinReliability();
                    if (minRel != null && minRel.doubleValue() > ceiling) {
                        minRel = Double.valueOf(floor);
                    }
                    updatedTasks.add(copyTaskWith(
                            t, t.getId(), t.getX(), t.getY(), minRel,
                            t.getMaxBudget(), t.getDependencyTaskIds(),
                            t.getArrivalSlot(), t.getDeadlineSlot(), t.getTrueValue()
                    ));
                }
                tasks = updatedTasks;
                break;
            }
            case BUDGET_SCALE: {
                double baselineBudget = computeBaselineBudget(participants);
                List<SimulatedTaskSpec> scaledTasks = new ArrayList<>(tasks.size());
                for (SimulatedTaskSpec t : tasks) {
                    double baseBudget = t.getMaxBudget() != null ? t.getMaxBudget().doubleValue() : baselineBudget;
                    double newBudget = round4(Math.max(0.0, baseBudget * paramVal));
                    scaledTasks.add(copyTaskWith(
                            t, t.getId(), t.getX(), t.getY(), t.getMinReliability(),
                            Double.valueOf(newBudget), t.getDependencyTaskIds(),
                            t.getArrivalSlot(), t.getDeadlineSlot(), t.getTrueValue()
                    ));
                }
                tasks = scaledTasks;
                break;
            }
            case TIME_SLOTS: {
                int targetSlots = Math.max(1, (int) Math.round(paramVal));
                timeSlots = targetSlots;
                participants = redistributeParticipantSlots(participants, targetSlots);
                tasks = redistributeTaskSlots(base, tasks, targetSlots);
                break;
            }
            case PRIVACY_EPSILON:
            default:
                break;
        }

        Map<String, Object> metadata = new LinkedHashMap<>(base.getMetadata());
        metadata.put("sweepParameter", param.name());
        metadata.put("sweepValue", Double.valueOf(paramVal));

        return new ScenarioSpec(
                base.getName(),
                base.getDescription(),
                seed,
                timeSlots,
                base.getAreaWidth(),
                base.getAreaHeight(),
                participants,
                tasks,
                metadata
        );
    }

    private static SimulationConfig buildSimulationConfig(
            SweepParameter param,
            double paramVal,
            SweepConfig config,
            ScenarioSpec scenario,
            long seed) {
        boolean enableReliability = config.isEnableReliability();
        boolean enableNoise = config.isEnableNoise();
        double maliciousRatio = 0.0;
        int simSlots = config.getTimeSlots();
        Double locationPrivacyEpsilon = null;

        if (param == SweepParameter.MALICIOUS_RATIO) {
            enableNoise = true;
            maliciousRatio = clamp01(paramVal);
        } else if (param == SweepParameter.RELIABILITY_FLOOR) {
            enableReliability = true;
        } else if (param == SweepParameter.TIME_SLOTS) {
            simSlots = Math.max(1, (int) Math.round(paramVal));
        } else if (param == SweepParameter.PRIVACY_EPSILON) {
            locationPrivacyEpsilon = Double.valueOf(paramVal);
        }

        if (simSlots == 0) {
            simSlots = Math.max(1, scenario.getTimeSlots());
        }

        return SimulationConfig.builder()
                .seed(seed)
                .timeSlots(simSlots)
                .enableReliabilitySimulation(enableReliability)
                .enableNoiseInjection(enableNoise)
                .maliciousWorkerRatio(maliciousRatio)
                .noiseStdDev(1.0)
                .maliciousBias(25.0)
                .locationPrivacyEpsilon(locationPrivacyEpsilon)
                .build();
    }

    private static List<SimulatedParticipantSpec> cloneParticipants(List<SimulatedParticipantSpec> src) {
        List<SimulatedParticipantSpec> list = new ArrayList<>(src.size());
        for (SimulatedParticipantSpec p : src) {
            list.add(copyParticipantWith(p, p.getId(), p.getX(), p.getY(), p.getReliability(), p.getArrivalSlot()));
        }
        return list;
    }

    private static List<SimulatedTaskSpec> cloneTasks(List<SimulatedTaskSpec> src) {
        List<SimulatedTaskSpec> list = new ArrayList<>(src.size());
        for (SimulatedTaskSpec t : src) {
            list.add(copyTaskWith(
                    t, t.getId(), t.getX(), t.getY(), t.getMinReliability(),
                    t.getMaxBudget(), t.getDependencyTaskIds(),
                    t.getArrivalSlot(), t.getDeadlineSlot(), t.getTrueValue()
            ));
        }
        return list;
    }

    private static SimulatedParticipantSpec copyParticipantWith(
            SimulatedParticipantSpec src,
            String id,
            double x,
            double y,
            double reliability,
            int arrivalSlot) {
        return new SimulatedParticipantSpec(
                id, x, y, new ArrayList<>(src.getSkills()),
                reliability, src.getBidCost(), arrivalSlot, src.isAvailable(),
                src.getNodeType(), src.getBatteryLevel(), src.getMaxRange(),
                src.getSpeed(), src.getSensingRadius(),
                src.getEnergyPerDistance(), src.getPayloadCapacity()
        );
    }

    private static SimulatedTaskSpec copyTaskWith(
            SimulatedTaskSpec src,
            String id,
            double x,
            double y,
            Double minReliability,
            Double maxBudget,
            List<String> dependencyTaskIds,
            int arrivalSlot,
            int deadlineSlot,
            Double trueValue) {
        return new SimulatedTaskSpec(
                id, x, y, src.getRadius(),
                new ArrayList<>(src.getRequiredSkills()), minReliability, maxBudget,
                new ArrayList<>(dependencyTaskIds), arrivalSlot, deadlineSlot, trueValue,
                new ArrayList<>(src.getAllowedNodeTypes()), src.getMinBatteryLevel(),
                src.getMinSpeed(), src.getMinSensingRadius(),
                src.getMinPayloadCapacity(), src.getRequiredRange()
        );
    }

    private static List<SimulatedParticipantSpec> adjustParticipantCount(
            List<SimulatedParticipantSpec> base,
            int target,
            double areaWidth,
            double areaHeight,
            Random rng) {
        if (base.isEmpty()) {
            return base;
        }
        if (target == base.size()) {
            return base;
        }
        if (target < base.size()) {
            List<SimulatedParticipantSpec> pool = new ArrayList<>(base);
            Collections.shuffle(pool, rng);
            List<SimulatedParticipantSpec> subset = new ArrayList<>(pool.subList(0, target));
            // Keep at least one slot-0 worker if base had any
            boolean hasSlotZero = false;
            for (SimulatedParticipantSpec p : subset) {
                if (p.getArrivalSlot() == 0) {
                    hasSlotZero = true;
                    break;
                }
            }
            if (!hasSlotZero) {
                SimulatedParticipantSpec first = subset.get(0);
                subset.set(0, copyParticipantWith(
                        first, first.getId(), first.getX(), first.getY(), first.getReliability(), 0
                ));
            }
            return subset;
        }

        List<SimulatedParticipantSpec> expanded = new ArrayList<>(base);
        Set<String> usedIds = new LinkedHashSet<>();
        for (SimulatedParticipantSpec p : expanded) {
            usedIds.add(p.getId());
        }
        int extraIdx = 1;
        double jitterX = Math.max(1.0, areaWidth * 0.04);
        double jitterY = Math.max(1.0, areaHeight * 0.04);
        while (expanded.size() < target) {
            SimulatedParticipantSpec template = base.get(rng.nextInt(base.size()));
            String newId = "P_ext_" + extraIdx++;
            while (usedIds.contains(newId)) {
                newId = "P_ext_" + extraIdx++;
            }
            usedIds.add(newId);
            double x = round4(clamp(template.getX() + rng.nextGaussian() * jitterX, 0.0, areaWidth));
            double y = round4(clamp(template.getY() + rng.nextGaussian() * jitterY, 0.0, areaHeight));
            expanded.add(copyParticipantWith(
                    template, newId, x, y, template.getReliability(), template.getArrivalSlot()
            ));
        }
        return expanded;
    }

    private static List<SimulatedTaskSpec> adjustTaskCount(
            ScenarioSpec baseScenario,
            List<SimulatedTaskSpec> base,
            int target,
            double areaWidth,
            double areaHeight,
            Random rng) {
        if (base.isEmpty() || target == base.size()) {
            return base;
        }
        if (target < base.size()) {
            Map<String, SimulatedTaskSpec> byId = new LinkedHashMap<>();
            for (SimulatedTaskSpec t : base) {
                byId.put(t.getId(), t);
            }
            List<String> topoIds = baseScenario.getTopologicalTaskIds();
            List<String> keptIds = new ArrayList<>(topoIds.subList(0, Math.min(target, topoIds.size())));
            Set<String> keptSet = new LinkedHashSet<>(keptIds);
            List<SimulatedTaskSpec> trimmed = new ArrayList<>(keptIds.size());
            for (String id : keptIds) {
                SimulatedTaskSpec t = byId.get(id);
                List<String> filteredDeps = new ArrayList<>();
                for (String dep : t.getDependencyTaskIds()) {
                    if (keptSet.contains(dep)) {
                        filteredDeps.add(dep);
                    }
                }
                trimmed.add(copyTaskWith(
                        t, t.getId(), t.getX(), t.getY(), t.getMinReliability(),
                        t.getMaxBudget(), filteredDeps,
                        t.getArrivalSlot(), t.getDeadlineSlot(), t.getTrueValue()
                ));
            }
            return trimmed;
        }

        List<SimulatedTaskSpec> expanded = new ArrayList<>(base);
        Set<String> usedIds = new LinkedHashSet<>();
        for (SimulatedTaskSpec t : expanded) {
            usedIds.add(t.getId());
        }
        int extraIdx = 1;
        double jitterX = Math.max(1.0, areaWidth * 0.05);
        double jitterY = Math.max(1.0, areaHeight * 0.05);
        while (expanded.size() < target) {
            SimulatedTaskSpec template = base.get(rng.nextInt(base.size()));
            String newId = "T_ext_" + extraIdx++;
            while (usedIds.contains(newId)) {
                newId = "T_ext_" + extraIdx++;
            }
            usedIds.add(newId);
            double x = round4(clamp(template.getX() + rng.nextGaussian() * jitterX, 0.0, areaWidth));
            double y = round4(clamp(template.getY() + rng.nextGaussian() * jitterY, 0.0, areaHeight));
            expanded.add(copyTaskWith(
                    template, newId, x, y, template.getMinReliability(),
                    template.getMaxBudget(), Collections.<String>emptyList(),
                    template.getArrivalSlot(), template.getDeadlineSlot(), template.getTrueValue()
            ));
        }
        return expanded;
    }

    private static List<SimulatedParticipantSpec> scaleParticipantReliabilities(
            List<SimulatedParticipantSpec> participants,
            double floor,
            double ceiling) {
        if (participants.isEmpty()) {
            return participants;
        }
        double origMin = Double.POSITIVE_INFINITY;
        double origMax = Double.NEGATIVE_INFINITY;
        for (SimulatedParticipantSpec p : participants) {
            if (p.getReliability() < origMin) origMin = p.getReliability();
            if (p.getReliability() > origMax) origMax = p.getReliability();
        }
        double span = origMax - origMin;
        List<SimulatedParticipantSpec> updated = new ArrayList<>(participants.size());
        for (SimulatedParticipantSpec p : participants) {
            double mapped;
            if (span > 1e-9) {
                double ratio = (p.getReliability() - origMin) / span;
                mapped = floor + ratio * (ceiling - floor);
            } else {
                mapped = (floor + ceiling) * 0.5;
            }
            mapped = round4(clamp(mapped, floor, ceiling));
            updated.add(copyParticipantWith(p, p.getId(), p.getX(), p.getY(), mapped, p.getArrivalSlot()));
        }
        return updated;
    }

    private static double computeBaselineBudget(List<SimulatedParticipantSpec> participants) {
        if (participants == null || participants.isEmpty()) {
            return DEFAULT_FALLBACK_BUDGET;
        }
        double sum = 0.0;
        int positive = 0;
        for (SimulatedParticipantSpec p : participants) {
            if (p.getBidCost() > 0.0) {
                sum += p.getBidCost();
                positive++;
            }
        }
        if (positive == 0) {
            return DEFAULT_FALLBACK_BUDGET;
        }
        return Math.max(DEFAULT_FALLBACK_BUDGET, (sum / positive) * 1.5);
    }

    private static List<SimulatedParticipantSpec> redistributeParticipantSlots(
            List<SimulatedParticipantSpec> participants,
            int targetSlots) {
        List<SimulatedParticipantSpec> result = new ArrayList<>(participants.size());
        int n = participants.size();
        int initialCohort = Math.max(1, n / 2);
        for (int i = 0; i < n; i++) {
            SimulatedParticipantSpec p = participants.get(i);
            int slot;
            if (targetSlots <= 1 || i < initialCohort) {
                slot = 0;
            } else {
                slot = (i - initialCohort) % targetSlots;
            }
            result.add(copyParticipantWith(p, p.getId(), p.getX(), p.getY(), p.getReliability(), slot));
        }
        return result;
    }

    private static List<SimulatedTaskSpec> redistributeTaskSlots(
            ScenarioSpec baseScenario,
            List<SimulatedTaskSpec> tasks,
            int targetSlots) {
        Map<String, SimulatedTaskSpec> byId = new LinkedHashMap<>();
        for (SimulatedTaskSpec t : tasks) {
            byId.put(t.getId(), t);
        }
        List<String> topoIds = baseScenario.getTopologicalTaskIds();
        Map<String, Integer> assignedArrival = new LinkedHashMap<>();
        int n = topoIds.size();
        for (int i = 0; i < n; i++) {
            String id = topoIds.get(i);
            SimulatedTaskSpec t = byId.get(id);
            int slot = targetSlots <= 1 ? 0 : Math.min(targetSlots - 1, (i * targetSlots) / Math.max(1, n));
            for (String dep : t.getDependencyTaskIds()) {
                Integer depSlot = assignedArrival.get(dep);
                if (depSlot != null && depSlot.intValue() > slot) {
                    slot = depSlot.intValue();
                }
            }
            assignedArrival.put(id, Integer.valueOf(slot));
        }

        int lifetime = Math.max(1, targetSlots / 2);
        List<SimulatedTaskSpec> result = new ArrayList<>(tasks.size());
        for (SimulatedTaskSpec t : tasks) {
            int arrival = assignedArrival.containsKey(t.getId()) ? assignedArrival.get(t.getId()).intValue() : 0;
            int deadline = targetSlots <= 1 ? 0 : Math.min(targetSlots - 1, arrival + lifetime);
            result.add(copyTaskWith(
                    t, t.getId(), t.getX(), t.getY(), t.getMinReliability(),
                    t.getMaxBudget(), t.getDependencyTaskIds(),
                    arrival, deadline, t.getTrueValue()
            ));
        }
        return result;
    }

    private static double clamp01(double value) {
        return clamp(value, 0.0, 1.0);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }
}
