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
 * Compressive Crowdsensing Quality-Guaranteed Online Task Allocation ({@code CCS_TA}).
 *
 * <p>Modeled on Wang et al. (ACM UbiComp 2015): exploits spatial correlation across sensing
 * sub-areas to prioritize spatially informative tasks under budget and capacity constraints:
 * <ol>
 *   <li>Computes a radial spatial correlation kernel
 *       {@code K(i, j) = exp(-d(i, j)^2 / (2 * sigma^2))} over task locations.</li>
 *   <li>Maintains each unselected task's residual spatial uncertainty
 *       {@code u_i = 1 - max_{s in selected} K(i, s)} ({@code 1.0} initially).</li>
 *   <li>Iteratively selects the feasible {@code (task, worker)} pair maximizing
 *       {@code (u_i + 0.15) * reliability / (cost + eps)} under {@code POIConstraint},
 *       {@code BudgetConstraint}, {@code SkillSetConstraint},
 *       {@code ReliabilityThresholdConstraint}, worker capacity {@code q}, and global
 *       budget cap.</li>
 * </ol></p>
 */
@PaperReference(
        title = "CCS-TA: Quality-Guaranteed Online Task Allocation in Compressive Crowdsensing",
        authors = "Leye Wang, Daqing Zhang, Animesh Pathak, Chao Chen, Haoyi Xiong, Dingqi Yang, Yasha Wang",
        venue = "ACM UbiComp",
        year = 2015,
        category = "Compressive Crowdsensing",
        summary = "Compressive crowdsensing task allocation computing a radial spatial correlation kernel over task locations and iteratively selecting budget- and constraint-feasible assignments maximizing residual spatial uncertainty and reliability per unit cost."
)
public class CCS_TAFactory extends AlgoFactoryAdapter {

    public static final double RESIDUAL_UNCERTAINTY_FLOOR = 0.15;
    private static final double COST_EPSILON = 1e-3;
    private static final double TRAVEL_COST_WEIGHT = 0.25;
    private static final double MIN_SIGMA = 1e-6;
    private static final double TOLERANCE = 1e-12;

    private final int configuredCapacityQ;
    private final double globalBudgetCap;
    private final double configuredSigma;

    public CCS_TAFactory(SystemResourceCollection resourceCollection) {
        this(resourceCollection, 0, Double.POSITIVE_INFINITY, 0.0);
    }

    public CCS_TAFactory(
            SystemResourceCollection resourceCollection,
            int maxTasksPerWorker,
            double globalBudgetCap) {
        this(resourceCollection, maxTasksPerWorker, globalBudgetCap, 0.0);
    }

    public CCS_TAFactory(
            SystemResourceCollection resourceCollection,
            int maxTasksPerWorker,
            double globalBudgetCap,
            double spatialBandwidthSigma) {
        super(resourceCollection);
        if (maxTasksPerWorker < 0) {
            throw new IllegalArgumentException("maxTasksPerWorker must be >= 0 (0 = adaptive)");
        }
        if (Double.isNaN(globalBudgetCap) || globalBudgetCap < 0.0) {
            throw new IllegalArgumentException("globalBudgetCap must be >= 0");
        }
        if (Double.isNaN(spatialBandwidthSigma)
                || Double.isInfinite(spatialBandwidthSigma)
                || spatialBandwidthSigma < 0.0) {
            throw new IllegalArgumentException("spatialBandwidthSigma must be finite and >= 0 (0 = adaptive)");
        }
        this.configuredCapacityQ = maxTasksPerWorker;
        this.globalBudgetCap = globalBudgetCap;
        this.configuredSigma = spatialBandwidthSigma;
    }

    public int getConfiguredCapacityQ() {
        return configuredCapacityQ;
    }

    public double getGlobalBudgetCap() {
        return globalBudgetCap;
    }

    public double getConfiguredSigma() {
        return configuredSigma;
    }

