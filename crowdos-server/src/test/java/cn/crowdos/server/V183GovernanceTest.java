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
import cn.crowdos.server.service.AutoSandboxService;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Full-stack Spring Boot HTTP integration tests for CrowdOS v1.8.3 Milestone 15 governance:
 * <ol>
 *   <li>Bilateral {@code MEMBER} RBAC, {@code TaskOwnershipGuard} (MEMBER A vs malicious MEMBER C -> 403
 *       {@code FORBIDDEN_NOT_OWNER}), and anti-self-claim guard (400 {@code SELF_CLAIM_FORBIDDEN});</li>
 *   <li>Submission-protected soft-delete (409 {@code TASK_HAS_SUBMISSIONS}) + ADMIN {@code ?force=true}
 *       -> Recycle Bin ({@code GET /api/v1/tasks/trash}) -> H2 restart durability -> {@code restore}
 *       ({@code TASK_RESTORED} SSE) -> ADMIN-only physical {@code purge};</li>
 *   <li>Global {@code AuditLog} recording, filtering, UTF-8 BOM CSV export, and zero-secret leakage;</li>
 *   <li>Public demo Auto-Sandbox workspace isolation, scheduled TTL cleanup, {@code lock-auth-settings}
 *       403 ({@code AUTH_SETTINGS_LOCKED}), and OpenAPI 3.0.3 {@code 1.8.3} parity.</li>
 * </ol>
 */
