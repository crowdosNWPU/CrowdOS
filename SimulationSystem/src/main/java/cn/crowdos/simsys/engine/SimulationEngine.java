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
package cn.crowdos.simsys.engine;

import cn.crowdos.aaas.algorithms.PrivacyTruthfulAuctionProvider;
import cn.crowdos.aaas.algorithms.StackelbergIncentiveProvider;
import cn.crowdos.aaas.algorithms.incentive.IncentiveEvaluator;
import cn.crowdos.aaas.algorithms.incentive.StackelbergIncentiveMechanism;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.algorithms.AlgoFactory;
import cn.crowdos.kernel.algorithms.AlgoFactoryProvider;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.constraint.BudgetCondition;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Condition;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.DependenceConstraint;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.PrivacyLocationConstraint;
import cn.crowdos.kernel.constraint.ReliabilityCondition;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SimParticipant;
import cn.crowdos.simsys.scenario.SimTask;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;

/**
 * Discrete-time and single-batch simulation engine driving CrowdOS algorithms exclusively
 * through {@link CrowdKernel}.
 *
 * <p>Supports deterministic seeded Monte Carlo worker reliability dropouts, DAG dependency
 * progression across time slots, dynamic participant/task arrivals and expirations,
 * optional noisy/malicious submission generation evaluated via {@link TruthEvaluationAdapter},
 * planar Laplace Geo-Indistinguishability location perturbation, heterogeneous node energy
 * depletion tracking, and automated game-theoretic IR/IC incentive auditing via
 * {@link IncentiveEvaluator}.</p>
 */
public class SimulationEngine {

