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
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

/**
 * Standard JSON-RPC 2.0 over stdio Model Context Protocol (MCP) server for CrowdOS.
 *
 * <p>Reads line-delimited JSON-RPC messages from the configured {@link BufferedReader},
 * writes strictly pure single-line JSON-RPC responses to the configured {@link PrintWriter},
 * and routes all diagnostic errors exclusively to {@code errorWriter}.</p>
 */
public class McpStdioServer {

    public static final String JSONRPC_VERSION = "2.0";
    public static final String PROTOCOL_VERSION = "2024-11-05";
    public static final String SERVER_NAME = "crowdos-mcp";
    public static final String SERVER_VERSION = "2.0.0";

    public static final int ERROR_PARSE = -32700;
    public static final int ERROR_INVALID_REQUEST = -32600;
    public static final int ERROR_METHOD_NOT_FOUND = -32601;
    public static final int ERROR_INVALID_PARAMS = -32602;
    public static final int ERROR_INTERNAL = -32603;

    private final McpToolExecutor toolExecutor;
    private final ObjectMapper compactMapper;
    private final BufferedReader reader;
    private final PrintWriter writer;
    private final PrintWriter errorWriter;

    public McpStdioServer(
            CrowdOSFacade facade,
            InputStream inputStream,
            OutputStream outputStream,
            OutputStream errorStream) {
        this(
                facade,
                new BufferedReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8)),
                new PrintWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8), true),
                new PrintWriter(new OutputStreamWriter(errorStream, StandardCharsets.UTF_8), true)
        );
    }

    public McpStdioServer(
            CrowdOSFacade facade,
            BufferedReader reader,
            PrintWriter writer,
            PrintWriter errorWriter) {
        if (facade == null) {
            throw new IllegalArgumentException("CrowdOSFacade must not be null");
        }
        if (reader == null || writer == null || errorWriter == null) {
            throw new IllegalArgumentException("reader, writer, and errorWriter must not be null");
        }
        this.toolExecutor = new McpToolExecutor(facade);
        this.compactMapper = new ObjectMapper();
        this.reader = reader;
        this.writer = writer;
        this.errorWriter = errorWriter;
    }

    /**
     * Runs the line-delimited stdio JSON-RPC loop until EOF on input.
     */
    public void run() {
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                ObjectNode response = handleMessage(trimmed);
                if (response != null) {
                    writer.println(compactMapper.writeValueAsString(response));
                    writer.flush();
                }
            }
        } catch (IOException e) {
            errorWriter.println("[crowdos-mcp] I/O error: " + e.getMessage());
            errorWriter.flush();
        }
    }

    /**
     * Processes a single JSON-RPC 2.0 message string and returns the JSON-RPC response object,
     * or {@code null} for JSON-RPC notifications (messages without an {@code id}).
     *
     * @param rawJson raw JSON-RPC line
     * @return response {@link ObjectNode}, or {@code null} when no response must be sent
     */
    public ObjectNode handleMessage(String rawJson) {
        JsonNode root;
        try {
            root = compactMapper.readTree(rawJson);
        } catch (JsonProcessingException e) {
            return buildErrorResponse(null, ERROR_PARSE, "Parse error: " + e.getOriginalMessage());
        } catch (IOException e) {
            return buildErrorResponse(null, ERROR_PARSE, "Parse error: " + e.getMessage());
        }

        if (root == null || !root.isObject()) {
            return buildErrorResponse(null, ERROR_INVALID_REQUEST, "Invalid Request: expected JSON object");
        }

        boolean hasId = root.has("id");
        JsonNode idNode = hasId ? root.get("id") : null;

        JsonNode methodNode = root.get("method");
        if (methodNode == null || !methodNode.isTextual() || methodNode.asText().trim().isEmpty()) {
            if (!hasId) {
                return null;
            }
            return buildErrorResponse(idNode, ERROR_INVALID_REQUEST, "Invalid Request: missing method");
        }

        String method = methodNode.asText().trim();
        JsonNode params = root.get("params");

        // JSON-RPC notifications (without an "id" field) must not receive a response
        if (!hasId) {
            if ("notifications/initialized".equals(method) || "notifications/cancelled".equals(method)) {
                return null;
            }
            return null;
        }

        try {
            switch (method) {
                case "initialize":
                    return buildSuccessResponse(idNode, buildInitializeResult());
                case "ping":
                    return buildSuccessResponse(idNode, compactMapper.createObjectNode());
                case "tools/list":
                    return buildSuccessResponse(idNode, buildToolsListResult());
                case "tools/call":
                    return handleToolCall(idNode, params);
                default:
                    return buildErrorResponse(idNode, ERROR_METHOD_NOT_FOUND, "Method not found: " + method);
            }
        } catch (IllegalArgumentException e) {
            return buildErrorResponse(idNode, ERROR_INVALID_PARAMS, "Invalid params: " + e.getMessage());
        } catch (Exception e) {
            errorWriter.println("[crowdos-mcp] Unhandled error in method '" + method + "': " + e.getMessage());
            errorWriter.flush();
            return buildErrorResponse(idNode, ERROR_INTERNAL, "Internal error: " + e.getMessage());
        }
    }

    private ObjectNode buildInitializeResult() {
        ObjectNode result = compactMapper.createObjectNode();
        result.put("protocolVersion", PROTOCOL_VERSION);

        ObjectNode capabilities = compactMapper.createObjectNode();
        capabilities.set("tools", compactMapper.createObjectNode());
        result.set("capabilities", capabilities);

        ObjectNode serverInfo = compactMapper.createObjectNode();
        serverInfo.put("name", SERVER_NAME);
        serverInfo.put("version", SERVER_VERSION);
        result.set("serverInfo", serverInfo);
        return result;
    }

    private ObjectNode buildToolsListResult() {
        ObjectNode result = compactMapper.createObjectNode();
        result.set("tools", toolExecutor.buildMcpToolsArray());
        return result;
    }

    private ObjectNode handleToolCall(JsonNode idNode, JsonNode params) {
        if (params == null || !params.isObject()) {
            return buildErrorResponse(idNode, ERROR_INVALID_PARAMS, "Invalid params: expected JSON object");
        }
        JsonNode nameNode = params.get("name");
        if (nameNode == null || !nameNode.isTextual() || nameNode.asText().trim().isEmpty()) {
            return buildErrorResponse(idNode, ERROR_INVALID_PARAMS, "Invalid params: missing tool 'name'");
        }
        String toolName = nameNode.asText().trim();
        if (!toolExecutor.hasTool(toolName)) {
            return buildErrorResponse(idNode, ERROR_INVALID_PARAMS, "Unknown tool: " + toolName);
        }
        JsonNode arguments = params.get("arguments");
        if (arguments != null && !arguments.isNull() && !arguments.isObject()) {
            return buildErrorResponse(idNode, ERROR_INVALID_PARAMS, "Invalid params: 'arguments' must be an object");
        }

        try {
            String output = toolExecutor.execute(toolName, arguments);
            return buildSuccessResponse(idNode, buildToolResult(output, false));
        } catch (IllegalArgumentException e) {
            return buildErrorResponse(idNode, ERROR_INVALID_PARAMS, "Invalid params: " + e.getMessage());
        } catch (IllegalStateException e) {
            return buildSuccessResponse(idNode, buildToolResult("Error: " + e.getMessage(), true));
        } catch (IOException e) {
            errorWriter.println("[crowdos-mcp] Tool '" + toolName + "' I/O error: " + e.getMessage());
            errorWriter.flush();
            return buildSuccessResponse(idNode, buildToolResult("Error: " + e.getMessage(), true));
        }
    }

    private ObjectNode buildToolResult(String text, boolean isError) {
        ObjectNode result = compactMapper.createObjectNode();
        ArrayNode content = compactMapper.createArrayNode();
        ObjectNode item = compactMapper.createObjectNode();
        item.put("type", "text");
        item.put("text", text == null ? "" : text);
        content.add(item);
        result.set("content", content);
        result.put("isError", isError);
        return result;
    }

    private ObjectNode buildSuccessResponse(JsonNode idNode, JsonNode result) {
        ObjectNode resp = compactMapper.createObjectNode();
        resp.put("jsonrpc", JSONRPC_VERSION);
        resp.set("id", idNode == null ? compactMapper.nullNode() : idNode);
        resp.set("result", result);
        return resp;
    }

    private ObjectNode buildErrorResponse(JsonNode idNode, int code, String message) {
        ObjectNode resp = compactMapper.createObjectNode();
        resp.put("jsonrpc", JSONRPC_VERSION);
        resp.set("id", idNode == null ? compactMapper.nullNode() : idNode);
        ObjectNode error = compactMapper.createObjectNode();
        error.put("code", code);
        error.put("message", message == null ? "Unknown error" : message);
        resp.set("error", error);
        return resp;
    }
}
