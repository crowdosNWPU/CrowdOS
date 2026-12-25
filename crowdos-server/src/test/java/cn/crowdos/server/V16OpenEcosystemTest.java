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
import cn.crowdos.server.model.FormFieldSpec;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.VisibleWhenRule;
import cn.crowdos.server.service.FormTemplateService;
import cn.crowdos.server.service.S3MediaStorageProvider;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Comprehensive verification suite for CrowdOS v1.6.0 Open Ecosystem &amp; Quality-Gated Platform:
 * <ol>
 *   <li>Multi-tenant workspaces CRUD &amp; strict task/snapshot/dispatch isolation;</li>
 *   <li>Scoped Developer API Keys ({@code crdos_live_*}) lifecycle, SHA-256 hashing, and
 *       {@code X-CrowdOS-Api-Key} filter enforcement;</li>
 *   <li>Pure-JDK AWS Signature V4 {@link S3MediaStorageProvider} PUT/GET/DELETE &amp;
 *       {@code GET /api/v1/system/media-storage};</li>
 *   <li>Gold Standard / Honeypot auto-grading, automatic {@code WorkerTier} promotion &amp; demotion,
 *       and {@code minWorkerTier} dispatch/claim gating;</li>
 *   <li>Conditional form {@code FormFieldSpec.visibleWhen} persistence and hidden-required-field skip;</li>
 *   <li>Full H2 Schema v7 shutdown &amp; reboot recovery plus OpenAPI v1.6.0 spec verification.</li>
 * </ol>
 */