    private static final Object KERNEL_LOCK = new Object();
    private static final long NOISE_SEED_SALT = 0x9E3779B97F4A7C15L;
    private static final long PRIVACY_SEED_SALT = 0x51A7F3C9L;
    private static final double FEASIBILITY_TOL = 1e-12;
    private static final Set<String> BUILT_IN_ALGORITHMS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("DefaultAlgo", "PTMost", "T_Most", "T_Random", "GGA_I"))
    );

    private final TruthEvaluationAdapter truthEvaluationAdapter;
    private final IncentiveEvaluator incentiveEvaluator;
    private final Map<String, Function<SystemResourceCollection, AlgoFactory>> customAlgorithms = new LinkedHashMap<>();

    public SimulationEngine() {
        this(TruthEvaluationAdapter.defaultEvaluator());
    }

    public SimulationEngine(TruthEvaluationAdapter truthEvaluationAdapter) {
        this.truthEvaluationAdapter = truthEvaluationAdapter == null
                ? TruthEvaluationAdapter.defaultEvaluator()
                : truthEvaluationAdapter;
        this.incentiveEvaluator = new IncentiveEvaluator();
    }

    public TruthEvaluationAdapter getTruthEvaluationAdapter() {
        return truthEvaluationAdapter;
    }

    /**
     * Registers a custom algorithm supplier to be installed on every fresh {@link CrowdKernel}
     * initialized by this engine.
     *
     * @param name            unique algorithm name
     * @param factorySupplier supplier producing an {@link AlgoFactory} for a given {@link SystemResourceCollection}
     * @return this engine instance for fluent chaining
     */
    public SimulationEngine registerCustomAlgorithm(
            String name,
            Function<SystemResourceCollection, AlgoFactory> factorySupplier) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Algorithm name must not be null or blank");
        }
        if (factorySupplier == null) {
            throw new IllegalArgumentException("factorySupplier must not be null");
        }
        customAlgorithms.put(name.trim(), factorySupplier);
        return this;
    }

    /**
     * Registers a custom {@link AlgoFactoryProvider} to be installed on every fresh {@link CrowdKernel}.
     *
     * @param provider algorithm factory provider
     * @return this engine instance for fluent chaining
     */
    public SimulationEngine registerCustomAlgorithm(final AlgoFactoryProvider provider) {
        if (provider == null) {
            throw new IllegalArgumentException("AlgoFactoryProvider must not be null");
        }
        return registerCustomAlgorithm(provider.getName(), new Function<SystemResourceCollection, AlgoFactory>() {
            @Override
            public AlgoFactory apply(SystemResourceCollection collection) {
                return provider.create(collection);
            }
        });
    }

    /**
     * Removes all dynamically registered custom algorithm suppliers from this engine.
     */
    public void clearCustomAlgorithms() {
        customAlgorithms.clear();
    }

    /**
     * Discovers all algorithm names available on a fresh {@link CrowdKernel} (built-in, SPI-discovered,
     * and custom-registered).
     *
     * @return ordered set of registered algorithm names
     */
    public Set<String> discoverAvailableAlgorithms() {
        synchronized (KERNEL_LOCK) {
            try {
                CrowdKernel kernel = initializeFreshKernel();
                return new LinkedHashSet<>(kernel.getRegisteredAlgorithms());
            } finally {
                Kernel.shutdown();
            }
        }
    }

    /**
     * Runs a simulation, automatically choosing single-batch mode when effective time slots == 1
     * or multi-time-slot mode when effective time slots &gt; 1.
     *
     * @param scenario      scenario specification
     * @param algorithmName registered algorithm name
     * @param config        simulation configuration
     * @return collected {@link SimulationResult}
     */
    public SimulationResult run(ScenarioSpec scenario, String algorithmName, SimulationConfig config) {
        validateRunInputs(scenario, algorithmName, config);
        int effectiveSlots = resolveEffectiveSlots(scenario, config);
        if (effectiveSlots <= 1) {
            return runBatch(scenario, algorithmName, config);
        }
        return runMultiSlot(scenario, algorithmName, config, effectiveSlots);
    }

    /**
     * Runs a single-batch simulation where all participants and tasks are loaded simultaneously
     * and scheduled in one {@link CrowdKernel#getTaskAssignmentScheme(ArrayList)} invocation.
     *
     * @param scenario      scenario specification
     * @param algorithmName registered algorithm name
     * @param config        simulation configuration
     * @return collected {@link SimulationResult}
     */
    public SimulationResult runBatch(ScenarioSpec scenario, String algorithmName, SimulationConfig config) {
        validateRunInputs(scenario, algorithmName, config);
        synchronized (KERNEL_LOCK) {
            try {
                CrowdKernel kernel = initializeFreshKernel();
                String trimmedAlgo = algorithmName.trim();
                kernel.algoSelect(trimmedAlgo);
                String paperVenue = resolvePaperVenue(trimmedAlgo, kernel.getAlgorithmMetadata(trimmedAlgo));

                boolean privacyEnabled = config.isLocationPrivacyEnabled();
                boolean energyEnabled = resolveEnergySimulationEnabled(scenario, config);
                boolean incentiveEnabled = resolveIncentiveEvaluationEnabled(trimmedAlgo, config);

                List<SimParticipant> trueParticipants = scenario.instantiateParticipants();
                List<SimParticipant> schedulingParticipants = (privacyEnabled || energyEnabled)
                        ? scenario.instantiateParticipants()
                        : trueParticipants;
                List<SimTask> tasks = scenario.instantiateTasks();

                SimulationAccumulator acc = new SimulationAccumulator(
                        trueParticipants, config, privacyEnabled, energyEnabled
                );

                if (privacyEnabled) {
                    applyPrivacyPerturbation(
                            schedulingParticipants,
                            acc,
                            config.getSeed(),
                            config.getLocationPrivacyEpsilon().doubleValue(),
                            0
                    );
                }

                for (SimParticipant participant : schedulingParticipants) {
                    kernel.registerParticipant(participant);
                }
                for (SimTask task : tasks) {
                    kernel.submitTask(task);
                }

                long startNanos = System.nanoTime();
                List<List<Participant>> scheme = tasks.isEmpty()
                        ? Collections.<List<Participant>>emptyList()
                        : kernel.getTaskAssignmentScheme(new ArrayList<Task>(tasks));
                long elapsedNanos = System.nanoTime() - startNanos;

                Map<String, SimTask> taskById = new LinkedHashMap<>();
                Map<String, List<Participant>> assignmentByTaskId = new LinkedHashMap<>();
                for (int i = 0; i < tasks.size(); i++) {
                    SimTask task = tasks.get(i);
                    taskById.put(task.getId(), task);
                    List<Participant> assigned = (scheme != null && i < scheme.size())
                            ? deduplicateParticipants(scheme.get(i))
                            : Collections.<Participant>emptyList();
                    assignmentByTaskId.put(task.getId(), assigned);
                }

                Set<String> completedTaskIds = new LinkedHashSet<>();

                // Evaluate in topological order so DAG predecessor completion is respected
                List<String> topoIds = scenario.getTopologicalTaskIds();
                for (String taskId : topoIds) {
                    SimTask task = taskById.get(taskId);
                    if (incentiveEnabled) {
                        acc.evaluateTaskIncentives(task, trueParticipants, trimmedAlgo);
                    }
                    List<Participant> assigned = assignmentByTaskId.get(taskId);
                    if (assigned == null || assigned.isEmpty()) {
                        continue;
                    }
                    boolean dependenciesSatisfied = completedTaskIds.containsAll(task.getSpec().getDependencyTaskIds());
                    boolean completed = acc.recordExecution(task, assigned, dependenciesSatisfied, 0);
                    if (completed) {
                        task.setTaskStatus(Task.TaskStatus.FINISHED);
                        completedTaskIds.add(task.getId());
                    }
                }

                return acc.toResult(trimmedAlgo, paperVenue, tasks.size(), elapsedNanos / 1_000_000.0);
            } finally {
                Kernel.shutdown();
            }
        }
    }

    /**
     * Runs a discrete multi-time-slot simulation supporting dynamic participant/task arrivals,
     * task deadline expirations, and slot-by-slot DAG dependency progression.
     *
     * @param scenario      scenario specification
     * @param algorithmName registered algorithm name
     * @param config        simulation configuration
     * @return collected {@link SimulationResult}
     */
    public SimulationResult runMultiSlot(ScenarioSpec scenario, String algorithmName, SimulationConfig config) {
        validateRunInputs(scenario, algorithmName, config);
        int effectiveSlots = resolveEffectiveSlots(scenario, config);
        return runMultiSlot(scenario, algorithmName, config, effectiveSlots);
    }

    private SimulationResult runMultiSlot(
            ScenarioSpec scenario,
            String algorithmName,
            SimulationConfig config,
            int totalSlots) {
        synchronized (KERNEL_LOCK) {
            try {
                CrowdKernel kernel = initializeFreshKernel();
                String trimmedAlgo = algorithmName.trim();
                kernel.algoSelect(trimmedAlgo);
                String paperVenue = resolvePaperVenue(trimmedAlgo, kernel.getAlgorithmMetadata(trimmedAlgo));

                boolean privacyEnabled = config.isLocationPrivacyEnabled();
                boolean energyEnabled = resolveEnergySimulationEnabled(scenario, config);
                boolean incentiveEnabled = resolveIncentiveEvaluationEnabled(trimmedAlgo, config);

                List<SimParticipant> trueParticipants = scenario.instantiateParticipants();
                List<SimParticipant> schedulingParticipants = (privacyEnabled || energyEnabled)
                        ? scenario.instantiateParticipants()
                        : trueParticipants;
                List<SimTask> tasks = scenario.instantiateTasks();

                SimulationAccumulator acc = new SimulationAccumulator(
                        trueParticipants, config, privacyEnabled, energyEnabled
                );
                Set<String> registeredParticipantIds = new LinkedHashSet<>();
                List<SimParticipant> registeredTrueParticipants = new ArrayList<>();
                List<SimParticipant> registeredSchedulingParticipants = new ArrayList<>();
                Set<String> submittedTaskIds = new LinkedHashSet<>();
                Set<String> resolvedTaskIds = new LinkedHashSet<>();
                Set<String> completedTaskIds = new LinkedHashSet<>();
                Set<String> expiredTaskIds = new LinkedHashSet<>();
                Set<String> incentiveEvaluatedTaskIds = new LinkedHashSet<>();

                long totalAlgoNanos = 0L;

                for (int slot = 0; slot < totalSlots; slot++) {
                    // 1. Register participants arriving at or before this slot
                    for (int pIdx = 0; pIdx < schedulingParticipants.size(); pIdx++) {
                        SimParticipant schedParticipant = schedulingParticipants.get(pIdx);
                        if (!registeredParticipantIds.contains(schedParticipant.getId())
                                && schedParticipant.getSpec().getArrivalSlot() <= slot) {
                            kernel.registerParticipant(schedParticipant);
                            registeredParticipantIds.add(schedParticipant.getId());
                            registeredSchedulingParticipants.add(schedParticipant);
                            registeredTrueParticipants.add(trueParticipants.get(pIdx));
                        }
                    }

                    // 1b. Sync latest battery capabilities to scheduling view when energy tracking is active
                    if (energyEnabled) {
                        syncSchedulingCapabilities(registeredSchedulingParticipants, acc);
                    }

                    // 1c. Refresh Geo-DP perturbed coordinates for this slot in scheduling view
                    if (privacyEnabled && !registeredSchedulingParticipants.isEmpty()) {
                        applyPrivacyPerturbation(
                                registeredSchedulingParticipants,
                                acc,
                                config.getSeed(),
                                config.getLocationPrivacyEpsilon().doubleValue(),
                                slot
                        );
                    }

                    // 2. Submit tasks arriving at or before this slot
                    for (SimTask task : tasks) {
                        if (!submittedTaskIds.contains(task.getId())
                                && task.getSpec().getArrivalSlot() <= slot) {
                            kernel.submitTask(task);
                            submittedTaskIds.add(task.getId());
                        }
                    }

                    // 3. Expire unassigned pending tasks whose deadline has passed
                    for (SimTask task : tasks) {
                        String id = task.getId();
                        if (submittedTaskIds.contains(id)
                                && !resolvedTaskIds.contains(id)
                                && !expiredTaskIds.contains(id)
                                && task.getSpec().getDeadlineSlot() < slot) {
                            expiredTaskIds.add(id);
                        }
                    }

                    // 4. Select ready tasks (arrived, unexpired, unresolved, dependencies completed)
                    List<SimTask> readyTasks = new ArrayList<>();
                    for (SimTask task : tasks) {
                        String id = task.getId();
                        if (submittedTaskIds.contains(id)
                                && !resolvedTaskIds.contains(id)
                                && !expiredTaskIds.contains(id)
                                && task.getSpec().getArrivalSlot() <= slot
                                && slot <= task.getSpec().getDeadlineSlot()
                                && completedTaskIds.containsAll(task.getSpec().getDependencyTaskIds())) {
                            readyTasks.add(task);
                        }
                    }

                    if (readyTasks.isEmpty()) {
                        continue;
                    }

                    if (incentiveEnabled) {
                        for (SimTask task : readyTasks) {
                            if (incentiveEvaluatedTaskIds.add(task.getId())) {
                                acc.evaluateTaskIncentives(task, registeredTrueParticipants, trimmedAlgo);
                            }
                        }
                    }

                    // 5. Run kernel task assignment on ready batch
                    long startNanos = System.nanoTime();
                    List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(new ArrayList<Task>(readyTasks));
                    totalAlgoNanos += (System.nanoTime() - startNanos);

                    // 6. Execute assignments and update completion / reliability / energy / noise metrics
                    for (int i = 0; i < readyTasks.size(); i++) {
                        SimTask task = readyTasks.get(i);
                        List<Participant> assigned = (scheme != null && i < scheme.size())
                                ? deduplicateParticipants(scheme.get(i))
                                : Collections.<Participant>emptyList();
                        if (assigned.isEmpty()) {
                            // Unassigned tasks stay pending until deadlineSlot
                            continue;
                        }
                        resolvedTaskIds.add(task.getId());
                        boolean completed = acc.recordExecution(task, assigned, true, slot);
                        if (completed) {
                            task.setTaskStatus(Task.TaskStatus.FINISHED);
                            completedTaskIds.add(task.getId());
                        }
                    }

                    if (energyEnabled) {
                        syncSchedulingCapabilities(registeredSchedulingParticipants, acc);
                    }
                }

                return acc.toResult(trimmedAlgo, paperVenue, tasks.size(), totalAlgoNanos / 1_000_000.0);
            } finally {
                Kernel.shutdown();
            }
        }
    }

    private CrowdKernel initializeFreshKernel() {
        Kernel.shutdown();
        CrowdKernel kernel = Kernel.getKernel();
        kernel.initial();
        for (Map.Entry<String, Function<SystemResourceCollection, AlgoFactory>> entry : customAlgorithms.entrySet()) {
            AlgoFactory factory = entry.getValue().apply(kernel.getSystemResourceCollection());
            if (factory != null) {
                kernel.registerAlgoFactory(entry.getKey(), factory);
            }
        }
        return kernel;
    }

    private static void validateRunInputs(ScenarioSpec scenario, String algorithmName, SimulationConfig config) {
        if (scenario == null) {
            throw new IllegalArgumentException("ScenarioSpec must not be null");
        }
        scenario.validate();
        if (algorithmName == null || algorithmName.trim().isEmpty()) {
            throw new IllegalArgumentException("algorithmName must not be null or blank");
        }
        if (config == null) {
            throw new IllegalArgumentException("SimulationConfig must not be null");
        }
        config.validate();
    }

    private static int resolveEffectiveSlots(ScenarioSpec scenario, SimulationConfig config) {
        if (config.getTimeSlots() > 0) {
            return config.getTimeSlots();
        }
        return Math.max(1, scenario.getTimeSlots());
    }

    private static boolean resolveEnergySimulationEnabled(ScenarioSpec scenario, SimulationConfig config) {
        if (config.isEnableEnergySimulation()) {
            return true;
        }
        Map<String, Object> meta = scenario.getMetadata();
        return meta != null
                && Boolean.TRUE.equals(meta.get("heterogeneousEnabled"))
                && Boolean.TRUE.equals(meta.get("energyTrackingEnabled"));
    }

    private static boolean resolveIncentiveEvaluationEnabled(String algorithmName, SimulationConfig config) {
        return config.isEnableIncentiveEvaluation()
                || StackelbergIncentiveProvider.ALGO_NAME.equals(algorithmName)
                || PrivacyTruthfulAuctionProvider.ALGO_NAME.equals(algorithmName);
    }

    private static void applyPrivacyPerturbation(
            List<SimParticipant> schedulingParticipants,
            SimulationAccumulator acc,
            long seed,
            double epsilon,
            int slot) {
        Random privacyRng = new Random(seed ^ PRIVACY_SEED_SALT ^ (long) slot);
        for (SimParticipant sp : schedulingParticipants) {
            Coordinate trueCoord = acc.getWorkerPosition(sp.getId());
            if (trueCoord == null) {
                trueCoord = new Coordinate(sp.getSpec().getX(), sp.getSpec().getY());
            }
            Coordinate perturbed = PrivacyLocationConstraint.perturb(trueCoord, epsilon, privacyRng);
            sp.setLocation(perturbed);
            acc.recordPerturbation(trueCoord.distanceTo(perturbed));
        }
    }

    private static void syncSchedulingCapabilities(
            List<SimParticipant> schedulingParticipants,
            SimulationAccumulator acc) {
        for (SimParticipant sp : schedulingParticipants) {
            NodeCapabilityCondition updated = acc.getWorkerCapability(sp.getId());
            if (updated != null) {
                sp.setNodeCapability(updated);
            }
        }
    }

    private static String resolvePaperVenue(String algorithmName, AlgorithmMetadata metadata) {
        if (metadata != null && metadata.hasPaperReference()) {
            String venue = metadata.getVenue() == null ? "" : metadata.getVenue().trim();
            int year = metadata.getYear();
            if (!venue.isEmpty() && year > 0) {
                String yearStr = String.valueOf(year);
                return venue.contains(yearStr) ? venue : (venue + " " + yearStr);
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

    private static List<Participant> deduplicateParticipants(List<Participant> assigned) {
        if (assigned == null || assigned.isEmpty()) {
            return Collections.emptyList();
        }
        Set<Participant> unique = new LinkedHashSet<>();
        for (Participant participant : assigned) {
            if (participant != null) {
                unique.add(participant);
            }
        }
        return new ArrayList<>(unique);
    }

    private static String resolveParticipantId(Participant participant) {
        if (participant instanceof SimParticipant) {
            return ((SimParticipant) participant).getId();
        }
        return "P@" + System.identityHashCode(participant);
    }

    private static Coordinate resolveParticipantCoordinate(Participant participant) {
        if (participant instanceof SimParticipant) {
            return ((SimParticipant) participant).getLocation();
        }
        Condition ability = participant.getAbility(Coordinate.class);
        return (ability instanceof Coordinate) ? (Coordinate) ability : null;
    }

    private static double resolveParticipantReliability(Participant participant) {
        if (participant instanceof SimParticipant) {
            return ((SimParticipant) participant).getReliability();
        }
        Condition ability = participant.getAbility(ReliabilityCondition.class);
        return (ability instanceof ReliabilityCondition)
                ? ((ReliabilityCondition) ability).getReliability()
                : 1.0;
    }

    private static double resolveParticipantBidCost(Participant participant) {
        if (participant instanceof SimParticipant) {
            return ((SimParticipant) participant).getBidCost();
        }
        Condition ability = participant.getAbility(BudgetCondition.class);
        return (ability instanceof BudgetCondition)
                ? ((BudgetCondition) ability).getCost()
                : 0.0;
    }

    private static NodeCapabilityCondition resolveParticipantCapability(Participant participant) {
        if (participant instanceof SimParticipant) {
            return ((SimParticipant) participant).getNodeCapability();
        }
        Condition ability = participant.getAbility(NodeCapabilityCondition.class);
        return (ability instanceof NodeCapabilityCondition) ? (NodeCapabilityCondition) ability : null;
    }

    private static boolean satisfiesNonBudgetNonPrivacyConstraints(SimTask task, SimParticipant participant) {
        if (task.constraints() == null) {
            return true;
        }
        for (Constraint constraint : task.constraints()) {
            if (constraint instanceof BudgetConstraint
                    || constraint instanceof PrivacyLocationConstraint
                    || constraint instanceof DependenceConstraint) {
                continue;
            }
            Class<? extends Condition> condClass = constraint.getConditionClass();
            if (!participant.hasAbility(condClass)) {
                return false;
            }
            if (!constraint.satisfy(participant.getAbility(condClass))) {
                return false;
            }
        }
        return true;
    }

    private static double deriveFiniteBudgetCap(List<StackelbergIncentiveMechanism.Bidder> bidders) {
        double costSum = 0.0;
        for (StackelbergIncentiveMechanism.Bidder bidder : bidders) {
            costSum += bidder.getTrueCost();
        }
        double avgCost = costSum / (double) bidders.size();
        return Math.max(20.0, avgCost * Math.min(3, bidders.size()) * 1.5);
    }

    /**
     * Computes population standard deviation across worker workload counts.
     */
    static double computeStdDev(int[] counts) {
        if (counts == null || counts.length == 0) {
            return 0.0;
        }
        double sum = 0.0;
        for (int c : counts) {
            sum += c;
        }
        double mean = sum / counts.length;
        double sqDiffSum = 0.0;
        for (int c : counts) {
            double diff = c - mean;
            sqDiffSum += diff * diff;
        }
        return Math.sqrt(sqDiffSum / counts.length);
    }

    /**
     * Computes the Gini coefficient in {@code [0.0, 1.0]} across non-negative worker workload counts.
     */
    static double computeGini(int[] counts) {
        if (counts == null || counts.length == 0) {
            return 0.0;
        }
        int n = counts.length;
        int[] sorted = Arrays.copyOf(counts, n);
        Arrays.sort(sorted);
        double total = 0.0;
        double weightedSum = 0.0;
        for (int i = 0; i < n; i++) {
            total += sorted[i];
            weightedSum += (2.0 * (i + 1) - n - 1.0) * sorted[i];
        }
        if (total <= 0.0) {
            return 0.0;
        }
        double gini = weightedSum / (n * total);
        return Math.max(0.0, Math.min(1.0, gini));
    }

    private final class SimulationAccumulator {
        private final SimulationConfig config;
        private final boolean privacyEnabled;
        private final boolean energyEnabled;
        private final Random reliabilityRng;
        private final Random noiseRng;
        private final Set<String> maliciousWorkerIds;
        private final Map<String, Integer> workerWorkloads = new LinkedHashMap<>();
        private final Map<String, Coordinate> workerPositions = new LinkedHashMap<>();
        private final Map<String, NodeCapabilityCondition> workerCapabilities = new LinkedHashMap<>();

        private int assignedTasks = 0;
        private int completedTasks = 0;
        private double totalTravelDistance = 0.0;
        private double totalCost = 0.0;
        private double truthAbsErrorSum = 0.0;
        private int truthEvaluatedCount = 0;

        // M5 Geo-DP perturbation tracking
        private double perturbationDistanceSum = 0.0;
        private int perturbationCount = 0;

        // M5 Energy tracking
        private double totalEnergyConsumed = 0.0;
        private int energyDepletionCount = 0;

        // M5 Incentive evaluation tracking
        private int incentiveEvaluatedTasks = 0;
        private int incentiveTotalWinners = 0;
        private double incentiveTotalWorkerUtility = 0.0;
        private double incentiveTotalPlatformUtility = 0.0;
        private double incentiveFinitePaymentSum = 0.0;
        private double incentiveFiniteBudgetSum = 0.0;
        private double incentiveIrWeightedSum = 0.0;
        private double incentiveMaxRegret = 0.0;

        SimulationAccumulator(
                List<SimParticipant> participants,
                SimulationConfig config,
                boolean privacyEnabled,
                boolean energyEnabled) {
            this.config = config;
            this.privacyEnabled = privacyEnabled;
            this.energyEnabled = energyEnabled;
            this.reliabilityRng = new Random(config.getSeed());
            this.noiseRng = new Random(config.getSeed() ^ NOISE_SEED_SALT);

            List<String> allIds = new ArrayList<>(participants.size());
            for (SimParticipant p : participants) {
                workerWorkloads.put(p.getId(), Integer.valueOf(0));
                workerPositions.put(p.getId(), p.getLocation());
                workerCapabilities.put(p.getId(), p.getNodeCapability());
                allIds.add(p.getId());
            }

            this.maliciousWorkerIds = selectMaliciousWorkers(allIds, config, noiseRng);
        }

        Coordinate getWorkerPosition(String workerId) {
            return workerPositions.get(workerId);
        }

        NodeCapabilityCondition getWorkerCapability(String workerId) {
            return workerCapabilities.get(workerId);
        }

        void recordPerturbation(double distance) {
            if (Double.isFinite(distance) && distance >= 0.0) {
                perturbationDistanceSum += distance;
                perturbationCount++;
            }
        }

        void evaluateTaskIncentives(SimTask task, List<SimParticipant> candidatePool, String algorithmName) {
            if (task == null || candidatePool == null || candidatePool.isEmpty()) {
                return;
            }
            Coordinate taskLoc = task.getLocation();
            boolean enforceEnergyReachability = energyEnabled
                    || StackelbergIncentiveProvider.ALGO_NAME.equals(algorithmName);

            List<StackelbergIncentiveMechanism.Bidder> bidders = new ArrayList<>();
            for (SimParticipant p : candidatePool) {
                if (p == null || !p.available()) {
                    continue;
                }
                if (!satisfiesNonBudgetNonPrivacyConstraints(task, p)) {
                    continue;
                }
                Coordinate truePos = workerPositions.get(p.getId());
                if (truePos == null) {
                    truePos = p.getLocation();
                }
                double dist = (truePos != null && taskLoc != null) ? truePos.distanceTo(taskLoc) : 0.0;
                NodeCapabilityCondition cap = energyEnabled
                        ? workerCapabilities.get(p.getId())
                        : p.getNodeCapability();
                if (cap == null) {
                    cap = p.getNodeCapability();
                }
                if (enforceEnergyReachability && cap != null && (cap.isDepleted() || !cap.canReach(dist))) {
                    continue;
                }

                double rel = p.getReliability();
                double coverageFactor = (cap != null) ? (1.0 + 0.01 * cap.getSensingRadius()) : 1.0;
                double qualityValue = Math.max(0.05, rel * coverageFactor) / (1.0 + 0.05 * dist);
                double trueCost = p.getBidCost() > 0.0 ? p.getBidCost() : (1.0 + 0.1 * dist);
                bidders.add(new StackelbergIncentiveMechanism.Bidder(
                        p.getId(), trueCost, trueCost, qualityValue, rel
                ));
            }

            if (bidders.isEmpty()) {
                return;
            }

            double budgetLimit;
            if (task.getSpec().getMaxBudget() != null
                    && Double.isFinite(task.getSpec().getMaxBudget().doubleValue())) {
                budgetLimit = task.getSpec().getMaxBudget().doubleValue();
            } else {
                budgetLimit = deriveFiniteBudgetCap(bidders);
            }

            IncentiveEvaluator.IncentiveEvaluationReport report;
            if (PrivacyTruthfulAuctionProvider.ALGO_NAME.equals(algorithmName)) {
                report = incentiveEvaluator.evaluateTruthfulAuction(bidders, budgetLimit, 1);
            } else if (StackelbergIncentiveProvider.ALGO_NAME.equals(algorithmName)) {
                report = incentiveEvaluator.evaluateStackelberg(
                        StackelbergIncentiveMechanism.Mode.STACKELBERG_POSTED_PRICE,
                        bidders,
                        budgetLimit,
                        Math.min(3, bidders.size())
                );
            } else {
                report = incentiveEvaluator.evaluateStackelberg(
                        StackelbergIncentiveMechanism.Mode.FIRST_PRICE_BASELINE,
                        bidders,
                        budgetLimit,
                        Math.min(3, bidders.size())
                );
            }

            incentiveEvaluatedTasks++;
            incentiveTotalWinners += report.getWinnerCount();
            incentiveTotalWorkerUtility += report.getTotalWorkerUtility();
            if (Double.isFinite(report.getPlatformUtility())) {
                incentiveTotalPlatformUtility += report.getPlatformUtility();
            }
            if (Double.isFinite(report.getBudgetLimit()) && report.getBudgetLimit() > 0.0) {
                incentiveFinitePaymentSum += report.getTotalPayment();
                incentiveFiniteBudgetSum += report.getBudgetLimit();
            }
            if (report.getWinnerCount() > 0) {
                incentiveIrWeightedSum += report.getIrSatisfactionRate() * report.getWinnerCount();
            }
            if (Double.isFinite(report.getMaxTruthfulnessRegret())
                    && report.getMaxTruthfulnessRegret() > incentiveMaxRegret) {
                incentiveMaxRegret = report.getMaxTruthfulnessRegret();
            }
        }

        private Set<String> selectMaliciousWorkers(List<String> allIds, SimulationConfig cfg, Random rng) {
            if (!cfg.isEnableNoiseInjection() || cfg.getMaliciousWorkerRatio() <= 0.0 || allIds.isEmpty()) {
                return Collections.emptySet();
            }
            if (cfg.getMaliciousWorkerRatio() >= 1.0) {
                return new LinkedHashSet<>(allIds);
            }
            int maliciousCount = Math.max(1, (int) Math.round(allIds.size() * cfg.getMaliciousWorkerRatio()));
            maliciousCount = Math.min(allIds.size(), maliciousCount);
            List<String> shuffled = new ArrayList<>(allIds);
            Collections.shuffle(shuffled, rng);
            return new LinkedHashSet<>(shuffled.subList(0, maliciousCount));
        }

        boolean recordExecution(
                SimTask task,
                List<Participant> assignedWorkers,
                boolean dependenciesSatisfied,
                int slot) {
            assignedTasks++;
            Coordinate taskLocation = task.getLocation();

            List<Participant> successfulWorkers = new ArrayList<>();
            for (Participant worker : assignedWorkers) {
                String workerId = resolveParticipantId(worker);
                Coordinate currentPos = workerPositions.get(workerId);
                if (currentPos == null) {
                    currentPos = resolveParticipantCoordinate(worker);
                }
                double travelDist = (currentPos != null && taskLocation != null)
                        ? currentPos.distanceTo(taskLocation)
                        : 0.0;

                // Energy reachability check and battery deduction when energy simulation is enabled
                if (energyEnabled) {
                    NodeCapabilityCondition cap = workerCapabilities.get(workerId);
                    if (cap == null) {
                        cap = resolveParticipantCapability(worker);
                    }
                    if (cap != null) {
                        if (cap.isDepleted() || !cap.canReach(travelDist)) {
                            energyDepletionCount++;
                            continue;
                        }
                        double consumed = cap.energyRequired(travelDist);
                        NodeCapabilityCondition updatedCap = cap.consumeEnergy(travelDist);
                        workerCapabilities.put(workerId, updatedCap);
                        totalEnergyConsumed += consumed;
                        if (!cap.isDepleted() && updatedCap.isDepleted()) {
                            energyDepletionCount++;
                        }
                    }
                }

                // True-coordinate physical feasibility check when Geo-DP privacy perturbation is enabled
                boolean physicallyFeasible = true;
                if (privacyEnabled && currentPos != null && taskLocation != null) {
                    physicallyFeasible = travelDist <= task.getSpec().getRadius() + FEASIBILITY_TOL;
                }

                if (currentPos != null && taskLocation != null) {
                    totalTravelDistance += travelDist;
                    if (physicallyFeasible) {
                        workerPositions.put(workerId, taskLocation);
                    }
                }

                totalCost += resolveParticipantBidCost(worker);

                Integer prevCount = workerWorkloads.get(workerId);
                workerWorkloads.put(workerId, Integer.valueOf(prevCount == null ? 1 : prevCount.intValue() + 1));

                boolean succeeded;
                if (!physicallyFeasible) {
                    succeeded = false;
                } else if (config.isEnableReliabilitySimulation()) {
                    double workerRel = resolveParticipantReliability(worker);
                    succeeded = reliabilityRng.nextDouble() < workerRel;
                } else {
                    succeeded = true;
                }
                if (succeeded) {
                    successfulWorkers.add(worker);
                }
            }

            boolean taskCompleted = dependenciesSatisfied && !successfulWorkers.isEmpty();
            if (taskCompleted) {
                completedTasks++;
                evaluateTaskTruthIfEnabled(task, successfulWorkers, slot);
            }
            return taskCompleted;
        }

        private void evaluateTaskTruthIfEnabled(SimTask task, List<Participant> successfulWorkers, int slot) {
            if (!config.isEnableNoiseInjection()) {
                return;
            }
            Double trueValue = task.getSpec().getTrueValue();
            if (trueValue == null || successfulWorkers.isEmpty()) {
                return;
            }
            long timestamp = (slot + 1L) * 1000L;
            List<TaskSubmission> submissions = new ArrayList<>(successfulWorkers.size());
            for (Participant worker : successfulWorkers) {
                String workerId = resolveParticipantId(worker);
                double reading = trueValue.doubleValue() + noiseRng.nextGaussian() * config.getNoiseStdDev();
                if (maliciousWorkerIds.contains(workerId)) {
                    double sign = noiseRng.nextBoolean() ? 1.0 : -1.0;
                    reading += sign * config.getMaliciousBias()
                            + noiseRng.nextGaussian() * config.getNoiseStdDev() * 2.0;
                }
                submissions.add(TaskSubmission.numeric(task.getId(), workerId, reading, timestamp));
            }
            Double estimated = truthEvaluationAdapter.evaluateTruth(task.getId(), submissions);
            if (estimated != null && Double.isFinite(estimated.doubleValue())) {
                truthAbsErrorSum += Math.abs(estimated.doubleValue() - trueValue.doubleValue());
                truthEvaluatedCount++;
            }
        }

        SimulationResult toResult(String algoName, String paperVenue, int totalTasks, double runtimeMillis) {
            double assignmentRate = totalTasks == 0 ? 0.0 : ((double) assignedTasks / (double) totalTasks);
            double completionRate = totalTasks == 0 ? 0.0 : ((double) completedTasks / (double) totalTasks);
            double avgTravelDistance = assignedTasks == 0 ? 0.0 : (totalTravelDistance / (double) assignedTasks);

            int[] workloads = new int[workerWorkloads.size()];
            int idx = 0;
            for (Integer count : workerWorkloads.values()) {
                workloads[idx++] = count.intValue();
            }
            double workloadStdDev = computeStdDev(workloads);
            double workloadGini = computeGini(workloads);
            Double truthMae = truthEvaluatedCount == 0
                    ? null
                    : Double.valueOf(truthAbsErrorSum / (double) truthEvaluatedCount);

            Double meanPerturbationDist = (!privacyEnabled || perturbationCount == 0)
                    ? null
                    : Double.valueOf(perturbationDistanceSum / (double) perturbationCount);
            Double energyConsumedOut = energyEnabled ? Double.valueOf(totalEnergyConsumed) : null;
            Integer energyDepletionOut = energyEnabled ? Integer.valueOf(energyDepletionCount) : null;

            Double avgWorkerUtilOut = null;
            Double platformUtilOut = null;
            Double budgetUtilOut = null;
            Double irSatRateOut = null;
            Double maxRegretOut = null;
            if (incentiveEvaluatedTasks > 0) {
                double avgWU = incentiveTotalWinners == 0
                        ? 0.0
                        : (incentiveTotalWorkerUtility / (double) incentiveTotalWinners);
                double budgetUtil = incentiveFiniteBudgetSum > 0.0
                        ? (incentiveFinitePaymentSum / incentiveFiniteBudgetSum)
                        : 0.0;
                double irRate = incentiveTotalWinners == 0
                        ? 1.0
                        : (incentiveIrWeightedSum / (double) incentiveTotalWinners);
                avgWorkerUtilOut = Double.valueOf(avgWU);
                platformUtilOut = Double.valueOf(incentiveTotalPlatformUtility);
                budgetUtilOut = Double.valueOf(budgetUtil);
                irSatRateOut = Double.valueOf(irRate);
                maxRegretOut = Double.valueOf(incentiveMaxRegret);
            }

            return new SimulationResult(
                    algoName,
                    paperVenue,
                    totalTasks,
                    assignedTasks,
                    completedTasks,
                    assignmentRate,
                    completionRate,
                    totalTravelDistance,
                    avgTravelDistance,
                    totalCost,
                    runtimeMillis,
                    workloadStdDev,
                    workloadGini,
                    truthMae,
                    meanPerturbationDist,
                    energyConsumedOut,
                    energyDepletionOut,
                    avgWorkerUtilOut,
                    platformUtilOut,
                    budgetUtilOut,
                    irSatRateOut,
                    maxRegretOut
            );
        }
    }
}
