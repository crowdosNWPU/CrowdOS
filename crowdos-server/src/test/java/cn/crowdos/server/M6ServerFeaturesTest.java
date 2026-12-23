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
import cn.crowdos.server.config.CrowdOSAuthProperties;
import cn.crowdos.server.model.AllTrajectoriesResponse;
import cn.crowdos.server.model.AuthStatusResponse;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.NetworkInfoResponse;
import cn.crowdos.server.model.ParticipantTrajectoryResponse;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.TrajectoryReportResponse;
import cn.crowdos.server.service.H2RuntimeDatabase;
import com.fasterxml.jackson.core.type.TypeReference;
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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end Milestone 6 server feature tests verifying:
 * 1. JSON mode network discovery, multimodal photo upload/validation/download, photo-only task
 *    submission, GPS & simulated trajectory recording, hybrid-step trajectory capture, and OpenAPI 3.0.3;
 * 2. Embedded H2 mode ({@code --crowdos.storage-type=H2}) full stop/restart recovery of tasks,
 *    participants, media BLOBs, and trajectory histories with clean Windows {@code @TempDir} cleanup;
 * 3. Optional field passcode authentication ({@code --crowdos.auth.enabled=true}) via header and
 *    query parameter, exempt endpoints, and auto-generated passcode support.
 */
class M6ServerFeaturesTest {

