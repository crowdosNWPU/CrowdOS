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
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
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
 * Privacy-Driven Truthful Auction Task Assignment ({@code PrivacyTruthfulAuction}).
 *
 * <p>Modeled on Wang et al. (IEEE TMC 2023): selects cost-effective winners under
 * {@code BudgetCondition}/{@link BudgetConstraint} and
 * {@link PrivacyLocationConstraint}/{@code POIConstraint} using
 * {@link TruthfulAuctionMechanism}, computing Myerson critical-value truthful payments
 * guaranteeing Individual Rationality ({@code p_i >= b_i}) and truthfulness with optional
 * differential-privacy location and bid perturbation.</p>
 */
@PaperReference(
        title = "Towards Privacy-Driven Truthful Incentives for Mobile Crowdsensing Under Untrusted Platform",
        authors = "Zhibo Wang, Jingxin Li, Jiahui Hu, Ju Ren, Qian Wang, Zhetao Li, Yanjun Li",
        venue = "IEEE TMC",
        year = 2023,
        category = "Privacy-Preserving Truthful Auction",
        summary = "Privacy-driven reverse auction for mobile crowdsensing under an untrusted platform, combining planar Laplace location / bid perturbation with monotone winner selection and Myerson critical-value truthful pricing."
)
public class PrivacyTruthfulAuctionFactory extends AlgoFactoryAdapter {

    private static final Set<Class<? extends Constraint>> IGNORED_FOR_AUCTION =
            Collections.unmodifiableSet(new HashSet<Class<? extends Constraint>>(
                    Arrays.<Class<? extends Constraint>>asList(
                            BudgetConstraint.class,
                            PrivacyLocationConstraint.class
                    )
            ));

    private final TruthfulAuctionMechanism mechanism;
    private final int maxWinnersPerTask;
    private final double defaultLocationEpsilon;
    private final double defaultBidEpsilon;
    private final Long seed;

    public PrivacyTruthfulAuctionFactory(SystemResourceCollection resourceCollection) {
        this(resourceCollection, 1, 0.0, 0.0, null);
    }

    public PrivacyTruthfulAuctionFactory(
            SystemResourceCollection resourceCollection,
            int maxWinnersPerTask,
            double defaultLocationEpsilon,
            double defaultBidEpsilon,
            Long seed) {
        super(resourceCollection);
        if (maxWinnersPerTask <= 0) {
            throw new IllegalArgumentException("maxWinnersPerTask must be > 0");
        }
        if (Double.isNaN(defaultLocationEpsilon) || defaultLocationEpsilon < 0.0) {
            throw new IllegalArgumentException("defaultLocationEpsilon must be >= 0");
        }
        if (Double.isNaN(defaultBidEpsilon) || defaultBidEpsilon < 0.0) {
            throw new IllegalArgumentException("defaultBidEpsilon must be >= 0");
        }
        this.mechanism = new TruthfulAuctionMechanism();
        this.maxWinnersPerTask = maxWinnersPerTask;
        this.defaultLocationEpsilon = defaultLocationEpsilon;
        this.defaultBidEpsilon = defaultBidEpsilon;
        this.seed = seed;
    }

    /**
     * Returns the underlying reusable {@link TruthfulAuctionMechanism}.
     *
     * @return truthful auction mechanism
     */
    public TruthfulAuctionMechanism getMechanism() {
        return mechanism;
    }

    /**
     * Runs a full privacy-aware reverse auction settlement for a single task against the
     * kernel's current {@code ParticipantPool}, returning winners and critical-value payments.
     *
     * @param task target task
     * @return auction settlement result
     */
    public TruthfulAuctionMechanism.AuctionResult settleTask(Task task) {
        return settleTaskInternal(task, AlgorithmSupport.getAvailableParticipants(resourceCollection)).result;
    }

    private static final class TaskSettlementPair {
        final TruthfulAuctionMechanism.AuctionResult result;
        final List<Participant> winners;

        TaskSettlementPair(TruthfulAuctionMechanism.AuctionResult result, List<Participant> winners) {
            this.result = result;
            this.winners = winners;
        }
    }

