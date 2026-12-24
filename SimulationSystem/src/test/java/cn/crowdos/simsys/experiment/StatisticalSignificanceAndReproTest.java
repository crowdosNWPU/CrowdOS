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
package cn.crowdos.simsys.experiment;

import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class StatisticalSignificanceAndReproTest {

    @Test
    void testExactStudentTTestPValuesAndCriticalValues() {
        // t = 0 -> exact p = 1.0 for any df >= 1
        assertEquals(1.0, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(0.0, 1), 1e-12);
        assertEquals(1.0, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(0.0, 4), 1e-12);
        assertEquals(1.0, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(0.0, 30), 1e-12);

        // df = 1 (Cauchy): t = 1.0 -> p = 0.5, t = 12.706204736432095 -> p = 0.05
        assertEquals(0.5, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(1.0, 1), 1e-10);
        assertEquals(0.05, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(12.706204736432095, 1), 1e-9);

        // df = 4: t = 2.7764451051977987 -> p = 0.05; t = 2.776 -> p ≈ 0.05; t = 4.604094871415897 -> p = 0.01
        assertEquals(0.05, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(2.7764451051977987, 4), 1e-9);
        assertEquals(0.05, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(-2.7764451051977987, 4), 1e-9);
        assertEquals(0.05, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(2.776, 4), 1e-4);
        assertEquals(0.01, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(4.604094871415897, 4), 1e-9);

        // df = 10: t = 2.2281388519649385 -> p = 0.05; t = 3.169272667175838 -> p = 0.01
        assertEquals(0.05, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(2.2281388519649385, 10), 1e-9);
        assertEquals(0.01, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(3.169272667175838, 10), 1e-9);

        // df = 1000: approaches standard normal z = 1.9623390808264074 -> p = 0.05
        assertEquals(0.05, StatisticalSignificanceAnalyzer.studentTTwoSidedPValue(1.9623390808264074, 1000), 1e-8);

        // Exact critical values via bisection
        assertEquals(12.706204736432095, StatisticalSignificanceAnalyzer.tCriticalTwoSided(1, 0.05), 1e-8);
        assertEquals(2.7764451051977987, StatisticalSignificanceAnalyzer.tCriticalTwoSided(4, 0.05), 1e-8);
        assertEquals(2.2281388519649385, StatisticalSignificanceAnalyzer.tCriticalTwoSided(10, 0.05), 1e-8);

        // erfc accuracy across both series (u < 2) and continued fraction (u >= 2)
        double sqrt2 = Math.sqrt(2.0);
        assertEquals(0.05, StatisticalSignificanceAnalyzer.erfcNonNegative(1.959963984540054 / sqrt2), 1e-10);
        assertEquals(0.01, StatisticalSignificanceAnalyzer.erfcNonNegative(2.5758293035489004 / sqrt2), 1e-10);
        assertEquals(0.0026997960632601866, StatisticalSignificanceAnalyzer.erfcNonNegative(3.0 / sqrt2), 1e-10);
    }

    @Test
    void testPairedComparisonCohensDConfidenceIntervalAndDirections() {
        double[] algo = {0.90, 0.92, 0.88, 0.94, 0.91};
        double[] base = {0.80, 0.81, 0.79, 0.82, 0.80};
        // diffs = [0.10, 0.11, 0.09, 0.12, 0.11], mean = 0.106, var = 5.2e-4 / 4 = 1.3e-4
        double expectedSd = Math.sqrt(1.3e-4);
        double expectedSe = expectedSd / Math.sqrt(5.0);
        double expectedT = 0.106 / expectedSe;
        double expectedD = 0.106 / expectedSd;
        double expectedMargin = StatisticalSignificanceAnalyzer.tCriticalTwoSided(4, 0.05) * expectedSe;

        SignificanceComparison higherBetter = StatisticalSignificanceAnalyzer.comparePaired(
                "RobustTA", "T_Most", MetricKey.COMPLETION_RATE, algo, base
        );
        assertEquals("RobustTA", higherBetter.getAlgorithmName());
        assertEquals("T_Most", higherBetter.getBaselineName());
        assertEquals("completionRate", higherBetter.getMetric());
        assertTrue(higherBetter.isHigherIsBetter());
        assertEquals(5, higherBetter.getSampleCount());
        assertEquals(0.91, higherBetter.getAlgoMean(), 1e-12);
        assertEquals(0.804, higherBetter.getBaselineMean(), 1e-12);
        assertEquals(0.106, higherBetter.getMeanDiff(), 1e-12);
        assertEquals(expectedT, higherBetter.getPairedTStatistic(), 1e-9);
        assertEquals(expectedD, higherBetter.getCohensD(), 1e-9);
        assertEquals(0.106 - expectedMargin, higherBetter.getCi95Low(), 1e-9);
        assertEquals(0.106 + expectedMargin, higherBetter.getCi95High(), 1e-9);
        assertTrue(higherBetter.getTTestPValue() < 0.001);
        assertTrue(higherBetter.isSignificantAt005());
        assertTrue(higherBetter.isSignificantAt001());
        assertEquals(SignificanceComparison.DIRECTION_BETTER, higherBetter.getDirection());
        // Exact Wilcoxon for m=5 all positive: W = 0, p = 2 / 32 = 0.0625
        assertEquals(0.0, higherBetter.getWilcoxonStatistic(), 1e-12);
        assertEquals(2.0 / 32.0, higherBetter.getWilcoxonPValue(), 1e-12);

        // Lower-is-better metric (AVG_TRAVEL_DISTANCE): lower algo value -> BETTER
        double[] shortDist = {10.0, 12.0, 11.0, 9.0, 13.0};
        double[] longDist = {20.0, 21.0, 22.0, 19.0, 23.0};
        SignificanceComparison lowerBetter = StatisticalSignificanceAnalyzer.comparePaired(
                "TaskMe", "T_Most", MetricKey.AVG_TRAVEL_DISTANCE, shortDist, longDist
        );
        assertFalse(lowerBetter.isHigherIsBetter());
        assertTrue(lowerBetter.getMeanDiff() < 0.0);
        assertEquals(SignificanceComparison.DIRECTION_BETTER, lowerBetter.getDirection());

        // Reversed -> WORSE
        SignificanceComparison worseDist = StatisticalSignificanceAnalyzer.comparePaired(
                "SlowAlgo", "T_Most", MetricKey.AVG_TRAVEL_DISTANCE, longDist, shortDist
        );
        assertEquals(SignificanceComparison.DIRECTION_WORSE, worseDist.getDirection());
    }

    @Test
    void testWilcoxonExactWithTiesZerosAndNormalApproximation() {
        // Exact m = 6, all positive: W = 0, p = 2 / 64 = 0.03125
        SignificanceComparison allPos6 = StatisticalSignificanceAnalyzer.comparePaired(
                "A", "B", MetricKey.COMPLETION_RATE,
                new double[]{1, 2, 3, 4, 5, 6},
                new double[]{0, 0, 0, 0, 0, 0}
        );
        assertEquals(0.0, allPos6.getWilcoxonStatistic(), 1e-12);
        assertEquals(2.0 / 64.0, allPos6.getWilcoxonPValue(), 1e-12);

        // Exact m = 6, alternating [1, -2, 3, -4, 5, -6]: W+ = 9, W- = 12, W = 9.
        // Subsets of {1..6} summing to 10: {4,6},{1,3,6},{1,4,5},{2,3,5},{1,2,3,4} (5 ways);
        // symmetric sum 11 (5 ways) -> 64 - 10 = 54 extreme combinations -> exact p = 54/64 = 0.84375.
        SignificanceComparison alternating6 = StatisticalSignificanceAnalyzer.comparePaired(
                "A", "B", MetricKey.COMPLETION_RATE,
                new double[]{1, -2, 3, -4, 5, -6},
                new double[]{0, 0, 0, 0, 0, 0}
        );
        assertEquals(9.0, alternating6.getWilcoxonStatistic(), 1e-12);
        assertEquals(54.0 / 64.0, alternating6.getWilcoxonPValue(), 1e-12);

        // Exact with ties and a dropped zero difference: diffs = [0, 2, -2, 2, -2] -> m=4, all ranks 2.5 -> W=5, p=1.0
        SignificanceComparison tiedBalanced = StatisticalSignificanceAnalyzer.comparePaired(
                "A", "B", MetricKey.COMPLETION_RATE,
                new double[]{5, 7, 3, 7, 3},
                new double[]{5, 5, 5, 5, 5}
        );
        assertEquals(5.0, tiedBalanced.getWilcoxonStatistic(), 1e-12);
        assertEquals(1.0, tiedBalanced.getWilcoxonPValue(), 1e-12);

        // Normal approximation (m = 20 > 16): all strictly positive [1..20] -> W = 0, p < 0.001
        double[] algo20 = new double[20];
        double[] base20 = new double[20];
        for (int i = 0; i < 20; i++) {
            algo20[i] = (i + 1) * 1.0;
            base20[i] = 0.0;
        }
        SignificanceComparison largeN = StatisticalSignificanceAnalyzer.comparePaired(
                "A", "B", MetricKey.COMPLETION_RATE, algo20, base20
        );
        assertEquals(0.0, largeN.getWilcoxonStatistic(), 1e-12);
        double expectedVar = (20.0 * 21.0 * 41.0) / 24.0;
        double expectedZ = (105.0 - 0.5) / Math.sqrt(expectedVar);
        double expectedNormalP = StatisticalSignificanceAnalyzer.erfcNonNegative(expectedZ / Math.sqrt(2.0));
        assertEquals(expectedNormalP, largeN.getWilcoxonPValue(), 1e-12);
        assertTrue(largeN.getWilcoxonPValue() < 0.001);

        // Normal approximation (m = 20 > 16) with ties
        double[] tiedAlgo20 = new double[20];
        double[] tiedBase20 = new double[20];
        for (int i = 0; i < 20; i++) {
            tiedAlgo20[i] = (i % 4) + 1.0;
            tiedBase20[i] = 0.0;
        }
        SignificanceComparison largeTied = StatisticalSignificanceAnalyzer.comparePaired(
                "A", "B", MetricKey.COMPLETION_RATE, tiedAlgo20, tiedBase20
        );
        assertEquals(0.0, largeTied.getWilcoxonStatistic(), 1e-12);
        assertTrue(Double.isFinite(largeTied.getWilcoxonPValue()));
        assertTrue(largeTied.getWilcoxonPValue() > 0.0 && largeTied.getWilcoxonPValue() < 0.001);
    }

    @Test
    void testEdgeCasesNoNaNOrInfinityAndJacksonRoundTrip() throws Exception {
        // n = 0
        SignificanceComparison empty = StatisticalSignificanceAnalyzer.comparePaired(
                "A", "B", MetricKey.COMPLETION_RATE, new double[0], new double[0]
        );
        assertEquals(0, empty.getSampleCount());
        assertEquals(1.0, empty.getTTestPValue(), 1e-12);
        assertEquals(1.0, empty.getWilcoxonPValue(), 1e-12);
        assertEquals(0.0, empty.getCohensD(), 1e-12);
        assertEquals(SignificanceComparison.DIRECTION_TIE, empty.getDirection());
        assertAllFinite(empty);

        // n = 1
        SignificanceComparison single = StatisticalSignificanceAnalyzer.comparePaired(
                "A", "B", MetricKey.COMPLETION_RATE, new double[]{0.85}, new double[]{0.70}
        );
        assertEquals(1, single.getSampleCount());
        assertEquals(0.15, single.getMeanDiff(), 1e-12);
        assertEquals(0.0, single.getPairedTStatistic(), 1e-12);
        assertEquals(1.0, single.getTTestPValue(), 1e-12);
        assertEquals(1.0, single.getWilcoxonPValue(), 1e-12);
        assertEquals(0.0, single.getCohensD(), 1e-12);
        assertEquals(0.15, single.getCi95Low(), 1e-12);
        assertEquals(0.15, single.getCi95High(), 1e-12);
        assertFalse(single.isSignificantAt005());
        assertFalse(single.isSignificantAt001());
        assertAllFinite(single);

        // Zero variance, identical samples (meanDiff == 0) -> p = 1.0, TIE
        SignificanceComparison zeroVarTie = StatisticalSignificanceAnalyzer.comparePaired(
                "A", "B", MetricKey.COMPLETION_RATE,
                new double[]{0.8, 0.8, 0.8, 0.8, 0.8},
                new double[]{0.8, 0.8, 0.8, 0.8, 0.8}
        );
        assertEquals(0.0, zeroVarTie.getMeanDiff(), 1e-12);
        assertEquals(1.0, zeroVarTie.getTTestPValue(), 1e-12);
        assertEquals(1.0, zeroVarTie.getWilcoxonPValue(), 1e-12);
        assertEquals(0.0, zeroVarTie.getCohensD(), 1e-12);
        assertEquals(SignificanceComparison.DIRECTION_TIE, zeroVarTie.getDirection());
        assertFalse(zeroVarTie.isSignificantAt005());
        assertAllFinite(zeroVarTie);

        // Zero variance, constant non-zero shift -> tTestPValue = 0.0, cohensD = 0.0, no Infinity/NaN
        SignificanceComparison zeroVarShift = StatisticalSignificanceAnalyzer.comparePaired(
                "A", "B", MetricKey.COMPLETION_RATE,
                new double[]{0.9, 0.9, 0.9, 0.9, 0.9},
                new double[]{0.8, 0.8, 0.8, 0.8, 0.8}
        );
        assertEquals(0.1, zeroVarShift.getMeanDiff(), 1e-12);
        assertEquals(0.0, zeroVarShift.getPairedTStatistic(), 1e-12);
        assertEquals(0.0, zeroVarShift.getTTestPValue(), 1e-12);
        assertEquals(0.0, zeroVarShift.getCohensD(), 1e-12);
        assertTrue(zeroVarShift.isSignificantAt005());
        assertTrue(zeroVarShift.isSignificantAt001());
        assertEquals(SignificanceComparison.DIRECTION_BETTER, zeroVarShift.getDirection());
        assertAllFinite(zeroVarShift);

        // Non-finite pairs are ignored gracefully
        SignificanceComparison withNaN = StatisticalSignificanceAnalyzer.comparePaired(
                "A", "B", MetricKey.COMPLETION_RATE,
                new double[]{Double.NaN, 0.9, 0.85, Double.POSITIVE_INFINITY},
                new double[]{0.5, 0.8, 0.75, 0.5}
        );
        assertEquals(2, withNaN.getSampleCount());
        assertAllFinite(withNaN);

        // Validation errors
        assertThrows(IllegalArgumentException.class, () -> StatisticalSignificanceAnalyzer.comparePaired(
                "A", "B", MetricKey.COMPLETION_RATE, new double[]{1.0}, new double[]{1.0, 2.0}
        ));

        // Jackson serialization preserves exact "tTestPValue" property name and round-trips cleanly
        String json = StatisticalSignificanceAnalyzer.toJson(zeroVarShift);
        assertTrue(json.contains("\"tTestPValue\""), "JSON must preserve exact field name tTestPValue");
        assertTrue(json.contains("\"significantAt005\""));
        assertTrue(json.contains("\"significantAt001\""));
        ObjectMapper mapper = new ObjectMapper();
        SignificanceComparison roundTripped = mapper.readValue(json, SignificanceComparison.class);
        assertEquals(zeroVarShift, roundTripped);

        // Markdown table formatting
        String md = StatisticalSignificanceAnalyzer.toMarkdownTable(
                "Test Comparison", Arrays.asList(zeroVarShift, zeroVarTie)
        );
        assertTrue(md.contains("### Test Comparison"));
        assertTrue(md.contains("| Algorithm | Baseline |"));
        assertTrue(md.contains("***"));
        assertTrue(md.contains("ns"));
    }

    @Test
    void testAnalyzeAggregatedBenchmarkReport() {
        MultiSeedBenchmarkRunner runner = new MultiSeedBenchmarkRunner();
        SimulationConfig config = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(1)
                .enableReliabilitySimulation(true)
                .enableNoiseInjection(false)
                .build();

        AggregatedBenchmarkReport report = runner.runPreset(
                SyntheticScenarioGenerator.Preset.CAMPUS_MCS,
                Arrays.asList("DefaultAlgo", "T_Most", "RobustTA"),
                config,
                42L,
                3
        );

        List<SignificanceComparison> rows = StatisticalSignificanceAnalyzer.analyzeReport(
                report, "T_Most", MetricKey.COMPLETION_RATE
        );
        assertEquals(2, rows.size(), "Should compare all non-baseline algorithms against T_Most");
        for (SignificanceComparison row : rows) {
            assertEquals("T_Most", row.getBaselineName());
            assertEquals("completionRate", row.getMetric());
            assertEquals(3, row.getSampleCount());
            assertAllFinite(row);
        }

        // Default overload uses T_Most
        List<SignificanceComparison> defaultRows = StatisticalSignificanceAnalyzer.analyzeReport(
                report, MetricKey.AVG_TRAVEL_DISTANCE
        );
        assertEquals(2, defaultRows.size());
        assertEquals("T_Most", defaultRows.get(0).getBaselineName());

        // Missing baseline throws IllegalArgumentException
        assertThrows(IllegalArgumentException.class, () ->
                StatisticalSignificanceAnalyzer.analyzeReport(report, "NoSuchAlgo", MetricKey.COMPLETION_RATE)
        );
    }

    @Test
    void testPaperReproRunnerEndToEndAndManifestValidation(@TempDir Path tempDir) throws Exception {
        List<String> scenarios = Arrays.asList("CAMPUS_MCS", "geolife_sample");
        PaperReproRunner.ReproResult result = PaperReproRunner.runSuite(tempDir, 42L, 2, scenarios);

        assertEquals(tempDir.toAbsolutePath().normalize(), result.getOutputDir());
        assertEquals(42L, result.getBaseSeed());
        assertEquals(2, result.getSeedCount());
        assertEquals(Arrays.asList(42L, 43L), result.getSeeds());
        assertEquals("T_Most", result.getBaseline());
        assertTrue(result.getAlgorithms().size() >= 5, "Should discover all registered algorithms");
        assertTrue(result.getAlgorithms().contains("T_Most"));

        // 1. Validate LaTeX tables
        Path campusTex = tempDir.resolve("tables").resolve("CAMPUS_MCS.tex");
        Path geolifeTex = tempDir.resolve("tables").resolve("geolife_sample.tex");
        assertTrue(Files.exists(campusTex));
        assertTrue(Files.exists(geolifeTex));
        String campusTexContent = new String(Files.readAllBytes(campusTex), StandardCharsets.UTF_8);
        String geolifeTexContent = new String(Files.readAllBytes(geolifeTex), StandardCharsets.UTF_8);
        assertTrue(campusTexContent.contains("\\begin{table*}[t]"));
        assertTrue(campusTexContent.contains("\\toprule"));
        assertTrue(campusTexContent.contains("\\bottomrule"));
        assertTrue(campusTexContent.contains("Truth MAE"), "CAMPUS_MCS enables noise injection -> Truth MAE column");
        assertTrue(geolifeTexContent.contains("\\begin{table*}[t]"));
        assertFalse(geolifeTexContent.contains("Truth MAE"), "geolife_sample disables noise injection");

        // 2. Validate SVG figures (strict XML parse)
        List<Path> svgFiles = Arrays.asList(
                tempDir.resolve("figures").resolve("CAMPUS_MCS_completionRate.svg"),
                tempDir.resolve("figures").resolve("CAMPUS_MCS_avgTravelDistance.svg"),
                tempDir.resolve("figures").resolve("geolife_sample_completionRate.svg"),
                tempDir.resolve("figures").resolve("geolife_sample_avgTravelDistance.svg")
        );
        for (Path svgFile : svgFiles) {
            assertTrue(Files.exists(svgFile), "Missing SVG: " + svgFile);
            String xml = new String(Files.readAllBytes(svgFile), StandardCharsets.UTF_8);
            Document doc = parseXmlStrict(xml);
            assertEquals("svg", doc.getDocumentElement().getTagName());
            assertEquals("http://www.w3.org/2000/svg", doc.getDocumentElement().getAttribute("xmlns"));
        }

        // 3. Validate BibTeX bibliography (runtime @PaperReference only, zero fabricated built-in entries)
        Path bibPath = tempDir.resolve("references.bib");
        assertTrue(Files.exists(bibPath));
        String bibContent = new String(Files.readAllBytes(bibPath), StandardCharsets.UTF_8);
        assertTrue(bibContent.contains("@misc{crowdos_nwpu,"));
        assertTrue(bibContent.contains("@article{") || bibContent.contains("@inproceedings{"));
        assertFalse(bibContent.contains("CrowdOS algorithm: DefaultAlgo"));
        assertFalse(bibContent.contains("CrowdOS algorithm: T_Most"));

        // 4. Validate statistical_significance.md and statistical_significance.json
        Path sigMdPath = tempDir.resolve("statistical_significance.md");
        Path sigJsonPath = tempDir.resolve("statistical_significance.json");
        assertTrue(Files.exists(sigMdPath));
        assertTrue(Files.exists(sigJsonPath));

        String sigMd = new String(Files.readAllBytes(sigMdPath), StandardCharsets.UTF_8);
        assertTrue(sigMd.contains("## Scenario: CAMPUS_MCS"));
        assertTrue(sigMd.contains("## Scenario: geolife_sample"));
        assertTrue(sigMd.contains("Completion Rate"));
        assertTrue(sigMd.contains("Avg Travel Distance"));
        assertTrue(sigMd.contains("Total Cost"));

        ObjectMapper mapper = new ObjectMapper();
        JsonNode root = mapper.readTree(new String(Files.readAllBytes(sigJsonPath), StandardCharsets.UTF_8));
        assertEquals("T_Most", root.get("baseline").asText());
        assertEquals(42L, root.get("baseSeed").asLong());
        assertEquals(2, root.get("seedCount").asInt());
        for (String sc : scenarios) {
            JsonNode scNode = root.get("scenarios").get(sc);
            assertNotNull(scNode, "Missing scenario in significance JSON: " + sc);
            for (String metricKey : Arrays.asList("completionRate", "avgTravelDistance", "totalCost")) {
                JsonNode arr = scNode.get(metricKey);
                assertNotNull(arr, "Missing metric " + metricKey + " for " + sc);
                assertEquals(result.getAlgorithms().size() - 1, arr.size());
                for (JsonNode item : arr) {
                    SignificanceComparison parsed = mapper.treeToValue(item, SignificanceComparison.class);
                    assertAllFinite(parsed);
                    assertEquals("T_Most", parsed.getBaselineName());
                    assertEquals(2, parsed.getSampleCount());
                }
            }
        }

        // 5. Validate SUMMARY.md
        Path summaryPath = tempDir.resolve("SUMMARY.md");
        assertTrue(Files.exists(summaryPath));
        String summaryContent = new String(Files.readAllBytes(summaryPath), StandardCharsets.UTF_8);
        assertTrue(summaryContent.contains("CAMPUS_MCS"));
        assertTrue(summaryContent.contains("geolife_sample"));
        assertTrue(summaryContent.contains("MANIFEST_SHA256.txt"));

        // 6. Validate MANIFEST_SHA256.txt checksums against every actual file on disk
        Path manifestPath = tempDir.resolve("MANIFEST_SHA256.txt");
        assertTrue(Files.exists(manifestPath));
        List<String> manifestLines = Files.readAllLines(manifestPath, StandardCharsets.UTF_8);
        assertEquals(10, manifestLines.size(),
                "Expected 2 tex + 4 svg + references.bib + sig.md + sig.json + SUMMARY.md = 10 checksums");

        Set<String> manifestPaths = new LinkedHashSet<>();
        for (String line : manifestLines) {
            int sep = line.indexOf("  ");
            assertTrue(sep == 64, "Malformed SHA-256 manifest line: " + line);
            String expectedHash = line.substring(0, 64);
            String relPath = line.substring(66);
            assertTrue(expectedHash.matches("[0-9a-f]{64}"), "Hash must be 64 lowercase hex chars");
            assertTrue(manifestPaths.add(relPath), "Duplicate manifest entry: " + relPath);
            Path targetFile = tempDir.resolve(relPath);
            assertTrue(Files.exists(targetFile), "Manifest references missing file: " + relPath);
            assertEquals(expectedHash, PaperReproRunner.sha256Hex(targetFile),
                    "SHA-256 mismatch for " + relPath);
        }
        assertTrue(manifestPaths.contains("tables/CAMPUS_MCS.tex"));
        assertTrue(manifestPaths.contains("figures/geolife_sample_avgTravelDistance.svg"));
        assertTrue(manifestPaths.contains("references.bib"));
        assertTrue(manifestPaths.contains("statistical_significance.md"));
        assertTrue(manifestPaths.contains("statistical_significance.json"));
        assertTrue(manifestPaths.contains("SUMMARY.md"));
    }

    @Test
    void testCliArgumentParsingAndPathSanitization(@TempDir Path tempDir) {
        Path messyDir = tempDir.resolve("sub").resolve("..").resolve("clean-out");
        PaperReproRunner.CliOptions opts = PaperReproRunner.parseArgs(new String[]{
                "--out", messyDir.toString(),
                "--seed", "99",
                "--seeds", "3",
                "--scenarios", "CAMPUS_MCS,geolife_sample"
        });
        assertEquals(tempDir.resolve("clean-out").toAbsolutePath().normalize(), opts.getOutDir());
        assertEquals(99L, opts.getBaseSeed());
        assertEquals(3, opts.getSeedCount());
        assertEquals(Arrays.asList("CAMPUS_MCS", "geolife_sample"), opts.getScenarios());
        assertFalse(opts.isHelpRequested());

        // Equals syntax and defaults
        PaperReproRunner.CliOptions eqOpts = PaperReproRunner.parseArgs(new String[]{
                "--seed=7", "--seeds=2"
        });
        assertEquals(7L, eqOpts.getBaseSeed());
        assertEquals(2, eqOpts.getSeedCount());
        assertEquals(PaperReproRunner.DEFAULT_SCENARIOS, eqOpts.getScenarios());

        // Help flag
        PaperReproRunner.CliOptions helpOpts = PaperReproRunner.parseArgs(new String[]{"--help"});
        assertTrue(helpOpts.isHelpRequested());

        // Invalid CLI options
        assertThrows(IllegalArgumentException.class, () ->
                PaperReproRunner.parseArgs(new String[]{"--unknown", "val"}));
        assertThrows(IllegalArgumentException.class, () ->
                PaperReproRunner.parseArgs(new String[]{"--seeds", "0"}));
        assertThrows(IllegalArgumentException.class, () ->
                PaperReproRunner.parseArgs(new String[]{"--out", "bad\0path"}));
        assertThrows(IllegalArgumentException.class, () ->
                PaperReproRunner.runSuite(tempDir, 42L, 1, Collections.singletonList("UNKNOWN_SCENARIO")));
    }

    @Test
    void testPaperReproRunnerCliMainOnRobustHeteroAndFoursquare(@TempDir Path tempDir) throws Exception {
        Path cliOut = tempDir.resolve("cli-out");
        PaperReproRunner.main(new String[]{
                "--out", cliOut.toString(),
                "--seed", "42",
                "--seeds", "2",
                "--scenarios", "ROBUST_STRESS,HETERO_COLLAB,foursquare_sample"
        });

        assertTrue(Files.exists(cliOut.resolve("tables").resolve("ROBUST_STRESS.tex")));
        assertTrue(Files.exists(cliOut.resolve("tables").resolve("HETERO_COLLAB.tex")));
        assertTrue(Files.exists(cliOut.resolve("tables").resolve("foursquare_sample.tex")));
        String robustTex = new String(
                Files.readAllBytes(cliOut.resolve("tables").resolve("ROBUST_STRESS.tex")),
                StandardCharsets.UTF_8
        );
        assertTrue(robustTex.contains("Truth MAE"), "ROBUST_STRESS must enable noise injection");
        assertTrue(Files.exists(cliOut.resolve("figures").resolve("ROBUST_STRESS_completionRate.svg")));
        assertTrue(Files.exists(cliOut.resolve("figures").resolve("HETERO_COLLAB_avgTravelDistance.svg")));
        assertTrue(Files.exists(cliOut.resolve("figures").resolve("foursquare_sample_completionRate.svg")));
        assertTrue(Files.exists(cliOut.resolve("references.bib")));
        assertTrue(Files.exists(cliOut.resolve("statistical_significance.md")));
        assertTrue(Files.exists(cliOut.resolve("statistical_significance.json")));
        assertTrue(Files.exists(cliOut.resolve("SUMMARY.md")));
        assertTrue(Files.exists(cliOut.resolve("MANIFEST_SHA256.txt")));

        // Help invocation exits cleanly without creating files
        Path helpDir = tempDir.resolve("help-should-not-exist");
        PaperReproRunner.main(new String[]{"--out", helpDir.toString(), "--help"});
        assertFalse(Files.exists(helpDir));
    }

    private static void assertAllFinite(SignificanceComparison c) {
        assertTrue(Double.isFinite(c.getAlgoMean()));
        assertTrue(Double.isFinite(c.getAlgoStd()));
        assertTrue(Double.isFinite(c.getBaselineMean()));
        assertTrue(Double.isFinite(c.getBaselineStd()));
        assertTrue(Double.isFinite(c.getMeanDiff()));
        assertTrue(Double.isFinite(c.getPairedTStatistic()));
        assertTrue(Double.isFinite(c.getTTestPValue()));
        assertTrue(c.getTTestPValue() >= 0.0 && c.getTTestPValue() <= 1.0);
        assertTrue(Double.isFinite(c.getWilcoxonStatistic()));
        assertTrue(Double.isFinite(c.getWilcoxonPValue()));
        assertTrue(c.getWilcoxonPValue() >= 0.0 && c.getWilcoxonPValue() <= 1.0);
        assertTrue(Double.isFinite(c.getCohensD()));
        assertTrue(Double.isFinite(c.getCi95Low()));
        assertTrue(Double.isFinite(c.getCi95High()));
        assertTrue(c.getCi95Low() <= c.getCi95High() + 1e-12);
    }

    private static Document parseXmlStrict(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(new InputSource(new StringReader(xml)));
    }
}
