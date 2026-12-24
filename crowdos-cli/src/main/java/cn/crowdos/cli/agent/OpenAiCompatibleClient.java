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
package cn.crowdos.cli.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Zero-dependency JDK 17 {@link HttpURLConnection} + Jackson client for OpenAI-compatible
 * {@code /chat/completions} endpoints with function/tool calling support.
 *
 * <p>Reads configuration from {@code CROWDOS_LLM_BASE_URL}, {@code CROWDOS_LLM_API_KEY},
 * and {@code CROWDOS_LLM_MODEL}, or accepts an explicitly injected base URL for testing.</p>
 */
public class OpenAiCompatibleClient {

    public static final String ENV_BASE_URL = "CROWDOS_LLM_BASE_URL";
    public static final String ENV_API_KEY = "CROWDOS_LLM_API_KEY";
    public static final String ENV_MODEL = "CROWDOS_LLM_MODEL";

    public static final String DEFAULT_BASE_URL = "https://api.openai.com/v1";
    public static final String DEFAULT_MODEL = "gpt-4o-mini";

    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 15_000;
    private static final int DEFAULT_READ_TIMEOUT_MS = 60_000;

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;
    private final ObjectMapper mapper = new ObjectMapper();

    /**
     * Single function tool call requested by the assistant message.
     */
    public static final class ToolCall {
        private final String id;
        private final String name;
        private final String argumentsJson;

        public ToolCall(String id, String name, String argumentsJson) {
            this.id = id;
            this.name = name;
            this.argumentsJson = argumentsJson == null ? "{}" : argumentsJson;
        }

        public String getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public String getArgumentsJson() {
            return argumentsJson;
        }
    }

    /**
     * Parsed assistant response from a {@code /chat/completions} call.
     */
    public static final class ChatResponse {
        private final String content;
        private final List<ToolCall> toolCalls;
        private final String finishReason;
        private final JsonNode rawAssistantMessage;

        public ChatResponse(
                String content,
                List<ToolCall> toolCalls,
                String finishReason,
                JsonNode rawAssistantMessage) {
            this.content = content;
            this.toolCalls = toolCalls == null
                    ? Collections.<ToolCall>emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(toolCalls));
            this.finishReason = finishReason;
            this.rawAssistantMessage = rawAssistantMessage;
        }

        public String getContent() {
            return content;
        }

        public List<ToolCall> getToolCalls() {
            return toolCalls;
        }

        public boolean hasToolCalls() {
            return !toolCalls.isEmpty();
        }

        public String getFinishReason() {
            return finishReason;
        }

        public JsonNode getRawAssistantMessage() {
            return rawAssistantMessage;
        }
    }

    public OpenAiCompatibleClient(String baseUrl, String apiKey, String model) {
        this(baseUrl, apiKey, model, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
    }

    public OpenAiCompatibleClient(
            String baseUrl,
            String apiKey,
            String model,
            int connectTimeoutMs,
            int readTimeoutMs) {
        this.baseUrl = (baseUrl == null || baseUrl.trim().isEmpty()) ? DEFAULT_BASE_URL : baseUrl.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = (model == null || model.trim().isEmpty()) ? DEFAULT_MODEL : model.trim();
        this.connectTimeoutMs = connectTimeoutMs;
        this.readTimeoutMs = readTimeoutMs;
    }

    /**
     * Builds a client from {@code CROWDOS_LLM_BASE_URL}, {@code CROWDOS_LLM_API_KEY},
     * and {@code CROWDOS_LLM_MODEL} environment variables.
     *
     * @return configured (or unconfigured if API key absent) client instance
     */
    public static OpenAiCompatibleClient fromEnvironment() {
        return new OpenAiCompatibleClient(
                System.getenv(ENV_BASE_URL),
                System.getenv(ENV_API_KEY),
                System.getenv(ENV_MODEL)
        );
    }

    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public String getModel() {
        return model;
    }

    public String resolveEndpointUrl() {
        String normalized = baseUrl;
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.endsWith("/chat/completions")) {
            return normalized;
        }
        return normalized + "/chat/completions";
    }

    /**
     * Sends a Chat Completions request with optional OpenAI tool definitions.
     *
     * @param messages OpenAI-formatted messages array
     * @param tools    optional OpenAI-formatted tools array
     * @return parsed {@link ChatResponse}
     * @throws IOException if the HTTP request fails or returns a non-2xx status
     */
    public ChatResponse chat(ArrayNode messages, ArrayNode tools) throws IOException {
        if (!isConfigured()) {
            throw new IllegalStateException("OpenAI-compatible LLM API key is not configured (" + ENV_API_KEY + ")");
        }
        ObjectNode payload = mapper.createObjectNode();
        payload.put("model", model);
        payload.set("messages", messages);
        if (tools != null && tools.size() > 0) {
            payload.set("tools", tools);
            payload.put("tool_choice", "auto");
        }

        byte[] bodyBytes = mapper.writeValueAsBytes(payload);
        URL url = new URL(resolveEndpointUrl());
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(connectTimeoutMs);
        conn.setReadTimeout(readTimeoutMs);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);

        try {
            try (OutputStream os = conn.getOutputStream()) {
                os.write(bodyBytes);
                os.flush();
            }

            int status = conn.getResponseCode();
            InputStream stream = (status >= 200 && status < 300) ? conn.getInputStream() : conn.getErrorStream();
            String responseBody = stream == null ? "" : readUtf8(stream);

            if (status < 200 || status >= 300) {
                throw new IOException("LLM endpoint returned HTTP " + status + ": " + responseBody);
            }
            return parseResponse(responseBody);
        } finally {
            conn.disconnect();
        }
    }

    private ChatResponse parseResponse(String responseBody) throws IOException {
        JsonNode root = mapper.readTree(responseBody);
        JsonNode choices = root.get("choices");
        if (choices == null || !choices.isArray() || choices.size() == 0) {
            throw new IOException("Invalid LLM response: missing non-empty 'choices' array");
        }
        JsonNode first = choices.get(0);
        String finishReason = first.hasNonNull("finish_reason") ? first.get("finish_reason").asText() : "";
        JsonNode message = first.get("message");
        if (message == null || !message.isObject()) {
            throw new IOException("Invalid LLM response: missing choices[0].message object");
        }

        String content = message.hasNonNull("content") ? message.get("content").asText() : null;
        List<ToolCall> toolCalls = new ArrayList<>();
        JsonNode toolCallsNode = message.get("tool_calls");
        if (toolCallsNode != null && toolCallsNode.isArray()) {
            for (JsonNode tc : toolCallsNode) {
                String id = tc.hasNonNull("id") ? tc.get("id").asText() : "";
                JsonNode fn = tc.get("function");
                if (fn != null && fn.isObject()) {
                    String name = fn.hasNonNull("name") ? fn.get("name").asText() : "";
                    String argsJson = fn.hasNonNull("arguments") ? fn.get("arguments").asText() : "{}";
                    toolCalls.add(new ToolCall(id, name, argsJson));
                }
            }
        }
        return new ChatResponse(content, toolCalls, finishReason, message);
    }

    private static String readUtf8(InputStream in) throws IOException {
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int read;
            while ((read = stream.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
}
