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
import cn.crowdos.kernel.constraint.DependenceConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.system.SystemResourceCollection;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

/**
 * Compact Scheduling for Task Graph Oriented Mobile Crowdsourcing ({@code CompactDAG}).
 *
 * <p>Based on Wang et al. (IEEE TMC 2022):
 * <ol>
 *   <li>Extracts inter-task dependencies from {@link DependenceConstraint} into a directed task graph
 *       (gracefully breaking any cycles or handling independent tasks without infinite loops).</li>
 *   <li>Computes topological layers and upward/critical-path priorities (longest downstream chain).</li>
 *   <li>Schedules tasks in topological critical-path order, compactly clustering chained dependent
 *       tasks onto the same or spatially proximate workers to minimize makespan and inter-worker
 *       handoff overhead while exploiting parallelism across independent branches.</li>
 * </ol></p>
 */
@PaperReference(
        title = "Compact Scheduling for Task Graph Oriented Mobile Crowdsourcing",
        authors = "Liang Wang, Zhiwen Yu, Qi Han, Dingqi Yang, Shirui Pan, Yuan Yao, Daqing Zhang",
        venue = "IEEE TMC",
        year = 2022,
        category = "DAG Scheduling",
        summary = "Builds task dependency DAGs from DependenceConstraint, computes topological layers and critical-path priority, and clusters chained dependent tasks onto spatially proximate workers to minimize makespan and handoff overhead."
)
public class CompactDAGFactory extends AlgoFactoryAdapter {

    private static final double DEFAULT_HANDOFF_PENALTY = 3.0;
    private static final double UNIT_EXECUTION_TIME = 1.0;
    private static final Set<Class<? extends Constraint>> IGNORED_CONSTRAINTS =
            Collections.<Class<? extends Constraint>>singleton(DependenceConstraint.class);

    private final double handoffPenalty;

    public CompactDAGFactory(SystemResourceCollection resourceCollection) {
        this(resourceCollection, DEFAULT_HANDOFF_PENALTY);
    }

    public CompactDAGFactory(SystemResourceCollection resourceCollection, double handoffPenalty) {
        super(resourceCollection);
        if (Double.isNaN(handoffPenalty) || handoffPenalty < 0.0) {
            throw new IllegalArgumentException("handoffPenalty must be >= 0");
        }
        this.handoffPenalty = handoffPenalty;
    }

    /**
     * Immutable analysis summary of a task dependency DAG.
     */
    public static final class DagAnalysis {
        private final List<Integer> executionOrder;
        private final int[] layers;
        private final int[] criticalPathLengths;
        private final List<Set<Integer>> predecessors;
        private final List<Set<Integer>> successors;
        private final boolean cycleDetected;

        DagAnalysis(
                List<Integer> executionOrder,
                int[] layers,
                int[] criticalPathLengths,
                List<Set<Integer>> predecessors,
                List<Set<Integer>> successors,
                boolean cycleDetected) {
            this.executionOrder = Collections.unmodifiableList(executionOrder);
            this.layers = layers;
            this.criticalPathLengths = criticalPathLengths;
            this.predecessors = predecessors;
            this.successors = successors;
            this.cycleDetected = cycleDetected;
        }

        public List<Integer> getExecutionOrder() {
            return executionOrder;
        }

        public int[] getLayers() {
            return layers.clone();
        }

        public int[] getCriticalPathLengths() {
            return criticalPathLengths.clone();
        }

        public boolean isCycleDetected() {
            return cycleDetected;
        }

        public Set<Integer> getPredecessors(int taskIndex) {
            return Collections.unmodifiableSet(predecessors.get(taskIndex));
        }

        public Set<Integer> getSuccessors(int taskIndex) {
            return Collections.unmodifiableSet(successors.get(taskIndex));
        }
    }

    /**
     * Parses {@link DependenceConstraint} edges among {@code tasks} into a DAG, computes topological
     * layers and critical-path lengths, and returns a deterministic cycle-safe execution ordering.
     *
     * @param tasks batch of tasks to analyze
     * @return DAG analysis result
     */
    public DagAnalysis analyzeDag(List<Task> tasks) {
        int n = (tasks == null) ? 0 : tasks.size();
        List<Set<Integer>> preds = new ArrayList<>(n);
        List<Set<Integer>> succs = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            preds.add(new LinkedHashSet<Integer>());
            succs.add(new LinkedHashSet<Integer>());
        }
        if (n == 0) {
            return new DagAnalysis(
                    Collections.<Integer>emptyList(), new int[0], new int[0], preds, succs, false
            );
        }

