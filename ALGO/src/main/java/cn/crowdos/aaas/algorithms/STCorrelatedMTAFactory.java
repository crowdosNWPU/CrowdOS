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
import cn.crowdos.kernel.algorithms.TaskAssignmentAlgo;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.system.SystemResourceCollection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Spatiotemporal Correlation-aware Heterogeneous Multi-Task Assignment ({@code STCorrelatedMTA}).
 *
 * <p>Implements a two-stage strategy modeled on Wang et al. (IEEE TMC 2019):
 * <ol>
 *   <li>Stage 1 computes pairwise task spatiotemporal correlation capturing shared travel
 *       and sensing synergy across proximate and skill-related tasks.</li>
 *   <li>Stage 2 greedily selects worker-task assignments maximizing marginal correlation-enhanced
 *       coverage quality per unit travel/bid cost under {@code BudgetConstraint}, worker
 *       {@code BudgetCondition}, and worker capacity {@code q}, followed by bounded local
 *       move/swap refinement.</li>
 * </ol></p>
 */
@PaperReference(
        title = "Heterogeneous Multi-Task Assignment in Mobile Crowdsensing Using Spatiotemporal Correlation",
        authors = "Liang Wang, Zhiwen Yu, Daqing Zhang, Bin Guo, Chi Harold Liu",
        venue = "IEEE TMC",
        year = 2019,
        category = "Multi-Task Assignment",
        summary = "Two-stage spatiotemporal correlation multi-task assignment combining task correlation modeling, budget/capacity-constrained quality-per-cost greedy selection, and local swap refinement."
)
public class STCorrelatedMTAFactory extends AlgoFactoryAdapter {

    private static final double CORRELATION_BONUS_WEIGHT = 0.5;
    private static final double COST_EPSILON = 1e-3;
    private static final int MAX_REFINEMENT_ROUNDS = 40;
    private static final double IMPROVE_TOL = 1e-9;

    private final int configuredCapacityQ;
    private final double globalBudgetCap;

    public STCorrelatedMTAFactory(SystemResourceCollection resourceCollection) {
        this(resourceCollection, 0, Double.POSITIVE_INFINITY);
    }

    public STCorrelatedMTAFactory(
            SystemResourceCollection resourceCollection,
            int maxTasksPerWorker,
            double globalBudgetCap) {
        super(resourceCollection);
        if (maxTasksPerWorker < 0) {
            throw new IllegalArgumentException("maxTasksPerWorker must be >= 0 (0 = adaptive)");
        }
        if (Double.isNaN(globalBudgetCap) || globalBudgetCap < 0.0) {
            throw new IllegalArgumentException("globalBudgetCap must be >= 0");
        }
        this.configuredCapacityQ = maxTasksPerWorker;
        this.globalBudgetCap = globalBudgetCap;
    }

    /**
     * Stage 1: Builds the symmetric {@code taskNum x taskNum} spatiotemporal correlation matrix
     * with entries in {@code [0, 1]}.
     *
     * @param tasks input tasks
     * @return correlation matrix
     */
    public double[][] computeCorrelationMatrix(List<Task> tasks) {
        int m = (tasks == null) ? 0 : tasks.size();
        double[][] corr = new double[m][m];
        if (m == 0) {
            return corr;
        }
        Coordinate[] locations = new Coordinate[m];
        List<Set<String>> taskSkills = new ArrayList<>(m);
        for (int i = 0; i < m; i++) {
            locations[i] = AlgorithmSupport.extractTaskLocation(tasks.get(i));
            taskSkills.add(AlgorithmSupport.extractRequiredSkills(tasks.get(i)));
        }

        double sumPosDist = 0.0;
        int posDistCount = 0;
        double[][] dist = new double[m][m];
        for (int i = 0; i < m; i++) {
            for (int j = i + 1; j < m; j++) {
                double d = AlgorithmSupport.distance(locations[i], locations[j]);
                dist[i][j] = d;
                dist[j][i] = d;
                if (d > 0.0) {
                    sumPosDist += d;
                    posDistCount++;
                }
            }
        }
        double spatialScale = (posDistCount > 0) ? (sumPosDist / posDistCount) : 1.0;
        if (spatialScale < 1e-6) {
            spatialScale = 1.0;
        }

        for (int i = 0; i < m; i++) {
            corr[i][i] = 1.0;
            for (int j = i + 1; j < m; j++) {
                double spatialCorr = Math.exp(-dist[i][j] / spatialScale);
                double skillCorr = jaccardSimilarity(taskSkills.get(i), taskSkills.get(j));
                double combined = 0.8 * spatialCorr + 0.2 * skillCorr;
                corr[i][j] = combined;
                corr[j][i] = combined;
            }
        }
        return corr;
    }

