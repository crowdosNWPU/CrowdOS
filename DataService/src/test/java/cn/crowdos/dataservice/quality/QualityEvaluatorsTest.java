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
package cn.crowdos.dataservice.quality;

import cn.crowdos.kernel.resource.TaskSubmission;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QualityEvaluatorsTest {

    @Test
    void majorityVotingOnCleanAndMaliciousCategoricalData() {
        MajorityVotingEvaluator evaluator = new MajorityVotingEvaluator();
        assertEquals("majority", evaluator.getMethodName());

        // Clean unanimous data
        List<TaskSubmission> clean = Arrays.asList(
                TaskSubmission.categorical("t1", "w1", "sunny"),
                TaskSubmission.categorical("t1", "w2", "sunny"),
                TaskSubmission.categorical("t1", "w3", "sunny")
        );
        QualityReport cleanReport = evaluator.evaluate("t1", clean);
        assertEquals("sunny", cleanReport.getAggregatedCategoryTruth());
        assertNull(cleanReport.getAggregatedNumericTruth());
        assertEquals(3, cleanReport.getSubmissionCount());
        assertTrue(cleanReport.getAnomalyParticipantIds().isEmpty());
        assertEquals(1.0, cleanReport.getQualityScore("w1"), 1e-9);

        // With dissenting malicious worker and empty-label worker
        List<TaskSubmission> noisy = Arrays.asList(
                TaskSubmission.categorical("t2", "honest1", "rainy"),
                TaskSubmission.categorical("t2", "honest2", "rainy"),
                TaskSubmission.categorical("t2", "honest3", "rainy"),
                TaskSubmission.categorical("t2", "honest4", "rainy"),
                TaskSubmission.categorical("t2", "malicious", "snowy"),
                new TaskSubmission("t2", "emptyWorker", null, "   ", null, 1000L)
        );
        QualityReport noisyReport = evaluator.evaluate("t2", noisy);
        assertEquals("rainy", noisyReport.getAggregatedCategoryTruth());
        assertEquals(1.0, noisyReport.getQualityScore("honest1"), 1e-9);
        assertTrue(noisyReport.getQualityScore("malicious") < 0.3);
        assertEquals(0.0, noisyReport.getQualityScore("emptyWorker"), 1e-9);
        assertTrue(noisyReport.isAnomaly("malicious"));
        assertTrue(noisyReport.isAnomaly("emptyWorker"));
        assertFalse(noisyReport.isAnomaly("honest1"));
    }

    @Test
    void majorityVotingEdgeCases() {
        MajorityVotingEvaluator evaluator = new MajorityVotingEvaluator();

        // Empty list
        QualityReport empty = evaluator.evaluate("t-empty", Collections.<TaskSubmission>emptyList());
        assertNull(empty.getAggregatedCategoryTruth());
        assertEquals(0, empty.getSubmissionCount());
        assertTrue(empty.getParticipantQualityScores().isEmpty());
        assertTrue(empty.getAnomalyParticipantIds().isEmpty());

        // Single submission
        QualityReport single = evaluator.evaluate(
                "t-single",
                Collections.singletonList(TaskSubmission.categorical("t-single", "w1", "cloudy"))
        );
        assertEquals("cloudy", single.getAggregatedCategoryTruth());
        assertEquals(1.0, single.getQualityScore("w1"), 1e-9);
        assertTrue(single.getAnomalyParticipantIds().isEmpty());

        // Exact 1-vs-1 tie: deterministic lexicographical winner, no false anomalies
        QualityReport tie = evaluator.evaluate("t-tie", Arrays.asList(
                TaskSubmission.categorical("t-tie", "w1", "B"),
                TaskSubmission.categorical("t-tie", "w2", "A")
        ));
        assertEquals("A", tie.getAggregatedCategoryTruth());
        assertTrue(tie.getAnomalyParticipantIds().isEmpty());
    }

    @Test
    void weightedTruthDiscoveryNumericCleanAndMalicious() {
        WeightedTruthDiscoveryEvaluator evaluator = new WeightedTruthDiscoveryEvaluator();
        assertEquals("truth-discovery", evaluator.getMethodName());

        // Clean numeric data: accurate truth and no false anomalies
        List<TaskSubmission> clean = Arrays.asList(
                TaskSubmission.numeric("t-clean", "w1", 25.0),
                TaskSubmission.numeric("t-clean", "w2", 25.1),
                TaskSubmission.numeric("t-clean", "w3", 24.9),
                TaskSubmission.numeric("t-clean", "w4", 25.2)
        );
        QualityReport cleanReport = evaluator.evaluate("t-clean", clean);
        assertNotNull(cleanReport.getAggregatedNumericTruth());
        assertEquals(25.05, cleanReport.getAggregatedNumericTruth(), 0.15);
        assertTrue(cleanReport.getAnomalyParticipantIds().isEmpty());
        for (Double score : cleanReport.getParticipantQualityScores().values()) {
            assertTrue(score >= 0.8, "Expected high quality score for clean worker, got " + score);
        }

        // Malicious numeric outliers (40% extreme attackers)
        List<TaskSubmission> attacked = Arrays.asList(
                TaskSubmission.numeric("t-attack", "h1", 25.0),
                TaskSubmission.numeric("t-attack", "h2", 25.1),
                TaskSubmission.numeric("t-attack", "h3", 24.9),
                TaskSubmission.numeric("t-attack", "mal1", 95.0),
                TaskSubmission.numeric("t-attack", "mal2", 105.0)
        );
        QualityReport attackReport = evaluator.evaluate("t-attack", attacked);
        assertNotNull(attackReport.getAggregatedNumericTruth());
        assertEquals(25.0, attackReport.getAggregatedNumericTruth(), 0.2);
        assertTrue(attackReport.getIterations() >= 1);
        assertTrue(attackReport.isAnomaly("mal1"));
        assertTrue(attackReport.isAnomaly("mal2"));
        assertTrue(attackReport.getQualityScore("mal1") < 0.1);
        assertTrue(attackReport.getQualityScore("mal2") < 0.1);
        assertFalse(attackReport.isAnomaly("h1"));
        assertFalse(attackReport.isAnomaly("h2"));
        assertFalse(attackReport.isAnomaly("h3"));
        assertTrue(attackReport.getQualityScore("h1") > 0.85);
    }

    @Test
    void weightedTruthDiscoveryCategoricalAndEdgeCases() {
        WeightedTruthDiscoveryEvaluator evaluator = new WeightedTruthDiscoveryEvaluator();

        // Categorical with malicious dissenter
        List<TaskSubmission> catSubmissions = Arrays.asList(
                TaskSubmission.categorical("t-cat", "h1", "congested"),
                TaskSubmission.categorical("t-cat", "h2", "congested"),
                TaskSubmission.categorical("t-cat", "h3", "congested"),
                TaskSubmission.categorical("t-cat", "h4", "congested"),
                TaskSubmission.categorical("t-cat", "mal", "empty")
        );
        QualityReport catReport = evaluator.evaluate("t-cat", catSubmissions);
        assertEquals("congested", catReport.getAggregatedCategoryTruth());
        assertNull(catReport.getAggregatedNumericTruth());
        assertTrue(catReport.isAnomaly("mal"));
        assertTrue(catReport.getQualityScore("mal") < 0.1);
        assertFalse(catReport.isAnomaly("h1"));
        assertTrue(catReport.getQualityScore("h1") > 0.9);

        // Zero variance numeric
        List<TaskSubmission> zeroVar = Arrays.asList(
                TaskSubmission.numeric("t-zv", "w1", 42.0),
                TaskSubmission.numeric("t-zv", "w2", 42.0),
                TaskSubmission.numeric("t-zv", "w3", 42.0)
        );
        QualityReport zvReport = evaluator.evaluate("t-zv", zeroVar);
        assertEquals(42.0, zvReport.getAggregatedNumericTruth(), 1e-9);
        assertTrue(zvReport.getAnomalyParticipantIds().isEmpty());
        assertEquals(1.0, zvReport.getQualityScore("w1"), 1e-9);

        // Single submission
        QualityReport single = evaluator.evaluate(
                "t-single",
                Collections.singletonList(TaskSubmission.numeric("t-single", "solo", 19.5))
        );
        assertEquals(19.5, single.getAggregatedNumericTruth(), 1e-9);
        assertEquals(1.0, single.getQualityScore("solo"), 1e-9);
        assertTrue(single.getAnomalyParticipantIds().isEmpty());
        assertEquals(1, single.getIterations());

        // Empty list
        QualityReport empty = evaluator.evaluate("t-empty", Collections.<TaskSubmission>emptyList());
        assertNull(empty.getAggregatedNumericTruth());
        assertNull(empty.getAggregatedCategoryTruth());
        assertEquals(0, empty.getSubmissionCount());
        assertEquals(0, empty.getIterations());
    }

    @Test
    void outlierFilteredMeanHandlesCleanOutliersAndZeroMadFallback() {
        OutlierFilteredMeanEvaluator evaluator = new OutlierFilteredMeanEvaluator();
        assertEquals("outlier-mean", evaluator.getMethodName());

        // Clean readings
        List<TaskSubmission> clean = Arrays.asList(
                TaskSubmission.numeric("t1", "w1", 30.0),
                TaskSubmission.numeric("t1", "w2", 30.2),
                TaskSubmission.numeric("t1", "w3", 29.8),
                TaskSubmission.numeric("t1", "w4", 30.1),
                TaskSubmission.numeric("t1", "w5", 29.9)
        );
        QualityReport cleanReport = evaluator.evaluate("t1", clean);
        assertEquals(30.0, cleanReport.getAggregatedNumericTruth(), 1e-6);
        assertTrue(cleanReport.getAnomalyParticipantIds().isEmpty());
        assertTrue(cleanReport.getQualityScore("w1") > 0.85);

        // Malicious spike filtered via MAD
        List<TaskSubmission> spiked = Arrays.asList(
                TaskSubmission.numeric("t2", "h1", 30.0),
                TaskSubmission.numeric("t2", "h2", 30.2),
                TaskSubmission.numeric("t2", "h3", 29.8),
                TaskSubmission.numeric("t2", "h4", 30.0),
                TaskSubmission.numeric("t2", "attacker", 250.0)
        );
        QualityReport spikedReport = evaluator.evaluate("t2", spiked);
        assertEquals(30.0, spikedReport.getAggregatedNumericTruth(), 0.05);
        assertTrue(spikedReport.isAnomaly("attacker"));
        assertTrue(spikedReport.getQualityScore("attacker") < 0.25);
        assertFalse(spikedReport.isAnomaly("h1"));
        assertTrue(spikedReport.getQualityScore("h1") > 0.85);

        // MAD == 0, IQR > 0 fallback case: [25.0, 25.0, 25.0, 25.2, 99.0]
        List<TaskSubmission> iqrFallback = Arrays.asList(
                TaskSubmission.numeric("t3", "h1", 25.0),
                TaskSubmission.numeric("t3", "h2", 25.0),
                TaskSubmission.numeric("t3", "h3", 25.0),
                TaskSubmission.numeric("t3", "h4", 25.2),
                TaskSubmission.numeric("t3", "attacker", 99.0)
        );
        QualityReport iqrReport = evaluator.evaluate("t3", iqrFallback);
        assertEquals(25.05, iqrReport.getAggregatedNumericTruth(), 0.05);
        assertTrue(iqrReport.isAnomaly("attacker"));
        assertFalse(iqrReport.isAnomaly("h4"));

        // MAD == 0 and IQR == 0 fallback case: [25.0, 25.0, 25.0, 25.0, 99.0]
        List<TaskSubmission> constantPlusOutlier = Arrays.asList(
                TaskSubmission.numeric("t4", "h1", 25.0),
                TaskSubmission.numeric("t4", "h2", 25.0),
                TaskSubmission.numeric("t4", "h3", 25.0),
                TaskSubmission.numeric("t4", "h4", 25.0),
                TaskSubmission.numeric("t4", "attacker", 99.0)
        );
        QualityReport constReport = evaluator.evaluate("t4", constantPlusOutlier);
        assertEquals(25.0, constReport.getAggregatedNumericTruth(), 1e-9);
        assertTrue(constReport.isAnomaly("attacker"));
        assertEquals(0.0, constReport.getQualityScore("attacker"), 1e-9);
        assertEquals(1.0, constReport.getQualityScore("h1"), 1e-9);

        // Single & empty edge cases
        QualityReport single = evaluator.evaluate(
                "t-single",
                Collections.singletonList(TaskSubmission.numeric("t-single", "w1", 12.5))
        );
        assertEquals(12.5, single.getAggregatedNumericTruth(), 1e-9);
        assertTrue(single.getAnomalyParticipantIds().isEmpty());

        QualityReport empty = evaluator.evaluate("t-empty", Collections.<TaskSubmission>emptyList());
        assertNull(empty.getAggregatedNumericTruth());
        assertEquals(0, empty.getSubmissionCount());
    }

    @Test
    void qualityEvaluatorRegistryAndCustomRegistration() {
        QualityEvaluatorRegistry registry = new QualityEvaluatorRegistry();
        assertTrue(registry.contains("majority"));
        assertTrue(registry.contains("truth-discovery"));
        assertTrue(registry.contains("outlier-mean"));
        assertTrue(registry.contains("MAJORITY"));
        assertEquals(3, registry.getRegisteredMethods().size());

        // Dynamic registration of custom evaluator
        QualityEvaluator custom = new QualityEvaluator() {
            @Override
            public String getMethodName() {
                return "custom-const";
            }

            @Override
            public QualityReport evaluate(String taskId, List<TaskSubmission> submissions) {
                return new QualityReport(
                        taskId, getMethodName(), 99.0, null,
                        Collections.<String, Double>emptyMap(),
                        Collections.<String>emptySet(),
                        submissions == null ? 0 : submissions.size(), 1
                );
            }
        };
        registry.register(custom);
        assertTrue(registry.contains("custom-const"));
        QualityReport report = registry.evaluate("custom-const", "t-x", Collections.<TaskSubmission>emptyList());
        assertEquals(99.0, report.getAggregatedNumericTruth(), 1e-9);

        assertTrue(registry.unregister("custom-const"));
        assertFalse(registry.contains("custom-const"));
        assertThrows(IllegalArgumentException.class, () -> registry.getOrThrow("non-existent"));
    }

    @Test
    void qualityReportClampsScoresAndRoundTripsJson() throws Exception {
        Map<String, Double> rawScores = new HashMap<>();
        rawScores.put("w1", 1.5);
        rawScores.put("w2", -0.3);
        rawScores.put("w3", Double.NaN);
        Set<String> anomalies = new HashSet<>(Arrays.asList("w2", "w3"));

        QualityReport report = new QualityReport(
                "task-json", "truth-discovery", 25.5, null, rawScores, anomalies, 3, 4
        );
        assertEquals(1.0, report.getQualityScore("w1"), 1e-9);
        assertEquals(0.0, report.getQualityScore("w2"), 1e-9);
        assertEquals(0.0, report.getQualityScore("w3"), 1e-9);

        ObjectMapper mapper = new ObjectMapper();
        String json = mapper.writeValueAsString(report);
        QualityReport restored = mapper.readValue(json, QualityReport.class);
        assertEquals(report, restored);
    }
}
