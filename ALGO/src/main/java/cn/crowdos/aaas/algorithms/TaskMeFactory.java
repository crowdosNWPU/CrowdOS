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

/**
 * TaskMe Multi-Task Allocation ({@code TaskMe}).
 *
 * <p>Modeled on Liu et al. (ACM UbiComp 2016): overrides both {@link #getParticipantSelectionAlgo()}
 * (ranking and filtering eligible participants by spatial proximity, reliability/quality, and cost)
 * and {@link #getTaskAssignmentAlgo()} with dual allocation modes:</p>
 * <ul>
 *   <li>{@link Mode#FPMT} (Few-Participants-Multi-Tasks): intentional movement minimizing total
 *       incremental tour detour across a compact set of active mobile workers.</li>
 *   <li>{@link Mode#MPMT} (Multi-Participants-Multi-Tasks): opportunistic low-overhead allocation
 *       distributing tasks across proximate participants to minimize per-worker travel burden.</li>
 * </ul>
 */
@PaperReference(
        title = "TaskMe: Multi-Task Allocation in Mobile Crowd Sensing",
        authors = "Yan Liu, Bin Guo, Yang Wang, Wenle Wu, Zhiwen Yu, Daqing Zhang",
        venue = "ACM UbiComp",
        year = 2016,
        category = "Multi-Task Allocation",
        summary = "Dual-mode multi-task allocation supporting intentional minimum-detour movement (FPMT) and opportunistic low-overhead participation (MPMT), with dedicated participant selection and task assignment."
)
public class TaskMeFactory extends AlgoFactoryAdapter {

    /**
     * TaskMe allocation operating mode.
     */
    public enum Mode {
        /** Few-Participants-Multi-Tasks: intentional movement minimizing total tour detour. */
        FPMT,
        /** Multi-Participants-Multi-Tasks: opportunistic low-overhead allocation across proximate users. */
        MPMT
    }

    private static final double FPMT_ACTIVATION_OVERHEAD = 0.5;
    private static final double MPMT_LOAD_PENALTY = 8.0;

    private volatile Mode mode;
    private final int maxCandidatesPerTask;
    private final int maxTasksPerWorker;
    private final double mpmtDetourLimit;

    public TaskMeFactory(SystemResourceCollection resourceCollection) {
        this(resourceCollection, Mode.FPMT, 0, 0, Double.POSITIVE_INFINITY);
    }

    public TaskMeFactory(SystemResourceCollection resourceCollection, Mode mode) {
        this(resourceCollection, mode, 0, 0, Double.POSITIVE_INFINITY);
    }

    public TaskMeFactory(
            SystemResourceCollection resourceCollection,
            Mode mode,
            int maxCandidatesPerTask,
            int maxTasksPerWorker,
            double mpmtDetourLimit) {
        super(resourceCollection);
        if (mode == null) {
            throw new IllegalArgumentException("TaskMe mode must not be null");
        }
        if (maxCandidatesPerTask < 0) {
            throw new IllegalArgumentException("maxCandidatesPerTask must be >= 0 (0 = unlimited)");
        }
        if (maxTasksPerWorker < 0) {
            throw new IllegalArgumentException("maxTasksPerWorker must be >= 0 (0 = adaptive)");
        }
        if (Double.isNaN(mpmtDetourLimit) || mpmtDetourLimit <= 0.0) {
            throw new IllegalArgumentException("mpmtDetourLimit must be > 0");
        }
        this.mode = mode;
        this.maxCandidatesPerTask = maxCandidatesPerTask;
        this.maxTasksPerWorker = maxTasksPerWorker;
        this.mpmtDetourLimit = mpmtDetourLimit;
    }

    public Mode getMode() {
        return mode;
    }

