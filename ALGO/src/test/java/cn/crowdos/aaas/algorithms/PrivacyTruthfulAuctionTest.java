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

import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.constraint.PrivacyLocationConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PrivacyTruthfulAuctionTest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(PrivacyTruthfulAuctionProvider.ALGO_NAME);
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testIndividualRationalityBudgetFeasibilityAndCriticalPayment() {
        TruthfulAuctionMechanism mechanism = new TruthfulAuctionMechanism();
        List<TruthfulAuctionMechanism.Bid> bids = Arrays.asList(
                new TruthfulAuctionMechanism.Bid("w1", 2.0, 1.0),
                new TruthfulAuctionMechanism.Bid("w2", 3.0, 1.0),
                new TruthfulAuctionMechanism.Bid("w3", 6.0, 1.0),
                new TruthfulAuctionMechanism.Bid("w4", 9.0, 1.0)
        );
        TruthfulAuctionMechanism.AuctionConfig config = TruthfulAuctionMechanism.AuctionConfig.builder()
                .maxWinners(2)
                .budgetLimit(10.0)
                .build();

        TruthfulAuctionMechanism.AuctionResult result = mechanism.settle(bids, config);
        assertEquals(2, result.getWinners().size());
        assertTrue(result.isIndividuallyRational());
        assertFalse(result.isPrivacyPerturbed());
        assertTrue(result.getTotalPayment() <= 10.0 + 1e-9);

        TruthfulAuctionMechanism.WinnerSettlement s1 = result.findWinner("w1");
        TruthfulAuctionMechanism.WinnerSettlement s2 = result.findWinner("w2");
        assertNotNull(s1);
        assertNotNull(s2);
        assertEquals(5.0, s1.getPayment(), 1e-9);
        assertEquals(5.0, s2.getPayment(), 1e-9);
        assertTrue(s1.getPayment() >= s1.getReportedBid());
        assertTrue(s2.getPayment() >= s2.getReportedBid());
    }

    @Test
    void testStrictTruthfulnessDominantStrategyIncentiveCompatibility() {
        TruthfulAuctionMechanism mechanism = new TruthfulAuctionMechanism();
        // Heterogeneous values + multi-winner + budget constraint
        List<TruthfulAuctionMechanism.Bid> trueBids = Arrays.asList(
                new TruthfulAuctionMechanism.Bid("b1", 1.5, 1.0),
                new TruthfulAuctionMechanism.Bid("b2", 4.0, 2.0),
                new TruthfulAuctionMechanism.Bid("b3", 5.5, 1.5),
                new TruthfulAuctionMechanism.Bid("b4", 7.0, 1.0),
                new TruthfulAuctionMechanism.Bid("b5", 11.0, 1.2)
        );
        TruthfulAuctionMechanism.AuctionConfig config = TruthfulAuctionMechanism.AuctionConfig.builder()
                .maxWinners(3)
                .budgetLimit(14.0)
                .build();

        TruthfulAuctionMechanism.AuctionResult truthfulResult = mechanism.settle(trueBids, config);
        assertTrue(truthfulResult.isIndividuallyRational());
        assertTrue(truthfulResult.getTotalPayment() <= 14.0 + 1e-9);

        double[] misreportFactors = new double[]{0.0, 0.25, 0.5, 0.85, 0.99, 1.01, 1.2, 1.5, 2.5, 5.0};
        for (int i = 0; i < trueBids.size(); i++) {
            TruthfulAuctionMechanism.Bid truthfulBid = trueBids.get(i);
            double trueCost = truthfulBid.getBidAmount();
            TruthfulAuctionMechanism.WinnerSettlement truthfulWin =
                    truthfulResult.findWinner(truthfulBid.getBidderId());
            double truthfulUtility = (truthfulWin == null) ? 0.0 : (truthfulWin.getPayment() - trueCost);
            assertTrue(truthfulUtility >= -1e-9, "Truthful utility must be >= 0 (IR)");

            for (double factor : misreportFactors) {
                List<TruthfulAuctionMechanism.Bid> manipulated = new ArrayList<>(trueBids);
                manipulated.set(i, new TruthfulAuctionMechanism.Bid(
                        truthfulBid.getBidderId(),
                        trueCost * factor,
                        truthfulBid.getValue()
                ));
                TruthfulAuctionMechanism.AuctionResult manipResult = mechanism.settle(manipulated, config);
                TruthfulAuctionMechanism.WinnerSettlement manipWin =
                        manipResult.findWinner(truthfulBid.getBidderId());
                double manipUtility = (manipWin == null) ? 0.0 : (manipWin.getPayment() - trueCost);

                assertTrue(manipUtility <= truthfulUtility + 1e-9,
                        "Truthfulness violated for " + truthfulBid.getBidderId()
                                + " at factor " + factor + ": manip=" + manipUtility + " > truthful=" + truthfulUtility);
            }
        }
    }

    @Test
    void testDifferentialPrivacyLocationAndBidPerturbationWithDeterministicSeed() {
        TruthfulAuctionMechanism mechanism = new TruthfulAuctionMechanism();
        Coordinate target = new Coordinate(10.0, 10.0);
        List<TruthfulAuctionMechanism.Bid> bids = Arrays.asList(
                new TruthfulAuctionMechanism.Bid("w1", 3.0, 1.0, new Coordinate(10.5, 10.2)),
                new TruthfulAuctionMechanism.Bid("w2", 5.0, 1.0, new Coordinate(12.0, 11.0)),
                new TruthfulAuctionMechanism.Bid("w3", 8.0, 1.0, new Coordinate(15.0, 15.0))
        );

        TruthfulAuctionMechanism.AuctionConfig dpConfig = TruthfulAuctionMechanism.AuctionConfig.builder()
                .maxWinners(2)
                .budgetLimit(15.0)
                .locationEpsilon(1.0)
                .bidEpsilon(2.0)
                .bidSensitivity(1.0)
                .targetLocation(target)
                .seed(Long.valueOf(42L))
                .build();

        TruthfulAuctionMechanism.AuctionResult run1 = mechanism.settle(bids, dpConfig);
        TruthfulAuctionMechanism.AuctionResult run2 = mechanism.settle(bids, dpConfig);

        assertTrue(run1.isPrivacyPerturbed());
        assertTrue(run1.isIndividuallyRational());
        assertEquals(run1.getWinners().size(), run2.getWinners().size());
        assertEquals(run1.getTotalPayment(), run2.getTotalPayment(), 1e-9);
        assertFalse(run1.getWinners().isEmpty());

        TruthfulAuctionMechanism.WinnerSettlement firstWinner = run1.getWinners().get(0);
        assertNotNull(firstWinner.getPerturbedLocation());
        assertNotEquals(new Coordinate(10.5, 10.2), firstWinner.getPerturbedLocation());
        assertTrue(firstWinner.getPayment() >= firstWinner.getReportedBid() - 1e-9);
    }

    @Test
    void testKernelIntegrationWithPrivacyLocationConstraintAndPoiConstraint() {
        TestParticipant cheapNear = TestParticipant.builder("cheap-near")
                .location(10.1, 10.1).cost(4.0).reliability(0.95).build();
        TestParticipant expensiveNear = TestParticipant.builder("expensive-near")
                .location(10.0, 10.0).cost(12.0).reliability(0.95).build();
        TestParticipant outOfBudget = TestParticipant.builder("over-budget")
                .location(10.0, 10.0).cost(50.0).reliability(1.0).build();

        kernel.registerParticipant(cheapNear);
        kernel.registerParticipant(expensiveNear);
        kernel.registerParticipant(outOfBudget);

        // Task using PrivacyLocationConstraint + BudgetConstraint
        Task privacyTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new PrivacyLocationConstraint(new Coordinate(10.0, 10.0), 2.0, 15.0, 123L),
                        new BudgetConstraint(15.0)),
                Task.TaskDistributionType.ASSIGNMENT);

        List<Participant> assigned = kernel.getTaskAssignmentScheme(privacyTask);
        assertEquals(1, assigned.size());
        assertEquals(cheapNear, assigned.get(0));

        PrivacyTruthfulAuctionFactory factory = new PrivacyTruthfulAuctionFactory(kernel.getSystemResourceCollection());
        TruthfulAuctionMechanism.AuctionResult settlement = factory.settleTask(privacyTask);
        assertTrue(settlement.isPrivacyPerturbed());
        assertTrue(settlement.isIndividuallyRational());
        assertEquals(1, settlement.getWinners().size());
        assertTrue(settlement.getTotalPayment() >= 4.0 - 1e-9);
        assertTrue(settlement.getTotalPayment() <= 15.0 + 1e-9);

        // Task using standard POIConstraint + BudgetConstraint
        Task poiTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(10.0, 10.0), 15.0),
                        new BudgetConstraint(15.0)),
                Task.TaskDistributionType.ASSIGNMENT);
        List<Participant> poiAssigned = kernel.getTaskAssignmentScheme(poiTask);
        assertEquals(Collections.singletonList(cheapNear), poiAssigned);
    }

    @Test
    void testEdgeCasesEmptyBidsAllAboveBudgetZeroBidAndValidation() {
        TruthfulAuctionMechanism mechanism = new TruthfulAuctionMechanism();
        TruthfulAuctionMechanism.AuctionResult empty = mechanism.settle(
                Collections.<TruthfulAuctionMechanism.Bid>emptyList(), null
        );
        assertTrue(empty.getWinners().isEmpty());
        assertEquals(0.0, empty.getTotalPayment(), 1e-9);

        // All bids exceed budget
        TruthfulAuctionMechanism.AuctionResult overBudget = mechanism.settle(
                Collections.singletonList(new TruthfulAuctionMechanism.Bid("b1", 20.0, 1.0)),
                TruthfulAuctionMechanism.AuctionConfig.builder().budgetLimit(5.0).build()
        );
        assertTrue(overBudget.getWinners().isEmpty());

        // Zero bid handled safely
        TruthfulAuctionMechanism.AuctionResult zeroBid = mechanism.settle(
                Arrays.asList(
                        new TruthfulAuctionMechanism.Bid("b0", 0.0, 1.0),
                        new TruthfulAuctionMechanism.Bid("b1", 4.0, 1.0)),
                TruthfulAuctionMechanism.AuctionConfig.builder().maxWinners(1).budgetLimit(10.0).build()
        );
        assertEquals(1, zeroBid.getWinners().size());
        assertEquals("b0", zeroBid.getWinners().get(0).getBidderId());
        assertEquals(4.0, zeroBid.getWinners().get(0).getPayment(), 1e-9);

        assertThrows(IllegalArgumentException.class, () -> new TruthfulAuctionMechanism.Bid("", 1.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new TruthfulAuctionMechanism.Bid("b", -1.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> new TruthfulAuctionMechanism.Bid("b", 1.0, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> TruthfulAuctionMechanism.AuctionConfig.builder().maxWinners(0));
    }
}
