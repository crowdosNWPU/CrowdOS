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
package cn.crowdos.server.persistence;

import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.TrajectoryPoint;
import cn.crowdos.server.service.MediaStorageProvider;
import cn.crowdos.server.service.StoredMediaPayload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * JDBC repository managing core live runtime snapshots ({@code crowdos_runtime_snapshot}),
 * structured media metadata plus atomic local disk / external storage / legacy v2 BLOB fallback
 * ({@code crowdos_media}), worker trajectories ({@code crowdos_trajectories}), and active-state
 * cleanup operations.
 */
public class CoreStateMediaRepository {

    public static final String SNAPSHOT_KEY_CURRENT = "CURRENT";

    private static final Logger LOGGER = LoggerFactory.getLogger(CoreStateMediaRepository.class);

    private final JdbcConnectionManager connectionManager;

    public CoreStateMediaRepository(JdbcConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    // -------------------------------------------------------------------------
    // Runtime Snapshot
    // -------------------------------------------------------------------------

    public void saveSnapshotJson(String json, long savedAt) {
        if (json == null) {
            throw new IllegalArgumentException("Snapshot JSON must not be null");
        }
        long ts = savedAt > 0L ? savedAt : System.currentTimeMillis();
        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement updatePs = conn.prepareStatement(
                    "UPDATE crowdos_runtime_snapshot "
                            + "SET schema_version = ?, saved_at = ?, state_json = ? "
                            + "WHERE snapshot_key = ?")) {
                updatePs.setInt(1, JdbcSchemaMigrator.CURRENT_SCHEMA_VERSION);
                updatePs.setLong(2, ts);
                updatePs.setString(3, json);
                updatePs.setString(4, SNAPSHOT_KEY_CURRENT);
                updated = updatePs.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement insertPs = conn.prepareStatement(
                        "INSERT INTO crowdos_runtime_snapshot "
                                + "(snapshot_key, schema_version, saved_at, state_json) "
                                + "VALUES (?, ?, ?, ?)")) {
                    insertPs.setString(1, SNAPSHOT_KEY_CURRENT);
                    insertPs.setInt(2, JdbcSchemaMigrator.CURRENT_SCHEMA_VERSION);
                    insertPs.setLong(3, ts);
                    insertPs.setString(4, json);
                    insertPs.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save runtime snapshot to H2: " + ex.getMessage(), ex);
        }
    }

