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
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.engine.SimulationEngine;
import cn.crowdos.simsys.engine.SimulationResult;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs multi-algorithm CrowdOS benchmarks across multiple deterministic random seeds and
 * aggregates mean / unbiased sample standard deviation / min / max statistics into an
 * {@link AggregatedBenchmarkReport}.
 */
public class MultiSeedBenchmarkRunner {

    private final BenchmarkRunner benchmarkRunner;
    private final SyntheticScenarioGenerator scenarioGenerator;

    public MultiSeedBenchmarkRunner() {
        this(new BenchmarkRunner(), new SyntheticScenarioGenerator());
    }

    public MultiSeedBenchmarkRunner(BenchmarkRunner benchmarkRunner) {
        this(benchmarkRunner, new SyntheticScenarioGenerator());
    }

    public MultiSeedBenchmarkRunner(SimulationEngine engine) {
        this(new BenchmarkRunner(engine), new SyntheticScenarioGenerator());
    }

    public MultiSeedBenchmarkRunner(BenchmarkRunner benchmarkRunner, SyntheticScenarioGenerator scenarioGenerator) {
        if (benchmarkRunner == null) {
            throw new IllegalArgumentException("BenchmarkRunner must not be null");
        }
        this.benchmarkRunner = benchmarkRunner;
        this.scenarioGenerator = scenarioGenerator == null ? new SyntheticScenarioGenerator() : scenarioGenerator;
    }

    public BenchmarkRunner getBenchmarkRunner() {
        return benchmarkRunner;
    }

    /**
     * Derives a deterministic contiguous sequence of {@code seedCount} seeds starting at {@code baseSeed}.
     *
     * @param baseSeed  starting seed
     * @param seedCount number of seeds (must be &ge; 1)
     * @return immutable list of seeds
     */
    public static List<Long> deriveSeeds(long baseSeed, int seedCount) {
        if (seedCount < 1) {
            throw new IllegalArgumentException("seedCount must be >= 1, got: " + seedCount);
        }
        List<Long> seeds = new ArrayList<>(seedCount);
        for (int i = 0; i < seedCount; i++) {
            seeds.add(Long.valueOf(baseSeed + i));
        }
        return Collections.unmodifiableList(seeds);
    }

    /**
     * Runs a fixed {@link ScenarioSpec} across {@code seedCount} deterministic seeds starting at {@code baseSeed}.
     *
     * @param scenario       fixed scenario specification
     * @param algorithmNames non-empty list of algorithms
     * @param baseConfig     base simulation configuration
     * @param baseSeed       starting random seed
     * @param seedCount      number of seeds
     * @return aggregated multi-seed benchmark report
     */
    public AggregatedBenchmarkReport run(
            ScenarioSpec scenario,
            List<String> algorithmNames,
            SimulationConfig baseConfig,
            long baseSeed,
            int seedCount) {
        return run(scenario, algorithmNames, baseConfig, deriveSeeds(baseSeed, seedCount));
    }

    /**
     * Runs a fixed {@link ScenarioSpec} across the specified list of seeds.
     *
     * @param scenario       fixed scenario specification
     * @param algorithmNames non-empty list of algorithms
     * @param baseConfig     base simulation configuration
     * @param seeds          non-empty list of random seeds
     * @return aggregated multi-seed benchmark report
     */
    public AggregatedBenchmarkReport run(
            ScenarioSpec scenario,
            List<String> algorithmNames,
            SimulationConfig baseConfig,
            List<Long> seeds) {
        if (scenario == null) {
            throw new IllegalArgumentException("ScenarioSpec must not be null");
        }
        scenario.validate();
        List<String> algorithms = normalizeAlgorithms(algorithmNames);
        SimulationConfig resolvedConfig = resolveBaseConfig(baseConfig);
        List<Long> validSeeds = validateSeeds(seeds);

        Map<String, List<SimulationResult>> byAlgo = initBuckets(algorithms);
        List<SimulationResult> rawRuns = new ArrayList<>(validSeeds.size() * algorithms.size());

        for (Long seed : validSeeds) {
            SimulationConfig perSeed = copyConfigWithSeed(resolvedConfig, seed.longValue());
            BenchmarkReport single = benchmarkRunner.run(scenario, algorithms, perSeed);
            for (SimulationResult res : single.getResults()) {
                rawRuns.add(res);
                byAlgo.get(res.getAlgorithmName()).add(res);
            }
        }

        int effectiveSlots = resolvedConfig.getTimeSlots() > 0
                ? resolvedConfig.getTimeSlots()
                : Math.max(1, scenario.getTimeSlots());

        return assembleReport(
                scenario.getName(),
                scenario.getDescription(),
                validSeeds,
                effectiveSlots,
                scenario.getParticipants().size(),
                scenario.getTasks().size(),
                resolvedConfig,
                algorithms,
                byAlgo,
                rawRuns
        );
    }

