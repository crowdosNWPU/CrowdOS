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
package cn.crowdos.aaas.algorithms.incentive;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Budget-feasible Stackelberg posted-price and online dynamic budget incentive mechanism
 * for mobile crowdsensing, alongside a first-price baseline for game-theoretic auditing.
 *
 * <p>Theoretical inspiration: platform-centric Stackelberg game incentive theory
 * (Dejun Yang, Guoliang Xue, Xi Fang, Jian Tang, ACM MobiCom 2012) combined with
 * Singer-style monotone proportional-share budget-feasible winner selection and
 * Myerson leave-one-out critical-threshold posted pricing.</p>
 *
 * <p>Three operating modes are supported via {@link Mode}:</p>
 * <ul>
 *   <li>{@link Mode#STACKELBERG_POSTED_PRICE}: monotone budget-feasible allocation paired
 *       with bid-independent leave-one-out critical unit pricing, guaranteeing exact
 *       Individual Rationality (IR), Budget Feasibility, and Dominant-Strategy Incentive
 *       Compatibility (DSIC, zero unilateral deviation regret).</li>
 *   <li>{@link Mode#ONLINE_DYNAMIC_BUDGET}: dynamic per-task budget pacing across
 *       sequentially arriving task bid pools (or single-task pacing via {@code pacingMultiplier}),
 *       strictly preserving non-negative remaining budget, IR, and per-round DSIC.</li>
 *   <li>{@link Mode#FIRST_PRICE_BASELINE}: greedy cost-efficiency allocation paying each
 *       winner its reported bid; satisfies IR under truthful reporting but intentionally
 *       exhibits positive bid-shading regret (violating DSIC) as an experimental control.</li>
 * </ul>
 *
 * <p><b>Mechanism-design invariant:</b> allocation and payment calculations strictly inspect
 * only {@link Bidder#getReportedBid()} and {@link Bidder#getQualityValue()} (never
 * {@link Bidder#getTrueCost()}). {@code trueCost} is used exclusively after settlement to
 * compute true worker utility ({@code payment - trueCost}) and IR metrics.</p>
 */
public class StackelbergIncentiveMechanism {

    private static final double EPSILON_TOL = 1e-12;
    private static final double IR_TOL = 1e-9;

    /**
     * Incentive mechanism operating mode.
     */
    public enum Mode {
        /** Stackelberg budget-feasible critical-threshold posted-price mechanism (DSIC + IR). */
        STACKELBERG_POSTED_PRICE,
        /** Online dynamic budget pacing with per-round critical-threshold pricing (DSIC + IR). */
        ONLINE_DYNAMIC_BUDGET,
        /** First-price pay-as-bid control baseline (IR when truthful, non-truthful under shading). */
        FIRST_PRICE_BASELINE
    }

    /**
     * Immutable representation of a participating worker/bidder.
     */
    public static final class Bidder {
        private final String bidderId;
        private final double trueCost;
        private final double reportedBid;
        private final double qualityValue;
        private final double reliability;

        /**
         * Creates a truthful bidder whose {@code reportedBid} equals {@code trueCost} and
         * {@code reliability} defaults to {@code 1.0}.
         *
         * @param bidderId     unique non-blank bidder identifier
         * @param trueCost     private true execution cost ({@code >= 0})
         * @param qualityValue verifiable sensing quality value ({@code > 0})
         */
        public Bidder(String bidderId, double trueCost, double qualityValue) {
            this(bidderId, trueCost, trueCost, qualityValue, 1.0);
        }

        /**
         * Creates a truthful bidder whose {@code reportedBid} equals {@code trueCost}.
         *
         * @param bidderId     unique non-blank bidder identifier
         * @param trueCost     private true execution cost ({@code >= 0})
         * @param qualityValue verifiable sensing quality value ({@code > 0})
         * @param reliability  worker reliability in {@code [0.0, 1.0]}
         */
        public Bidder(String bidderId, double trueCost, double qualityValue, double reliability) {
            this(bidderId, trueCost, trueCost, qualityValue, reliability);
        }

        /**
         * Creates a bidder with explicit private true cost and submitted bid.
         *
         * @param bidderId     unique non-blank bidder identifier
         * @param trueCost     private true execution cost ({@code >= 0})
         * @param reportedBid  submitted bid observed by the mechanism ({@code >= 0})
         * @param qualityValue verifiable sensing quality value ({@code > 0})
         * @param reliability  worker reliability in {@code [0.0, 1.0]}
         */
        public Bidder(
                String bidderId,
                double trueCost,
                double reportedBid,
                double qualityValue,
                double reliability) {
            if (bidderId == null || bidderId.trim().isEmpty()) {
                throw new IllegalArgumentException("Bidder ID must not be null or blank");
            }
            validateNonNegativeFinite(trueCost, "trueCost");
            validateNonNegativeFinite(reportedBid, "reportedBid");
            validatePositiveFinite(qualityValue, "qualityValue");
            if (Double.isNaN(reliability) || Double.isInfinite(reliability)
                    || reliability < 0.0 || reliability > 1.0) {
                throw new IllegalArgumentException("reliability must be within [0.0, 1.0], got: " + reliability);
            }
            this.bidderId = bidderId.trim();
            this.trueCost = normalizeZero(trueCost);
            this.reportedBid = normalizeZero(reportedBid);
            this.qualityValue = qualityValue;
            this.reliability = normalizeZero(reliability);
        }

        public String getBidderId() {
            return bidderId;
        }

        public double getTrueCost() {
            return trueCost;
        }

        public double getReportedBid() {
            return reportedBid;
        }

        public double getQualityValue() {
            return qualityValue;
        }

        public double getReliability() {
            return reliability;
        }

        /**
         * Returns the unit bid ratio {@code reportedBid / qualityValue}.
         *
         * @return non-negative unit bid
         */
        public double getUnitBid() {
            return reportedBid / qualityValue;
        }

        /**
         * Returns a copy of this bidder with a modified {@code reportedBid}, keeping
         * {@code trueCost}, {@code qualityValue}, and {@code reliability} unchanged.
         *
         * @param newReportedBid manipulated or truthful reported bid ({@code >= 0})
         * @return updated immutable {@link Bidder}
         */
        public Bidder withReportedBid(double newReportedBid) {
            return new Bidder(bidderId, trueCost, newReportedBid, qualityValue, reliability);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Bidder)) return false;
            Bidder bidder = (Bidder) o;
            return Double.compare(bidder.trueCost, trueCost) == 0
                    && Double.compare(bidder.reportedBid, reportedBid) == 0
                    && Double.compare(bidder.qualityValue, qualityValue) == 0
                    && Double.compare(bidder.reliability, reliability) == 0
                    && Objects.equals(bidderId, bidder.bidderId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(
                    bidderId,
                    Double.valueOf(trueCost),
                    Double.valueOf(reportedBid),
                    Double.valueOf(qualityValue),
                    Double.valueOf(reliability)
            );
        }
    }

    /**
     * Immutable bid pool for a single task inside a sequential multi-task
     * {@link Mode#ONLINE_DYNAMIC_BUDGET} stream.
     */
    public static final class TaskBidPool {
        private final String taskId;
        private final List<Bidder> bidders;
        private final int maxWinners;
        private final double taskBudgetCap;
        private final double platformUnitValuation;

        public TaskBidPool(String taskId, List<Bidder> bidders) {
            this(taskId, bidders, Integer.MAX_VALUE, Double.POSITIVE_INFINITY, Double.NaN);
        }

        public TaskBidPool(String taskId, List<Bidder> bidders, int maxWinners, double taskBudgetCap) {
            this(taskId, bidders, maxWinners, taskBudgetCap, Double.NaN);
        }

        public TaskBidPool(
                String taskId,
                List<Bidder> bidders,
                int maxWinners,
                double taskBudgetCap,
                double platformUnitValuation) {
            if (taskId == null || taskId.trim().isEmpty()) {
                throw new IllegalArgumentException("taskId must not be null or blank");
            }
            if (maxWinners <= 0) {
                throw new IllegalArgumentException("maxWinners must be > 0, got: " + maxWinners);
            }
            if (Double.isNaN(taskBudgetCap) || taskBudgetCap < 0.0) {
                throw new IllegalArgumentException("taskBudgetCap must be >= 0, got: " + taskBudgetCap);
            }
            if (!Double.isNaN(platformUnitValuation)
                    && (Double.isInfinite(platformUnitValuation) || platformUnitValuation <= 0.0)) {
                throw new IllegalArgumentException(
                        "platformUnitValuation must be finite and > 0 (or NaN for default), got: "
                                + platformUnitValuation);
            }
            this.taskId = taskId.trim();
            List<Bidder> copy = new ArrayList<>();
            if (bidders != null) {
                for (Bidder b : bidders) {
                    if (b != null) {
                        copy.add(b);
                    }
                }
            }
            this.bidders = Collections.unmodifiableList(copy);
            this.maxWinners = maxWinners;
            this.taskBudgetCap = taskBudgetCap;
            this.platformUnitValuation = platformUnitValuation;
        }

        public String getTaskId() {
            return taskId;
        }

        public List<Bidder> getBidders() {
            return bidders;
        }

        public int getMaxWinners() {
            return maxWinners;
        }

        public double getTaskBudgetCap() {
            return taskBudgetCap;
        }

        public double getPlatformUnitValuation() {
            return platformUnitValuation;
        }
    }

    /**
     * Configuration parameters for a single settlement execution.
     */
    public static final class Config {
        private final Mode mode;
        private final double budgetLimit;
        private final int maxWinners;
        private final double reserveUnitPrice;
        private final double platformUnitValuation;
        private final double pacingMultiplier;

        private Config(Builder builder) {
            this.mode = builder.mode;
            this.budgetLimit = builder.budgetLimit;
            this.maxWinners = builder.maxWinners;
            this.reserveUnitPrice = builder.reserveUnitPrice;
            this.platformUnitValuation = builder.platformUnitValuation;
            this.pacingMultiplier = builder.pacingMultiplier;
        }

        public static Builder builder() {
            return new Builder();
        }

        public Mode getMode() {
            return mode;
        }

        public double getBudgetLimit() {
            return budgetLimit;
        }

        public int getMaxWinners() {
            return maxWinners;
        }

        public double getReserveUnitPrice() {
            return reserveUnitPrice;
        }

        public double getPlatformUnitValuation() {
            return platformUnitValuation;
        }

        public double getPacingMultiplier() {
            return pacingMultiplier;
        }

        public static final class Builder {
            private Mode mode = Mode.STACKELBERG_POSTED_PRICE;
            private double budgetLimit = Double.POSITIVE_INFINITY;
            private int maxWinners = Integer.MAX_VALUE;
            private double reserveUnitPrice = Double.POSITIVE_INFINITY;
            private double platformUnitValuation = Double.NaN;
            private double pacingMultiplier = 1.0;

            public Builder mode(Mode mode) {
                if (mode == null) {
                    throw new IllegalArgumentException("Mode must not be null");
                }
                this.mode = mode;
                return this;
            }

            public Builder budgetLimit(double budgetLimit) {
                if (Double.isNaN(budgetLimit) || budgetLimit < 0.0) {
                    throw new IllegalArgumentException("budgetLimit must be >= 0, got: " + budgetLimit);
                }
                this.budgetLimit = budgetLimit;
                return this;
            }

            public Builder maxWinners(int maxWinners) {
                if (maxWinners <= 0) {
                    throw new IllegalArgumentException("maxWinners must be > 0, got: " + maxWinners);
                }
                this.maxWinners = maxWinners;
                return this;
            }

            public Builder reserveUnitPrice(double reserveUnitPrice) {
                if (Double.isNaN(reserveUnitPrice) || reserveUnitPrice < 0.0) {
                    throw new IllegalArgumentException("reserveUnitPrice must be >= 0, got: " + reserveUnitPrice);
                }
                this.reserveUnitPrice = reserveUnitPrice;
                return this;
            }

            public Builder platformUnitValuation(double platformUnitValuation) {
                if (!Double.isNaN(platformUnitValuation)
                        && (Double.isInfinite(platformUnitValuation) || platformUnitValuation <= 0.0)) {
                    throw new IllegalArgumentException(
                            "platformUnitValuation must be finite and > 0, got: " + platformUnitValuation);
                }
                this.platformUnitValuation = platformUnitValuation;
                return this;
            }

            public Builder pacingMultiplier(double pacingMultiplier) {
                if (Double.isNaN(pacingMultiplier) || Double.isInfinite(pacingMultiplier)
                        || pacingMultiplier <= 0.0) {
                    throw new IllegalArgumentException(
                            "pacingMultiplier must be finite and > 0, got: " + pacingMultiplier);
                }
                this.pacingMultiplier = pacingMultiplier;
                return this;
            }

            public Config build() {
                return new Config(this);
            }
        }
    }

    /**
     * Immutable settlement outcome for a single winning bidder.
     */
    public static final class WinnerSettlement {
        private final String bidderId;
        private final double trueCost;
        private final double reportedBid;
        private final double qualityValue;
        private final double payment;
        private final double utility;
        private final double postedUnitPrice;

        public WinnerSettlement(
                String bidderId,
                double trueCost,
                double reportedBid,
                double qualityValue,
                double payment,
                double utility,
                double postedUnitPrice) {
            this.bidderId = bidderId;
            this.trueCost = trueCost;
            this.reportedBid = reportedBid;
            this.qualityValue = qualityValue;
            this.payment = payment;
            this.utility = utility;
            this.postedUnitPrice = postedUnitPrice;
        }

        public String getBidderId() {
            return bidderId;
        }

        public double getTrueCost() {
            return trueCost;
        }

        public double getReportedBid() {
            return reportedBid;
        }

        public double getQualityValue() {
            return qualityValue;
        }

        public double getPayment() {
            return payment;
        }

        /**
         * True worker utility {@code payment - trueCost}.
         *
         * @return worker utility
         */
        public double getUtility() {
            return utility;
        }

        public double getPostedUnitPrice() {
            return postedUnitPrice;
        }
    }

    /**
     * Immutable economic settlement result for a single task round.
     */
    public static final class SettlementResult {
        private final Mode mode;
        private final List<WinnerSettlement> winners;
        private final double totalPayment;
        private final double totalValue;
        private final double budgetLimit;
        private final double budgetUtilization;
        private final boolean budgetFeasible;
        private final double platformUtility;
        private final double totalWorkerUtility;
        private final double avgWorkerUtility;
        private final double irSatisfactionRate;
        private final double postedUnitPrice;

        public SettlementResult(
                Mode mode,
                List<WinnerSettlement> winners,
                double totalPayment,
                double totalValue,
                double budgetLimit,
                double budgetUtilization,
                boolean budgetFeasible,
                double platformUtility,
                double totalWorkerUtility,
                double avgWorkerUtility,
                double irSatisfactionRate,
                double postedUnitPrice) {
            this.mode = mode;
            this.winners = Collections.unmodifiableList(new ArrayList<>(winners));
            this.totalPayment = totalPayment;
            this.totalValue = totalValue;
            this.budgetLimit = budgetLimit;
            this.budgetUtilization = budgetUtilization;
            this.budgetFeasible = budgetFeasible;
            this.platformUtility = platformUtility;
            this.totalWorkerUtility = totalWorkerUtility;
            this.avgWorkerUtility = avgWorkerUtility;
            this.irSatisfactionRate = irSatisfactionRate;
            this.postedUnitPrice = postedUnitPrice;
        }

        public Mode getMode() {
            return mode;
        }

        public List<WinnerSettlement> getWinners() {
            return winners;
        }

        public int getWinnerCount() {
            return winners.size();
        }

        public double getTotalPayment() {
            return totalPayment;
        }

        public double getTotalValue() {
            return totalValue;
        }

        public double getBudgetLimit() {
            return budgetLimit;
        }

        public double getBudgetUtilization() {
            return budgetUtilization;
        }

        public boolean isBudgetFeasible() {
            return budgetFeasible;
        }

        public double getPlatformUtility() {
            return platformUtility;
        }

        public double getTotalWorkerUtility() {
            return totalWorkerUtility;
        }

        public double getAvgWorkerUtility() {
            return avgWorkerUtility;
        }

        public double getIrSatisfactionRate() {
            return irSatisfactionRate;
        }

        public double getPostedUnitPrice() {
            return postedUnitPrice;
        }

        public boolean isIndividuallyRational() {
            return irSatisfactionRate >= 1.0 - IR_TOL;
        }

        public WinnerSettlement findWinner(String bidderId) {
            for (WinnerSettlement winner : winners) {
                if (Objects.equals(winner.getBidderId(), bidderId)) {
                    return winner;
                }
            }
            return null;
        }
    }

    /**
     * Aggregated result of settling a sequence of tasks under {@link Mode#ONLINE_DYNAMIC_BUDGET}.
     */
    public static final class SequenceSettlementResult {
        private final List<String> taskIds;
        private final List<SettlementResult> taskResults;
        private final List<Double> pacingMultipliers;
        private final double totalBudget;
        private final double totalPayment;
        private final double remainingBudget;
        private final double totalValue;
        private final double budgetUtilization;
        private final boolean budgetFeasible;
        private final double totalPlatformUtility;
        private final double totalWorkerUtility;
        private final int totalWinners;
        private final double irSatisfactionRate;

        public SequenceSettlementResult(
                List<String> taskIds,
                List<SettlementResult> taskResults,
                List<Double> pacingMultipliers,
                double totalBudget,
                double totalPayment,
                double remainingBudget,
                double totalValue,
                double budgetUtilization,
                boolean budgetFeasible,
                double totalPlatformUtility,
                double totalWorkerUtility,
                int totalWinners,
                double irSatisfactionRate) {
            this.taskIds = Collections.unmodifiableList(new ArrayList<>(taskIds));
            this.taskResults = Collections.unmodifiableList(new ArrayList<>(taskResults));
            this.pacingMultipliers = Collections.unmodifiableList(new ArrayList<>(pacingMultipliers));
            this.totalBudget = totalBudget;
            this.totalPayment = totalPayment;
            this.remainingBudget = remainingBudget;
            this.totalValue = totalValue;
            this.budgetUtilization = budgetUtilization;
            this.budgetFeasible = budgetFeasible;
            this.totalPlatformUtility = totalPlatformUtility;
            this.totalWorkerUtility = totalWorkerUtility;
            this.totalWinners = totalWinners;
            this.irSatisfactionRate = irSatisfactionRate;
        }

        public List<String> getTaskIds() {
            return taskIds;
        }

        public List<SettlementResult> getTaskResults() {
            return taskResults;
        }

        public List<Double> getPacingMultipliers() {
            return pacingMultipliers;
        }

        public double getTotalBudget() {
            return totalBudget;
        }

        public double getTotalPayment() {
            return totalPayment;
        }

        public double getRemainingBudget() {
            return remainingBudget;
        }

        public double getTotalValue() {
            return totalValue;
        }

        public double getBudgetUtilization() {
            return budgetUtilization;
        }

        public boolean isBudgetFeasible() {
            return budgetFeasible;
        }

        public double getTotalPlatformUtility() {
            return totalPlatformUtility;
        }

        public double getTotalWorkerUtility() {
            return totalWorkerUtility;
        }

        public int getTotalWinners() {
            return totalWinners;
        }

        public double getIrSatisfactionRate() {
            return irSatisfactionRate;
        }
    }

    private static final class BidderEntry {
        final Bidder bidder;
        final double ratio;

        BidderEntry(Bidder bidder) {
            this.bidder = bidder;
            this.ratio = bidder.getUnitBid();
        }
    }

    /**
     * Settles a single task round using {@link Mode#STACKELBERG_POSTED_PRICE} with the given budget.
     *
     * @param bidders     participating bidders
     * @param budgetLimit budget ceiling
     * @return immutable {@link SettlementResult}
     */
    public SettlementResult settle(List<Bidder> bidders, double budgetLimit) {
        return settle(bidders, Config.builder()
                .mode(Mode.STACKELBERG_POSTED_PRICE)
                .budgetLimit(budgetLimit)
                .build());
    }

    /**
     * Settles a single task round under the specified {@link Config}.
     *
     * @param bidders participating bidders (null or empty returns an empty result)
     * @param config  mechanism configuration (defaults to {@link Mode#STACKELBERG_POSTED_PRICE} if null)
     * @return immutable {@link SettlementResult}
     */
    public SettlementResult settle(List<Bidder> bidders, Config config) {
        Config cfg = (config != null) ? config : Config.builder().build();
        double declaredBudget = cfg.getBudgetLimit();

        List<Bidder> validBidders = sanitizeBidders(bidders);
        if (validBidders.isEmpty()) {
            return buildResult(
                    cfg.getMode(),
                    Collections.<WinnerSettlement>emptyList(),
                    declaredBudget,
                    0.0,
                    0.0
            );
        }

        double effectiveBudget = declaredBudget;
        if (cfg.getMode() == Mode.ONLINE_DYNAMIC_BUDGET && Double.isFinite(declaredBudget)) {
            effectiveBudget = Math.min(declaredBudget, declaredBudget * cfg.getPacingMultiplier());
        }

        double effectiveReserveCap = resolveEffectiveReserveCap(cfg);
        double unitValuation = resolveEffectiveUnitValuation(
                validBidders,
                declaredBudget,
                cfg.getReserveUnitPrice(),
                cfg.getPlatformUnitValuation()
        );

        if (cfg.getMode() == Mode.FIRST_PRICE_BASELINE) {
            return settleFirstPrice(validBidders, declaredBudget, cfg.getMaxWinners(), effectiveReserveCap, unitValuation);
        }

        return settleCriticalThreshold(
                cfg.getMode(),
                validBidders,
                declaredBudget,
                effectiveBudget,
                cfg.getMaxWinners(),
                effectiveReserveCap,
                unitValuation
        );
    }

    /**
     * Sequentially settles arriving tasks under {@link Mode#ONLINE_DYNAMIC_BUDGET}, dynamically
     * pacing the shared {@code totalBudget} while preserving non-negative remaining budget,
     * Individual Rationality, and per-task Dominant-Strategy Incentive Compatibility.
     *
     * @param taskPools   ordered list of task bid pools
     * @param totalBudget total budget shared across all tasks ({@code >= 0})
     * @return aggregated {@link SequenceSettlementResult}
     */
    public SequenceSettlementResult settleSequence(List<TaskBidPool> taskPools, double totalBudget) {
        return settleSequence(taskPools, totalBudget, Config.builder()
                .mode(Mode.ONLINE_DYNAMIC_BUDGET)
                .budgetLimit(totalBudget)
                .build());
    }

    /**
     * Sequentially settles arriving tasks under {@link Mode#ONLINE_DYNAMIC_BUDGET} with base
     * configuration options (such as {@code reserveUnitPrice}, {@code platformUnitValuation},
     * and base {@code pacingMultiplier}).
     *
     * @param taskPools   ordered list of task bid pools
     * @param totalBudget total budget shared across all tasks ({@code >= 0})
     * @param baseConfig  optional base configuration
     * @return aggregated {@link SequenceSettlementResult}
     */
    public SequenceSettlementResult settleSequence(
            List<TaskBidPool> taskPools,
            double totalBudget,
            Config baseConfig) {
        if (Double.isNaN(totalBudget) || totalBudget < 0.0) {
            throw new IllegalArgumentException("totalBudget must be >= 0, got: " + totalBudget);
        }
        Config cfg = (baseConfig != null)
                ? baseConfig
                : Config.builder().mode(Mode.ONLINE_DYNAMIC_BUDGET).budgetLimit(totalBudget).build();

        if (taskPools == null || taskPools.isEmpty()) {
            return new SequenceSettlementResult(
                    Collections.<String>emptyList(),
                    Collections.<SettlementResult>emptyList(),
                    Collections.<Double>emptyList(),
                    totalBudget,
                    0.0,
                    totalBudget,
                    0.0,
                    0.0,
                    true,
                    0.0,
                    0.0,
                    0,
                    1.0
            );
        }

        int totalTasks = taskPools.size();
        double remaining = totalBudget;
        double cumulativePayment = 0.0;
        double cumulativeValue = 0.0;
        double cumulativePlatformUtility = 0.0;
        double cumulativeWorkerUtility = 0.0;
        int totalWinners = 0;
        int irSatisfiedWinners = 0;

        List<String> taskIds = new ArrayList<>(totalTasks);
        List<SettlementResult> results = new ArrayList<>(totalTasks);
        List<Double> pacingMultipliers = new ArrayList<>(totalTasks);

        for (int t = 0; t < totalTasks; t++) {
            TaskBidPool pool = taskPools.get(t);
            if (pool == null) {
                continue;
            }
            int remainingTasks = totalTasks - t;
            double pacing = computeOnlinePacingMultiplier(remaining, totalBudget, remainingTasks, totalTasks);
            double taskSliceBudget;
            if (!Double.isFinite(totalBudget)) {
                taskSliceBudget = pool.getTaskBudgetCap();
            } else if (remaining <= 0.0) {
                taskSliceBudget = 0.0;
            } else if (remainingTasks == 1) {
                taskSliceBudget = Math.min(remaining, pool.getTaskBudgetCap());
            } else {
                double evenShare = remaining / (double) remainingTasks;
                double pacedShare = evenShare * pacing * cfg.getPacingMultiplier();
                taskSliceBudget = Math.min(remaining, Math.min(pacedShare, pool.getTaskBudgetCap()));
            }
            if (taskSliceBudget < 0.0) {
                taskSliceBudget = 0.0;
            }

            Config.Builder taskCfg = Config.builder()
                    .mode(Mode.ONLINE_DYNAMIC_BUDGET)
                    .budgetLimit(taskSliceBudget)
                    .maxWinners(Math.min(cfg.getMaxWinners(), pool.getMaxWinners()))
                    .reserveUnitPrice(cfg.getReserveUnitPrice())
                    .pacingMultiplier(1.0);
            double poolVal = pool.getPlatformUnitValuation();
            if (!Double.isNaN(poolVal)) {
                taskCfg.platformUnitValuation(poolVal);
            } else if (!Double.isNaN(cfg.getPlatformUnitValuation())) {
                taskCfg.platformUnitValuation(cfg.getPlatformUnitValuation());
            }

            SettlementResult taskResult = settle(pool.getBidders(), taskCfg.build());
            taskIds.add(pool.getTaskId());
            results.add(taskResult);
            pacingMultipliers.add(Double.valueOf(pacing));

            cumulativePayment += taskResult.getTotalPayment();
            cumulativeValue += taskResult.getTotalValue();
            cumulativePlatformUtility += taskResult.getPlatformUtility();
            cumulativeWorkerUtility += taskResult.getTotalWorkerUtility();
            totalWinners += taskResult.getWinnerCount();
            for (WinnerSettlement ws : taskResult.getWinners()) {
                if (ws.getPayment() + IR_TOL >= ws.getTrueCost()) {
                    irSatisfiedWinners++;
                }
            }
            if (Double.isFinite(remaining)) {
                remaining = Math.max(0.0, totalBudget - cumulativePayment);
            }
        }

        double utilization = (Double.isFinite(totalBudget) && totalBudget > 0.0)
                ? (cumulativePayment / totalBudget)
                : 0.0;
        boolean feasible = !Double.isFinite(totalBudget) || (cumulativePayment <= totalBudget + IR_TOL);
        double irRate = totalWinners == 0 ? 1.0 : ((double) irSatisfiedWinners / (double) totalWinners);

        return new SequenceSettlementResult(
                taskIds,
                results,
                pacingMultipliers,
                totalBudget,
                cumulativePayment,
                remaining,
                cumulativeValue,
                utilization,
                feasible,
                cumulativePlatformUtility,
                cumulativeWorkerUtility,
                totalWinners,
                irRate
        );
    }

    /**
     * Resolves a consistent, finite platform marginal unit valuation used to compute
     * {@code platformUtility = unitValuation * totalValue - totalPayment}.
     *
     * <p>When {@code explicitUnitValuation} is finite and positive, it is used directly.
     * Otherwise, if {@code reserveUnitPrice} is finite and positive, it is used.
     * Otherwise, a deterministic market-scale reference valuation based solely on the
     * input bidder pool's median unit bid ({@code max(1.0, 2.0 * medianUnitBid)}) is returned
     * so all mechanisms evaluated on the same market pool are compared on an identical scale.</p>
     *
     * @param bidders               input bidder pool
     * @param budgetLimit           budget ceiling
     * @param reserveUnitPrice      optional reserve unit price (may be {@code +Infinity})
     * @param explicitUnitValuation optional explicit platform unit valuation (may be {@code NaN})
     * @return finite positive platform unit valuation
     */
    public static double resolveEffectiveUnitValuation(
            List<Bidder> bidders,
            double budgetLimit,
            double reserveUnitPrice,
            double explicitUnitValuation) {
        if (!Double.isNaN(explicitUnitValuation) && Double.isFinite(explicitUnitValuation)
                && explicitUnitValuation > 0.0) {
            return explicitUnitValuation;
        }
        if (Double.isFinite(reserveUnitPrice) && reserveUnitPrice > 0.0) {
            return reserveUnitPrice;
        }
        if (bidders == null || bidders.isEmpty()) {
            return 1.0;
        }
        double[] ratios = new double[bidders.size()];
        int count = 0;
        for (Bidder b : bidders) {
            if (b != null) {
                ratios[count++] = b.getUnitBid();
            }
        }
        if (count == 0) {
            return 1.0;
        }
        Arrays.sort(ratios, 0, count);
        double median = (count % 2 == 1)
                ? ratios[count / 2]
                : 0.5 * (ratios[count / 2 - 1] + ratios[count / 2]);
        double candidate = Math.max(1.0, 2.0 * median);
        if (!Double.isFinite(candidate) || candidate <= 0.0) {
            return 1.0;
        }
        return candidate;
    }

    private SettlementResult settleCriticalThreshold(
            Mode mode,
            List<Bidder> bidders,
            double declaredBudget,
            double effectiveBudget,
            int maxWinners,
            double effectiveReserveCap,
            double unitValuation) {
        List<BidderEntry> sorted = sortByUnitBid(bidders);
        int maxWin = Math.min(maxWinners, sorted.size());
        int winnerCount = selectMonotoneWinnerCount(sorted, maxWin, effectiveBudget, effectiveReserveCap);

        List<WinnerSettlement> settlements = new ArrayList<>(winnerCount);
        double maxPostedUnitPrice = 0.0;
        for (int i = 0; i < winnerCount; i++) {
            BidderEntry winner = sorted.get(i);
            double criticalUnitPrice = computeCriticalUnitPrice(
                    sorted,
                    i,
                    maxWin,
                    effectiveBudget,
                    effectiveReserveCap
            );
            double payment = criticalUnitPrice * winner.bidder.getQualityValue();
            double utility = payment - winner.bidder.getTrueCost();
            settlements.add(new WinnerSettlement(
                    winner.bidder.getBidderId(),
                    winner.bidder.getTrueCost(),
                    winner.bidder.getReportedBid(),
                    winner.bidder.getQualityValue(),
                    payment,
                    utility,
                    criticalUnitPrice
            ));
            if (criticalUnitPrice > maxPostedUnitPrice) {
                maxPostedUnitPrice = criticalUnitPrice;
            }
        }

        return buildResult(mode, settlements, declaredBudget, unitValuation, maxPostedUnitPrice);
    }

    private SettlementResult settleFirstPrice(
            List<Bidder> bidders,
            double budgetLimit,
            int maxWinners,
            double effectiveReserveCap,
            double unitValuation) {
        List<BidderEntry> sorted = sortByUnitBid(bidders);
        List<WinnerSettlement> settlements = new ArrayList<>();
        double runningPayment = 0.0;
        double maxUnitPrice = 0.0;

        for (BidderEntry entry : sorted) {
            if (settlements.size() >= maxWinners) {
                break;
            }
            if (Double.isFinite(effectiveReserveCap) && entry.ratio > effectiveReserveCap + EPSILON_TOL) {
                break;
            }
            double bid = entry.bidder.getReportedBid();
            if (Double.isFinite(budgetLimit) && runningPayment + bid > budgetLimit + EPSILON_TOL) {
                continue;
            }
            double payment = bid;
            double utility = payment - entry.bidder.getTrueCost();
            double unitPrice = entry.ratio;
            settlements.add(new WinnerSettlement(
                    entry.bidder.getBidderId(),
                    entry.bidder.getTrueCost(),
                    entry.bidder.getReportedBid(),
                    entry.bidder.getQualityValue(),
                    payment,
                    utility,
                    unitPrice
            ));
            runningPayment += payment;
            if (unitPrice > maxUnitPrice) {
                maxUnitPrice = unitPrice;
            }
        }

        return buildResult(Mode.FIRST_PRICE_BASELINE, settlements, budgetLimit, unitValuation, maxUnitPrice);
    }

    /**
     * Monotone proportional-share budget-feasible winner selection:
     * admits bidders in ascending order of {@code reportedBid / qualityValue} while
     * {@code ratio <= effectiveReserveCap} and {@code ratio * cumulativeValue <= budget}.
     */
    private int selectMonotoneWinnerCount(
            List<BidderEntry> sorted,
            int maxWin,
            double budget,
            double effectiveReserveCap) {
        int selected = 0;
        double cumulativeValue = 0.0;
        for (int idx = 0; idx < maxWin; idx++) {
            BidderEntry candidate = sorted.get(idx);
            if (Double.isFinite(effectiveReserveCap) && candidate.ratio > effectiveReserveCap + EPSILON_TOL) {
                break;
            }
            double nextCumValue = cumulativeValue + candidate.bidder.getQualityValue();
            if (Double.isFinite(budget)) {
                double maxAllowedRatio = budget / nextCumValue;
                if (candidate.ratio > maxAllowedRatio + EPSILON_TOL) {
                    break;
                }
            }
            cumulativeValue = nextCumValue;
            selected = idx + 1;
        }
        return selected;
    }

    /**
     * Computes the exact leave-one-out Myerson critical unit price for winner {@code winnerIdx}.
     *
     * <p>Holding all other bidders fixed, computes the supremum unit bid {@code p*} at which
     * {@code target} would still be selected by {@link #selectMonotoneWinnerCount}. Because
     * {@code target.reportedBid} is never read (except in the completely unconstrained monopoly
     * degenerate case where budget, reserve, and winner cap are all non-binding), the resulting
     * payment {@code p* * qualityValue} guarantees exact DSIC, IR, and budget feasibility.</p>
     */
    private double computeCriticalUnitPrice(
            List<BidderEntry> sorted,
            int winnerIdx,
            int maxWin,
            double budget,
            double effectiveReserveCap) {
        BidderEntry target = sorted.get(winnerIdx);
        double targetValue = target.bidder.getQualityValue();

        List<BidderEntry> others = new ArrayList<>(sorted.size() - 1);
        for (int i = 0; i < sorted.size(); i++) {
            if (i != winnerIdx) {
                others.add(sorted.get(i));
            }
        }

        double bestCriticalUnit = 0.0;
        boolean foundFinite = false;
        boolean unbounded = false;
        double cumOtherValue = 0.0;
        int maxRank = Math.min(maxWin, others.size() + 1);

        for (int rank = 1; rank <= maxRank; rank++) {
            double lowerUnit = 0.0;
            if (rank > 1) {
                BidderEntry prevOther = others.get(rank - 2);
                cumOtherValue += prevOther.bidder.getQualityValue();
                if (Double.isFinite(effectiveReserveCap) && prevOther.ratio > effectiveReserveCap + EPSILON_TOL) {
                    break;
                }
                if (Double.isFinite(budget)) {
                    double prevOwnCap = budget / cumOtherValue;
                    if (prevOther.ratio > prevOwnCap + EPSILON_TOL) {
                        break;
                    }
                    double rankBudgetCap = budget / (cumOtherValue + targetValue);
                    if (prevOther.ratio > rankBudgetCap + EPSILON_TOL) {
                        break;
                    }
                }
                lowerUnit = prevOther.ratio;
            }

            double upperUnit = Double.POSITIVE_INFINITY;
            if (Double.isFinite(effectiveReserveCap)) {
                upperUnit = Math.min(upperUnit, effectiveReserveCap);
            }
            if (Double.isFinite(budget)) {
                double budgetCap = budget / (cumOtherValue + targetValue);
                upperUnit = Math.min(upperUnit, budgetCap);
            }
            if (rank - 1 < others.size()) {
                BidderEntry displaced = others.get(rank - 1);
                upperUnit = Math.min(upperUnit, displaced.ratio);
            }

            if (upperUnit + EPSILON_TOL < lowerUnit) {
                continue;
            }

            if (Double.isFinite(upperUnit)) {
                if (!foundFinite || upperUnit > bestCriticalUnit) {
                    bestCriticalUnit = upperUnit;
                    foundFinite = true;
                }
            } else {
                unbounded = true;
            }
        }

        if (unbounded || !foundFinite) {
            return Math.max(bestCriticalUnit, target.ratio);
        }
        return bestCriticalUnit;
    }

    private SettlementResult buildResult(
            Mode mode,
            List<WinnerSettlement> winners,
            double budgetLimit,
            double unitValuation,
            double postedUnitPrice) {
        double totalPayment = 0.0;
        double totalValue = 0.0;
        double totalWorkerUtility = 0.0;
        int irSatisfied = 0;

        for (WinnerSettlement ws : winners) {
            totalPayment += ws.getPayment();
            totalValue += ws.getQualityValue();
            totalWorkerUtility += ws.getUtility();
            if (ws.getPayment() + IR_TOL >= ws.getTrueCost()) {
                irSatisfied++;
            }
        }

        double budgetUtilization = (Double.isFinite(budgetLimit) && budgetLimit > 0.0)
                ? (totalPayment / budgetLimit)
                : 0.0;
        boolean budgetFeasible = !Double.isFinite(budgetLimit) || (totalPayment <= budgetLimit + IR_TOL);
        double platformUtility = winners.isEmpty()
                ? 0.0
                : (unitValuation * totalValue - totalPayment);
        double avgWorkerUtility = winners.isEmpty()
                ? 0.0
                : (totalWorkerUtility / (double) winners.size());
        double irSatisfactionRate = winners.isEmpty()
                ? 1.0
                : ((double) irSatisfied / (double) winners.size());

        return new SettlementResult(
                mode,
                winners,
                totalPayment,
                totalValue,
                budgetLimit,
                budgetUtilization,
                budgetFeasible,
                platformUtility,
                totalWorkerUtility,
                avgWorkerUtility,
                irSatisfactionRate,
                winners.isEmpty() ? 0.0 : postedUnitPrice
        );
    }

    private static double computeOnlinePacingMultiplier(
            double remainingBudget,
            double totalBudget,
            int remainingTasks,
            int totalTasks) {
        if (!Double.isFinite(totalBudget) || totalBudget <= 0.0 || totalTasks <= 0 || remainingTasks <= 0) {
            return 1.0;
        }
        double expectedRemainingFrac = (double) remainingTasks / (double) totalTasks;
        double actualRemainingFrac = Math.max(0.0, remainingBudget) / totalBudget;
        double ratio = actualRemainingFrac / Math.max(1e-9, expectedRemainingFrac);
        return Math.max(0.5, Math.min(1.25, ratio));
    }

    private static double resolveEffectiveReserveCap(Config cfg) {
        double cap = cfg.getReserveUnitPrice();
        if (!Double.isNaN(cfg.getPlatformUnitValuation())
                && Double.isFinite(cfg.getPlatformUnitValuation())
                && cfg.getPlatformUnitValuation() > 0.0) {
            cap = Math.min(cap, cfg.getPlatformUnitValuation());
        }
        return cap;
    }

    private static List<Bidder> sanitizeBidders(List<Bidder> bidders) {
        if (bidders == null || bidders.isEmpty()) {
            return Collections.emptyList();
        }
        List<Bidder> valid = new ArrayList<>(bidders.size());
        for (Bidder bidder : bidders) {
            if (bidder != null) {
                valid.add(bidder);
            }
        }
        return valid;
    }

    private static List<BidderEntry> sortByUnitBid(List<Bidder> bidders) {
        List<BidderEntry> entries = new ArrayList<>(bidders.size());
        for (Bidder bidder : bidders) {
            entries.add(new BidderEntry(bidder));
        }
        Collections.sort(entries, new Comparator<BidderEntry>() {
            @Override
            public int compare(BidderEntry a, BidderEntry b) {
                int cmp = Double.compare(a.ratio, b.ratio);
                if (cmp != 0) {
                    return cmp;
                }
                return a.bidder.getBidderId().compareTo(b.bidder.getBidderId());
            }
        });
        return entries;
    }

    private static void validatePositiveFinite(double value, String name) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value <= 0.0) {
            throw new IllegalArgumentException(name + " must be finite and > 0, got: " + value);
        }
    }

    private static void validateNonNegativeFinite(double value, String name) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and >= 0, got: " + value);
        }
    }

    private static double normalizeZero(double value) {
        return value == 0.0 ? 0.0 : value;
    }
}