    public Optional<String> loadSnapshotJson() {
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT state_json FROM crowdos_runtime_snapshot WHERE snapshot_key = ?")) {
            ps.setString(1, SNAPSHOT_KEY_CURRENT);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String json = rs.getString(1);
                    if (json != null && !json.trim().isEmpty()) {
                        return Optional.of(json);
                    }
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            LOGGER.warn("Failed to load runtime snapshot from H2 {}: {}",
                    connectionManager.getJdbcUrl(), ex.getMessage());
            return Optional.empty();
        }
    }

    // -------------------------------------------------------------------------
    // Media Metadata + Atomic Disk Storage (with Legacy v2 BLOB Fallback)
    // -------------------------------------------------------------------------

    public void saveMedia(MediaItemView meta, byte[] bytes) {
        if (meta == null || meta.getId() == null || meta.getId().trim().isEmpty()) {
            throw new IllegalArgumentException("MediaItemView with non-blank id is required");
        }
        if (bytes == null) {
            throw new IllegalArgumentException("Media binary payload must not be null");
        }
        String mediaId = meta.getId().trim();
        String contentType = JdbcHelper.trimToMax(meta.getContentType(), 64);
        if (contentType == null) {
            contentType = "application/octet-stream";
        }
        String relativeFilePath = writeMediaBytesToDisk(mediaId, contentType, bytes);
        saveMediaMetadataRow(meta, bytes.length, relativeFilePath);
    }

    public void saveMediaWithExternalRef(MediaItemView meta, int sizeBytes, String storageRef) {
        if (meta == null || meta.getId() == null || meta.getId().trim().isEmpty()) {
            throw new IllegalArgumentException("MediaItemView with non-blank id is required");
        }
        if (storageRef == null || storageRef.trim().isEmpty()) {
            throw new IllegalArgumentException("storageRef must not be null or blank");
        }
        saveMediaMetadataRow(meta, Math.max(0, sizeBytes), JdbcHelper.trimToMax(storageRef, 512));
    }

    private void saveMediaMetadataRow(MediaItemView meta, int sizeBytes, String filePath) {
        String mediaId = meta.getId().trim();
        String campaignId = JdbcHelper.trimToMax(meta.getCampaignId(), 64);
        String taskId = JdbcHelper.trimToMax(meta.getTaskId(), 64);
        String participantId = JdbcHelper.trimToMax(meta.getParticipantId(), 64);
        String fileName = JdbcHelper.trimToMax(meta.getFileName(), 255);
        String contentType = JdbcHelper.trimToMax(meta.getContentType(), 64);
        if (contentType == null) {
            contentType = "application/octet-stream";
        }
        String caption = JdbcHelper.trimToMax(meta.getCaption(), 512);
        long createdAt = meta.getCreatedAt() > 0L ? meta.getCreatedAt() : System.currentTimeMillis();
        String sha256 = JdbcHelper.trimToMax(meta.getSha256(), 64);
        String exifDevice = JdbcHelper.trimToMax(meta.getExifDevice(), 128);
        String exifSource = JdbcHelper.trimToMax(meta.getExifSource(), 32);

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement updatePs = conn.prepareStatement(
                    "UPDATE crowdos_media "
                            + "SET campaign_id = ?, task_id = ?, participant_id = ?, file_name = ?, "
                            + "content_type = ?, size_bytes = ?, img_width = ?, img_height = ?, "
                            + "caption = ?, created_at = ?, file_path = ?, payload_bytes = NULL, "
                            + "sha256 = ?, exif_taken_at = ?, exif_lat = ?, exif_lng = ?, "
                            + "exif_device = ?, exif_source = ? "
                            + "WHERE media_id = ?")) {
                JdbcHelper.setNullableString(updatePs, 1, campaignId);
                JdbcHelper.setNullableString(updatePs, 2, taskId);
                JdbcHelper.setNullableString(updatePs, 3, participantId);
                JdbcHelper.setNullableString(updatePs, 4, fileName);
                updatePs.setString(5, contentType);
                updatePs.setInt(6, sizeBytes);
                JdbcHelper.setNullableInt(updatePs, 7, meta.getWidth());
                JdbcHelper.setNullableInt(updatePs, 8, meta.getHeight());
                JdbcHelper.setNullableString(updatePs, 9, caption);
                updatePs.setLong(10, createdAt);
                updatePs.setString(11, filePath);
                JdbcHelper.setNullableString(updatePs, 12, sha256);
                JdbcHelper.setNullableLong(updatePs, 13, meta.getExifTakenAt());
                JdbcHelper.setNullableDouble(updatePs, 14, meta.getExifLat());
                JdbcHelper.setNullableDouble(updatePs, 15, meta.getExifLng());
                JdbcHelper.setNullableString(updatePs, 16, exifDevice);
                JdbcHelper.setNullableString(updatePs, 17, exifSource);
                updatePs.setString(18, mediaId);
                updated = updatePs.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement insertPs = conn.prepareStatement(
                        "INSERT INTO crowdos_media "
                                + "(media_id, campaign_id, task_id, participant_id, file_name, content_type, "
                                + "size_bytes, img_width, img_height, caption, created_at, file_path, payload_bytes, "
                                + "sha256, exif_taken_at, exif_lat, exif_lng, exif_device, exif_source) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, ?)")) {
                    insertPs.setString(1, mediaId);
                    JdbcHelper.setNullableString(insertPs, 2, campaignId);
                    JdbcHelper.setNullableString(insertPs, 3, taskId);
                    JdbcHelper.setNullableString(insertPs, 4, participantId);
                    JdbcHelper.setNullableString(insertPs, 5, fileName);
                    insertPs.setString(6, contentType);
                    insertPs.setInt(7, sizeBytes);
                    JdbcHelper.setNullableInt(insertPs, 8, meta.getWidth());
                    JdbcHelper.setNullableInt(insertPs, 9, meta.getHeight());
                    JdbcHelper.setNullableString(insertPs, 10, caption);
                    insertPs.setLong(11, createdAt);
                    insertPs.setString(12, filePath);
                    JdbcHelper.setNullableString(insertPs, 13, sha256);
                    JdbcHelper.setNullableLong(insertPs, 14, meta.getExifTakenAt());
                    JdbcHelper.setNullableDouble(insertPs, 15, meta.getExifLat());
                    JdbcHelper.setNullableDouble(insertPs, 16, meta.getExifLng());
                    JdbcHelper.setNullableString(insertPs, 17, exifDevice);
                    JdbcHelper.setNullableString(insertPs, 18, exifSource);
                    insertPs.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save media " + mediaId + " to H2: " + ex.getMessage(), ex);
        }
    }

    public boolean updateMediaAttachment(String mediaId, String taskId, String participantId) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            return false;
        }
        String trimmedId = mediaId.trim();
        String trimmedTaskId = JdbcHelper.trimToMax(taskId, 64);
        String trimmedParticipantId = JdbcHelper.trimToMax(participantId, 64);

        try (Connection conn = connectionManager.openConnection()) {
            if (trimmedParticipantId != null) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE crowdos_media SET task_id = ?, participant_id = ? WHERE media_id = ?")) {
                    JdbcHelper.setNullableString(ps, 1, trimmedTaskId);
                    ps.setString(2, trimmedParticipantId);
                    ps.setString(3, trimmedId);
                    return ps.executeUpdate() > 0;
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_media SET task_id = ? WHERE media_id = ?")) {
                JdbcHelper.setNullableString(ps, 1, trimmedTaskId);
                ps.setString(2, trimmedId);
                return ps.executeUpdate() > 0;
            }
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to update media attachment " + trimmedId + " in H2: " + ex.getMessage(), ex
            );
        }
    }

    public int assignCampaignToActiveMedia(String campaignId) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        if (cleanCampaign == null) {
            return 0;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_media SET campaign_id = ? WHERE campaign_id IS NULL")) {
            ps.setString(1, cleanCampaign);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to assign campaign " + cleanCampaign + " to media rows: " + ex.getMessage(), ex
            );
        }
    }

    public Optional<StoredMediaPayload> loadMedia(String mediaId, MediaStorageProvider provider) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT media_id, campaign_id, task_id, participant_id, file_name, content_type, "
                             + "size_bytes, img_width, img_height, caption, created_at, file_path, payload_bytes, "
                             + "sha256, exif_taken_at, exif_lat, exif_lng, exif_device, exif_source "
                             + "FROM crowdos_media WHERE media_id = ?")) {
            ps.setString(1, mediaId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    MediaItemView meta = mapMediaMetadata(rs);
                    String filePath = rs.getString("file_path");
                    byte[] payload = null;
                    if (provider != null && filePath != null && !filePath.trim().isEmpty()) {
                        payload = provider.load(filePath);
                    }
                    if (payload == null) {
                        payload = readDiskMediaIfPresent(filePath);
                    }
                    if (payload == null) {
                        payload = rs.getBytes("payload_bytes");
                    }
                    if (payload == null) {
                        return Optional.empty();
                    }
                    return Optional.of(new StoredMediaPayload(meta, payload));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to load media " + mediaId + " from H2: " + ex.getMessage(), ex);
        }
    }

    public List<String> listActiveMediaRefs() {
        List<String> refs = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT file_path FROM crowdos_media WHERE campaign_id IS NULL AND file_path IS NOT NULL");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String ref = rs.getString(1);
                if (ref != null && !ref.trim().isEmpty()) {
                    refs.add(ref.trim());
                }
            }
            return refs;
        } catch (SQLException ex) {
            LOGGER.warn("Failed to list active media refs from H2: {}", ex.getMessage());
            return refs;
        }
    }

    public List<MediaItemView> listAllMediaMetadata() {
        return listMediaMetadata(null, null, false);
    }

    public List<MediaItemView> listActiveMediaMetadata() {
        return listMediaMetadata(null, null, true);
    }

    public List<MediaItemView> listMediaMetadata(String campaignId, String taskId) {
        return listMediaMetadata(campaignId, taskId, false);
    }

    public Optional<MediaItemView> findFirstMediaBySha256(String sha256, String excludeMediaId) {
        String cleanHash = JdbcHelper.trimToMax(sha256, 64);
        if (cleanHash == null) {
            return Optional.empty();
        }
        String cleanExclude = JdbcHelper.trimToMax(excludeMediaId, 64);
        String sql = cleanExclude == null
                ? "SELECT media_id, campaign_id, task_id, participant_id, file_name, content_type, size_bytes, "
                        + "img_width, img_height, caption, created_at, sha256, exif_taken_at, exif_lat, exif_lng, "
                        + "exif_device, exif_source FROM crowdos_media WHERE sha256 = ? "
                        + "ORDER BY created_at ASC, media_id ASC"
                : "SELECT media_id, campaign_id, task_id, participant_id, file_name, content_type, size_bytes, "
                        + "img_width, img_height, caption, created_at, sha256, exif_taken_at, exif_lat, exif_lng, "
                        + "exif_device, exif_source FROM crowdos_media WHERE sha256 = ? AND media_id <> ? "
                        + "ORDER BY created_at ASC, media_id ASC";
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, cleanHash);
            if (cleanExclude != null) {
                ps.setString(2, cleanExclude);
            }
            ps.setMaxRows(1);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapMediaMetadata(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to query duplicate media by sha256 in H2: " + ex.getMessage(), ex);
        }
    }

    private List<MediaItemView> listMediaMetadata(String campaignId, String taskId, boolean activeOnly) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        String cleanTask = JdbcHelper.trimToMax(taskId, 64);
        StringBuilder sql = new StringBuilder(
                "SELECT media_id, campaign_id, task_id, participant_id, file_name, content_type, size_bytes, "
                        + "img_width, img_height, caption, created_at, sha256, exif_taken_at, exif_lat, exif_lng, "
                        + "exif_device, exif_source FROM crowdos_media WHERE 1=1"
        );
        List<String> params = new ArrayList<>();
        if (activeOnly) {
            sql.append(" AND campaign_id IS NULL");
        } else if (cleanCampaign != null) {
            sql.append(" AND campaign_id = ?");
            params.add(cleanCampaign);
        }
        if (cleanTask != null) {
            sql.append(" AND task_id = ?");
            params.add(cleanTask);
        }
        sql.append(" ORDER BY created_at DESC, media_id DESC");

        List<MediaItemView> items = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapMediaMetadata(rs));
                }
            }
            return items;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list media metadata from H2: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // Trajectories
    // -------------------------------------------------------------------------

    public void appendTrajectoryPoint(TrajectoryPoint pt) {
        if (pt == null || pt.getParticipantId() == null || pt.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("TrajectoryPoint with non-blank participantId is required");
        }
        String participantId = JdbcHelper.trimToMax(pt.getParticipantId(), 64);
        String source = JdbcHelper.trimToMax(pt.getSource(), 32);
        if (source == null) {
            source = "GPS";
        }
        long recordedAt = pt.getTimestamp() > 0L ? pt.getTimestamp() : System.currentTimeMillis();

        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO crowdos_trajectories "
                             + "(participant_id, coord_x, coord_y, gps_lat, gps_lng, accuracy, speed, "
                             + "point_source, recorded_at) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, participantId);
            ps.setDouble(2, pt.getX());
            ps.setDouble(3, pt.getY());
            JdbcHelper.setNullableDouble(ps, 4, pt.getLat());
            JdbcHelper.setNullableDouble(ps, 5, pt.getLng());
            JdbcHelper.setNullableDouble(ps, 6, pt.getAccuracy());
            JdbcHelper.setNullableDouble(ps, 7, pt.getSpeed());
            ps.setString(8, source);
            ps.setLong(9, recordedAt);
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to append trajectory point for " + participantId + " in H2: " + ex.getMessage(), ex
            );
        }
    }

    public Map<String, List<TrajectoryPoint>> loadAllTrajectories(int limitPerParticipant) {
        Map<String, List<TrajectoryPoint>> grouped = new LinkedHashMap<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT participant_id, coord_x, coord_y, gps_lat, gps_lng, accuracy, speed, "
                             + "point_source, recorded_at "
                             + "FROM crowdos_trajectories "
                             + "ORDER BY recorded_at ASC, seq_id ASC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String pid = rs.getString("participant_id");
                TrajectoryPoint pt = new TrajectoryPoint(
                        pid,
                        rs.getDouble("coord_x"),
                        rs.getDouble("coord_y"),
                        JdbcHelper.readNullableDouble(rs, "gps_lat"),
                        JdbcHelper.readNullableDouble(rs, "gps_lng"),
                        JdbcHelper.readNullableDouble(rs, "accuracy"),
                        JdbcHelper.readNullableDouble(rs, "speed"),
                        rs.getString("point_source"),
                        rs.getLong("recorded_at")
                );
                List<TrajectoryPoint> list = grouped.get(pid);
                if (list == null) {
                    list = new ArrayList<>();
                    grouped.put(pid, list);
                }
                list.add(pt);
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to load trajectories from H2: " + ex.getMessage(), ex);
        }

        if (limitPerParticipant > 0) {
            for (Map.Entry<String, List<TrajectoryPoint>> entry : grouped.entrySet()) {
                List<TrajectoryPoint> pts = entry.getValue();
                if (pts.size() > limitPerParticipant) {
                    entry.setValue(new ArrayList<>(pts.subList(pts.size() - limitPerParticipant, pts.size())));
                }
            }
        }
        return grouped;
    }

    public int deleteParticipantTrajectory(String participantId) {
        String cleanPid = JdbcHelper.trimToMax(participantId, 64);
        if (cleanPid == null) {
            return 0;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "DELETE FROM crowdos_trajectories WHERE participant_id = ?")) {
            ps.setString(1, cleanPid);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to delete trajectories for participant in H2: " + ex.getMessage(), ex
            );
        }
    }

    // -------------------------------------------------------------------------
    // Reset / Cleanup (Preserves Permanent Campaign Archives)
    // -------------------------------------------------------------------------

    public void clearFieldTables() {
        List<String> activeFiles = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT file_path FROM crowdos_media WHERE campaign_id IS NULL AND file_path IS NOT NULL");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    activeFiles.add(rs.getString(1));
                }
            }
            try (Statement st = conn.createStatement()) {
                st.executeUpdate("DELETE FROM crowdos_media WHERE campaign_id IS NULL");
                st.executeUpdate("DELETE FROM crowdos_trajectories");
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to clear field tables in H2: " + ex.getMessage(), ex);
        }
        deleteRelativeMediaFiles(activeFiles);
    }

    public void clearAll() {
        List<String> activeFiles = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT file_path FROM crowdos_media WHERE campaign_id IS NULL AND file_path IS NOT NULL");
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    activeFiles.add(rs.getString(1));
                }
            }
            try (Statement st = conn.createStatement()) {
                st.executeUpdate("DELETE FROM crowdos_runtime_snapshot");
                st.executeUpdate("DELETE FROM crowdos_media WHERE campaign_id IS NULL");
                st.executeUpdate("DELETE FROM crowdos_trajectories");
                st.executeUpdate("DELETE FROM crowdos_task_groups WHERE campaign_id IS NULL");
                st.executeUpdate("DELETE FROM crowdos_task_bundles WHERE campaign_id IS NULL");
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to clear H2 database tables: " + ex.getMessage(), ex);
        }
        deleteRelativeMediaFiles(activeFiles);
    }

    // -------------------------------------------------------------------------
    // Disk Media I/O & Row Mapping Helpers
    // -------------------------------------------------------------------------

    private String writeMediaBytesToDisk(String mediaId, String contentType, byte[] bytes) {
        Path mediaDir = connectionManager.getMediaDir();
        String safeStem = sanitizeMediaFileStem(mediaId);
        String ext = extensionForMime(contentType);
        String fileName = safeStem + ext;
        Path target = mediaDir.resolve(fileName).normalize();
        if (!target.startsWith(mediaDir)) {
            throw new IllegalArgumentException("Unsafe media file path rejected for id: " + mediaId);
        }

        Path tempFile = null;
        try {
            if (!Files.exists(mediaDir)) {
                Files.createDirectories(mediaDir);
            }
            tempFile = Files.createTempFile(mediaDir, safeStem + ".", ".tmp");
            Files.write(tempFile, bytes);
            try {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFallback) {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
            tempFile = null;
            return JdbcConnectionManager.MEDIA_DIR_NAME + "/" + fileName;
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to write media file " + target + ": " + ex.getMessage(), ex);
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            }
        }
    }

    private byte[] readDiskMediaIfPresent(String relativeFilePath) {
        if (relativeFilePath == null || relativeFilePath.trim().isEmpty()) {
            return null;
        }
        String normalized = relativeFilePath.trim().replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains("..")) {
            LOGGER.warn("Rejected suspicious media file_path: {}", relativeFilePath);
            return null;
        }
        Path storageDir = connectionManager.getStorageDir();
        Path resolved = storageDir.resolve(normalized).normalize();
        if (!resolved.startsWith(storageDir)) {
            LOGGER.warn("Rejected path-traversal media file_path: {}", relativeFilePath);
            return null;
        }
        if (!Files.isRegularFile(resolved)) {
            return null;
        }
        try {
            return Files.readAllBytes(resolved);
        } catch (IOException ex) {
            LOGGER.warn("Failed to read media file {}: {}", resolved, ex.getMessage());
            return null;
        }
    }

    private void deleteRelativeMediaFiles(List<String> relativePaths) {
        if (relativePaths == null || relativePaths.isEmpty()) {
            return;
        }
        Path storageDir = connectionManager.getStorageDir();
        Path mediaDir = connectionManager.getMediaDir();
        for (String rel : relativePaths) {
            if (rel == null || rel.trim().isEmpty()) {
                continue;
            }
            Path resolved = storageDir.resolve(rel.trim().replace('\\', '/')).normalize();
            if (resolved.startsWith(mediaDir) && Files.isRegularFile(resolved)) {
                try {
                    Files.deleteIfExists(resolved);
                } catch (IOException ignored) {
                    // Best-effort file cleanup
                }
            }
        }
    }

    private static MediaItemView mapMediaMetadata(ResultSet rs) throws SQLException {
        MediaItemView view = new MediaItemView();
        String id = rs.getString("media_id");
        view.setId(id);
        view.setCampaignId(rs.getString("campaign_id"));
        view.setTaskId(rs.getString("task_id"));
        view.setParticipantId(rs.getString("participant_id"));
        view.setFileName(rs.getString("file_name"));
        view.setContentType(rs.getString("content_type"));
        view.setSizeBytes(rs.getInt("size_bytes"));
        view.setWidth(JdbcHelper.readNullableInt(rs, "img_width"));
        view.setHeight(JdbcHelper.readNullableInt(rs, "img_height"));
        view.setCaption(rs.getString("caption"));
        view.setCreatedAt(rs.getLong("created_at"));
        view.setUrl("/api/v1/media/" + id);
        view.setSha256(rs.getString("sha256"));
        view.setExifTakenAt(JdbcHelper.readNullableLong(rs, "exif_taken_at"));
        view.setExifLat(JdbcHelper.readNullableDouble(rs, "exif_lat"));
        view.setExifLng(JdbcHelper.readNullableDouble(rs, "exif_lng"));
        view.setExifDevice(rs.getString("exif_device"));
        view.setExifSource(rs.getString("exif_source"));
        return view;
    }

    private static String sanitizeMediaFileStem(String mediaId) {
        StringBuilder sb = new StringBuilder(mediaId.length());
        for (int i = 0; i < mediaId.length(); i++) {
            char c = mediaId.charAt(i);
            if ((c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '-'
                    || c == '_') {
                sb.append(c);
            }
        }
        if (sb.length() == 0) {
            throw new IllegalArgumentException("Invalid mediaId: " + mediaId);
        }
        return sb.toString();
    }

    private static String extensionForMime(String contentType) {
        if (contentType == null) {
            return ".bin";
        }
        String lower = contentType.trim().toLowerCase(Locale.ROOT);
        if ("image/jpeg".equals(lower)) {
            return ".jpg";
        }
        if ("image/png".equals(lower)) {
            return ".png";
        }
        if ("image/webp".equals(lower)) {
            return ".webp";
        }
        return ".bin";
    }
}
