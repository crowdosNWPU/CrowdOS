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
package cn.crowdos.cli.mcp;

import cn.crowdos.cli.service.CrowdOSFacade;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class McpStdioServerTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private List<JsonNode> runSession(List<String> inputLines, StringWriter errOut) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (String line : inputLines) {
            sb.append(line).append('\n');
        }
        StringWriter outWriter = new StringWriter();
        McpStdioServer server = new McpStdioServer(
                new CrowdOSFacade(),
                new BufferedReader(new StringReader(sb.toString())),
                new PrintWriter(outWriter, true),
                new PrintWriter(errOut, true)
        );
        server.run();

        List<JsonNode> responses = new ArrayList<>();
        String[] lines = outWriter.toString().split("\\r?\\n");
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                responses.add(MAPPER.readTree(trimmed));
            }
        }
        return responses;
    }

    private String toolCallRequest(int id, String toolName, ObjectNode arguments) throws Exception {
        ObjectNode req = MAPPER.createObjectNode();
        req.put("jsonrpc", "2.0");
        req.put("id", id);
        req.put("method", "tools/call");
        ObjectNode params = MAPPER.createObjectNode();
        params.put("name", toolName);
        params.set("arguments", arguments);
        req.set("params", params);
        return MAPPER.writeValueAsString(req);
    }

    @Test
    void shouldHandleLifecycleToolsListAndAllSixTools(@TempDir Path tempDir) throws Exception {
        Path scenarioFile = tempDir.resolve("mcp-scenario.json");
        Path pluginDir = tempDir.resolve("mcp-plugin");

        ObjectNode listArgs = MAPPER.createObjectNode();
        listArgs.put("papersOnly", true);

        ObjectNode genArgs = MAPPER.createObjectNode();
        genArgs.put("preset", "ROBUST_STRESS");
        genArgs.put("seed", 7);
        genArgs.put("tasks", 6);
        genArgs.put("participants", 10);
        genArgs.put("outputPath", scenarioFile.toString());

        ObjectNode assignArgs = MAPPER.createObjectNode();
        assignArgs.put("algorithm", "RobustTA");
        assignArgs.put("scenarioPath", scenarioFile.toString());

        ObjectNode benchArgs = MAPPER.createObjectNode();
        ArrayNode algos = MAPPER.createArrayNode();
        algos.add("RobustTA");
        algos.add("T_Most");
        benchArgs.set("algorithms", algos);
        benchArgs.put("scenarioPath", scenarioFile.toString());
        benchArgs.put("seed", 7);
        benchArgs.put("timeSlots", 1);
        benchArgs.put("enableReliability", true);
        benchArgs.put("enableNoise", true);
        benchArgs.put("format", "json");

        ObjectNode qualityArgs = MAPPER.createObjectNode();
        qualityArgs.put("taskId", "t1");
        qualityArgs.put("method", "truth-discovery");
        qualityArgs.put("submissionsJson",
                "[{\"taskId\":\"t1\",\"participantId\":\"w1\",\"numericValue\":20.0},"
                        + "{\"taskId\":\"t1\",\"participantId\":\"w2\",\"numericValue\":20.1},"
                        + "{\"taskId\":\"t1\",\"participantId\":\"w3\",\"numericValue\":19.9},"
                        + "{\"taskId\":\"t1\",\"participantId\":\"w4\",\"numericValue\":20.0},"
                        + "{\"taskId\":\"t1\",\"participantId\":\"w_mal\",\"numericValue\":88.0}]");

        ObjectNode scaffoldArgs = MAPPER.createObjectNode();
        scaffoldArgs.put("name", "McpAlgo");
        scaffoldArgs.put("packageName", "cn.mcp.test");
        scaffoldArgs.put("outputDir", pluginDir.toString());

        List<String> lines = Arrays.asList(
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{}}",
                "{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}",
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"ping\"}",
                "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/list\"}",
                toolCallRequest(4, "crowdos_list_algorithms", listArgs),
                toolCallRequest(5, "crowdos_generate_scenario", genArgs),
                toolCallRequest(6, "crowdos_run_assignment", assignArgs),
                toolCallRequest(7, "crowdos_run_benchmark", benchArgs),
                toolCallRequest(8, "crowdos_evaluate_quality", qualityArgs),
                toolCallRequest(9, "crowdos_scaffold_plugin", scaffoldArgs)
        );

        StringWriter errOut = new StringWriter();
        List<JsonNode> responses = runSession(lines, errOut);

        // 10 lines sent, 1 notification -> exactly 9 JSON-RPC responses, zero stderr
        assertEquals(9, responses.size());
        assertTrue(errOut.toString().trim().isEmpty(), "Unexpected stderr: " + errOut);

        // 1. initialize
        JsonNode initResp = responses.get(0);
        assertEquals(1, initResp.get("id").asInt());
        assertEquals("2024-11-05", initResp.at("/result/protocolVersion").asText());
        assertTrue(initResp.at("/result/capabilities/tools").isObject());
        assertEquals("crowdos-mcp", initResp.at("/result/serverInfo/name").asText());
        assertEquals("2.0.0", initResp.at("/result/serverInfo/version").asText());

        // 2. ping (notification produced no response)
        JsonNode pingResp = responses.get(1);
        assertEquals(2, pingResp.get("id").asInt());
        assertTrue(pingResp.get("result").isObject());

        // 3. tools/list
        JsonNode listToolsResp = responses.get(2);
        assertEquals(3, listToolsResp.get("id").asInt());
        JsonNode toolsArr = listToolsResp.at("/result/tools");
        assertEquals(6, toolsArr.size());
        Set<String> toolNames = new LinkedHashSet<>();
        for (JsonNode t : toolsArr) {
            toolNames.add(t.get("name").asText());
            assertTrue(t.get("inputSchema").isObject());
            assertEquals("object", t.at("/inputSchema/type").asText());
        }
        assertEquals(new LinkedHashSet<>(Arrays.asList(
                "crowdos_list_algorithms",
                "crowdos_generate_scenario",
                "crowdos_run_assignment",
                "crowdos_run_benchmark",
                "crowdos_evaluate_quality",
                "crowdos_scaffold_plugin"
        )), toolNames);

        // 4. crowdos_list_algorithms
        JsonNode algoResp = responses.get(3);
        assertFalse(algoResp.at("/result/isError").asBoolean());
        JsonNode algoPayload = MAPPER.readTree(algoResp.at("/result/content/0/text").asText());
        assertEquals(6, algoPayload.size());

        // 5. crowdos_generate_scenario
        JsonNode genResp = responses.get(4);
        assertFalse(genResp.at("/result/isError").asBoolean());
        assertTrue(Files.exists(scenarioFile));
        JsonNode genPayload = MAPPER.readTree(genResp.at("/result/content/0/text").asText());
        assertEquals(6, genPayload.get("tasks").asInt());
        assertEquals(10, genPayload.get("participants").asInt());

        // 6. crowdos_run_assignment
        JsonNode assignResp = responses.get(5);
        assertFalse(assignResp.at("/result/isError").asBoolean());
        JsonNode assignPayload = MAPPER.readTree(assignResp.at("/result/content/0/text").asText());
        assertEquals("RobustTA", assignPayload.get("algorithm").asText());
        assertTrue(assignPayload.get("assignedTasks").asInt() > 0);

        // 7. crowdos_run_benchmark
        JsonNode benchResp = responses.get(6);
        assertFalse(benchResp.at("/result/isError").asBoolean());
        JsonNode benchPayload = MAPPER.readTree(benchResp.at("/result/content/0/text").asText());
        assertEquals(2, benchPayload.get("results").size());
        assertTrue(benchPayload.get("noiseInjectionEnabled").asBoolean());

        // 8. crowdos_evaluate_quality
        JsonNode qualityResp = responses.get(7);
        assertFalse(qualityResp.at("/result/isError").asBoolean());
        JsonNode qualityPayload = MAPPER.readTree(qualityResp.at("/result/content/0/text").asText());
        assertEquals("t1", qualityPayload.get("taskId").asText());
        double estTruth = qualityPayload.get("aggregatedNumericTruth").asDouble();
        assertTrue(Math.abs(estTruth - 20.0) < 1.5, "Expected truth near 20.0, got: " + estTruth);

        // 9. crowdos_scaffold_plugin
        JsonNode scaffoldResp = responses.get(8);
        assertFalse(scaffoldResp.at("/result/isError").asBoolean());
        assertTrue(Files.exists(pluginDir.resolve("pom.xml")));
        assertTrue(Files.exists(pluginDir.resolve("src/main/java/cn/mcp/test/McpAlgoAlgoFactory.java")));
        assertTrue(Files.exists(pluginDir.resolve(
                "src/main/resources/META-INF/services/cn.crowdos.kernel.algorithms.AlgoFactoryProvider")));
    }

    @Test
    void shouldReturnStandardJsonRpcErrorCodes() throws Exception {
        List<String> lines = Arrays.asList(
                "{not valid json",
                "{\"jsonrpc\":\"2.0\",\"id\":10,\"method\":\"unknown/method\"}",
                "{\"jsonrpc\":\"2.0\",\"id\":11,\"method\":\"tools/call\",\"params\":{\"name\":\"unknown_tool\"}}",
                "{\"jsonrpc\":\"2.0\",\"id\":12,\"method\":\"tools/call\",\"params\":{\"name\":\"crowdos_run_assignment\",\"arguments\":{}}}"
        );

        StringWriter errOut = new StringWriter();
        List<JsonNode> responses = runSession(lines, errOut);
        assertEquals(4, responses.size());

        // -32700 parse error
        assertEquals(McpStdioServer.ERROR_PARSE, responses.get(0).at("/error/code").asInt());
        assertTrue(responses.get(0).get("id").isNull());

        // -32601 method not found
        assertEquals(10, responses.get(1).get("id").asInt());
        assertEquals(McpStdioServer.ERROR_METHOD_NOT_FOUND, responses.get(1).at("/error/code").asInt());

        // -32602 invalid params (unknown tool)
        assertEquals(11, responses.get(2).get("id").asInt());
        assertEquals(McpStdioServer.ERROR_INVALID_PARAMS, responses.get(2).at("/error/code").asInt());

        // -32602 invalid params (missing required parameter)
        assertEquals(12, responses.get(3).get("id").asInt());
        assertEquals(McpStdioServer.ERROR_INVALID_PARAMS, responses.get(3).at("/error/code").asInt());
    }
}
