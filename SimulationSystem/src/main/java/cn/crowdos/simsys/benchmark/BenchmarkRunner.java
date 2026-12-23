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
package cn.crowdos.simsys.benchmark;

import cn.crowdos.kernel.algorithms.AlgoFactory;
import cn.crowdos.kernel.algorithms.AlgoFactoryProvider;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.engine.SimulationEngine;
import cn.crowdos.simsys.engine.SimulationResult;
import cn.crowdos.simsys.engine.TruthEvaluationAdapter;
import cn.crowdos.simsys.scenario.ScenarioSpec;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Multi-algorithm benchmark runner that evaluates a list of algorithms (or all discovered kernel
 * algorithms) on the identical {@link ScenarioSpec} and {@link SimulationConfig} (same seed per run
 * for fair comparison), producing a {@link BenchmarkReport}.
 */
public class BenchmarkRunner {

    private final SimulationEngine engine;

    public BenchmarkRunner() {
        this(new SimulationEngine());
    }

    public BenchmarkRunner(SimulationEngine engine) {
        if (engine == null) {
            throw new IllegalArgumentException("SimulationEngine must not be null");
        }
        this.engine = engine;
    }

    public BenchmarkRunner(TruthEvaluationAdapter truthEvaluationAdapter) {
        this(new SimulationEngine(truthEvaluationAdapter));
    }

    public SimulationEngine getEngine() {
        return engine;
    }

    /**
     * Registers a custom algorithm supplier on the underlying {@link SimulationEngine}.
     *
     * @param name            unique algorithm name
     * @param factorySupplier supplier creating the {@link AlgoFactory}
     * @return this runner instance
     */
    public BenchmarkRunner registerCustomAlgorithm(
            String name,
            Function<SystemResourceCollection, AlgoFactory> factorySupplier) {
        engine.registerCustomAlgorithm(name, factorySupplier);
        return this;
    }

    /**
     * Registers a custom {@link AlgoFactoryProvider} on the underlying {@link SimulationEngine}.
     *
     * @param provider algorithm provider
     * @return this runner instance
     */
    public BenchmarkRunner registerCustomAlgorithm(AlgoFactoryProvider provider) {
        engine.registerCustomAlgorithm(provider);
        return this;
    }

    /**
     * Returns all algorithm names currently discoverable by the kernel (built-in, SPI, and custom).
     *
     * @return ordered list of algorithm names
     */
    public List<String> discoverAlgorithms() {
        return new ArrayList<>(engine.discoverAvailableAlgorithms());
    }

    /**
     * Runs the specified algorithms sequentially on the same scenario and configuration.
     *
     * @param scenario       scenario specification
     * @param algorithmNames non-empty list of algorithm names to benchmark
     * @param config         simulation configuration (same seed reused for every algorithm)
     * @return aggregated {@link BenchmarkReport}
     */
    public BenchmarkReport run(ScenarioSpec scenario, List<String> algorithmNames, SimulationConfig config) {
        if (scenario == null) {
            throw new IllegalArgumentException("ScenarioSpec must not be null");
        }
        scenario.validate();
        if (config == null) {
            throw new IllegalArgumentException("SimulationConfig must not be null");
        }
        config.validate();
        if (algorithmNames == null || algorithmNames.isEmpty()) {
            throw new IllegalArgumentException("algorithmNames must not be null or empty");
        }

        Set<String> uniqueNames = new LinkedHashSet<>();
        for (String name : algorithmNames) {
            if (name == null || name.trim().isEmpty()) {
                throw new IllegalArgumentException("Algorithm name in list must not be null or blank");
            }
            uniqueNames.add(name.trim());
        }

        List<SimulationResult> results = new ArrayList<>(uniqueNames.size());
        for (String algorithmName : uniqueNames) {
            results.add(engine.run(scenario, algorithmName, config));
        }

        int effectiveSlots = config.getTimeSlots() > 0
                ? config.getTimeSlots()
                : Math.max(1, scenario.getTimeSlots());

        return new BenchmarkReport(
                scenario.getName(),
                scenario.getDescription(),
                config.getSeed(),
                effectiveSlots,
                scenario.getParticipants().size(),
                scenario.getTasks().size(),
                config.isEnableReliabilitySimulation(),
                config.isEnableNoiseInjection(),
                Instant.now().toString(),
                results
        );
    }

    /**
     * Runs all currently discovered CrowdKernel algorithms (built-in, SPI, and custom-registered)
     * on the same scenario and configuration.
     *
     * @param scenario scenario specification
     * @param config   simulation configuration
     * @return aggregated {@link BenchmarkReport}
     */
    public BenchmarkReport runAll(ScenarioSpec scenario, SimulationConfig config) {
        List<String> discovered = discoverAlgorithms();
        return run(scenario, discovered, config);
    }
}
