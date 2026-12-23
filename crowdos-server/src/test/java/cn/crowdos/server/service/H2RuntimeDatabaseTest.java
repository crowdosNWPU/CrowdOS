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

import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.TrajectoryPoint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
 * Unit tests for {@link H2RuntimeDatabase} covering snapshot CLOB persistence, media BLOB
 * CRUD & linking, bounded trajectory queries, table clearing, and reopen recovery on
 * {@link TempDir} without Windows file-lock leaks.
 */
class H2RuntimeDatabaseTest {

    @Test
    void snapshotMediaTrajectoriesPersistReopenAndClearWithoutLocks(@TempDir Path tempDir) {
        H2RuntimeDatabase db1 = new H2RuntimeDatabase(tempDir);
        assertTrue(db1.getJdbcUrl().contains("AUTO_SERVER=FALSE"));
        assertFalse(db1.getJdbcUrl().contains("DB_CLOSE_DELAY"));
        assertTrue(Files.exists(db1.getDatabaseFile()), "Expected crowdos-h2.mv.db to exist");

        // 1. Snapshot save, overwrite, and load
        assertFalse(db1.loadSnapshotJson().isPresent());
        db1.saveSnapshotJson("{\"activeAlgorithm\":\"DefaultAlgo\",\"stepNumber\":1}", 1000L);
        assertEquals("{\"activeAlgorithm\":\"DefaultAlgo\",\"stepNumber\":1}", db1.loadSnapshotJson().get());

        db1.saveSnapshotJson("{\"activeAlgorithm\":\"RobustTA\",\"stepNumber\":5}", 2000L);
        assertEquals("{\"activeAlgorithm\":\"RobustTA\",\"stepNumber\":5}", db1.loadSnapshotJson().get());

        // 2. Media BLOB save, link update, load, and metadata listing (newest first)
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

        assertTrue(db1.updateMediaAttachment("M-H2-001", "T-1", "W-1"));
        assertFalse(db1.updateMediaAttachment("M-MISSING", "T-1", "W-1"));

        Optional<StoredMediaPayload> loadedM1 = db1.loadMedia("M-H2-001");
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

        // 5. Clear all tables and confirm empty state
        db2.clearAll();
        assertFalse(db2.loadSnapshotJson().isPresent());
        assertTrue(db2.listAllMediaMetadata().isEmpty());
        assertTrue(db2.loadAllTrajectories(10).isEmpty());
        assertNotNull(db2.getStorageDir());
    }
}