    /**
     * Computes the symmetric {@code taskNum x taskNum} radial spatial correlation kernel
     * {@code K(i, j) = exp(-d(i, j)^2 / (2 * sigma^2))} with entries in {@code [0, 1]}.
     *
     * <p>When {@code spatialBandwidthSigma == 0}, {@code sigma} is adaptively derived from
     * half the mean positive finite pairwise task distance (defaulting to {@code 1.0} if
     * all tasks are coincident or lack valid coordinates).</p>
     *
     * @param tasks input tasks
     * @return symmetric spatial correlation matrix
     */
    public double[][] computeSpatialCorrelationKernel(List<Task> tasks) {
        int m = (tasks == null) ? 0 : tasks.size();
        double[][] kernel = new double[m][m];
        if (m == 0) {
            return kernel;
        }
        Coordinate[] locations = new Coordinate[m];
        for (int i = 0; i < m; i++) {
            locations[i] = AlgorithmSupport.extractTaskLocation(tasks.get(i));
        }
        double sigma = resolveSigma(locations);
        return buildKernelMatrix(locations, sigma);
    }

    /**
     * Computes the symmetric radial spatial correlation kernel using an explicit bandwidth {@code sigma}.
     *
     * @param tasks input tasks
     * @param sigma positive finite Gaussian kernel bandwidth
     * @return symmetric spatial correlation matrix
     */
    public double[][] computeSpatialCorrelationKernel(List<Task> tasks, double sigma) {
        if (Double.isNaN(sigma) || Double.isInfinite(sigma) || sigma <= 0.0) {
            throw new IllegalArgumentException("sigma must be finite and > 0");
        }
        int m = (tasks == null) ? 0 : tasks.size();
        double[][] kernel = new double[m][m];
        if (m == 0) {
            return kernel;
        }
        Coordinate[] locations = new Coordinate[m];
        for (int i = 0; i < m; i++) {
            locations[i] = AlgorithmSupport.extractTaskLocation(tasks.get(i));
        }
        return buildKernelMatrix(locations, Math.max(MIN_SIGMA, sigma));
    }

    private double resolveSigma(Coordinate[] locations) {
        if (configuredSigma > 0.0) {
            return Math.max(MIN_SIGMA, configuredSigma);
        }
        int m = locations.length;
        double sumPosDist = 0.0;
        int posDistCount = 0;
        for (int i = 0; i < m; i++) {
            if (!isValidCoordinate(locations[i])) {
                continue;
            }
            for (int j = i + 1; j < m; j++) {
                if (!isValidCoordinate(locations[j])) {
                    continue;
                }
                double d = safeFiniteDistance(locations[i], locations[j]);
                if (d > 0.0) {
                    sumPosDist += d;
                    posDistCount++;
                }
            }
        }
        if (posDistCount == 0) {
            return 1.0;
        }
        double adaptive = 0.5 * (sumPosDist / posDistCount);
        return Double.isFinite(adaptive) && adaptive >= MIN_SIGMA ? adaptive : 1.0;
    }

    private static double[][] buildKernelMatrix(Coordinate[] locations, double sigma) {
        int m = locations.length;
        double[][] kernel = new double[m][m];
        double safeSigma = (Double.isFinite(sigma) && sigma >= MIN_SIGMA) ? sigma : 1.0;
        for (int i = 0; i < m; i++) {
            kernel[i][i] = 1.0;
            boolean validI = isValidCoordinate(locations[i]);
            for (int j = i + 1; j < m; j++) {
                double val;
                if (validI && isValidCoordinate(locations[j])) {
                    double d = locations[i].distanceTo(locations[j]);
                    if (!Double.isFinite(d) || d < 0.0) {
                        val = 0.0;
                    } else {
                        double ratio = d / safeSigma;
                        double exponent = -0.5 * ratio * ratio;
                        val = Double.isFinite(exponent) ? Math.exp(exponent) : 0.0;
                    }
                } else {
                    val = 0.0;
                }
                if (Double.isNaN(val) || val < 0.0) {
                    val = 0.0;
                } else if (val > 1.0) {
                    val = 1.0;
                }
                kernel[i][j] = val;
                kernel[j][i] = val;
            }
        }
        return kernel;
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
                double taskBudget = AlgorithmSupport.extractBudgetLimit(task);
                Set<Class<? extends Constraint>> emptyIgnored = Collections.emptySet();

                List<Participant> eligible = new ArrayList<>();
                final Map<Participant, Double> scores = new IdentityHashMap<>();
                for (Participant p : available) {
                    if (!AlgorithmSupport.satisfiesConstraintsIgnoring(task, p, emptyIgnored)) {
                        continue;
                    }
                    double bid = sanitizeCost(AlgorithmSupport.extractWorkerCost(p, 0.0));
                    if (Double.isFinite(taskBudget) && bid > taskBudget + TOLERANCE) {
                        continue;
                    }
                    double rel = sanitizeReliability(AlgorithmSupport.extractWorkerReliability(p, 1.0));
                    if (rel <= 0.0) {
                        continue;
                    }
                    boolean hasBid = AlgorithmSupport.hasWorkerCost(p);
                    double dist = safeFiniteDistance(AlgorithmSupport.extractCoordinate(p), taskLoc);
                    double effectiveCost = (hasBid ? bid : 1.0) + TRAVEL_COST_WEIGHT * dist;
                    double score = (1.0 + RESIDUAL_UNCERTAINTY_FLOOR) * rel / (effectiveCost + COST_EPSILON);
                    if (Double.isFinite(score)) {
                        eligible.add(p);
                        scores.put(p, Double.valueOf(score));
                    }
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
                    double rawBudget = AlgorithmSupport.extractBudgetLimit(task);
                    taskBudgets[t] = Double.isNaN(rawBudget) ? Double.POSITIVE_INFINITY : rawBudget;
                }

                double sigma = resolveSigma(taskLocs);
                double[][] kernel = buildKernelMatrix(taskLocs, sigma);
                double travelScale = Math.max(1.0, sigma);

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
                for (int w = 0; w < workerNum; w++) {
                    if (workerRel[w] <= 0.0) {
                        continue;
                    }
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
                        distances[w][t] = safeFiniteDistance(workerLocs[w], taskLocs[t]);
                    }
                }

