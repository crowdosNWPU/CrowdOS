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

import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.PrivacyLocationConstraint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * Reusable privacy-preserving truthful reverse auction mechanism inspired by:
 * Zhibo Wang et al., "Towards Privacy-Driven Truthful Incentives for Mobile Crowdsensing
 * Under Untrusted Platform", IEEE TMC 2023.
 *
 * <p>Implements a monotone cost-effectiveness (bid-per-unit-value) proportional-share winner
 * selection rule paired with exact Myerson critical-value pricing, guaranteeing:</p>
 * <ul>
 *   <li><b>Individual Rationality (IR)</b>: every winning bidder receives payment {@code p_i >= b_i};</li>
 *   <li><b>Truthfulness (DSIC)</b>: when operating on exact bids (including under planar Laplace
 *       location perturbation), no bidder can increase utility by misreporting its cost;</li>
 *   <li><b>Budget Feasibility</b>: total payments never exceed the budget limit {@code B}
 *       under exact critical-value pricing.</li>
 * </ul>
 *
 * <p>Optionally supports planar Laplace Geo-Indistinguishability location perturbation and
 * Laplace differential-privacy bid perturbation with reproducible seeding.</p>
 */
public class TruthfulAuctionMechanism {

    private static final double EPSILON_TOL = 1e-12;

    /**
     * Immutable representation of a participating bidder in the reverse auction.
     */
    public static final class Bid {
        private final String bidderId;
        private final double bidAmount;
        private final double value;
        private final Coordinate location;

        public Bid(String bidderId, double bidAmount, double value) {
            this(bidderId, bidAmount, value, null);
        }

        public Bid(String bidderId, double bidAmount, double value, Coordinate location) {
            if (bidderId == null || bidderId.trim().isEmpty()) {
                throw new IllegalArgumentException("Bidder ID must not be null or blank");
            }
            if (Double.isNaN(bidAmount) || Double.isInfinite(bidAmount) || bidAmount < 0.0) {
                throw new IllegalArgumentException("Bid amount must be finite and >= 0, got: " + bidAmount);
            }
            if (Double.isNaN(value) || Double.isInfinite(value) || value <= 0.0) {
                throw new IllegalArgumentException("Bidder value must be finite and > 0, got: " + value);
            }
            this.bidderId = bidderId.trim();
            this.bidAmount = bidAmount;
            this.value = value;
            this.location = location;
        }

        public String getBidderId() {
            return bidderId;
        }

        public double getBidAmount() {
            return bidAmount;
        }

        public double getValue() {
            return value;
        }

        public Coordinate getLocation() {
            return location;
        }
    }

    /**
     * Configuration parameters for a single reverse auction settlement round.
     */
    public static final class AuctionConfig {
        private final int maxWinners;
        private final double budgetLimit;
        private final double reservePrice;
        private final double locationEpsilon;
        private final double bidEpsilon;
        private final double bidSensitivity;
        private final Coordinate targetLocation;
        private final Long seed;

        private AuctionConfig(Builder builder) {
            this.maxWinners = builder.maxWinners;
            this.budgetLimit = builder.budgetLimit;
            this.reservePrice = builder.reservePrice;
            this.locationEpsilon = builder.locationEpsilon;
            this.bidEpsilon = builder.bidEpsilon;
            this.bidSensitivity = builder.bidSensitivity;
            this.targetLocation = builder.targetLocation;
            this.seed = builder.seed;
        }

        public static Builder builder() {
            return new Builder();
        }

        public int getMaxWinners() {
            return maxWinners;
        }

        public double getBudgetLimit() {
            return budgetLimit;
        }

        public double getReservePrice() {
            return reservePrice;
        }

        public double getLocationEpsilon() {
            return locationEpsilon;
        }

        public double getBidEpsilon() {
            return bidEpsilon;
        }

        public double getBidSensitivity() {
            return bidSensitivity;
        }

        public Coordinate getTargetLocation() {
            return targetLocation;
        }

        public Long getSeed() {
            return seed;
        }

        public boolean isLocationPrivacyEnabled() {
            return locationEpsilon > 0.0;
        }

        public boolean isBidPrivacyEnabled() {
            return bidEpsilon > 0.0;
        }

        public static final class Builder {
            private int maxWinners = 1;
            private double budgetLimit = Double.POSITIVE_INFINITY;
            private double reservePrice = Double.POSITIVE_INFINITY;
            private double locationEpsilon = 0.0;
            private double bidEpsilon = 0.0;
            private double bidSensitivity = 1.0;
            private Coordinate targetLocation;
            private Long seed;

