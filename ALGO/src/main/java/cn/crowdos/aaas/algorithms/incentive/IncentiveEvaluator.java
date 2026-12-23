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

import cn.crowdos.aaas.algorithms.PrivacyTruthfulAuctionProvider;
import cn.crowdos.aaas.algorithms.StackelbergIncentiveProvider;
import cn.crowdos.aaas.algorithms.TruthfulAuctionMechanism;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Automated game-theoretic incentive evaluator auditing Individual Rationality (IR),
 * Budget Feasibility, and Dominant-Strategy Incentive Compatibility (DSIC / Truthfulness)
 * for {@link StackelbergIncentiveMechanism} (all modes) and {@link TruthfulAuctionMechanism}
 * ({@code PrivacyTruthfulAuction}).
 *
 * <p>For each bidder {@code i}, holds all other bidders truthful ({@code b_j = c_j}) and probes
 * unilateral bid deviations {@code b'_i = m * c_i} across deviation multipliers
 * {@code {0.5, 0.8, 0.95, 1.05, 1.2, 1.5, 2.0}}, computing exact manipulation regret
 * {@code regret_i = max(0, max_m u_i(b'_i; c_i) - u_i(c_i; c_i))}.</p>
 */
public class IncentiveEvaluator {

    /** Default unilateral bid-deviation multipliers probed during DSIC truthfulness auditing. */
    public static final double[] DEFAULT_DEVIATION_MULTIPLIERS =
            new double[]{0.5, 0.8, 0.95, 1.05, 1.2, 1.5, 2.0};

    /** Default numerical tolerance under which maximum regret is considered zero (DSIC satisfied). */
    public static final double DEFAULT_REGRET_TOLERANCE = 1e-6;

    private static final double IR_TOL = 1e-9;

    /** Standard comparison label for the non-truthful first-price control baseline. */
    public static final String FIRST_PRICE_BASELINE_NAME = "FirstPriceBaseline";

    /** Standard comparison label for the online dynamic budget pacing mode. */
    public static final String ONLINE_DYNAMIC_BUDGET_NAME = "OnlineDynamicBudget";

    private final StackelbergIncentiveMechanism stackelbergMechanism;
    private final TruthfulAuctionMechanism truthfulAuctionMechanism;
    private final double[] deviationMultipliers;
    private final double regretTolerance;

    public IncentiveEvaluator() {
        this(
                new StackelbergIncentiveMechanism(),
                new TruthfulAuctionMechanism(),
                DEFAULT_DEVIATION_MULTIPLIERS,
                DEFAULT_REGRET_TOLERANCE
        );
    }

    public IncentiveEvaluator(
            StackelbergIncentiveMechanism stackelbergMechanism,
            TruthfulAuctionMechanism truthfulAuctionMechanism) {
        this(
                stackelbergMechanism,
                truthfulAuctionMechanism,
                DEFAULT_DEVIATION_MULTIPLIERS,
                DEFAULT_REGRET_TOLERANCE
        );
    }

    public IncentiveEvaluator(
            StackelbergIncentiveMechanism stackelbergMechanism,
            TruthfulAuctionMechanism truthfulAuctionMechanism,
            double[] deviationMultipliers,
            double regretTolerance) {
        if (deviationMultipliers == null || deviationMultipliers.length == 0) {
            throw new IllegalArgumentException("deviationMultipliers must not be null or empty");
        }
        for (double m : deviationMultipliers) {
            if (Double.isNaN(m) || Double.isInfinite(m) || m < 0.0) {
                throw new IllegalArgumentException("Deviation multiplier must be finite and >= 0, got: " + m);
            }
        }
        if (Double.isNaN(regretTolerance) || Double.isInfinite(regretTolerance) || regretTolerance < 0.0) {
            throw new IllegalArgumentException("regretTolerance must be finite and >= 0, got: " + regretTolerance);
        }
        this.stackelbergMechanism = (stackelbergMechanism != null)
                ? stackelbergMechanism
                : new StackelbergIncentiveMechanism();
        this.truthfulAuctionMechanism = (truthfulAuctionMechanism != null)
                ? truthfulAuctionMechanism
                : new TruthfulAuctionMechanism();
        this.deviationMultipliers = Arrays.copyOf(deviationMultipliers, deviationMultipliers.length);
        this.regretTolerance = regretTolerance;
    }

    public double[] getDeviationMultipliers() {
        return Arrays.copyOf(deviationMultipliers, deviationMultipliers.length);
    }

    public double getRegretTolerance() {
        return regretTolerance;
    }

    /**
     * Per-bidder IR and unilateral deviation audit detail.
     */
    public static final class BidderAudit {
        private final String bidderId;
        private final double trueCost;
        private final double qualityValue;
        private final boolean wonWhenTruthful;
        private final double truthfulPayment;
        private final double truthfulUtility;
        private final boolean irSatisfied;
        private final double bestDeviationMultiplier;
        private final double bestDeviationUtility;
        private final double maxRegret;
        private final boolean truthful;

        public BidderAudit(
                String bidderId,
                double trueCost,
                double qualityValue,
                boolean wonWhenTruthful,
                double truthfulPayment,
                double truthfulUtility,
                boolean irSatisfied,
                double bestDeviationMultiplier,
                double bestDeviationUtility,
                double maxRegret,
                boolean truthful) {
            this.bidderId = bidderId;
            this.trueCost = trueCost;
            this.qualityValue = qualityValue;
            this.wonWhenTruthful = wonWhenTruthful;
            this.truthfulPayment = truthfulPayment;
            this.truthfulUtility = truthfulUtility;
            this.irSatisfied = irSatisfied;
            this.bestDeviationMultiplier = bestDeviationMultiplier;
            this.bestDeviationUtility = bestDeviationUtility;
            this.maxRegret = maxRegret;
            this.truthful = truthful;
        }

        public String getBidderId() {
            return bidderId;
        }

        public double getTrueCost() {
            return trueCost;
        }

        public double getQualityValue() {
            return qualityValue;
        }

        public boolean isWonWhenTruthful() {
            return wonWhenTruthful;
        }

        public double getTruthfulPayment() {
            return truthfulPayment;
        }

        public double getTruthfulUtility() {
            return truthfulUtility;
        }

        public boolean isIrSatisfied() {
            return irSatisfied;
        }

        public double getBestDeviationMultiplier() {
            return bestDeviationMultiplier;
        }

        public double getBestDeviationUtility() {
            return bestDeviationUtility;
        }

        public double getMaxRegret() {
            return maxRegret;
        }

        public boolean isTruthful() {
            return truthful;
        }
    }

    /**
     * Complete game-theoretic evaluation report for a single incentive mechanism.
     */
    public static final class IncentiveEvaluationReport {
        private final String mechanismName;
        private final int bidderCount;
        private final int winnerCount;
        private final double totalPayment;
        private final double totalValue;
        private final double budgetLimit;
        private final double budgetUtilization;
        private final boolean budgetFeasible;
        private final double platformUtility;
        private final double totalWorkerUtility;
        private final double avgWorkerUtility;
        private final double irSatisfactionRate;
        private final double maxTruthfulnessRegret;
        private final double avgTruthfulnessRegret;
        private final double truthfulnessPassRate;
        private final boolean incentiveCompatible;
        private final List<BidderAudit> perBidderAudits;

        public IncentiveEvaluationReport(
                String mechanismName,
                int bidderCount,
                int winnerCount,
                double totalPayment,
                double totalValue,
                double budgetLimit,
                double budgetUtilization,
                boolean budgetFeasible,
                double platformUtility,
                double totalWorkerUtility,
                double avgWorkerUtility,
                double irSatisfactionRate,
                double maxTruthfulnessRegret,
                double avgTruthfulnessRegret,
                double truthfulnessPassRate,
                boolean incentiveCompatible,
                List<BidderAudit> perBidderAudits) {
            this.mechanismName = mechanismName;
            this.bidderCount = bidderCount;
            this.winnerCount = winnerCount;
            this.totalPayment = totalPayment;
            this.totalValue = totalValue;
            this.budgetLimit = budgetLimit;
            this.budgetUtilization = budgetUtilization;
            this.budgetFeasible = budgetFeasible;
            this.platformUtility = platformUtility;
            this.totalWorkerUtility = totalWorkerUtility;
            this.avgWorkerUtility = avgWorkerUtility;
            this.irSatisfactionRate = irSatisfactionRate;
            this.maxTruthfulnessRegret = maxTruthfulnessRegret;
            this.avgTruthfulnessRegret = avgTruthfulnessRegret;
            this.truthfulnessPassRate = truthfulnessPassRate;
            this.incentiveCompatible = incentiveCompatible;
            this.perBidderAudits = Collections.unmodifiableList(new ArrayList<>(perBidderAudits));
        }

        public String getMechanismName() {
            return mechanismName;
        }

        public int getBidderCount() {
            return bidderCount;
        }

        public int getWinnerCount() {
            return winnerCount;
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

        public double getMaxTruthfulnessRegret() {
            return maxTruthfulnessRegret;
        }

        public double getAvgTruthfulnessRegret() {
            return avgTruthfulnessRegret;
        }

        public double getTruthfulnessPassRate() {
            return truthfulnessPassRate;
        }

        public boolean isIncentiveCompatible() {
            return incentiveCompatible;
        }

        public List<BidderAudit> getPerBidderAudits() {
            return perBidderAudits;
        }
    }

    /**
     * Audits {@link StackelbergIncentiveMechanism} in the given mode with the specified budget ceiling.
     *
     * @param mode        Stackelberg mechanism mode
     * @param bidders     participating bidders (true costs used as truthful baseline)
     * @param budgetLimit budget ceiling
     * @return complete {@link IncentiveEvaluationReport}
     */
    public IncentiveEvaluationReport evaluateStackelberg(
            StackelbergIncentiveMechanism.Mode mode,
            List<StackelbergIncentiveMechanism.Bidder> bidders,
            double budgetLimit) {
        StackelbergIncentiveMechanism.Mode resolvedMode =
                (mode != null) ? mode : StackelbergIncentiveMechanism.Mode.STACKELBERG_POSTED_PRICE;
        StackelbergIncentiveMechanism.Config cfg = StackelbergIncentiveMechanism.Config.builder()
                .mode(resolvedMode)
                .budgetLimit(budgetLimit)
                .build();
        return evaluateStackelberg(defaultMechanismName(resolvedMode), bidders, cfg);
    }

    /**
     * Audits {@link StackelbergIncentiveMechanism} in the given mode with explicit budget and max winners.
     *
     * @param mode        Stackelberg mechanism mode
     * @param bidders     participating bidders
     * @param budgetLimit budget ceiling
     * @param maxWinners  maximum number of winners
     * @return complete {@link IncentiveEvaluationReport}
     */
    public IncentiveEvaluationReport evaluateStackelberg(
            StackelbergIncentiveMechanism.Mode mode,
            List<StackelbergIncentiveMechanism.Bidder> bidders,
            double budgetLimit,
            int maxWinners) {
        StackelbergIncentiveMechanism.Mode resolvedMode =
                (mode != null) ? mode : StackelbergIncentiveMechanism.Mode.STACKELBERG_POSTED_PRICE;
        StackelbergIncentiveMechanism.Config cfg = StackelbergIncentiveMechanism.Config.builder()
                .mode(resolvedMode)
                .budgetLimit(budgetLimit)
                .maxWinners(maxWinners)
                .build();
        return evaluateStackelberg(defaultMechanismName(resolvedMode), bidders, cfg);
    }

    /**
     * Audits {@link StackelbergIncentiveMechanism} with a full {@link StackelbergIncentiveMechanism.Config}.
     *
     * @param bidders participating bidders
     * @param config  mechanism configuration
     * @return complete {@link IncentiveEvaluationReport}
     */
    public IncentiveEvaluationReport evaluateStackelberg(
            List<StackelbergIncentiveMechanism.Bidder> bidders,
            StackelbergIncentiveMechanism.Config config) {
        StackelbergIncentiveMechanism.Config cfg =
                (config != null) ? config : StackelbergIncentiveMechanism.Config.builder().build();
        return evaluateStackelberg(defaultMechanismName(cfg.getMode()), bidders, cfg);
    }

    /**
     * Audits {@link StackelbergIncentiveMechanism} under a custom report label and configuration.
     *
     * @param mechanismName report label
     * @param bidders       participating bidders
     * @param config        mechanism configuration
     * @return complete {@link IncentiveEvaluationReport}
     */
    public IncentiveEvaluationReport evaluateStackelberg(
            String mechanismName,
            List<StackelbergIncentiveMechanism.Bidder> bidders,
            StackelbergIncentiveMechanism.Config config) {
        StackelbergIncentiveMechanism.Config cfg =
                (config != null) ? config : StackelbergIncentiveMechanism.Config.builder().build();
        String label = (mechanismName == null || mechanismName.trim().isEmpty())
                ? defaultMechanismName(cfg.getMode())
                : mechanismName.trim();

        List<StackelbergIncentiveMechanism.Bidder> truthfulBidders = toTruthfulBidders(bidders);
        StackelbergIncentiveMechanism.SettlementResult baseline =
                stackelbergMechanism.settle(truthfulBidders, cfg);

        List<BidderAudit> audits = new ArrayList<>(truthfulBidders.size());
        double maxRegret = 0.0;
        double sumRegret = 0.0;
        int truthfulPassed = 0;

        for (int i = 0; i < truthfulBidders.size(); i++) {
            StackelbergIncentiveMechanism.Bidder target = truthfulBidders.get(i);
            double trueCost = target.getTrueCost();
            StackelbergIncentiveMechanism.WinnerSettlement truthWin =
                    baseline.findWinner(target.getBidderId());
            boolean wonWhenTruthful = (truthWin != null);
            double truthfulPayment = wonWhenTruthful ? truthWin.getPayment() : 0.0;
            double truthfulUtility = wonWhenTruthful ? (truthfulPayment - trueCost) : 0.0;
            boolean irSatisfied = !wonWhenTruthful || (truthfulPayment + IR_TOL >= trueCost);

            double bestMultiplier = 1.0;
            double bestDeviationUtility = truthfulUtility;

            for (double multiplier : deviationMultipliers) {
                double deviatedBid = trueCost * multiplier;
                List<StackelbergIncentiveMechanism.Bidder> manipulated = new ArrayList<>(truthfulBidders);
                manipulated.set(i, target.withReportedBid(deviatedBid));
                StackelbergIncentiveMechanism.SettlementResult devResult =
                        stackelbergMechanism.settle(manipulated, cfg);
                StackelbergIncentiveMechanism.WinnerSettlement devWin =
                        devResult.findWinner(target.getBidderId());
                double devUtility = (devWin != null) ? (devWin.getPayment() - trueCost) : 0.0;
                if (devUtility > bestDeviationUtility + 1e-12) {
                    bestDeviationUtility = devUtility;
                    bestMultiplier = multiplier;
                }
            }

            double regret = Math.max(0.0, bestDeviationUtility - truthfulUtility);
            boolean bidderTruthful = regret <= regretTolerance;
            if (bidderTruthful) {
                truthfulPassed++;
            }
            if (regret > maxRegret) {
                maxRegret = regret;
            }
            sumRegret += regret;

            audits.add(new BidderAudit(
                    target.getBidderId(),
                    trueCost,
                    target.getQualityValue(),
                    wonWhenTruthful,
                    truthfulPayment,
                    truthfulUtility,
                    irSatisfied,
                    bestMultiplier,
                    bestDeviationUtility,
                    regret,
                    bidderTruthful
            ));
        }

        int n = truthfulBidders.size();
        double avgRegret = (n == 0) ? 0.0 : (sumRegret / (double) n);
        double passRate = (n == 0) ? 1.0 : ((double) truthfulPassed / (double) n);
        boolean ic = maxRegret <= regretTolerance;

        return new IncentiveEvaluationReport(
                label,
                n,
                baseline.getWinnerCount(),
                baseline.getTotalPayment(),
                baseline.getTotalValue(),
                baseline.getBudgetLimit(),
                baseline.getBudgetUtilization(),
                baseline.isBudgetFeasible(),
                baseline.getPlatformUtility(),
                baseline.getTotalWorkerUtility(),
                baseline.getAvgWorkerUtility(),
                baseline.getIrSatisfactionRate(),
                maxRegret,
                avgRegret,
                passRate,
                ic,
                audits
        );
    }

    /**
     * Audits {@link TruthfulAuctionMechanism} ({@code PrivacyTruthfulAuction}) with budget limit
     * and up to {@code bidders.size()} winners.
     *
     * @param bidders     participating bidders
     * @param budgetLimit budget ceiling
     * @return complete {@link IncentiveEvaluationReport}
     */
    public IncentiveEvaluationReport evaluateTruthfulAuction(
            List<StackelbergIncentiveMechanism.Bidder> bidders,
            double budgetLimit) {
        int maxWinners = (bidders == null || bidders.isEmpty()) ? 1 : bidders.size();
        return evaluateTruthfulAuction(bidders, budgetLimit, maxWinners);
    }

    /**
     * Audits {@link TruthfulAuctionMechanism} ({@code PrivacyTruthfulAuction}) with explicit
     * budget ceiling and maximum winners.
     *
     * @param bidders     participating bidders
     * @param budgetLimit budget ceiling
     * @param maxWinners  maximum number of winners
     * @return complete {@link IncentiveEvaluationReport}
     */
    public IncentiveEvaluationReport evaluateTruthfulAuction(
            List<StackelbergIncentiveMechanism.Bidder> bidders,
            double budgetLimit,
            int maxWinners) {
        TruthfulAuctionMechanism.AuctionConfig cfg = TruthfulAuctionMechanism.AuctionConfig.builder()
                .budgetLimit(budgetLimit)
                .maxWinners(Math.max(1, maxWinners))
                .build();
        return evaluateTruthfulAuction(bidders, cfg);
    }

    /**
     * Audits {@link TruthfulAuctionMechanism} ({@code PrivacyTruthfulAuction}) under the given
     * {@link TruthfulAuctionMechanism.AuctionConfig}.
     *
     * @param bidders participating bidders
     * @param config  auction configuration (if null, defaults to budget-unconstrained single winner)
     * @return complete {@link IncentiveEvaluationReport}
     */
    public IncentiveEvaluationReport evaluateTruthfulAuction(
            List<StackelbergIncentiveMechanism.Bidder> bidders,
            TruthfulAuctionMechanism.AuctionConfig config) {
        List<StackelbergIncentiveMechanism.Bidder> truthfulBidders = toTruthfulBidders(bidders);
        TruthfulAuctionMechanism.AuctionConfig cfg = (config != null)
                ? config
                : TruthfulAuctionMechanism.AuctionConfig.builder()
                        .maxWinners(Math.max(1, truthfulBidders.size()))
                        .build();

        List<TruthfulAuctionMechanism.Bid> truthfulBids = toAuctionBids(truthfulBidders);
        TruthfulAuctionMechanism.AuctionResult baseline = truthfulAuctionMechanism.settle(truthfulBids, cfg);

        double budgetLimit = cfg.getBudgetLimit();
        double unitValuation = StackelbergIncentiveMechanism.resolveEffectiveUnitValuation(
                truthfulBidders,
                budgetLimit,
                Double.POSITIVE_INFINITY,
                Double.NaN
        );

        double totalWorkerUtility = 0.0;
        int irSatisfiedWinners = 0;
        for (StackelbergIncentiveMechanism.Bidder b : truthfulBidders) {
            TruthfulAuctionMechanism.WinnerSettlement ws = baseline.findWinner(b.getBidderId());
            if (ws != null) {
                totalWorkerUtility += (ws.getPayment() - b.getTrueCost());
                if (ws.getPayment() + IR_TOL >= b.getTrueCost()) {
                    irSatisfiedWinners++;
                }
            }
        }

        int winnerCount = baseline.getWinners().size();
        double totalPayment = baseline.getTotalPayment();
        double totalValue = baseline.getTotalValue();
        double budgetUtilization = (Double.isFinite(budgetLimit) && budgetLimit > 0.0)
                ? (totalPayment / budgetLimit)
                : 0.0;
        boolean budgetFeasible = !Double.isFinite(budgetLimit) || (totalPayment <= budgetLimit + IR_TOL);
        double platformUtility = (winnerCount == 0) ? 0.0 : (unitValuation * totalValue - totalPayment);
        double avgWorkerUtility = (winnerCount == 0) ? 0.0 : (totalWorkerUtility / (double) winnerCount);
        double irSatisfactionRate = (winnerCount == 0)
                ? 1.0
                : ((double) irSatisfiedWinners / (double) winnerCount);

        List<BidderAudit> audits = new ArrayList<>(truthfulBidders.size());
        double maxRegret = 0.0;
        double sumRegret = 0.0;
        int truthfulPassed = 0;

        for (int i = 0; i < truthfulBidders.size(); i++) {
            StackelbergIncentiveMechanism.Bidder target = truthfulBidders.get(i);
            double trueCost = target.getTrueCost();
            TruthfulAuctionMechanism.WinnerSettlement truthWin = baseline.findWinner(target.getBidderId());
            boolean wonWhenTruthful = (truthWin != null);
            double truthfulPayment = wonWhenTruthful ? truthWin.getPayment() : 0.0;
            double truthfulUtility = wonWhenTruthful ? (truthfulPayment - trueCost) : 0.0;
            boolean irSatisfied = !wonWhenTruthful || (truthfulPayment + IR_TOL >= trueCost);

            double bestMultiplier = 1.0;
            double bestDeviationUtility = truthfulUtility;

            for (double multiplier : deviationMultipliers) {
                double deviatedBid = trueCost * multiplier;
                List<TruthfulAuctionMechanism.Bid> manipulated = new ArrayList<>(truthfulBids);
                manipulated.set(i, new TruthfulAuctionMechanism.Bid(
                        target.getBidderId(),
                        deviatedBid,
                        target.getQualityValue()
                ));
                TruthfulAuctionMechanism.AuctionResult devResult =
                        truthfulAuctionMechanism.settle(manipulated, cfg);
                TruthfulAuctionMechanism.WinnerSettlement devWin = devResult.findWinner(target.getBidderId());
                double devUtility = (devWin != null) ? (devWin.getPayment() - trueCost) : 0.0;
                if (devUtility > bestDeviationUtility + 1e-12) {
                    bestDeviationUtility = devUtility;
                    bestMultiplier = multiplier;
                }
            }

            double regret = Math.max(0.0, bestDeviationUtility - truthfulUtility);
            boolean bidderTruthful = regret <= regretTolerance;
            if (bidderTruthful) {
                truthfulPassed++;
            }
            if (regret > maxRegret) {
                maxRegret = regret;
            }
            sumRegret += regret;

            audits.add(new BidderAudit(
                    target.getBidderId(),
                    trueCost,
                    target.getQualityValue(),
                    wonWhenTruthful,
                    truthfulPayment,
                    truthfulUtility,
                    irSatisfied,
                    bestMultiplier,
                    bestDeviationUtility,
                    regret,
                    bidderTruthful
            ));
        }

        int n = truthfulBidders.size();
        double avgRegret = (n == 0) ? 0.0 : (sumRegret / (double) n);
        double passRate = (n == 0) ? 1.0 : ((double) truthfulPassed / (double) n);
        boolean ic = maxRegret <= regretTolerance;

        return new IncentiveEvaluationReport(
                PrivacyTruthfulAuctionProvider.ALGO_NAME,
                n,
                winnerCount,
                totalPayment,
                totalValue,
                budgetLimit,
                budgetUtilization,
                budgetFeasible,
                platformUtility,
                totalWorkerUtility,
                avgWorkerUtility,
                irSatisfactionRate,
                maxRegret,
                avgRegret,
                passRate,
                ic,
                audits
        );
    }

    /**
     * Evaluates and compares {@code StackelbergIncentive}, {@code PrivacyTruthfulAuction},
     * and {@code FirstPriceBaseline} side-by-side on the exact same bidder pool and budget.
     *
     * @param bidders     participating bidders
     * @param budgetLimit budget ceiling
     * @return immutable list of three {@link IncentiveEvaluationReport}s in standard order
     */
    public List<IncentiveEvaluationReport> compareAllMechanisms(
            List<StackelbergIncentiveMechanism.Bidder> bidders,
            double budgetLimit) {
        int maxWinners = (bidders == null || bidders.isEmpty()) ? 1 : bidders.size();
        return compareAllMechanisms(bidders, budgetLimit, maxWinners);
    }

    /**
     * Evaluates and compares {@code StackelbergIncentive}, {@code PrivacyTruthfulAuction},
     * and {@code FirstPriceBaseline} side-by-side with an explicit winner cap.
     *
     * @param bidders     participating bidders
     * @param budgetLimit budget ceiling
     * @param maxWinners  maximum number of winners
     * @return immutable list of three {@link IncentiveEvaluationReport}s in standard order
     */
    public List<IncentiveEvaluationReport> compareAllMechanisms(
            List<StackelbergIncentiveMechanism.Bidder> bidders,
            double budgetLimit,
            int maxWinners) {
        int cap = Math.max(1, maxWinners);
        List<IncentiveEvaluationReport> reports = new ArrayList<>(3);
        reports.add(evaluateStackelberg(
                StackelbergIncentiveMechanism.Mode.STACKELBERG_POSTED_PRICE,
                bidders,
                budgetLimit,
                cap
        ));
        reports.add(evaluateTruthfulAuction(bidders, budgetLimit, cap));
        reports.add(evaluateStackelberg(
                StackelbergIncentiveMechanism.Mode.FIRST_PRICE_BASELINE,
                bidders,
                budgetLimit,
                cap
        ));
        return Collections.unmodifiableList(reports);
    }

    private static String defaultMechanismName(StackelbergIncentiveMechanism.Mode mode) {
        switch (mode) {
            case ONLINE_DYNAMIC_BUDGET:
                return ONLINE_DYNAMIC_BUDGET_NAME;
            case FIRST_PRICE_BASELINE:
                return FIRST_PRICE_BASELINE_NAME;
            case STACKELBERG_POSTED_PRICE:
            default:
                return StackelbergIncentiveProvider.ALGO_NAME;
        }
    }

    private static List<StackelbergIncentiveMechanism.Bidder> toTruthfulBidders(
            List<StackelbergIncentiveMechanism.Bidder> bidders) {
        if (bidders == null || bidders.isEmpty()) {
            return Collections.emptyList();
        }
        List<StackelbergIncentiveMechanism.Bidder> normalized = new ArrayList<>(bidders.size());
        for (StackelbergIncentiveMechanism.Bidder bidder : bidders) {
            if (bidder != null) {
                normalized.add(bidder.withReportedBid(bidder.getTrueCost()));
            }
        }
        return normalized;
    }

    private static List<TruthfulAuctionMechanism.Bid> toAuctionBids(
            List<StackelbergIncentiveMechanism.Bidder> bidders) {
        List<TruthfulAuctionMechanism.Bid> bids = new ArrayList<>(bidders.size());
        for (StackelbergIncentiveMechanism.Bidder bidder : bidders) {
            bids.add(new TruthfulAuctionMechanism.Bid(
                    bidder.getBidderId(),
                    bidder.getReportedBid(),
                    bidder.getQualityValue()
            ));
        }
        return bids;
    }
}