                long adaptiveCap = Math.max(2L, ((long) taskNum + workerNum - 1L) / workerNum + 1L);
                int capacityQ = configuredCapacityQ > 0
                        ? configuredCapacityQ
                        : (int) Math.min(Integer.MAX_VALUE, adaptiveCap);

                int[] taskOwner = new int[taskNum];
                for (int t = 0; t < taskNum; t++) {
                    taskOwner[t] = -1;
                }
                int[] workerLoads = new int[workerNum];
                double[] maxKernelToSelected = new double[taskNum];
                double spentGlobalBudget = 0.0;

                while (true) {
                    int bestTask = -1;
                    int bestWorker = -1;
                    double bestScore = -1.0;
                    double bestDist = Double.POSITIVE_INFINITY;

                    for (int t = 0; t < taskNum; t++) {
                        if (taskOwner[t] != -1) {
                            continue;
                        }
                        double residualUncertainty = Math.max(0.0, 1.0 - maxKernelToSelected[t]);
                        double infoWeight = residualUncertainty + RESIDUAL_UNCERTAINTY_FLOOR;

                        for (int w = 0; w < workerNum; w++) {
                            if (!eligible[w][t] || workerLoads[w] >= capacityQ) {
                                continue;
                            }
                            if (Double.isFinite(globalBudgetCap)
                                    && spentGlobalBudget + workerBids[w] > globalBudgetCap + TOLERANCE) {
                                continue;
                            }
                            double dist = distances[w][t];
                            double baseCost = workerHasBid[w] ? workerBids[w] : 1.0;
                            double effectiveCost = baseCost + TRAVEL_COST_WEIGHT * (dist / travelScale);
                            double score = infoWeight * workerRel[w] / (effectiveCost + COST_EPSILON);
                            if (!Double.isFinite(score) || score <= 0.0) {
                                continue;
                            }
                            if (score > bestScore + TOLERANCE
                                    || (Math.abs(score - bestScore) <= TOLERANCE && dist < bestDist - TOLERANCE)) {
                                bestScore = score;
                                bestDist = dist;
                                bestTask = t;
                                bestWorker = w;
                            }
                        }
                    }

                    if (bestTask == -1 || bestWorker == -1) {
                        break;
                    }

                    taskOwner[bestTask] = bestWorker;
                    workerLoads[bestWorker]++;
                    spentGlobalBudget += workerBids[bestWorker];

                    for (int i = 0; i < taskNum; i++) {
                        if (taskOwner[i] == -1 && kernel[i][bestTask] > maxKernelToSelected[i]) {
                            maxKernelToSelected[i] = kernel[i][bestTask];
                        }
                    }
                }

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

    private static double sanitizeCost(double raw) {
        return (Double.isFinite(raw) && raw >= 0.0) ? raw : 0.0;
    }

    private static double sanitizeReliability(double raw) {
        if (!Double.isFinite(raw)) {
            return 1.0;
        }
        return Math.max(0.0, Math.min(1.0, raw));
    }
}