    /**
     * Runs all discovered algorithms on a fixed {@link ScenarioSpec} across {@code seedCount} seeds.
     *
     * @param scenario   fixed scenario specification
     * @param baseConfig base simulation configuration
     * @param baseSeed   starting random seed
     * @param seedCount  number of seeds
     * @return aggregated multi-seed benchmark report
     */
    public AggregatedBenchmarkReport runAll(
            ScenarioSpec scenario,
            SimulationConfig baseConfig,
            long baseSeed,
            int seedCount) {
        return runAll(scenario, baseConfig, deriveSeeds(baseSeed, seedCount));
    }

    /**
     * Runs all discovered algorithms on a fixed {@link ScenarioSpec} across explicit seeds.
     *
     * @param scenario   fixed scenario specification
     * @param baseConfig base simulation configuration
     * @param seeds      non-empty seed list
     * @return aggregated multi-seed benchmark report
     */
    public AggregatedBenchmarkReport runAll(
            ScenarioSpec scenario,
            SimulationConfig baseConfig,
            List<Long> seeds) {
        return run(scenario, benchmarkRunner.discoverAlgorithms(), baseConfig, seeds);
    }

    /**
     * Regenerates a synthetic preset scenario independently for each seed and benchmarks all requested algorithms.
     *
     * @param preset         synthetic scenario preset
     * @param algorithmNames non-empty list of algorithms
     * @param baseConfig     base simulation configuration
     * @param baseSeed       starting random seed
     * @param seedCount      number of seeds
     * @return aggregated multi-seed benchmark report
     */
    public AggregatedBenchmarkReport runPreset(
            SyntheticScenarioGenerator.Preset preset,
            List<String> algorithmNames,
            SimulationConfig baseConfig,
            long baseSeed,
            int seedCount) {
        return runPreset(preset, algorithmNames, baseConfig, deriveSeeds(baseSeed, seedCount));
    }

    /**
     * Regenerates a synthetic preset scenario independently for each seed and benchmarks all requested algorithms.
     *
     * @param preset         synthetic scenario preset
     * @param algorithmNames non-empty list of algorithms
     * @param baseConfig     base simulation configuration
     * @param seeds          non-empty seed list
     * @return aggregated multi-seed benchmark report
     */
    public AggregatedBenchmarkReport runPreset(
            SyntheticScenarioGenerator.Preset preset,
            List<String> algorithmNames,
            SimulationConfig baseConfig,
            List<Long> seeds) {
        if (preset == null) {
            throw new IllegalArgumentException("Preset must not be null");
        }
        List<Long> validSeeds = validateSeeds(seeds);
        SyntheticScenarioGenerator.GeneratorConfig baseGen =
                SyntheticScenarioGenerator.presetConfig(preset, validSeeds.get(0).longValue());
        return runGeneratorConfig(baseGen, algorithmNames, baseConfig, validSeeds);
    }

    /**
     * Regenerates a synthetic scenario from a {@link SyntheticScenarioGenerator.GeneratorConfig} template
     * across {@code seedCount} seeds and benchmarks all requested algorithms.
     *
     * @param baseGeneratorConfig generator configuration template (not mutated)
     * @param algorithmNames      non-empty list of algorithms
     * @param baseConfig          base simulation configuration
     * @param baseSeed            starting random seed
     * @param seedCount           number of seeds
     * @return aggregated multi-seed benchmark report
     */
    public AggregatedBenchmarkReport runGeneratorConfig(
            SyntheticScenarioGenerator.GeneratorConfig baseGeneratorConfig,
            List<String> algorithmNames,
            SimulationConfig baseConfig,
            long baseSeed,
            int seedCount) {
        return runGeneratorConfig(baseGeneratorConfig, algorithmNames, baseConfig, deriveSeeds(baseSeed, seedCount));
    }

