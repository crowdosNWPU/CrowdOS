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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Full-stack Spring Boot HTTP verification for CrowdOS v1.4.0 3-role RBAC authentication
 * ({@code ADMIN} / {@code REVIEWER} / {@code WORKER}), first-boot admin bootstrap,
 * persistent worker identity binding, user disablement, and legacy passcode compatibility.
 */
class V13AuthRbacTest {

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
    void enforcesThreeRoleRbacBootstrapWorkerPersistenceAndLegacyPasscode(@TempDir Path tempDir) throws Exception {
        int port = startServer(tempDir);
        String base = "http://127.0.0.1:" + port;

        // 1. Public /auth/status -> enabled=true, needsBootstrap=true, authenticated=false
        HttpResponse<String> statusRes = send("GET", base + "/api/v1/auth/status", null, null);
        assertEquals(200, statusRes.statusCode());
        JsonNode statusJson = JSON.readTree(statusRes.body());
        assertTrue(statusJson.path("enabled").asBoolean());
        assertTrue(statusJson.path("needsBootstrap").asBoolean());
        assertFalse(statusJson.path("authenticated").asBoolean());

        // Public /system/health -> 200 with authEnabled=true & researchEnabled=false
        HttpResponse<String> healthRes = send("GET", base + "/api/v1/system/health", null, null);
        assertEquals(200, healthRes.statusCode());
        JsonNode healthJson = JSON.readTree(healthRes.body());
        assertEquals("1.7.0", healthJson.path("version").asText());
        assertTrue(healthJson.path("authEnabled").asBoolean());
        assertFalse(healthJson.path("researchEnabled").asBoolean());

        // Unauthenticated call to protected route -> 401
        assertEquals(401, send("GET", base + "/api/v1/tasks", null, null).statusCode());

        // 2. First-boot ADMIN creation -> 201 + JWT; second attempt -> 409 Conflict
        HttpResponse<String> bootRes = send(
                "POST",
                base + "/api/v1/auth/bootstrap",
                null,
                "{\"username\":\"admin\",\"password\":\"AdminPass123\",\"displayName\":\"平台管理员\"}"
        );
        assertEquals(201, bootRes.statusCode());
        String adminToken = JSON.readTree(bootRes.body()).path("token").asText();
        assertFalse(adminToken.isEmpty());

        assertEquals(409, send(
                "POST",
                base + "/api/v1/auth/bootstrap",
                null,
                "{\"username\":\"admin2\",\"password\":\"AdminPass123\"}"
        ).statusCode());

        Map<String, String> adminHeaders = bearer(adminToken);

        // 3. ADMIN creates a task and a REVIEWER account
        HttpResponse<String> taskRes = send(
                "POST",
                base + "/api/v1/tasks",
                adminHeaders,
                "{\"title\":\"RBAC 测试点位\",\"latitude\":34.032,\"longitude\":108.765,\"verificationMode\":\"MANUAL_REVIEW\"}"
        );
        assertEquals(201, taskRes.statusCode());
        String taskId = JSON.readTree(taskRes.body()).path("id").asText();

        HttpResponse<String> revUserRes = send(
                "POST",
                base + "/api/v1/auth/users",
                adminHeaders,
                "{\"username\":\"qa01\",\"password\":\"Reviewer123\",\"displayName\":\"质检员01\",\"role\":\"REVIEWER\"}"
        );
        assertEquals(201, revUserRes.statusCode());
        String reviewerUserId = JSON.readTree(revUserRes.body()).path("userId").asText();

        // Login as REVIEWER
        HttpResponse<String> revLogin = send(
                "POST",
                base + "/api/v1/auth/login",
                null,
                "{\"username\":\"qa01\",\"password\":\"Reviewer123\"}"
        );
        assertEquals(200, revLogin.statusCode());
        Map<String, String> reviewerHeaders = bearer(JSON.readTree(revLogin.body()).path("token").asText());

        // 4. WORKER self-registers -> persistent boundParticipantId survives re-login & participant auto-registered
        HttpResponse<String> wReg = send(
                "POST",
                base + "/api/v1/auth/register-worker",
                null,
                "{\"username\":\"13800138000\",\"password\":\"WorkerPass1\",\"displayName\":\"外业员张三\"}"
        );
        assertEquals(201, wReg.statusCode());
        JsonNode wRegJson = JSON.readTree(wReg.body());
        Map<String, String> workerHeaders = bearer(wRegJson.path("token").asText());
        String boundPid = wRegJson.path("user").path("boundParticipantId").asText();
        assertNotNull(boundPid);
        assertTrue(boundPid.startsWith("W-U-"));

        HttpResponse<String> wRelogin = send(
                "POST",
                base + "/api/v1/auth/login",
                null,
                "{\"username\":\"13800138000\",\"password\":\"WorkerPass1\"}"
        );
        assertEquals(200, wRelogin.statusCode());
        assertEquals(boundPid, JSON.readTree(wRelogin.body()).path("user").path("boundParticipantId").asText());

        // 5. Role isolation checks
        // WORKER allowed: open hall; forbidden: create task, manage users, payout CSV
        assertEquals(200, send("GET", base + "/api/v1/tasks/open", workerHeaders, null).statusCode());
        assertEquals(403, send("POST", base + "/api/v1/tasks", workerHeaders, "{\"title\":\"Illegal\"}").statusCode());
        assertEquals(403, send("GET", base + "/api/v1/auth/users", workerHeaders, null).statusCode());
        assertEquals(403, send("GET", base + "/api/v1/campaigns/current/export/payout.csv", workerHeaders, null).statusCode());

        // REVIEWER allowed: view task, download dataset.zip; forbidden: create task, payout CSV
        assertEquals(200, send("GET", base + "/api/v1/tasks/" + taskId, reviewerHeaders, null).statusCode());
        assertEquals(200, send("GET", base + "/api/v1/campaigns/current/export/dataset.zip", reviewerHeaders, null).statusCode());
        assertEquals(403, send("POST", base + "/api/v1/tasks", reviewerHeaders, "{\"title\":\"No\"}").statusCode());
        assertEquals(403, send("GET", base + "/api/v1/campaigns/current/export/payout.csv", reviewerHeaders, null).statusCode());

        // ADMIN allowed: payout CSV & disabling reviewer immediately revokes their token
        assertEquals(200, send("GET", base + "/api/v1/campaigns/current/export/payout.csv", adminHeaders, null).statusCode());
        assertEquals(200, send("PATCH", base + "/api/v1/auth/users/" + reviewerUserId, adminHeaders, "{\"enabled\":false}").statusCode());
        assertEquals(401, send("GET", base + "/api/v1/tasks", reviewerHeaders, null).statusCode());

        // 6. Legacy X-CrowdOS-Passcode header compatibility remains intact
        Map<String, String> legacyHeaders = new LinkedHashMap<>();
        legacyHeaders.put("X-CrowdOS-Passcode", "LEGACY-PASS");
        assertEquals(200, send("GET", base + "/api/v1/tasks", legacyHeaders, null).statusCode());
    }

    private int startServer(Path storageDir) {
        SpringApplication app = new SpringApplication(CrowdOSServerApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        this.activeContext = app.run(
                "--server.port=0",
                "--crowdos.storage-type=H2",
                "--crowdos.storage-dir=" + storageDir.toAbsolutePath().toString(),
                "--crowdos.server.memo-file=" + storageDir.resolve("memo.json").toAbsolutePath().toString(),
                "--crowdos.auth.enabled=true",
                "--crowdos.auth.passcode=LEGACY-PASS",
                "--crowdos.auth.jwt-secret=crowdos-v13-full-http-test-secret-2026",
                "--crowdos.ui.research-enabled=false"
        );
        return ((ServletWebServerApplicationContext) activeContext).getWebServer().getPort();
    }

    private Map<String, String> bearer(String token) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Authorization", "Bearer " + token);
        return h;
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
