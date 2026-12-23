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
package cn.crowdos.cli.command;

import cn.crowdos.cli.CrowdOSCliMain;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrowdOSM4CliTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final class RunResult {
        final int exitCode;
        final String stdout;
        final String stderr;

        RunResult(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout;
            this.stderr = stderr;
        }
    }

    private RunResult runCli(String stdinText, String... args) throws Exception {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        InputStream in = new ByteArrayInputStream(
                (stdinText == null ? "" : stdinText).getBytes(StandardCharsets.UTF_8)
        );
        int code = CrowdOSCliMain.execute(
                args,
                in,
                new PrintStream(outBuf, true, "UTF-8"),
                new PrintStream(errBuf, true, "UTF-8")
        );
        return new RunResult(
                code,
                new String(outBuf.toByteArray(), StandardCharsets.UTF_8),
                new String(errBuf.toByteArray(), StandardCharsets.UTF_8)
        );
    }

    private static void assertValidSvgXml(String svg) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document doc = factory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)));
        assertEquals("svg", doc.getDocumentElement().getLocalName());
    }

    @Test
    void shouldListSamplesAndImportBuiltInSampleDatasets(@TempDir Path tempDir) throws Exception {
        RunResult help = runCli(null, "--help");
        assertEquals(0, help.exitCode);
        assertTrue(help.stdout.contains("crowdos sim import"));
        assertTrue(help.stdout.contains("crowdos sim sweep"));

        RunResult listTable = runCli(null, "sim", "import", "--list-samples");
        assertEquals(0, listTable.exitCode, listTable.stderr);
        assertTrue(listTable.stdout.contains("geolife_sample"));
        assertTrue(listTable.stdout.contains("foursquare_sample"));

        RunResult listJson = runCli(null, "sim", "import", "--list-samples", "--format", "json");
        assertEquals(0, listJson.exitCode, listJson.stderr);
        JsonNode samplesArr = MAPPER.readTree(listJson.stdout);
        assertTrue(samplesArr.isArray());
        assertEquals(2, samplesArr.size());

        // --sample without explicit --format defaults cleanly to geolife_sample
        RunResult defaultSample = runCli(null, "sim", "import", "--sample", "--tasks", "6", "--participants", "8");
        assertEquals(0, defaultSample.exitCode, defaultSample.stderr);
        JsonNode defaultJson = MAPPER.readTree(defaultSample.stdout);
        assertEquals("geolife_sample", defaultJson.get("name").asText());
        assertTrue(defaultJson.get("tasks").size() <= 6);
        assertTrue(defaultJson.get("participants").size() <= 8);

        // --format foursquare --sample --out <file>
        Path fsOut = tempDir.resolve("foursquare.json");
        RunResult fsSample = runCli(null,
                "sim", "import",
                "--format", "foursquare",
                "--sample",
                "--tasks", "10",
                "--participants", "14",
                "--slots", "3",
                "--seed", "42",
                "--out", fsOut.toString());
        assertEquals(0, fsSample.exitCode, fsSample.stderr);
        assertTrue(Files.exists(fsOut));
        JsonNode fsSpec = MAPPER.readTree(Files.readAllBytes(fsOut));
        assertEquals("foursquare_sample", fsSpec.get("name").asText());
        assertTrue(fsSpec.get("tasks").size() <= 10);
        assertTrue(fsSpec.get("participants").size() <= 14);
    }

    @Test
    void shouldImportGeoLifeFoursquareAndTaxiFilesFromDisk(@TempDir Path tempDir) throws Exception {
        // 1. GeoLife .plt file
        Path pltFile = tempDir.resolve("sample.plt");
        String pltContent = "Geolife trajectory\nWGS 84\nAltitude is in Feet\nReserved 3\n"
                + "0,2,255,My Track,0,0,2,8421376\n0\n"
                + "# user=u1\n"
                + "39.9840,116.3180,0,492,40000.1,2009-07-01,08:00:00\n"
                + "39.9842,116.3182,0,492,40000.2,2009-07-01,08:05:00\n"
                + "# user=u2\n"
                + "39.9920,116.3260,0,492,40000.3,2009-07-01,08:10:00\n"
                + "39.9922,116.3262,0,492,40000.4,2009-07-01,08:15:00\n"
                + "# user=u3\n"
                + "39.9880,116.3220,0,492,40000.5,2009-07-01,08:20:00\n"
                + "39.9881,116.3221,0,492,40000.6,2009-07-01,08:25:00\n";
        Files.write(pltFile, pltContent.getBytes(StandardCharsets.UTF_8));

        Path geoOut = tempDir.resolve("geo-out.json");
        RunResult geoRes = runCli(null,
                "sim", "import",
                "--format", "geolife",
                "--input", pltFile.toString(),
                "--tasks", "4",
                "--participants", "4",
                "--slots", "2",
                "--seed", "7",
                "--out", geoOut.toString());
        assertEquals(0, geoRes.exitCode, geoRes.stderr);
        assertTrue(Files.exists(geoOut));
        JsonNode geoJson = MAPPER.readTree(Files.readAllBytes(geoOut));
        assertEquals(3, geoJson.get("participants").size());
        assertTrue(geoJson.get("tasks").size() > 0);
        assertEquals("GEOLIFE", geoJson.at("/metadata/datasetFormat").asText());

        // 2. Foursquare TSV file
        Path tsvFile = tempDir.resolve("checkins.tsv");
        String tsvContent = "user_id\tvenue_id\tcategory\tlat\tlon\ttimestamp\n"
                + "u1\tv1\tUniversity Library\t34.2400\t108.9100\t2024-05-01 09:00:00\n"
                + "u2\tv2\tSubway Station\t34.2450\t108.9180\t2024-05-01 09:30:00\n"
                + "u3\tv3\tCity Park\t34.2500\t108.9250\t2024-05-01 10:00:00\n"
                + "u1\tv2\tSubway Station\t34.2450\t108.9180\t2024-05-01 10:15:00\n";
        Files.write(tsvFile, tsvContent.getBytes(StandardCharsets.UTF_8));

        RunResult fsRes = runCli(null,
                "sim", "import",
                "--format", "foursquare",
                "--input", tsvFile.toString(),
                "--tasks", "3",
                "--participants", "3",
                "--slots", "2");
        assertEquals(0, fsRes.exitCode, fsRes.stderr);
        JsonNode fsJson = MAPPER.readTree(fsRes.stdout);
        assertEquals(3, fsJson.get("participants").size());
        assertEquals(3, fsJson.get("tasks").size());
        assertEquals("FOURSQUARE", fsJson.at("/metadata/datasetFormat").asText());

        // 3. Taxi trace CSV file
        Path taxiFile = tempDir.resolve("taxi.csv");
        String taxiContent = "vehicle_id,timestamp,lat,lon\n"
                + "cab1,2024-05-01 08:00:00,41.8902,12.4922\n"
                + "cab1,2024-05-01 08:15:00,41.8950,12.4960\n"
                + "cab2,2024-05-01 08:05:00,41.9000,12.5000\n"
                + "cab2,2024-05-01 08:25:00,41.9040,12.5050\n"
                + "cab3,2024-05-01 08:10:00,41.8850,12.4880\n"
                + "cab3,2024-05-01 08:30:00,41.8890,12.4910\n";
        Files.write(taxiFile, taxiContent.getBytes(StandardCharsets.UTF_8));

        Path taxiOut = tempDir.resolve("taxi-out.json");
        RunResult taxiRes = runCli(null,
                "sim", "import",
                "--format", "taxi",
                "--input", taxiFile.toString(),
                "--tasks", "3",
                "--participants", "3",
                "--slots", "2",
                "--out", taxiOut.toString());
        assertEquals(0, taxiRes.exitCode, taxiRes.stderr);
        assertTrue(Files.exists(taxiOut));
        JsonNode taxiJson = MAPPER.readTree(Files.readAllBytes(taxiOut));
        assertEquals(3, taxiJson.get("participants").size());
        assertTrue(taxiJson.get("tasks").size() > 0);
        assertEquals("TAXI", taxiJson.at("/metadata/datasetFormat").asText());

        // Error case: TAXI has no built-in sample
        RunResult badTaxiSample = runCli(null, "sim", "import", "--format", "taxi", "--sample");
        assertNotEquals(0, badTaxiSample.exitCode);
    }

    @Test
    void shouldRunMultiSeedBenchmarkWithDatasetAndAllPublicationFormats(@TempDir Path tempDir) throws Exception {
        Path texOut = tempDir.resolve("bench.tex");
        RunResult latexRun = runCli(null,
                "sim", "benchmark",
                "--algos", "RobustTA,STCorrelatedMTA,T_Most",
                "--dataset", "geolife_sample",
                "--seed", "42",
                "--seeds", "3",
                "--slots", "3",
                "--reliability",
                "--format", "latex",
                "--out", texOut.toString());
        assertEquals(0, latexRun.exitCode, latexRun.stderr);
        assertTrue(Files.exists(texOut));
        assertTrue(latexRun.stdout.contains("\\begin{table*}"));
        assertTrue(latexRun.stdout.contains("\\toprule"));
        assertTrue(latexRun.stdout.contains("RobustTA"));
        assertTrue(latexRun.stdout.contains("T\\_Most"));

        RunResult bibRun = runCli(null,
                "sim", "benchmark",
                "--algos", "RobustTA,STCorrelatedMTA,T_Most",
                "--dataset", "geolife_sample",
                "--seed", "42",
                "--seeds", "3",
                "--format", "bibtex");
        assertEquals(0, bibRun.exitCode, bibRun.stderr);
        assertTrue(bibRun.stdout.contains("@misc{crowdos_nwpu"));
        assertTrue(bibRun.stdout.contains("@article{"));
        assertTrue(bibRun.stdout.contains("RobustTA"));
        assertTrue(bibRun.stdout.contains("STCorrelatedMTA"));

        Path svgOut = tempDir.resolve("bench.svg");
        RunResult svgRun = runCli(null,
                "sim", "benchmark",
                "--algos", "RobustTA,T_Most",
                "--preset", "ROBUST_STRESS",
                "--seed", "42",
                "--seeds", "3",
                "--reliability",
                "--metric", "completionRate",
                "--format", "svg",
                "--out", svgOut.toString());
        assertEquals(0, svgRun.exitCode, svgRun.stderr);
        assertTrue(Files.exists(svgOut));
        assertValidSvgXml(svgRun.stdout);
        assertTrue(svgRun.stdout.contains("RobustTA"));

        // Single-seed publication export (--seeds defaults to 1)
        RunResult singleLatex = runCli(null,
                "sim", "benchmark",
                "--algos", "RobustTA,T_Most",
                "--dataset", "foursquare_sample",
                "--seed", "42",
                "--format", "latex");
        assertEquals(0, singleLatex.exitCode, singleLatex.stderr);
        assertTrue(singleLatex.stdout.contains("\\begin{table*}"));
    }

    @Test
    void shouldRunParameterSweepInAllSixFormats(@TempDir Path tempDir) throws Exception {
        // 1. LaTeX on preset
        Path latexOut = tempDir.resolve("sweep.tex");
        RunResult latexRun = runCli(null,
                "sim", "sweep",
                "--param", "RELIABILITY_FLOOR",
                "--values", "0.4,0.8",
                "--algos", "RobustTA,T_Most",
                "--preset", "ROBUST_STRESS",
                "--seed", "42",
                "--seeds", "2",
                "--metric", "completionRate",
                "--format", "latex",
                "--out", latexOut.toString());
        assertEquals(0, latexRun.exitCode, latexRun.stderr);
        assertTrue(Files.exists(latexOut));
        assertTrue(latexRun.stdout.contains("\\begin{table*}"));
        assertTrue(latexRun.stdout.contains("\\textbf{"));

        // 2. BibTeX on geolife_sample
        RunResult bibRun = runCli(null,
                "sim", "sweep",
                "--param", "PARTICIPANT_COUNT",
                "--values", "8,14",
                "--algos", "RobustTA,STCorrelatedMTA",
                "--dataset", "geolife_sample",
                "--seeds", "2",
                "--format", "bibtex");
        assertEquals(0, bibRun.exitCode, bibRun.stderr);
        assertTrue(bibRun.stdout.contains("@misc{crowdos_nwpu"));
        assertTrue(bibRun.stdout.contains("STCorrelatedMTA"));

        // 3. SVG line chart
        Path svgOut = tempDir.resolve("sweep.svg");
        RunResult svgRun = runCli(null,
                "sim", "sweep",
                "--param", "MALICIOUS_RATIO",
                "--values", "0.0,0.3",
                "--algos", "RobustTA,T_Most",
                "--preset", "CAMPUS_MCS",
                "--seeds", "2",
                "--metric", "truthMae",
                "--format", "svg",
                "--out", svgOut.toString());
        assertEquals(0, svgRun.exitCode, svgRun.stderr);
        assertTrue(Files.exists(svgOut));
        assertValidSvgXml(svgRun.stdout);
        assertTrue(svgRun.stdout.contains("<polyline"));

        // 4. Markdown
        RunResult mdRun = runCli(null,
                "sim", "sweep",
                "--param", "BUDGET_SCALE",
                "--values", "0.8,1.2",
                "--algos", "STCorrelatedMTA,T_Most",
                "--preset", "CAMPUS_MCS",
                "--seeds", "2",
                "--metric", "completionRate",
                "--format", "md");
        assertEquals(0, mdRun.exitCode, mdRun.stderr);
        assertTrue(mdRun.stdout.contains("# CrowdOS Parameter Sweep Report"));
        assertTrue(mdRun.stdout.contains("| STCorrelatedMTA"));

        // 5. CSV
        RunResult csvRun = runCli(null,
                "sim", "sweep",
                "--param", "TASK_COUNT",
                "--values", "6,10",
                "--algos", "RobustTA,T_Most",
                "--preset", "CAMPUS_MCS",
                "--seeds", "2",
                "--format", "csv");
        assertEquals(0, csvRun.exitCode, csvRun.stderr);
        assertTrue(csvRun.stdout.contains("parameter,parameter_value,parameter_label,algorithm_name"));
        assertTrue(csvRun.stdout.contains("TASK_COUNT"));

        // 6. JSON on saved scenario file
        Path scenarioFile = tempDir.resolve("base-scenario.json");
        RunResult genRes = runCli(null,
                "sim", "generate",
                "--preset", "CAMPUS_MCS",
                "--seed", "42",
                "--tasks", "6",
                "--participants", "10",
                "--out", scenarioFile.toString());
        assertEquals(0, genRes.exitCode, genRes.stderr);

        RunResult jsonRun = runCli(null,
                "sim", "sweep",
                "--param", "TIME_SLOTS",
                "--values", "1,2",
                "--algos", "RobustTA,T_Most",
                "--scenario", scenarioFile.toString(),
                "--seeds", "2",
                "--format", "json");
        assertEquals(0, jsonRun.exitCode, jsonRun.stderr);
        JsonNode reportNode = MAPPER.readTree(jsonRun.stdout);
        assertEquals("TIME_SLOTS", reportNode.get("parameter").asText());
        assertEquals(2, reportNode.get("points").size());
        assertEquals(2, reportNode.get("algorithms").size());
    }
}