    public void setMode(Mode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("TaskMe mode must not be null");
        }
        this.mode = mode;
    }

    /**
     * Ranks and filters eligible available participants for each task by spatial proximity,
     * reliability quality, and bid cost efficiency.
     *
     * @return TaskMe participant selection algorithm
     */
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
                List<Participant> eligible = new ArrayList<>();
                for (Participant p : available) {
                    if (task.canAssignTo(p)) {
                        eligible.add(p);
                    }
                }
                if (eligible.isEmpty()) {
                    return Collections.emptyList();
                }

                final Map<Participant, Double> scores = new IdentityHashMap<>();
                for (Participant p : eligible) {
                    scores.put(p, Double.valueOf(computeSelectionFitness(p, taskLoc)));
                }

                Collections.sort(eligible, new Comparator<Participant>() {
                    @Override
                    public int compare(Participant a, Participant b) {
                        return Double.compare(scores.get(b).doubleValue(), scores.get(a).doubleValue());
                    }
                });

                if (maxCandidatesPerTask > 0 && eligible.size() > maxCandidatesPerTask) {
                    return new ArrayList<>(eligible.subList(0, maxCandidatesPerTask));
                }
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

    /**
     * Assigns tasks according to the active {@link Mode} ({@link Mode#FPMT} or {@link Mode#MPMT}),
     * backed by {@link #getParticipantSelectionAlgo()}.
     *
     * @return TaskMe task assignment algorithm
     */
    @Override
    public TaskAssignmentAlgo getTaskAssignmentAlgo() {
        final ParticipantSelectionAlgo selectionAlgo = getParticipantSelectionAlgo();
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
                List<List<Participant>> candidatesPerTask = selectionAlgo.getCandidates(tasks);
                if (mode == Mode.MPMT) {
                    return assignMpmt(tasks, candidatesPerTask);
                }
                return assignFpmt(tasks, candidatesPerTask);
            }
        };
    }

    private List<List<Participant>> assignFpmt(
            List<Task> tasks,
            List<List<Participant>> candidatesPerTask) {
        int taskNum = tasks.size();
        Coordinate[] taskLocs = new Coordinate[taskNum];
        Map<Participant, Integer> workerIndexMap = new IdentityHashMap<>();
        List<Participant> distinctWorkers = new ArrayList<>();

        for (int t = 0; t < taskNum; t++) {
            taskLocs[t] = AlgorithmSupport.extractTaskLocation(tasks.get(t));
            for (Participant p : candidatesPerTask.get(t)) {
                if (!workerIndexMap.containsKey(p)) {
                    workerIndexMap.put(p, Integer.valueOf(distinctWorkers.size()));
                    distinctWorkers.add(p);
                }
            }
        }
        int workerNum = distinctWorkers.size();
        if (workerNum == 0) {
            return AlgorithmSupport.emptyScheme(taskNum);
        }

        Coordinate[] workerLocs = new Coordinate[workerNum];
        double[] workerCosts = new double[workerNum];
        for (int w = 0; w < workerNum; w++) {
            workerLocs[w] = AlgorithmSupport.extractCoordinate(distinctWorkers.get(w));
            workerCosts[w] = AlgorithmSupport.extractWorkerCost(distinctWorkers.get(w), 0.0);
        }

        int capacity = maxTasksPerWorker > 0
                ? maxTasksPerWorker
                : Math.max(2, taskNum);

        List<List<Integer>> workerTours = new ArrayList<>(workerNum);
        for (int w = 0; w < workerNum; w++) {
            workerTours.add(new ArrayList<Integer>());
        }
        int[] taskOwner = new int[taskNum];
        for (int t = 0; t < taskNum; t++) {
            taskOwner[t] = -1;
        }

        while (true) {
            int bestTask = -1;
            int bestWorker = -1;
            int bestPos = 0;
            double bestIncrementalCost = Double.POSITIVE_INFINITY;

            for (int t = 0; t < taskNum; t++) {
                if (taskOwner[t] != -1) {
                    continue;
                }
                List<Participant> candidates = candidatesPerTask.get(t);
                for (Participant candidate : candidates) {
                    int w = workerIndexMap.get(candidate).intValue();
                    List<Integer> tour = workerTours.get(w);
                    if (tour.size() >= capacity) {
                        continue;
                    }
                    double activation = tour.isEmpty() ? FPMT_ACTIVATION_OVERHEAD : 0.0;
                    double baseLen = tourLength(workerLocs[w], tour, taskLocs);

                    for (int pos = 0; pos <= tour.size(); pos++) {
                        tour.add(pos, Integer.valueOf(t));
                        double detour = tourLength(workerLocs[w], tour, taskLocs) - baseLen;
                        tour.remove(pos);

                        double totalDelta = detour + activation + 0.05 * workerCosts[w];
                        if (totalDelta < bestIncrementalCost - 1e-12) {
                            bestIncrementalCost = totalDelta;
                            bestTask = t;
                            bestWorker = w;
                            bestPos = pos;
                        }
                    }
                }
            }

            if (bestTask == -1 || bestWorker == -1) {
                break;
            }
            workerTours.get(bestWorker).add(bestPos, Integer.valueOf(bestTask));
            taskOwner[bestTask] = bestWorker;
        }

        List<List<Participant>> scheme = AlgorithmSupport.emptyScheme(taskNum);
        for (int t = 0; t < taskNum; t++) {
            if (taskOwner[t] >= 0) {
                scheme.get(t).add(distinctWorkers.get(taskOwner[t]));
            }
        }
        return scheme;
    }

    private List<List<Participant>> assignMpmt(
            List<Task> tasks,
            List<List<Participant>> candidatesPerTask) {
        int taskNum = tasks.size();
        List<Integer> taskOrder = new ArrayList<>(taskNum);
        for (int t = 0; t < taskNum; t++) {
            taskOrder.add(Integer.valueOf(t));
        }
        // Most-constrained tasks first to maximize overall task coverage
        Collections.sort(taskOrder, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                int cmp = Integer.compare(candidatesPerTask.get(a.intValue()).size(),
                        candidatesPerTask.get(b.intValue()).size());
                return cmp != 0 ? cmp : Integer.compare(a.intValue(), b.intValue());
            }
        });

        Map<Participant, Integer> loadMap = new IdentityHashMap<>();
        int cap = maxTasksPerWorker > 0 ? maxTasksPerWorker : Integer.MAX_VALUE;
        List<List<Participant>> scheme = AlgorithmSupport.emptyScheme(taskNum);

        for (Integer taskIdxObj : taskOrder) {
            int t = taskIdxObj.intValue();
            Task task = tasks.get(t);
            Coordinate taskLoc = AlgorithmSupport.extractTaskLocation(task);
            List<Participant> candidates = candidatesPerTask.get(t);
            if (candidates.isEmpty()) {
                continue;
            }

            Participant best = null;
            double bestOverhead = Double.POSITIVE_INFINITY;
            for (Participant candidate : candidates) {
                int load = loadMap.containsKey(candidate) ? loadMap.get(candidate).intValue() : 0;
                if (load >= cap) {
                    continue;
                }
                double dist = AlgorithmSupport.distance(AlgorithmSupport.extractCoordinate(candidate), taskLoc);
                if (Double.isFinite(mpmtDetourLimit) && dist > mpmtDetourLimit + 1e-12) {
                    continue;
                }
                double bid = AlgorithmSupport.extractWorkerCost(candidate, 0.0);
                double rel = AlgorithmSupport.extractWorkerReliability(candidate, 1.0);
                // Opportunistic low-overhead objective: favor minimal distance and low per-worker load
                double overhead = dist + MPMT_LOAD_PENALTY * load + 0.1 * bid - 0.5 * rel;
                if (overhead < bestOverhead - 1e-12) {
                    bestOverhead = overhead;
                    best = candidate;
                }
            }

            if (best != null) {
                scheme.get(t).add(best);
                int prev = loadMap.containsKey(best) ? loadMap.get(best).intValue() : 0;
                loadMap.put(best, Integer.valueOf(prev + 1));
            }
        }
        return scheme;
    }

    private static double computeSelectionFitness(Participant p, Coordinate taskLoc) {
        double dist = AlgorithmSupport.distance(AlgorithmSupport.extractCoordinate(p), taskLoc);
        double reliability = AlgorithmSupport.extractWorkerReliability(p, 1.0);
        double bid = AlgorithmSupport.extractWorkerCost(p, 0.0);
        return Math.max(0.05, reliability) / ((1.0 + dist) * (1.0 + 0.2 * bid));
    }

    private static double tourLength(Coordinate start, List<Integer> tour, Coordinate[] taskLocs) {
        if (tour.isEmpty()) {
            return 0.0;
        }
        double len = 0.0;
        Coordinate current = start;
        for (Integer idx : tour) {
            Coordinate next = taskLocs[idx.intValue()];
            if (current != null && next != null) {
                len += current.distanceTo(next);
            }
            if (next != null) {
                current = next;
            }
        }
        return len;
    }
}