    private TaskSettlementPair settleTaskInternal(Task task, List<Participant> available) {
        if (task == null || available.isEmpty()) {
            TruthfulAuctionMechanism.AuctionResult empty = new TruthfulAuctionMechanism.AuctionResult(
                    Collections.<TruthfulAuctionMechanism.WinnerSettlement>emptyList(),
                    0.0,
                    0.0,
                    Double.POSITIVE_INFINITY,
                    defaultLocationEpsilon > 0.0 || defaultBidEpsilon > 0.0
            );
            return new TaskSettlementPair(empty, Collections.<Participant>emptyList());
        }

        PrivacyLocationConstraint privacyLocConstraint = AlgorithmSupport.extractPrivacyLocationConstraint(task);
        Coordinate taskLoc = AlgorithmSupport.extractTaskLocation(task);
        double budgetLimit = AlgorithmSupport.extractBudgetLimit(task);

        Long effectiveSeed = (privacyLocConstraint != null && privacyLocConstraint.getSeed() != null)
                ? privacyLocConstraint.getSeed()
                : this.seed;
        Random rng = (effectiveSeed != null) ? new Random(effectiveSeed.longValue()) : new Random();

        List<TruthfulAuctionMechanism.Bid> bids = new ArrayList<>();
        Map<String, Participant> idToParticipant = new LinkedHashMap<>();

        int index = 0;
        for (Participant p : available) {
            index++;
            if (!AlgorithmSupport.satisfiesConstraintsIgnoring(task, p, IGNORED_FOR_AUCTION)) {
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
            } else if (defaultLocationEpsilon > 0.0 && workerLoc != null) {
                evaluatedLoc = PrivacyLocationConstraint.perturb(workerLoc, defaultLocationEpsilon, rng);
            }

            double dist = AlgorithmSupport.distance(evaluatedLoc, taskLoc);
            double rel = AlgorithmSupport.extractWorkerReliability(p, 1.0);
            double value = Math.max(0.05, rel) / (1.0 + dist);
            double bidAmount = AlgorithmSupport.hasWorkerCost(p)
                    ? AlgorithmSupport.extractWorkerCost(p, 0.0)
                    : (1.0 + 0.1 * dist);

            String bidderId = "worker-" + index;
            idToParticipant.put(bidderId, p);
            bids.add(new TruthfulAuctionMechanism.Bid(bidderId, bidAmount, value, evaluatedLoc));
        }

        TruthfulAuctionMechanism.AuctionConfig.Builder cfgBuilder = TruthfulAuctionMechanism.AuctionConfig.builder()
                .maxWinners(maxWinnersPerTask)
                .budgetLimit(budgetLimit)
                .bidEpsilon(defaultBidEpsilon)
                .targetLocation(taskLoc);
        if (effectiveSeed != null) {
            cfgBuilder.seed(effectiveSeed);
        }

        TruthfulAuctionMechanism.AuctionResult rawResult = mechanism.settle(bids, cfgBuilder.build());
        boolean locationPerturbedExternally = (privacyLocConstraint != null) || (defaultLocationEpsilon > 0.0);
        TruthfulAuctionMechanism.AuctionResult result = (locationPerturbedExternally && !rawResult.isPrivacyPerturbed())
                ? new TruthfulAuctionMechanism.AuctionResult(
                        rawResult.getWinners(),
                        rawResult.getTotalPayment(),
                        rawResult.getTotalValue(),
                        rawResult.getBudgetLimit(),
                        true)
                : rawResult;
        List<Participant> winners = new ArrayList<>(result.getWinners().size());
        for (TruthfulAuctionMechanism.WinnerSettlement ws : result.getWinners()) {
            Participant winner = idToParticipant.get(ws.getBidderId());
            if (winner != null) {
                winners.add(winner);
            }
        }
        return new TaskSettlementPair(result, winners);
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
                List<List<Participant>> scheme = new ArrayList<>(tasks.size());
                for (Task task : tasks) {
                    scheme.add(settleTaskInternal(task, available).winners);
                }
                return scheme;
            }
        };
    }
}