class V183GovernanceTest {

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
    void test01BilateralMemberOwnershipAntiSelfClaimAndAdminOnlyBoundaries(@TempDir Path tempDir)
            throws Exception {
        int port = bootServer(tempDir, true, false, false, 24);
        String base = "http://127.0.0.1:" + port;

        // 1. Bootstrap ADMIN and enable bilateral mode (allowMemberSelfPublish=true)
        String adminToken = JSON.readTree(send("POST", base + "/api/v1/auth/bootstrap", null,
                "{\"username\":\"admin\",\"password\":\"AdminPass123\",\"displayName\":\"超级管理员\"}").body())
                .path("token").asText();
        Map<String, String> adminHeaders = bearer(adminToken);

        HttpResponse<String> settingsResp = send("PUT", base + "/api/v1/auth/settings", adminHeaders,
                "{\"enabled\":true,\"allowMemberSelfPublish\":true}");
        assertEquals(200, settingsResp.statusCode());
        JsonNode settingsJson = JSON.readTree(settingsResp.body());
        assertTrue(settingsJson.path("allowMemberSelfPublish").asBoolean());

        // 2. Register MEMBER A & malicious MEMBER C via self-registration
        HttpResponse<String> regA = send("POST", base + "/api/v1/auth/register-worker", null,
                "{\"username\":\"memberA\",\"password\":\"MemberPassA1\",\"displayName\":\"成员甲\"}");
        assertEquals(201, regA.statusCode());
        JsonNode jsonA = JSON.readTree(regA.body());
        assertEquals("MEMBER", jsonA.path("user").path("role").asText());
        String memberAUserId = jsonA.path("user").path("userId").asText();
        String memberAPid = jsonA.path("user").path("boundParticipantId").asText();
        Map<String, String> headersA = bearer(jsonA.path("token").asText());

        HttpResponse<String> regC = send("POST", base + "/api/v1/auth/register-worker", null,
                "{\"username\":\"memberC\",\"password\":\"MemberPassC1\",\"displayName\":\"恶意成员丙\"}");
        assertEquals(201, regC.statusCode());
        JsonNode jsonC = JSON.readTree(regC.body());
        assertEquals("MEMBER", jsonC.path("user").path("role").asText());
        String memberCPid = jsonC.path("user").path("boundParticipantId").asText();
        Map<String, String> headersC = bearer(jsonC.path("token").asText());

        // 3. MEMBER A publishes a task -> creatorUserId & creatorDisplayName stamped automatically
        HttpResponse<String> createResp = send("POST", base + "/api/v1/tasks", headersA,
                "{\"title\":\"图书馆噪声实测\",\"latitude\":34.0321,\"longitude\":108.7651,\"rewardPool\":40.0,\"openForClaim\":true,\"verificationMode\":\"MANUAL_REVIEW\"}");
        assertEquals(201, createResp.statusCode());
        JsonNode taskA = JSON.readTree(createResp.body());
        String taskAId = taskA.path("id").asText();
        assertEquals(memberAUserId, taskA.path("creatorUserId").asText());
        assertEquals("成员甲", taskA.path("creatorDisplayName").asText());

        // 4. Malicious MEMBER C cannot edit, delete, close, dispatch, batch-close, or settle MEMBER A's task (403 FORBIDDEN_NOT_OWNER)
        HttpResponse<String> hackPut = send("PUT", base + "/api/v1/tasks/" + taskAId, headersC,
                "{\"title\":\"Hacked Title\"}");
        assertEquals(403, hackPut.statusCode());
        assertEquals("FORBIDDEN_NOT_OWNER", JSON.readTree(hackPut.body()).path("code").asText());

        HttpResponse<String> hackDel = send("DELETE", base + "/api/v1/tasks/" + taskAId, headersC, null);
        assertEquals(403, hackDel.statusCode());
        assertEquals("FORBIDDEN_NOT_OWNER", JSON.readTree(hackDel.body()).path("code").asText());

        HttpResponse<String> hackClose = send("POST", base + "/api/v1/tasks/" + taskAId + "/close", headersC, "{}");
        assertEquals(403, hackClose.statusCode());
        assertEquals("FORBIDDEN_NOT_OWNER", JSON.readTree(hackClose.body()).path("code").asText());

        HttpResponse<String> hackDispatch = send("POST", base + "/api/v1/tasks/dispatch", headersC,
                "{\"taskIds\":[\"" + taskAId + "\"]}");
        assertEquals(403, hackDispatch.statusCode());
        assertEquals("FORBIDDEN_NOT_OWNER", JSON.readTree(hackDispatch.body()).path("code").asText());

        HttpResponse<String> hackBatch = send("POST", base + "/api/v1/tasks/batch", headersC,
                "{\"action\":\"DELETE\",\"taskIds\":[\"" + taskAId + "\"]}");
        assertEquals(403, hackBatch.statusCode());
        assertEquals("FORBIDDEN_NOT_OWNER", JSON.readTree(hackBatch.body()).path("code").asText());

        // 5. MEMBER C cannot touch ADMIN-only routes (evict, auth settings, audit logs, purge, payout batches)
        assertEquals(403, send("DELETE", base + "/api/v1/participants/" + memberAPid, headersC, null).statusCode());
        assertEquals(403, send("PUT", base + "/api/v1/auth/settings", headersC, "{\"enabled\":false}").statusCode());
        assertEquals(403, send("GET", base + "/api/v1/audit-logs", headersC, null).statusCode());
        assertEquals(403, send("GET", base + "/api/v1/audit-logs/export.csv", headersC, null).statusCode());
        assertEquals(403, send("DELETE", base + "/api/v1/tasks/" + taskAId + "/purge", headersC, null).statusCode());
        assertEquals(403, send("POST", base + "/api/v1/payout-batches", headersC, "{}").statusCode());

        // 6. Anti-self-claim: MEMBER A cannot claim their own task -> HTTP 400 SELF_CLAIM_FORBIDDEN
        HttpResponse<String> selfClaim = send("POST", base + "/api/v1/tasks/" + taskAId + "/claim", headersA,
                "{\"participantId\":\"" + memberAPid + "\"}");
        assertEquals(400, selfClaim.statusCode());
        assertEquals("SELF_CLAIM_FORBIDDEN", JSON.readTree(selfClaim.body()).path("code").asText());

        // 7. MEMBER C CAN claim MEMBER A's task, submit data, and MEMBER A (owner) can edit & review it
        assertEquals(200, send("PUT", base + "/api/v1/tasks/" + taskAId, headersA,
                "{\"title\":\"图书馆噪声实测（已更新）\"}").statusCode());
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskAId + "/claim", headersC,
                "{\"participantId\":\"" + memberCPid + "\"}").statusCode());

        HttpResponse<String> subResp = send("POST", base + "/api/v1/tasks/" + taskAId + "/submissions", headersC,
                "{\"participantId\":\"" + memberCPid + "\",\"categoryValue\":\"52dB\",\"payload\":\"Quiet floor\"}");
        assertEquals(201, subResp.statusCode());
        String subId = JSON.readTree(subResp.body()).path("submission").path("submissionId").asText();

        // MEMBER C cannot review MEMBER A's task -> 403; MEMBER A CAN review their own task -> 200
        assertEquals(403, send("POST", base + "/api/v1/tasks/" + taskAId + "/submissions/" + subId + "/review",
                headersC, "{\"decision\":\"APPROVE\"}").statusCode());
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskAId + "/submissions/" + subId + "/review",
                headersA, "{\"decision\":\"APPROVE\",\"reason\":\"Data verified\"}").statusCode());
    }

    @Test
    void test02SoftDeleteSubmissionProtectionRecycleBinRestorePurgeAndH2Restart(@TempDir Path tempDir)
            throws Exception {
        int port1 = bootServer(tempDir, true, false, false, 24);
        String base1 = "http://127.0.0.1:" + port1;

        String adminToken = JSON.readTree(send("POST", base1 + "/api/v1/auth/bootstrap", null,
                "{\"username\":\"admin\",\"password\":\"AdminPass123\"}").body()).path("token").asText();
        Map<String, String> adminHeaders = bearer(adminToken);

        assertEquals(200, send("PUT", base1 + "/api/v1/auth/settings", adminHeaders,
                "{\"enabled\":true,\"allowMemberSelfPublish\":true}").statusCode());

        JsonNode jsonA = JSON.readTree(send("POST", base1 + "/api/v1/auth/register-worker", null,
                "{\"username\":\"ownerA\",\"password\":\"OwnerPass123\",\"displayName\":\"发布者A\"}").body());
        Map<String, String> headersA = bearer(jsonA.path("token").asText());

        JsonNode jsonC = JSON.readTree(send("POST", base1 + "/api/v1/auth/register-worker", null,
                "{\"username\":\"workerC\",\"password\":\"WorkerPass123\",\"displayName\":\"接单者C\"}").body());
        Map<String, String> headersC = bearer(jsonC.path("token").asText());
        String pidC = jsonC.path("user").path("boundParticipantId").asText();

        // Create two tasks owned by ownerA: taskWithSub (has submission) & taskEmpty (no submission)
        String taskWithSubId = JSON.readTree(send("POST", base1 + "/api/v1/tasks", headersA,
                "{\"title\":\"有提交的受保护任务\",\"x\":40,\"y\":40,\"verificationMode\":\"MANUAL_REVIEW\"}").body())
                .path("id").asText();
        String taskEmptyId = JSON.readTree(send("POST", base1 + "/api/v1/tasks", headersA,
                "{\"title\":\"空白草稿任务\",\"x\":55,\"y\":55,\"verificationMode\":\"MANUAL_REVIEW\"}").body())
                .path("id").asText();

        assertEquals(201, send("POST", base1 + "/api/v1/tasks/" + taskWithSubId + "/submissions", headersC,
                "{\"participantId\":\"" + pidC + "\",\"categoryValue\":\"CLEAN\"}").statusCode());

        // 1. Default DELETE on taskWithSub -> 409 TASK_HAS_SUBMISSIONS (for both ownerA and ADMIN without force=true)
        HttpResponse<String> delProtectedOwner = send("DELETE", base1 + "/api/v1/tasks/" + taskWithSubId, headersA, null);
        assertEquals(409, delProtectedOwner.statusCode());
        assertEquals("TASK_HAS_SUBMISSIONS", JSON.readTree(delProtectedOwner.body()).path("code").asText());

        HttpResponse<String> delProtectedAdmin = send("DELETE", base1 + "/api/v1/tasks/" + taskWithSubId, adminHeaders, null);
        assertEquals(409, delProtectedAdmin.statusCode());
        assertEquals("TASK_HAS_SUBMISSIONS", JSON.readTree(delProtectedAdmin.body()).path("code").asText());

        // 2. Non-ADMIN passing ?force=true -> 403 ADMIN_REQUIRED
        HttpResponse<String> forceByMember = send("DELETE",
                base1 + "/api/v1/tasks/" + taskWithSubId + "?force=true", headersA, null);
        assertEquals(403, forceByMember.statusCode());
        assertEquals("ADMIN_REQUIRED", JSON.readTree(forceByMember.body()).path("code").asText());

        // 3. ownerA soft-deletes taskEmpty -> 200; hidden from active list/get, visible in ownerA & ADMIN trash, NOT workerC trash
        HttpResponse<String> softDelEmpty = send("DELETE",
                base1 + "/api/v1/tasks/" + taskEmptyId + "?reason=Draft+canceled", headersA, null);
        assertEquals(200, softDelEmpty.statusCode());
        JsonNode softDelEmptyJson = JSON.readTree(softDelEmpty.body());
        assertTrue(softDelEmptyJson.path("deleted").asBoolean());
        assertTrue(softDelEmptyJson.path("softDeleted").asBoolean());
        assertTrue(softDelEmptyJson.path("deletedAt").asLong() > 0L);
        assertEquals("ownerA", softDelEmptyJson.path("deletedBy").asText());

        assertEquals(404, send("GET", base1 + "/api/v1/tasks/" + taskEmptyId, headersA, null).statusCode());
        assertEquals(1, JSON.readTree(send("GET", base1 + "/api/v1/tasks/trash", headersA, null).body()).size());
        assertEquals(0, JSON.readTree(send("GET", base1 + "/api/v1/tasks/trash", headersC, null).body()).size());

        // workerC cannot restore ownerA's trashed task -> 403
        assertEquals(403, send("POST", base1 + "/api/v1/tasks/" + taskEmptyId + "/restore", headersC, null).statusCode());

        // 4. ADMIN force soft-deletes taskWithSub -> 200
        HttpResponse<String> forceByAdmin = send("DELETE",
                base1 + "/api/v1/tasks/" + taskWithSubId + "?force=true&reason=Duplicate+task", adminHeaders, null);
        assertEquals(200, forceByAdmin.statusCode());
        assertEquals("Duplicate task", JSON.readTree(forceByAdmin.body()).path("deleteReason").asText());
        assertEquals(0, JSON.readTree(send("GET", base1 + "/api/v1/tasks", adminHeaders, null).body()).size());
        assertEquals(2, JSON.readTree(send("GET", base1 + "/api/v1/tasks/trash", adminHeaders, null).body()).size());

        // 5. Real stop + restart on same H2 directory -> Recycle Bin survives 100%
        closeContext();
        Kernel.shutdown();
        int port2 = bootServer(tempDir, true, false, false, 24);
        String base2 = "http://127.0.0.1:" + port2;
        String adminToken2 = JSON.readTree(send("POST", base2 + "/api/v1/auth/login", null,
                "{\"username\":\"admin\",\"password\":\"AdminPass123\"}").body()).path("token").asText();
        Map<String, String> adminHeaders2 = bearer(adminToken2);

        JsonNode trashAfterRestart = JSON.readTree(send("GET", base2 + "/api/v1/tasks/trash", adminHeaders2, null).body());
        assertEquals(2, trashAfterRestart.size(), "Soft-deleted tasks must survive H2 restart");

        // 6. Restore taskWithSub -> active again with submission preserved + TASK_RESTORED SSE event
        HttpResponse<String> restoreResp = send("POST", base2 + "/api/v1/tasks/" + taskWithSubId + "/restore",
                adminHeaders2, null);
        assertEquals(200, restoreResp.statusCode());
        JsonNode restored = JSON.readTree(restoreResp.body());
        assertTrue(restored.path("deletedAt").isNull());
        assertEquals(1, restored.path("submissions").size(), "Submissions must survive soft-delete + restart + restore");

        JsonNode events = JSON.readTree(send("GET", base2 + "/api/v1/system/snapshot", adminHeaders2, null).body())
                .path("recentEvents");
        boolean sawRestored = false;
        for (JsonNode ev : events) {
            if ("TASK_RESTORED".equals(ev.path("type").asText())
                    && taskWithSubId.equals(ev.path("data").path("taskId").asText())) {
                sawRestored = true;
                break;
            }
        }
        assertTrue(sawRestored, "Expected TASK_RESTORED SSE event");

        // 7. Purge taskEmpty (ADMIN only) -> permanently removed from trash
        HttpResponse<String> purgeResp = send("DELETE", base2 + "/api/v1/tasks/" + taskEmptyId + "/purge",
                adminHeaders2, null);
        assertEquals(200, purgeResp.statusCode());
        assertTrue(JSON.readTree(purgeResp.body()).path("purged").asBoolean());
        assertEquals(0, JSON.readTree(send("GET", base2 + "/api/v1/tasks/trash", adminHeaders2, null).body()).size());
    }

    @Test
    void test03GlobalAuditLogsFilteringCsvExportAndZeroSecretLeak(@TempDir Path tempDir) throws Exception {
        int port = bootServer(tempDir, true, false, false, 24);
        String base = "http://127.0.0.1:" + port;

        String adminToken = JSON.readTree(send("POST", base + "/api/v1/auth/bootstrap", null,
                "{\"username\":\"admin\",\"password\":\"SuperSecretPwd99\"}").body()).path("token").asText();
        Map<String, String> adminHeaders = bearer(adminToken);

        // Trigger auditable actions: settings update, user create, role change, task create/edit/delete/restore/purge, evict
        assertEquals(200, send("PUT", base + "/api/v1/auth/settings", adminHeaders,
                "{\"enabled\":true,\"allowMemberSelfPublish\":true,\"workerInviteCode\":\"INVITE-SECRET-99\"}").statusCode());

        JsonNode createdUser = JSON.readTree(send("POST", base + "/api/v1/auth/users", adminHeaders,
                "{\"username\":\"staff1\",\"password\":\"StaffSecret88\",\"role\":\"WORKER\"}").body());
        String staffUserId = createdUser.path("userId").asText();
        String staffPid = createdUser.path("boundParticipantId").asText();

        assertEquals(200, send("PATCH", base + "/api/v1/auth/users/" + staffUserId, adminHeaders,
                "{\"role\":\"MEMBER\"}").statusCode());

        String taskId = JSON.readTree(send("POST", base + "/api/v1/tasks", adminHeaders,
                "{\"title\":\"Audit Target Task\",\"x\":30,\"y\":30}").body()).path("id").asText();
        assertEquals(200, send("PUT", base + "/api/v1/tasks/" + taskId, adminHeaders,
                "{\"title\":\"Audit Target Edited\"}").statusCode());
        assertEquals(200, send("DELETE", base + "/api/v1/tasks/" + taskId, adminHeaders, null).statusCode());
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskId + "/restore", adminHeaders, null).statusCode());
        assertEquals(200, send("DELETE", base + "/api/v1/tasks/" + taskId + "/purge", adminHeaders, null).statusCode());
        assertEquals(200, send("DELETE", base + "/api/v1/participants/" + staffPid, adminHeaders, null).statusCode());

        // Query all audit logs (strictly read-only GET)
        HttpResponse<String> logsResp = send("GET", base + "/api/v1/audit-logs?limit=50", adminHeaders, null);
        assertEquals(200, logsResp.statusCode());
        JsonNode logs = JSON.readTree(logsResp.body());
        List<String> actions = new ArrayList<>();
        for (JsonNode row : logs) {
            actions.add(row.path("action").asText());
        }
        assertTrue(actions.contains("AUTH_SETTINGS_UPDATE"), "Missing AUTH_SETTINGS_UPDATE in " + actions);
        assertTrue(actions.contains("ROLE_CHANGE"), "Missing ROLE_CHANGE in " + actions);
        assertTrue(actions.contains("TASK_CREATE"), "Missing TASK_CREATE in " + actions);
        assertTrue(actions.contains("TASK_EDIT"), "Missing TASK_EDIT in " + actions);
        assertTrue(actions.contains("TASK_DELETE"), "Missing TASK_DELETE in " + actions);
        assertTrue(actions.contains("TASK_RESTORE"), "Missing TASK_RESTORE in " + actions);
        assertTrue(actions.contains("TASK_PURGE"), "Missing TASK_PURGE in " + actions);
        assertTrue(actions.contains("PARTICIPANT_EVICT"), "Missing PARTICIPANT_EVICT in " + actions);

        // Filtered query by action + limit
        JsonNode filtered = JSON.readTree(
                send("GET", base + "/api/v1/audit-logs?action=ROLE_CHANGE&actor=admin&limit=5", adminHeaders, null).body()
        );
        assertEquals(1, filtered.size());
        assertEquals("ROLE_CHANGE", filtered.get(0).path("action").asText());

        // CSV export with UTF-8 BOM & zero secrets
        HttpResponse<byte[]> csvResp = sendBytes("GET", base + "/api/v1/audit-logs/export.csv", adminHeaders);
        assertEquals(200, csvResp.statusCode());
        byte[] csvBytes = csvResp.body();
        assertTrue(csvBytes.length > 30);
        assertEquals((byte) 0xEF, csvBytes[0]);
        assertEquals((byte) 0xBB, csvBytes[1]);
        assertEquals((byte) 0xBF, csvBytes[2]);
        String csvText = new String(csvBytes, StandardCharsets.UTF_8);
        assertTrue(csvText.contains("audit_id,workspace_id,created_at,actor_user_id,actor_username,actor_role,action"));
        assertTrue(csvText.contains("TASK_CREATE"));
        assertTrue(csvText.contains("PARTICIPANT_EVICT"));
        assertFalse(csvText.contains("SuperSecretPwd99"), "Audit CSV must never contain passwords");
        assertFalse(csvText.contains("StaffSecret88"), "Audit CSV must never contain passwords");
        assertFalse(csvText.contains("INVITE-SECRET-99"), "Audit CSV must never contain invite codes");
        assertFalse(csvText.contains(adminToken), "Audit CSV must never contain JWT tokens");
    }

    @Test
    void test04AutoSandboxIsolationTtlCleanupLockAuthSettingsAndOpenApiV183(@TempDir Path tempDir)
            throws Exception {
        int port = bootServer(tempDir, false, true, true, 1);
        String base = "http://127.0.0.1:" + port;

        // 1. Verify OpenAPI 3.0.3 reports 1.8.3 and documents all M15 governance routes
        JsonNode openApi = JSON.readTree(send("GET", base + "/api/v1/openapi.json", null, null).body());
        assertEquals("1.8.3", openApi.path("info").path("version").asText());
        assertTrue(openApi.path("paths").path("/api/v1/tasks/trash").has("get"));
        assertTrue(openApi.path("paths").path("/api/v1/tasks/{taskId}/restore").has("post"));
        assertTrue(openApi.path("paths").path("/api/v1/tasks/{taskId}/purge").has("delete"));
        assertTrue(openApi.path("paths").path("/api/v1/audit-logs").has("get"));
        assertTrue(openApi.path("paths").path("/api/v1/audit-logs/export.csv").has("get"));
        assertTrue(openApi.path("paths").path("/api/v1/demo/sandbox-status").has("get"));
        assertTrue(openApi.path("paths").path("/api/v1/demo/sandbox-session").has("post"));

        // 2. Public sandbox status + auth status reflect autoSandbox=true & lockAuthSettings=true
        JsonNode statusJson = JSON.readTree(send("GET", base + "/api/v1/demo/sandbox-status", null, null).body());
        assertTrue(statusJson.path("autoSandbox").asBoolean());
        assertTrue(statusJson.path("lockAuthSettings").asBoolean());
        assertEquals(1, statusJson.path("sandboxTtlHours").asInt());
        assertFalse(statusJson.path("isGuestWorkspace").asBoolean());

        JsonNode authStatus = JSON.readTree(send("GET", base + "/api/v1/auth/status", null, null).body());
        assertTrue(authStatus.path("lockAuthSettings").asBoolean());
        assertTrue(authStatus.path("autoSandbox").asBoolean());

        // 3. lock-auth-settings=true rejects PUT /api/v1/auth/settings with 403 AUTH_SETTINGS_LOCKED
        HttpResponse<String> lockedResp = send("PUT", base + "/api/v1/auth/settings", null,
                "{\"enabled\":true}");
        assertEquals(403, lockedResp.statusCode());
        assertEquals("AUTH_SETTINGS_LOCKED", JSON.readTree(lockedResp.body()).path("code").asText());

        // 4. Create a baseline task in ws-default, then spin up 2 isolated guest sandboxes
        assertEquals(201, send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"Default Workspace Task\",\"x\":50,\"y\":50}").statusCode());

        JsonNode guest1 = JSON.readTree(send("POST", base + "/api/v1/demo/sandbox-session", null,
                "{\"seedDemo\":true}").body());
        String wsGuest1 = guest1.path("workspaceId").asText();
        assertTrue(wsGuest1.startsWith("ws-guest-"));
        assertTrue(guest1.path("seeded").asBoolean());
        assertTrue(guest1.path("expiresAt").asLong() > guest1.path("createdAt").asLong());

        JsonNode guest2 = JSON.readTree(send("POST", base + "/api/v1/demo/sandbox-session", null,
                "{\"seedDemo\":false}").body());
        String wsGuest2 = guest2.path("workspaceId").asText();
        assertTrue(wsGuest2.startsWith("ws-guest-"));
        assertNotEquals(wsGuest1, wsGuest2);

        // Visitor 1 creates a private task in wsGuest1 -> completely invisible to wsGuest2 and ws-default
        Map<String, String> ws1Headers = workspaceHeader(wsGuest1);
        Map<String, String> ws2Headers = workspaceHeader(wsGuest2);
        assertEquals(201, send("POST", base + "/api/v1/tasks", ws1Headers,
                "{\"title\":\"Guest 1 Private Task\",\"x\":20,\"y\":20}").statusCode());

        JsonNode guest1Tasks = JSON.readTree(send("GET", base + "/api/v1/tasks", ws1Headers, null).body());
        JsonNode guest2Tasks = JSON.readTree(send("GET", base + "/api/v1/tasks", ws2Headers, null).body());
        JsonNode defaultTasks = JSON.readTree(send("GET", base + "/api/v1/tasks", null, null).body());

        assertEquals(3, guest1Tasks.size(), "Guest 1 should see its 2 seeded tasks + 1 private task");
        assertEquals(0, guest2Tasks.size(), "Guest 2 (seedDemo=false) must not see Guest 1 or ws-default tasks");
        assertEquals(1, defaultTasks.size(), "ws-default must remain isolated from guest sandboxes");

        JsonNode guest1Status = JSON.readTree(
                send("GET", base + "/api/v1/demo/sandbox-status", ws1Headers, null).body()
        );
        assertTrue(guest1Status.path("isGuestWorkspace").asBoolean());
        assertEquals(2, guest1Status.path("activeSandboxCount").asInt());
        assertNotNull(guest1Status.path("expiresAt"));

        // 5. TTL cleanup purges expired guest sandboxes and their tasks while preserving ws-default
        AutoSandboxService sandboxService = activeContext.getBean(AutoSandboxService.class);
        int purged = sandboxService.purgeExpiredSandboxes(System.currentTimeMillis() + 2L * 3_600_000L);
        assertEquals(2, purged);

        JsonNode afterCleanupDefault = JSON.readTree(send("GET", base + "/api/v1/tasks", null, null).body());
        assertEquals(1, afterCleanupDefault.size(), "ws-default tasks must survive guest sandbox TTL cleanup");
        JsonNode afterCleanupGuest1 = JSON.readTree(send("GET", base + "/api/v1/tasks", ws1Headers, null).body());
        assertEquals(0, afterCleanupGuest1.size(), "Expired guest sandbox tasks must be purged");
    }

    private int bootServer(
            Path storageDir,
            boolean authEnabled,
            boolean autoSandbox,
            boolean lockAuthSettings,
            int ttlHours) {
        SpringApplication app = new SpringApplication(CrowdOSServerApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        this.activeContext = app.run(
                "--server.port=0",
                "--crowdos.storage-type=H2",
                "--crowdos.storage-dir=" + storageDir.toAbsolutePath().toString(),
                "--crowdos.server.memo-file=" + storageDir.resolve("memo.json").toAbsolutePath().toString(),
                "--crowdos.auth.enabled=" + authEnabled,
                "--crowdos.auth.jwt-secret=crowdos-v183-governance-test-jwt-secret",
                "--crowdos.demo.auto-sandbox=" + autoSandbox,
                "--crowdos.demo.lock-auth-settings=" + lockAuthSettings,
                "--crowdos.demo.sandbox-ttl-hours=" + ttlHours,
                "--crowdos.ops.rate-limit-enabled=false"
        );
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
        Map<String, String> h = new LinkedHashMap<>();
        h.put("Authorization", "Bearer " + token);
        return h;
    }

    private Map<String, String> workspaceHeader(String wsId) {
        Map<String, String> h = new LinkedHashMap<>();
        h.put("X-CrowdOS-Workspace", wsId);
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

    private HttpResponse<byte[]> sendBytes(
            String method, String url, Map<String, String> headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder().uri(URI.create(url));
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                b.header(e.getKey(), e.getValue());
            }
        }
        b.method(method, HttpRequest.BodyPublishers.noBody());
        return http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    }
}