    // Minimal valid 1x1 PNG binary payload
    private static final byte[] SAMPLE_PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
    );
    private static final byte[] SAMPLE_JPEG_BYTES = new byte[]{
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
            (byte) 0xFF, (byte) 0xD9
    };

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ConfigurableApplicationContext activeContext;

    @BeforeEach
    void beforeEach() {
        Kernel.shutdown();
    }

    @AfterEach
    void afterEach() {
        closeContext();
        Kernel.shutdown();
    }

    private RunningServer bootServer(Path storageDir, Path memoFile, String storageType, String... extraArgs) {
        SpringApplication app = new SpringApplication(CrowdOSServerApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        List<String> args = new ArrayList<>();
        args.add("--server.port=0");
        args.add("--server.address=127.0.0.1");
        args.add("--spring.jmx.enabled=false");
        args.add("--crowdos.storage-type=" + storageType);
        args.add("--crowdos.storage-dir=" + storageDir.toAbsolutePath().toString());
        args.add("--crowdos.server.memo-file=" + memoFile.toAbsolutePath().toString());
        if (extraArgs != null) {
            Collections.addAll(args, extraArgs);
        }
        ConfigurableApplicationContext ctx = app.run(args.toArray(new String[0]));
        this.activeContext = ctx;
        int port = ((ServletWebServerApplicationContext) ctx).getWebServer().getPort();
        return new RunningServer(ctx, port);
    }

    private void closeContext() {
        if (activeContext != null) {
            activeContext.close();
            activeContext = null;
        }
    }

    @Test
    void jsonModeNetworkInfoMediaPhotoSubmissionTrajectoriesAndOpenApiWorkEndToEnd(@TempDir Path tempDir)
            throws Exception {
        Path storageDir = tempDir.resolve("json-state");
        Path memoFile = tempDir.resolve("memo.json");
        RunningServer server = bootServer(storageDir, memoFile, "JSON");

        // 1. GET /api/v1/system/network-info
        HttpResult netResp = request(server.port, "GET", "/api/v1/system/network-info", null, null);
        assertEquals(200, netResp.status);
        NetworkInfoResponse netInfo = objectMapper.readValue(netResp.bodyAsString(), NetworkInfoResponse.class);
        assertEquals("http", netInfo.getScheme());
        assertEquals(server.port, netInfo.getPort());
        assertFalse(netInfo.isHttpsEnabled());
        assertFalse(netInfo.isAuthEnabled());
        assertNotNull(netInfo.getPrimaryIp());
        assertFalse(netInfo.getLanAddresses().isEmpty());
        assertTrue(netInfo.getRecommendedWorkerUrl().endsWith("/worker"));
        assertTrue(netInfo.getRecommendedConsoleUrl().endsWith("/"));
        assertTrue(netInfo.getLocalhostWorkerUrl().contains("127.0.0.1:" + server.port + "/worker"));

        // 2. GET /api/v1/auth/status (disabled by default)
        HttpResult authResp = request(server.port, "GET", "/api/v1/auth/status", null, null);
        assertEquals(200, authResp.status);
        AuthStatusResponse authStatus = objectMapper.readValue(authResp.bodyAsString(), AuthStatusResponse.class);
        assertFalse(authStatus.isEnabled());
        assertTrue(authStatus.isAuthenticated());
        assertEquals("X-CrowdOS-Passcode", authStatus.getHeaderName());
        assertEquals("passcode", authStatus.getQueryParamName());

        // 3. Register participant & create task
        assertEquals(201, request(server.port, "POST", "/api/v1/participants",
                "{\"id\":\"field-w1\",\"name\":\"FieldStudent\",\"kind\":\"HUMAN\","
                        + "\"x\":35.0,\"y\":45.0,\"skills\":[\"camera\",\"gps\"],\"reliability\":0.95,\"bidCost\":6.0}",
                null).status);

        HttpResult taskResp = request(server.port, "POST", "/api/v1/tasks",
                "{\"title\":\"Campus Tree Photo\",\"x\":40.0,\"y\":50.0,\"radius\":80.0,"
                        + "\"requiredSkills\":[\"camera\"],\"minSubmissions\":1}",
                null);
        assertEquals(201, taskResp.status);
        LiveTaskView createdTask = objectMapper.readValue(taskResp.bodyAsString(), LiveTaskView.class);
        String taskId = createdTask.getId();

        // 4. Media upload validation failures (invalid MIME & oversize > 512 KB)
        String pngBase64 = Base64.getEncoder().encodeToString(SAMPLE_PNG_BYTES);
        HttpResult badMimeResp = request(server.port, "POST", "/api/v1/media/upload",
                "{\"contentType\":\"image/svg+xml\",\"dataBase64\":\"" + pngBase64 + "\"}",
                null);
        assertEquals(400, badMimeResp.status);

        byte[] oversized = new byte[512 * 1024 + 1];
        Arrays.fill(oversized, (byte) 0x42);
        String oversizeBase64 = Base64.getEncoder().encodeToString(oversized);
        HttpResult oversizeResp = request(server.port, "POST", "/api/v1/media/upload",
                "{\"contentType\":\"image/jpeg\",\"dataBase64\":\"" + oversizeBase64 + "\"}",
                null);
        assertEquals(400, oversizeResp.status);

        // 5. Valid media upload with data-URI prefix -> 201 Created
        String uploadPayload = "{"
                + "\"participantId\":\"field-w1\","
                + "\"fileName\":\"tree.png\","
                + "\"contentType\":\"image/png\","
                + "\"dataBase64\":\"data:image/png;base64," + pngBase64 + "\","
                + "\"width\":800,\"height\":600,"
                + "\"caption\":\"NWPU Chang'an South Gate\""
                + "}";
        HttpResult uploadResp = request(server.port, "POST", "/api/v1/media/upload", uploadPayload, null);
        assertEquals(201, uploadResp.status);
        MediaItemView uploaded = objectMapper.readValue(uploadResp.bodyAsString(), MediaItemView.class);
        assertNotNull(uploaded.getId());
        assertEquals("image/png", uploaded.getContentType());
        assertEquals(SAMPLE_PNG_BYTES.length, uploaded.getSizeBytes());
        assertEquals(Integer.valueOf(800), uploaded.getWidth());
        assertEquals(Integer.valueOf(600), uploaded.getHeight());
        assertEquals("/api/v1/media/" + uploaded.getId(), uploaded.getUrl());

        // 6. GET /api/v1/media/{id} raw bytes & safe headers
        HttpResult downloadResp = request(server.port, "GET", uploaded.getUrl(), null, null);
        assertEquals(200, downloadResp.status);
        assertArrayEquals(SAMPLE_PNG_BYTES, downloadResp.bodyBytes);
        assertTrue(downloadResp.contentType.toLowerCase().contains("image/png"));
        assertEquals("nosniff", downloadResp.header("X-Content-Type-Options"));
        assertNotNull(downloadResp.header("Cache-Control"));
        assertTrue(downloadResp.header("Cache-Control").contains("max-age=3600"));
        assertEquals(404, request(server.port, "GET", "/api/v1/media/M-DOES-NOT-EXIST", null, null).status);

        // 7. Photo-only task submission (no numeric/category/payload) -> 201 Created & attached to LiveTaskView
        HttpResult photoSubResp = request(server.port, "POST", "/api/v1/tasks/" + taskId + "/submissions",
                "{\"participantId\":\"field-w1\",\"mediaId\":\"" + uploaded.getId() + "\",\"autoEvaluate\":true}",
                null);
        assertEquals(201, photoSubResp.status);
        SubmissionAckResponse subAck = objectMapper.readValue(photoSubResp.bodyAsString(), SubmissionAckResponse.class);
        assertEquals(1, subAck.getTaskSubmissionCount());
        assertNotNull(subAck.getMedia());
        assertEquals(uploaded.getId(), subAck.getMedia().getId());
        assertEquals(taskId, subAck.getMedia().getTaskId());

        LiveTaskView taskAfterSub = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/tasks/" + taskId, null, null).bodyAsString(),
                LiveTaskView.class
        );
        assertEquals(1, taskAfterSub.getMediaAttachments().size());
        assertEquals(uploaded.getId(), taskAfterSub.getMediaAttachments().get(0).getId());

        HttpResult mediaListResp = request(server.port, "GET", "/api/v1/media?taskId=" + taskId, null, null);
        assertEquals(200, mediaListResp.status);
        List<MediaItemView> taskMedia = objectMapper.readValue(
                mediaListResp.bodyAsString(), new TypeReference<List<MediaItemView>>() {}
        );
        assertEquals(1, taskMedia.size());
        assertEquals(uploaded.getId(), taskMedia.get(0).getId());

        // 8. GPS trajectory reporting (lat/lng only -> deterministic NWPU canvas mapping + location update)
        HttpResult gpsResp = request(server.port, "POST", "/api/v1/participants/field-w1/trajectory",
                "{\"lat\":34.032,\"lng\":108.765,\"accuracy\":4.2,\"speed\":1.3,\"source\":\"GPS\",\"updateLocation\":true}",
                null);
        assertEquals(201, gpsResp.status);
        TrajectoryReportResponse gpsReport = objectMapper.readValue(
                gpsResp.bodyAsString(), TrajectoryReportResponse.class
        );
        assertEquals("field-w1", gpsReport.getParticipantId());
        assertEquals(1, gpsReport.getTotalPoints());
        assertEquals("GPS", gpsReport.getPoint().getSource());
        assertEquals(50.0, gpsReport.getPoint().getX(), 1e-2);
        assertEquals(50.0, gpsReport.getPoint().getY(), 1e-2);
        assertEquals(50.0, gpsReport.getParticipant().getX(), 1e-2);
        assertEquals(50.0, gpsReport.getParticipant().getY(), 1e-2);

        // Simulated point with updateLocation=false preserves participant position
        HttpResult simResp = request(server.port, "POST", "/api/v1/participants/field-w1/trajectory",
                "{\"x\":62.5,\"y\":58.0,\"source\":\"SIMULATED\",\"updateLocation\":false}",
                null);
        assertEquals(201, simResp.status);
        TrajectoryReportResponse simReport = objectMapper.readValue(
                simResp.bodyAsString(), TrajectoryReportResponse.class
        );
        assertEquals(2, simReport.getTotalPoints());
        assertEquals(50.0, simReport.getParticipant().getX(), 1e-2);
        assertEquals(404, request(server.port, "POST", "/api/v1/participants/no-such-worker/trajectory",
                "{\"x\":10.0,\"y\":10.0}", null).status);

        // GET single & all trajectories
        HttpResult partTrajResp = request(server.port, "GET", "/api/v1/participants/field-w1/trajectory?limit=50",
                null, null);
        assertEquals(200, partTrajResp.status);
        ParticipantTrajectoryResponse partTraj = objectMapper.readValue(
                partTrajResp.bodyAsString(), ParticipantTrajectoryResponse.class
        );
        assertEquals(2, partTraj.getPointCount());
        assertEquals("FieldStudent", partTraj.getParticipantName());

        HttpResult allTrajResp = request(server.port, "GET", "/api/v1/trajectories?limitPerParticipant=50", null, null);
        assertEquals(200, allTrajResp.status);
        AllTrajectoriesResponse allTraj = objectMapper.readValue(
                allTrajResp.bodyAsString(), AllTrajectoriesResponse.class
        );
        assertEquals(1, allTraj.getTotalParticipantsWithTrajectories());
        assertEquals(2, allTraj.getTotalPoints());

        // 9. Verify SSE history includes MEDIA_UPLOADED, SUBMISSION_RECEIVED (with mediaId), and TRAJECTORY_UPDATED
        SystemSnapshotResponse snap = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/system/snapshot", null, null).bodyAsString(),
                SystemSnapshotResponse.class
        );
        assertTrue(snap.getRecentEvents().stream().anyMatch(e -> "MEDIA_UPLOADED".equals(e.getType())));
        assertTrue(snap.getRecentEvents().stream().anyMatch(e -> "TRAJECTORY_UPDATED".equals(e.getType())));
        assertTrue(snap.getRecentEvents().stream().anyMatch(e -> "SUBMISSION_RECEIVED".equals(e.getType())
                && e.getData() != null && uploaded.getId().equals(e.getData().get("mediaId"))));

        // 10. OpenAPI 3.0.3 documents all 8 new M6 endpoints & schemas
        HttpResult openApiResp = request(server.port, "GET", "/api/v1/openapi.json", null, null);
        assertEquals(200, openApiResp.status);
        JsonNode openApi = objectMapper.readTree(openApiResp.bodyAsString());
        JsonNode paths = openApi.path("paths");
        assertTrue(paths.path("/api/v1/system/network-info").has("get"));
        assertTrue(paths.path("/api/v1/auth/status").has("get"));
        assertTrue(paths.path("/api/v1/media/upload").has("post"));
        assertTrue(paths.path("/api/v1/media").has("get"));
        assertTrue(paths.path("/api/v1/media/{id}").has("get"));
        assertTrue(paths.path("/api/v1/participants/{id}/trajectory").has("post"));
        assertTrue(paths.path("/api/v1/participants/{id}/trajectory").has("get"));
        assertTrue(paths.path("/api/v1/trajectories").has("get"));

        JsonNode schemas = openApi.path("components").path("schemas");
        assertTrue(schemas.has("NetworkInfoResponse"));
        assertTrue(schemas.has("AuthStatusResponse"));
        assertTrue(schemas.has("MediaItemView"));
        assertTrue(schemas.has("TrajectoryPoint"));
        assertTrue(schemas.has("AllTrajectoriesResponse"));

        // 11. Loading a new preset with clearExisting=true clears old media and trajectories (zero state leak)
        assertEquals(200, request(server.port, "POST", "/api/v1/hybrid/preset",
                "{\"preset\":\"CAMPUS_MCS\",\"seed\":42,\"tasks\":3,\"participants\":4,\"clearExisting\":true}",
                null).status);
        assertEquals(404, request(server.port, "GET", uploaded.getUrl(), null, null).status);
        List<MediaItemView> mediaAfterPreset = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/media", null, null).bodyAsString(),
                new TypeReference<List<MediaItemView>>() {}
        );
        assertTrue(mediaAfterPreset.isEmpty(), "Expected old media to be cleared when clearExisting=true");
        AllTrajectoriesResponse trajAfterPreset = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/trajectories", null, null).bodyAsString(),
                AllTrajectoriesResponse.class
        );
        assertEquals(0, trajAfterPreset.getTotalPoints(),
                "Expected old trajectories to be cleared when clearExisting=true");
    }

    @Test
    void h2StorageModeFullSpringBootRestartRecoveryPreservesAllStateMediaAndTrajectories(@TempDir Path tempDir)
            throws Exception {
        Path h2Dir = tempDir.resolve("h2-runtime");
        Path memoFile = tempDir.resolve("memo.json");
        RunningServer server1 = bootServer(h2Dir, memoFile, "H2");

        // Confirm health reports H2 storage backend
        SystemHealthResponse health1 = objectMapper.readValue(
                request(server1.port, "GET", "/api/v1/system/health", null, null).bodyAsString(),
                SystemHealthResponse.class
        );
        assertEquals("H2", health1.getStorageType());
        assertTrue(Files.exists(h2Dir.resolve(H2RuntimeDatabase.DATABASE_BASE_NAME + ".mv.db")));

        // Register worker, create task, upload JPEG photo, submit with photo, record 2 trajectory points
        assertEquals(201, request(server1.port, "POST", "/api/v1/participants",
                "{\"id\":\"h2-w1\",\"name\":\"H2FieldWorker\",\"kind\":\"HUMAN\","
                        + "\"x\":20.0,\"y\":30.0,\"skills\":[\"camera\",\"gps\"],\"reliability\":0.94,\"bidCost\":7.0}",
                null).status);

        LiveTaskView task1 = objectMapper.readValue(
                request(server1.port, "POST", "/api/v1/tasks",
                        "{\"title\":\"H2 Field Capture\",\"x\":25.0,\"y\":35.0,\"radius\":70.0,"
                                + "\"requiredSkills\":[\"camera\"],\"minSubmissions\":2}",
                        null).bodyAsString(),
                LiveTaskView.class
        );

        String jpegBase64 = Base64.getEncoder().encodeToString(SAMPLE_JPEG_BYTES);
        MediaItemView uploaded = objectMapper.readValue(
                request(server1.port, "POST", "/api/v1/media/upload",
                        "{\"participantId\":\"h2-w1\",\"fileName\":\"h2-photo.jpg\","
                                + "\"contentType\":\"image/jpeg\",\"dataBase64\":\"" + jpegBase64 + "\","
                                + "\"width\":640,\"height\":480,\"caption\":\"H2 Stored Photo\"}",
                        null).bodyAsString(),
                MediaItemView.class
        );

        assertEquals(201, request(server1.port, "POST", "/api/v1/tasks/" + task1.getId() + "/submissions",
                "{\"participantId\":\"h2-w1\",\"numericValue\":51.2,\"mediaId\":\"" + uploaded.getId()
                        + "\",\"autoEvaluate\":false}",
                null).status);

        assertEquals(201, request(server1.port, "POST", "/api/v1/participants/h2-w1/trajectory",
                "{\"lat\":34.031,\"lng\":108.763,\"accuracy\":3.5,\"speed\":1.2,\"source\":\"GPS\"}",
                null).status);
        assertEquals(201, request(server1.port, "POST", "/api/v1/participants/h2-w1/trajectory",
                "{\"x\":44.5,\"y\":55.5,\"speed\":1.6,\"source\":\"SIMULATED\"}",
                null).status);

        // Also test hybrid step internal trajectory persistence in H2
        assertEquals(201, request(server1.port, "POST", "/api/v1/participants",
                "{\"id\":\"h2-v1\",\"name\":\"H2Virtual\",\"kind\":\"VIRTUAL\","
                        + "\"x\":10.0,\"y\":10.0,\"skills\":[\"camera\"],\"reliability\":0.95,\"bidCost\":5.0}",
                null).status);
        assertEquals(200, request(server1.port, "POST", "/api/v1/tasks/dispatch", null, null).status);
        assertEquals(200, request(server1.port, "POST", "/api/v1/hybrid/step",
                "{\"seed\":42,\"autoDispatch\":false,\"autoEvaluate\":false}", null).status);

        // Shut down server 1 completely and restart fresh Spring Boot context on same H2 directory
        closeContext();
        Kernel.shutdown();

        RunningServer server2 = bootServer(h2Dir, memoFile, "H2");

        SystemHealthResponse health2 = objectMapper.readValue(
                request(server2.port, "GET", "/api/v1/system/health", null, null).bodyAsString(),
                SystemHealthResponse.class
        );
        assertEquals("H2", health2.getStorageType());
        assertEquals(1, health2.getTotalTasks());
        assertEquals(2, health2.getTotalParticipants());

        // Task + mediaAttachments restored
        LiveTaskView recoveredTask = objectMapper.readValue(
                request(server2.port, "GET", "/api/v1/tasks/" + task1.getId(), null, null).bodyAsString(),
                LiveTaskView.class
        );
        assertEquals("H2 Field Capture", recoveredTask.getTitle());
        assertEquals(1, recoveredTask.getMediaAttachments().size());
        assertEquals(uploaded.getId(), recoveredTask.getMediaAttachments().get(0).getId());
        assertEquals("H2 Stored Photo", recoveredTask.getMediaAttachments().get(0).getCaption());

        // Worker position restored
        LiveParticipantView recoveredWorker = objectMapper.readValue(
                request(server2.port, "GET", "/api/v1/participants/h2-w1", null, null).bodyAsString(),
                LiveParticipantView.class
        );
        assertEquals(44.5, recoveredWorker.getX(), 1e-4);
        assertEquals(55.5, recoveredWorker.getY(), 1e-4);

        // Raw media BLOB bytes restored byte-for-byte
        HttpResult recoveredMediaBytes = request(server2.port, "GET", uploaded.getUrl(), null, null);
        assertEquals(200, recoveredMediaBytes.status);
        assertArrayEquals(SAMPLE_JPEG_BYTES, recoveredMediaBytes.bodyBytes);

        // Trajectory histories restored for both human and virtual worker
        ParticipantTrajectoryResponse recoveredW1Traj = objectMapper.readValue(
                request(server2.port, "GET", "/api/v1/participants/h2-w1/trajectory", null, null).bodyAsString(),
                ParticipantTrajectoryResponse.class
        );
        assertEquals(2, recoveredW1Traj.getPointCount());
        assertEquals("GPS", recoveredW1Traj.getPoints().get(0).getSource());
        assertEquals("SIMULATED", recoveredW1Traj.getPoints().get(1).getSource());

        AllTrajectoriesResponse recoveredAllTraj = objectMapper.readValue(
                request(server2.port, "GET", "/api/v1/trajectories", null, null).bodyAsString(),
                AllTrajectoriesResponse.class
        );
        assertTrue(recoveredAllTraj.getTotalParticipantsWithTrajectories() >= 2);
        assertTrue(recoveredAllTraj.getTotalPoints() >= 3);

        // Reset clears H2 tables cleanly
        assertEquals(200, request(server2.port, "POST", "/api/v1/hybrid/reset", null, null).status);
        assertEquals(404, request(server2.port, "GET", uploaded.getUrl(), null, null).status);
        AllTrajectoriesResponse afterResetTraj = objectMapper.readValue(
                request(server2.port, "GET", "/api/v1/trajectories", null, null).bodyAsString(),
                AllTrajectoriesResponse.class
        );
        assertEquals(0, afterResetTraj.getTotalPoints());
    }

    @Test
    void fieldPasscodeAuthFilterEnforcesHeaderAndQueryPasscodeWhileExemptingHealthStatusAndStaticUi(
            @TempDir Path tempDir) throws Exception {
        RunningServer server = bootServer(
                tempDir.resolve("auth-state"),
                tempDir.resolve("memo.json"),
                "JSON",
                "--crowdos.auth.enabled=true",
                "--crowdos.auth.passcode=NWPU2026"
        );

        // Protected API without passcode -> 401 structured JSON
        HttpResult noAuthTasks = request(server.port, "GET", "/api/v1/tasks", null, null);
        assertEquals(401, noAuthTasks.status);
        JsonNode errJson = objectMapper.readTree(noAuthTasks.bodyAsString());
        assertEquals(401, errJson.path("status").asInt());
        assertEquals("Unauthorized", errJson.path("error").asText());
        assertTrue(errJson.path("message").asText().toLowerCase().contains("passcode"));

        // Exempt endpoints: health, auth/status, static UI
        assertEquals(200, request(server.port, "GET", "/api/v1/system/health", null, null).status);
        assertEquals(200, request(server.port, "GET", "/", null, null).status);
        assertEquals(200, request(server.port, "GET", "/worker", null, null).status);

        HttpResult statusNoCode = request(server.port, "GET", "/api/v1/auth/status", null, null);
        assertEquals(200, statusNoCode.status);
        AuthStatusResponse st0 = objectMapper.readValue(statusNoCode.bodyAsString(), AuthStatusResponse.class);
        assertTrue(st0.isEnabled());
        assertFalse(st0.isAuthenticated());

        // Valid header passcode -> 200
        Map<String, String> validHeader = Collections.singletonMap("X-CrowdOS-Passcode", "NWPU2026");
        HttpResult statusWithHeader = request(server.port, "GET", "/api/v1/auth/status", null, validHeader);
        assertEquals(200, statusWithHeader.status);
        assertTrue(objectMapper.readValue(statusWithHeader.bodyAsString(), AuthStatusResponse.class).isAuthenticated());

        assertEquals(200, request(server.port, "GET", "/api/v1/tasks", null, validHeader).status);

        NetworkInfoResponse netInfo = objectMapper.readValue(
                request(server.port, "GET", "/api/v1/system/network-info", null, validHeader).bodyAsString(),
                NetworkInfoResponse.class
        );
        assertTrue(netInfo.isAuthEnabled());

        // Valid query parameter passcode -> 200
        assertEquals(200, request(server.port, "GET", "/api/v1/tasks?passcode=NWPU2026", null, null).status);

        // Wrong passcode via header or query -> 401
        Map<String, String> wrongHeader = Collections.singletonMap("X-CrowdOS-Passcode", "WRONG999");
        assertEquals(401, request(server.port, "GET", "/api/v1/tasks", null, wrongHeader).status);
        assertEquals(401, request(server.port, "GET", "/api/v1/tasks?passcode=WRONG999", null, null).status);

        // Media upload with header + media binary download via ?passcode= query param (for <img> tags)
        String pngBase64 = Base64.getEncoder().encodeToString(SAMPLE_PNG_BYTES);
        HttpResult upResp = request(server.port, "POST", "/api/v1/media/upload",
                "{\"contentType\":\"image/png\",\"dataBase64\":\"" + pngBase64 + "\"}",
                validHeader);
        assertEquals(201, upResp.status);
        MediaItemView uploaded = objectMapper.readValue(upResp.bodyAsString(), MediaItemView.class);
        assertEquals(401, request(server.port, "GET", uploaded.getUrl(), null, null).status);
        HttpResult imgWithQuery = request(server.port, "GET", uploaded.getUrl() + "?passcode=NWPU2026", null, null);
        assertEquals(200, imgWithQuery.status);
        assertArrayEquals(SAMPLE_PNG_BYTES, imgWithQuery.bodyBytes);

        // Also test auto-generated passcode when enabled with blank passcode
        closeContext();
        Kernel.shutdown();

        RunningServer autoServer = bootServer(
                tempDir.resolve("auto-auth-state"),
                tempDir.resolve("auto-memo.json"),
                "JSON",
                "--crowdos.auth.enabled=true",
                "--crowdos.auth.passcode="
        );
        CrowdOSAuthProperties authProps = autoServer.context.getBean(CrowdOSAuthProperties.class);
        assertTrue(authProps.isPasscodeAutoGenerated());
        String generated = authProps.resolveEffectivePasscode();
        assertEquals(6, generated.length());
        assertEquals(401, request(autoServer.port, "GET", "/api/v1/tasks", null, null).status);
        assertEquals(200, request(autoServer.port, "GET", "/api/v1/tasks", null,
                Collections.singletonMap("X-CrowdOS-Passcode", generated)).status);
    }

    private HttpResult request(
            int port,
            String method,
            String path,
            String jsonBody,
            Map<String, String> extraHeaders) throws IOException {
        URL url = new URL("http://127.0.0.1:" + port + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(20000);
        if (extraHeaders != null) {
            for (Map.Entry<String, String> entry : extraHeaders.entrySet()) {
                conn.setRequestProperty(entry.getKey(), entry.getValue());
            }
        }
        if (jsonBody != null) {
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(bytes);
            }
        }
        int status = conn.getResponseCode();
        String contentType = conn.getContentType();
        Map<String, String> headers = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> e : conn.getHeaderFields().entrySet()) {
            if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                headers.put(e.getKey().toLowerCase(), e.getValue().get(0));
            }
        }
        InputStream stream = (status >= 400) ? conn.getErrorStream() : conn.getInputStream();
        byte[] bodyBytes = readBytes(stream);
        conn.disconnect();
        return new HttpResult(status, contentType, bodyBytes, headers);
    }

    private static byte[] readBytes(InputStream stream) throws IOException {
        if (stream == null) {
            return new byte[0];
        }
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[2048];
            int len;
            while ((len = in.read(buffer)) != -1) {
                out.write(buffer, 0, len);
            }
            return out.toByteArray();
        }
    }

    private static final class RunningServer {
        private final ConfigurableApplicationContext context;
        private final int port;

        private RunningServer(ConfigurableApplicationContext context, int port) {
            this.context = context;
            this.port = port;
        }
    }

    private static final class HttpResult {
        private final int status;
        private final String contentType;
        private final byte[] bodyBytes;
        private final Map<String, String> headers;

        private HttpResult(int status, String contentType, byte[] bodyBytes, Map<String, String> headers) {
            this.status = status;
            this.contentType = contentType;
            this.bodyBytes = bodyBytes;
            this.headers = headers;
        }

        private String bodyAsString() {
            return new String(bodyBytes, StandardCharsets.UTF_8);
        }

        private String header(String name) {
            return name == null ? null : headers.get(name.toLowerCase());
        }
    }
}
