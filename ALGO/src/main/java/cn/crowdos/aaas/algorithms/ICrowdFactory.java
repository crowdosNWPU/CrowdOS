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
import cn.crowdos.kernel.algorithms.PaperReference;
import cn.crowdos.kernel.algorithms.ParticipantSelectionAlgo;
import cn.crowdos.kernel.algorithms.TaskAssignmentAlgo;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.system.SystemResourceCollection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Near-Optimal Piggyback Crowdsensing Task Allocation ({@code iCrowd}).
 *
 * <p>Modeled on Xiong et al. (IEEE TMC 2016): maximizes k-depth probabilistic coverage quality
 * under per-task and global budget constraints as well as worker capacity {@code q}:
 * <ol>
 *   <li>Models worker-task piggyback coverage probability
 *       {@code p(w, t) = clamp(reliability_w * exp(-d(w, t) / scale), 0.05, 0.99)}.</li>
 *   <li>Maintains each task's joint probabilistic coverage
 *       {@code C_t = 1 - prod_{w in S_t}(1 - p(w, t))} with depth bound {@code |S_t| <= kDepth}.</li>
 *   <li>Runs submodular marginal-gain-per-cost greedy selection maximizing
 *       {@code deltaC(w, t) / (cost + eps)} and compares the resulting total coverage against
 *       the best single-task feasible allocation (preserving the {@code 1 - 1/sqrt(e)} budgeted
 *       submodular maximization structure), returning whichever yields higher total k-depth
 *       coverage quality.</li>
 * </ol></p>
 */
@PaperReference(
        title = "iCrowd: Near-Optimal Task Allocation for Piggyback Crowdsensing",
        authors = "Haoyi Xiong, Daqing Zhang, Guanling Chen, Leye Wang, Vincent Gauthier, Laura E. Barnes",
        venue = "IEEE TMC",
        year = 2016,
        category = "Piggyback Crowdsensing",
        summary = "Near-optimal k-depth probabilistic coverage task allocation for Piggyback Crowdsensing under budget and worker capacity constraints, combining submodular marginal-gain-per-cost greedy selection with single-task best-allocation comparison."
)
public class ICrowdFactory extends AlgoFactoryAdapter {

    public static final int DEFAULT_K_DEPTH = 2;
    public static final double MIN_COVERAGE_PROB = 0.05;
    public static final double MAX_COVERAGE_PROB = 0.99;
    private static final double COST_EPSILON = 1e-3;
    private static final double MIN_SCALE = 1e-6;
    private static final double TOLERANCE = 1e-12;

    private final int kDepth;
    private final int configuredCapacityQ;
    private final double globalBudgetCap;
    private final double configuredScale;

    public ICrowdFactory(SystemResourceCollection resourceCollection) {
        this(resourceCollection, DEFAULT_K_DEPTH, 0, Double.POSITIVE_INFINITY, 0.0);
    }

    public ICrowdFactory(SystemResourceCollection resourceCollection, int kDepth) {
        this(resourceCollection, kDepth, 0, Double.POSITIVE_INFINITY, 0.0);
    }

    public ICrowdFactory(
            SystemResourceCollection resourceCollection,
            int kDepth,
            int maxTasksPerWorker,
            double globalBudgetCap) {
        this(resourceCollection, kDepth, maxTasksPerWorker, globalBudgetCap, 0.0);
    }

    public ICrowdFactory(
            SystemResourceCollection resourceCollection,
            int kDepth,
            int maxTasksPerWorker,
            double globalBudgetCap,
            double spatialScale) {
        super(resourceCollection);
        if (kDepth < 1) {
            throw new IllegalArgumentException("kDepth must be >= 1");
        }
        if (maxTasksPerWorker < 0) {
            throw new IllegalArgumentException("maxTasksPerWorker must be >= 0 (0 = adaptive)");
        }
        if (Double.isNaN(globalBudgetCap) || globalBudgetCap < 0.0) {
            throw new IllegalArgumentException("globalBudgetCap must be >= 0");
        }
        if (Double.isNaN(spatialScale) || Double.isInfinite(spatialScale) || spatialScale < 0.0) {
            throw new IllegalArgumentException("spatialScale must be finite and >= 0 (0 = adaptive)");
        }
        this.kDepth = kDepth;
        this.configuredCapacityQ = maxTasksPerWorker;
        this.globalBudgetCap = globalBudgetCap;
        this.configuredScale = spatialScale;
    }

    public int getKDepth() {
        return kDepth;
    }

