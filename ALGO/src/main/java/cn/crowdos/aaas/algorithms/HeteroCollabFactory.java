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
package cn.crowdos.aaas.algorithms;

import cn.crowdos.kernel.algorithms.AlgoFactoryAdapter;
import cn.crowdos.kernel.algorithms.ParticipantSelectionAlgo;
import cn.crowdos.kernel.algorithms.TaskAssignmentAlgo;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.HeterogeneousNodeConstraint;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.system.SystemResourceCollection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Human-Machine-Thing (HMT) Heterogeneous Collaborative Task Assignment ({@code HeteroCollab}).
 *
 * <p>Registered as a CrowdOS SPI extension algorithm (not an NWPU paper-reference entry).
 * Coordinates heterogeneous {@link NodeType#HUMAN}, {@link NodeType#UAV}, and
 * {@link NodeType#VEHICLE} nodes by enforcing {@link Task#canAssignTo(Participant)} together with
 * {@link NodeCapabilityCondition} battery depletion and travel-range reachability checks,
 * scoring candidates across travel time ({@code dist / speed}), battery safety margin
 * ({@code (battery - energyRequired) / 100}), sensing coverage, reliability, and cost, while
 * tracking cumulative energy depletion and balancing workload across multi-task batches.</p>
 *
 * <p>When participants do not carry an explicit {@link NodeCapabilityCondition} ability,
 * {@code HeteroCollab} degrades gracefully to {@link NodeCapabilityCondition#defaultFor(NodeType)}
 * with {@link NodeType#HUMAN} for scoring while preserving full compatibility with
 * homogeneous scenarios.</p>
 */
public class HeteroCollabFactory extends AlgoFactoryAdapter {

    private static final double DEFAULT_WORKLOAD_PENALTY = 0.35;
    private static final double RANGE_EPSILON = 1e-12;

    private final int maxTasksPerWorker;
    private final double workloadPenalty;

    public HeteroCollabFactory(SystemResourceCollection resourceCollection) {
        this(resourceCollection, 0, DEFAULT_WORKLOAD_PENALTY);
    }

    public HeteroCollabFactory(
            SystemResourceCollection resourceCollection,
            int maxTasksPerWorker,
            double workloadPenalty) {
        super(resourceCollection);
        if (maxTasksPerWorker < 0) {
            throw new IllegalArgumentException("maxTasksPerWorker must be >= 0 (0 = energy/load governed)");
        }
        if (Double.isNaN(workloadPenalty) || Double.isInfinite(workloadPenalty) || workloadPenalty < 0.0) {
            throw new IllegalArgumentException("workloadPenalty must be finite and >= 0, got: " + workloadPenalty);
        }
        this.maxTasksPerWorker = maxTasksPerWorker;
        this.workloadPenalty = workloadPenalty;
    }

    public int getMaxTasksPerWorker() {
        return maxTasksPerWorker;
    }

    public double getWorkloadPenalty() {
        return workloadPenalty;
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
                if (available.isEmpty()) {
                    return Collections.emptyList();
                }

                Coordinate taskLoc = AlgorithmSupport.extractTaskLocation(task);
                HeterogeneousNodeConstraint heteroConstraint = AlgorithmSupport.extractHeterogeneousConstraint(task);
                double taskBudget = AlgorithmSupport.extractBudgetLimit(task);

                List<Participant> eligible = new ArrayList<>();
                final Map<Participant, Double> scores = new IdentityHashMap<>();

                for (Participant p : available) {
                    if (!isEligibleForTask(task, p, taskLoc)) {
                        continue;
                    }
                    NodeCapabilityCondition explicitCap = AlgorithmSupport.extractNodeCapability(p);
                    NodeCapabilityCondition effectiveCap = (explicitCap != null)
                            ? explicitCap
                            : NodeCapabilityCondition.defaultFor(NodeType.HUMAN);
                    double dist = AlgorithmSupport.distance(AlgorithmSupport.extractCoordinate(p), taskLoc);
                    double score = computeCandidateScore(
                            p,
                            effectiveCap,
                            effectiveCap.getBatteryLevel(),
                            dist,
                            taskBudget,
                            heteroConstraint,
                            0
                    );
                    eligible.add(p);
                    scores.put(p, Double.valueOf(score));
                }

                Collections.sort(eligible, new Comparator<Participant>() {
                    @Override
                    public int compare(Participant a, Participant b) {
                        return Double.compare(scores.get(b).doubleValue(), scores.get(a).doubleValue());
                    }
                });
                return eligible;
            }

            @Override
            public List<List<Participant>> getCandidates(ArrayList<Task> tasks) {
                if (tasks == null || tasks.isEmpty()) {
                    return Collections.emptyList();
                }
                List<List<Participant>> result = new ArrayList<>(tasks.size());
                for (Task task : tasks) {
                    result.add(getCandidates(task));
                }
                return result;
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
                ArrayList<Task> single = new ArrayList<>(1);
                single.add(task);
                List<List<Participant>> scheme = getAssignmentScheme(single);
                return scheme.isEmpty() ? Collections.<Participant>emptyList() : scheme.get(0);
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
                return assignBatch(tasks, available);
            }
        };
    }

    private List<List<Participant>> assignBatch(List<Task> tasks, List<Participant> available) {
        int taskCount = tasks.size();
        final List<List<Participant>> initialEligible = new ArrayList<>(taskCount);
        final boolean[] restrictedHetero = new boolean[taskCount];

        for (int t = 0; t < taskCount; t++) {
            Task task = tasks.get(t);
            Coordinate taskLoc = AlgorithmSupport.extractTaskLocation(task);
            HeterogeneousNodeConstraint hc = AlgorithmSupport.extractHeterogeneousConstraint(task);
            restrictedHetero[t] = (hc != null && hc.isRestricted());
            List<Participant> eligible = new ArrayList<>();
            if (task != null) {
                for (Participant p : available) {
                    if (isEligibleForTask(task, p, taskLoc)) {
                        eligible.add(p);
                    }
                }
            }
            initialEligible.add(eligible);
        }

        // Most-constrained / specialized heterogeneous tasks first to maximize fleet coverage
        List<Integer> taskOrder = new ArrayList<>(taskCount);
        for (int t = 0; t < taskCount; t++) {
            taskOrder.add(Integer.valueOf(t));
        }
        Collections.sort(taskOrder, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                int ia = a.intValue();
                int ib = b.intValue();
                int cmp = Integer.compare(initialEligible.get(ia).size(), initialEligible.get(ib).size());
                if (cmp != 0) {
                    return cmp;
                }
                if (restrictedHetero[ia] != restrictedHetero[ib]) {
                    return restrictedHetero[ia] ? -1 : 1;
                }
                return Integer.compare(ia, ib);
            }
        });

        Map<Participant, Integer> loadMap = new IdentityHashMap<>();
        Map<Participant, NodeCapabilityCondition> liveCapabilities = new IdentityHashMap<>();
        Map<Participant, Coordinate> liveLocations = new IdentityHashMap<>();

        for (Participant p : available) {
            NodeCapabilityCondition cap = AlgorithmSupport.extractNodeCapability(p);
            if (cap != null) {
                liveCapabilities.put(p, cap);
            }
            Coordinate loc = AlgorithmSupport.extractCoordinate(p);
            if (loc != null) {
                liveLocations.put(p, loc);
            }
        }

        List<List<Participant>> scheme = AlgorithmSupport.emptyScheme(taskCount);

        for (Integer idxObj : taskOrder) {
            int t = idxObj.intValue();
            Task task = tasks.get(t);
            if (task == null) {
                continue;
            }
            List<Participant> candidates = initialEligible.get(t);
            if (candidates.isEmpty()) {
                continue;
            }

            Coordinate taskLoc = AlgorithmSupport.extractTaskLocation(task);
            HeterogeneousNodeConstraint hc = AlgorithmSupport.extractHeterogeneousConstraint(task);
            double taskBudget = AlgorithmSupport.extractBudgetLimit(task);

            Participant best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            double bestLegDist = 0.0;

            for (Participant p : candidates) {
                int currentLoad = loadMap.containsKey(p) ? loadMap.get(p).intValue() : 0;
                if (maxTasksPerWorker > 0 && currentLoad >= maxTasksPerWorker) {
                    continue;
                }

                NodeCapabilityCondition liveCap = liveCapabilities.get(p);
                Coordinate currentLoc = liveLocations.get(p);
                double legDist = AlgorithmSupport.distance(currentLoc, taskLoc);

                if (liveCap != null) {
                    if (liveCap.isDepleted() || !liveCap.canReach(legDist)) {
                        continue;
                    }
                    if (hc != null && !hc.satisfy(liveCap)) {
                        continue;
                    }
                }

                NodeCapabilityCondition effectiveCap = (liveCap != null)
                        ? liveCap
                        : NodeCapabilityCondition.defaultFor(NodeType.HUMAN);
                double score = computeCandidateScore(
                        p,
                        effectiveCap,
                        effectiveCap.getBatteryLevel(),
                        legDist,
                        taskBudget,
                        hc,
                        currentLoad
                );

                if (score > bestScore + RANGE_EPSILON) {
                    bestScore = score;
                    best = p;
                    bestLegDist = legDist;
                }
            }

            if (best != null) {
                scheme.get(t).add(best);
                int prevLoad = loadMap.containsKey(best) ? loadMap.get(best).intValue() : 0;
                loadMap.put(best, Integer.valueOf(prevLoad + 1));
                NodeCapabilityCondition liveCap = liveCapabilities.get(best);
                if (liveCap != null) {
                    liveCapabilities.put(best, liveCap.consumeEnergy(bestLegDist));
                }
                if (taskLoc != null) {
                    liveLocations.put(best, taskLoc);
                }
            }
        }

        return scheme;
    }

    private boolean isEligibleForTask(Task task, Participant participant, Coordinate taskLoc) {
        if (task == null || participant == null || !participant.available()) {
            return false;
        }
        if (!task.canAssignTo(participant)) {
            return false;
        }
        NodeCapabilityCondition cap = AlgorithmSupport.extractNodeCapability(participant);
        if (cap != null) {
            if (cap.isDepleted()) {
                return false;
            }
            double dist = AlgorithmSupport.distance(AlgorithmSupport.extractCoordinate(participant), taskLoc);
            if (!cap.canReach(dist)) {
                return false;
            }
        }
        return true;
    }

    private double computeCandidateScore(
            Participant participant,
            NodeCapabilityCondition cap,
            double remainingBattery,
            double distance,
            double taskBudget,
            HeterogeneousNodeConstraint heteroConstraint,
            int currentLoad) {
        double travelTime = distance / Math.max(1e-6, cap.getSpeed());
        double timeScore = 1.0 / (1.0 + travelTime);

        double energyRequired = cap.energyRequired(distance);
        double batterySafetyMargin = Math.max(0.0, (remainingBattery - energyRequired) / 100.0);

        double coverageScore = Math.min(1.0, cap.getSensingRadius() / 30.0);
        double sensingBonus = (distance <= cap.getSensingRadius() + RANGE_EPSILON) ? 0.15 : 0.0;
        if (heteroConstraint != null && heteroConstraint.getMinSensingRadius() > 0.0) {
            double ratio = Math.min(1.5, cap.getSensingRadius() / heteroConstraint.getMinSensingRadius());
            coverageScore = 0.5 * coverageScore + 0.5 * (ratio / 1.5);
        }

        double reliabilityScore = AlgorithmSupport.extractWorkerReliability(participant, 0.85);
        double cost = AlgorithmSupport.extractWorkerCost(participant, 0.0);
        double costScore;
        if (Double.isFinite(taskBudget) && taskBudget > 0.0) {
            costScore = Math.max(0.0, 1.0 - (cost / taskBudget));
        } else {
            costScore = 1.0 / (1.0 + 0.1 * cost);
        }

        double rawScore = 0.32 * timeScore
                + 0.25 * batterySafetyMargin
                + 0.18 * (coverageScore + sensingBonus)
                + 0.15 * reliabilityScore
                + 0.10 * costScore;

        return rawScore / (1.0 + workloadPenalty * (double) currentLoad);
    }
}