class V16OpenEcosystemTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final byte[] SAMPLE_PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
    );

    private final HttpClient http = HttpClient.newHttpClient();
    private ConfigurableApplicationContext activeContext;
    private HttpServer mockS3Server;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
    }

    @AfterEach
    void tearDown() {
        stopMockS3();
        closeContext();
        Kernel.shutdown();
    }

    @Test
    void test01MultiWorkspaceCrudAndStrictTaskIsolation(@TempDir Path tempDir) throws Exception {
        int port = bootServer(tempDir, false);
        String base = "http://127.0.0.1:" + port;

        // 1. GET /api/v1/workspaces ensures ws-default always exists
        HttpResponse<String> wsListResp = send("GET", base + "/api/v1/workspaces", null, null);
        assertEquals(200, wsListResp.statusCode());
        JsonNode wsList = JSON.readTree(wsListResp.body());
        assertEquals(1, wsList.size());
        assertEquals("ws-default", wsList.get(0).path("workspaceId").asText());
        assertEquals("default", wsList.get(0).path("slug").asText());
        assertTrue(wsList.get(0).path("defaultWorkspace").asBoolean());

        // 2. Deleting ws-default is forbidden with HTTP 400
        assertEquals(400, send("DELETE", base + "/api/v1/workspaces/ws-default", null, null).statusCode());

        // 3. Create custom workspace and update its description
        HttpResponse<String> wsCreateResp = send(
                "POST",
                base + "/api/v1/workspaces",
                null,
                "{\"name\":\"无人机巡检项目\",\"slug\":\"uav-ops\",\"description\":\"Drone corridor\"}"
        );
        assertEquals(201, wsCreateResp.statusCode());
        JsonNode createdWs = JSON.readTree(wsCreateResp.body());
        String wsAlphaId = createdWs.path("workspaceId").asText();
        assertTrue(wsAlphaId.startsWith("ws-"));
        assertEquals("uav-ops", createdWs.path("slug").asText());
        assertFalse(createdWs.path("defaultWorkspace").asBoolean());

        // Duplicate slug is rejected with 400
        assertEquals(400, send(
                "POST",
                base + "/api/v1/workspaces",
                null,
                "{\"name\":\"Duplicate\",\"slug\":\"uav-ops\"}"
        ).statusCode());

        HttpResponse<String> wsUpdateResp = send(
                "PUT",
                base + "/api/v1/workspaces/" + wsAlphaId,
                null,
                "{\"name\":\"无人机巡检二期\",\"description\":\"Updated corridor\"}"
        );
        assertEquals(200, wsUpdateResp.statusCode());
        assertEquals("无人机巡检二期", JSON.readTree(wsUpdateResp.body()).path("name").asText());

        // 4. Register a worker and create 1 task in ws-default and 1 task in ws-alpha
        assertEquals(201, send(
                "POST",
                base + "/api/v1/participants",
                null,
                "{\"id\":\"w-iso\",\"name\":\"IsoWorker\",\"x\":50,\"y\":50,\"skills\":[\"gps\"]}"
        ).statusCode());

        HttpResponse<String> defaultTaskResp = send(
                "POST",
                base + "/api/v1/tasks",
                null,
                "{\"title\":\"Default WS Task\",\"x\":50,\"y\":50,\"radius\":40}"
        );
        assertEquals(201, defaultTaskResp.statusCode());
        JsonNode defaultTask = JSON.readTree(defaultTaskResp.body());
        assertEquals("ws-default", defaultTask.path("workspaceId").asText());

        Map<String, String> alphaHeaders = Collections.singletonMap("X-CrowdOS-Workspace", wsAlphaId);
        HttpResponse<String> alphaTaskResp = send(
                "POST",
                base + "/api/v1/tasks",
                alphaHeaders,
                "{\"title\":\"Alpha WS Task\",\"x\":50,\"y\":50,\"radius\":40}"
        );
        assertEquals(201, alphaTaskResp.statusCode());
        JsonNode alphaTask = JSON.readTree(alphaTaskResp.body());
        assertEquals(wsAlphaId, alphaTask.path("workspaceId").asText());

        // 5. Strict isolation on GET /api/v1/tasks, /system/snapshot, and /tasks/dispatch
        JsonNode defaultTasks = JSON.readTree(send("GET", base + "/api/v1/tasks", null, null).body());
        assertEquals(1, defaultTasks.size());
        assertEquals(defaultTask.path("id").asText(), defaultTasks.get(0).path("id").asText());

        JsonNode alphaTasks = JSON.readTree(send("GET", base + "/api/v1/tasks", alphaHeaders, null).body());
        assertEquals(1, alphaTasks.size());
        assertEquals(alphaTask.path("id").asText(), alphaTasks.get(0).path("id").asText());

        JsonNode allTasks = JSON.readTree(send("GET", base + "/api/v1/tasks?workspaceId=all", null, null).body());
        assertEquals(2, allTasks.size());

        JsonNode alphaSnap = JSON.readTree(send("GET", base + "/api/v1/system/snapshot", alphaHeaders, null).body());
        assertEquals(1, alphaSnap.path("tasks").size());
        assertEquals(1, alphaSnap.path("health").path("totalTasks").asInt());

        // Dispatch inside ws-alpha ONLY dispatches alphaTask, leaving defaultTask READY
        HttpResponse<String> dispatchAlpha = send("POST", base + "/api/v1/tasks/dispatch", alphaHeaders, "{}");
        assertEquals(200, dispatchAlpha.statusCode());
        assertEquals(1, JSON.readTree(dispatchAlpha.body()).path("dispatchedTaskCount").asInt());
        assertEquals("READY", JSON.readTree(
                send("GET", base + "/api/v1/tasks/" + defaultTask.path("id").asText(), null, null).body()
        ).path("status").asText());
        assertEquals("IN_PROGRESS", JSON.readTree(
                send("GET", base + "/api/v1/tasks/" + alphaTask.path("id").asText(), null, null).body()
        ).path("status").asText());

        // 6. Create an API key inside ws-alpha, then delete ws-alpha -> workspace & keys removed
        HttpResponse<String> keyResp = send(
                "POST",
                base + "/api/v1/api-keys",
                null,
                "{\"workspaceId\":\"" + wsAlphaId + "\",\"name\":\"Temp Alpha Key\",\"role\":\"ADMIN\"}"
        );
        assertEquals(201, keyResp.statusCode());
        assertEquals(1, JSON.readTree(
                send("GET", base + "/api/v1/api-keys?workspaceId=" + wsAlphaId, null, null).body()
        ).size());

        HttpResponse<String> delWs = send("DELETE", base + "/api/v1/workspaces/" + wsAlphaId, null, null);
        assertEquals(200, delWs.statusCode());
        assertTrue(JSON.readTree(delWs.body()).path("deleted").asBoolean());
        assertEquals(0, JSON.readTree(
                send("GET", base + "/api/v1/api-keys?workspaceId=" + wsAlphaId, null, null).body()
        ).size());
    }

    @Test
    void test02AppApiKeyLifecycleAndFilterAuthentication(@TempDir Path tempDir) throws Exception {
        // Test with auth.enabled=false first: invalid/disabled API key must STILL return 401!
        int port = bootServer(tempDir.resolve("auth-off"), false);
        String base = "http://127.0.0.1:" + port;

        HttpResponse<String> wsResp = send(
                "POST",
                base + "/api/v1/workspaces",
                null,
                "{\"name\":\"SDK Project\",\"slug\":\"sdk-proj\"}"
        );
        String wsId = JSON.readTree(wsResp.body()).path("workspaceId").asText();

        // Issue ADMIN API key bound to wsId
        HttpResponse<String> createKeyResp = send(
                "POST",
                base + "/api/v1/api-keys",
                null,
                "{\"workspaceId\":\"" + wsId + "\",\"name\":\"Python SDK Key\",\"role\":\"ADMIN\"}"
        );
        assertEquals(201, createKeyResp.statusCode());
        JsonNode createKeyJson = JSON.readTree(createKeyResp.body());
        String plaintextKey = createKeyJson.path("plaintextKey").asText();
        String keyId = createKeyJson.path("apiKey").path("keyId").asText();
        assertTrue(plaintextKey.startsWith("crdos_live_"));
        assertTrue(plaintextKey.length() > 30);
        assertEquals(wsId, createKeyJson.path("apiKey").path("workspaceId").asText());

        // List API keys MUST never expose keyHash or plaintextKey
        String keysListBody = send("GET", base + "/api/v1/api-keys?workspaceId=" + wsId, null, null).body();
        assertFalse(keysListBody.contains("keyHash"));
        assertFalse(keysListBody.contains(plaintextKey));
        assertTrue(keysListBody.contains(keyId));

        // Invalid key returns HTTP 401 JSON even with auth.enabled=false
        HttpResponse<String> badKeyResp = send(
                "GET",
                base + "/api/v1/tasks",
                Collections.singletonMap("X-CrowdOS-Api-Key", "crdos_live_invalid_secret"),
                null
        );
        assertEquals(401, badKeyResp.statusCode());
        assertEquals("Invalid or disabled API key", JSON.readTree(badKeyResp.body()).path("error").asText());

        // Valid key authenticates, binds workspace automatically (creating task stamps wsId), and updates lastUsedAt
        Map<String, String> keyHeaders = Collections.singletonMap("X-CrowdOS-Api-Key", plaintextKey);
        HttpResponse<String> createdByKey = send(
                "POST",
                base + "/api/v1/tasks",
                keyHeaders,
                "{\"title\":\"SDK Scoped Task\",\"x\":25,\"y\":25}"
        );
        assertEquals(201, createdByKey.statusCode());
        assertEquals(wsId, JSON.readTree(createdByKey.body()).path("workspaceId").asText());

        JsonNode keyListAfterUse = JSON.readTree(
                send("GET", base + "/api/v1/api-keys?workspaceId=" + wsId, null, null).body()
        );
        assertTrue(keyListAfterUse.get(0).path("lastUsedAt").asLong() > 0L);

        // Disable via PUT /api/v1/api-keys/{id}/toggle -> 401 on subsequent request
        HttpResponse<String> disableResp = send(
                "PUT",
                base + "/api/v1/api-keys/" + keyId + "/toggle",
                null,
                "{\"enabled\":false}"
        );
        assertEquals(200, disableResp.statusCode());
        assertFalse(JSON.readTree(disableResp.body()).path("enabled").asBoolean());
        assertEquals(401, send("GET", base + "/api/v1/tasks", keyHeaders, null).statusCode());

        // Re-enable via PATCH /api/v1/api-keys/{id} (frozen frontend client route) -> 200 again
        HttpResponse<String> enableResp = send(
                "PATCH",
                base + "/api/v1/api-keys/" + keyId,
                null,
                "{\"enabled\":true}"
        );
        assertEquals(200, enableResp.statusCode());
        assertTrue(JSON.readTree(enableResp.body()).path("enabled").asBoolean());
        assertEquals(200, send("GET", base + "/api/v1/tasks", keyHeaders, null).statusCode());

        // READONLY key allows GET (200) and blocks POST (403)
        HttpResponse<String> roKeyResp = send(
                "POST",
                base + "/api/v1/api-keys",
                null,
                "{\"workspaceId\":\"" + wsId + "\",\"name\":\"ReadOnly Key\",\"role\":\"READONLY\"}"
        );
        String roPlain = JSON.readTree(roKeyResp.body()).path("plaintextKey").asText();
        Map<String, String> roHeaders = Collections.singletonMap("X-CrowdOS-Api-Key", roPlain);
        assertEquals(200, send("GET", base + "/api/v1/tasks", roHeaders, null).statusCode());
        assertEquals(403, send("POST", base + "/api/v1/tasks", roHeaders, "{\"title\":\"Blocked\"}").statusCode());

        // Delete key -> 401
        assertEquals(200, send("DELETE", base + "/api/v1/api-keys/" + keyId, null, null).statusCode());
        assertEquals(401, send("GET", base + "/api/v1/tasks", keyHeaders, null).statusCode());

        // Reboot with crowdos.auth.enabled=true: READONLY key still bypasses passcode/JWT for GET
        closeContext();
        Kernel.shutdown();
        int authPort = bootServer(tempDir.resolve("auth-off"), true);
        String authBase = "http://127.0.0.1:" + authPort;
        assertEquals(401, send("GET", authBase + "/api/v1/tasks", null, null).statusCode());
        assertEquals(200, send("GET", authBase + "/api/v1/tasks", roHeaders, null).statusCode());
        assertEquals(403, send("POST", authBase + "/api/v1/tasks", roHeaders, "{\"title\":\"Denied\"}").statusCode());
    }

    @Test
    void test03PureJdkSigV4S3MediaStorageProviderAndEndToEndUpload(@TempDir Path tempDir) throws Exception {
        MockS3Gateway s3 = startMockS3Server();
        String endpoint = "http://127.0.0.1:" + s3.port;

        // 1. Direct unit test of S3MediaStorageProvider PUT/GET/DELETE with SigV4 header verification
        S3MediaStorageProvider provider = new S3MediaStorageProvider(
                endpoint,
                "us-east-1",
                "crowdos-media",
                "field-photos",
                "AKIA_TEST_ACCESS",
                "TEST_SECRET_KEY_1234567890",
                true
        );
        assertEquals("S3", provider.getStorageType());

        String ref = provider.store("M-SIGV4-001", "image/png", SAMPLE_PNG_BYTES);
        assertEquals("field-photos/M-SIGV4-001.png", ref);

        // Verify PUT headers had valid SigV4 Authorization, x-amz-date, and exact payload SHA-256
        CapturedS3Request putReq = s3.requests.get(0);
        assertEquals("PUT", putReq.method);
        assertEquals("/crowdos-media/field-photos/M-SIGV4-001.png", putReq.path);
        assertNotNull(putReq.authorization);
        assertTrue(putReq.authorization.startsWith("AWS4-HMAC-SHA256 Credential=AKIA_TEST_ACCESS/"));
        assertTrue(putReq.authorization.contains("/us-east-1/s3/aws4_request"));
        assertTrue(putReq.authorization.contains("SignedHeaders=host;x-amz-content-sha256;x-amz-date"));
        assertTrue(putReq.authorization.contains("Signature="));
        assertNotNull(putReq.amzDate);
        assertTrue(putReq.amzDate.matches("\\d{8}T\\d{6}Z"));
        assertEquals(sha256Hex(SAMPLE_PNG_BYTES), putReq.contentSha256);

        // GET round-trip bytes
        byte[] loaded = provider.load(ref);
        assertArrayEquals(SAMPLE_PNG_BYTES, loaded);
        CapturedS3Request getReq = s3.requests.get(1);
        assertEquals("GET", getReq.method);
        assertTrue(getReq.authorization.startsWith("AWS4-HMAC-SHA256 "));

        // DELETE removes object so subsequent load returns null
        provider.delete(ref);
        assertEquals("DELETE", s3.requests.get(2).method);
        assertNull(provider.load(ref));

        // Status view never exposes credentials
        V16Models.MediaStorageStatusView statusView = provider.getStatusView();
        assertEquals("S3", statusView.getStorageType());
        assertEquals(endpoint, statusView.getEndpoint());
        assertEquals("crowdos-media", statusView.getBucket());
        assertTrue(statusView.isHealthy());

        // 2. End-to-end Spring Boot test with crowdos.media.storage-type=S3
        int s3ServerPort = bootServer(
                tempDir.resolve("s3-node"),
                false,
                "--crowdos.media.storage-type=S3",
                "--crowdos.media.s3-endpoint=" + endpoint,
                "--crowdos.media.s3-bucket=crowdos-media",
                "--crowdos.media.s3-region=us-east-1",
                "--crowdos.media.s3-access-key=AKIA_LIVE_KEY",
                "--crowdos.media.s3-secret-key=LIVE_SECRET_DO_NOT_LEAK",
                "--crowdos.media.s3-path-style-access=true",
                "--crowdos.media.s3-key-prefix=prod-media"
        );
        String base = "http://127.0.0.1:" + s3ServerPort;

        HttpResponse<String> storageStatusResp = send("GET", base + "/api/v1/system/media-storage", null, null);
        assertEquals(200, storageStatusResp.statusCode());
        assertFalse(storageStatusResp.body().contains("AKIA_LIVE_KEY"));
        assertFalse(storageStatusResp.body().contains("LIVE_SECRET_DO_NOT_LEAK"));
        JsonNode storageStatusJson = JSON.readTree(storageStatusResp.body());
        assertEquals("S3", storageStatusJson.path("storageType").asText());
        assertEquals("crowdos-media", storageStatusJson.path("bucket").asText());
        assertTrue(storageStatusJson.path("healthy").asBoolean());

        String b64 = Base64.getEncoder().encodeToString(SAMPLE_PNG_BYTES);
        HttpResponse<String> uploadResp = send(
                "POST",
                base + "/api/v1/media/upload",
                null,
                "{\"fileName\":\"pole.png\",\"contentType\":\"image/png\",\"dataBase64\":\"" + b64 + "\"}"
        );
        assertEquals(201, uploadResp.statusCode());
        String mediaId = JSON.readTree(uploadResp.body()).path("id").asText();

        HttpResponse<byte[]> downloadResp = http.send(
                HttpRequest.newBuilder().uri(URI.create(base + "/api/v1/media/" + mediaId)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray()
        );
        assertEquals(200, downloadResp.statusCode());
        assertArrayEquals(SAMPLE_PNG_BYTES, downloadResp.body());
    }

    @Test
    void test04GoldStandardAutoGradingWorkerTierPromotionDemotionAndGating(@TempDir Path tempDir) throws Exception {
        int port = bootServer(tempDir, false);
        String base = "http://127.0.0.1:" + port;

        // Default media-storage endpoint reports LOCAL
        JsonNode localStorage = JSON.readTree(send("GET", base + "/api/v1/system/media-storage", null, null).body());
        assertEquals("LOCAL", localStorage.path("storageType").asText());
        assertTrue(localStorage.path("healthy").asBoolean());

        // Register two TRAINEE human workers
        assertEquals(201, send("POST", base + "/api/v1/participants", null,
                "{\"id\":\"w-alice\",\"name\":\"Alice\",\"x\":50,\"y\":50,\"skills\":[\"sensor\"]}").statusCode());
        assertEquals(201, send("POST", base + "/api/v1/participants", null,
                "{\"id\":\"w-bob\",\"name\":\"Bob\",\"x\":50,\"y\":50,\"skills\":[\"sensor\"]}").statusCode());

        // Create a VERIFIED-gated task -> dispatch must reject TRAINEE workers with WORKER_TIER_TOO_LOW
        HttpResponse<String> gatedResp = send(
                "POST",
                base + "/api/v1/tasks",
                null,
                "{\"title\":\"Verified Only Inspection\",\"x\":50,\"y\":50,\"radius\":40,\"minWorkerTier\":\"VERIFIED\"}"
        );
        assertEquals(201, gatedResp.statusCode());
        String gatedTaskId = JSON.readTree(gatedResp.body()).path("id").asText();

        HttpResponse<String> dispatchGated = send(
                "POST",
                base + "/api/v1/tasks/dispatch",
                null,
                "{\"taskIds\":[\"" + gatedTaskId + "\"]}"
        );
        assertEquals(200, dispatchGated.statusCode());
        JsonNode dispatchJson = JSON.readTree(dispatchGated.body());
        assertEquals(0, dispatchJson.path("dispatchedTaskCount").asInt());
        assertEquals(1, dispatchJson.path("unassignedDiagnostics").size());
        assertEquals("WORKER_TIER_TOO_LOW", dispatchJson.path("unassignedDiagnostics").get(0).path("reasonCode").asText());

        // TRAINEE claim attempt is rejected with 400 explaining required tier
        HttpResponse<String> badClaim = send(
                "POST",
                base + "/api/v1/tasks/" + gatedTaskId + "/claim",
                null,
                "{\"participantId\":\"w-alice\"}"
        );
        assertEquals(400, badClaim.statusCode());
        assertTrue(badClaim.body().contains("VERIFIED") && badClaim.body().contains("TRAINEE"));

        // Create 3 Gold Standard tasks (2 numeric, 1 categorical)
        String goldNum1 = JSON.readTree(send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"Gold Temp #1\",\"x\":50,\"y\":50,\"radius\":40,\"taskType\":\"NUMERIC\","
                        + "\"goldStandard\":true,\"goldExpectedNumeric\":25.0,\"goldNumericTolerance\":0.5}").body())
                .path("id").asText();
        String goldNum2 = JSON.readTree(send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"Gold Temp #2\",\"x\":50,\"y\":50,\"radius\":40,\"taskType\":\"NUMERIC\","
                        + "\"goldStandard\":true,\"goldExpectedNumeric\":40.0,\"goldNumericTolerance\":1.0}").body())
                .path("id").asText();
        String goldCat = JSON.readTree(send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"Gold Status #3\",\"x\":50,\"y\":50,\"radius\":40,\"taskType\":\"CATEGORICAL\","
                        + "\"goldStandard\":true,\"goldExpectedCategory\":\"NORMAL\"}").body())
                .path("id").asText();

        // Alice passes Gold #1 (25.3 within 25.0 +/- 0.5) -> APPROVED, score=100, cred 60->63, tier TRAINEE->VERIFIED
        HttpResponse<String> aliceSub1 = send("POST", base + "/api/v1/tasks/" + goldNum1 + "/submissions", null,
                "{\"participantId\":\"w-alice\",\"numericValue\":25.3}");
        assertEquals(201, aliceSub1.statusCode());
        JsonNode aSub1Json = JSON.readTree(aliceSub1.body()).path("submission");
        assertTrue(aSub1Json.path("goldEvaluated").asBoolean());
        assertTrue(aSub1Json.path("goldPassed").asBoolean());
        assertEquals(100.0, aSub1Json.path("goldScore").asDouble(), 1e-6);
        assertEquals("APPROVED", aSub1Json.path("reviewStatus").asText());

        JsonNode aliceAfter1 = JSON.readTree(send("GET", base + "/api/v1/participants/w-alice", null, null).body());
        assertEquals("VERIFIED", aliceAfter1.path("workerTier").asText());
        assertEquals(63, aliceAfter1.path("credibility").asInt());
        assertEquals(1, aliceAfter1.path("goldAttempts").asInt());
        assertEquals(1, aliceAfter1.path("goldPassed").asInt());

        // Now Alice (VERIFIED) CAN claim the VERIFIED-gated task!
        HttpResponse<String> okClaim = send(
                "POST",
                base + "/api/v1/tasks/" + gatedTaskId + "/claim",
                null,
                "{\"participantId\":\"w-alice\"}"
        );
        assertEquals(200, okClaim.statusCode());

        // Alice passes Gold #2 & Gold #3 (case-insensitive trimmed categorical) -> promoted VERIFIED -> EXPERT!
        assertEquals(201, send("POST", base + "/api/v1/tasks/" + goldNum2 + "/submissions", null,
                "{\"participantId\":\"w-alice\",\"numericValue\":39.4}").statusCode());
        HttpResponse<String> aliceCatResp = send("POST", base + "/api/v1/tasks/" + goldCat + "/submissions", null,
                "{\"participantId\":\"w-alice\",\"categoryValue\":\"  normal  \"}");
        assertEquals(201, aliceCatResp.statusCode());
        assertTrue(JSON.readTree(aliceCatResp.body()).path("submission").path("goldPassed").asBoolean());

        JsonNode aliceAfter3 = JSON.readTree(send("GET", base + "/api/v1/participants/w-alice", null, null).body());
        assertEquals("EXPERT", aliceAfter3.path("workerTier").asText());
        assertEquals(3, aliceAfter3.path("goldAttempts").asInt());
        assertEquals(3, aliceAfter3.path("goldPassed").asInt());
        assertEquals(1.0, aliceAfter3.path("goldAccuracy").asDouble(), 1e-6);

        // Bob passes Gold #1 (-> VERIFIED), then fails Gold #2 (out of tolerance) & Gold #3 (wrong category) -> demoted to TRAINEE!
        assertEquals(201, send("POST", base + "/api/v1/tasks/" + goldNum1 + "/submissions", null,
                "{\"participantId\":\"w-bob\",\"numericValue\":25.0}").statusCode());
        assertEquals("VERIFIED", JSON.readTree(send("GET", base + "/api/v1/participants/w-bob", null, null).body())
                .path("workerTier").asText());

        HttpResponse<String> bobFail1 = send("POST", base + "/api/v1/tasks/" + goldNum2 + "/submissions", null,
                "{\"participantId\":\"w-bob\",\"numericValue\":55.0}");
        assertEquals(201, bobFail1.statusCode());
        JsonNode bobFail1Sub = JSON.readTree(bobFail1.body()).path("submission");
        assertTrue(bobFail1Sub.path("goldEvaluated").asBoolean());
        assertFalse(bobFail1Sub.path("goldPassed").asBoolean());
        assertEquals(0.0, bobFail1Sub.path("goldScore").asDouble(), 1e-6);
        assertEquals("REJECTED", bobFail1Sub.path("reviewStatus").asText());

        assertEquals(201, send("POST", base + "/api/v1/tasks/" + goldCat + "/submissions", null,
                "{\"participantId\":\"w-bob\",\"categoryValue\":\"BROKEN\"}").statusCode());

        JsonNode bobAfterFail = JSON.readTree(send("GET", base + "/api/v1/participants/w-bob", null, null).body());
        assertEquals("TRAINEE", bobAfterFail.path("workerTier").asText());
        assertEquals(3, bobAfterFail.path("goldAttempts").asInt());
        assertEquals(1, bobAfterFail.path("goldPassed").asInt());
        assertEquals(47, bobAfterFail.path("credibility").asInt()); // 60 + 3 - 8 - 8 = 47

        // Verify GOLD_STANDARD_EVALUATED & WORKER_TIER_CHANGED SSE events were emitted
        JsonNode recentEvents = JSON.readTree(send("GET", base + "/api/v1/system/snapshot", null, null).body())
                .path("recentEvents");
        boolean sawGold = false;
        boolean sawTierChange = false;
        for (JsonNode ev : recentEvents) {
            if ("GOLD_STANDARD_EVALUATED".equals(ev.path("type").asText())) {
                sawGold = true;
            }
            if ("WORKER_TIER_CHANGED".equals(ev.path("type").asText())) {
                sawTierChange = true;
            }
        }
        assertTrue(sawGold, "Expected GOLD_STANDARD_EVALUATED SSE event");
        assertTrue(sawTierChange, "Expected WORKER_TIER_CHANGED SSE event");
    }

    @Test
    void test05ConditionalFormVisibleWhenPersistenceAndSkipValidation(@TempDir Path tempDir) throws Exception {
        // 1. Unit-verify all 7 visibleWhen operators
        Map<String, Object> sample = new LinkedHashMap<>();
        sample.put("status", "DAMAGED");
        sample.put("tags", Arrays.asList("crack", "rust"));
        sample.put("score", Double.valueOf(8.5));
        sample.put("note", "urgent");

        assertTrue(FormTemplateService.isFieldVisible(fieldWithRule("status", "EQUALS", "damaged", null), sample));
        assertTrue(FormTemplateService.isFieldVisible(fieldWithRule("status", "NOT_EQUALS", "ok", null), sample));
        assertTrue(FormTemplateService.isFieldVisible(
                fieldWithRule("status", "IN", null, Arrays.asList("DAMAGED", "MISSING")), sample));
        assertTrue(FormTemplateService.isFieldVisible(fieldWithRule("tags", "CONTAINS", "rust", null), sample));
        assertTrue(FormTemplateService.isFieldVisible(fieldWithRule("score", "GT", "7.0", null), sample));
        assertTrue(FormTemplateService.isFieldVisible(fieldWithRule("score", "LT", "10.0", null), sample));
        assertFalse(FormTemplateService.isFieldVisible(fieldWithRule("score", "LT", "5.0", null), sample));
        assertTrue(FormTemplateService.isFieldVisible(fieldWithRule("note", "NON_EMPTY", null, null), sample));
        assertFalse(FormTemplateService.isFieldVisible(fieldWithRule("missing", "NON_EMPTY", null, null), sample));

        // 2. End-to-end REST persistence & hidden-required-field skip validation
        int port = bootServer(tempDir, false);
        String base = "http://127.0.0.1:" + port;

        String templateJson = "{"
                + "\"name\":\"条件巡检表单\","
                + "\"category\":\"CUSTOM\","
                + "\"fields\":["
                + "  {\"id\":\"has_defect\",\"label\":\"是否存在破损\",\"type\":\"SINGLE_SELECT\",\"required\":true,\"options\":[\"YES\",\"NO\"]},"
                + "  {\"id\":\"defect_detail\",\"label\":\"破损详情\",\"type\":\"TEXT\",\"required\":true,"
                + "    \"visibleWhen\":{\"fieldId\":\"has_defect\",\"operator\":\"EQUALS\",\"value\":\"YES\"}},"
                + "  {\"id\":\"severity\",\"label\":\"严重程度\",\"type\":\"NUMBER\",\"required\":true,"
                + "    \"visibleWhen\":{\"fieldId\":\"defect_detail\",\"operator\":\"NON_EMPTY\"}},"
                + "  {\"id\":\"urgent_note\",\"label\":\"紧急处置说明\",\"type\":\"TEXT\",\"required\":true,"
                + "    \"visibleWhen\":{\"fieldId\":\"severity\",\"operator\":\"GT\",\"value\":\"7\"}}"
                + "]}";
        HttpResponse<String> tplResp = send("POST", base + "/api/v1/form-templates", null, templateJson);
        assertEquals(201, tplResp.statusCode());
        JsonNode createdTpl = JSON.readTree(tplResp.body());
        String tplId = createdTpl.path("id").asText();
        assertEquals("EQUALS", createdTpl.path("fields").get(1).path("visibleWhen").path("operator").asText());
        assertEquals("has_defect", createdTpl.path("fields").get(1).path("visibleWhen").path("fieldId").asText());

        assertEquals(201, send("POST", base + "/api/v1/participants", null,
                "{\"id\":\"w-form\",\"name\":\"FormWorker\",\"x\":50,\"y\":50}").statusCode());
        String taskId = JSON.readTree(send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"Conditional Form Task\",\"x\":50,\"y\":50,\"formTemplateId\":\"" + tplId + "\","
                        + "\"verificationMode\":\"MANUAL_REVIEW\"}").body()).path("id").asText();

        // Hidden required fields (defect_detail, severity, urgent_note) are skipped when has_defect=NO -> 201!
        HttpResponse<String> hiddenSkipOk = send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-form\",\"formAnswers\":{\"has_defect\":\"NO\"}}");
        assertEquals(201, hiddenSkipOk.statusCode());

        // When has_defect=YES, defect_detail becomes visible & required -> missing fails with 400!
        HttpResponse<String> visibleMissingFail = send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-form\",\"formAnswers\":{\"has_defect\":\"YES\"}}");
        assertEquals(400, visibleMissingFail.statusCode());
        assertTrue(visibleMissingFail.body().contains("defect_detail"));

        // When severity=5 (<= 7), urgent_note stays hidden -> 201!
        HttpResponse<String> lowSeverityOk = send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-form\",\"formAnswers\":{\"has_defect\":\"YES\",\"defect_detail\":\"Minor scratch\",\"severity\":5}}");
        assertEquals(201, lowSeverityOk.statusCode());

        // When severity=9 (> 7), urgent_note becomes visible & required -> missing fails with 400!
        HttpResponse<String> highSeverityFail = send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-form\",\"formAnswers\":{\"has_defect\":\"YES\",\"defect_detail\":\"Major crack\",\"severity\":9}}");
        assertEquals(400, highSeverityFail.statusCode());
        assertTrue(highSeverityFail.body().contains("urgent_note"));

        // Providing urgent_note passes with 201!
        HttpResponse<String> highSeverityOk = send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-form\",\"formAnswers\":{\"has_defect\":\"YES\",\"defect_detail\":\"Major crack\",\"severity\":9,\"urgent_note\":\"Barricade immediately\"}}");
        assertEquals(201, highSeverityOk.statusCode());
    }

    @Test
    void test06FullH2SchemaV7RestartRecoveryAndOpenApiV16(@TempDir Path tempDir) throws Exception {
        int port1 = bootServer(tempDir, false);
        String base1 = "http://127.0.0.1:" + port1;

        // 1. Verify OpenAPI v1.6.0 document exposes new routes and security headers
        JsonNode openApi = JSON.readTree(send("GET", base1 + "/api/v1/openapi.json", null, null).body());
        assertEquals("1.8.2", openApi.path("info").path("version").asText());
        assertTrue(openApi.path("paths").has("/api/v1/workspaces"));
        assertTrue(openApi.path("paths").has("/api/v1/api-keys"));
        assertTrue(openApi.path("paths").has("/api/v1/system/media-storage"));
        assertEquals("X-CrowdOS-Api-Key",
                openApi.path("components").path("securitySchemes").path("ApiKeyAuth").path("name").asText());
        assertEquals("X-CrowdOS-Workspace",
                openApi.path("components").path("parameters").path("WorkspaceHeader").path("name").asText());

        // 2. Populate workspace, API key, gold task, worker with VERIFIED tier, and conditional form template
        String wsId = JSON.readTree(send("POST", base1 + "/api/v1/workspaces", null,
                "{\"name\":\"Persist WS\",\"slug\":\"persist-ws\",\"description\":\"Survives reboot\"}").body())
                .path("workspaceId").asText();
        String apiKey = JSON.readTree(send("POST", base1 + "/api/v1/api-keys", null,
                "{\"workspaceId\":\"" + wsId + "\",\"name\":\"Persist Key\",\"role\":\"ADMIN\"}").body())
                .path("plaintextKey").asText();

        assertEquals(201, send("POST", base1 + "/api/v1/participants", null,
                "{\"id\":\"w-persist\",\"name\":\"PersistWorker\",\"x\":50,\"y\":50}").statusCode());

        Map<String, String> keyHeaders = Collections.singletonMap("X-CrowdOS-Api-Key", apiKey);
        String goldTaskId = JSON.readTree(send("POST", base1 + "/api/v1/tasks", keyHeaders,
                "{\"title\":\"Gold Persist Task\",\"x\":50,\"y\":50,\"radius\":30,"
                        + "\"goldStandard\":true,\"goldExpectedNumeric\":12.5,\"goldNumericTolerance\":0.25,"
                        + "\"minWorkerTier\":\"TRAINEE\"}").body()).path("id").asText();
        String expertTaskId = JSON.readTree(send("POST", base1 + "/api/v1/tasks", keyHeaders,
                "{\"title\":\"Expert Gated Persist Task\",\"x\":50,\"y\":50,\"radius\":30,"
                        + "\"minWorkerTier\":\"EXPERT\"}").body()).path("id").asText();

        assertEquals(201, send("POST", base1 + "/api/v1/tasks/" + goldTaskId + "/submissions", keyHeaders,
                "{\"participantId\":\"w-persist\",\"numericValue\":12.6}").statusCode());

        String tplId = JSON.readTree(send("POST", base1 + "/api/v1/form-templates", null,
                "{\"name\":\"Persist Skip Form\",\"fields\":["
                        + "{\"id\":\"q1\",\"label\":\"Q1\",\"type\":\"TEXT\",\"required\":true},"
                        + "{\"id\":\"q2\",\"label\":\"Q2\",\"type\":\"TEXT\",\"required\":true,"
                        + "\"visibleWhen\":{\"fieldId\":\"q1\",\"operator\":\"CONTAINS\",\"value\":\"trigger\"}}"
                        + "]}").body()).path("id").asText();

        // 3. Shut down completely and reboot against the EXACT SAME H2 storage directory
        closeContext();
        Kernel.shutdown();

        int port2 = bootServer(tempDir, false);
        String base2 = "http://127.0.0.1:" + port2;

        // Workspaces survived
        JsonNode recoveredWs = JSON.readTree(send("GET", base2 + "/api/v1/workspaces", null, null).body());
        assertEquals(2, recoveredWs.size());

        // API key still authenticates and scopes to wsId
        HttpResponse<String> scopedTasksResp = send("GET", base2 + "/api/v1/tasks", keyHeaders, null);
        assertEquals(200, scopedTasksResp.statusCode());
        JsonNode scopedTasks = JSON.readTree(scopedTasksResp.body());
        assertEquals(2, scopedTasks.size());

        // Task workspaceId, gold fields, and minWorkerTier survived
        JsonNode recoveredGoldTask = JSON.readTree(
                send("GET", base2 + "/api/v1/tasks/" + goldTaskId, null, null).body()
        );
        assertEquals(wsId, recoveredGoldTask.path("workspaceId").asText());
        assertTrue(recoveredGoldTask.path("goldStandard").asBoolean());
        assertEquals(12.5, recoveredGoldTask.path("goldExpectedNumeric").asDouble(), 1e-6);
        assertEquals(0.25, recoveredGoldTask.path("goldNumericTolerance").asDouble(), 1e-6);
        assertTrue(recoveredGoldTask.path("submissions").get(0).path("goldEvaluated").asBoolean());
        assertTrue(recoveredGoldTask.path("submissions").get(0).path("goldPassed").asBoolean());

        JsonNode recoveredExpertTask = JSON.readTree(
                send("GET", base2 + "/api/v1/tasks/" + expertTaskId, null, null).body()
        );
        assertEquals("EXPERT", recoveredExpertTask.path("minWorkerTier").asText());

        // Worker tier & gold stats survived on BOTH /participants/{id} AND /worker-profiles
        JsonNode recoveredParticipant = JSON.readTree(
                send("GET", base2 + "/api/v1/participants/w-persist", null, null).body()
        );
        assertEquals("VERIFIED", recoveredParticipant.path("workerTier").asText());
        assertEquals(1, recoveredParticipant.path("goldAttempts").asInt());
        assertEquals(1, recoveredParticipant.path("goldPassed").asInt());
        assertEquals(1.0, recoveredParticipant.path("goldAccuracy").asDouble(), 1e-6);

        JsonNode recoveredProfiles = JSON.readTree(
                send("GET", base2 + "/api/v1/worker-profiles", null, null).body()
        );
        assertEquals(1, recoveredProfiles.size());
        assertEquals("VERIFIED", recoveredProfiles.get(0).path("workerTier").asText());
        assertEquals(1, recoveredProfiles.get(0).path("goldAttempts").asInt());
        assertEquals(1, recoveredProfiles.get(0).path("goldPassed").asInt());

        // Conditional form visibleWhen survived
        JsonNode recoveredTpl = JSON.readTree(
                send("GET", base2 + "/api/v1/form-templates/" + tplId, null, null).body()
        );
        assertEquals("CONTAINS", recoveredTpl.path("fields").get(1).path("visibleWhen").path("operator").asText());
        assertEquals("trigger", recoveredTpl.path("fields").get(1).path("visibleWhen").path("value").asText());
    }

    private int bootServer(Path storageDir, boolean authEnabled, String... extraArgs) {
        SpringApplication app = new SpringApplication(CrowdOSServerApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        List<String> args = new ArrayList<>();
        args.add("--server.port=0");
        args.add("--server.address=127.0.0.1");
        args.add("--spring.jmx.enabled=false");
        args.add("--crowdos.storage-type=H2");
        args.add("--crowdos.storage-dir=" + storageDir.toAbsolutePath().toString());
        args.add("--crowdos.server.memo-file=" + storageDir.resolve("memo.json").toAbsolutePath().toString());
        args.add("--crowdos.auth.enabled=" + authEnabled);
        args.add("--crowdos.auth.passcode=TEST-PASS-V16");
        args.add("--crowdos.auth.jwt-secret=crowdos-v16-test-jwt-secret-key-2026");
        if (extraArgs != null) {
            Collections.addAll(args, extraArgs);
        }
        this.activeContext = app.run(args.toArray(new String[0]));
        return ((ServletWebServerApplicationContext) activeContext).getWebServer().getPort();
    }

    private void closeContext() {
        if (activeContext != null) {
            try {
                activeContext.close();
            } finally {
                activeContext = null;
            }
        }
    }

    private void stopMockS3() {
        if (mockS3Server != null) {
            mockS3Server.stop(0);
            mockS3Server = null;
        }
    }

    private MockS3Gateway startMockS3Server() throws IOException {
        MockS3Gateway gateway = new MockS3Gateway();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", gateway);
        server.start();
        this.mockS3Server = server;
        gateway.port = server.getAddress().getPort();
        return gateway;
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

    private static FormFieldSpec fieldWithRule(String depId, String op, String val, List<String> vals) {
        FormFieldSpec spec = new FormFieldSpec();
        spec.setId("target_field");
        spec.setRequired(true);
        spec.setVisibleWhen(new VisibleWhenRule(depId, op, val, vals));
        return spec;
    }

    private static String sha256Hex(byte[] bytes) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(bytes);
        StringBuilder sb = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            sb.append(String.format("%02x", b & 0xFF));
        }
        return sb.toString();
    }

    private static final class CapturedS3Request {
        final String method;
        final String path;
        final String authorization;
        final String amzDate;
        final String contentSha256;

        CapturedS3Request(String method, String path, String authorization, String amzDate, String contentSha256) {
            this.method = method;
            this.path = path;
            this.authorization = authorization;
            this.amzDate = amzDate;
            this.contentSha256 = contentSha256;
        }
    }

    private static final class MockS3Gateway implements HttpHandler {
        int port;
        final Map<String, byte[]> objects = new ConcurrentHashMap<>();
        final List<CapturedS3Request> requests = new CopyOnWriteArrayList<>();

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String method = exchange.getRequestMethod();
            String path = exchange.getRequestURI().getRawPath();
            String auth = exchange.getRequestHeaders().getFirst("Authorization");
            String amzDate = exchange.getRequestHeaders().getFirst("x-amz-date");
            String sha = exchange.getRequestHeaders().getFirst("x-amz-content-sha256");
            requests.add(new CapturedS3Request(method, path, auth, amzDate, sha));

            if ("PUT".equalsIgnoreCase(method)) {
                byte[] body = readStream(exchange.getRequestBody());
                objects.put(path, body);
                exchange.sendResponseHeaders(200, -1);
                exchange.close();
                return;
            }
            if ("GET".equalsIgnoreCase(method)) {
                byte[] data = objects.get(path);
                if (data == null) {
                    exchange.sendResponseHeaders(404, -1);
                    exchange.close();
                    return;
                }
                exchange.sendResponseHeaders(200, data.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(data);
                }
                exchange.close();
                return;
            }
            if ("DELETE".equalsIgnoreCase(method)) {
                objects.remove(path);
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(405, -1);
            exchange.close();
        }

        private static byte[] readStream(InputStream in) throws IOException {
            try (InputStream stream = in; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = stream.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                return bos.toByteArray();
            }
        }
    }
}