        IdentityHashMap<Task, Integer> identityIndex = new IdentityHashMap<>();
        Map<Task, Integer> equalsIndex = new LinkedHashMap<>();
        for (int i = 0; i < n; i++) {
            Task t = tasks.get(i);
            if (t != null) {
                identityIndex.put(t, Integer.valueOf(i));
                if (!equalsIndex.containsKey(t)) {
                    equalsIndex.put(t, Integer.valueOf(i));
                }
            }
        }

        int[] inDegree = new int[n];
        for (int v = 0; v < n; v++) {
            Task task = tasks.get(v);
            if (task == null) {
                continue;
            }
            for (Task dep : AlgorithmSupport.extractDependencies(task)) {
                Integer u = identityIndex.get(dep);
                if (u == null) {
                    u = equalsIndex.get(dep);
                }
                if (u != null && u.intValue() != v) {
                    if (preds.get(v).add(u)) {
                        succs.get(u.intValue()).add(Integer.valueOf(v));
                        inDegree[v]++;
                    }
                }
            }
        }

        // Cycle-safe Kahn topological layering
        int[] layers = new int[n];
        boolean[] visited = new boolean[n];
        List<Integer> topoOrder = new ArrayList<>(n);
        Queue<Integer> ready = new ArrayDeque<>();
        for (int i = 0; i < n; i++) {
            if (inDegree[i] == 0) {
                ready.add(Integer.valueOf(i));
                layers[i] = 0;
            }
        }

        boolean cycleDetected = false;
        while (topoOrder.size() < n) {
            if (ready.isEmpty()) {
                // Break cycle deterministically by picking unvisited node with smallest remaining in-degree
                cycleDetected = true;
                int pick = -1;
                int minDeg = Integer.MAX_VALUE;
                for (int i = 0; i < n; i++) {
                    if (!visited[i] && inDegree[i] < minDeg) {
                        minDeg = inDegree[i];
                        pick = i;
                    }
                }
                int maxVisitedLayer = -1;
                for (Integer p : preds.get(pick)) {
                    if (visited[p.intValue()] && layers[p.intValue()] > maxVisitedLayer) {
                        maxVisitedLayer = layers[p.intValue()];
                    }
                }
                layers[pick] = maxVisitedLayer + 1;
                ready.add(Integer.valueOf(pick));
            }

            int u = ready.poll().intValue();
            if (visited[u]) {
                continue;
            }
            visited[u] = true;
            topoOrder.add(Integer.valueOf(u));

            for (Integer vObj : succs.get(u)) {
                int v = vObj.intValue();
                if (visited[v]) {
                    continue;
                }
                if (layers[u] + 1 > layers[v]) {
                    layers[v] = layers[u] + 1;
                }
                inDegree[v]--;
                if (inDegree[v] <= 0) {
                    ready.add(vObj);
                }
            }
        }

        // Compute critical-path bottom-level lengths along forward topological edges
        int[] topoRank = new int[n];
        for (int rank = 0; rank < n; rank++) {
            topoRank[topoOrder.get(rank).intValue()] = rank;
        }
        int[] criticalPath = new int[n];
        for (int rank = n - 1; rank >= 0; rank--) {
            int u = topoOrder.get(rank).intValue();
            int maxChild = 0;
            for (Integer vObj : succs.get(u)) {
                int v = vObj.intValue();
                if (topoRank[v] > topoRank[u] && criticalPath[v] > maxChild) {
                    maxChild = criticalPath[v];
                }
            }
            criticalPath[u] = 1 + maxChild;
        }

