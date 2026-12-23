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

import cn.crowdos.aaas.algorithms.incentive.IncentiveEvaluator;
import cn.crowdos.aaas.algorithms.incentive.StackelbergIncentiveMechanism;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.constraint.POIConstraint;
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
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class StackelbergIncentiveTest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(StackelbergIncentiveProvider.ALGO_NAME);
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testSpiDiscoveryAndNoFabricatedPaperReference() {
        assertTrue(kernel.getRegisteredAlgorithms().contains(StackelbergIncentiveProvider.ALGO_NAME));
        assertEquals(StackelbergIncentiveProvider.ALGO_NAME, kernel.getActiveAlgorithm());

        AlgorithmMetadata meta = kernel.getAlgorithmMetadata(StackelbergIncentiveProvider.ALGO_NAME);
        assertNotNull(meta);
        assertEquals(StackelbergIncentiveProvider.ALGO_NAME, meta.getName());
        assertFalse(meta.hasPaperReference(),
                "StackelbergIncentive must NOT carry @PaperReference (preserve exact 6 NWPU paper algorithms)");
    }

    @Test
    void testStackelbergPostedPriceExactIrBudgetFeasibilityAndZeroRegretDsic() {
        StackelbergIncentiveMechanism mechanism = new StackelbergIncentiveMechanism();
        List<StackelbergIncentiveMechanism.Bidder> bidders = Arrays.asList(
                new StackelbergIncentiveMechanism.Bidder("w1", 2.0, 1.0, 0.95),
                new StackelbergIncentiveMechanism.Bidder("w2", 4.5, 1.5, 0.90),
                new StackelbergIncentiveMechanism.Bidder("w3", 6.0, 1.2, 0.85),
                new StackelbergIncentiveMechanism.Bidder("w4", 9.0, 1.0, 0.80),
                new StackelbergIncentiveMechanism.Bidder("w5", 14.0, 1.3, 0.75)
        );
        StackelbergIncentiveMechanism.Config cfg = StackelbergIncentiveMechanism.Config.builder()
                .mode(StackelbergIncentiveMechanism.Mode.STACKELBERG_POSTED_PRICE)
                .budgetLimit(16.0)
                .maxWinners(4)
                .platformUnitValuation(12.0)
                .build();

        StackelbergIncentiveMechanism.SettlementResult result = mechanism.settle(bidders, cfg);
        assertEquals(StackelbergIncentiveMechanism.Mode.STACKELBERG_POSTED_PRICE, result.getMode());
        assertTrue(result.getWinnerCount() >= 2);
        assertTrue(result.isBudgetFeasible());
        assertTrue(result.getTotalPayment() <= 16.0 + 1e-9);
        assertEquals(1.0, result.getIrSatisfactionRate(), 1e-9);
        assertTrue(result.isIndividuallyRational());
        assertTrue(result.getPlatformUtility() >= 0.0);
        assertTrue(result.getPostedUnitPrice() > 0.0);

        for (StackelbergIncentiveMechanism.WinnerSettlement ws : result.getWinners()) {
            assertTrue(ws.getPayment() + 1e-9 >= ws.getTrueCost(), "IR failed for " + ws.getBidderId());
            assertTrue(ws.getUtility() >= -1e-9);
            assertEquals(ws.getPostedUnitPrice() * ws.getQualityValue(), ws.getPayment(), 1e-9);
        }

        IncentiveEvaluator evaluator = new IncentiveEvaluator();
        IncentiveEvaluator.IncentiveEvaluationReport report = evaluator.evaluateStackelberg(bidders, cfg);
        assertEquals(1.0, report.getIrSatisfactionRate(), 1e-9);
        assertEquals(0.0, report.getMaxTruthfulnessRegret(), 1e-9);
        assertEquals(0.0, report.getAvgTruthfulnessRegret(), 1e-9);
        assertEquals(1.0, report.getTruthfulnessPassRate(), 1e-9);
        assertTrue(report.isIncentiveCompatible());
        assertTrue(report.isBudgetFeasible());
        assertEquals(bidders.size(), report.getPerBidderAudits().size());
    }

    @Test
    void testRandomizedMarketsZeroRegretDsicAndBudgetFeasibility() {
        IncentiveEvaluator evaluator = new IncentiveEvaluator();
        Random rng = new Random(202505L);

        for (int trial = 0; trial < 25; trial++) {
            int n = 4 + rng.nextInt(10);
            List<StackelbergIncentiveMechanism.Bidder> bidders = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                double cost = 1.0 + rng.nextDouble() * 19.0;
                double quality = 0.25 + rng.nextDouble() * 3.0;
                double rel = 0.5 + rng.nextDouble() * 0.5;
                bidders.add(new StackelbergIncentiveMechanism.Bidder("b" + i, cost, quality, rel));
            }
            double budget = 10.0 + rng.nextDouble() * 60.0;
            int maxWinners = 1 + rng.nextInt(n);

            StackelbergIncentiveMechanism.Config cfg = StackelbergIncentiveMechanism.Config.builder()
                    .mode(StackelbergIncentiveMechanism.Mode.STACKELBERG_POSTED_PRICE)
                    .budgetLimit(budget)
                    .maxWinners(maxWinners)
                    .build();

            IncentiveEvaluator.IncentiveEvaluationReport report = evaluator.evaluateStackelberg(bidders, cfg);
            assertTrue(report.isBudgetFeasible(), "Budget violated in trial " + trial);
            assertEquals(1.0, report.getIrSatisfactionRate(), 1e-9, "IR violated in trial " + trial);
            assertTrue(report.getMaxTruthfulnessRegret() <= 1e-9,
                    "DSIC violated in trial " + trial + ": maxRegret=" + report.getMaxTruthfulnessRegret());
            assertTrue(report.isIncentiveCompatible(), "IC flag false in trial " + trial);
        }
    }

    @Test
    void testEvaluatorComparesStackelbergPrivacyAuctionAndFirstPriceBaseline() {
        List<StackelbergIncentiveMechanism.Bidder> bidders = Arrays.asList(
                new StackelbergIncentiveMechanism.Bidder("w1", 2.0, 1.0, 0.95),
                new StackelbergIncentiveMechanism.Bidder("w2", 3.0, 1.1, 0.90),
                new StackelbergIncentiveMechanism.Bidder("w3", 5.0, 1.0, 0.85),
                new StackelbergIncentiveMechanism.Bidder("w4", 8.0, 1.2, 0.80),
                new StackelbergIncentiveMechanism.Bidder("w5", 12.0, 1.0, 0.75)
        );
        double budgetLimit = 22.0;

        IncentiveEvaluator evaluator = new IncentiveEvaluator();
        List<IncentiveEvaluator.IncentiveEvaluationReport> reports =
                evaluator.compareAllMechanisms(bidders, budgetLimit);
        assertEquals(3, reports.size());

        IncentiveEvaluator.IncentiveEvaluationReport stackelbergReport = reports.get(0);
        IncentiveEvaluator.IncentiveEvaluationReport auctionReport = reports.get(1);
        IncentiveEvaluator.IncentiveEvaluationReport firstPriceReport = reports.get(2);

        // StackelbergIncentive: exact IR + DSIC
        assertEquals(StackelbergIncentiveProvider.ALGO_NAME, stackelbergReport.getMechanismName());
        assertEquals(1.0, stackelbergReport.getIrSatisfactionRate(), 1e-9);
        assertTrue(stackelbergReport.getMaxTruthfulnessRegret() <= 1e-6);
        assertTrue(stackelbergReport.isIncentiveCompatible());
        assertTrue(stackelbergReport.isBudgetFeasible());
        assertTrue(stackelbergReport.getWinnerCount() > 0);

        // PrivacyTruthfulAuction: exact IR + DSIC
        assertEquals(PrivacyTruthfulAuctionProvider.ALGO_NAME, auctionReport.getMechanismName());
        assertEquals(1.0, auctionReport.getIrSatisfactionRate(), 1e-9);
        assertTrue(auctionReport.getMaxTruthfulnessRegret() <= 1e-6);
        assertTrue(auctionReport.isIncentiveCompatible());
        assertTrue(auctionReport.isBudgetFeasible());
        assertTrue(auctionReport.getWinnerCount() > 0);

        // FirstPriceBaseline: IR holds when truthful, but DSIC fails with positive bid-shading regret
        assertEquals(IncentiveEvaluator.FIRST_PRICE_BASELINE_NAME, firstPriceReport.getMechanismName());
        assertEquals(1.0, firstPriceReport.getIrSatisfactionRate(), 1e-9);
        assertTrue(firstPriceReport.isBudgetFeasible());
        assertTrue(firstPriceReport.getMaxTruthfulnessRegret() > 0.1,
                "FirstPriceBaseline must exhibit positive regret under upward bid shading");
        assertFalse(firstPriceReport.isIncentiveCompatible());
        assertTrue(firstPriceReport.getTruthfulnessPassRate() < 1.0);
    }

    @Test
    void testOnlineDynamicBudgetSequentialPacingAndSingleTaskPacing() {
        StackelbergIncentiveMechanism mechanism = new StackelbergIncentiveMechanism();
        List<StackelbergIncentiveMechanism.Bidder> poolA = Arrays.asList(
                new StackelbergIncentiveMechanism.Bidder("a1", 4.0, 1.0),
                new StackelbergIncentiveMechanism.Bidder("a2", 6.0, 1.0),
                new StackelbergIncentiveMechanism.Bidder("a3", 10.0, 1.0)
        );
        List<StackelbergIncentiveMechanism.Bidder> poolB = Arrays.asList(
                new StackelbergIncentiveMechanism.Bidder("b1", 3.0, 1.0),
                new StackelbergIncentiveMechanism.Bidder("b2", 5.0, 1.0),
                new StackelbergIncentiveMechanism.Bidder("b3", 9.0, 1.0)
        );
        List<StackelbergIncentiveMechanism.Bidder> poolC = Arrays.asList(
                new StackelbergIncentiveMechanism.Bidder("c1", 4.0, 1.0),
                new StackelbergIncentiveMechanism.Bidder("c2", 7.0, 1.0)
        );

        List<StackelbergIncentiveMechanism.TaskBidPool> sequence = Arrays.asList(
                new StackelbergIncentiveMechanism.TaskBidPool("t1", poolA),
                new StackelbergIncentiveMechanism.TaskBidPool("t2", poolB),
                new StackelbergIncentiveMechanism.TaskBidPool("t3", poolC)
        );

        double totalBudget = 30.0;
        StackelbergIncentiveMechanism.SequenceSettlementResult seqResult =
                mechanism.settleSequence(sequence, totalBudget);

        assertEquals(3, seqResult.getTaskResults().size());
        assertEquals(3, seqResult.getPacingMultipliers().size());
        assertTrue(seqResult.isBudgetFeasible());
        assertTrue(seqResult.getRemainingBudget() >= -1e-9);
        assertTrue(seqResult.getTotalPayment() <= totalBudget + 1e-9);
        assertEquals(1.0, seqResult.getIrSatisfactionRate(), 1e-9);
        assertTrue(seqResult.getTotalWinners() >= 3, "Dynamic pacing should preserve budget across tasks");

        // Each individual task slice must preserve IR and DSIC
        IncentiveEvaluator evaluator = new IncentiveEvaluator();
        StackelbergIncentiveMechanism.Config pacedSingleCfg = StackelbergIncentiveMechanism.Config.builder()
                .mode(StackelbergIncentiveMechanism.Mode.ONLINE_DYNAMIC_BUDGET)
                .budgetLimit(20.0)
                .pacingMultiplier(0.75)
                .build();
        IncentiveEvaluator.IncentiveEvaluationReport pacedReport =
                evaluator.evaluateStackelberg(poolA, pacedSingleCfg);
        assertTrue(pacedReport.isBudgetFeasible());
        assertTrue(pacedReport.getTotalPayment() <= 15.0 + 1e-9, "0.75 pacing must cap spend at 15.0");
        assertEquals(1.0, pacedReport.getIrSatisfactionRate(), 1e-9);
        assertTrue(pacedReport.getMaxTruthfulnessRegret() <= 1e-9);
        assertTrue(pacedReport.isIncentiveCompatible());
    }

    @Test
    void testKernelSpiFactorySettleTaskAndEvaluateBatch() {
        TestParticipant cheap = TestParticipant.builder("w-cheap")
                .location(1.0, 1.0).cost(4.0).reliability(0.95).nodeType(NodeType.HUMAN).build();
        TestParticipant mid = TestParticipant.builder("w-mid")
                .location(2.0, 1.0).cost(6.0).reliability(0.90).nodeType(NodeType.UAV).build();
        TestParticipant expensive = TestParticipant.builder("w-expensive")
                .location(2.0, 2.0).cost(25.0).reliability(0.90).nodeType(NodeType.VEHICLE).build();
        TestParticipant depleted = TestParticipant.builder("w-depleted")
                .location(1.0, 1.0).cost(1.0).reliability(1.0)
                .nodeCapability(NodeCapabilityCondition.defaultFor(NodeType.UAV).withBatteryLevel(0.0))
                .build();

        kernel.registerParticipant(cheap);
        kernel.registerParticipant(mid);
        kernel.registerParticipant(expensive);
        kernel.registerParticipant(depleted);

        Task t1 = new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(1.0, 1.0), 30.0), new BudgetConstraint(18.0)),
                Task.TaskDistributionType.ASSIGNMENT);
        Task t2 = new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(3.0, 1.0), 30.0), new BudgetConstraint(18.0)),
                Task.TaskDistributionType.ASSIGNMENT);

        List<Participant> assigned = kernel.getTaskAssignmentScheme(t1);
        assertFalse(assigned.isEmpty());
        assertFalse(assigned.contains(depleted), "Depleted node must not be selected");
        assertFalse(assigned.contains(expensive), "Over-budget worker must not be selected");

        StackelbergIncentiveFactory factory =
                new StackelbergIncentiveFactory(kernel.getSystemResourceCollection());
        StackelbergIncentiveMechanism.SettlementResult settlement = factory.settleTask(t1);
        assertTrue(settlement.isBudgetFeasible());
        assertTrue(settlement.getTotalPayment() <= 18.0 + 1e-9);
        assertEquals(1.0, settlement.getIrSatisfactionRate(), 1e-9);
        assertTrue(settlement.getWinnerCount() >= 1);

        StackelbergIncentiveMechanism.SequenceSettlementResult batchResult =
                factory.evaluateBatch(Arrays.asList(t1, t2), 24.0);
        assertEquals(2, batchResult.getTaskResults().size());
        assertTrue(batchResult.isBudgetFeasible());
        assertTrue(batchResult.getTotalPayment() <= 24.0 + 1e-9);
        assertTrue(batchResult.getRemainingBudget() >= -1e-9);
        assertEquals(1.0, batchResult.getIrSatisfactionRate(), 1e-9);

        // Online dynamic batch assignment mode via factory
        StackelbergIncentiveFactory onlineFactory = new StackelbergIncentiveFactory(
                kernel.getSystemResourceCollection(),
                StackelbergIncentiveMechanism.Mode.ONLINE_DYNAMIC_BUDGET,
                2
        );
        ArrayList<Task> taskList = new ArrayList<>(Arrays.asList(t1, t2));
        List<List<Participant>> onlineScheme = onlineFactory.getTaskAssignmentAlgo().getAssignmentScheme(taskList);
        assertEquals(2, onlineScheme.size());
        assertFalse(onlineScheme.get(0).isEmpty());
        assertFalse(onlineScheme.get(1).isEmpty());
    }

    @Test
    void testEdgeCasesAndInputValidation() {
        StackelbergIncentiveMechanism mechanism = new StackelbergIncentiveMechanism();
        StackelbergIncentiveMechanism.SettlementResult empty =
                mechanism.settle(Collections.<StackelbergIncentiveMechanism.Bidder>emptyList(), 10.0);
        assertEquals(0, empty.getWinnerCount());
        assertEquals(0.0, empty.getTotalPayment(), 1e-9);
        assertTrue(empty.isBudgetFeasible());
        assertEquals(1.0, empty.getIrSatisfactionRate(), 1e-9);

        // Zero budget rejects positive bids
        StackelbergIncentiveMechanism.SettlementResult zeroBudget = mechanism.settle(
                Collections.singletonList(new StackelbergIncentiveMechanism.Bidder("b1", 5.0, 1.0)),
                0.0
        );
        assertEquals(0, zeroBudget.getWinnerCount());
        assertTrue(zeroBudget.isBudgetFeasible());

        assertThrows(IllegalArgumentException.class,
                () -> new StackelbergIncentiveMechanism.Bidder(" ", 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new StackelbergIncentiveMechanism.Bidder("b", -1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new StackelbergIncentiveMechanism.Bidder("b", 1.0, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> new StackelbergIncentiveMechanism.Bidder("b", 1.0, 1.0, 1.0, 1.5));
        assertThrows(IllegalArgumentException.class,
                () -> StackelbergIncentiveMechanism.Config.builder().maxWinners(0));
        assertThrows(IllegalArgumentException.class,
                () -> StackelbergIncentiveMechanism.Config.builder().budgetLimit(-5.0));
    }
}