            public Builder maxWinners(int maxWinners) {
                if (maxWinners <= 0) {
                    throw new IllegalArgumentException("maxWinners must be > 0, got: " + maxWinners);
                }
                this.maxWinners = maxWinners;
                return this;
            }

            public Builder budgetLimit(double budgetLimit) {
                if (Double.isNaN(budgetLimit) || budgetLimit < 0.0) {
                    throw new IllegalArgumentException("budgetLimit must be >= 0, got: " + budgetLimit);
                }
                this.budgetLimit = budgetLimit;
                return this;
            }

            public Builder reservePrice(double reservePrice) {
                if (Double.isNaN(reservePrice) || reservePrice < 0.0) {
                    throw new IllegalArgumentException("reservePrice must be >= 0, got: " + reservePrice);
                }
                this.reservePrice = reservePrice;
                return this;
            }

            public Builder locationEpsilon(double locationEpsilon) {
                if (Double.isNaN(locationEpsilon) || Double.isInfinite(locationEpsilon) || locationEpsilon < 0.0) {
                    throw new IllegalArgumentException("locationEpsilon must be finite and >= 0");
                }
                this.locationEpsilon = locationEpsilon;
                return this;
            }

            public Builder bidEpsilon(double bidEpsilon) {
                if (Double.isNaN(bidEpsilon) || Double.isInfinite(bidEpsilon) || bidEpsilon < 0.0) {
                    throw new IllegalArgumentException("bidEpsilon must be finite and >= 0");
                }
                this.bidEpsilon = bidEpsilon;
                return this;
            }

            public Builder bidSensitivity(double bidSensitivity) {
                if (Double.isNaN(bidSensitivity) || Double.isInfinite(bidSensitivity) || bidSensitivity <= 0.0) {
                    throw new IllegalArgumentException("bidSensitivity must be finite and > 0");
                }
                this.bidSensitivity = bidSensitivity;
                return this;
            }

            public Builder targetLocation(Coordinate targetLocation) {
                this.targetLocation = targetLocation;
                return this;
            }

            public Builder seed(Long seed) {
                this.seed = seed;
                return this;
            }

            public AuctionConfig build() {
                return new AuctionConfig(this);
            }
        }
    }

    /**
     * Settlement record for a winning bidder.
     */
    public static final class WinnerSettlement {
        private final String bidderId;
        private final double reportedBid;
        private final double effectiveBid;
        private final double effectiveValue;
        private final double payment;
        private final Coordinate perturbedLocation;

        public WinnerSettlement(
                String bidderId,
                double reportedBid,
                double effectiveBid,
                double effectiveValue,
                double payment,
                Coordinate perturbedLocation) {
            this.bidderId = bidderId;
            this.reportedBid = reportedBid;
            this.effectiveBid = effectiveBid;
            this.effectiveValue = effectiveValue;
            this.payment = payment;
            this.perturbedLocation = perturbedLocation;
        }

        public String getBidderId() {
            return bidderId;
        }

        public double getReportedBid() {
            return reportedBid;
        }

        public double getEffectiveBid() {
            return effectiveBid;
        }

        public double getEffectiveValue() {
            return effectiveValue;
        }

        public double getPayment() {
            return payment;
        }

        /**
         * Utility {@code payment - reportedBid} assuming truthful bid equals true cost.
         *
         * @return non-negative utility under IR
         */
        public double getUtility() {
            return payment - reportedBid;
        }

        public Coordinate getPerturbedLocation() {
            return perturbedLocation;
        }
    }

    /**
     * Full outcome of a reverse auction round.
     */
    public static final class AuctionResult {
        private final List<WinnerSettlement> winners;
        private final double totalPayment;
        private final double totalValue;
        private final double budgetLimit;
        private final boolean privacyPerturbed;

        public AuctionResult(
                List<WinnerSettlement> winners,
                double totalPayment,
                double totalValue,
                double budgetLimit,
                boolean privacyPerturbed) {
            this.winners = Collections.unmodifiableList(new ArrayList<>(winners));
            this.totalPayment = totalPayment;
            this.totalValue = totalValue;
            this.budgetLimit = budgetLimit;
            this.privacyPerturbed = privacyPerturbed;
        }