    /**
     * Regenerates a synthetic scenario from a {@link SyntheticScenarioGenerator.GeneratorConfig} template
     * across explicit seeds and benchmarks all requested algorithms.
     *
     * @param baseGeneratorConfig generator configuration template (not mutated)
     * @param algorithmNames      non-empty list of algorithms
     * @param baseConfig          base simulation configuration
     * @param seeds               non-empty seed list
     * @return aggregated multi-seed benchmark report
     */
    public AggregatedBenchmarkReport runGeneratorConfig(
            SyntheticScenarioGenerator.GeneratorConfig baseGeneratorConfig,
            List<String> algorithmNames,
            SimulationConfig baseConfig,
            List<Long> seeds) {
        if (baseGeneratorConfig == null) {
            throw new IllegalArgumentException("GeneratorConfig must not be null");
        }
        baseGeneratorConfig.validate();
        List<String> algorithms = normalizeAlgorithms(algorithmNames);
        SimulationConfig resolvedConfig = resolveBaseConfig(baseConfig);
        List<Long> validSeeds = validateSeeds(seeds);

        Map<String, List<SimulationResult>> byAlgo = initBuckets(algorithms);
        List<SimulationResult> rawRuns = new ArrayList<>(validSeeds.size() * algorithms.size());
        ScenarioSpec firstScenario = null;

        for (Long seed : validSeeds) {
            SyntheticScenarioGenerator.GeneratorConfig seededGen = copyGeneratorConfig(baseGeneratorConfig, seed.longValue());
            ScenarioSpec scenario = scenarioGenerator.generate(seededGen);
            if (firstScenario == null) {
                firstScenario = scenario;
            }
            SimulationConfig perSeed = copyConfigWithSeed(resolvedConfig, seed.longValue());
            BenchmarkReport single = benchmarkRunner.run(scenario, algorithms, perSeed);
            for (SimulationResult res : single.getResults()) {
                rawRuns.add(res);
                byAlgo.get(res.getAlgorithmName()).add(res);
            }
        }

        int effectiveSlots = resolvedConfig.getTimeSlots() > 0
                ? resolvedConfig.getTimeSlots()
                : Math.max(1, firstScenario.getTimeSlots());

        return assembleReport(
                firstScenario.getName(),
                firstScenario.getDescription(),
                validSeeds,
                effectiveSlots,
                firstScenario.getParticipants().size(),
                firstScenario.getTasks().size(),
                resolvedConfig,
                algorithms,
                byAlgo,
                rawRuns
        );
    }

    static SyntheticScenarioGenerator.GeneratorConfig copyGeneratorConfig(
            SyntheticScenarioGenerator.GeneratorConfig src,
            long seed) {
        return new SyntheticScenarioGenerator.GeneratorConfig()
                .name(src.getName())
                .description(src.getDescription())
                .seed(seed)
                .participantCount(src.getParticipantCount())
                .taskCount(src.getTaskCount())
                .areaWidth(src.getAreaWidth())
                .areaHeight(src.getAreaHeight())
                .spatialDistribution(src.getSpatialDistribution())
                .hotspotCount(src.getHotspotCount())
                .hotspotStdDev(src.getHotspotStdDev())
                .taskRadius(src.getTaskRadius())
                .skillPool(src.getSkillPool())
                .minParticipantSkills(src.getMinParticipantSkills())
                .maxParticipantSkills(src.getMaxParticipantSkills())
                .minTaskSkills(src.getMinTaskSkills())
                .maxTaskSkills(src.getMaxTaskSkills())
                .minReliability(src.getMinReliability())
                .maxReliability(src.getMaxReliability())
                .taskMinReliability(src.getTaskMinReliability())
                .minBidCost(src.getMinBidCost())
                .maxBidCost(src.getMaxBidCost())
                .enableBudgetConstraint(src.isEnableBudgetConstraint())
                .minTaskBudget(src.getMinTaskBudget())
                .maxTaskBudget(src.getMaxTaskBudget())
                .enableDagDependencies(src.isEnableDagDependencies())
                .dagEdgeProbability(src.getDagEdgeProbability())
                .maxPredecessorsPerTask(src.getMaxPredecessorsPerTask())
                .timeSlots(src.getTimeSlots())
                .enableDynamicArrivals(src.isEnableDynamicArrivals())
                .taskLifetimeSlots(src.getTaskLifetimeSlots())
                .trueValueMin(src.getTrueValueMin())
                .trueValueMax(src.getTrueValueMax())
                .presetName(src.getPresetName())
                .enableHeterogeneousNodes(src.isEnableHeterogeneousNodes());
    }

