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
package cn.crowdos.cli.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Zero-dependency JDK 17 {@link HttpURLConnection} JSON client for communicating with a running
 * {@code crowdos-server} instance over its {@code /api/v1/*} REST API.
 *
 * <p>Resolves connection settings in strict precedence order:
 * explicit argument &rarr; {@code CROWDOS_SERVER_URL} / {@code CROWDOS_SERVER_PASSCODE}
 * environment variables &rarr; default {@code http://127.0.0.1:8080} (passcode optional).</p>
 */
public class LiveServerHttpClient {

    public static final String ENV_SERVER_URL = "CROWDOS_SERVER_URL";
    public static final String ENV_SERVER_PASSCODE = "CROWDOS_SERVER_PASSCODE";
    public static final String DEFAULT_SERVER_URL = "http://127.0.0.1:8080";
    public static final String HEADER_PASSCODE = "X-CrowdOS-Passcode";

    public static final int DEFAULT_CONNECT_TIMEOUT_MS = 5_000;
    public static final int DEFAULT_READ_TIMEOUT_MS = 30_000;

    public static final String ACTION_LOAD_PRESET = "load_preset";
    public static final String ACTION_CREATE_TASK = "create_task";
    public static final String ACTION_SPAWN_WORKERS = "spawn_workers";
    public static final String ACTION_SELECT_ALGORITHM = "select_algorithm";
    public static final String ACTION_DISPATCH = "dispatch";
    public static final String ACTION_STEP = "step";
    public static final String ACTION_RESET = "reset";
    public static final String ACTION_CONFIGURE_PRIVACY = "configure_privacy";
    public static final String ACTION_EVALUATE_INCENTIVES = "evaluate_incentives";
    public static final String ACTION_PRIVACY_TRADEOFF = "privacy_tradeoff";
    public static final String ACTION_AGENT_CHAT = "agent_chat";

    public static final List<String> SUPPORTED_ACTIONS = Collections.unmodifiableList(Arrays.asList(
            ACTION_LOAD_PRESET,
            ACTION_CREATE_TASK,
            ACTION_SPAWN_WORKERS,
            ACTION_SELECT_ALGORITHM,
            ACTION_DISPATCH,
            ACTION_STEP,
            ACTION_RESET,
            ACTION_CONFIGURE_PRIVACY,
            ACTION_EVALUATE_INCENTIVES,
            ACTION_PRIVACY_TRADEOFF,
            ACTION_AGENT_CHAT
    ));

    private static final Map<String, EndpointSpec> ACTION_ENDPOINTS;

    static {
        Map<String, EndpointSpec> map = new LinkedHashMap<>();
        map.put(ACTION_LOAD_PRESET, new EndpointSpec("POST", "/api/v1/hybrid/preset"));
        map.put(ACTION_CREATE_TASK, new EndpointSpec("POST", "/api/v1/tasks"));
        map.put(ACTION_SPAWN_WORKERS, new EndpointSpec("POST", "/api/v1/hybrid/spawn"));
        map.put(ACTION_SELECT_ALGORITHM, new EndpointSpec("PUT", "/api/v1/algorithms/active"));
        map.put(ACTION_DISPATCH, new EndpointSpec("POST", "/api/v1/tasks/dispatch"));
        map.put(ACTION_STEP, new EndpointSpec("POST", "/api/v1/hybrid/step"));
        map.put(ACTION_RESET, new EndpointSpec("POST", "/api/v1/hybrid/reset"));
        map.put(ACTION_CONFIGURE_PRIVACY, new EndpointSpec("PUT", "/api/v1/privacy/config"));
        map.put(ACTION_EVALUATE_INCENTIVES, new EndpointSpec("POST", "/api/v1/incentives/evaluate"));
        map.put(ACTION_PRIVACY_TRADEOFF, new EndpointSpec("POST", "/api/v1/privacy/tradeoff"));
        map.put(ACTION_AGENT_CHAT, new EndpointSpec("POST", "/api/v1/agent/chat"));
        ACTION_ENDPOINTS = Collections.unmodifiableMap(map);
    }

    /**
     * Specialized {@link IllegalStateException} raised when the configured {@code crowdos-server}
     * cannot be reached over the network (e.g., connection refused, timeout, DNS failure).
     */
    public static class ServerUnreachableException extends IllegalStateException {

        private static final long serialVersionUID = 1L;
        private final String serverUrl;

        public ServerUnreachableException(String serverUrl, String message, Throwable cause) {
            super(message, cause);
            this.serverUrl = serverUrl;
        }

        public String getServerUrl() {
            return serverUrl;
        }
    }

    private static final class EndpointSpec {
        final String method;
        final String path;

        EndpointSpec(String method, String path) {
            this.method = method;
            this.path = path;
        }
    }

    private final ObjectMapper mapper;
    private final int connectTimeoutMs;
    private final int readTimeoutMs;

    public LiveServerHttpClient() {
        this(new ObjectMapper(), DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
    }

    public LiveServerHttpClient(ObjectMapper mapper) {
        this(mapper, DEFAULT_CONNECT_TIMEOUT_MS, DEFAULT_READ_TIMEOUT_MS);
    }

    public LiveServerHttpClient(ObjectMapper mapper, int connectTimeoutMs, int readTimeoutMs) {
        this.mapper = mapper == null ? new ObjectMapper() : mapper;
        this.connectTimeoutMs = Math.max(500, connectTimeoutMs);
        this.readTimeoutMs = Math.max(1_000, readTimeoutMs);
    }

    /**
     * Resolves the target CrowdOS server base URL using precedence:
     * explicit argument &rarr; {@code CROWDOS_SERVER_URL} env &rarr; {@code http://127.0.0.1:8080},
     * stripping any trailing slashes.
     *
     * @param explicitServerUrl optional explicit server URL
     * @return normalized base URL without trailing slash
     */
    public static String resolveServerUrl(String explicitServerUrl) {
        String candidate = firstNonBlank(explicitServerUrl, System.getenv(ENV_SERVER_URL), DEFAULT_SERVER_URL);
        String normalized = candidate.trim();
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw new IllegalArgumentException(
                    "Invalid serverUrl '" + candidate + "': must start with http:// or https://"
            );
        }
        return normalized;
    }

    /**
     * Resolves the optional field passcode using precedence:
     * explicit argument &rarr; {@code CROWDOS_SERVER_PASSCODE} env &rarr; {@code null}.
     *
     * @param explicitPasscode optional explicit passcode
     * @return non-blank passcode, or {@code null} if not configured
     */
    public static String resolvePasscode(String explicitPasscode) {
        return firstNonBlank(explicitPasscode, System.getenv(ENV_SERVER_PASSCODE), null);
    }

    /**
     * Normalizes and validates one of the 11 supported live actions.
     *
     * @param action raw action name
     * @return canonical lowercase snake_case action name
     */
    public static String normalizeAction(String action) {
        if (action == null || action.trim().isEmpty()) {
            throw new IllegalArgumentException(
                    "Action must not be null or blank. Supported actions: " + SUPPORTED_ACTIONS
            );
        }
        String normalized = action.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (!ACTION_ENDPOINTS.containsKey(normalized)) {
            throw new IllegalArgumentException(
                    "Unsupported live action '" + action + "'. Supported actions: " + SUPPORTED_ACTIONS
            );
        }
        return normalized;
    }

    /**
     * Performs an HTTP GET request expecting a JSON response payload.
     */
    public JsonNode getJson(String serverUrl, String path, String passcode) {
        return executeHttp("GET", serverUrl, path, null, passcode);
    }

    /**
     * Performs an HTTP POST request with a JSON body expecting a JSON response payload.
     */
    public JsonNode postJson(String serverUrl, String path, JsonNode body, String passcode) {
        return executeHttp("POST", serverUrl, path, body, passcode);
    }

    /**
     * Performs an HTTP PUT request with a JSON body expecting a JSON response payload.
     */
    public JsonNode putJson(String serverUrl, String path, JsonNode body, String passcode) {
        return executeHttp("PUT", serverUrl, path, body, passcode);
    }

    /**
     * Queries {@code GET /api/v1/system/health} on the live {@code crowdos-server}.
     */
    public JsonNode fetchHealth(String serverUrl, String passcode) {
        return getJson(serverUrl, "/api/v1/system/health", passcode);
    }

    /**
     * Queries {@code GET /api/v1/system/snapshot} on the live {@code crowdos-server}
     * with full {@code recentEvents} included.
     */
    public JsonNode fetchSnapshot(String serverUrl, String passcode) {
        return fetchSnapshot(serverUrl, passcode, true);
    }

    /**
     * Queries {@code GET /api/v1/system/snapshot} on the live {@code crowdos-server},
     * optionally omitting {@code recentEvents} when {@code includeEvents} is {@code false}.
     */
    public JsonNode fetchSnapshot(String serverUrl, String passcode, boolean includeEvents) {
        JsonNode snapshot = getJson(serverUrl, "/api/v1/system/snapshot", passcode);
        if (!includeEvents && snapshot != null && snapshot.isObject()) {
            ObjectNode copy = ((ObjectNode) snapshot).deepCopy();
            copy.remove("recentEvents");
            return copy;
        }
        return snapshot;
    }

    /**
     * Executes one of the 11 supported live actions against {@code crowdos-server}.
     *
     * @param action    canonical live action name
     * @param params    optional JSON object parameters (may be {@code null})
     * @param serverUrl optional server URL override
     * @param passcode  optional passcode override
     * @return parsed JSON response from {@code crowdos-server}
     */
    public JsonNode executeAction(String action, JsonNode params, String serverUrl, String passcode) {
        String canonical = normalizeAction(action);
        EndpointSpec spec = ACTION_ENDPOINTS.get(canonical);
        ObjectNode body = prepareActionPayload(canonical, params);
        if ("PUT".equals(spec.method)) {
            return putJson(serverUrl, spec.path, body, passcode);
        }
        return postJson(serverUrl, spec.path, body, passcode);
    }

    /**
     * Executes one of the 11 supported live actions using a Java {@link Map} payload.
     */
    public JsonNode executeAction(String action, Map<String, Object> params, String serverUrl, String passcode) {
        JsonNode node = params == null ? mapper.createObjectNode() : mapper.valueToTree(params);
        return executeAction(action, node, serverUrl, passcode);
    }

    /**
     * Invokes {@code POST /api/v1/agent/analyze-experiment} on the running {@code crowdos-server}.
     */
    public JsonNode analyzeExperiment(
            String sourceType,
            String language,
            String focusMetric,
            String title,
            JsonNode payload,
            String serverUrl,
            String passcode) {
        ObjectNode req = mapper.createObjectNode();
        if (sourceType != null && !sourceType.trim().isEmpty()) {
            req.put("sourceType", sourceType.trim().toUpperCase(Locale.ROOT));
        }
        req.put("language", (language == null || language.trim().isEmpty()) ? "zh" : language.trim().toLowerCase(Locale.ROOT));
        if (focusMetric != null && !focusMetric.trim().isEmpty()) {
            req.put("focusMetric", focusMetric.trim());
        }
        if (title != null && !title.trim().isEmpty()) {
            req.put("title", title.trim());
        }
        if (payload != null && !payload.isNull()) {
            req.set("payload", payload);
        }
        return analyzeExperiment(req, serverUrl, passcode);
    }

    /**
     * Invokes {@code POST /api/v1/agent/analyze-experiment} with a pre-built JSON request object.
     */
    public JsonNode analyzeExperiment(JsonNode requestBody, String serverUrl, String passcode) {
        return postJson(serverUrl, "/api/v1/agent/analyze-experiment", requestBody, passcode);
    }

    private ObjectNode prepareActionPayload(String canonicalAction, JsonNode params) {
        ObjectNode body;
        if (params == null || params.isNull()) {
            body = mapper.createObjectNode();
        } else if (params.isObject()) {
            body = ((ObjectNode) params).deepCopy();
        } else {
            throw new IllegalArgumentException("Action 'params' must be a JSON object");
        }

        if (ACTION_SELECT_ALGORITHM.equals(canonicalAction)
                && !body.hasNonNull("algorithm")
                && body.hasNonNull("name")) {
            body.put("algorithm", body.get("name").asText());
        }
        return body;
    }

    private JsonNode executeHttp(
            String method,
            String serverUrl,
            String path,
            JsonNode body,
            String passcode) {
        String baseUrl = resolveServerUrl(serverUrl);
        String effectivePasscode = resolvePasscode(passcode);
        String normalizedPath = (path == null || path.isEmpty()) ? "/" : (path.startsWith("/") ? path : "/" + path);
        String fullUrl = baseUrl + normalizedPath;

        URL url;
        try {
            url = new URL(fullUrl);
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("Malformed CrowdOS server URL: " + fullUrl, e);
        }

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(connectTimeoutMs);
            conn.setReadTimeout(readTimeoutMs);
            conn.setRequestProperty("Accept", "application/json");
            if (effectivePasscode != null) {
                conn.setRequestProperty(HEADER_PASSCODE, effectivePasscode);
            }

            if ("POST".equals(method) || "PUT".equals(method)) {
                JsonNode payload = (body == null || body.isNull()) ? mapper.createObjectNode() : body;
                byte[] bytes = mapper.writeValueAsBytes(payload);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                    os.flush();
                }
            }

            int status = conn.getResponseCode();
            InputStream stream = (status >= 200 && status < 300) ? conn.getInputStream() : conn.getErrorStream();
            String responseText = stream == null ? "" : readUtf8(stream);

            if (status == HttpURLConnection.HTTP_UNAUTHORIZED) {
                String serverMsg = extractErrorMessage(responseText);
                String detail = serverMsg.isEmpty() ? "" : (" (" + serverMsg + ")");
                throw new IllegalStateException(
                        "Unauthorized (401): provide passcode via passcode arg or "
                                + ENV_SERVER_PASSCODE + detail
                );
            }
            if (status < 200 || status >= 300) {
                String serverMsg = extractErrorMessage(responseText);
                String detail = serverMsg.isEmpty() ? "" : (": " + serverMsg);
                throw new IllegalStateException(
                        "CrowdOS server returned HTTP " + status + " for " + method + " " + normalizedPath + detail
                );
            }

            String trimmed = responseText == null ? "" : responseText.trim();
            if (trimmed.isEmpty()) {
                return mapper.createObjectNode();
            }
            return mapper.readTree(trimmed);
        } catch (IllegalStateException | IllegalArgumentException e) {
            throw e;
        } catch (IOException e) {
            String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            throw new ServerUnreachableException(
                    baseUrl,
                    "Unable to reach CrowdOS server at " + baseUrl
                            + " (" + reason + "). Start crowdos-server first or check " + ENV_SERVER_URL + ".",
                    e
            );
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private String extractErrorMessage(String responseBody) {
        if (responseBody == null || responseBody.trim().isEmpty()) {
            return "";
        }
        String trimmed = responseBody.trim();
        try {
            JsonNode node = mapper.readTree(trimmed);
            if (node != null && node.isObject()) {
                if (node.hasNonNull("message") && !node.get("message").asText().trim().isEmpty()) {
                    return node.get("message").asText().trim();
                }
                if (node.hasNonNull("error") && !node.get("error").asText().trim().isEmpty()) {
                    return node.get("error").asText().trim();
                }
                if (node.hasNonNull("detail") && !node.get("detail").asText().trim().isEmpty()) {
                    return node.get("detail").asText().trim();
                }
            }
        } catch (IOException ignored) {
            // fall back to abbreviated raw text below
        }
        return trimmed.length() > 240 ? (trimmed.substring(0, 240) + "...") : trimmed;
    }

    private static String readUtf8(InputStream in) throws IOException {
        try (InputStream stream = in; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = stream.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return null;
    }
}
