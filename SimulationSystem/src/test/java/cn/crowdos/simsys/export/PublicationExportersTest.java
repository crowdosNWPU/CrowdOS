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
package cn.crowdos.simsys.export;

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.simsys.engine.SimulationConfig;
import cn.crowdos.simsys.experiment.AggregatedBenchmarkReport;
import cn.crowdos.simsys.experiment.MetricKey;
import cn.crowdos.simsys.experiment.MultiSeedBenchmarkRunner;
import cn.crowdos.simsys.experiment.ParameterSweepReport;
import cn.crowdos.simsys.experiment.ParameterSweepRunner;
import cn.crowdos.simsys.experiment.SweepConfig;
import cn.crowdos.simsys.experiment.SweepParameter;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import cn.crowdos.simsys.scenario.SyntheticScenarioGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PublicationExportersTest {

    @Test
    void testLatexReportExporterForBenchmarkAndSweep(@TempDir Path tempDir) throws IOException {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec scenario = generator.generate(
                SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 42L, 12, 8
        );
        scenario.setName("campus_mcs_100%");

        SimulationConfig simConfig = SimulationConfig.builder()
                .seed(42L)
                .timeSlots(1)
                .enableReliabilitySimulation(true)
                .enableNoiseInjection(true)
                .maliciousWorkerRatio(0.15)
                .build();

        MultiSeedBenchmarkRunner multiRunner = new MultiSeedBenchmarkRunner();
        AggregatedBenchmarkReport aggReport = multiRunner.run(
                scenario,
                Arrays.asList("DefaultAlgo", "T_Most", "GGA_I", "STCorrelatedMTA"),
                simConfig,
                42L,
                3
        );

        String latex = LatexReportExporter.toLatexTable(aggReport);
        assertTrue(latex.contains("\\begin{table*}[t]"));
        assertTrue(latex.contains("\\toprule"));
        assertTrue(latex.contains("\\midrule"));
        assertTrue(latex.contains("\\bottomrule"));
        assertTrue(latex.contains("\\caption{"));
        assertTrue(latex.contains("\\label{tab:crowdos_bench_"));
        assertTrue(latex.contains("$\\pm$"));
        assertTrue(latex.contains("\\textbf{"));
        // Verify LaTeX escaping of underscores and percent signs
        assertTrue(latex.contains("T\\_Most"));
        assertTrue(latex.contains("GGA\\_I"));
        assertTrue(latex.contains("campus\\_mcs\\_100\\%"));
        assertTrue(latex.contains("Truth MAE"));

        Path texFile = tempDir.resolve("benchmark.tex");
        LatexReportExporter.exportLatex(aggReport, texFile);
        assertEquals(latex, new String(Files.readAllBytes(texFile), StandardCharsets.UTF_8));

        // Sweep LaTeX table
        ParameterSweepRunner sweepRunner = new ParameterSweepRunner();
        ParameterSweepReport sweepReport = sweepRunner.run(SweepConfig.builder()
                .parameter(SweepParameter.PARTICIPANT_COUNT)
                .values(10, 18)
                .algorithms(Arrays.asList("T_Most", "RobustTA"))
                .basePreset("CAMPUS_MCS")
                .baseSeed(42L)
                .seedsPerPoint(2)
                .build());

        String sweepLatex = LatexReportExporter.toLatexTable(sweepReport, MetricKey.COMPLETION_RATE);
        assertTrue(sweepLatex.contains("\\begin{table*}[t]"));
        assertTrue(sweepLatex.contains("\\toprule"));
        assertTrue(sweepLatex.contains("T\\_Most"));
        assertTrue(sweepLatex.contains("RobustTA"));
        assertTrue(sweepLatex.contains("\\textbf{"));
        assertTrue(sweepLatex.contains("$\\pm$"));

        assertEquals("a\\_b\\%c\\&d\\$e\\#f", LatexReportExporter.escapeLatex("a_b%c&d$e#f"));
    }

    @Test
    void testBibTexExporterVerifiedEntriesAndZeroFabrication() {
        List<String> requested = Arrays.asList(
                "DefaultAlgo",
                "T_Most",
                "PTMost",
                "STCorrelatedMTA",
                "CompactDAG",
                "OnlineMultiSkill",
                "RobustTA",
                "TaskMe",
                "PrivacyTruthfulAuction"
        );

        String bib = BibTexExporter.toBibTex(requested);
        assertTrue(bib.contains("@misc{crowdos_nwpu,"), "Must include CrowdOS software citation");
        assertTrue(bib.contains("https://github.com/crowdosNWPU/CrowdOS"));

        // Verify IEEE TMC papers are @article with real verified authors/venues
        assertTrue(bib.contains("@article{"), "IEEE TMC papers must use @article");
        assertTrue(bib.contains("Liang Wang and Zhiwen Yu and Daqing Zhang and Bin Guo and Chi Harold Liu"));
        assertTrue(bib.contains("journal   = {IEEE TMC}"));
        assertTrue(bib.contains("Towards Robust Task Assignment in Mobile Crowdsensing Systems"));
        assertTrue(bib.contains("Towards Privacy-Driven Truthful Incentives for Mobile Crowdsensing Under Untrusted Platform"));

        // Verify ACM UbiComp paper (TaskMe) is @inproceedings with verified authors
        assertTrue(bib.contains("@inproceedings{"), "ACM UbiComp paper must use @inproceedings");
        assertTrue(bib.contains("Yan Liu and Bin Guo and Yang Wang and Wenle Wu and Zhiwen Yu and Daqing Zhang"));
        assertTrue(bib.contains("booktitle = {ACM UbiComp}"));

        // Verify built-in algorithms NEVER generate fabricated citations
        assertFalse(bib.contains("CrowdOS algorithm: DefaultAlgo"));
        assertFalse(bib.contains("CrowdOS algorithm: T_Most"));
        assertFalse(bib.contains("CrowdOS algorithm: PTMost"));

        // Built-in-only call emits ONLY @misc{crowdos_nwpu}
        String builtInOnly = BibTexExporter.toBibTex(Arrays.asList("DefaultAlgo", "T_Most"));
        assertTrue(builtInOnly.contains("@misc{crowdos_nwpu,"));
        assertFalse(builtInOnly.contains("@article{"));
        assertFalse(builtInOnly.contains("@inproceedings{"));

        // Verify 2-arg overload using explicit AlgorithmCatalog
        AlgorithmCatalog catalog;
        try {
            Kernel.shutdown();
            CrowdKernel kernel = Kernel.getKernel();
            kernel.initial();
            catalog = AlgorithmCatalog.fromKernel(kernel);
        } finally {
            Kernel.shutdown();
        }
        String explicitBib = BibTexExporter.toBibTex(Collections.singletonList("TaskMe"), catalog);
        assertTrue(explicitBib.contains("@inproceedings{liu2016_taskme,"));
    }

    @Test
    void testSvgChartExporterProducesValidXmlWithErrorBarsAndLegend(@TempDir Path tempDir) throws Exception {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec scenario = generator.generate(
                SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 77L, 12, 8
        );
        scenario.setName("Campus <MCS> & Test"); // verify XML escaping

        MultiSeedBenchmarkRunner multiRunner = new MultiSeedBenchmarkRunner();
        AggregatedBenchmarkReport aggReport = multiRunner.run(
                scenario,
                Arrays.asList("DefaultAlgo", "T_Most", "STCorrelatedMTA", "RobustTA", "TaskMe"),
                SimulationConfig.builder().seed(42L).timeSlots(1).enableReliabilitySimulation(true).build(),
                42L,
                3
        );

        String barSvg = SvgChartExporter.toBenchmarkBarChartSvg(aggReport, MetricKey.COMPLETION_RATE);
        Document barDoc = parseXmlStrict(barSvg);
        Element barRoot = barDoc.getDocumentElement();
        assertEquals("svg", barRoot.getTagName());
        assertEquals("http://www.w3.org/2000/svg", barRoot.getAttribute("xmlns"));
        assertFalse(barRoot.getAttribute("viewBox").isEmpty());
        assertTrue(countElementsByClass(barDoc, "g", "error-bar") >= 5, "Bar chart must include error-bar groups");
        assertTrue(barDoc.getElementsByTagName("line").getLength() >= 15, "Bar chart must contain grid/axis/error-bar lines");
        assertEquals(1, countElementsByClass(barDoc, "g", "legend"), "Bar chart must contain a legend");
        assertTrue(barSvg.contains("#0072B2"), "Must use Okabe-Ito palette");
        assertTrue(barSvg.contains("Campus &lt;MCS&gt; &amp; Test"), "Must XML-escape title text");

        // Graceful empty-metric SVG when truthMae is null
        String emptyMaeSvg = SvgChartExporter.toBenchmarkBarChartSvg(aggReport, MetricKey.TRUTH_MAE);
        Document emptyDoc = parseXmlStrict(emptyMaeSvg);
        assertEquals("svg", emptyDoc.getDocumentElement().getTagName());

        // Parameter sweep line chart SVG
        ParameterSweepRunner sweepRunner = new ParameterSweepRunner();
        ParameterSweepReport sweepReport = sweepRunner.run(SweepConfig.builder()
                .parameter(SweepParameter.PARTICIPANT_COUNT)
                .values(8, 12, 16)
                .algorithms(Arrays.asList("DefaultAlgo", "T_Most", "STCorrelatedMTA", "RobustTA"))
                .basePreset("CAMPUS_MCS")
                .baseSeed(42L)
                .seedsPerPoint(2)
                .build());

        String lineSvg = SvgChartExporter.toSweepLineChartSvg(sweepReport, MetricKey.ASSIGNMENT_RATE);
        Document lineDoc = parseXmlStrict(lineSvg);
        assertEquals("svg", lineDoc.getDocumentElement().getTagName());
        assertEquals("http://www.w3.org/2000/svg", lineDoc.getDocumentElement().getAttribute("xmlns"));
        assertEquals(4, lineDoc.getElementsByTagName("polyline").getLength(), "Expected 4 series polylines");
        assertTrue(countElementsByClass(lineDoc, "g", "error-bar") >= 12, "Expected error bars for 4x3 sweep points");
        assertEquals(1, countElementsByClass(lineDoc, "g", "legend"), "Line chart must contain a legend");
        // Verify distinct marker shapes (circle, rect, polygon)
        assertTrue(lineDoc.getElementsByTagName("circle").getLength() > 0);
        assertTrue(lineDoc.getElementsByTagName("rect").getLength() > 1);
        assertTrue(lineDoc.getElementsByTagName("polygon").getLength() > 0);

        Path svgFile = tempDir.resolve("sweep.svg");
        SvgChartExporter.exportSweepLineChartSvg(sweepReport, MetricKey.ASSIGNMENT_RATE, svgFile);
        assertEquals(lineSvg, new String(Files.readAllBytes(svgFile), StandardCharsets.UTF_8));
    }

    @Test
    void testSweepReportExporterMarkdownCsvAndJsonRoundTrip(@TempDir Path tempDir) throws IOException {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec scenario = generator.generate(
                SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 42L, 12, 8
        );

        MultiSeedBenchmarkRunner multiRunner = new MultiSeedBenchmarkRunner();
        AggregatedBenchmarkReport aggReport = multiRunner.run(
                scenario,
                Arrays.asList("DefaultAlgo", "RobustTA"),
                SimulationConfig.builder().seed(42L).enableReliabilitySimulation(true).enableNoiseInjection(true)
                        .maliciousWorkerRatio(0.2).build(),
                42L,
                2
        );

        String aggMd = SweepReportExporter.toMarkdown(aggReport);
        assertTrue(aggMd.contains("# CrowdOS Multi-Seed Benchmark Report"));
        assertTrue(aggMd.contains("DefaultAlgo"));
        assertTrue(aggMd.contains("RobustTA"));
        assertTrue(aggMd.contains("±"));

        String aggCsv = SweepReportExporter.toCsv(aggReport);
        String[] aggLines = aggCsv.trim().split("\\r?\\n");
        assertEquals(3, aggLines.length);
        assertEquals(21, aggLines[0].split(",", -1).length);

        String aggJson = SweepReportExporter.toJson(aggReport);
        AggregatedBenchmarkReport parsedAgg = SweepReportExporter.aggregatedFromJson(aggJson);
        assertEquals(aggReport, parsedAgg);

        ParameterSweepRunner sweepRunner = new ParameterSweepRunner();
        ParameterSweepReport sweepReport = sweepRunner.run(SweepConfig.builder()
                .parameter(SweepParameter.TASK_COUNT)
                .values(6, 10)
                .algorithms(Arrays.asList("DefaultAlgo", "TaskMe"))
                .basePreset("CAMPUS_MCS")
                .baseSeed(42L)
                .seedsPerPoint(2)
                .build());

        String sweepMd = SweepReportExporter.toMarkdown(sweepReport, MetricKey.AVG_TRAVEL_DISTANCE);
        assertTrue(sweepMd.contains("# CrowdOS Parameter Sweep Report"));
        assertTrue(sweepMd.contains("| DefaultAlgo |"));
        assertTrue(sweepMd.contains("| TaskMe |"));

        String sweepCsv = SweepReportExporter.toCsv(sweepReport);
        String[] sweepLines = sweepCsv.trim().split("\\r?\\n");
        assertEquals(1 + 2 * 2, sweepLines.length);
        assertEquals(24, sweepLines[0].split(",", -1).length);

        String focusedCsv = SweepReportExporter.toCsv(sweepReport, MetricKey.ASSIGNMENT_RATE);
        String[] focusedLines = focusedCsv.trim().split("\\r?\\n");
        assertEquals(1 + 2 * 2, focusedLines.length);

        String sweepJson = SweepReportExporter.toJson(sweepReport);
        ParameterSweepReport parsedSweep = SweepReportExporter.sweepFromJson(sweepJson);
        assertEquals(sweepReport, parsedSweep);

        Path jsonFile = tempDir.resolve("sweep.json");
        SweepReportExporter.exportJson(sweepReport, jsonFile);
        assertEquals(sweepJson, new String(Files.readAllBytes(jsonFile), StandardCharsets.UTF_8));
    }

    private static Document parseXmlStrict(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(new InputSource(new StringReader(xml)));
    }

    private static int countElementsByClass(Document doc, String tagName, String className) {
        NodeList nodes = doc.getElementsByTagName(tagName);
        int count = 0;
        for (int i = 0; i < nodes.getLength(); i++) {
            Element el = (Element) nodes.item(i);
            if (className.equals(el.getAttribute("class"))) {
                count++;
            }
        }
        return count;
    }
}