    private static List<String> normalizeAlgorithms(List<String> algorithmNames) {
        if (algorithmNames == null || algorithmNames.isEmpty()) {
            throw new IllegalArgumentException("algorithmNames must not be null or empty");
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String name : algorithmNames) {
            if (name == null || name.trim().isEmpty()) {
                throw new IllegalArgumentException("Algorithm name in list must not be null or blank");
            }
            unique.add(name.trim());
        }
        return new ArrayList<>(unique);
    }

    private static SimulationConfig resolveBaseConfig(SimulationConfig baseConfig) {
        SimulationConfig resolved = baseConfig == null ? SimulationConfig.defaultConfig() : baseConfig;
        resolved.validate();
        return resolved;
    }

    private static List<Long> validateSeeds(List<Long> seeds) {
        if (seeds == null || seeds.isEmpty()) {
            throw new IllegalArgumentException("seeds must not be null or empty");
        }
        List<Long> copy = new ArrayList<>(seeds.size());
        for (Long seed : seeds) {
            if (seed == null) {
                throw new IllegalArgumentException("seeds must not contain null");
            }
            copy.add(seed);
        }
        return copy;
    }

    private static SimulationConfig copyConfigWithSeed(SimulationConfig cfg, long seed) {
        return new SimulationConfig(
                seed,
                cfg.getTimeSlots(),
                cfg.isEnableReliabilitySimulation(),
                cfg.isEnableNoiseInjection(),
                cfg.getMaliciousWorkerRatio(),
                cfg.getNoiseStdDev(),
                cfg.getMaliciousBias(),
                cfg.getLocationPrivacyEpsilon(),
                cfg.isEnableEnergySimulation(),
                cfg.isEnableIncentiveEvaluation()
        );
    }

    private static Map<String, List<SimulationResult>> initBuckets(List<String> algorithms) {
        Map<String, List<SimulationResult>> buckets = new LinkedHashMap<>();
        for (String algo : algorithms) {
            buckets.put(algo, new ArrayList<SimulationResult>());
        }
        return buckets;
    }

    private static AggregatedBenchmarkReport assembleReport(
            String scenarioName,
            String scenarioDescription,
            List<Long> seeds,
            int effectiveSlots,
            int participantCount,
            int taskCount,
            SimulationConfig config,
            List<String> algorithms,
            Map<String, List<SimulationResult>> byAlgo,
            List<SimulationResult> rawRuns) {
        List<AggregatedAlgorithmMetrics> aggregated = new ArrayList<>(algorithms.size());
        for (String algo : algorithms) {
            List<SimulationResult> runs = byAlgo.get(algo);
            String venue = (runs != null && !runs.isEmpty()) ? runs.get(0).getPaperVenue() : "";
            aggregated.add(AggregatedAlgorithmMetrics.fromRuns(algo, venue, runs));
        }
        return new AggregatedBenchmarkReport(
                scenarioName,
                scenarioDescription,
                seeds,
                effectiveSlots,
                participantCount,
                taskCount,
                config.isEnableReliabilitySimulation(),
                config.isEnableNoiseInjection(),
                Instant.now().toString(),
                aggregated,
                rawRuns
        );
    }
}
