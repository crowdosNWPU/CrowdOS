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
package cn.crowdos.cli.command;

import cn.crowdos.cli.CrowdOSCliMain;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrowdOSCliCommandTest {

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

    @Test
    void shouldPrintExactVersionAndHelp() throws Exception {
        RunResult version = runCli(null, "--version");
        assertEquals(0, version.exitCode);
        assertEquals("CrowdOS CLI v2.0", version.stdout.trim());
        assertTrue(version.stderr.isEmpty());

        RunResult help = runCli(null, "--help");
        assertEquals(0, help.exitCode);
        assertTrue(help.stdout.contains("crowdos algo list"));
        assertTrue(help.stdout.contains("crowdos sim generate"));
        assertTrue(help.stdout.contains("crowdos task assign"));
        assertTrue(help.stdout.contains("crowdos sim benchmark"));
        assertTrue(help.stdout.contains("crowdos data quality"));
        assertTrue(help.stdout.contains("crowdos plugin scaffold"));
        assertTrue(help.stdout.contains("crowdos agent"));
        assertTrue(help.stdout.contains("crowdos mcp"));
    }

    @Test
    void shouldListAlgorithmsInTableMarkdownAndJsonFormats() throws Exception {
        RunResult allTable = runCli(null, "algo", "list", "--format", "table");
        assertEquals(0, allTable.exitCode);
        assertTrue(allTable.stdout.contains("STCorrelatedMTA"));
        assertTrue(allTable.stdout.contains("RobustTA"));
        assertTrue(allTable.stdout.contains("T_Most"));

        RunResult papersMd = runCli(null, "algo", "list", "--papers", "--format", "md");
        assertEquals(0, papersMd.exitCode);
        assertTrue(papersMd.stdout.contains("| Algorithm |"));
        assertTrue(papersMd.stdout.contains("CompactDAG"));
        assertFalse(papersMd.stdout.contains("| T_Most |"));

        RunResult papersJson = runCli(null, "algo", "list", "--papers", "--format", "json");
        assertEquals(0, papersJson.exitCode);
        JsonNode arr = MAPPER.readTree(papersJson.stdout);
        assertTrue(arr.isArray());
        assertEquals(8, arr.size());
    }

    @Test
    void shouldGenerateScenarioAndRunTaskAssignment(@TempDir Path tempDir) throws Exception {
        Path scenarioFile = tempDir.resolve("robust.json");
        RunResult gen = runCli(null,
                "sim", "generate",
                "--preset", "ROBUST_STRESS",
                "--seed", "42",
                "--tasks", "6",
                "--participants", "10",
                "--out", scenarioFile.toString());
        assertEquals(0, gen.exitCode, gen.stderr);
        assertTrue(Files.exists(scenarioFile));

        JsonNode scenarioJson = MAPPER.readTree(Files.readAllBytes(scenarioFile));
        assertEquals(6, scenarioJson.get("tasks").size());
        assertEquals(10, scenarioJson.get("participants").size());

        Path assignOut = tempDir.resolve("assign-out.json");
        RunResult assign = runCli(null,
                "task", "assign",
                "--algo", "RobustTA",
                "--scenario", scenarioFile.toString(),
                "--out", assignOut.toString());
        assertEquals(0, assign.exitCode, assign.stderr);
        assertTrue(Files.exists(assignOut));

        JsonNode assignJson = MAPPER.readTree(assign.stdout);
        assertEquals("RobustTA", assignJson.get("algorithm").asText());
        assertEquals(6, assignJson.get("totalTasks").asInt());
        assertTrue(assignJson.get("assignedTasks").asInt() > 0);
        assertTrue(assignJson.get("assignments").isObject());
    }

    @Test
    void shouldRunBenchmarkFromScenarioAndPresetFallbackInAllFormats(@TempDir Path tempDir) throws Exception {
        Path scenarioFile = tempDir.resolve("campus.json");
        RunResult gen = runCli(null,
                "sim", "generate",
                "--preset", "CAMPUS_MCS",
                "--seed", "11",
                "--tasks", "6",
                "--participants", "10",
                "--out", scenarioFile.toString());
        assertEquals(0, gen.exitCode);

        Path mdOut = tempDir.resolve("report.md");
        RunResult mdRun = runCli(null,
                "sim", "benchmark",
                "--algos", "RobustTA,STCorrelatedMTA",
                "--scenario", scenarioFile.toString(),
                "--seed", "11",
                "--slots", "1",
                "--reliability",
                "--noise",
                "--format", "md",
                "--out", mdOut.toString());
        assertEquals(0, mdRun.exitCode, mdRun.stderr);
        assertTrue(Files.exists(mdOut));
        assertTrue(mdRun.stdout.contains("| RobustTA |"));
        assertTrue(mdRun.stdout.contains("| STCorrelatedMTA |"));

        // Preset fallback when --scenario is omitted + CSV format
        RunResult csvRun = runCli(null,
                "sim", "benchmark",
                "--algos", "RobustTA,TaskMe",
                "--preset", "ROBUST_STRESS",
                "--seed", "42",
                "--reliability",
                "--format", "csv");
        assertEquals(0, csvRun.exitCode, csvRun.stderr);
        assertTrue(csvRun.stdout.contains("algorithm_name,paper_venue"));
        assertTrue(csvRun.stdout.contains("RobustTA,"));
        assertTrue(csvRun.stdout.contains("TaskMe,"));

        // All algorithms + JSON format
        RunResult jsonRun = runCli(null,
                "sim", "benchmark",
                "--algos", "all",
                "--scenario", scenarioFile.toString(),
                "--format", "json");
        assertEquals(0, jsonRun.exitCode, jsonRun.stderr);
        JsonNode reportNode = MAPPER.readTree(jsonRun.stdout);
        assertTrue(reportNode.get("results").size() >= 10);
    }

    @Test
    void shouldEvaluateDataQualityWithAllMethods(@TempDir Path tempDir) throws Exception {
        Path numericFile = tempDir.resolve("numeric.json");
        String numericJson = "[\n"
                + "  {\"taskId\":\"t1\",\"participantId\":\"w1\",\"numericValue\":25.0},\n"
                + "  {\"taskId\":\"t1\",\"participantId\":\"w2\",\"numericValue\":25.2},\n"
                + "  {\"taskId\":\"t1\",\"participantId\":\"w3\",\"numericValue\":24.9},\n"
                + "  {\"taskId\":\"t1\",\"participantId\":\"w4\",\"numericValue\":25.1},\n"
                + "  {\"taskId\":\"t1\",\"participantId\":\"w_bad\",\"numericValue\":99.0}\n"
                + "]";
        Files.write(numericFile, numericJson.getBytes(StandardCharsets.UTF_8));

        RunResult tdJson = runCli(null,
                "data", "quality",
                "--input", numericFile.toString(),
                "--method", "truth-discovery",
                "--task-id", "t1",
                "--format", "json");
        assertEquals(0, tdJson.exitCode, tdJson.stderr);
        JsonNode tdReport = MAPPER.readTree(tdJson.stdout);
        assertEquals("t1", tdReport.get("taskId").asText());
        assertEquals("truth-discovery", tdReport.get("methodName").asText());
        double truth = tdReport.get("aggregatedNumericTruth").asDouble();
        assertTrue(Math.abs(truth - 25.05) < 1.5, "Expected truth near 25, got: " + truth);

        RunResult outlierText = runCli(null,
                "data", "quality",
                "--input", numericFile.toString(),
                "--method", "outlier-mean",
                "--task-id", "t1",
                "--format", "text");
        assertEquals(0, outlierText.exitCode, outlierText.stderr);
        assertTrue(outlierText.stdout.contains("outlier-mean"));
        assertTrue(outlierText.stdout.contains("w_bad"));

        Path categoryFile = tempDir.resolve("category.json");
        String categoryJson = "[\n"
                + "  {\"taskId\":\"c1\",\"participantId\":\"w1\",\"categoryValue\":\"sunny\"},\n"
                + "  {\"taskId\":\"c1\",\"participantId\":\"w2\",\"categoryValue\":\"sunny\"},\n"
                + "  {\"taskId\":\"c1\",\"participantId\":\"w3\",\"categoryValue\":\"rainy\"}\n"
                + "]";
        Files.write(categoryFile, categoryJson.getBytes(StandardCharsets.UTF_8));

        RunResult majJson = runCli(null,
                "data", "quality",
                "--input", categoryFile.toString(),
                "--method", "majority",
                "--task-id", "c1",
                "--format", "json");
        assertEquals(0, majJson.exitCode, majJson.stderr);
        JsonNode majReport = MAPPER.readTree(majJson.stdout);
        assertEquals("sunny", majReport.get("aggregatedCategoryTruth").asText());
    }

    @Test
    void shouldScaffoldStandaloneMavenSpiPlugin(@TempDir Path tempDir) throws Exception {
        Path pluginDir = tempDir.resolve("smart-route-plugin");
        RunResult res = runCli(null,
                "plugin", "scaffold",
                "--name", "SmartRoute",
                "--package", "cn.nwpu.custom",
                "--out", pluginDir.toString());
        assertEquals(0, res.exitCode, res.stderr);
        assertTrue(res.stdout.contains("SmartRoute"));

        Path pom = pluginDir.resolve("pom.xml");
        Path factory = pluginDir.resolve("src/main/java/cn/nwpu/custom/SmartRouteAlgoFactory.java");
        Path provider = pluginDir.resolve("src/main/java/cn/nwpu/custom/SmartRouteAlgoFactoryProvider.java");
        Path spiFile = pluginDir.resolve("src/main/resources/META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider");
        Path testFile = pluginDir.resolve("src/test/java/cn/nwpu/custom/SmartRouteAlgoFactoryTest.java");

        assertTrue(Files.exists(pom));
        assertTrue(Files.exists(factory));
        assertTrue(Files.exists(provider));
        assertTrue(Files.exists(spiFile));
        assertTrue(Files.exists(testFile));

        String pomContent = new String(Files.readAllBytes(pom), StandardCharsets.UTF_8);
        assertTrue(pomContent.contains("<maven.compiler.release>17</maven.compiler.release>"));
        assertTrue(pomContent.contains("<version>1.8.3</version>"));
        assertFalse(pomContent.contains("<version>1.0.4</version>"));

        String factorySource = new String(Files.readAllBytes(factory), StandardCharsets.UTF_8);
        assertTrue(factorySource.contains("@PaperReference"));
        assertTrue(factorySource.contains("class SmartRouteAlgoFactory"));

        String spiContent = new String(Files.readAllBytes(spiFile), StandardCharsets.UTF_8).trim();
        assertEquals("cn.nwpu.custom.SmartRouteAlgoFactoryProvider", spiContent);

        String testSource = new String(Files.readAllBytes(testFile), StandardCharsets.UTF_8);
        assertTrue(testSource.contains("org.junit.jupiter.api.Test"));
        assertTrue(testSource.contains("kernel.algoSelect(\"SmartRoute\")"));
    }

    @Test
    void shouldRunAgentSingleShotAndReplViaCli(@TempDir Path tempDir) throws Exception {
        Path memoFile = tempDir.resolve("memo.json");
        RunResult single = runCli(null,
                "agent",
                "--prompt", "推荐适合有依赖关系任务图DAG的算法",
                "--memo-file", memoFile.toString());
        assertEquals(0, single.exitCode, single.stderr);
        assertTrue(single.stdout.contains("CompactDAG"));
        assertTrue(Files.exists(memoFile));

        RunResult repl = runCli("list paper algorithms\n/memo\nexit\n",
                "agent",
                "--memo-file", memoFile.toString());
        assertEquals(0, repl.exitCode, repl.stderr);
        assertTrue(repl.stdout.contains("CrowdOS Interactive Agent v2.0"));
        assertTrue(repl.stdout.contains("STCorrelatedMTA"));
        assertTrue(repl.stdout.contains("MeCo TaskMemoStore"));
        assertTrue(repl.stdout.contains("Bye."));
    }

    @Test
    void shouldReturnNonZeroExitCodeOnInvalidCommandOrArgs() throws Exception {
        RunResult unknown = runCli(null, "nonexistent");
        assertNotEquals(0, unknown.exitCode);
        assertTrue(unknown.stderr.contains("Unknown command"));

        RunResult missingPreset = runCli(null, "sim", "generate");
        assertNotEquals(0, missingPreset.exitCode);
        assertTrue(missingPreset.stderr.contains("--preset"));

        RunResult missingScenario = runCli(null, "sim", "benchmark", "--algos", "RobustTA");
        assertNotEquals(0, missingScenario.exitCode);
    }
}
