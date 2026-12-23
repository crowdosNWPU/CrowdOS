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
package cn.crowdos.aaas.algorithms;

import cn.crowdos.kernel.algorithms.AlgoFactoryAdapter;
import cn.crowdos.kernel.algorithms.PaperReference;
import cn.crowdos.kernel.algorithms.ParticipantSelectionAlgo;
import cn.crowdos.kernel.algorithms.TaskAssignmentAlgo;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.ReliabilityThresholdConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.system.SystemResourceCollection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Robust Redundant Task Assignment ({@code RobustTA}).
 *
 * <p>Modeled on Wang et al. (IEEE TMC 2023): accounts for uncertain participant completion
 * via {@code ReliabilityCondition} ({@code r_w in [0, 1]}) and task
 * {@link ReliabilityThresholdConstraint} (default threshold {@code 0.9}). Because joint
 * completion probability {@code R(S) = 1 - prod_{w in S}(1 - r_w)} is monotone submodular,
 * iteratively recruits redundant backup workers maximizing marginal joint-success gain per
 * travel/execution cost until {@code R(S) >= theta_t} or eligible candidates are exhausted.</p>
 */
@PaperReference(
        title = "Towards Robust Task Assignment in Mobile Crowdsensing Systems",
        authors = "Liang Wang, Zhiwen Yu, Kaishun Wu, Dingqi Yang, En Wang, Tian Wang, Yihan Mei, Bin Guo",
        venue = "IEEE TMC",
        year = 2023,
        category = "Robust Task Assignment",
        summary = "Submodular redundant task assignment that recruits backup workers by marginal joint-success reliability gain per travel/execution cost until 1 - prod(1 - r_w) >= theta_t."
)
public class RobustTAFactory extends AlgoFactoryAdapter {

    public static final double DEFAULT_RELIABILITY_THRESHOLD = 0.9;
    public static final double DEFAULT_WORKER_RELIABILITY = 0.8;
    private static final double BASE_COST_FLOOR = 1.0;
    private static final double LOAD_PENALTY = 0.05;
    private static final double TOLERANCE = 1e-12;

    private static final Set<Class<? extends Constraint>> IGNORED_FOR_REDUNDANCY =
            Collections.unmodifiableSet(new HashSet<Class<? extends Constraint>>(
                    Arrays.<Class<? extends Constraint>>asList(
                            ReliabilityThresholdConstraint.class,
                            BudgetConstraint.class
                    )
            ));

    private final double defaultThreshold;

    public RobustTAFactory(SystemResourceCollection resourceCollection) {
        this(resourceCollection, DEFAULT_RELIABILITY_THRESHOLD);
    }

    public RobustTAFactory(SystemResourceCollection resourceCollection, double defaultThreshold) {
        super(resourceCollection);
        if (Double.isNaN(defaultThreshold) || defaultThreshold < 0.0 || defaultThreshold > 1.0) {
            throw new IllegalArgumentException("defaultThreshold must be within [0.0, 1.0]");
        }
        this.defaultThreshold = defaultThreshold;
    }

    /**
     * Computes joint completion reliability {@code 1 - prod(1 - r_w)} for a team of participants.
     *
     * @param participants assigned participants
     * @return joint success probability in {@code [0.0, 1.0]}
     */
    public static double jointReliability(Collection<Participant> participants) {
        if (participants == null || participants.isEmpty()) {
            return 0.0;
        }
        double failureProb = 1.0;
        for (Participant p : participants) {
            double r = AlgorithmSupport.extractWorkerReliability(p, DEFAULT_WORKER_RELIABILITY);
            failureProb *= (1.0 - r);
        }
        return 1.0 - failureProb;
    }

    /**
     * Computes joint completion reliability {@code 1 - prod(1 - r_i)} for raw reliability values.
     *
     * @param reliabilities individual completion probabilities in {@code [0, 1]}
     * @return joint success probability in {@code [0, 1]}
     */
    public static double jointReliability(double... reliabilities) {
        if (reliabilities == null || reliabilities.length == 0) {
            return 0.0;
        }
        double failureProb = 1.0;
        for (double r : reliabilities) {
            double clamped = Math.max(0.0, Math.min(1.0, r));
            failureProb *= (1.0 - clamped);
        }
        return 1.0 - failureProb;
    }

    @Override
    public ParticipantSelectionAlgo getParticipantSelectionAlgo() {
        return new ParticipantSelectionAlgo() {
            @Override
            public List<Participant> getCandidates(Task task) {
                if (task == null) {
                    return Collections.emptyList();
                }
                List<Participant> available = AlgorithmSupport.getAvailableParticipants(resourceCollection);
                Coordinate taskLoc = AlgorithmSupport.extractTaskLocation(task);
                double budgetLimit = AlgorithmSupport.extractBudgetLimit(task);

                List<Participant> eligible = new ArrayList<>();
                for (Participant p : available) {
                    if (!AlgorithmSupport.satisfiesConstraintsIgnoring(task, p, IGNORED_FOR_REDUNDANCY)) {
                        continue;
                    }
                    double r = AlgorithmSupport.extractWorkerReliability(p, DEFAULT_WORKER_RELIABILITY);
                    if (r <= 0.0) {
                        continue;
                    }
                    double bid = AlgorithmSupport.extractWorkerCost(p, 0.0);
                    if (Double.isFinite(budgetLimit) && bid > budgetLimit + TOLERANCE) {
                        continue;
                    }
                    eligible.add(p);
                }

                Collections.sort(eligible, new Comparator<Participant>() {
                    @Override
                    public int compare(Participant a, Participant b) {
                        double scoreA = AlgorithmSupport.extractWorkerReliability(a, DEFAULT_WORKER_RELIABILITY)
                                / travelAndBidCost(a, taskLoc, 0);
                        double scoreB = AlgorithmSupport.extractWorkerReliability(b, DEFAULT_WORKER_RELIABILITY)
                                / travelAndBidCost(b, taskLoc, 0);
                        return Double.compare(scoreB, scoreA);
                    }
                });
                return eligible;
            }
        };
    }