        // Order by topological layer ascending, then critical-path length descending, then original index
        List<Integer> prioritizedOrder = new ArrayList<>(topoOrder);
        Collections.sort(prioritizedOrder, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                int cmp = Integer.compare(layers[a.intValue()], layers[b.intValue()]);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(criticalPath[b.intValue()], criticalPath[a.intValue()]);
                if (cmp != 0) {
                    return cmp;
                }
                return Integer.compare(a.intValue(), b.intValue());
            }
        });

        return new DagAnalysis(prioritizedOrder, layers, criticalPath, preds, succs, cycleDetected);
    }

    /**
     * Convenience helper returning the tasks ordered in topological critical-path execution order.
     *
     * @param tasks input tasks
     * @return ordered list of tasks
     */
    public List<Task> computeTopologicalOrder(List<Task> tasks) {
        if (tasks == null || tasks.isEmpty()) {
            return Collections.emptyList();
        }
        DagAnalysis analysis = analyzeDag(tasks);
        List<Task> ordered = new ArrayList<>(tasks.size());
        for (Integer idx : analysis.getExecutionOrder()) {
            ordered.add(tasks.get(idx.intValue()));
        }
        return ordered;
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

                DagAnalysis dag = analyzeDag(tasks);

                Coordinate[] workerCurrLoc = new Coordinate[workerNum];
                double[] workerAvailTime = new double[workerNum];
                double[] workerCost = new double[workerNum];
                int[] workerLoad = new int[workerNum];
                for (int w = 0; w < workerNum; w++) {
                    Participant p = workers.get(w);
                    workerCurrLoc[w] = AlgorithmSupport.extractCoordinate(p);
                    workerAvailTime[w] = 0.0;
                    workerCost[w] = AlgorithmSupport.extractWorkerCost(p, 0.0);
                }

                Coordinate[] taskLocs = new Coordinate[taskNum];
                for (int t = 0; t < taskNum; t++) {
                    taskLocs[t] = AlgorithmSupport.extractTaskLocation(tasks.get(t));
                }

                int[] assignedWorker = new int[taskNum];
                double[] taskFinishTime = new double[taskNum];
                for (int t = 0; t < taskNum; t++) {
                    assignedWorker[t] = -1;
                }

                for (Integer taskIdxObj : dag.getExecutionOrder()) {
                    int t = taskIdxObj.intValue();
                    Task task = tasks.get(t);
                    if (task == null) {
                        continue;
                    }

                    double earliestReady = 0.0;
                    Set<Integer> predWorkers = new HashSet<>();
                    for (Integer predObj : dag.getPredecessors(t)) {
                        int pred = predObj.intValue();
                        if (assignedWorker[pred] >= 0) {
                            predWorkers.add(Integer.valueOf(assignedWorker[pred]));
                            if (taskFinishTime[pred] > earliestReady) {
                                earliestReady = taskFinishTime[pred];
                            }
                        }
                    }

                    int bestW = -1;
                    double bestScore = Double.POSITIVE_INFINITY;
                    double bestEft = 0.0;

                    for (int w = 0; w < workerNum; w++) {
                        Participant candidate = workers.get(w);
                        if (!AlgorithmSupport.satisfiesConstraintsIgnoring(task, candidate, IGNORED_CONSTRAINTS)) {
                            continue;
                        }

                        double travel = AlgorithmSupport.distance(workerCurrLoc[w], taskLocs[t]);
                        double handoff = 0.0;
                        if (!predWorkers.isEmpty() && !predWorkers.contains(Integer.valueOf(w))) {
                            handoff = handoffPenalty;
                        }

                        double startTime = Math.max(workerAvailTime[w] + travel, earliestReady + handoff);
                        double eft = startTime + UNIT_EXECUTION_TIME;
                        double score = eft + 0.05 * workerCost[w] + 0.02 * workerLoad[w];

                        if (score < bestScore - 1e-12) {
                            bestScore = score;
                            bestW = w;
                            bestEft = eft;
                        }
                    }

                    if (bestW >= 0) {
                        assignedWorker[t] = bestW;
                        taskFinishTime[t] = bestEft;
                        workerAvailTime[bestW] = bestEft;
                        workerLoad[bestW]++;
                        if (taskLocs[t] != null) {
                            workerCurrLoc[bestW] = taskLocs[t];
                        }
                    }
                }

                List<List<Participant>> scheme = AlgorithmSupport.emptyScheme(taskNum);
                for (int t = 0; t < taskNum; t++) {
                    if (assignedWorker[t] >= 0) {
                        scheme.get(t).add(workers.get(assignedWorker[t]));
                    }
                }
                return scheme;
            }
        };
    }
}
