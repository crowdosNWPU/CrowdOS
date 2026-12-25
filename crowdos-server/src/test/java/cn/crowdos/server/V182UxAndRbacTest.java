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

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Full-stack Spring Boot HTTP integration tests for CrowdOS v1.8.2:
 * <ol>
 *   <li>Participant eviction ({@code DELETE /api/v1/participants/{id}?purgeProfile=false|true})
 *       with active task release, trajectory cleanup, audit preservation, and SSE event;</li>
 *   <li>Online task editing ({@code PUT /api/v1/tasks/{id}}) with 409 settled/completed guard
 *       and batch task actions ({@code POST /api/v1/tasks/batch} DELETE/CLOSE/DISPATCH);</li>
 *   <li>Runtime RBAC toggle ({@code PUT /api/v1/auth/settings}) with admin-lockout guard,
 *       open-mode JWT user inspection, {@code AUTH_SETTINGS_UPDATED} SSE, and 403 enforcement;</li>
 *   <li>Built-in NWPU Chang'an Campus demo scene seeder &amp; selective/full clearer
 *       ({@code POST /api/v1/demo/seed}, {@code POST /api/v1/demo/clear}) and OpenAPI 3.0.3 parity.</li>
 * </ol>
 */
class V182UxAndRbacTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private ConfigurableApplicationContext activeContext;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
    }

    @AfterEach
    void tearDown() {
        closeContext();
        Kernel.shutdown();
    }

    @Test
    void test01ParticipantEvictionReleasesTasksClearsTrajectoryPreservesAuditAndPurgesProfile(
            @TempDir Path tempDir) throws Exception {
        int port = bootServer(tempDir, false);
        String base = "http://127.0.0.1:" + port;

        // 1. Register human worker & record a live trajectory sample
        assertEquals(201, send("POST", base + "/api/v1/participants", null,
                "{\"id\":\"w-evict\",\"name\":\"林测试\",\"kind\":\"HUMAN\",\"latitude\":34.0321,\"longitude\":108.7652,\"skills\":[\"photo\",\"gps\"]}")
                .statusCode());
        assertEquals(201, send("POST", base + "/api/v1/participants/w-evict/trajectory", null,
                "{\"lat\":34.0322,\"lng\":108.7653,\"source\":\"GPS\"}").statusCode());

        // 2. Create active task assigned to w-evict (status becomes IN_PROGRESS)
        String activeTaskId = JSON.readTree(send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"Active Patrol Task\",\"latitude\":34.0320,\"longitude\":108.7650,\"verificationMode\":\"MANUAL_REVIEW\"}")
                .body()).path("id").asText();
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + activeTaskId + "/assign-manual", null,
                "{\"participantIds\":[\"w-evict\"],\"force\":true}").statusCode());
        assertEquals("IN_PROGRESS", JSON.readTree(send("GET", base + "/api/v1/tasks/" + activeTaskId, null, null).body())
                .path("status").asText());

        // 3. Create a second task, submit, approve, freeze payout batch, and settle (financial audit trail)
        String settledTaskId = JSON.readTree(send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"Settled Audit Task\",\"latitude\":34.0325,\"longitude\":108.7655,\"rewardPool\":60.0,\"verificationMode\":\"MANUAL_REVIEW\"}")
                .body()).path("id").asText();
        String subId = JSON.readTree(send("POST", base + "/api/v1/tasks/" + settledTaskId + "/submissions", null,
                "{\"participantId\":\"w-evict\",\"categoryValue\":\"OK\"}").body())
                .path("submission").path("submissionId").asText();
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + settledTaskId + "/submissions/" + subId + "/review", null,
                "{\"decision\":\"APPROVE\"}").statusCode());
        HttpResponse<String> batchResp = send("POST", base + "/api/v1/payout-batches", null,
                "{\"title\":\"Audit Batch Before Eviction\"}");
        assertEquals(201, batchResp.statusCode());
        String batchId = JSON.readTree(batchResp.body()).path("batchId").asText();
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + settledTaskId + "/settle", null,
                "{\"distributeRewards\":true}").statusCode());

        // 4. Evict with purgeProfile=false -> releases active task, clears trajectory, preserves profile & financial audit
        HttpResponse<String> evictKeepResp = send("DELETE", base + "/api/v1/participants/w-evict?purgeProfile=false", null, null);
        assertEquals(200, evictKeepResp.statusCode());
        JsonNode evictKeep = JSON.readTree(evictKeepResp.body());
        assertTrue(evictKeep.path("deleted").asBoolean());
        assertEquals("w-evict", evictKeep.path("participantId").asText());
        assertFalse(evictKeep.path("purgedProfile").asBoolean());
        assertEquals(1, evictKeep.path("releasedTaskIds").size());
        assertEquals(activeTaskId, evictKeep.path("releasedTaskIds").get(0).asText());
        assertTrue(evictKeep.path("removedEdgeCount").asInt() >= 1);

        // Participant gone (404), active task reset to READY with empty assignees/responses
        assertEquals(404, send("GET", base + "/api/v1/participants/w-evict", null, null).statusCode());
        JsonNode releasedTask = JSON.readTree(send("GET", base + "/api/v1/tasks/" + activeTaskId, null, null).body());
        assertEquals("READY", releasedTask.path("status").asText());
        assertEquals(0, releasedTask.path("assignedParticipantIds").size());
        assertEquals(0, releasedTask.path("assignmentResponses").size());

        // Trajectory cleared
        JsonNode allTraj = JSON.readTree(send("GET", base + "/api/v1/trajectories", null, null).body());
        assertEquals(0, allTraj.path("totalParticipantsWithTrajectories").asInt());

        // Historical settled submissions & payout batch remain intact
        JsonNode settledTask = JSON.readTree(send("GET", base + "/api/v1/tasks/" + settledTaskId, null, null).body());
        assertTrue(settledTask.path("settled").asBoolean());
        assertEquals(1, settledTask.path("submissions").size());
        JsonNode batchAfter = JSON.readTree(send("GET", base + "/api/v1/payout-batches/" + batchId, null, null).body());
        assertEquals(1, batchAfter.path("items").size());
        assertEquals("w-evict", batchAfter.path("items").get(0).path("participantId").asText());

        // Persistent worker profile preserved when purgeProfile=false
        JsonNode profilesBeforePurge = JSON.readTree(send("GET", base + "/api/v1/worker-profiles", null, null).body());
        assertTrue(hasProfile(profilesBeforePurge, "w-evict"));

        // SSE event PARTICIPANT_DELETED emitted with participantId in data
        JsonNode recentEvents = JSON.readTree(send("GET", base + "/api/v1/system/snapshot", null, null).body())
                .path("recentEvents");
        boolean sawDeletedEvent = false;
        for (JsonNode ev : recentEvents) {
            if ("PARTICIPANT_DELETED".equals(ev.path("type").asText())
                    && "w-evict".equals(ev.path("data").path("participantId").asText())) {
                sawDeletedEvent = true;
                break;
            }
        }
        assertTrue(sawDeletedEvent, "Expected PARTICIPANT_DELETED SSE event with participantId in data");

        // 5. Re-register w-evict and evict with purgeProfile=true -> persistent worker profile removed
        assertEquals(201, send("POST", base + "/api/v1/participants", null,
                "{\"id\":\"w-evict\",\"name\":\"林测试\",\"kind\":\"HUMAN\",\"x\":50,\"y\":50}").statusCode());
        HttpResponse<String> evictPurgeResp = send("DELETE", base + "/api/v1/participants/w-evict?purgeProfile=true", null, null);
        assertEquals(200, evictPurgeResp.statusCode());
        JsonNode evictPurge = JSON.readTree(evictPurgeResp.body());
        assertTrue(evictPurge.path("deleted").asBoolean());
        assertTrue(evictPurge.path("purgedProfile").asBoolean());

        JsonNode profilesAfterPurge = JSON.readTree(send("GET", base + "/api/v1/worker-profiles", null, null).body());
        assertFalse(hasProfile(profilesAfterPurge, "w-evict"));

        // Deleting missing participant returns 404
        assertEquals(404, send("DELETE", base + "/api/v1/participants/w-does-not-exist", null, null).statusCode());
    }

    @Test
    void test02OnlineTaskEditingSettled409GuardAndBatchTaskActions(@TempDir Path tempDir) throws Exception {
        int port = bootServer(tempDir, false);
        String base = "http://127.0.0.1:" + port;

        // 1. Register worker & create 3 active tasks
        assertEquals(201, send("POST", base + "/api/v1/participants", null,
                "{\"id\":\"w-batch\",\"name\":\"Batch Worker\",\"kind\":\"HUMAN\",\"latitude\":34.0320,\"longitude\":108.7650,\"skills\":[\"photo\",\"gps\",\"noise\"]}")
                .statusCode());

        String t1 = JSON.readTree(send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"Original Title\",\"description\":\"Old desc\",\"latitude\":34.0320,\"longitude\":108.7650,\"rewardPool\":40.0,\"minSubmissions\":1,\"verificationMode\":\"MANUAL_REVIEW\"}")
                .body()).path("id").asText();
        String t2 = JSON.readTree(send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"Second Task\",\"latitude\":34.0322,\"longitude\":108.7652,\"rewardPool\":30.0,\"verificationMode\":\"MANUAL_REVIEW\"}")
                .body()).path("id").asText();
        String t3 = JSON.readTree(send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"To Be Settled\",\"latitude\":34.0323,\"longitude\":108.7653,\"rewardPool\":50.0,\"verificationMode\":\"MANUAL_REVIEW\"}")
                .body()).path("id").asText();

        // 2. Online edit t1 via PUT /api/v1/tasks/{id}
        String editPayload = "{"
                + "\"title\":\"Updated Campus Audit\","
                + "\"description\":\"Refined instructions\","
                + "\"rewardPool\":88.5,"
                + "\"geofenceMeters\":180.0,"
                + "\"minSubmissions\":3,"
                + "\"slaMinutes\":45,"
                + "\"openForClaim\":false,"
                + "\"requireWatermark\":true,"
                + "\"requireSecondReview\":true,"
                + "\"verificationMode\":\"AUTO_RULE\","
                + "\"minWorkerTier\":\"TRAINEE\","
                + "\"requiredSkills\":[\"photo\",\"noise\"],"
                + "\"annotationLabels\":[\"Crack\",\"Sign\"],"
                + "\"latitude\":34.0330,"
                + "\"longitude\":108.7660"
                + "}";
        HttpResponse<String> editResp = send("PUT", base + "/api/v1/tasks/" + t1, null, editPayload);
        assertEquals(200, editResp.statusCode());
        JsonNode edited = JSON.readTree(editResp.body());
        assertEquals("Updated Campus Audit", edited.path("title").asText());
        assertEquals("Refined instructions", edited.path("description").asText());
        assertEquals(88.5, edited.path("rewardPool").asDouble(), 1e-6);
        assertEquals(180.0, edited.path("geofenceMeters").asDouble(), 1e-6);
        assertEquals(3, edited.path("minSubmissions").asInt());
        assertEquals(45, edited.path("slaMinutes").asInt());
        assertTrue(edited.path("expiresAt").asLong() > System.currentTimeMillis());
        assertFalse(edited.path("openForClaim").asBoolean());
        assertTrue(edited.path("requireWatermark").asBoolean());
        assertTrue(edited.path("requireSecondReview").asBoolean());
        assertEquals("AUTO_RULE", edited.path("verificationMode").asText());
        assertEquals(2, edited.path("requiredSkills").size());
        assertEquals(2, edited.path("annotationLabels").size());
        assertEquals(34.0330, edited.path("latitude").asDouble(), 1e-5);
        assertEquals(108.7660, edited.path("longitude").asDouble(), 1e-5);

        // Verify TASK_UPDATED SSE event emitted
        JsonNode events = JSON.readTree(send("GET", base + "/api/v1/system/snapshot", null, null).body())
                .path("recentEvents");
        boolean sawTaskUpdated = false;
        for (JsonNode ev : events) {
            if ("TASK_UPDATED".equals(ev.path("type").asText())
                    && t1.equals(ev.path("data").path("taskId").asText())) {
                sawTaskUpdated = true;
                break;
            }
        }
        assertTrue(sawTaskUpdated, "Expected TASK_UPDATED SSE event");

        // 3. Settle t3 and confirm PUT /api/v1/tasks/{t3} is rejected with HTTP 409 Conflict
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + t3 + "/settle", null,
                "{\"distributeRewards\":false}").statusCode());
        assertEquals(409, send("PUT", base + "/api/v1/tasks/" + t3, null,
                "{\"title\":\"Illegal Edit On Settled\"}").statusCode());

        // 4. Batch DISPATCH across [t1, t2, "T-MISSING"] -> 2 succeeded, 1 failed gracefully
        HttpResponse<String> batchDispatchResp = send("POST", base + "/api/v1/tasks/batch", null,
                "{\"action\":\"DISPATCH\",\"taskIds\":[\"" + t1 + "\",\"" + t2 + "\",\"T-MISSING\"],\"algorithm\":\"DefaultAlgo\"}");
        assertEquals(200, batchDispatchResp.statusCode());
        JsonNode batchDispatch = JSON.readTree(batchDispatchResp.body());
        assertEquals("DISPATCH", batchDispatch.path("action").asText());
        assertEquals(3, batchDispatch.path("requestedCount").asInt());
        assertEquals(2, batchDispatch.path("succeededCount").asInt());
        assertEquals(1, batchDispatch.path("failedTaskIds").size());
        assertEquals("T-MISSING", batchDispatch.path("failedTaskIds").get(0).asText());

        // 5. Batch CLOSE across [t2, "T-MISSING"] -> 1 succeeded, 1 failed; t2 status becomes CLOSED
        HttpResponse<String> batchCloseResp = send("POST", base + "/api/v1/tasks/batch", null,
                "{\"action\":\"CLOSE\",\"taskIds\":[\"" + t2 + "\",\"T-MISSING\"],\"closeReason\":\"Completed patrol window\"}");
        assertEquals(200, batchCloseResp.statusCode());
        JsonNode batchClose = JSON.readTree(batchCloseResp.body());
        assertEquals(1, batchClose.path("succeededCount").asInt());
        assertEquals(1, batchClose.path("failedTaskIds").size());
        assertEquals("CLOSED", JSON.readTree(send("GET", base + "/api/v1/tasks/" + t2, null, null).body())
                .path("status").asText());

        // 6. Batch DELETE across [t1, t2, "T-MISSING"] -> 2 succeeded, 1 failed; deleted tasks return 404
        HttpResponse<String> batchDeleteResp = send("POST", base + "/api/v1/tasks/batch", null,
                "{\"action\":\"DELETE\",\"taskIds\":[\"" + t1 + "\",\"" + t2 + "\",\"T-MISSING\"]}");
        assertEquals(200, batchDeleteResp.statusCode());
        JsonNode batchDelete = JSON.readTree(batchDeleteResp.body());
        assertEquals("DELETE", batchDelete.path("action").asText());
        assertEquals(2, batchDelete.path("succeededCount").asInt());
        assertEquals(1, batchDelete.path("failedTaskIds").size());
        assertEquals(404, send("GET", base + "/api/v1/tasks/" + t1, null, null).statusCode());
        assertEquals(404, send("GET", base + "/api/v1/tasks/" + t2, null, null).statusCode());
    }

    @Test
    void test03RuntimeRbacToggleLockoutPreventionOpenModeUserAnd403Enforcement(@TempDir Path tempDir)
            throws Exception {
        int port = bootServer(tempDir, false);
        String base = "http://127.0.0.1:" + port;

        // 1. Attempting to enable RBAC before any active ADMIN exists -> HTTP 400 lockout prevention
        HttpResponse<String> lockoutResp = send("PUT", base + "/api/v1/auth/settings", null,
                "{\"enabled\":true}");
        assertEquals(400, lockoutResp.statusCode());
        assertTrue(lockoutResp.body().contains("请先创建至少 1 个管理员账号后再开启权限认证"));

        // 2. Bootstrap ADMIN while still in open mode
        JsonNode adminBoot = JSON.readTree(send("POST", base + "/api/v1/auth/bootstrap", null,
                "{\"username\":\"admin\",\"password\":\"AdminPass123\",\"displayName\":\"超级管理员\"}").body());
        String adminToken = adminBoot.path("token").asText();
        Map<String, String> adminHeaders = bearer(adminToken);

        // 3. GET /api/v1/auth/status in open mode WITH Bearer JWT MUST return user with role=ADMIN!
        HttpResponse<String> openStatusResp = send("GET", base + "/api/v1/auth/status", adminHeaders, null);
        assertEquals(200, openStatusResp.statusCode());
        JsonNode openStatus = JSON.readTree(openStatusResp.body());
        assertFalse(openStatus.path("enabled").asBoolean());
        assertTrue(openStatus.path("authenticated").asBoolean());
        assertEquals("ADMIN", openStatus.path("user").path("role").asText());
        assertEquals("admin", openStatus.path("user").path("username").asText());

        // Create REVIEWER & WORKER accounts plus a task & participant to test 403 guards
        assertEquals(201, send("POST", base + "/api/v1/auth/users", adminHeaders,
                "{\"username\":\"rev1\",\"password\":\"Reviewer123\",\"role\":\"REVIEWER\"}").statusCode());
        String reviewerToken = JSON.readTree(send("POST", base + "/api/v1/auth/login", null,
                "{\"username\":\"rev1\",\"password\":\"Reviewer123\"}").body()).path("token").asText();
        Map<String, String> reviewerHeaders = bearer(reviewerToken);

        JsonNode workerReg = JSON.readTree(send("POST", base + "/api/v1/auth/register-worker", null,
                "{\"username\":\"worker1\",\"password\":\"WorkerPass1\",\"displayName\":\"外业员1\"}").body());
        Map<String, String> workerHeaders = bearer(workerReg.path("token").asText());
        String workerPid = workerReg.path("user").path("boundParticipantId").asText();

        String taskId = JSON.readTree(send("POST", base + "/api/v1/tasks", adminHeaders,
                "{\"title\":\"RBAC Target Task\",\"x\":50,\"y\":50}").body()).path("id").asText();

        // 4. Enable RBAC at runtime via PUT /api/v1/auth/settings
        HttpResponse<String> enableResp = send("PUT", base + "/api/v1/auth/settings", adminHeaders,
                "{\"enabled\":true,\"workerInviteCode\":\"NWPU-2026\"}");
        assertEquals(200, enableResp.statusCode());
        JsonNode enabledStatus = JSON.readTree(enableResp.body());
        assertTrue(enabledStatus.path("enabled").asBoolean());
        assertTrue(enabledStatus.path("authenticated").asBoolean());
        assertEquals("ADMIN", enabledStatus.path("user").path("role").asText());

        // Health reflects authEnabled=true & unauthenticated route is now 401
        JsonNode healthAfterEnable = JSON.readTree(send("GET", base + "/api/v1/system/health", null, null).body());
        assertTrue(healthAfterEnable.path("authEnabled").asBoolean());
        assertEquals(401, send("GET", base + "/api/v1/tasks", null, null).statusCode());

        // Verify workerInviteCode took effect (wrong invite code -> 403)
        assertEquals(403, send("POST", base + "/api/v1/auth/register-worker", null,
                "{\"username\":\"worker2\",\"password\":\"WorkerPass2\",\"inviteCode\":\"WRONG\"}").statusCode());

        // 5. Enforce 403 for REVIEWER & WORKER on all v1.8.2 ADMIN-only routes
        for (Map<String, String> nonAdmin : java.util.Arrays.asList(reviewerHeaders, workerHeaders)) {
            assertEquals(403, send("DELETE", base + "/api/v1/participants/" + workerPid, nonAdmin, null).statusCode());
            assertEquals(403, send("PUT", base + "/api/v1/tasks/" + taskId, nonAdmin, "{\"title\":\"Hack\"}").statusCode());
            assertEquals(403, send("POST", base + "/api/v1/tasks/batch", nonAdmin,
                    "{\"action\":\"CLOSE\",\"taskIds\":[\"" + taskId + "\"]}").statusCode());
            assertEquals(403, send("PUT", base + "/api/v1/auth/settings", nonAdmin, "{\"enabled\":false}").statusCode());
            assertEquals(403, send("POST", base + "/api/v1/demo/seed", nonAdmin, "{}").statusCode());
            assertEquals(403, send("POST", base + "/api/v1/demo/clear", nonAdmin, "{\"clearAll\":true}").statusCode());
        }

        // Verify AUTH_SETTINGS_UPDATED SSE event was broadcast
        JsonNode events = JSON.readTree(send("GET", base + "/api/v1/system/snapshot", adminHeaders, null).body())
                .path("recentEvents");
        boolean sawAuthEvent = false;
        for (JsonNode ev : events) {
            if ("AUTH_SETTINGS_UPDATED".equals(ev.path("type").asText())
                    && ev.path("data").path("enabled").asBoolean()) {
                sawAuthEvent = true;
                break;
            }
        }
        assertTrue(sawAuthEvent, "Expected AUTH_SETTINGS_UPDATED SSE event");

        // 6. ADMIN can toggle RBAC back off cleanly
        HttpResponse<String> disableResp = send("PUT", base + "/api/v1/auth/settings", adminHeaders,
                "{\"enabled\":false}");
        assertEquals(200, disableResp.statusCode());
        assertFalse(JSON.readTree(disableResp.body()).path("enabled").asBoolean());
        assertEquals(200, send("GET", base + "/api/v1/tasks", null, null).statusCode());
    }

    @Test
    void test04DemoSceneSeederSelectiveAndFullClearAndOpenApiSpec(@TempDir Path tempDir) throws Exception {
        int port = bootServer(tempDir, false);
        String base = "http://127.0.0.1:" + port;

        // 1. Verify OpenAPI 3.0.3 documents all new v1.8.2 endpoints
        JsonNode openApi = JSON.readTree(send("GET", base + "/api/v1/openapi.json", null, null).body());
        assertEquals("1.8.3", openApi.path("info").path("version").asText());
        assertTrue(openApi.path("paths").path("/api/v1/participants/{id}").has("delete"));
        assertTrue(openApi.path("paths").path("/api/v1/tasks/{taskId}").has("put"));
        assertTrue(openApi.path("paths").path("/api/v1/tasks/batch").has("post"));
        assertTrue(openApi.path("paths").path("/api/v1/auth/settings").has("put"));
        assertTrue(openApi.path("paths").path("/api/v1/demo/seed").has("post"));
        assertTrue(openApi.path("paths").path("/api/v1/demo/clear").has("post"));

        // 2. Seed NWPU Chang'an Campus demo scene
        HttpResponse<String> seedResp = send("POST", base + "/api/v1/demo/seed", null, "{}");
        assertEquals(200, seedResp.statusCode());
        JsonNode seedJson = JSON.readTree(seedResp.body());
        assertEquals(2, seedJson.path("workerCount").asInt());
        assertEquals(2, seedJson.path("taskCount").asInt());
        assertEquals(1, seedJson.path("submissionCount").asInt());

        JsonNode snapshot = seedJson.path("snapshot");
        assertEquals(2, snapshot.path("participants").size());
        assertEquals(2, snapshot.path("tasks").size());

        boolean sawLin = false;
        boolean sawZhang = false;
        for (JsonNode p : snapshot.path("participants")) {
            if ("林小航".equals(p.path("name").asText())) {
                sawLin = true;
            } else if ("张星宇".equals(p.path("name").asText())) {
                sawZhang = true;
            }
        }
        assertTrue(sawLin && sawZhang, "Expected demo workers 林小航 and 张星宇");

        JsonNode libraryTask = null;
        JsonNode bikeTask = null;
        for (JsonNode t : snapshot.path("tasks")) {
            if ("长安校区图书馆南门积水与指示牌核查".equals(t.path("title").asText())) {
                libraryTask = t;
            } else if ("启真湖畔共享单车规范停放巡查".equals(t.path("title").asText())) {
                bikeTask = t;
            }
        }
        assertNotNull(libraryTask, "Expected library puddle inspection task");
        assertNotNull(bikeTask, "Expected Qizhen Lake bike patrol task");
        assertTrue(libraryTask.path("requireSecondReview").asBoolean());
        assertTrue(libraryTask.path("annotationLabels").size() >= 2);
        assertTrue(bikeTask.path("openForClaim").asBoolean());

        // Verify 1 submission with 2 normalized 2D bboxes & valid downloadable PNG
        assertEquals(1, libraryTask.path("submissions").size());
        JsonNode sub = libraryTask.path("submissions").get(0);
        assertEquals(2, sub.path("annotations").size());
        assertEquals("积水区域", sub.path("annotations").get(0).path("label").asText());
        assertEquals("校园路牌", sub.path("annotations").get(1).path("label").asText());

        String mediaId = sub.path("mediaId").asText();
        assertFalse(mediaId.isEmpty());
        HttpResponse<byte[]> pngResp = sendBytes("GET", base + "/api/v1/media/" + mediaId);
        assertEquals(200, pngResp.statusCode());
        byte[] pngBytes = pngResp.body();
        assertTrue(pngBytes.length > 100);
        assertEquals((byte) 0x89, pngBytes[0]);
        assertEquals((byte) 0x50, pngBytes[1]);
        assertEquals((byte) 0x4E, pngBytes[2]);
        assertEquals((byte) 0x47, pngBytes[3]);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(pngBytes));
        assertNotNull(decoded, "Generated campus demo PNG must be decodable by ImageIO");
        assertEquals(640, decoded.getWidth());
        assertEquals(400, decoded.getHeight());

        // 3. Spawn 2 virtual workers and clear virtual-only -> removes 2 virtual, keeps 2 human + 2 tasks
        assertEquals(200, send("POST", base + "/api/v1/hybrid/spawn", null, "{\"count\":2,\"seed\":7}").statusCode());
        HttpResponse<String> clearVirtualResp = send("POST", base + "/api/v1/demo/clear", null,
                "{\"clearVirtualOnly\":true}");
        assertEquals(200, clearVirtualResp.statusCode());
        JsonNode clearVirtual = JSON.readTree(clearVirtualResp.body());
        assertEquals(2, clearVirtual.path("removedParticipants").asInt());
        assertEquals(0, clearVirtual.path("removedTasks").asInt());
        assertEquals(2, clearVirtual.path("snapshot").path("participants").size());
        assertEquals(2, clearVirtual.path("snapshot").path("tasks").size());

        // 4. Full clear -> removes remaining 2 human workers & 2 tasks
        HttpResponse<String> clearAllResp = send("POST", base + "/api/v1/demo/clear", null,
                "{\"clearAll\":true}");
        assertEquals(200, clearAllResp.statusCode());
        JsonNode clearAll = JSON.readTree(clearAllResp.body());
        assertEquals(2, clearAll.path("removedParticipants").asInt());
        assertEquals(2, clearAll.path("removedTasks").asInt());
        assertEquals(0, clearAll.path("snapshot").path("participants").size());
        assertEquals(0, clearAll.path("snapshot").path("tasks").size());
    }

    private static boolean hasProfile(JsonNode profilesArray, String participantId) {
        if (profilesArray == null || !profilesArray.isArray()) {
            return false;
        }
        for (JsonNode p : profilesArray) {
            if (participantId.equals(p.path("participantId").asText())) {
                return true;
            }
        }
        return false;
    }

    private int bootServer(Path storageDir, boolean authEnabled) {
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
        args.add("--crowdos.auth.passcode=TEST-PASS-V182");
        args.add("--crowdos.auth.jwt-secret=crowdos-v182-test-jwt-secret-key-2026");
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

    private Map<String, String> bearer(String token) {
        return Collections.singletonMap("Authorization", "Bearer " + token);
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

    private HttpResponse<byte[]> sendBytes(String method, String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofByteArray());
    }
}