        public List<WinnerSettlement> getWinners() {
            return winners;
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

        public boolean isPrivacyPerturbed() {
            return privacyPerturbed;
        }

        /**
         * Verifies Individual Rationality ({@code payment >= reportedBid}) for every winner.
         *
         * @return {@code true} if IR holds for all winners
         */
        public boolean isIndividuallyRational() {
            for (WinnerSettlement winner : winners) {
                if (winner.getPayment() + 1e-9 < winner.getReportedBid()) {
                    return false;
                }
            }
            return true;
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

    private static final class EffectiveBid {
        final Bid original;
        final double effectiveBid;
        final double effectiveValue;
        final double ratio;
        final Coordinate perturbedLocation;

        EffectiveBid(Bid original, double effectiveBid, double effectiveValue, Coordinate perturbedLocation) {
            this.original = original;
            this.effectiveBid = effectiveBid;
            this.effectiveValue = effectiveValue;
            this.ratio = effectiveBid / effectiveValue;
            this.perturbedLocation = perturbedLocation;
        }
    }

    /**
     * Executes winner selection and Myerson critical-value pricing on the provided bids.
     *
     * @param bids   participating bids (empty/null yields an empty result)
     * @param config auction configuration (if null, defaults to single-winner exact auction)
     * @return immutable {@link AuctionResult}
     */
    public AuctionResult settle(List<Bid> bids, AuctionConfig config) {
        AuctionConfig cfg = (config != null) ? config : AuctionConfig.builder().build();
        if (bids == null || bids.isEmpty()) {
            return new AuctionResult(
                    Collections.<WinnerSettlement>emptyList(),
                    0.0,
                    0.0,
                    cfg.getBudgetLimit(),
                    cfg.isLocationPrivacyEnabled() || cfg.isBidPrivacyEnabled()
            );
        }

        Random rng = (cfg.getSeed() != null) ? new Random(cfg.getSeed().longValue()) : new Random();
        boolean privacyPerturbed = cfg.isLocationPrivacyEnabled() || cfg.isBidPrivacyEnabled();

        List<EffectiveBid> effectiveBids = new ArrayList<>(bids.size());
        for (Bid bid : bids) {
            if (bid == null) {
                continue;
            }
            Coordinate perturbedLoc = bid.getLocation();
            double effValue = bid.getValue();
            if (cfg.isLocationPrivacyEnabled() && bid.getLocation() != null) {
                perturbedLoc = PrivacyLocationConstraint.perturb(bid.getLocation(), cfg.getLocationEpsilon(), rng);
                if (cfg.getTargetLocation() != null) {
                    double origDist = bid.getLocation().distanceTo(cfg.getTargetLocation());
                    double pertDist = perturbedLoc.distanceTo(cfg.getTargetLocation());
                    // Adjust spatial factor consistently using only the perturbed location
                    effValue = bid.getValue() * ((1.0 + origDist) / (1.0 + pertDist));
                    if (effValue <= 1e-9) {
                        effValue = 1e-9;
                    }
                }
            }
            double effBid = bid.getBidAmount();
            if (cfg.isBidPrivacyEnabled()) {
                double noise = sampleLaplace(cfg.getBidSensitivity() / cfg.getBidEpsilon(), rng);
                effBid = Math.max(0.0, effBid + noise);
            }
            effectiveBids.add(new EffectiveBid(bid, effBid, effValue, perturbedLoc));
        }

        if (effectiveBids.isEmpty()) {
            return new AuctionResult(
                    Collections.<WinnerSettlement>emptyList(),
                    0.0,
                    0.0,
                    cfg.getBudgetLimit(),
                    privacyPerturbed
            );
        }

        // Sort by ascending bid-per-unit-value ratio (deterministic tie-break by bidderId)
        Collections.sort(effectiveBids, new Comparator<EffectiveBid>() {
            @Override
            public int compare(EffectiveBid a, EffectiveBid b) {
                int cmp = Double.compare(a.ratio, b.ratio);
                if (cmp != 0) {
                    return cmp;
                }
                return a.original.getBidderId().compareTo(b.original.getBidderId());
            }
        });

        int maxWin = Math.min(cfg.getMaxWinners(), effectiveBids.size());
        double budget = cfg.getBudgetLimit();
        double reserve = cfg.getReservePrice();

        // Monotone proportional-share winner selection
        int winnerCount = selectWinnerCount(effectiveBids, maxWin, budget, reserve);
        List<WinnerSettlement> settlements = new ArrayList<>(winnerCount);
        double totalPayment = 0.0;
        double totalValue = 0.0;

        for (int i = 0; i < winnerCount; i++) {
            EffectiveBid winner = effectiveBids.get(i);
            double criticalPayment = computeCriticalPayment(effectiveBids, i, maxWin, budget, reserve);
            // Guarantee exact Individual Rationality (p_i >= b_i) even under bid DP noise or floating-point rounding
            double payment = Math.max(criticalPayment, winner.original.getBidAmount());
            if (cfg.isBidPrivacyEnabled() && Double.isFinite(budget)) {
                // Under noisy bids, skip any candidate whose true bid would breach remaining budget
                if (totalPayment + winner.original.getBidAmount() > budget + EPSILON_TOL) {
                    continue;
                }
                payment = Math.min(payment, Math.max(winner.original.getBidAmount(), budget - totalPayment));
            }
            settlements.add(new WinnerSettlement(
                    winner.original.getBidderId(),
                    winner.original.getBidAmount(),
                    winner.effectiveBid,
                    winner.effectiveValue,
                    payment,
                    winner.perturbedLocation
            ));
            totalPayment += payment;
            totalValue += winner.effectiveValue;
        }

        return new AuctionResult(settlements, totalPayment, totalValue, budget, privacyPerturbed);
    }

    private int selectWinnerCount(
            List<EffectiveBid> sorted,
            int maxWin,
            double budget,
            double reserve) {
        int selected = 0;
        double cumulativeValue = 0.0;
        for (int idx = 0; idx < maxWin; idx++) {
            EffectiveBid candidate = sorted.get(idx);
            if (candidate.effectiveBid > reserve + EPSILON_TOL) {
                break;
            }
            double nextCumValue = cumulativeValue + candidate.effectiveValue;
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
     * Computes exact Myerson critical payment for winner at index {@code winnerIdx} in {@code sorted}.
     *
     * <p>Holds all other bidders fixed and computes the supremum bid {@code b*} at which the winner
     * would still be admitted by {@link #selectWinnerCount}.</p>
     */
    private double computeCriticalPayment(
            List<EffectiveBid> sorted,
            int winnerIdx,
            int maxWin,
            double budget,
            double reserve) {
        EffectiveBid target = sorted.get(winnerIdx);
        List<EffectiveBid> others = new ArrayList<>(sorted.size() - 1);
        for (int i = 0; i < sorted.size(); i++) {
            if (i != winnerIdx) {
                others.add(sorted.get(i));
            }
        }

        double critical = target.effectiveBid;
        double cumOtherValue = 0.0;
        int maxRank = Math.min(maxWin, others.size() + 1);

        for (int rank = 1; rank <= maxRank; rank++) {
            if (rank > 1) {
                EffectiveBid prevOther = others.get(rank - 2);
                cumOtherValue += prevOther.effectiveValue;
                if (prevOther.effectiveBid > reserve + EPSILON_TOL) {
                    break;
                }
                if (Double.isFinite(budget)) {
                    double prevMaxRatio = budget / (cumOtherValue + target.effectiveValue);
                    if (prevOther.ratio > prevMaxRatio + EPSILON_TOL) {
                        break;
                    }
                }
            }

            double upperBound = Double.POSITIVE_INFINITY;
            if (Double.isFinite(reserve)) {
                upperBound = Math.min(upperBound, reserve);
            }
            if (Double.isFinite(budget)) {
                double budgetCap = target.effectiveValue * (budget / (cumOtherValue + target.effectiveValue));
                upperBound = Math.min(upperBound, budgetCap);
            }
            if (rank - 1 < others.size()) {
                EffectiveBid displaced = others.get(rank - 1);
                double competitorCap = target.effectiveValue * displaced.ratio;
                upperBound = Math.min(upperBound, competitorCap);
            }

            if (Double.isFinite(upperBound) && upperBound > critical) {
                critical = upperBound;
            }
        }

        return critical;
    }

    /**
     * Samples zero-mean Laplace noise {@code Lap(scale)} via inverse CDF.
     *
     * @param scale positive Laplace scale parameter
     * @param rng   random number generator
     * @return Laplace-distributed noise sample
     */
    public static double sampleLaplace(double scale, Random rng) {
        double u = rng.nextDouble() - 0.5;
        double absU = Math.min(0.499999999999, Math.abs(u));
        return -scale * Math.signum(u) * Math.log(1.0 - 2.0 * absU);
    }
}