    @Override
    public TaskAssignmentAlgo getTaskAssignmentAlgo() {
        return new TaskAssignmentAlgo() {
            @Override
            public List<Participant> getAssignmentScheme(Task task) {
                if (task == null) {
                    return Collections.emptyList();
                }
                List<Participant> available = AlgorithmSupport.getAvailableParticipants(resourceCollection);
                Map<Participant, Integer> loadMap = new IdentityHashMap<>();
                return selectRobustTeam(task, available, loadMap);
            }

            @Override
            public List<List<Participant>> getAssignmentScheme(ArrayList<Task> tasks) {
                if (tasks == null || tasks.isEmpty()) {
                    return Collections.emptyList();
                }
                List<Participant> available = AlgorithmSupport.getAvailableParticipants(resourceCollection);
                if (available.isEmpty()) {
                    return AlgorithmSupport.emptyScheme(tasks.size());
                }
                Map<Participant, Integer> loadMap = new IdentityHashMap<>();
                List<List<Participant>> scheme = new ArrayList<>(tasks.size());
                for (Task task : tasks) {
                    List<Participant> team = selectRobustTeam(task, available, loadMap);
                    for (Participant p : team) {
                        Integer prev = loadMap.get(p);
                        loadMap.put(p, Integer.valueOf(prev == null ? 1 : prev.intValue() + 1));
                    }
                    scheme.add(team);
                }
                return scheme;
            }
        };
    }

    private List<Participant> selectRobustTeam(
            Task task,
            List<Participant> available,
            Map<Participant, Integer> loadMap) {
        if (task == null || available.isEmpty()) {
            return Collections.emptyList();
        }
        double targetThreshold = AlgorithmSupport.extractReliabilityThreshold(task, defaultThreshold);
        double budgetLimit = AlgorithmSupport.extractBudgetLimit(task);
        Coordinate taskLoc = AlgorithmSupport.extractTaskLocation(task);

        List<Participant> candidates = new ArrayList<>();
        for (Participant p : available) {
            if (!AlgorithmSupport.satisfiesConstraintsIgnoring(task, p, IGNORED_FOR_REDUNDANCY)) {
                continue;
            }
            double r = AlgorithmSupport.extractWorkerReliability(p, DEFAULT_WORKER_RELIABILITY);
            if (r > 0.0) {
                candidates.add(p);
            }
        }
        if (candidates.isEmpty()) {
            return Collections.emptyList();
        }

        List<Participant> selected = new ArrayList<>();
        Set<Participant> used = Collections.newSetFromMap(new IdentityHashMap<Participant, Boolean>());
        double failureProb = 1.0;
        double spentBudget = 0.0;

        while (true) {
            double jointSuccess = 1.0 - failureProb;
            if (!selected.isEmpty() && jointSuccess >= targetThreshold - TOLERANCE) {
                break;
            }
            if (targetThreshold <= 0.0 && !selected.isEmpty()) {
                break;
            }

            Participant bestWorker = null;
            double bestRatio = -1.0;
            double bestRel = 0.0;

            for (Participant candidate : candidates) {
                if (used.contains(candidate)) {
                    continue;
                }
                double bid = AlgorithmSupport.extractWorkerCost(candidate, 0.0);
                if (Double.isFinite(budgetLimit) && spentBudget + bid > budgetLimit + TOLERANCE) {
                    continue;
                }
                double rel = AlgorithmSupport.extractWorkerReliability(candidate, DEFAULT_WORKER_RELIABILITY);
                double marginalGain = failureProb * rel;
                if (marginalGain <= 0.0) {
                    continue;
                }
                Integer load = loadMap.get(candidate);
                double cost = travelAndBidCost(candidate, taskLoc, load == null ? 0 : load.intValue());
                double ratio = marginalGain / cost;

                if (ratio > bestRatio + TOLERANCE
                        || (Math.abs(ratio - bestRatio) <= TOLERANCE && rel > bestRel)) {
                    bestRatio = ratio;
                    bestRel = rel;
                    bestWorker = candidate;
                }
            }

            if (bestWorker == null) {
                break;
            }
            selected.add(bestWorker);
            used.add(bestWorker);
            failureProb *= (1.0 - bestRel);
            spentBudget += AlgorithmSupport.extractWorkerCost(bestWorker, 0.0);
        }

        return selected;
    }

    private static double travelAndBidCost(Participant p, Coordinate taskLoc, int currentLoad) {
        double dist = AlgorithmSupport.distance(AlgorithmSupport.extractCoordinate(p), taskLoc);
        double bid = AlgorithmSupport.extractWorkerCost(p, 0.0);
        return BASE_COST_FLOOR + dist + bid + LOAD_PENALTY * currentLoad;
    }
}