    public int getConfiguredCapacityQ() {
        return configuredCapacityQ;
    }

    public double getGlobalBudgetCap() {
        return globalBudgetCap;
    }

    public double getConfiguredScale() {
        return configuredScale;
    }

    /**
     * Computes piggyback coverage probability {@code clamp(reliability * exp(-distance / scale), 0.05, 0.99)}.
     *
     * @param reliability worker reliability in {@code [0, 1]}
     * @param distance    spatial distance between worker and task
     * @param scale       positive spatial decay scale
     * @return clamped coverage probability in {@code [0.05, 0.99]}
     */
    public static double computeCoverageProbability(double reliability, double distance, double scale) {
        double rel = sanitizeReliability(reliability);
        double dist = (Double.isFinite(distance) && distance >= 0.0) ? distance : 0.0;
        double safeScale = (Double.isFinite(scale) && scale >= MIN_SCALE) ? scale : 1.0;
        double raw = rel * Math.exp(-dist / safeScale);
        if (!Double.isFinite(raw)) {
            return MIN_COVERAGE_PROB;
        }
        return Math.max(MIN_COVERAGE_PROB, Math.min(MAX_COVERAGE_PROB, raw));
    }

    /**
     * Computes joint probabilistic coverage {@code 1 - prod(1 - p_i)} for a set of coverage probabilities.
     *
     * @param coverageProbs per-worker coverage probabilities
     * @return joint coverage probability in {@code [0.0, 1.0]}
     */
    public static double jointCoverage(double... coverageProbs) {
        if (coverageProbs == null || coverageProbs.length == 0) {
            return 0.0;
        }
        double uncovered = 1.0;
        for (double p : coverageProbs) {
            double clamped = Double.isFinite(p) ? Math.max(0.0, Math.min(1.0, p)) : 0.0;
            uncovered *= (1.0 - clamped);
        }
        return 1.0 - uncovered;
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
                double taskBudget = sanitizeBudget(AlgorithmSupport.extractBudgetLimit(task));
                Set<Class<? extends Constraint>> emptyIgnored = Collections.emptySet();

                List<Participant> eligible = new ArrayList<>();
                double sumPosDist = 0.0;
                int posDistCount = 0;
                for (Participant p : available) {
                    if (!AlgorithmSupport.satisfiesConstraintsIgnoring(task, p, emptyIgnored)) {
                        continue;
                    }
                    double bid = sanitizeCost(AlgorithmSupport.extractWorkerCost(p, 0.0));
                    if (Double.isFinite(taskBudget) && bid > taskBudget + TOLERANCE) {
                        continue;
                    }
                    eligible.add(p);
                    double dist = safeFiniteDistance(AlgorithmSupport.extractCoordinate(p), taskLoc);
                    if (dist > 0.0) {
                        sumPosDist += dist;
                        posDistCount++;
                    }
                }
                if (eligible.isEmpty()) {
                    return Collections.emptyList();
                }

                double scale = configuredScale > 0.0
                        ? Math.max(MIN_SCALE, configuredScale)
                        : (posDistCount > 0 ? Math.max(MIN_SCALE, sumPosDist / posDistCount) : 1.0);

                final Map<Participant, Double> scores = new IdentityHashMap<>();
                for (Participant p : eligible) {
                    double rel = sanitizeReliability(AlgorithmSupport.extractWorkerReliability(p, 1.0));
                    double dist = safeFiniteDistance(AlgorithmSupport.extractCoordinate(p), taskLoc);
                    double prob = computeCoverageProbability(rel, dist, scale);
                    double cost = AlgorithmSupport.hasWorkerCost(p)
                            ? sanitizeCost(AlgorithmSupport.extractWorkerCost(p, 0.0))
                            : 1.0;
                    scores.put(p, Double.valueOf(prob / (cost + COST_EPSILON)));
                }

                Collections.sort(eligible, new Comparator<Participant>() {
                    @Override
                    public int compare(Participant a, Participant b) {
                        return Double.compare(scores.get(b).doubleValue(), scores.get(a).doubleValue());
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
                int taskNum = tasks.size();
                List<Participant> workers = AlgorithmSupport.getAvailableParticipants(resourceCollection);
                int workerNum = workers.size();
                if (workerNum == 0) {
                    return AlgorithmSupport.emptyScheme(taskNum);
                }

                Coordinate[] taskLocs = new Coordinate[taskNum];
                double[] taskBudgets = new double[taskNum];
                for (int t = 0; t < taskNum; t++) {
                    Task task = tasks.get(t);
                    taskLocs[t] = AlgorithmSupport.extractTaskLocation(task);
                    taskBudgets[t] = sanitizeBudget(AlgorithmSupport.extractBudgetLimit(task));
                }

                Coordinate[] workerLocs = new Coordinate[workerNum];
                double[] workerBids = new double[workerNum];
                boolean[] workerHasBid = new boolean[workerNum];
                double[] workerRel = new double[workerNum];
                for (int w = 0; w < workerNum; w++) {
                    Participant p = workers.get(w);
                    workerLocs[w] = AlgorithmSupport.extractCoordinate(p);
                    workerHasBid[w] = AlgorithmSupport.hasWorkerCost(p);
                    workerBids[w] = sanitizeCost(AlgorithmSupport.extractWorkerCost(p, 0.0));
                    workerRel[w] = sanitizeReliability(AlgorithmSupport.extractWorkerReliability(p, 1.0));
                }

                boolean[][] eligible = new boolean[workerNum][taskNum];
                double[][] distances = new double[workerNum][taskNum];
                Set<Class<? extends Constraint>> emptyIgnored = Collections.emptySet();
                double sumPosDist = 0.0;
                int posDistCount = 0;

                for (int w = 0; w < workerNum; w++) {
                    Participant p = workers.get(w);
                    for (int t = 0; t < taskNum; t++) {
                        Task task = tasks.get(t);
                        if (task == null) {
                            continue;
                        }
                        if (!AlgorithmSupport.satisfiesConstraintsIgnoring(task, p, emptyIgnored)) {
                            continue;
                        }
                        if (Double.isFinite(taskBudgets[t]) && workerBids[w] > taskBudgets[t] + TOLERANCE) {
                            continue;
                        }
                        eligible[w][t] = true;
                        double d = safeFiniteDistance(workerLocs[w], taskLocs[t]);
                        distances[w][t] = d;
                        if (d > 0.0) {
                            sumPosDist += d;
                            posDistCount++;
                        }
                    }
                }

                double scale = resolveScale(sumPosDist, posDistCount);
                double[][] prob = new double[workerNum][taskNum];
                for (int w = 0; w < workerNum; w++) {
                    for (int t = 0; t < taskNum; t++) {
                        if (eligible[w][t]) {
                            prob[w][t] = computeCoverageProbability(workerRel[w], distances[w][t], scale);
                        }
                    }
                }

                long neededSlots = (long) kDepth * (long) taskNum;
                long adaptiveCap = Math.max(2L, (neededSlots + workerNum - 1L) / workerNum + 1L);
                int capacityQ = configuredCapacityQ > 0
                        ? configuredCapacityQ
                        : (int) Math.min(Integer.MAX_VALUE, adaptiveCap);

                // Candidate 1: Budgeted submodular marginal-gain-per-cost greedy selection
                List<List<Integer>> greedyIndices = runGreedyRatioSelection(
                        taskNum, workerNum, eligible, prob, distances,
                        taskBudgets, workerBids, workerHasBid, capacityQ
                );
                double greedyQuality = evaluateTotalCoverage(greedyIndices, prob);

                // Candidate 2: Best single-task feasible allocation (preserves 1 - 1/sqrt(e) structure)
                SingleTaskCandidate bestSingle = findBestSingleTaskAllocation(
                        taskNum, workerNum, eligible, prob, distances,
                        taskBudgets, workerBids, capacityQ
                );

                List<List<Participant>> scheme = AlgorithmSupport.emptyScheme(taskNum);
                if (bestSingle != null && bestSingle.coverage > greedyQuality + TOLERANCE) {
                    List<Participant> singleTeam = scheme.get(bestSingle.taskIndex);
                    for (Integer wIdx : bestSingle.workerIndices) {
                        singleTeam.add(workers.get(wIdx.intValue()));
                    }
                } else {
                    for (int t = 0; t < taskNum; t++) {
                        List<Participant> team = scheme.get(t);
                        for (Integer wIdx : greedyIndices.get(t)) {
                            team.add(workers.get(wIdx.intValue()));
                        }
                    }
                }
                return scheme;
            }
        };
    }

    private List<List<Integer>> runGreedyRatioSelection(
            int taskNum,
            int workerNum,
            boolean[][] eligible,
            double[][] prob,
            double[][] distances,
            double[] taskBudgets,
            double[] workerBids,
            boolean[] workerHasBid,
            int capacityQ) {
        List<List<Integer>> assignments = new ArrayList<>(taskNum);
        double[] uncoveredProb = new double[taskNum];
        for (int t = 0; t < taskNum; t++) {
            assignments.add(new ArrayList<Integer>(kDepth));
            uncoveredProb[t] = 1.0;
        }
        boolean[][] assigned = new boolean[workerNum][taskNum];
        int[] workerLoads = new int[workerNum];
        double[] taskSpent = new double[taskNum];
        double globalSpent = 0.0;

        while (true) {
            int bestTask = -1;
            int bestWorker = -1;
            double bestRatio = -1.0;
            double bestGain = -1.0;
            double bestDist = Double.POSITIVE_INFINITY;

            for (int t = 0; t < taskNum; t++) {
                if (assignments.get(t).size() >= kDepth) {
                    continue;
                }
                for (int w = 0; w < workerNum; w++) {
                    if (!eligible[w][t] || assigned[w][t] || workerLoads[w] >= capacityQ) {
                        continue;
                    }
                    double bid = workerBids[w];
                    if (Double.isFinite(taskBudgets[t]) && taskSpent[t] + bid > taskBudgets[t] + TOLERANCE) {
                        continue;
                    }
                    if (Double.isFinite(globalBudgetCap) && globalSpent + bid > globalBudgetCap + TOLERANCE) {
                        continue;
                    }

                    double deltaC = uncoveredProb[t] * prob[w][t];
                    if (!Double.isFinite(deltaC) || deltaC <= TOLERANCE) {
                        continue;
                    }
                    double effectiveCost = workerHasBid[w] ? bid : 1.0;
                    double ratio = deltaC / (effectiveCost + COST_EPSILON);
                    if (!Double.isFinite(ratio)) {
                        continue;
                    }
                    double dist = distances[w][t];
                    boolean better = ratio > bestRatio + TOLERANCE
                            || (Math.abs(ratio - bestRatio) <= TOLERANCE
                            && (deltaC > bestGain + TOLERANCE
                            || (Math.abs(deltaC - bestGain) <= TOLERANCE && dist < bestDist - TOLERANCE)));
                    if (better) {
                        bestRatio = ratio;
                        bestGain = deltaC;
                        bestDist = dist;
                        bestTask = t;
                        bestWorker = w;
                    }
                }
            }

            if (bestTask == -1 || bestWorker == -1) {
                break;
            }

            assigned[bestWorker][bestTask] = true;
            assignments.get(bestTask).add(Integer.valueOf(bestWorker));
            workerLoads[bestWorker]++;
            uncoveredProb[bestTask] *= (1.0 - prob[bestWorker][bestTask]);
            taskSpent[bestTask] += workerBids[bestWorker];
            globalSpent += workerBids[bestWorker];
        }

        return assignments;
    }

    private SingleTaskCandidate findBestSingleTaskAllocation(
            int taskNum,
            int workerNum,
            boolean[][] eligible,
            double[][] prob,
            double[][] distances,
            double[] taskBudgets,
            double[] workerBids,
            int capacityQ) {
        if (capacityQ < 1) {
            return null;
        }
        SingleTaskCandidate overallBest = null;

        for (int t = 0; t < taskNum; t++) {
            double effectiveBudget = Math.min(taskBudgets[t], globalBudgetCap);
            List<Integer> feasible = new ArrayList<>();
            for (int w = 0; w < workerNum; w++) {
                if (!eligible[w][t]) {
                    continue;
                }
                if (Double.isFinite(effectiveBudget) && workerBids[w] > effectiveBudget + TOLERANCE) {
                    continue;
                }
                feasible.add(Integer.valueOf(w));
            }
            if (feasible.isEmpty()) {
                continue;
            }

            final int taskIdx = t;
            Collections.sort(feasible, new Comparator<Integer>() {
                @Override
                public int compare(Integer a, Integer b) {
                    int cmp = Double.compare(prob[b.intValue()][taskIdx], prob[a.intValue()][taskIdx]);
                    if (cmp != 0) {
                        return cmp;
                    }
                    cmp = Double.compare(workerBids[a.intValue()], workerBids[b.intValue()]);
                    if (cmp != 0) {
                        return cmp;
                    }
                    return Double.compare(distances[a.intValue()][taskIdx], distances[b.intValue()][taskIdx]);
                }
            });

            // 1. Greedy pure-gain team for this single task (highest p(w, t) first within budget & kDepth)
            SingleTaskCandidate gainTeam = buildSingleTaskTeam(t, feasible, prob, workerBids, effectiveBudget);
            if (gainTeam != null && (overallBest == null || gainTeam.coverage > overallBest.coverage + TOLERANCE)) {
                overallBest = gainTeam;
            }

            // 2. Also check cheapest-first team in case two moderate-cost workers out-cover one expensive worker
            if (kDepth >= 2 && feasible.size() >= 2 && Double.isFinite(effectiveBudget)) {
                List<Integer> byCostEfficiency = new ArrayList<>(feasible);
                Collections.sort(byCostEfficiency, new Comparator<Integer>() {
                    @Override
                    public int compare(Integer a, Integer b) {
                        double ra = prob[a.intValue()][taskIdx] / (workerBids[a.intValue()] + COST_EPSILON);
                        double rb = prob[b.intValue()][taskIdx] / (workerBids[b.intValue()] + COST_EPSILON);
                        int cmp = Double.compare(rb, ra);
                        if (cmp != 0) {
                            return cmp;
                        }
                        return Double.compare(prob[b.intValue()][taskIdx], prob[a.intValue()][taskIdx]);
                    }
                });
                SingleTaskCandidate ratioTeam = buildSingleTaskTeam(
                        t, byCostEfficiency, prob, workerBids, effectiveBudget
                );
                if (ratioTeam != null && (overallBest == null || ratioTeam.coverage > overallBest.coverage + TOLERANCE)) {
                    overallBest = ratioTeam;
                }
            }
        }

        return overallBest;
    }

    private SingleTaskCandidate buildSingleTaskTeam(
            int taskIndex,
            List<Integer> orderedCandidates,
            double[][] prob,
            double[] workerBids,
            double effectiveBudget) {
        List<Integer> chosen = new ArrayList<>(Math.min(kDepth, orderedCandidates.size()));
        double spent = 0.0;
        double uncovered = 1.0;
        for (Integer wObj : orderedCandidates) {
            if (chosen.size() >= kDepth) {
                break;
            }
            int w = wObj.intValue();
            if (Double.isFinite(effectiveBudget) && spent + workerBids[w] > effectiveBudget + TOLERANCE) {
                continue;
            }
            chosen.add(wObj);
            spent += workerBids[w];
            uncovered *= (1.0 - prob[w][taskIndex]);
        }
        if (chosen.isEmpty()) {
            return null;
        }
        return new SingleTaskCandidate(taskIndex, chosen, 1.0 - uncovered);
    }

    private static double evaluateTotalCoverage(List<List<Integer>> assignments, double[][] prob) {
        double total = 0.0;
        for (int t = 0; t < assignments.size(); t++) {
            List<Integer> team = assignments.get(t);
            if (team.isEmpty()) {
                continue;
            }
            double uncovered = 1.0;
            for (Integer wObj : team) {
                uncovered *= (1.0 - prob[wObj.intValue()][t]);
            }
            total += (1.0 - uncovered);
        }
        return total;
    }

    private double resolveScale(double sumPosDist, int posDistCount) {
        if (configuredScale > 0.0) {
            return Math.max(MIN_SCALE, configuredScale);
        }
        if (posDistCount == 0) {
            return 1.0;
        }
        double meanDist = sumPosDist / posDistCount;
        return (Double.isFinite(meanDist) && meanDist >= MIN_SCALE) ? meanDist : 1.0;
    }

    private static boolean isValidCoordinate(Coordinate c) {
        return c != null
                && Double.isFinite(c.getLongitude())
                && Double.isFinite(c.getLatitude());
    }

    private static double safeFiniteDistance(Coordinate a, Coordinate b) {
        if (!isValidCoordinate(a) || !isValidCoordinate(b)) {
            return 0.0;
        }
        double d = a.distanceTo(b);
        return (Double.isFinite(d) && d >= 0.0) ? d : 0.0;
    }

    private static double sanitizeBudget(double raw) {
        return Double.isNaN(raw) ? Double.POSITIVE_INFINITY : raw;
    }

    private static double sanitizeCost(double raw) {
        return (Double.isFinite(raw) && raw >= 0.0) ? raw : 0.0;
    }

    private static double sanitizeReliability(double raw) {
        if (!Double.isFinite(raw)) {
            return 1.0;
        }
        return Math.max(0.0, Math.min(1.0, raw));
    }

    private static final class SingleTaskCandidate {
        final int taskIndex;
        final List<Integer> workerIndices;
        final double coverage;

        SingleTaskCandidate(int taskIndex, List<Integer> workerIndices, double coverage) {
            this.taskIndex = taskIndex;
            this.workerIndices = workerIndices;
            this.coverage = coverage;
        }
    }
}
