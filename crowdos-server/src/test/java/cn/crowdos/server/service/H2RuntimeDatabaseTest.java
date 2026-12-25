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
package cn.crowdos.server.service;

import cn.crowdos.server.config.CrowdOSDatabaseProperties;
import cn.crowdos.server.config.CrowdOSOpsProperties;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.TrajectoryPoint;
import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.model.V183GovernanceModels;
import cn.crowdos.server.model.VlmReviewModels;
import cn.crowdos.server.model.WebhookModels;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.starter.CrowdOSProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link H2RuntimeDatabase} Schema v3 covering:
 * <ol>
 *   <li>Snapshot CLOB persistence, disk {@code ${storageDir}/media/} atomic write/read, and trajectories;</li>
 *   <li>Idempotent Schema v2 &rarr; v3 upgrade and legacy BLOB fallback reading;</li>
 *   <li>Full CRUD &amp; reopen recovery for all 4 permanent M9 archive tables
 *       ({@code crowdos_campaigns}, {@code crowdos_worker_profiles},
 *       {@code crowdos_submission_reviews}, {@code crowdos_experiment_runs});</li>
 *   <li>Archive preservation across {@link H2RuntimeDatabase#clearAll()} and zero Windows file-lock leaks.</li>
 * </ol>
 */
class H2RuntimeDatabaseTest {

    @Test
    void snapshotDiskMediaTrajectoriesPersistReopenAndClearWithoutLocks(@TempDir Path tempDir) throws Exception {
        H2RuntimeDatabase db1 = new H2RuntimeDatabase(tempDir);
        assertEquals(9, H2RuntimeDatabase.CURRENT_SCHEMA_VERSION);
        assertTrue(db1.getJdbcUrl().contains("AUTO_SERVER=FALSE"));
        assertFalse(db1.getJdbcUrl().contains("DB_CLOSE_DELAY"));
        assertFalse(db1.getJdbcUrl().contains("WRITE_DELAY"));
        assertTrue(db1.getSchemaJdbcUrl().contains("WRITE_DELAY=0"));
        assertFalse(db1.isPooled());
        assertTrue(Files.exists(db1.getDatabaseFile()), "Expected crowdos-h2.mv.db to exist");

        // 1. Snapshot save, overwrite, and load (records schema_version=3)
        assertFalse(db1.loadSnapshotJson().isPresent());
        db1.saveSnapshotJson("{\"activeAlgorithm\":\"DefaultAlgo\",\"stepNumber\":1}", 1000L);
        assertEquals("{\"activeAlgorithm\":\"DefaultAlgo\",\"stepNumber\":1}", db1.loadSnapshotJson().get());

        db1.saveSnapshotJson("{\"activeAlgorithm\":\"RobustTA\",\"stepNumber\":5}", 2000L);
        assertEquals("{\"activeAlgorithm\":\"RobustTA\",\"stepNumber\":5}", db1.loadSnapshotJson().get());

        try (Connection conn = DriverManager.getConnection(db1.getJdbcUrl(), "sa", "");
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT schema_version FROM crowdos_runtime_snapshot WHERE snapshot_key='CURRENT'")) {
            assertTrue(rs.next());
            assertEquals(9, rs.getInt(1));
        }

        // 2. Media atomic disk save into ${storageDir}/media/, payload_bytes=NULL in H2, link update & load
        byte[] jpegBytes = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x10, 0x20, 0x30};
        MediaItemView m1 = new MediaItemView();
        m1.setId("M-H2-001");
        m1.setParticipantId("W-1");
        m1.setFileName("campus-gate.jpg");
        m1.setContentType("image/jpeg");
        m1.setSizeBytes(jpegBytes.length);
        m1.setWidth(Integer.valueOf(800));
        m1.setHeight(Integer.valueOf(600));
        m1.setCaption("South Gate");
        m1.setCreatedAt(10000L);
        db1.saveMedia(m1, jpegBytes);

        Path expectedJpegOnDisk = tempDir.resolve("media").resolve("M-H2-001.jpg");
        assertTrue(Files.isRegularFile(expectedJpegOnDisk), "Expected media file to be written to ${storageDir}/media/");
        assertArrayEquals(jpegBytes, Files.readAllBytes(expectedJpegOnDisk));

        try (Connection conn = DriverManager.getConnection(db1.getJdbcUrl(), "sa", "");
             PreparedStatement ps = conn.prepareStatement("SELECT file_path, payload_bytes FROM crowdos_media WHERE media_id=?")) {
            ps.setString(1, "M-H2-001");
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals("media/M-H2-001.jpg", rs.getString("file_path"));
                assertNull(rs.getBytes("payload_bytes"), "v3 disk-stored media should leave payload_bytes NULL");
            }
        }

        byte[] pngBytes = "FAKE-PNG-PAYLOAD-BYTES".getBytes(StandardCharsets.UTF_8);
        MediaItemView m2 = new MediaItemView();
        m2.setId("M-H2-002");
        m2.setTaskId("T-2");
        m2.setParticipantId("W-2");
        m2.setFileName("library.png");
        m2.setContentType("image/png");
        m2.setSizeBytes(pngBytes.length);
        m2.setCreatedAt(20000L);
        db1.saveMedia(m2, pngBytes);

        assertTrue(Files.isRegularFile(tempDir.resolve("media").resolve("M-H2-002.png")));
        assertTrue(db1.updateMediaAttachment("M-H2-001", "T-1", "W-1"));
        assertFalse(db1.updateMediaAttachment("M-MISSING", "T-1", "W-1"));

        Optional<StoredMediaPayload> loadedM1 = db1.findMedia("M-H2-001");
        assertTrue(loadedM1.isPresent());
        assertArrayEquals(jpegBytes, loadedM1.get().getBytes());
        assertEquals("T-1", loadedM1.get().getMetadata().getTaskId());
        assertEquals("W-1", loadedM1.get().getMetadata().getParticipantId());
        assertEquals(Integer.valueOf(800), loadedM1.get().getMetadata().getWidth());
        assertEquals(Integer.valueOf(600), loadedM1.get().getMetadata().getHeight());
        assertEquals("/api/v1/media/M-H2-001", loadedM1.get().getMetadata().getUrl());

        List<MediaItemView> listed = db1.listAllMediaMetadata();
        assertEquals(2, listed.size());
        assertEquals("M-H2-002", listed.get(0).getId());
        assertEquals("M-H2-001", listed.get(1).getId());
        assertNull(listed.get(0).getWidth());

        // 3. Trajectory append & per-participant limit
        for (int i = 0; i < 5; i++) {
            db1.appendTrajectoryPoint(new TrajectoryPoint(
                    "W-1",
                    10.0 + i * 2.0,
                    20.0 + i * 1.5,
                    Double.valueOf(34.030 + i * 0.001),
                    Double.valueOf(108.760 + i * 0.001),
                    Double.valueOf(5.0),
                    Double.valueOf(1.4),
                    "GPS",
                    50000L + i * 3000L
            ));
        }
        db1.appendTrajectoryPoint(new TrajectoryPoint(
                "W-2", 40.0, 50.0, null, null, null, Double.valueOf(15.0), "HYBRID_STEP", 60000L
        ));

        Map<String, List<TrajectoryPoint>> limited = db1.loadAllTrajectories(3);
        assertEquals(2, limited.size());
        assertEquals(3, limited.get("W-1").size());
        assertEquals(14.0, limited.get("W-1").get(0).getX(), 1e-6);
        assertEquals(18.0, limited.get("W-1").get(2).getX(), 1e-6);
        assertEquals(1, limited.get("W-2").size());
        assertNull(limited.get("W-2").get(0).getLat());
        assertNull(limited.get("W-2").get(0).getAccuracy());

        // 4. Reopen a fresh H2RuntimeDatabase handle on the exact same directory (restart simulation)
        H2RuntimeDatabase db2 = new H2RuntimeDatabase(tempDir);
        assertEquals("{\"activeAlgorithm\":\"RobustTA\",\"stepNumber\":5}", db2.loadSnapshotJson().get());
        Optional<StoredMediaPayload> reopenedM1 = db2.loadMedia("M-H2-001");
        assertTrue(reopenedM1.isPresent());
        assertArrayEquals(jpegBytes, reopenedM1.get().getBytes());
        assertEquals("T-1", reopenedM1.get().getMetadata().getTaskId());
        Map<String, List<TrajectoryPoint>> reopenedTraj = db2.loadAllTrajectories(10);
        assertEquals(5, reopenedTraj.get("W-1").size());
        assertEquals(1, reopenedTraj.get("W-2").size());

        // 5. Clear active tables and confirm empty active state + unarchived disk files cleaned
        db2.clearAll();
        assertFalse(db2.loadSnapshotJson().isPresent());
        assertTrue(db2.listAllMediaMetadata().isEmpty());
        assertFalse(Files.exists(expectedJpegOnDisk), "Unarchived disk media file should be cleaned on clearAll()");
        assertTrue(db2.loadAllTrajectories(10).isEmpty());
        assertNotNull(db2.getStorageDir());
    }

    @Test
    void schemaV2UpgradesIdempotentlyToV3AndReadsLegacyBlobFallback(@TempDir Path tempDir) throws Exception {
        Class.forName("org.h2.Driver");
        String normalizedBase = tempDir.toAbsolutePath().normalize()
                .resolve(H2RuntimeDatabase.DATABASE_BASE_NAME)
                .toString()
                .replace('\\', '/');
        String jdbcUrl = "jdbc:h2:file:" + normalizedBase + ";AUTO_SERVER=FALSE";
        byte[] legacyBlob = "LEGACY-V2-JPEG-BYTES-12345".getBytes(StandardCharsets.UTF_8);

        // Simulate an existing Milestone 6 Schema v2 database (payload_bytes NOT NULL, no file_path/campaign_id)
        try (Connection conn = DriverManager.getConnection(jdbcUrl, "sa", "");
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE crowdos_runtime_snapshot ("
                    + "snapshot_key VARCHAR(64) PRIMARY KEY, "
                    + "schema_version INT NOT NULL, "
                    + "saved_at BIGINT NOT NULL, "
                    + "state_json CLOB NOT NULL)");
            st.execute("CREATE TABLE crowdos_media ("
                    + "media_id VARCHAR(64) PRIMARY KEY, "
                    + "task_id VARCHAR(64), "
                    + "participant_id VARCHAR(64), "
                    + "file_name VARCHAR(255), "
                    + "content_type VARCHAR(64) NOT NULL, "
                    + "size_bytes INT NOT NULL, "
                    + "img_width INT, "
                    + "img_height INT, "
                    + "caption VARCHAR(512), "
                    + "created_at BIGINT NOT NULL, "
                    + "payload_bytes BLOB NOT NULL)");
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO crowdos_media (media_id, task_id, participant_id, file_name, content_type, "
                            + "size_bytes, img_width, img_height, caption, created_at, payload_bytes) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, "M-LEGACY-V2");
                ps.setString(2, "T-OLD");
                ps.setString(3, "W-OLD");
                ps.setString(4, "legacy.jpg");
                ps.setString(5, "image/jpeg");
                ps.setInt(6, legacyBlob.length);
                ps.setInt(7, 320);
                ps.setInt(8, 240);
                ps.setString(9, "M6 Legacy BLOB");
                ps.setLong(10, 9999L);
                ps.setBytes(11, legacyBlob);
                ps.executeUpdate();
            }
        }

        // Open Schema v3 database on top of v2 directory (must migrate idempotently without error)
        H2RuntimeDatabase migrated = new H2RuntimeDatabase(tempDir);

        // Legacy BLOB row must remain 100% readable via fallback
        Optional<StoredMediaPayload> legacyRead = migrated.findMedia("M-LEGACY-V2");
        assertTrue(legacyRead.isPresent(), "Legacy v2 BLOB row should still be readable after v3 migration");
        assertArrayEquals(legacyBlob, legacyRead.get().getBytes());
        assertEquals("M6 Legacy BLOB", legacyRead.get().getMetadata().getCaption());

        // New v3 media writes cleanly to disk with payload_bytes=NULL on migrated table
        byte[] v3DiskBytes = "NEW-V3-DISK-WEBP".getBytes(StandardCharsets.UTF_8);
        MediaItemView v3Meta = new MediaItemView();
        v3Meta.setId("M-NEW-V3");
        v3Meta.setCampaignId("CMP-001");
        v3Meta.setTaskId("T-NEW");
        v3Meta.setContentType("image/webp");
        v3Meta.setCreatedAt(20000L);
        migrated.saveMedia(v3Meta, v3DiskBytes);

        assertTrue(Files.isRegularFile(tempDir.resolve("media").resolve("M-NEW-V3.webp")));
        Optional<StoredMediaPayload> v3Read = migrated.findMedia("M-NEW-V3");
        assertTrue(v3Read.isPresent());
        assertArrayEquals(v3DiskBytes, v3Read.get().getBytes());
        assertEquals("CMP-001", v3Read.get().getMetadata().getCampaignId());

        // Path traversal guard: forged file_path outside storageDir is rejected safely
        try (Connection conn = DriverManager.getConnection(migrated.getJdbcUrl(), "sa", "");
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_media SET file_path = '../../outside.txt' WHERE media_id = 'M-NEW-V3'")) {
            ps.executeUpdate();
        }
        assertFalse(migrated.findMedia("M-NEW-V3").isPresent(), "Path traversal file_path must be rejected");
    }

    @Test
    void permanentArchiveTablesCrudReopenAndSurviveActiveClear(@TempDir Path tempDir) {
        H2RuntimeDatabase db1 = new H2RuntimeDatabase(tempDir);

        // 1. crowdos_campaigns CRUD
        CampaignSummary c1 = new CampaignSummary();
        c1.setCampaignId("CMP-2026-01");
        c1.setName("Chang'an Noise Survey Round 1");
        c1.setDescription("Morning campus field test");
        c1.setStatus("ARCHIVED");
        c1.setCreatedAt(100000L);
        c1.setArchivedAt(200000L);
        c1.setTaskCount(5);
        c1.setCompletedTaskCount(4);
        c1.setSubmissionCount(12);
        c1.setTotalRewardPaid(320.5);
        db1.saveCampaign(c1, "{\"health\":{\"status\":\"UP\"}}");

        CampaignSummary c2 = new CampaignSummary();
        c2.setCampaignId("CMP-2026-02");
        c2.setName("Chang'an Photo Inspection Round 2");
        c2.setStatus("ACTIVE");
        c2.setCreatedAt(250000L);
        c2.setTaskCount(2);
        db1.saveCampaign(c2, "{\"health\":{\"status\":\"UP\"}}");

        // Update c1 summary
        c1.setCompletedTaskCount(5);
        db1.saveCampaign(c1, "{\"health\":{\"status\":\"UP\",\"updated\":true}}");

        // 2. crowdos_worker_profiles CRUD
        WorkerProfileResponse wp = new WorkerProfileResponse();
        wp.setParticipantId("W-HUMAN-1");
        wp.setDisplayName("Alice (NWPU)");
        wp.setNodeType("HUMAN");
        wp.setSkills(Arrays.asList("photo", "noise", "gps"));
        wp.setCumulativeCredibility(78.5);
        wp.setCumulativeReliability(0.88);
        wp.setCumulativeReward(185.0);
        wp.setTotalCompletedTasks(6);
        wp.setTotalApprovedSubmissions(9);
        wp.setTotalRejectedSubmissions(1);
        wp.setFirstSeenAt(100000L);
        wp.setLastSeenAt(260000L);
        db1.saveWorkerProfile(wp);

        // 3. crowdos_submission_reviews CRUD
        SubmissionReviewRecord rev = new SubmissionReviewRecord();
        rev.setReviewId("REV-001");
        rev.setCampaignId("CMP-2026-01");
        rev.setTaskId("T-10");
        rev.setSubmissionId("SUB-100");
        rev.setParticipantId("W-HUMAN-1");
        rev.setDecision("REJECT");
        rev.setReason("Photo taken indoors away from target POI");
        rev.setCredibilityDelta(-10.0);
        rev.setDistanceToTask(Double.valueOf(185.4));
        rev.setDistanceWarning(true);
        rev.setReviewer("admin");
        rev.setReviewedAt(180000L);
        db1.saveSubmissionReview(rev);

        // 4. crowdos_experiment_runs CRUD
        ExperimentRunRecord exp = new ExperimentRunRecord();
        exp.setRunId("EXP-001");
        exp.setCampaignId("CMP-2026-01");
        exp.setKind("BENCHMARK");
        exp.setTitle("13-Algo Campus Comparison");
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("topAlgorithm", "RobustTA");
        summary.put("completionRate", Double.valueOf(0.95));
        exp.setSummary(summary);
        exp.setCreatedAt(190000L);
        db1.saveExperimentRun(exp);

        // 5. Archived media attached to campaign survives clearAll()
        byte[] archivedPhoto = "ARCHIVED-PHOTO-BYTES".getBytes(StandardCharsets.UTF_8);
        MediaItemView archivedMedia = new MediaItemView();
        archivedMedia.setId("M-ARCH-1");
        archivedMedia.setTaskId("T-10");
        archivedMedia.setContentType("image/png");
        archivedMedia.setCreatedAt(150000L);
        db1.saveMedia(archivedMedia, archivedPhoto);
        assertEquals(1, db1.assignCampaignToActiveMedia("CMP-2026-01"));

        // Clear active runtime tables -> archived records MUST survive!
        db1.clearAll();

        // Reopen fresh DB handle to verify full durability across restarts
        H2RuntimeDatabase db2 = new H2RuntimeDatabase(tempDir);

        List<CampaignSummary> campaigns = db2.listCampaigns();
        assertEquals(2, campaigns.size());
        assertEquals("CMP-2026-02", campaigns.get(0).getCampaignId());
        assertEquals("CMP-2026-01", campaigns.get(1).getCampaignId());
        assertEquals(5, campaigns.get(1).getCompletedTaskCount());

        Optional<CampaignDetail> c1Detail = db2.findCampaign("CMP-2026-01");
        assertTrue(c1Detail.isPresent());
        assertTrue(c1Detail.get().getSnapshotJson().contains("\"updated\":true"));
        assertEquals(Long.valueOf(200000L), c1Detail.get().getArchivedAt());

        List<WorkerProfileResponse> profiles = db2.listWorkerProfiles();
        assertEquals(1, profiles.size());
        assertEquals("W-HUMAN-1", profiles.get(0).getParticipantId());
        assertEquals(Arrays.asList("photo", "noise", "gps"), profiles.get(0).getSkills());
        assertEquals(185.0, profiles.get(0).getCumulativeReward(), 1e-6);
        assertEquals(9, profiles.get(0).getTotalApprovedSubmissions());
        assertEquals(1, profiles.get(0).getTotalRejectedSubmissions());

        List<SubmissionReviewRecord> reviews = db2.listSubmissionReviews("CMP-2026-01", "T-10");
        assertEquals(1, reviews.size());
        assertEquals("REV-001", reviews.get(0).getReviewId());
        assertEquals("REJECT", reviews.get(0).getDecision());
        assertEquals(-10.0, reviews.get(0).getCredibilityDelta(), 1e-6);
        assertTrue(reviews.get(0).isDistanceWarning());
        assertEquals(Double.valueOf(185.4), reviews.get(0).getDistanceToTask());

        List<ExperimentRunRecord> runs = db2.listExperimentRuns("CMP-2026-01", "BENCHMARK", 20);
        assertEquals(1, runs.size());
        assertEquals("EXP-001", runs.get(0).getRunId());
        assertEquals("RobustTA", runs.get(0).getSummary().get("topAlgorithm"));

        Optional<StoredMediaPayload> survivedPhoto = db2.findMedia("M-ARCH-1");
        assertTrue(survivedPhoto.isPresent(), "Archived campaign media must survive clearAll()");
        assertArrayEquals(archivedPhoto, survivedPhoto.get().getBytes());
        assertEquals("CMP-2026-01", survivedPhoto.get().getMetadata().getCampaignId());
        assertTrue(db2.listActiveMediaMetadata().isEmpty());
        assertEquals(1, db2.listMediaMetadata("CMP-2026-01", null).size());
        assertTrue(db2.deleteWorkerProfile("W-HUMAN-1"));
        assertEquals(Collections.emptyList(), db2.listWorkerProfiles());
    }

    @Test
    void runtimeStateStoreMemoryAndH2ModesHandleArchivesAndDiskMediaConsistently(@TempDir Path tempDir) {
        // Verify MEMORY mode fallback for all 4 archive tables
        RuntimeStateStore memStore = new RuntimeStateStore((Path) null, cn.crowdos.starter.CrowdOSProperties.StorageType.MEMORY);
        assertFalse(memStore.isH2Mode());
        CampaignSummary memCamp = new CampaignSummary();
        memCamp.setCampaignId("CMP-MEM-1");
        memCamp.setName("Memory Campaign");
        memCamp.setStatus("ARCHIVED");
        memCamp.setCreatedAt(1000L);
        memCamp.setArchivedAt(2000L);
        memStore.saveCampaign(memCamp, "{\"health\":{\"status\":\"UP\"}}", null);
        assertEquals(1, memStore.listCampaigns().size());
        assertTrue(memStore.findCampaign("CMP-MEM-1").isPresent());
        assertNotNull(memStore.findCampaign("CMP-MEM-1").get().getSnapshot());

        WorkerProfileResponse memWorker = new WorkerProfileResponse();
        memWorker.setParticipantId("W-MEM-1");
        memWorker.setDisplayName("MemWorker");
        memWorker.setCumulativeReward(42.0);
        memStore.saveWorkerProfile(memWorker);
        assertEquals(1, memStore.listWorkerProfiles().size());
        assertEquals(42.0, memStore.findWorkerProfile("W-MEM-1").get().getCumulativeReward(), 1e-6);

        SubmissionReviewRecord memRev = new SubmissionReviewRecord();
        memRev.setReviewId("REV-MEM-1");
        memRev.setTaskId("T-1");
        memRev.setSubmissionId("S-1");
        memRev.setParticipantId("W-MEM-1");
        memRev.setDecision("APPROVE");
        memRev.setReviewedAt(3000L);
        memStore.saveSubmissionReview(memRev);

        ExperimentRunRecord memExp = new ExperimentRunRecord();
        memExp.setRunId("EXP-MEM-1");
        memExp.setKind("SWEEP");
        memExp.setTitle("Memory Sweep");
        memExp.setCreatedAt(4000L);
        memStore.saveExperimentRun(memExp);

        memStore.assignCampaignToActiveRecords("CMP-MEM-1");
        assertEquals(1, memStore.listSubmissionReviews("CMP-MEM-1", "T-1").size());
        assertEquals(1, memStore.listExperimentRuns("CMP-MEM-1", "SWEEP", 10).size());

        // Verify H2 mode RuntimeStateStore hydrates CampaignDetail (snapshot + media + reviews + experiments)
        RuntimeStateStore h2Store = new RuntimeStateStore(tempDir, cn.crowdos.starter.CrowdOSProperties.StorageType.H2);
        assertTrue(h2Store.isH2Mode());
        assertEquals(tempDir.toAbsolutePath().normalize().resolve("media"), h2Store.getMediaDir());

        MediaItemView photoMeta = new MediaItemView();
        photoMeta.setId("M-STORE-1");
        photoMeta.setTaskId("T-H2-1");
        photoMeta.setContentType("image/png");
        photoMeta.setCreatedAt(5000L);
        h2Store.saveMediaBytes(photoMeta, "PNG-DATA".getBytes(StandardCharsets.UTF_8));
        h2Store.saveSubmissionReview(memRev);
        h2Store.saveExperimentRun(memExp);
        h2Store.assignCampaignToActiveRecords("CMP-MEM-1");
        h2Store.saveCampaign(memCamp, "{\"health\":{\"status\":\"UP\"}}", null);

        CampaignDetail hydrated = h2Store.findCampaign("CMP-MEM-1").get();
        assertNotNull(hydrated.getSnapshot());
        assertEquals("UP", hydrated.getSnapshot().getHealth().getStatus());
        assertEquals(1, hydrated.getMediaItems().size());
        assertEquals(1, hydrated.getReviews().size());
        assertEquals(1, hydrated.getExperimentRuns().size());
    }

    @Test
    void schemaV6TaskGroupsSchedulesAndBundlesPersistAcrossReopenAndPostgresMode(@TempDir Path tempDir) {
        RuntimeStateStore h2Store = new RuntimeStateStore(tempDir, cn.crowdos.starter.CrowdOSProperties.StorageType.H2);
        assertEquals(9, new RuntimeStateStore.PersistedRuntimeState().getSchemaVersion());

        V15Models.TaskGroupRecord group = new V15Models.TaskGroupRecord();
        group.setGroupId("GRP-1");
        group.setName("Campus Polygon Patrol");
        group.setDescription("2x2 polygon decomposition");
        group.setGroupType("POLYGON_AREA");
        group.setGeometryJson("{\"type\":\"Polygon\"}");
        group.setChildTaskIds(Arrays.asList("T-1", "T-2", "T-3"));
        group.setCreatedAt(1000L);
        h2Store.saveTaskGroup(group);

        V15Models.TaskScheduleRecord schedule = new V15Models.TaskScheduleRecord();
        schedule.setScheduleId("SCH-1");
        schedule.setName("Hourly Library Patrol");
        schedule.setDescription("Runs every 60 minutes");
        schedule.setIntervalMinutes(60);
        schedule.setEnabled(true);
        V15Models.PolygonDecomposeRequest polyReq = new V15Models.PolygonDecomposeRequest();
        polyReq.setTitle("Library Grid");
        polyReq.setGridCols(2);
        polyReq.setGridRows(2);
        polyReq.setVertices(Arrays.asList(
                new V15Models.GeoPointDto(34.030, 108.760),
                new V15Models.GeoPointDto(34.030, 108.768),
                new V15Models.GeoPointDto(34.036, 108.768),
                new V15Models.GeoPointDto(34.036, 108.760)
        ));
        schedule.setPolygonRequest(polyReq);
        schedule.setRunCount(2);
        schedule.setLastTriggeredAt(2000L);
        schedule.setNextRunAt(5600L);
        schedule.setCreatedAt(1500L);
        h2Store.saveTaskSchedule(schedule);

        V15Models.BundleStopView stop1 = new V15Models.BundleStopView();
        stop1.setOrder(1);
        stop1.setTaskId("T-1");
        stop1.setTitle("Stop 1");
        stop1.setLatitude(Double.valueOf(34.032));
        stop1.setLongitude(Double.valueOf(108.765));
        stop1.setRewardPool(30.0);
        stop1.setDistanceFromPrevMeters(0.0);
        stop1.setStatus("READY");

        V15Models.TaskBundleRecord bundle = new V15Models.TaskBundleRecord();
        bundle.setBundleId("BND-1");
        bundle.setName("North Walk Bundle");
        bundle.setTaskIds(Arrays.asList("T-1", "T-2"));
        bundle.setOrderedStops(Collections.singletonList(stop1));
        bundle.setTotalReward(60.0);
        bundle.setEstimatedRouteMeters(420.5);
        bundle.setStatus("CLAIMED");
        bundle.setClaimedByParticipantId("W-1");
        bundle.setCreatedAt(3000L);
        bundle.setClaimedAt(Long.valueOf(3500L));
        h2Store.saveTaskBundle(bundle);

        // Reopen fresh handle on same directory
        RuntimeStateStore reopened = new RuntimeStateStore(tempDir, cn.crowdos.starter.CrowdOSProperties.StorageType.H2);
        V15Models.TaskGroupRecord loadedGroup = reopened.findTaskGroup("GRP-1").orElseThrow();
        assertEquals("POLYGON_AREA", loadedGroup.getGroupType());
        assertEquals(Arrays.asList("T-1", "T-2", "T-3"), loadedGroup.getChildTaskIds());

        V15Models.TaskScheduleRecord loadedSchedule = reopened.findTaskSchedule("SCH-1").orElseThrow();
        assertEquals(60, loadedSchedule.getIntervalMinutes());
        assertEquals(2, loadedSchedule.getRunCount());
        assertNotNull(loadedSchedule.getPolygonRequest());
        assertEquals(4, loadedSchedule.getPolygonRequest().getVertices().size());

        V15Models.TaskBundleRecord loadedBundle = reopened.findTaskBundle("BND-1").orElseThrow();
        assertEquals("CLAIMED", loadedBundle.getStatus());
        assertEquals("W-1", loadedBundle.getClaimedByParticipantId());
        assertEquals(1, loadedBundle.getOrderedStops().size());
        assertEquals(420.5, loadedBundle.getEstimatedRouteMeters(), 1e-6);
        assertEquals(1, reopened.listTaskBundles(null, "CLAIMED").size());

        assertTrue(reopened.deleteTaskGroup("GRP-1"));
        assertTrue(reopened.deleteTaskSchedule("SCH-1"));
        assertTrue(reopened.deleteTaskBundle("BND-1"));
        assertTrue(reopened.listTaskGroups().isEmpty());
        assertTrue(reopened.listTaskSchedules().isEmpty());
        assertTrue(reopened.listTaskBundles().isEmpty());

        // Verify PostgreSQL DDL dialect compatibility via H2 MODE=PostgreSQL
        String pgUrl = "jdbc:h2:mem:v15_pg_test_" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        try (H2RuntimeDatabase pgDb = H2RuntimeDatabase.forPostgres(tempDir.resolve("pg"), pgUrl, "sa", "")) {
            assertTrue(pgDb.isPostgresDialect());
            assertTrue(pgDb.isPooled());
            pgDb.saveTaskGroup(group);
            pgDb.saveTaskSchedule(schedule);
            pgDb.saveTaskBundle(bundle);
            assertEquals(1, pgDb.listTaskGroups().size());
            assertEquals(1, pgDb.listTaskSchedules().size());
            assertEquals(1, pgDb.listTaskBundles().size());
        }
    }

    @Test
    void schemaV7WorkspacesApiKeysWorkerTiersAndCampaignWorkspacePersistAcrossH2AndPostgres(@TempDir Path tempDir) {
        RuntimeStateStore h2Store = new RuntimeStateStore(tempDir, cn.crowdos.starter.CrowdOSProperties.StorageType.H2);
        assertEquals(9, H2RuntimeDatabase.CURRENT_SCHEMA_VERSION);

        // 1. Workspaces CRUD
        V16Models.WorkspaceRecord wsDefault = new V16Models.WorkspaceRecord();
        wsDefault.setWorkspaceId(V16Models.DEFAULT_WORKSPACE_ID);
        wsDefault.setName("Default Workspace");
        wsDefault.setSlug("default");
        wsDefault.setDescription("Built-in default workspace");
        wsDefault.setDefaultWorkspace(true);
        wsDefault.setCreatedAt(1000L);
        wsDefault.setUpdatedAt(1000L);
        h2Store.saveWorkspace(wsDefault);

        V16Models.WorkspaceRecord wsLab = new V16Models.WorkspaceRecord();
        wsLab.setWorkspaceId("ws-urban-noise");
        wsLab.setName("Urban Noise Lab");
        wsLab.setSlug("urban-noise");
        wsLab.setDescription("Acoustic monitoring tenant");
        wsLab.setDefaultWorkspace(false);
        wsLab.setCreatedAt(2000L);
        wsLab.setUpdatedAt(2000L);
        h2Store.saveWorkspace(wsLab);

        // 2. Scoped API keys CRUD + hash lookup + touchLastUsed
        V16Models.AppApiKeyRecord apiKey = new V16Models.AppApiKeyRecord();
        apiKey.setKeyId("KEY-001");
        apiKey.setWorkspaceId("ws-urban-noise");
        apiKey.setName("Python SDK Runner");
        apiKey.setKeyPrefix("ck_live_abcd");
        apiKey.setKeyHash("sha256-test-hash-001");
        apiKey.setRole("ADMIN");
        apiKey.setScopes(Arrays.asList("tasks:write", "media:read"));
        apiKey.setEnabled(true);
        apiKey.setCreatedAt(3000L);
        apiKey.setExpiresAt(Long.valueOf(9999999999999L));
        h2Store.saveApiKey(apiKey);
        h2Store.touchApiKeyLastUsed("KEY-001", 4500L);

        // 3. Worker profile v7 tier & gold stats + campaign workspace_id
        WorkerProfileResponse wp = new WorkerProfileResponse();
        wp.setParticipantId("W-GOLD-1");
        wp.setDisplayName("Gold Specialist");
        wp.setWorkerTier("EXPERT");
        wp.setGoldAttempts(10);
        wp.setGoldPassed(9);
        wp.setFirstSeenAt(1000L);
        wp.setLastSeenAt(5000L);
        h2Store.saveWorkerProfile(wp);

        CampaignSummary camp = new CampaignSummary();
        camp.setCampaignId("CMP-WS-1");
        camp.setName("Urban Noise Wave 1");
        camp.setWorkspaceId("ws-urban-noise");
        camp.setCreatedAt(6000L);
        h2Store.saveCampaign(camp, "{\"health\":{\"status\":\"UP\"}}", null);

        // 4. Reopen fresh H2 handle and verify full Schema v7 recovery
        RuntimeStateStore reopened = new RuntimeStateStore(tempDir, cn.crowdos.starter.CrowdOSProperties.StorageType.H2);
        List<V16Models.WorkspaceRecord> workspaces = reopened.listWorkspaces();
        assertEquals(2, workspaces.size());
        assertEquals(V16Models.DEFAULT_WORKSPACE_ID, workspaces.get(0).getWorkspaceId());
        assertTrue(reopened.findWorkspaceBySlug("URBAN-NOISE").isPresent());

        V16Models.AppApiKeyRecord loadedKey = reopened.findApiKeyByHash("sha256-test-hash-001").orElseThrow();
        assertEquals("KEY-001", loadedKey.getKeyId());
        assertEquals("ws-urban-noise", loadedKey.getWorkspaceId());
        assertEquals(Arrays.asList("tasks:write", "media:read"), loadedKey.getScopes());
        assertEquals(Long.valueOf(4500L), loadedKey.getLastUsedAt());
        assertEquals(1, reopened.listApiKeys("ws-urban-noise").size());
        assertEquals(0, reopened.listApiKeys(V16Models.DEFAULT_WORKSPACE_ID).size());

        WorkerProfileResponse loadedWp = reopened.findWorkerProfile("W-GOLD-1").orElseThrow();
        assertEquals("EXPERT", loadedWp.getWorkerTier());
        assertEquals(10, loadedWp.getGoldAttempts());
        assertEquals(9, loadedWp.getGoldPassed());
        assertEquals(0.9, loadedWp.getGoldAccuracy(), 1e-6);

        CampaignDetail loadedCamp = reopened.findCampaign("CMP-WS-1").orElseThrow();
        assertEquals("ws-urban-noise", loadedCamp.getWorkspaceId());

        assertTrue(reopened.deleteApiKey("KEY-001"));
        assertTrue(reopened.listApiKeys().isEmpty());
        assertTrue(reopened.deleteWorkspace("ws-urban-noise"));
        assertEquals(1, reopened.listWorkspaces().size());

        // 5. Verify MEMORY mode fallback consistency
        RuntimeStateStore memStore = new RuntimeStateStore((Path) null, cn.crowdos.starter.CrowdOSProperties.StorageType.MEMORY);
        memStore.saveWorkspace(wsLab);
        assertTrue(memStore.findWorkspaceBySlug("urban-noise").isPresent());
        memStore.saveApiKey(apiKey);
        memStore.touchApiKeyLastUsed("KEY-001", 7777L);
        assertEquals(Long.valueOf(7777L), memStore.findApiKeyByHash("sha256-test-hash-001").orElseThrow().getLastUsedAt());
        assertTrue(memStore.deleteApiKey("KEY-001"));
        assertTrue(memStore.deleteWorkspace("ws-urban-noise"));

        // 6. Verify PostgreSQL DDL dialect compatibility via H2 MODE=PostgreSQL
        String pgUrl = "jdbc:h2:mem:v16_pg_test_" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        try (H2RuntimeDatabase pgDb = H2RuntimeDatabase.forPostgres(tempDir.resolve("pg16"), pgUrl, "sa", "")) {
            assertTrue(pgDb.isPostgresDialect());
            assertTrue(pgDb.isPooled());
            pgDb.saveWorkspace(wsDefault);
            pgDb.saveWorkspace(wsLab);
            pgDb.saveApiKey(apiKey);
            pgDb.saveWorkerProfile(wp);
            pgDb.saveCampaign(camp, "{\"health\":{\"status\":\"UP\"}}");
            assertEquals(2, pgDb.listWorkspaces().size());
            assertTrue(pgDb.findApiKeyByHash("sha256-test-hash-001").isPresent());
            assertEquals("EXPERT", pgDb.findWorkerProfile("W-GOLD-1").orElseThrow().getWorkerTier());
            assertEquals("ws-urban-noise", pgDb.findCampaign("CMP-WS-1").orElseThrow().getWorkspaceId());
        }
    }

    @Test
    void schemaV4LegacyDatabaseUpgradesDurablyToSchemaV7InSingleOpen(@TempDir Path tempDir) throws Exception {
        Class.forName("org.h2.Driver");
        String normalizedBase = tempDir.toAbsolutePath().normalize()
                .resolve(H2RuntimeDatabase.DATABASE_BASE_NAME)
                .toString()
                .replace('\\', '/');
        String legacyUrl = "jdbc:h2:file:" + normalizedBase + ";AUTO_SERVER=FALSE";

        // Build an exact pre-v1.4 (Schema v4, 9 tables) database without WRITE_DELAY=0
        try (Connection conn = DriverManager.getConnection(legacyUrl, "sa", "");
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE crowdos_runtime_snapshot ("
                    + "snapshot_key VARCHAR(64) PRIMARY KEY, schema_version INT NOT NULL, "
                    + "saved_at BIGINT NOT NULL, state_json CLOB NOT NULL)");
            st.execute("CREATE TABLE crowdos_media ("
                    + "media_id VARCHAR(64) PRIMARY KEY, campaign_id VARCHAR(64), task_id VARCHAR(64), "
                    + "participant_id VARCHAR(64), file_name VARCHAR(255), content_type VARCHAR(64) NOT NULL, "
                    + "size_bytes INT NOT NULL, img_width INT, img_height INT, caption VARCHAR(512), "
                    + "created_at BIGINT NOT NULL, file_path VARCHAR(512), payload_bytes BLOB, "
                    + "sha256 VARCHAR(64), exif_taken_at BIGINT, exif_lat DOUBLE PRECISION, "
                    + "exif_lng DOUBLE PRECISION, exif_device VARCHAR(128), exif_source VARCHAR(32))");
            st.execute("CREATE TABLE crowdos_trajectories ("
                    + "seq_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, "
                    + "participant_id VARCHAR(64) NOT NULL, coord_x DOUBLE PRECISION NOT NULL, "
                    + "coord_y DOUBLE PRECISION NOT NULL, gps_lat DOUBLE PRECISION, gps_lng DOUBLE PRECISION, "
                    + "accuracy DOUBLE PRECISION, speed DOUBLE PRECISION, point_source VARCHAR(32) NOT NULL, "
                    + "recorded_at BIGINT NOT NULL)");
            st.execute("CREATE TABLE crowdos_campaigns ("
                    + "campaign_id VARCHAR(64) PRIMARY KEY, name VARCHAR(255) NOT NULL, "
                    + "description VARCHAR(1024), status VARCHAR(32) NOT NULL, created_at BIGINT NOT NULL, "
                    + "archived_at BIGINT, task_count INT NOT NULL, completed_task_count INT NOT NULL, "
                    + "submission_count INT NOT NULL, total_reward_paid DOUBLE PRECISION NOT NULL, "
                    + "snapshot_json CLOB)");
            st.execute("CREATE TABLE crowdos_worker_profiles ("
                    + "participant_id VARCHAR(64) PRIMARY KEY, display_name VARCHAR(255) NOT NULL, "
                    + "node_type VARCHAR(32) NOT NULL, skills_json CLOB, "
                    + "cumulative_credibility DOUBLE PRECISION NOT NULL, "
                    + "cumulative_reliability DOUBLE PRECISION NOT NULL, "
                    + "cumulative_reward DOUBLE PRECISION NOT NULL, total_completed_tasks INT NOT NULL, "
                    + "total_approved_submissions INT NOT NULL, total_rejected_submissions INT NOT NULL, "
                    + "first_seen_at BIGINT NOT NULL, last_seen_at BIGINT NOT NULL)");
            st.execute("CREATE TABLE crowdos_submission_reviews ("
                    + "review_id VARCHAR(64) PRIMARY KEY, campaign_id VARCHAR(64), task_id VARCHAR(64) NOT NULL, "
                    + "submission_id VARCHAR(64) NOT NULL, participant_id VARCHAR(64) NOT NULL, "
                    + "decision VARCHAR(32) NOT NULL, reason VARCHAR(1024), "
                    + "credibility_delta DOUBLE PRECISION NOT NULL, distance_to_task DOUBLE PRECISION, "
                    + "distance_warning BOOLEAN NOT NULL, reviewer VARCHAR(128), reviewed_at BIGINT NOT NULL)");
            st.execute("CREATE TABLE crowdos_experiment_runs ("
                    + "run_id VARCHAR(64) PRIMARY KEY, campaign_id VARCHAR(64), kind VARCHAR(64) NOT NULL, "
                    + "title VARCHAR(255) NOT NULL, summary_json CLOB, created_at BIGINT NOT NULL)");
            st.execute("CREATE TABLE crowdos_form_templates ("
                    + "template_id VARCHAR(64) PRIMARY KEY, name VARCHAR(255) NOT NULL, "
                    + "category VARCHAR(64) NOT NULL, description VARCHAR(1024), builtin BOOLEAN NOT NULL, "
                    + "default_geofence_meters DOUBLE PRECISION NOT NULL, "
                    + "default_verification_mode VARCHAR(32) NOT NULL, fields_json CLOB NOT NULL, "
                    + "created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL)");
            st.execute("CREATE TABLE crowdos_users ("
                    + "user_id VARCHAR(64) PRIMARY KEY, username VARCHAR(128) NOT NULL UNIQUE, "
                    + "display_name VARCHAR(255) NOT NULL, role VARCHAR(32) NOT NULL, "
                    + "password_hash VARCHAR(256) NOT NULL, password_salt VARCHAR(128) NOT NULL, "
                    + "bound_participant_id VARCHAR(64), enabled BOOLEAN NOT NULL, "
                    + "created_at BIGINT NOT NULL, last_login_at BIGINT)");
            st.execute("INSERT INTO crowdos_campaigns VALUES ("
                    + "'CMP-V4-LEGACY', 'Legacy v1.3 Campaign', 'Pre-v1.6 archive', 'ACTIVE', "
                    + "1000, NULL, 2, 1, 3, 50.0, '{\"health\":{\"status\":\"UP\"}}')");
            st.execute("INSERT INTO crowdos_worker_profiles VALUES ("
                    + "'W-V4-LEGACY', 'Legacy Worker', 'HUMAN', '[\"photo\"]', 70.0, 0.85, 50.0, "
                    + "1, 2, 0, 1000, 2000)");
        }

        // Single-shot upgrade from Schema v4 -> Schema v7 must flush all 17 tables durably
        H2RuntimeDatabase upgraded = new H2RuntimeDatabase(tempDir);
        assertFalse(upgraded.findWorkspace(V16Models.DEFAULT_WORKSPACE_ID).isPresent());

        V16Models.WorkspaceRecord ws = new V16Models.WorkspaceRecord();
        ws.setWorkspaceId(V16Models.DEFAULT_WORKSPACE_ID);
        ws.setName("Default Workspace");
        ws.setSlug("default");
        ws.setDefaultWorkspace(true);
        ws.setCreatedAt(3000L);
        ws.setUpdatedAt(3000L);
        upgraded.saveWorkspace(ws);

        // Verify all 21 tables and preserved legacy rows survive immediate fresh reopen
        try (Connection conn = DriverManager.getConnection(upgraded.getJdbcUrl(), "sa", "");
             ResultSet rs = conn.createStatement().executeQuery(
                     "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA='PUBLIC'")) {
            assertTrue(rs.next());
            assertEquals(21, rs.getInt(1), "All 21 Schema v9 tables must persist after v4->v9 upgrade");
        }
        H2RuntimeDatabase reopened = new H2RuntimeDatabase(tempDir);
        assertTrue(reopened.findWorkspace(V16Models.DEFAULT_WORKSPACE_ID).isPresent());
        assertTrue(reopened.findCampaign("CMP-V4-LEGACY").isPresent());
        assertTrue(reopened.findWorkerProfile("W-V4-LEGACY").isPresent());
    }

    @Test
    void postgresDialectUsesHikariPoolAndClosesCleanly(@TempDir Path tempDir) {
        String pgUrl = "jdbc:h2:mem:v17_hikari_pg_" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        CrowdOSOpsProperties ops = new CrowdOSOpsProperties();
        ops.setDbPoolMaxSize(6);
        ops.setDbPoolMinIdle(1);
        ops.setDbPoolConnectionTimeoutMs(5_000L);

        H2RuntimeDatabase pgDb = H2RuntimeDatabase.forPostgres(tempDir.resolve("pg-pool"), pgUrl, "sa", "", ops);
        assertTrue(pgDb.isPostgresDialect());
        assertEquals("POSTGRES", pgDb.getDialectName());
        assertTrue(pgDb.isPooled(), "PostgreSQL dialect must back connections with a HikariCP pool");
        assertEquals("crowdos-pg-pool", pgDb.getPoolName());
        assertFalse(pgDb.isClosed());

        // Exercise CRUD across all 4 repository domains through HikariCP
        pgDb.saveSnapshotJson("{\"activeAlgorithm\":\"DefaultAlgo\",\"stepNumber\":9}", 12345L);
        assertEquals("{\"activeAlgorithm\":\"DefaultAlgo\",\"stepNumber\":9}", pgDb.loadSnapshotJson().orElseThrow());

        CampaignSummary camp = new CampaignSummary();
        camp.setCampaignId("CMP-HIKARI-1");
        camp.setName("Pooled PG Campaign");
        camp.setWorkspaceId(V16Models.DEFAULT_WORKSPACE_ID);
        camp.setCreatedAt(1000L);
        pgDb.saveCampaign(camp, "{\"health\":{\"status\":\"UP\"}}");
        assertTrue(pgDb.findCampaign("CMP-HIKARI-1").isPresent());

        SubmissionReviewRecord rev = new SubmissionReviewRecord();
        rev.setReviewId("REV-HIKARI-1");
        rev.setCampaignId("CMP-HIKARI-1");
        rev.setTaskId("T-PG-1");
        rev.setSubmissionId("SUB-PG-1");
        rev.setParticipantId("W-PG-1");
        rev.setDecision("APPROVE");
        rev.setReviewedAt(2000L);
        pgDb.saveSubmissionReview(rev);
        pgDb.updateSubmissionAiReview("T-PG-1", "SUB-PG-1", "RECOMMEND_APPROVE", Double.valueOf(92.5), "Crisp image");
        SubmissionReviewRecord loadedRev = pgDb.findSubmissionReview("REV-HIKARI-1").orElseThrow();
        assertEquals("RECOMMEND_APPROVE", loadedRev.getAiReviewStatus());
        assertEquals(Double.valueOf(92.5), loadedRev.getAiReviewScore());

        WebhookModels.WebhookRecord hook = new WebhookModels.WebhookRecord();
        hook.setId("WH-HIKARI-1");
        hook.setName("PG Hook");
        hook.setUrl("https://example.org/hook");
        hook.setChannelType("GENERIC");
        hook.setEvents(Collections.singletonList("TASK_SETTLED"));
        hook.setEnabled(true);
        pgDb.saveWebhook(hook);
        assertTrue(pgDb.findWebhook("WH-HIKARI-1").isPresent());

        VlmReviewModels.VlmConfigView vlm = new VlmReviewModels.VlmConfigView();
        vlm.setEnabled(true);
        vlm.setAutoReviewOnSubmit(true);
        vlm.setBaseUrl("http://localhost:8000/v1");
        vlm.setModel("qwen-vl");
        vlm.setMinPassScore(75.0);
        pgDb.saveVlmConfig(vlm);
        assertEquals("qwen-vl", pgDb.loadVlmConfig().orElseThrow().getModel());

        V16Models.WorkspaceRecord ws = new V16Models.WorkspaceRecord();
        ws.setWorkspaceId("ws-pg-pool");
        ws.setName("Pooled Tenant");
        ws.setSlug("pooled-tenant");
        ws.setCreatedAt(3000L);
        ws.setUpdatedAt(3000L);
        pgDb.saveWorkspace(ws);
        assertTrue(pgDb.findWorkspaceBySlug("pooled-tenant").isPresent());

        pgDb.close();
        assertTrue(pgDb.isClosed(), "HikariCP pool should be marked closed after close()");
        // Second close must be idempotent
        pgDb.close();
        assertTrue(pgDb.isClosed());

        // Verify RuntimeStateStore wires opsProperties into pooled PostgreSQL mode and closes cleanly
        String storePgUrl = "jdbc:h2:mem:v17_store_pg_" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        CrowdOSProperties storeProps = new CrowdOSProperties();
        storeProps.setStorageType(CrowdOSProperties.StorageType.POSTGRES);
        storeProps.setStorageDir(tempDir.resolve("store-pg").toString());
        CrowdOSDatabaseProperties dbProps = new CrowdOSDatabaseProperties();
        dbProps.setUrl(storePgUrl);
        dbProps.setUsername("sa");
        dbProps.setPassword("");

        try (RuntimeStateStore pgStore = new RuntimeStateStore(storeProps, dbProps, ops)) {
            assertTrue(pgStore.isPostgresMode());
            assertTrue(pgStore.getH2Database().isPooled());
            assertEquals("crowdos-pg-pool", pgStore.getH2Database().getPoolName());
            pgStore.saveWorkspace(ws);
            assertTrue(pgStore.findWorkspace("ws-pg-pool").isPresent());
            pgStore.close();
            assertTrue(pgStore.getH2Database().isClosed());
        }
    }

    @Test
    void schemaV8PayoutBatchesPersistAcrossH2ReopenMemoryAndPostgresDialect(@TempDir Path tempDir) {
        assertEquals(9, H2RuntimeDatabase.CURRENT_SCHEMA_VERSION);
        assertEquals(9, new RuntimeStateStore.PersistedRuntimeState().getSchemaVersion());

        V18Models.PayoutBatchItem item1 = new V18Models.PayoutBatchItem();
        item1.setParticipantId("W-101");
        item1.setDisplayName("Alice");
        item1.setWorkerTier("EXPERT");
        item1.setApprovedCount(2);
        item1.setTaskIds(Arrays.asList("T-1", "T-2"));
        item1.setSubmissionIds(Arrays.asList("SUB-1", "SUB-2"));
        item1.setTotalReward(45.5);

        V18Models.PayoutBatchItem item2 = new V18Models.PayoutBatchItem();
        item2.setParticipantId("W-102");
        item2.setDisplayName("Bob");
        item2.setWorkerTier("VERIFIED");
        item2.setApprovedCount(1);
        item2.setTaskIds(Collections.singletonList("T-3"));
        item2.setSubmissionIds(Collections.singletonList("SUB-3"));
        item2.setTotalReward(20.0);

        V18Models.PayoutBatchRecord batch1 = new V18Models.PayoutBatchRecord();
        batch1.setBatchId("PAY-2026-001");
        batch1.setWorkspaceId("ws-field");
        batch1.setCampaignId("CMP-01");
        batch1.setTitle("Week 1 Campus Field Payout");
        batch1.setNotes("Initial locked batch");
        batch1.setStatus(V18Models.PAYOUT_STATUS_LOCKED);
        batch1.setCreatedBy("admin");
        batch1.setCreatedAt(10_000L);
        batch1.setWorkerCount(2);
        batch1.setSubmissionCount(3);
        batch1.setTotalAmount(65.5);
        batch1.setItems(Arrays.asList(item1, item2));

        V18Models.PayoutBatchRecord batch2 = new V18Models.PayoutBatchRecord();
        batch2.setBatchId("PAY-2026-002");
        batch2.setWorkspaceId(V16Models.DEFAULT_WORKSPACE_ID);
        batch2.setTitle("Default WS Batch");
        batch2.setStatus(V18Models.PAYOUT_STATUS_LOCKED);
        batch2.setCreatedBy("admin");
        batch2.setCreatedAt(20_000L);
        batch2.setWorkerCount(1);
        batch2.setSubmissionCount(1);
        batch2.setTotalAmount(15.0);
        batch2.setItems(Collections.singletonList(item2));

        // 1. H2 CRUD + update LOCKED -> PAID + reopen + survive clearAll()
        RuntimeStateStore h2Store = new RuntimeStateStore(tempDir, CrowdOSProperties.StorageType.H2);
        h2Store.savePayoutBatch(batch1);
        h2Store.savePayoutBatch(batch2);

        assertEquals(2, h2Store.listPayoutBatches(null).size());
        assertEquals("PAY-2026-002", h2Store.listPayoutBatches(null).get(0).getBatchId());
        assertEquals(1, h2Store.listPayoutBatches("ws-field").size());
        assertEquals(1, h2Store.listPayoutBatches(V16Models.DEFAULT_WORKSPACE_ID).size());

        batch1.setStatus(V18Models.PAYOUT_STATUS_PAID);
        batch1.setPaidAt(Long.valueOf(30_000L));
        batch1.setPaidBy("finance-lead");
        batch1.setNotes("Disbursed via bank transfer");
        h2Store.savePayoutBatch(batch1);

        // Permanent payout ledger must survive active runtime clearAll()
        h2Store.getH2Database().clearAll();

        RuntimeStateStore reopened = new RuntimeStateStore(tempDir, CrowdOSProperties.StorageType.H2);
        V18Models.PayoutBatchRecord loaded1 = reopened.findPayoutBatch("PAY-2026-001").orElseThrow();
        assertEquals("PAID", loaded1.getStatus());
        assertEquals("ws-field", loaded1.getWorkspaceId());
        assertEquals("CMP-01", loaded1.getCampaignId());
        assertEquals(Long.valueOf(30_000L), loaded1.getPaidAt());
        assertEquals("finance-lead", loaded1.getPaidBy());
        assertEquals("Disbursed via bank transfer", loaded1.getNotes());
        assertEquals(2, loaded1.getWorkerCount());
        assertEquals(3, loaded1.getSubmissionCount());
        assertEquals(65.5, loaded1.getTotalAmount(), 1e-6);
        assertEquals(2, loaded1.getItems().size());
        assertEquals("W-101", loaded1.getItems().get(0).getParticipantId());
        assertEquals("EXPERT", loaded1.getItems().get(0).getWorkerTier());
        assertEquals(Arrays.asList("SUB-1", "SUB-2"), loaded1.getItems().get(0).getSubmissionIds());

        assertTrue(reopened.deletePayoutBatch("PAY-2026-002"));
        assertFalse(reopened.findPayoutBatch("PAY-2026-002").isPresent());
        assertEquals(1, reopened.listPayoutBatches().size());

        // 2. MEMORY fallback consistency
        RuntimeStateStore memStore = new RuntimeStateStore((Path) null, CrowdOSProperties.StorageType.MEMORY);
        memStore.savePayoutBatch(batch1);
        memStore.savePayoutBatch(batch2);
        assertEquals(2, memStore.listPayoutBatches().size());
        assertEquals(1, memStore.listPayoutBatches("ws-field").size());
        assertEquals("PAID", memStore.findPayoutBatch("PAY-2026-001").orElseThrow().getStatus());
        assertTrue(memStore.deletePayoutBatch("PAY-2026-001"));
        assertEquals(1, memStore.listPayoutBatches().size());

        // 3. PostgreSQL dialect compatibility via H2 MODE=PostgreSQL (CLOB -> TEXT)
        String pgUrl = "jdbc:h2:mem:v18_pg_payout_" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        try (H2RuntimeDatabase pgDb = H2RuntimeDatabase.forPostgres(tempDir.resolve("pg18"), pgUrl, "sa", "")) {
            assertTrue(pgDb.isPostgresDialect());
            assertTrue(pgDb.isPooled());
            pgDb.savePayoutBatch(batch1);
            pgDb.savePayoutBatch(batch2);
            assertEquals(2, pgDb.listPayoutBatches(null).size());
            assertEquals(1, pgDb.listPayoutBatches("ws-field").size());
            V18Models.PayoutBatchRecord pgLoaded = pgDb.findPayoutBatch("PAY-2026-001").orElseThrow();
            assertEquals(2, pgLoaded.getItems().size());
            assertEquals(65.5, pgLoaded.getTotalAmount(), 1e-6);
            assertTrue(pgDb.deletePayoutBatch("PAY-2026-001"));
            assertEquals(1, pgDb.listPayoutBatches().size());
        }
    }

    @Test
    void schemaV8UpgradesIdempotentlyToV9AuditLogsAndPayoutExtensionsSurviveReopenAndPostgres(
            @TempDir Path tempDir) throws Exception {
        Class.forName("org.h2.Driver");
        String normalizedBase = tempDir.toAbsolutePath().normalize()
                .resolve(H2RuntimeDatabase.DATABASE_BASE_NAME)
                .toString()
                .replace('\\', '/');
        String jdbcUrl = "jdbc:h2:file:" + normalizedBase + ";AUTO_SERVER=FALSE;WRITE_DELAY=0";

        // 1. Seed a legacy Schema v8 crowdos_payout_batches table (14 columns, no v9 columns or v9 tables)
        try (Connection conn = DriverManager.getConnection(jdbcUrl, "sa", "");
             Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE crowdos_payout_batches ("
                    + "batch_id VARCHAR(64) PRIMARY KEY, workspace_id VARCHAR(64) NOT NULL, "
                    + "campaign_id VARCHAR(64), title VARCHAR(255) NOT NULL, notes VARCHAR(1024), "
                    + "status VARCHAR(32) NOT NULL, created_by VARCHAR(128), created_at BIGINT NOT NULL, "
                    + "paid_at BIGINT, paid_by VARCHAR(128), worker_count INT NOT NULL, "
                    + "submission_count INT NOT NULL, total_amount DOUBLE PRECISION NOT NULL, "
                    + "items_json CLOB NOT NULL)");
            st.execute("INSERT INTO crowdos_payout_batches VALUES ("
                    + "'PAY-V8-LEGACY', 'ws-default', 'CMP-01', 'Legacy v1.8.2 Batch', 'pre-v9', "
                    + "'LOCKED', 'admin', 10000, NULL, NULL, 1, 2, 55.0, '[]')");
        }

        // 2. Open Schema v9 database on top of v8 directory -> must upgrade idempotently
        H2RuntimeDatabase db1 = new H2RuntimeDatabase(tempDir);
        assertEquals(9, H2RuntimeDatabase.CURRENT_SCHEMA_VERSION);
        assertNotNull(db1.getConnectionManager());
        assertTrue(db1.findPayoutBatch("PAY-V8-LEGACY").isPresent(),
                "Legacy v8 payout batch row must survive v8->v9 migration");

        // Verify all 7 new payout_batches columns + 3 new v9 tables exist and accept writes
        try (Connection conn = db1.getConnectionManager().openConnection();
             Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery(
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA='PUBLIC'")) {
                assertTrue(rs.next());
                assertEquals(21, rs.getInt(1), "Expected 21 tables after Schema v8->v9 migration");
            }
            st.executeUpdate("UPDATE crowdos_payout_batches SET gateway_id='MOCK_SANDBOX', "
                    + "idempotency_key='idem-v9-001', approved_by='admin2', approved_at=12000, "
                    + "receipt_media_id='M-REC-1', gateway_tx_id='TX-9001', failure_reason=NULL "
                    + "WHERE batch_id='PAY-V8-LEGACY'");
            st.executeUpdate("INSERT INTO crowdos_worker_payout_profiles "
                    + "(participant_id, workspace_id, payout_method, account_name, account_number_enc, "
                    + "account_masked, bank_or_school_unit, qr_media_id, updated_at) "
                    + "VALUES ('W-901', 'ws-default', 'ALIPAY', 'Zhang San', 'ENC-CIPHER', "
                    + "'138****5678', 'NWPU', 'M-QR-1', 13000)");
            st.executeUpdate("INSERT INTO crowdos_withdrawal_requests "
                    + "(request_id, workspace_id, participant_id, amount_cny, status, payout_batch_id, "
                    + "note, created_at, processed_at, processed_by) "
                    + "VALUES ('WD-901', 'ws-default', 'W-901', 42.5, 'PENDING', NULL, 'Campus payout', 14000, NULL, NULL)");
        }

        // 3. Persist audit logs, verify clearAll() preserves them, and reopen fresh DB handle (idempotent second run)
        V183GovernanceModels.AuditLogRecord a1 = new V183GovernanceModels.AuditLogRecord();
        a1.setAuditId("AUD-9001");
        a1.setWorkspaceId("ws-default");
        a1.setActorUserId("U-ADMIN");
        a1.setActorUsername("admin");
        a1.setActorRole("ADMIN");
        a1.setAction("TASK_CREATE");
        a1.setTargetType("TASK");
        a1.setTargetId("T-1");
        a1.setSummary("Created task T-1");
        a1.setClientIp("127.0.0.1");
        a1.setCreatedAt(15000L);
        db1.saveAuditLog(a1);

        V183GovernanceModels.AuditLogRecord a2 = new V183GovernanceModels.AuditLogRecord();
        a2.setAuditId("AUD-9002");
        a2.setWorkspaceId("ws-guest-12345678");
        a2.setActorUserId("U-MEM");
        a2.setActorUsername("alice");
        a2.setActorRole("MEMBER");
        a2.setAction("TASK_DELETE");
        a2.setTargetType("TASK");
        a2.setTargetId("T-2");
        a2.setSummary("Soft-deleted task T-2");
        a2.setClientIp("127.0.0.1");
        a2.setCreatedAt(16000L);
        db1.saveAuditLog(a2);

        db1.clearAll();

        H2RuntimeDatabase reopened = new H2RuntimeDatabase(tempDir);
        assertEquals(2, reopened.listAuditLogs(null, null, null, 50).size());
        assertEquals("AUD-9002", reopened.listAuditLogs(null, null, null, 50).get(0).getAuditId());
        assertEquals(1, reopened.listAuditLogs("ws-default", "TASK_CREATE", "admin", 50).size());
        assertEquals(1, reopened.deleteAuditLogsByWorkspace("ws-guest-12345678"));
        assertEquals(1, reopened.listAuditLogs(null, null, null, 50).size());

        try (Connection conn = reopened.getConnectionManager().openConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT gateway_id, idempotency_key, approved_by, receipt_media_id, gateway_tx_id "
                             + "FROM crowdos_payout_batches WHERE batch_id='PAY-V8-LEGACY'")) {
            assertTrue(rs.next());
            assertEquals("MOCK_SANDBOX", rs.getString("gateway_id"));
            assertEquals("idem-v9-001", rs.getString("idempotency_key"));
            assertEquals("admin2", rs.getString("approved_by"));
            assertEquals("M-REC-1", rs.getString("receipt_media_id"));
            assertEquals("TX-9001", rs.getString("gateway_tx_id"));
        }

        // 4. PostgreSQL dialect compatibility via H2 MODE=PostgreSQL (CLOB -> TEXT)
        String pgUrl = "jdbc:h2:mem:v183_pg_schema9_" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        try (H2RuntimeDatabase pgDb = H2RuntimeDatabase.forPostgres(tempDir.resolve("pg183"), pgUrl, "sa", "")) {
            assertTrue(pgDb.isPostgresDialect());
            pgDb.saveAuditLog(a1);
            assertEquals(1, pgDb.listAuditLogs("ws-default", "TASK_CREATE", null, 10).size());
        }
    }
}
