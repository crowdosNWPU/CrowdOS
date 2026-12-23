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

import cn.crowdos.aaas.algorithms.incentive.StackelbergIncentiveMechanism;
import cn.crowdos.kernel.algorithms.AlgoFactoryAdapter;
import cn.crowdos.kernel.algorithms.TaskAssignmentAlgo;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.PrivacyLocationConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.system.SystemResourceCollection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Stackelberg Budget-Feasible Posted-Price Incentive Task Assignment ({@code StackelbergIncentive}).
 *
 * <p>Registered as a CrowdOS SPI extension algorithm (not an NWPU paper-reference entry).
 * Theoretical inspiration: platform-centric Stackelberg game incentive theory
 * (Dejun Yang, Guoliang Xue, Xi Fang, Jian Tang, ACM MobiCom 2012) paired with monotone
 * budget-feasible proportional-share selection and leave-one-out Myerson critical posted
 * pricing via {@link StackelbergIncentiveMechanism}.</p>
 *
 * <p>Exposes {@link #settleTask(Task)} for single-task economic settlement and
 * {@link #evaluateBatch(List, double)} for sequential {@link StackelbergIncentiveMechanism.Mode#ONLINE_DYNAMIC_BUDGET}
 * multi-task budget pacing.</p>
 */
public class StackelbergIncentiveFactory extends AlgoFactoryAdapter {

    private static final int DEFAULT_MAX_WINNERS_PER_TASK = 3;

    private static final Set<Class<? extends Constraint>> IGNORED_FOR_STACKELBERG =
            Collections.unmodifiableSet(new HashSet<Class<? extends Constraint>>(
                    Arrays.<Class<? extends Constraint>>asList(
                            BudgetConstraint.class,
                            PrivacyLocationConstraint.class
                    )
            ));

    private final StackelbergIncentiveMechanism mechanism;
    private final StackelbergIncentiveMechanism.Mode mode;
    private final int maxWinnersPerTask;
    private final double reserveUnitPrice;

    public StackelbergIncentiveFactory(SystemResourceCollection resourceCollection) {
        this(
                resourceCollection,
                StackelbergIncentiveMechanism.Mode.STACKELBERG_POSTED_PRICE,
                DEFAULT_MAX_WINNERS_PER_TASK,
                Double.POSITIVE_INFINITY
        );
    }

    public StackelbergIncentiveFactory(
            SystemResourceCollection resourceCollection,
            StackelbergIncentiveMechanism.Mode mode,
            int maxWinnersPerTask) {
        this(resourceCollection, mode, maxWinnersPerTask, Double.POSITIVE_INFINITY);
    }

    public StackelbergIncentiveFactory(
            SystemResourceCollection resourceCollection,
            StackelbergIncentiveMechanism.Mode mode,
            int maxWinnersPerTask,
            double reserveUnitPrice) {
        super(resourceCollection);
        if (mode == null) {
            throw new IllegalArgumentException("Stackelberg mode must not be null");
        }
        if (maxWinnersPerTask <= 0) {
            throw new IllegalArgumentException("maxWinnersPerTask must be > 0, got: " + maxWinnersPerTask);
        }
        if (Double.isNaN(reserveUnitPrice) || reserveUnitPrice < 0.0) {
            throw new IllegalArgumentException("reserveUnitPrice must be >= 0, got: " + reserveUnitPrice);
        }
        this.mechanism = new StackelbergIncentiveMechanism();
        this.mode = mode;
        this.maxWinnersPerTask = maxWinnersPerTask;
        this.reserveUnitPrice = reserveUnitPrice;
    }

    public StackelbergIncentiveMechanism getMechanism() {
        return mechanism;
    }

    public StackelbergIncentiveMechanism.Mode getMode() {
        return mode;
    }

    public int getMaxWinnersPerTask() {
        return maxWinnersPerTask;
    }

    /**
     * Settles a single task against the kernel's current {@code ParticipantPool},
     * returning the complete economic {@link StackelbergIncentiveMechanism.SettlementResult}.
     *
     * @param task target task
     * @return settlement result
     */
    public StackelbergIncentiveMechanism.SettlementResult settleTask(Task task) {
        return settleTaskInternal(task, AlgorithmSupport.getAvailableParticipants(resourceCollection)).result;
    }

    /**
     * Evaluates a batch of sequentially arriving tasks sharing {@code totalBudget} using
     * {@link StackelbergIncentiveMechanism.Mode#ONLINE_DYNAMIC_BUDGET} pacing.
     *
     * @param tasks       ordered tasks to settle sequentially
     * @param totalBudget total budget shared across the batch
     * @return aggregated {@link StackelbergIncentiveMechanism.SequenceSettlementResult}
     */
    public StackelbergIncentiveMechanism.SequenceSettlementResult evaluateBatch(
            List<Task> tasks,
            double totalBudget) {
        if (tasks == null || tasks.isEmpty()) {
            return mechanism.settleSequence(Collections.<StackelbergIncentiveMechanism.TaskBidPool>emptyList(), totalBudget);
        }
        List<Participant> available = AlgorithmSupport.getAvailableParticipants(resourceCollection);
        List<StackelbergIncentiveMechanism.TaskBidPool> pools = new ArrayList<>(tasks.size());

        for (int i = 0; i < tasks.size(); i++) {
            Task task = tasks.get(i);
            if (task == null) {
                continue;
            }
            BidPoolMapping mapping = buildBidPool(task, available);
            int effectiveMaxWin = resolveEffectiveMaxWinners(mapping.bidders.size(), mapping.budgetLimit);
            pools.add(new StackelbergIncentiveMechanism.TaskBidPool(
                    "task-" + (i + 1),
                    mapping.bidders,
                    effectiveMaxWin,
                    mapping.budgetLimit
            ));
        }

        StackelbergIncentiveMechanism.Config baseCfg = StackelbergIncentiveMechanism.Config.builder()
                .mode(StackelbergIncentiveMechanism.Mode.ONLINE_DYNAMIC_BUDGET)
                .budgetLimit(totalBudget)
                .maxWinners(maxWinnersPerTask)
                .reserveUnitPrice(reserveUnitPrice)
                .build();
        return mechanism.settleSequence(pools, totalBudget, baseCfg);
    }

    @Override
    public TaskAssignmentAlgo getTaskAssignmentAlgo() {
        return new TaskAssignmentAlgo() {
            @Override
            public List<Participant> getAssignmentScheme(Task task) {
                if (task == null) {
                    return Collections.emptyList();
                }
                return settleTaskInternal(task, AlgorithmSupport.getAvailableParticipants(resourceCollection)).winners;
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

                if (mode == StackelbergIncentiveMechanism.Mode.ONLINE_DYNAMIC_BUDGET) {
                    return assignOnlineDynamicBatch(tasks, available);
                }

                List<List<Participant>> scheme = new ArrayList<>(tasks.size());
                for (Task task : tasks) {
                    scheme.add(settleTaskInternal(task, available).winners);
                }
                return scheme;
            }
        };
    }

    private List<List<Participant>> assignOnlineDynamicBatch(
            List<Task> tasks,
            List<Participant> available) {
        List<BidPoolMapping> mappings = new ArrayList<>(tasks.size());
        List<StackelbergIncentiveMechanism.TaskBidPool> pools = new ArrayList<>(tasks.size());
        double finiteBudgetSum = 0.0;
        boolean hasFiniteBudget = false;

        for (int i = 0; i < tasks.size(); i++) {
            Task task = tasks.get(i);
            BidPoolMapping mapping = (task == null)
                    ? BidPoolMapping.empty()
                    : buildBidPool(task, available);
            mappings.add(mapping);
            if (Double.isFinite(mapping.budgetLimit)) {
                finiteBudgetSum += mapping.budgetLimit;
                hasFiniteBudget = true;
            }
            int effectiveMaxWin = resolveEffectiveMaxWinners(mapping.bidders.size(), mapping.budgetLimit);
            pools.add(new StackelbergIncentiveMechanism.TaskBidPool(
                    "task-" + (i + 1),
                    mapping.bidders,
                    effectiveMaxWin,
                    mapping.budgetLimit
            ));
        }

        double totalBudget = hasFiniteBudget ? finiteBudgetSum : Double.POSITIVE_INFINITY;
        StackelbergIncentiveMechanism.Config baseCfg = StackelbergIncentiveMechanism.Config.builder()
                .mode(StackelbergIncentiveMechanism.Mode.ONLINE_DYNAMIC_BUDGET)
                .budgetLimit(totalBudget)
                .maxWinners(maxWinnersPerTask)
                .reserveUnitPrice(reserveUnitPrice)
                .build();
        StackelbergIncentiveMechanism.SequenceSettlementResult seqResult =
                mechanism.settleSequence(pools, totalBudget, baseCfg);

        List<List<Participant>> scheme = new ArrayList<>(tasks.size());
        List<StackelbergIncentiveMechanism.SettlementResult> taskResults = seqResult.getTaskResults();
        for (int i = 0; i < tasks.size(); i++) {
            BidPoolMapping mapping = mappings.get(i);
            List<Participant> winners = new ArrayList<>();
            if (i < taskResults.size()) {
                for (StackelbergIncentiveMechanism.WinnerSettlement ws : taskResults.get(i).getWinners()) {
                    Participant p = mapping.idToParticipant.get(ws.getBidderId());
                    if (p != null) {
                        winners.add(p);
                    }
                }
            }
            scheme.add(winners);
        }
        return scheme;
    }

    private TaskSettlementPair settleTaskInternal(Task task, List<Participant> available) {
        if (task == null || available == null || available.isEmpty()) {
            StackelbergIncentiveMechanism.SettlementResult empty = mechanism.settle(
                    Collections.<StackelbergIncentiveMechanism.Bidder>emptyList(),
                    StackelbergIncentiveMechanism.Config.builder()
                            .mode(mode)
                            .budgetLimit(AlgorithmSupport.extractBudgetLimit(task))
                            .maxWinners(maxWinnersPerTask)
                            .reserveUnitPrice(reserveUnitPrice)
                            .build()
            );
            return new TaskSettlementPair(empty, Collections.<Participant>emptyList());
        }

        BidPoolMapping mapping = buildBidPool(task, available);
        int effectiveMaxWin = resolveEffectiveMaxWinners(mapping.bidders.size(), mapping.budgetLimit);
        StackelbergIncentiveMechanism.Config cfg = StackelbergIncentiveMechanism.Config.builder()
                .mode(mode)
                .budgetLimit(mapping.budgetLimit)
                .maxWinners(effectiveMaxWin)
                .reserveUnitPrice(reserveUnitPrice)
                .build();

        StackelbergIncentiveMechanism.SettlementResult result = mechanism.settle(mapping.bidders, cfg);
        List<Participant> winners = new ArrayList<>(result.getWinnerCount());
        for (StackelbergIncentiveMechanism.WinnerSettlement ws : result.getWinners()) {
            Participant winner = mapping.idToParticipant.get(ws.getBidderId());
            if (winner != null) {
                winners.add(winner);
            }
        }
        return new TaskSettlementPair(result, winners);
    }

    private BidPoolMapping buildBidPool(Task task, List<Participant> available) {
        PrivacyLocationConstraint privacyLocConstraint = AlgorithmSupport.extractPrivacyLocationConstraint(task);
        Coordinate taskLoc = AlgorithmSupport.extractTaskLocation(task);
        double budgetLimit = AlgorithmSupport.extractBudgetLimit(task);

        Random rng = (privacyLocConstraint != null && privacyLocConstraint.getSeed() != null)
                ? new Random(privacyLocConstraint.getSeed().longValue())
                : new Random(42L);

        List<StackelbergIncentiveMechanism.Bidder> bidders = new ArrayList<>();
        Map<String, Participant> idToParticipant = new LinkedHashMap<>();

        int index = 0;
        for (Participant p : available) {
            index++;
            if (!AlgorithmSupport.satisfiesConstraintsIgnoring(task, p, IGNORED_FOR_STACKELBERG)) {
                continue;
            }
            NodeCapabilityCondition cap = AlgorithmSupport.extractNodeCapability(p);
            if (cap != null && cap.isDepleted()) {
                continue;
            }
            Coordinate workerLoc = AlgorithmSupport.extractCoordinate(p);
            Coordinate evaluatedLoc = workerLoc;
            if (privacyLocConstraint != null) {
                if (workerLoc == null) {
                    continue;
                }
                evaluatedLoc = privacyLocConstraint.perturb(workerLoc, rng);
                if (evaluatedLoc.distanceTo(privacyLocConstraint.getTargetLocation())
                        > privacyLocConstraint.getRadius() + 1e-12) {
                    continue;
                }
            }

            double dist = AlgorithmSupport.distance(evaluatedLoc, taskLoc);
            if (cap != null && !cap.canReach(dist)) {
                continue;
            }

            double rel = AlgorithmSupport.extractWorkerReliability(p, 0.85);
            double coverageFactor = (cap != null) ? (1.0 + 0.01 * cap.getSensingRadius()) : 1.0;
            double qualityValue = Math.max(0.05, rel * coverageFactor) / (1.0 + 0.05 * dist);
            double cost = AlgorithmSupport.hasWorkerCost(p)
                    ? AlgorithmSupport.extractWorkerCost(p, 0.0)
                    : (1.0 + 0.1 * dist);

            String bidderId = "worker-" + index;
            idToParticipant.put(bidderId, p);
            bidders.add(new StackelbergIncentiveMechanism.Bidder(bidderId, cost, cost, qualityValue, rel));
        }

        return new BidPoolMapping(bidders, idToParticipant, budgetLimit);
    }

    private int resolveEffectiveMaxWinners(int candidateCount, double budgetLimit) {
        if (!Double.isFinite(budgetLimit) && candidateCount > 1) {
            return Math.min(maxWinnersPerTask, candidateCount - 1);
        }
        return maxWinnersPerTask;
    }

    private static final class BidPoolMapping {
        final List<StackelbergIncentiveMechanism.Bidder> bidders;
        final Map<String, Participant> idToParticipant;
        final double budgetLimit;

        BidPoolMapping(
                List<StackelbergIncentiveMechanism.Bidder> bidders,
                Map<String, Participant> idToParticipant,
                double budgetLimit) {
            this.bidders = bidders;
            this.idToParticipant = idToParticipant;
            this.budgetLimit = budgetLimit;
        }

        static BidPoolMapping empty() {
            return new BidPoolMapping(
                    Collections.<StackelbergIncentiveMechanism.Bidder>emptyList(),
                    Collections.<String, Participant>emptyMap(),
                    Double.POSITIVE_INFINITY
            );
        }
    }

    private static final class TaskSettlementPair {
        final StackelbergIncentiveMechanism.SettlementResult result;
        final List<Participant> winners;

        TaskSettlementPair(
                StackelbergIncentiveMechanism.SettlementResult result,
                List<Participant> winners) {
            this.result = result;
            this.winners = winners;
        }
    }
}