    private static double jaccardSimilarity(Set<String> a, Set<String> b) {
        if (a.isEmpty() && b.isEmpty()) {
            return 1.0;
        }
        if (a.isEmpty() || b.isEmpty()) {
            return 0.0;
        }
        int inter = 0;
        for (String skill : a) {
            if (b.contains(skill)) {
                inter++;
            }
        }
        int union = a.size() + b.size() - inter;
        return union > 0 ? ((double) inter / (double) union) : 0.0;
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

                // Stage 1: Correlation & task/worker feature extraction
                double[][] corr = computeCorrelationMatrix(tasks);
                double[] taskWeight = new double[taskNum];
                Coordinate[] taskLocs = new Coordinate[taskNum];
                double[] taskBudgets = new double[taskNum];
                for (int t = 0; t < taskNum; t++) {
                    Task task = tasks.get(t);
                    taskLocs[t] = AlgorithmSupport.extractTaskLocation(task);
                    taskBudgets[t] = AlgorithmSupport.extractBudgetLimit(task);
                    double sumCorr = 0.0;
                    for (int t2 = 0; t2 < taskNum; t2++) {
                        if (t2 != t) {
                            sumCorr += corr[t][t2];
                        }
                    }
                    taskWeight[t] = 1.0 + (taskNum > 1 ? (sumCorr / (taskNum - 1)) : 0.0);
                }

                Coordinate[] workerLocs = new Coordinate[workerNum];
                double[] workerBids = new double[workerNum];
                double[] workerRel = new double[workerNum];
                boolean[] workerHasBid = new boolean[workerNum];
                for (int w = 0; w < workerNum; w++) {
                    Participant p = workers.get(w);
                    workerLocs[w] = AlgorithmSupport.extractCoordinate(p);
                    workerHasBid[w] = AlgorithmSupport.hasWorkerCost(p);
                    workerBids[w] = AlgorithmSupport.extractWorkerCost(p, 0.0);
                    workerRel[w] = AlgorithmSupport.extractWorkerReliability(p, 1.0);
                }

                boolean[][] eligible = new boolean[workerNum][taskNum];
                Set<Class<? extends Constraint>> emptyIgnored = Collections.emptySet();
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
                        if (Double.isFinite(taskBudgets[t]) && workerBids[w] > taskBudgets[t] + 1e-12) {
                            continue;
                        }
                        eligible[w][t] = true;
                    }
                }

                int capacityQ = configuredCapacityQ > 0
                        ? configuredCapacityQ
                        : Math.max(2, (taskNum + workerNum - 1) / workerNum + 1);

                // Stage 2A: Greedy marginal correlation-aware quality-per-cost assignment
                List<List<Integer>> workerBundles = new ArrayList<>(workerNum);
                for (int w = 0; w < workerNum; w++) {
                    workerBundles.add(new ArrayList<Integer>());
                }
                int[] taskOwner = new int[taskNum];
                for (int t = 0; t < taskNum; t++) {
                    taskOwner[t] = -1;
                }
                double spentGlobalBudget = 0.0;

                while (true) {
                    int bestWorker = -1;
                    int bestTask = -1;
                    double bestScore = -1.0;

                    for (int t = 0; t < taskNum; t++) {
                        if (taskOwner[t] != -1) {
                            continue;
                        }
                        for (int w = 0; w < workerNum; w++) {
                            if (!eligible[w][t]) {
                                continue;
                            }
                            List<Integer> bundle = workerBundles.get(w);
                            if (bundle.size() >= capacityQ) {
                                continue;
                            }
                            if (Double.isFinite(globalBudgetCap)
                                    && spentGlobalBudget + workerBids[w] > globalBudgetCap + 1e-12) {
                                continue;
                            }

                            double maxBundleCorr = 0.0;
                            for (Integer prevTask : bundle) {
                                if (corr[t][prevTask] > maxBundleCorr) {
                                    maxBundleCorr = corr[t][prevTask];
                                }
                            }
                            double qualityGain = taskWeight[t]
                                    * (1.0 + CORRELATION_BONUS_WEIGHT * maxBundleCorr)
                                    * Math.max(0.1, workerRel[w]);

                            double marginalDist = computeInsertionDetour(workerLocs[w], bundle, t, taskLocs);
                            double bidCost = workerHasBid[w] ? workerBids[w] : 1.0;
                            double marginalCost = COST_EPSILON + bidCost + marginalDist;
                            double score = qualityGain / marginalCost;

                            if (score > bestScore + IMPROVE_TOL) {
                                bestScore = score;
                                bestWorker = w;
                                bestTask = t;
                            }
                        }
                    }

                    if (bestWorker == -1 || bestTask == -1) {
                        break;
                    }
                    insertAtBestPosition(workerLocs[bestWorker], workerBundles.get(bestWorker), bestTask, taskLocs);
                    taskOwner[bestTask] = bestWorker;
                    spentGlobalBudget += workerBids[bestWorker];
                }

                // Stage 2B: Bounded local move & pairwise swap refinement
                refineAssignments(
                        workerBundles, taskOwner, eligible, corr, taskWeight,
                        workerLocs, taskLocs, workerBids, workerHasBid, workerRel,
                        capacityQ, globalBudgetCap
                );

                List<List<Participant>> scheme = AlgorithmSupport.emptyScheme(taskNum);
                for (int t = 0; t < taskNum; t++) {
                    if (taskOwner[t] >= 0) {
                        scheme.get(t).add(workers.get(taskOwner[t]));
                    }
                }
                return scheme;
            }
        };
    }

    private void refineAssignments(
            List<List<Integer>> workerBundles,
            int[] taskOwner,
            boolean[][] eligible,
            double[][] corr,
            double[] taskWeight,
            Coordinate[] workerLocs,
            Coordinate[] taskLocs,
            double[] workerBids,
            boolean[] workerHasBid,
            double[] workerRel,
            int capacityQ,
            double budgetCap) {
        int workerNum = workerBundles.size();
        int taskNum = taskOwner.length;
        double currentObj = evaluateGlobalObjective(
                workerBundles, corr, taskWeight, workerLocs, taskLocs, workerBids, workerHasBid, workerRel
        );
        double currentSpent = computeTotalSpent(workerBundles, workerBids);

        for (int round = 0; round < MAX_REFINEMENT_ROUNDS; round++) {
            boolean improved = false;

            // 1. Single-task relocation move
            for (int t = 0; t < taskNum && !improved; t++) {
                int w1 = taskOwner[t];
                if (w1 < 0) {
                    continue;
                }
                for (int w2 = 0; w2 < workerNum; w2++) {
                    if (w2 == w1 || !eligible[w2][t] || workerBundles.get(w2).size() >= capacityQ) {
                        continue;
                    }
                    double newSpent = currentSpent - workerBids[w1] + workerBids[w2];
                    if (Double.isFinite(budgetCap) && newSpent > budgetCap + 1e-12) {
                        continue;
                    }

                    List<Integer> b1 = workerBundles.get(w1);
                    List<Integer> b2 = workerBundles.get(w2);
                    int oldPos = b1.indexOf(Integer.valueOf(t));
                    b1.remove(oldPos);
                    int insertedPos = insertAtBestPosition(workerLocs[w2], b2, t, taskLocs);

                    double candidateObj = evaluateGlobalObjective(
                            workerBundles, corr, taskWeight, workerLocs, taskLocs, workerBids, workerHasBid, workerRel
                    );
                    if (candidateObj > currentObj + IMPROVE_TOL) {
                        taskOwner[t] = w2;
                        currentObj = candidateObj;
                        currentSpent = newSpent;
                        improved = true;
                        break;
                    } else {
                        b2.remove(insertedPos);
                        b1.add(oldPos, Integer.valueOf(t));
                    }
                }
            }

            if (improved) {
                continue;
            }

            // 2. Pairwise task swap between two workers
            for (int t1 = 0; t1 < taskNum && !improved; t1++) {
                int w1 = taskOwner[t1];
                if (w1 < 0) {
                    continue;
                }
                for (int t2 = t1 + 1; t2 < taskNum; t2++) {
                    int w2 = taskOwner[t2];
                    if (w2 < 0 || w2 == w1) {
                        continue;
                    }
                    if (!eligible[w1][t2] || !eligible[w2][t1]) {
                        continue;
                    }
                    List<Integer> b1 = workerBundles.get(w1);
                    List<Integer> b2 = workerBundles.get(w2);
                    int pos1 = b1.indexOf(Integer.valueOf(t1));
                    int pos2 = b2.indexOf(Integer.valueOf(t2));
                    b1.remove(pos1);
                    b2.remove(pos2);
                    int ins1 = insertAtBestPosition(workerLocs[w1], b1, t2, taskLocs);
                    int ins2 = insertAtBestPosition(workerLocs[w2], b2, t1, taskLocs);

                    double candidateObj = evaluateGlobalObjective(
                            workerBundles, corr, taskWeight, workerLocs, taskLocs, workerBids, workerHasBid, workerRel
                    );
                    if (candidateObj > currentObj + IMPROVE_TOL) {
                        taskOwner[t1] = w2;
                        taskOwner[t2] = w1;
                        currentObj = candidateObj;
                        improved = true;
                        break;
                    } else {
                        b1.remove(ins1);
                        b2.remove(ins2);
                        b1.add(pos1, Integer.valueOf(t1));
                        b2.add(pos2, Integer.valueOf(t2));
                    }
                }
            }

            if (!improved) {
                break;
            }
        }
    }

    private double evaluateGlobalObjective(
            List<List<Integer>> workerBundles,
            double[][] corr,
            double[] taskWeight,
            Coordinate[] workerLocs,
            Coordinate[] taskLocs,
            double[] workerBids,
            boolean[] workerHasBid,
            double[] workerRel) {
        double totalQuality = 0.0;
        double totalCost = COST_EPSILON;
        for (int w = 0; w < workerBundles.size(); w++) {
            List<Integer> bundle = workerBundles.get(w);
            if (bundle.isEmpty()) {
                continue;
            }
            double rel = Math.max(0.1, workerRel[w]);
            for (int i = 0; i < bundle.size(); i++) {
                int t = bundle.get(i);
                double maxPeerCorr = 0.0;
                for (int j = 0; j < bundle.size(); j++) {
                    if (i != j && corr[t][bundle.get(j)] > maxPeerCorr) {
                        maxPeerCorr = corr[t][bundle.get(j)];
                    }
                }
                totalQuality += taskWeight[t] * (1.0 + CORRELATION_BONUS_WEIGHT * maxPeerCorr) * rel;
            }
            double tourDist = computeTourDistance(workerLocs[w], bundle, taskLocs);
            double bidSum = (workerHasBid[w] ? workerBids[w] : 1.0) * bundle.size();
            totalCost += tourDist + bidSum;
        }
        return totalQuality / totalCost;
    }

    private double computeTotalSpent(List<List<Integer>> workerBundles, double[] workerBids) {
        double spent = 0.0;
        for (int w = 0; w < workerBundles.size(); w++) {
            spent += workerBundles.get(w).size() * workerBids[w];
        }
        return spent;
    }

    private double computeTourDistance(Coordinate start, List<Integer> bundle, Coordinate[] taskLocs) {
        if (bundle.isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        Coordinate current = start;
        for (Integer taskIdx : bundle) {
            Coordinate next = taskLocs[taskIdx];
            if (current != null && next != null) {
                total += current.distanceTo(next);
            }
            if (next != null) {
                current = next;
            }
        }
        return total;
    }

    private double computeInsertionDetour(Coordinate start, List<Integer> bundle, int taskIdx, Coordinate[] taskLocs) {
        double base = computeTourDistance(start, bundle, taskLocs);
        double bestDelta = Double.POSITIVE_INFINITY;
        for (int pos = 0; pos <= bundle.size(); pos++) {
            bundle.add(pos, Integer.valueOf(taskIdx));
            double delta = computeTourDistance(start, bundle, taskLocs) - base;
            bundle.remove(pos);
            if (delta < bestDelta) {
                bestDelta = delta;
            }
        }
        return Math.max(0.0, bestDelta);
    }

    private int insertAtBestPosition(Coordinate start, List<Integer> bundle, int taskIdx, Coordinate[] taskLocs) {
        int bestPos = bundle.size();
        double bestLen = Double.POSITIVE_INFINITY;
        for (int pos = 0; pos <= bundle.size(); pos++) {
            bundle.add(pos, Integer.valueOf(taskIdx));
            double len = computeTourDistance(start, bundle, taskLocs);
            bundle.remove(pos);
            if (len < bestLen) {
                bestLen = len;
                bestPos = pos;
            }
        }
        bundle.add(bestPos, Integer.valueOf(taskIdx));
        return bestPos;
    }
}
