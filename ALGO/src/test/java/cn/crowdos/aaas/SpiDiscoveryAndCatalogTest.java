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
package cn.crowdos.aaas;

import cn.crowdos.aaas.algorithms.CCS_TAProvider;
import cn.crowdos.aaas.algorithms.CompactDAGProvider;
import cn.crowdos.aaas.algorithms.ICrowdProvider;
import cn.crowdos.aaas.algorithms.OnlineMultiSkillProvider;
import cn.crowdos.aaas.algorithms.PrivacyTruthfulAuctionProvider;
import cn.crowdos.aaas.algorithms.RobustTAProvider;
import cn.crowdos.aaas.algorithms.STCorrelatedMTAProvider;
import cn.crowdos.aaas.algorithms.TaskMeProvider;
import cn.crowdos.aaas.algorithms.TestParticipant;
import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SpiDiscoveryAndCatalogTest {

    private static final List<String> ALL_PAPER_ALGOS = Arrays.asList(
            STCorrelatedMTAProvider.ALGO_NAME,
            CompactDAGProvider.ALGO_NAME,
            OnlineMultiSkillProvider.ALGO_NAME,
            RobustTAProvider.ALGO_NAME,
            TaskMeProvider.ALGO_NAME,
            PrivacyTruthfulAuctionProvider.ALGO_NAME,
            CCS_TAProvider.ALGO_NAME,
            ICrowdProvider.ALGO_NAME
    );

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testAlgoVersionIsV2() {
        assertEquals("CrowdOS ALGO v2.0", ALGO.version());
    }

    @Test
    void testAllPaperAlgorithmsAutoDiscoveredAndSelectableViaSpi() {
        Set<String> registered = kernel.getRegisteredAlgorithms();
        for (String algoName : ALL_PAPER_ALGOS) {
            assertTrue(registered.contains(algoName), "Missing SPI algorithm: " + algoName);
            kernel.algoSelect(algoName);
            assertEquals(algoName, kernel.getActiveAlgorithm());
        }
    }

    @Test
    void testAccuratePaperReferenceMetadataForAllPaperAlgorithms() {
        verifyMetadata("STCorrelatedMTA",
                "Heterogeneous Multi-Task Assignment in Mobile Crowdsensing Using Spatiotemporal Correlation",
                "Liang Wang, Zhiwen Yu, Daqing Zhang, Bin Guo, Chi Harold Liu",
                "IEEE TMC", 2019);

        verifyMetadata("CompactDAG",
                "Compact Scheduling for Task Graph Oriented Mobile Crowdsourcing",
                "Liang Wang, Zhiwen Yu, Qi Han, Dingqi Yang, Shirui Pan, Yuan Yao, Daqing Zhang",
                "IEEE TMC", 2022);

        verifyMetadata("OnlineMultiSkill",
                "Online Organizing Large-Scale Heterogeneous Tasks and Multi-Skilled Participants in Mobile Crowdsensing",
                "Lei Han, Zhiwen Yu, Zhiyong Yu, Liang Wang, Houchun Yin, Bin Guo",
                "IEEE TMC", 2023);

        verifyMetadata("RobustTA",
                "Towards Robust Task Assignment in Mobile Crowdsensing Systems",
                "Liang Wang, Zhiwen Yu, Kaishun Wu, Dingqi Yang, En Wang, Tian Wang, Yihan Mei, Bin Guo",
                "IEEE TMC", 2023);

        verifyMetadata("TaskMe",
                "TaskMe: Multi-Task Allocation in Mobile Crowd Sensing",
                "Yan Liu, Bin Guo, Yang Wang, Wenle Wu, Zhiwen Yu, Daqing Zhang",
                "ACM UbiComp", 2016);

        verifyMetadata("PrivacyTruthfulAuction",
                "Towards Privacy-Driven Truthful Incentives for Mobile Crowdsensing Under Untrusted Platform",
                "Zhibo Wang, Jingxin Li, Jiahui Hu, Ju Ren, Qian Wang, Zhetao Li, Yanjun Li",
                "IEEE TMC", 2023);

        verifyMetadata("CCS_TA",
                "CCS-TA: Quality-Guaranteed Online Task Allocation in Compressive Crowdsensing",
                "Leye Wang, Daqing Zhang, Animesh Pathak, Chao Chen, Haoyi Xiong, Dingqi Yang, Yasha Wang",
                "ACM UbiComp", 2015);

        verifyMetadata("iCrowd",
                "iCrowd: Near-Optimal Task Allocation for Piggyback Crowdsensing",
                "Haoyi Xiong, Daqing Zhang, Guanling Chen, Leye Wang, Vincent Gauthier, Laura E. Barnes",
                "IEEE TMC", 2016);
    }

    private void verifyMetadata(String name, String expectedTitle, String expectedAuthors, String expectedVenue, int expectedYear) {
        AlgorithmMetadata meta = kernel.getAlgorithmMetadata(name);
        assertNotNull(meta, "Metadata should not be null for " + name);
        assertTrue(meta.hasPaperReference(), "Expected @PaperReference on " + name);
        assertEquals(name, meta.getName());
        assertEquals(expectedTitle, meta.getPaperTitle());
        assertEquals(expectedAuthors, meta.getAuthors());
        assertEquals(expectedVenue, meta.getVenue());
        assertEquals(expectedYear, meta.getYear());
        assertFalse(meta.getCategory().isEmpty());
        assertFalse(meta.getSummary().isEmpty());
    }

    @Test
    void testAlgorithmCatalogQueriesAndFormatting() {
        kernel.algoSelect("RobustTA");
        AlgorithmCatalog catalog = AlgorithmCatalog.fromKernel(kernel);

        assertEquals("RobustTA", catalog.getActiveAlgorithm());
        assertEquals(15, catalog.size());
        assertEquals(5, catalog.listBuiltInAlgorithms().size());
        assertEquals(10, catalog.listSpiAlgorithms().size());
        assertEquals(8, catalog.listPaperAlgorithms().size());

        AlgorithmCatalog.AlgorithmEntry robust = catalog.get("RobustTA");
        assertNotNull(robust);
        assertTrue(robust.isActive());
        assertFalse(robust.isBuiltIn());
        assertTrue(robust.hasPaperReference());
        assertTrue(robust.getSupportedConstraints().contains("ReliabilityThresholdConstraint"));

        AlgorithmCatalog.AlgorithmEntry tMost = catalog.get("T_Most");
        assertNotNull(tMost);
        assertTrue(tMost.isBuiltIn());
        assertFalse(tMost.hasPaperReference());

        assertNull(catalog.get("NonExistentAlgo"));
        assertNull(catalog.get(null));
        assertFalse(catalog.contains("NonExistentAlgo"));

        assertEquals(6, catalog.findByVenue("IEEE TMC").size());
        List<AlgorithmCatalog.AlgorithmEntry> ubicompEntries = catalog.findByVenue("UbiComp");
        assertEquals(2, ubicompEntries.size());
        List<String> ubicompNames = new ArrayList<>();
        for (AlgorithmCatalog.AlgorithmEntry e : ubicompEntries) {
            ubicompNames.add(e.getName());
        }
        assertTrue(ubicompNames.contains("TaskMe"));
        assertTrue(ubicompNames.contains("CCS_TA"));

        assertFalse(catalog.findByCategory("DAG").isEmpty());
        assertFalse(catalog.findByConstraint("SkillSetConstraint").isEmpty());
        assertFalse(catalog.findByConstraint("PrivacyLocationConstraint").isEmpty());

        String markdown = catalog.formatMarkdownTable();
        for (String algoName : ALL_PAPER_ALGOS) {
            assertTrue(markdown.contains(algoName), "Markdown table missing " + algoName);
        }
        assertTrue(markdown.contains("IEEE TMC"));
        assertTrue(markdown.contains("ACM UbiComp"));

        assertThrows(IllegalArgumentException.class, () -> AlgorithmCatalog.fromKernel(null));
    }

    @Test
    void testAllSixPaperAlgorithmsRunCleanlyOnSharedMultiTaskBenchmarkScenario() {
        kernel.registerParticipant(TestParticipant.builder("w1")
                .location(0, 0).skills("camera", "gps").reliability(0.85).cost(4.0).build());
        kernel.registerParticipant(TestParticipant.builder("w2")
                .location(5, 0).skills("camera", "lidar").reliability(0.80).cost(5.0).build());
        kernel.registerParticipant(TestParticipant.builder("w3")
                .location(10, 0).skills("gps", "audio").reliability(0.90).cost(6.0).build());

        ArrayList<Task> tasks = new ArrayList<>();
        tasks.add(new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(1, 0), 30), new BudgetConstraint(15.0)),
                Task.TaskDistributionType.ASSIGNMENT));
        tasks.add(new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(6, 0), 30), new BudgetConstraint(15.0)),
                Task.TaskDistributionType.ASSIGNMENT));
        tasks.add(new SimpleTask(
                Arrays.<Constraint>asList(new POIConstraint(new Coordinate(9, 0), 30), new BudgetConstraint(15.0)),
                Task.TaskDistributionType.ASSIGNMENT));

        for (String algoName : ALL_PAPER_ALGOS) {
            kernel.algoSelect(algoName);
            List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);
            assertNotNull(scheme, algoName + " must not return null");
            assertEquals(tasks.size(), scheme.size(), algoName + " scheme size mismatch");
            for (int i = 0; i < tasks.size(); i++) {
                assertFalse(scheme.get(i).isEmpty(), algoName + " left task " + i + " unassigned");
                for (Participant assigned : scheme.get(i)) {
                    assertTrue(assigned.available(), algoName + " assigned unavailable participant");
                }
            }
        }
    }
}
