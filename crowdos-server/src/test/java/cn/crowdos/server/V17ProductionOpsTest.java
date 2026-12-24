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
package cn.crowdos.server;

import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.ops.ApiRateLimitFilter;
import cn.crowdos.server.ops.SecurityHeadersFilter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Full-stack Spring Boot HTTP verification for CrowdOS v1.7.0 production operations:
 * Actuator health &amp; Prometheus business metrics, HTTP security response headers,
 * token-bucket API rate limiting (with bypass rules &amp; Prometheus counter increments),
 * and OpenAPI 1.7.0 observability documentation.
 */
class V17ProductionOpsTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private ConfigurableApplicationContext activeContext;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
    }

    @AfterEach
    void tearDown() {
        if (activeContext != null) {
            try {
                activeContext.close();
            } finally {
                activeContext = null;
            }
        }
        Kernel.shutdown();
    }

    @Test
    void actuatorHealthAndPrometheusExposeCrowdOSBusinessMetrics(@TempDir Path tempDir) throws Exception {
        int port = startServer(tempDir);
        String base = "http://127.0.0.1:" + port;

        // 1. /actuator/health -> 200 UP
        HttpResponse<String> actuatorHealth = send("GET", base + "/actuator/health", null, null);
        assertEquals(200, actuatorHealth.statusCode());
        JsonNode healthJson = JSON.readTree(actuatorHealth.body());
        assertEquals("UP", healthJson.path("status").asText());

        // 2. /actuator/prometheus -> 200 containing all required CrowdOS metrics
        HttpResponse<String> promBefore = send("GET", base + "/actuator/prometheus", null, null);
        assertEquals(200, promBefore.statusCode());
        String bodyBefore = promBefore.body();
        assertTrue(bodyBefore.contains("crowdos_tasks_total"), "Missing crowdos_tasks_total in Prometheus scrape");
        assertTrue(bodyBefore.contains("crowdos_tasks_active"), "Missing crowdos_tasks_active in Prometheus scrape");
        assertTrue(bodyBefore.contains("crowdos_participants_total"), "Missing crowdos_participants_total in Prometheus scrape");
        assertTrue(bodyBefore.contains("crowdos_participants_human"), "Missing crowdos_participants_human in Prometheus scrape");
        assertTrue(bodyBefore.contains("crowdos_submissions_total"), "Missing crowdos_submissions_total in Prometheus scrape");
        assertTrue(bodyBefore.contains("crowdos_uptime_seconds"), "Missing crowdos_uptime_seconds in Prometheus scrape");
        assertTrue(bodyBefore.contains("crowdos_rate_limited_total"), "Missing crowdos_rate_limited_total in Prometheus scrape");

        // 3. Create live task + human participant + submission and verify gauges/counters reflect live state
        HttpResponse<String> taskRes = send(
                "POST",
                base + "/api/v1/tasks",
                null,
                "{\"title\":\"Prometheus Metrics Task\",\"x\":10.0,\"y\":10.0,\"radius\":50.0,\"minSubmissions\":2}"
        );
        assertEquals(201, taskRes.statusCode());
        String taskId = JSON.readTree(taskRes.body()).path("id").asText();

        HttpResponse<String> workerRes = send(
                "POST",
                base + "/api/v1/participants",
                null,
                "{\"id\":\"ops-human-1\",\"name\":\"Field Worker 1\",\"x\":10.0,\"y\":10.0,\"kind\":\"HUMAN\"}"
        );
        assertEquals(201, workerRes.statusCode());

        HttpResponse<String> submitRes = send(
                "POST",
                base + "/api/v1/tasks/" + taskId + "/submissions",
                null,
                "{\"participantId\":\"ops-human-1\",\"numericValue\":22.5,\"autoEvaluate\":false}"
        );
        assertEquals(201, submitRes.statusCode());

        HttpResponse<String> promAfter = send("GET", base + "/actuator/prometheus", null, null);
        assertEquals(200, promAfter.statusCode());
        String bodyAfter = promAfter.body();
        assertTrue(extractMetricValue(bodyAfter, "crowdos_tasks_total") >= 1.0);
        assertTrue(extractMetricValue(bodyAfter, "crowdos_tasks_active") >= 1.0);
        assertTrue(extractMetricValue(bodyAfter, "crowdos_participants_total") >= 1.0);
        assertTrue(extractMetricValue(bodyAfter, "crowdos_participants_human") >= 1.0);
        assertTrue(extractMetricValue(bodyAfter, "crowdos_submissions_total") >= 1.0);
        assertTrue(extractMetricValue(bodyAfter, "crowdos_uptime_seconds") >= 0.0);
    }

    @Test
    void securityHeadersFilterAppliesBaselineHeadersOnSpaAndApiRoutes(@TempDir Path tempDir) throws Exception {
        int port = startServer(tempDir);
        String base = "http://127.0.0.1:" + port;

        HttpResponse<String> rootResp = send("GET", base + "/", null, null);
        assertEquals(200, rootResp.statusCode());
        assertSecurityHeaders(rootResp);

        HttpResponse<String> healthResp = send("GET", base + "/api/v1/system/health", null, null);
        assertEquals(200, healthResp.statusCode());
        assertSecurityHeaders(healthResp);
    }

    @Test
    void apiRateLimitFilterEnforcesAuthBurstRecordsMetricAndNeverThrottlesHealth(@TempDir Path tempDir) throws Exception {
        int port = startServer(tempDir, "--crowdos.ops.auth-requests-per-minute=3");
        String base = "http://127.0.0.1:" + port;

        Map<String, String> clientA = new LinkedHashMap<>();
        clientA.put("X-Forwarded-For", "203.0.113.10, 10.0.0.1");

        // First 3 requests within burst quota succeed with X-RateLimit-* headers
        for (int i = 0; i < 3; i++) {
            HttpResponse<String> okResp = send("GET", base + "/api/v1/auth/status", clientA, null);
            assertEquals(200, okResp.statusCode(), "Request " + (i + 1) + " should succeed");
            assertEquals("3", okResp.headers().firstValue(ApiRateLimitFilter.HEADER_RATE_LIMIT).orElse(""));
            assertTrue(okResp.headers().firstValue(ApiRateLimitFilter.HEADER_RATE_LIMIT_REMAINING).isPresent());
        }

        // 4th request exceeds burst -> 429 JSON + Retry-After + X-RateLimit-Remaining=0
        HttpResponse<String> limitedResp = send("GET", base + "/api/v1/auth/status", clientA, null);
        assertEquals(429, limitedResp.statusCode());
        assertEquals("3", limitedResp.headers().firstValue(ApiRateLimitFilter.HEADER_RATE_LIMIT).orElse(""));
        assertEquals("0", limitedResp.headers().firstValue(ApiRateLimitFilter.HEADER_RATE_LIMIT_REMAINING).orElse(""));
        String retryAfterHeader = limitedResp.headers().firstValue(ApiRateLimitFilter.HEADER_RETRY_AFTER).orElse("");
        assertFalse(retryAfterHeader.isEmpty());
        assertTrue(Long.parseLong(retryAfterHeader) >= 1L);
        assertSecurityHeaders(limitedResp);

        JsonNode limitedJson = JSON.readTree(limitedResp.body());
        assertEquals("Rate limit exceeded", limitedJson.path("error").asText());
        assertEquals("AUTH", limitedJson.path("bucket").asText());
        assertTrue(limitedJson.path("retryAfterSeconds").asLong() >= 1L);

        // Verify crowdos_rate_limited_total incremented on /actuator/prometheus
        HttpResponse<String> promResp = send("GET", base + "/actuator/prometheus", null, null);
        assertEquals(200, promResp.statusCode());
        assertTrue(
                extractMetricValue(promResp.body(), "crowdos_rate_limited_total") >= 1.0,
                "Expected crowdos_rate_limited_total >= 1.0 after 429 response"
        );

        // Separate client IP has its own independent bucket
        Map<String, String> clientB = new LinkedHashMap<>();
        clientB.put("X-Forwarded-For", "198.51.100.42");
        HttpResponse<String> otherClientResp = send("GET", base + "/api/v1/auth/status", clientB, null);
        assertEquals(200, otherClientResp.statusCode());

        // /api/v1/system/health and /actuator/health are NEVER throttled even from the rate-limited IP
        for (int i = 0; i < 8; i++) {
            HttpResponse<String> sysHealth = send("GET", base + "/api/v1/system/health", clientA, null);
            assertEquals(200, sysHealth.statusCode());
            assertFalse(sysHealth.headers().firstValue(ApiRateLimitFilter.HEADER_RATE_LIMIT).isPresent());

            HttpResponse<String> actHealth = send("GET", base + "/actuator/health", clientA, null);
            assertEquals(200, actHealth.statusCode());
            assertFalse(actHealth.headers().firstValue(ApiRateLimitFilter.HEADER_RATE_LIMIT).isPresent());
        }
    }

    @Test
    void openApiSpecDocumentsV17ObservabilityAndRateLimitHeaders(@TempDir Path tempDir) throws Exception {
        int port = startServer(tempDir);
        String base = "http://127.0.0.1:" + port;

        HttpResponse<String> openApiResp = send("GET", base + "/api/v1/openapi.json", null, null);
        assertEquals(200, openApiResp.statusCode());
        JsonNode root = JSON.readTree(openApiResp.body());
        assertEquals("1.7.0", root.path("info").path("version").asText());

        JsonNode paths = root.path("paths");
        assertTrue(paths.has("/actuator/health"), "OpenAPI missing /actuator/health");
        assertTrue(paths.path("/actuator/health").has("get"));
        assertTrue(paths.has("/actuator/prometheus"), "OpenAPI missing /actuator/prometheus");
        assertTrue(paths.path("/actuator/prometheus").has("get"));

        JsonNode headers = root.path("components").path("headers");
        assertTrue(headers.has("X-RateLimit-Limit"), "OpenAPI missing X-RateLimit-Limit header component");
        assertTrue(headers.has("X-RateLimit-Remaining"), "OpenAPI missing X-RateLimit-Remaining header component");
        assertTrue(headers.has("Retry-After"), "OpenAPI missing Retry-After header component");

        JsonNode schemas = root.path("components").path("schemas");
        assertTrue(schemas.has("RateLimitExceededResponse"), "OpenAPI missing RateLimitExceededResponse schema");
    }

    private void assertSecurityHeaders(HttpResponse<String> response) {
        assertEquals(
                SecurityHeadersFilter.VALUE_CONTENT_TYPE_OPTIONS,
                response.headers().firstValue(SecurityHeadersFilter.HEADER_CONTENT_TYPE_OPTIONS).orElse("")
        );
        assertEquals(
                SecurityHeadersFilter.VALUE_FRAME_OPTIONS,
                response.headers().firstValue(SecurityHeadersFilter.HEADER_FRAME_OPTIONS).orElse("")
        );
        assertEquals(
                SecurityHeadersFilter.VALUE_REFERRER_POLICY,
                response.headers().firstValue(SecurityHeadersFilter.HEADER_REFERRER_POLICY).orElse("")
        );
        assertEquals(
                SecurityHeadersFilter.VALUE_PERMISSIONS_POLICY,
                response.headers().firstValue(SecurityHeadersFilter.HEADER_PERMISSIONS_POLICY).orElse("")
        );
    }

    private static double extractMetricValue(String prometheusText, String metricName) {
        Pattern pattern = Pattern.compile(
                "(?m)^" + Pattern.quote(metricName) + "(?:\\{[^}]*\\})?\\s+([0-9eE.+\\-]+)\\s*$"
        );
        Matcher matcher = pattern.matcher(prometheusText);
        assertTrue(matcher.find(), "Metric line not found for " + metricName);
        return Double.parseDouble(matcher.group(1));
    }

    private int startServer(Path storageDir, String... extraArgs) {
        SpringApplication app = new SpringApplication(CrowdOSServerApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        String[] baseArgs = new String[]{
                "--server.port=0",
                "--crowdos.storage-type=H2",
                "--crowdos.storage-dir=" + storageDir.toAbsolutePath().toString(),
                "--crowdos.server.memo-file=" + storageDir.resolve("memo.json").toAbsolutePath().toString(),
                "--crowdos.auth.enabled=false"
        };
        String[] allArgs = new String[baseArgs.length + extraArgs.length];
        System.arraycopy(baseArgs, 0, allArgs, 0, baseArgs.length);
        System.arraycopy(extraArgs, 0, allArgs, baseArgs.length, extraArgs.length);
        this.activeContext = app.run(allArgs);
        return ((ServletWebServerApplicationContext) activeContext).getWebServer().getPort();
    }

    private HttpResponse<String> send(
            String method, String url, Map<String, String> headers, String jsonBody) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder().uri(URI.create(url));
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                b.header(e.getKey(), e.getValue());
            }
        }
        if (jsonBody != null) {
            b.header("Content-Type", "application/json; charset=UTF-8");
            b.method(method, HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
