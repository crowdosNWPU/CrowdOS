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

import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.FormFieldSpec;
import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.TrajectoryPoint;
import cn.crowdos.server.model.UserAccountRecord;
import cn.crowdos.server.model.WorkerProfileResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Embedded H2 2.x persistence backend (Schema v3) using plain JDK JDBC {@link DriverManager}.
 *
 * <p>Stores CrowdOS runtime state snapshots ({@code crowdos_runtime_snapshot}), structured media
 * metadata ({@code crowdos_media}) with atomic disk files under {@code ${storageDir}/media/}
 * (falling back cleanly to legacy v2 {@code payload_bytes} BLOB rows when present), continuous
 * trajectories ({@code crowdos_trajectories}), and permanent M9 archive tables:
 * {@code crowdos_campaigns}, {@code crowdos_worker_profiles}, {@code crowdos_submission_reviews},
 * and {@code crowdos_experiment_runs}.</p>
 *
 * <p>Uses {@code AUTO_SERVER=FALSE} without {@code DB_CLOSE_DELAY=-1} and opens/closes every
 * JDBC {@link Connection} inside {@code synchronized} {@code try-with-resources} blocks so
 * {@code .mv.db} file locks are released immediately (preventing Windows {@code @TempDir}
 * cleanup lock failures).</p>
 */
public class H2RuntimeDatabase {

    public static final String DATABASE_BASE_NAME = "crowdos-h2";
    public static final String SNAPSHOT_KEY_CURRENT = "CURRENT";
    public static final String MEDIA_DIR_NAME = "media";
    public static final int CURRENT_SCHEMA_VERSION = 4;

    private static final Logger LOGGER = LoggerFactory.getLogger(H2RuntimeDatabase.class);
    private static final String H2_DRIVER_CLASS = "org.h2.Driver";
    private static final String DB_USER = "sa";
    private static final String DB_PASSWORD = "";
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private static final String DDL_RUNTIME_SNAPSHOT =
            "CREATE TABLE IF NOT EXISTS crowdos_runtime_snapshot ("
                    + "snapshot_key VARCHAR(64) PRIMARY KEY, "
                    + "schema_version INT NOT NULL, "
                    + "saved_at BIGINT NOT NULL, "
                    + "state_json CLOB NOT NULL"
                    + ")";

    private static final String DDL_MEDIA =
            "CREATE TABLE IF NOT EXISTS crowdos_media ("
                    + "media_id VARCHAR(64) PRIMARY KEY, "
                    + "campaign_id VARCHAR(64), "
                    + "task_id VARCHAR(64), "
                    + "participant_id VARCHAR(64), "
                    + "file_name VARCHAR(255), "
                    + "content_type VARCHAR(64) NOT NULL, "
                    + "size_bytes INT NOT NULL, "
                    + "img_width INT, "
                    + "img_height INT, "
                    + "caption VARCHAR(512), "
                    + "created_at BIGINT NOT NULL, "
                    + "file_path VARCHAR(512), "
                    + "payload_bytes BLOB"
                    + ")";

    private static final String DDL_MEDIA_MIGRATE_CAMPAIGN_ID =
            "ALTER TABLE crowdos_media ADD COLUMN IF NOT EXISTS campaign_id VARCHAR(64)";

    private static final String DDL_MEDIA_MIGRATE_FILE_PATH =
            "ALTER TABLE crowdos_media ADD COLUMN IF NOT EXISTS file_path VARCHAR(512)";

    private static final String DDL_MEDIA_MIGRATE_BLOB_NULLABLE =
            "ALTER TABLE crowdos_media ALTER COLUMN payload_bytes SET NULL";

    private static final String DDL_MEDIA_INDEX =
            "CREATE INDEX IF NOT EXISTS idx_media_campaign_task "
                    + "ON crowdos_media (campaign_id, task_id, created_at)";

    private static final String DDL_MEDIA_MIGRATE_SHA256 =
            "ALTER TABLE crowdos_media ADD COLUMN IF NOT EXISTS sha256 VARCHAR(64)";

    private static final String DDL_MEDIA_MIGRATE_EXIF_TAKEN =
            "ALTER TABLE crowdos_media ADD COLUMN IF NOT EXISTS exif_taken_at BIGINT";

    private static final String DDL_MEDIA_MIGRATE_EXIF_LAT =
            "ALTER TABLE crowdos_media ADD COLUMN IF NOT EXISTS exif_lat DOUBLE PRECISION";

    private static final String DDL_MEDIA_MIGRATE_EXIF_LNG =
            "ALTER TABLE crowdos_media ADD COLUMN IF NOT EXISTS exif_lng DOUBLE PRECISION";

    private static final String DDL_MEDIA_MIGRATE_EXIF_DEVICE =
            "ALTER TABLE crowdos_media ADD COLUMN IF NOT EXISTS exif_device VARCHAR(128)";

    private static final String DDL_MEDIA_MIGRATE_EXIF_SOURCE =
            "ALTER TABLE crowdos_media ADD COLUMN IF NOT EXISTS exif_source VARCHAR(32)";

    private static final String DDL_MEDIA_SHA256_INDEX =
            "CREATE INDEX IF NOT EXISTS idx_media_sha256 ON crowdos_media (sha256)";

    private static final String DDL_REVIEWS_MIGRATE_AI_STATUS =
            "ALTER TABLE crowdos_submission_reviews ADD COLUMN IF NOT EXISTS ai_review_status VARCHAR(32)";

    private static final String DDL_REVIEWS_MIGRATE_AI_SCORE =
            "ALTER TABLE crowdos_submission_reviews ADD COLUMN IF NOT EXISTS ai_review_score DOUBLE PRECISION";

    private static final String DDL_REVIEWS_MIGRATE_AI_SUMMARY =
            "ALTER TABLE crowdos_submission_reviews ADD COLUMN IF NOT EXISTS ai_review_summary VARCHAR(1024)";

    private static final String DDL_FORM_TEMPLATES =
            "CREATE TABLE IF NOT EXISTS crowdos_form_templates ("
                    + "template_id VARCHAR(64) PRIMARY KEY, "
                    + "name VARCHAR(255) NOT NULL, "
                    + "category VARCHAR(64) NOT NULL, "
                    + "description VARCHAR(1024), "
                    + "builtin BOOLEAN NOT NULL, "
                    + "default_geofence_meters DOUBLE PRECISION NOT NULL, "
                    + "default_verification_mode VARCHAR(32) NOT NULL, "
                    + "fields_json CLOB NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "updated_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_USERS =
            "CREATE TABLE IF NOT EXISTS crowdos_users ("
                    + "user_id VARCHAR(64) PRIMARY KEY, "
                    + "username VARCHAR(128) NOT NULL UNIQUE, "
                    + "display_name VARCHAR(255) NOT NULL, "
                    + "role VARCHAR(32) NOT NULL, "
                    + "password_hash VARCHAR(256) NOT NULL, "
                    + "password_salt VARCHAR(128) NOT NULL, "
                    + "bound_participant_id VARCHAR(64), "
                    + "enabled BOOLEAN NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "last_login_at BIGINT"
                    + ")";

    private static final String DDL_TRAJECTORIES =
            "CREATE TABLE IF NOT EXISTS crowdos_trajectories ("
                    + "seq_id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY, "
                    + "participant_id VARCHAR(64) NOT NULL, "
                    + "coord_x DOUBLE PRECISION NOT NULL, "
                    + "coord_y DOUBLE PRECISION NOT NULL, "
                    + "gps_lat DOUBLE PRECISION, "
                    + "gps_lng DOUBLE PRECISION, "
                    + "accuracy DOUBLE PRECISION, "
                    + "speed DOUBLE PRECISION, "
                    + "point_source VARCHAR(32) NOT NULL, "
                    + "recorded_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_TRAJECTORY_INDEX =
            "CREATE INDEX IF NOT EXISTS idx_traj_part_time "
                    + "ON crowdos_trajectories (participant_id, recorded_at)";

    private static final String DDL_CAMPAIGNS =
            "CREATE TABLE IF NOT EXISTS crowdos_campaigns ("
                    + "campaign_id VARCHAR(64) PRIMARY KEY, "
                    + "name VARCHAR(255) NOT NULL, "
                    + "description VARCHAR(1024), "
                    + "status VARCHAR(32) NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "archived_at BIGINT, "
                    + "task_count INT NOT NULL, "
                    + "completed_task_count INT NOT NULL, "
                    + "submission_count INT NOT NULL, "
                    + "total_reward_paid DOUBLE PRECISION NOT NULL, "
                    + "snapshot_json CLOB"
                    + ")";

    private static final String DDL_WORKER_PROFILES =
            "CREATE TABLE IF NOT EXISTS crowdos_worker_profiles ("
                    + "participant_id VARCHAR(64) PRIMARY KEY, "
                    + "display_name VARCHAR(255) NOT NULL, "
                    + "node_type VARCHAR(32) NOT NULL, "
                    + "skills_json CLOB, "
                    + "cumulative_credibility DOUBLE PRECISION NOT NULL, "
                    + "cumulative_reliability DOUBLE PRECISION NOT NULL, "
                    + "cumulative_reward DOUBLE PRECISION NOT NULL, "
                    + "total_completed_tasks INT NOT NULL, "
                    + "total_approved_submissions INT NOT NULL, "
                    + "total_rejected_submissions INT NOT NULL, "
                    + "first_seen_at BIGINT NOT NULL, "
                    + "last_seen_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_SUBMISSION_REVIEWS =
            "CREATE TABLE IF NOT EXISTS crowdos_submission_reviews ("
                    + "review_id VARCHAR(64) PRIMARY KEY, "
                    + "campaign_id VARCHAR(64), "
                    + "task_id VARCHAR(64) NOT NULL, "
                    + "submission_id VARCHAR(64) NOT NULL, "
                    + "participant_id VARCHAR(64) NOT NULL, "
                    + "decision VARCHAR(32) NOT NULL, "
                    + "reason VARCHAR(1024), "
                    + "credibility_delta DOUBLE PRECISION NOT NULL, "
                    + "distance_to_task DOUBLE PRECISION, "
                    + "distance_warning BOOLEAN NOT NULL, "
                    + "reviewer VARCHAR(128), "
                    + "reviewed_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_SUBMISSION_REVIEWS_TASK_IDX =
            "CREATE INDEX IF NOT EXISTS idx_reviews_task "
                    + "ON crowdos_submission_reviews (task_id, reviewed_at)";

    private static final String DDL_SUBMISSION_REVIEWS_CAMPAIGN_IDX =
            "CREATE INDEX IF NOT EXISTS idx_reviews_campaign "
                    + "ON crowdos_submission_reviews (campaign_id, reviewed_at)";

    private static final String DDL_EXPERIMENT_RUNS =
            "CREATE TABLE IF NOT EXISTS crowdos_experiment_runs ("
                    + "run_id VARCHAR(64) PRIMARY KEY, "
                    + "campaign_id VARCHAR(64), "
                    + "kind VARCHAR(64) NOT NULL, "
                    + "title VARCHAR(255) NOT NULL, "
                    + "summary_json CLOB, "
                    + "created_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_EXPERIMENT_RUNS_IDX =
            "CREATE INDEX IF NOT EXISTS idx_exp_runs_campaign "
                    + "ON crowdos_experiment_runs (campaign_id, created_at)";

    private final Path storageDir;
    private final Path mediaDir;
    private final Path databaseFile;
    private final String jdbcUrl;

    public H2RuntimeDatabase(Path storageDir) {
        if (storageDir == null) {
            throw new IllegalArgumentException("storageDir must not be null for H2RuntimeDatabase");
        }
        loadH2Driver();
        this.storageDir = storageDir.toAbsolutePath().normalize();
        this.mediaDir = this.storageDir.resolve(MEDIA_DIR_NAME).normalize();
        this.databaseFile = this.storageDir.resolve(DATABASE_BASE_NAME + ".mv.db");
        String normalizedBase = this.storageDir.resolve(DATABASE_BASE_NAME)
                .toString()
                .replace('\\', '/');
        this.jdbcUrl = "jdbc:h2:file:" + normalizedBase + ";AUTO_SERVER=FALSE";
        initializeSchema();
    }

    public Path getStorageDir() {
        return storageDir;
    }

    public Path getMediaDir() {
        return mediaDir;
    }

    public Path getDatabaseFile() {
        return databaseFile;
    }

    public String getJdbcUrl() {
        return jdbcUrl;
    }

    // -------------------------------------------------------------------------
    // Runtime Snapshot
    // -------------------------------------------------------------------------

    public synchronized void saveSnapshotJson(String json, long savedAt) {
        if (json == null) {
            throw new IllegalArgumentException("Snapshot JSON must not be null");
        }
        long ts = savedAt > 0L ? savedAt : System.currentTimeMillis();
        try (Connection conn = openConnection()) {
            int updated;
            try (PreparedStatement updatePs = conn.prepareStatement(
                    "UPDATE crowdos_runtime_snapshot "
                            + "SET schema_version = ?, saved_at = ?, state_json = ? "
                            + "WHERE snapshot_key = ?")) {
                updatePs.setInt(1, CURRENT_SCHEMA_VERSION);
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
                    insertPs.setInt(2, CURRENT_SCHEMA_VERSION);
                    insertPs.setLong(3, ts);
                    insertPs.setString(4, json);
                    insertPs.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save runtime snapshot to H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized Optional<String> loadSnapshotJson() {
        try (Connection conn = openConnection();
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
            LOGGER.warn("Failed to load runtime snapshot from H2 {}: {}", jdbcUrl, ex.getMessage());
            return Optional.empty();
        }
    }

    // -------------------------------------------------------------------------
    // Media Metadata + Atomic Disk Storage (with Legacy v2 BLOB Fallback)
    // -------------------------------------------------------------------------

    public synchronized void saveMedia(MediaItemView meta, byte[] bytes) {
        if (meta == null || meta.getId() == null || meta.getId().trim().isEmpty()) {
            throw new IllegalArgumentException("MediaItemView with non-blank id is required");
        }
        if (bytes == null) {
            throw new IllegalArgumentException("Media binary payload must not be null");
        }
        String mediaId = meta.getId().trim();
        String campaignId = trimToMax(meta.getCampaignId(), 64);
        String taskId = trimToMax(meta.getTaskId(), 64);
        String participantId = trimToMax(meta.getParticipantId(), 64);
        String fileName = trimToMax(meta.getFileName(), 255);
        String contentType = trimToMax(meta.getContentType(), 64);
        if (contentType == null) {
            contentType = "application/octet-stream";
        }
        String caption = trimToMax(meta.getCaption(), 512);
        long createdAt = meta.getCreatedAt() > 0L ? meta.getCreatedAt() : System.currentTimeMillis();
        String sha256 = trimToMax(meta.getSha256(), 64);
        String exifDevice = trimToMax(meta.getExifDevice(), 128);
        String exifSource = trimToMax(meta.getExifSource(), 32);

        String relativeFilePath = writeMediaBytesToDisk(mediaId, contentType, bytes);

        try (Connection conn = openConnection()) {
            int updated;
            try (PreparedStatement updatePs = conn.prepareStatement(
                    "UPDATE crowdos_media "
                            + "SET campaign_id = ?, task_id = ?, participant_id = ?, file_name = ?, "
                            + "content_type = ?, size_bytes = ?, img_width = ?, img_height = ?, "
                            + "caption = ?, created_at = ?, file_path = ?, payload_bytes = NULL, "
                            + "sha256 = ?, exif_taken_at = ?, exif_lat = ?, exif_lng = ?, "
                            + "exif_device = ?, exif_source = ? "
                            + "WHERE media_id = ?")) {
                setNullableString(updatePs, 1, campaignId);
                setNullableString(updatePs, 2, taskId);
                setNullableString(updatePs, 3, participantId);
                setNullableString(updatePs, 4, fileName);
                updatePs.setString(5, contentType);
                updatePs.setInt(6, bytes.length);
                setNullableInt(updatePs, 7, meta.getWidth());
                setNullableInt(updatePs, 8, meta.getHeight());
                setNullableString(updatePs, 9, caption);
                updatePs.setLong(10, createdAt);
                updatePs.setString(11, relativeFilePath);
                setNullableString(updatePs, 12, sha256);
                setNullableLong(updatePs, 13, meta.getExifTakenAt());
                setNullableDouble(updatePs, 14, meta.getExifLat());
                setNullableDouble(updatePs, 15, meta.getExifLng());
                setNullableString(updatePs, 16, exifDevice);
                setNullableString(updatePs, 17, exifSource);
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
                    setNullableString(insertPs, 2, campaignId);
                    setNullableString(insertPs, 3, taskId);
                    setNullableString(insertPs, 4, participantId);
                    setNullableString(insertPs, 5, fileName);
                    insertPs.setString(6, contentType);
                    insertPs.setInt(7, bytes.length);
                    setNullableInt(insertPs, 8, meta.getWidth());
                    setNullableInt(insertPs, 9, meta.getHeight());
                    setNullableString(insertPs, 10, caption);
                    insertPs.setLong(11, createdAt);
                    insertPs.setString(12, relativeFilePath);
                    setNullableString(insertPs, 13, sha256);
                    setNullableLong(insertPs, 14, meta.getExifTakenAt());
                    setNullableDouble(insertPs, 15, meta.getExifLat());
                    setNullableDouble(insertPs, 16, meta.getExifLng());
                    setNullableString(insertPs, 17, exifDevice);
                    setNullableString(insertPs, 18, exifSource);
                    insertPs.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save media " + mediaId + " to H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized boolean updateMediaAttachment(String mediaId, String taskId, String participantId) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            return false;
        }
        String trimmedId = mediaId.trim();
        String trimmedTaskId = trimToMax(taskId, 64);
        String trimmedParticipantId = trimToMax(participantId, 64);

        try (Connection conn = openConnection()) {
            if (trimmedParticipantId != null) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE crowdos_media SET task_id = ?, participant_id = ? WHERE media_id = ?")) {
                    setNullableString(ps, 1, trimmedTaskId);
                    ps.setString(2, trimmedParticipantId);
                    ps.setString(3, trimmedId);
                    return ps.executeUpdate() > 0;
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_media SET task_id = ? WHERE media_id = ?")) {
                setNullableString(ps, 1, trimmedTaskId);
                ps.setString(2, trimmedId);
                return ps.executeUpdate() > 0;
            }
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to update media attachment " + trimmedId + " in H2: " + ex.getMessage(), ex
            );
        }
    }

    public synchronized int assignCampaignToActiveMedia(String campaignId) {
        String cleanCampaign = trimToMax(campaignId, 64);
        if (cleanCampaign == null) {
            return 0;
        }
        try (Connection conn = openConnection();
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

    public synchronized Optional<StoredMediaPayload> findMedia(String mediaId) {
        return loadMedia(mediaId);
    }

    public synchronized Optional<StoredMediaPayload> loadMedia(String mediaId) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = openConnection();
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
                    byte[] payload = readDiskMediaIfPresent(filePath);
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

    public synchronized List<MediaItemView> listAllMediaMetadata() {
        return listMediaMetadata(null, null, false);
    }

    public synchronized List<MediaItemView> listActiveMediaMetadata() {
        return listMediaMetadata(null, null, true);
    }

    public synchronized List<MediaItemView> listMediaMetadata(String campaignId, String taskId) {
        return listMediaMetadata(campaignId, taskId, false);
    }

    public synchronized Optional<MediaItemView> findFirstMediaBySha256(String sha256, String excludeMediaId) {
        String cleanHash = trimToMax(sha256, 64);
        if (cleanHash == null) {
            return Optional.empty();
        }
        String cleanExclude = trimToMax(excludeMediaId, 64);
        String sql = cleanExclude == null
                ? "SELECT media_id, campaign_id, task_id, participant_id, file_name, content_type, size_bytes, "
                        + "img_width, img_height, caption, created_at, sha256, exif_taken_at, exif_lat, exif_lng, "
                        + "exif_device, exif_source FROM crowdos_media WHERE sha256 = ? ORDER BY created_at ASC, media_id ASC"
                : "SELECT media_id, campaign_id, task_id, participant_id, file_name, content_type, size_bytes, "
                        + "img_width, img_height, caption, created_at, sha256, exif_taken_at, exif_lat, exif_lng, "
                        + "exif_device, exif_source FROM crowdos_media WHERE sha256 = ? AND media_id <> ? ORDER BY created_at ASC, media_id ASC";
        try (Connection conn = openConnection();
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
        String cleanCampaign = trimToMax(campaignId, 64);
        String cleanTask = trimToMax(taskId, 64);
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
        try (Connection conn = openConnection();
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

    public synchronized void appendTrajectoryPoint(TrajectoryPoint pt) {
        if (pt == null || pt.getParticipantId() == null || pt.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("TrajectoryPoint with non-blank participantId is required");
        }
        String participantId = trimToMax(pt.getParticipantId(), 64);
        String source = trimToMax(pt.getSource(), 32);
        if (source == null) {
            source = "GPS";
        }
        long recordedAt = pt.getTimestamp() > 0L ? pt.getTimestamp() : System.currentTimeMillis();

        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO crowdos_trajectories "
                             + "(participant_id, coord_x, coord_y, gps_lat, gps_lng, accuracy, speed, "
                             + "point_source, recorded_at) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, participantId);
            ps.setDouble(2, pt.getX());
            ps.setDouble(3, pt.getY());
            setNullableDouble(ps, 4, pt.getLat());
            setNullableDouble(ps, 5, pt.getLng());
            setNullableDouble(ps, 6, pt.getAccuracy());
            setNullableDouble(ps, 7, pt.getSpeed());
            ps.setString(8, source);
            ps.setLong(9, recordedAt);
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to append trajectory point for " + participantId + " in H2: " + ex.getMessage(), ex
            );
        }
    }

    public synchronized Map<String, List<TrajectoryPoint>> loadAllTrajectories(int limitPerParticipant) {
        Map<String, List<TrajectoryPoint>> grouped = new LinkedHashMap<>();
        try (Connection conn = openConnection();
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
                        readNullableDouble(rs, "gps_lat"),
                        readNullableDouble(rs, "gps_lng"),
                        readNullableDouble(rs, "accuracy"),
                        readNullableDouble(rs, "speed"),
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

    // -------------------------------------------------------------------------
    // M9 Permanent Archive Table 1: crowdos_campaigns
    // -------------------------------------------------------------------------

    public synchronized void saveCampaign(CampaignSummary summary, String snapshotJson) {
        if (summary == null || summary.getCampaignId() == null || summary.getCampaignId().trim().isEmpty()) {
            throw new IllegalArgumentException("CampaignSummary with non-blank campaignId is required");
        }
        String campaignId = trimToMax(summary.getCampaignId(), 64);
        String name = trimToMax(summary.getName(), 255);
        if (name == null) {
            name = campaignId;
        }
        String description = trimToMax(summary.getDescription(), 1024);
        String status = trimToMax(summary.getStatus(), 32);
        if (status == null) {
            status = "ACTIVE";
        }
        long createdAt = summary.getCreatedAt() > 0L ? summary.getCreatedAt() : System.currentTimeMillis();

        try (Connection conn = openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_campaigns "
                            + "SET name = ?, description = ?, status = ?, created_at = ?, archived_at = ?, "
                            + "task_count = ?, completed_task_count = ?, submission_count = ?, "
                            + "total_reward_paid = ?, snapshot_json = ? "
                            + "WHERE campaign_id = ?")) {
                ps.setString(1, name);
                setNullableString(ps, 2, description);
                ps.setString(3, status);
                ps.setLong(4, createdAt);
                setNullableLong(ps, 5, summary.getArchivedAt());
                ps.setInt(6, Math.max(0, summary.getTaskCount()));
                ps.setInt(7, Math.max(0, summary.getCompletedTaskCount()));
                ps.setInt(8, Math.max(0, summary.getSubmissionCount()));
                ps.setDouble(9, safeFinite(summary.getTotalRewardPaid(), 0.0));
                setNullableClob(ps, 10, snapshotJson);
                ps.setString(11, campaignId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_campaigns "
                                + "(campaign_id, name, description, status, created_at, archived_at, "
                                + "task_count, completed_task_count, submission_count, total_reward_paid, snapshot_json) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, campaignId);
                    ps.setString(2, name);
                    setNullableString(ps, 3, description);
                    ps.setString(4, status);
                    ps.setLong(5, createdAt);
                    setNullableLong(ps, 6, summary.getArchivedAt());
                    ps.setInt(7, Math.max(0, summary.getTaskCount()));
                    ps.setInt(8, Math.max(0, summary.getCompletedTaskCount()));
                    ps.setInt(9, Math.max(0, summary.getSubmissionCount()));
                    ps.setDouble(10, safeFinite(summary.getTotalRewardPaid(), 0.0));
                    setNullableClob(ps, 11, snapshotJson);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save campaign " + campaignId + " in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized List<CampaignSummary> listCampaigns() {
        List<CampaignSummary> list = new ArrayList<>();
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT campaign_id, name, description, status, created_at, archived_at, "
                             + "task_count, completed_task_count, submission_count, total_reward_paid "
                             + "FROM crowdos_campaigns "
                             + "ORDER BY COALESCE(archived_at, created_at) DESC, created_at DESC, campaign_id DESC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapCampaignSummary(rs));
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list campaigns from H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized Optional<CampaignDetail> findCampaign(String campaignId) {
        if (campaignId == null || campaignId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = campaignId.trim();
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT campaign_id, name, description, status, created_at, archived_at, "
                             + "task_count, completed_task_count, submission_count, total_reward_paid, snapshot_json "
                             + "FROM crowdos_campaigns WHERE campaign_id = ?")) {
            ps.setString(1, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    CampaignDetail detail = new CampaignDetail(mapCampaignSummary(rs));
                    detail.setSnapshotJson(rs.getString("snapshot_json"));
                    return Optional.of(detail);
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find campaign " + trimmed + " in H2: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // M9 Permanent Archive Table 2: crowdos_worker_profiles
    // -------------------------------------------------------------------------

    public synchronized void saveWorkerProfile(WorkerProfileResponse profile) {
        if (profile == null || profile.getParticipantId() == null || profile.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("WorkerProfileResponse with non-blank participantId is required");
        }
        String pid = trimToMax(profile.getParticipantId(), 64);
        String displayName = trimToMax(profile.getDisplayName(), 255);
        if (displayName == null) {
            displayName = pid;
        }
        String nodeType = trimToMax(profile.getNodeType(), 32);
        if (nodeType == null) {
            nodeType = "HUMAN";
        }
        String skillsJson = serializeStringList(profile.getSkills());
        long now = System.currentTimeMillis();
        long firstSeen = profile.getFirstSeenAt() > 0L ? profile.getFirstSeenAt() : now;
        long lastSeen = profile.getLastSeenAt() > 0L ? profile.getLastSeenAt() : now;

        try (Connection conn = openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_worker_profiles "
                            + "SET display_name = ?, node_type = ?, skills_json = ?, "
                            + "cumulative_credibility = ?, cumulative_reliability = ?, cumulative_reward = ?, "
                            + "total_completed_tasks = ?, total_approved_submissions = ?, "
                            + "total_rejected_submissions = ?, first_seen_at = ?, last_seen_at = ? "
                            + "WHERE participant_id = ?")) {
                ps.setString(1, displayName);
                ps.setString(2, nodeType);
                setNullableClob(ps, 3, skillsJson);
                ps.setDouble(4, safeFinite(profile.getCumulativeCredibility(), 60.0));
                ps.setDouble(5, safeFinite(profile.getCumulativeReliability(), 0.6));
                ps.setDouble(6, safeFinite(profile.getCumulativeReward(), 0.0));
                ps.setInt(7, Math.max(0, profile.getTotalCompletedTasks()));
                ps.setInt(8, Math.max(0, profile.getTotalApprovedSubmissions()));
                ps.setInt(9, Math.max(0, profile.getTotalRejectedSubmissions()));
                ps.setLong(10, firstSeen);
                ps.setLong(11, lastSeen);
                ps.setString(12, pid);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_worker_profiles "
                                + "(participant_id, display_name, node_type, skills_json, "
                                + "cumulative_credibility, cumulative_reliability, cumulative_reward, "
                                + "total_completed_tasks, total_approved_submissions, total_rejected_submissions, "
                                + "first_seen_at, last_seen_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, pid);
                    ps.setString(2, displayName);
                    ps.setString(3, nodeType);
                    setNullableClob(ps, 4, skillsJson);
                    ps.setDouble(5, safeFinite(profile.getCumulativeCredibility(), 60.0));
                    ps.setDouble(6, safeFinite(profile.getCumulativeReliability(), 0.6));
                    ps.setDouble(7, safeFinite(profile.getCumulativeReward(), 0.0));
                    ps.setInt(8, Math.max(0, profile.getTotalCompletedTasks()));
                    ps.setInt(9, Math.max(0, profile.getTotalApprovedSubmissions()));
                    ps.setInt(10, Math.max(0, profile.getTotalRejectedSubmissions()));
                    ps.setLong(11, firstSeen);
                    ps.setLong(12, lastSeen);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save worker profile " + pid + " in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized Optional<WorkerProfileResponse> findWorkerProfile(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = participantId.trim();
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT participant_id, display_name, node_type, skills_json, "
                             + "cumulative_credibility, cumulative_reliability, cumulative_reward, "
                             + "total_completed_tasks, total_approved_submissions, total_rejected_submissions, "
                             + "first_seen_at, last_seen_at "
                             + "FROM crowdos_worker_profiles WHERE participant_id = ?")) {
            ps.setString(1, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapWorkerProfile(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find worker profile " + trimmed + " in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized List<WorkerProfileResponse> listWorkerProfiles() {
        List<WorkerProfileResponse> list = new ArrayList<>();
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT participant_id, display_name, node_type, skills_json, "
                             + "cumulative_credibility, cumulative_reliability, cumulative_reward, "
                             + "total_completed_tasks, total_approved_submissions, total_rejected_submissions, "
                             + "first_seen_at, last_seen_at "
                             + "FROM crowdos_worker_profiles "
                             + "ORDER BY cumulative_reward DESC, cumulative_credibility DESC, last_seen_at DESC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapWorkerProfile(rs));
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list worker profiles from H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized boolean deleteWorkerProfile(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "DELETE FROM crowdos_worker_profiles WHERE participant_id = ?")) {
            ps.setString(1, participantId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to delete worker profile in H2: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // M9 Permanent Archive Table 3: crowdos_submission_reviews
    // -------------------------------------------------------------------------

    public synchronized void saveSubmissionReview(SubmissionReviewRecord record) {
        if (record == null || record.getReviewId() == null || record.getReviewId().trim().isEmpty()) {
            throw new IllegalArgumentException("SubmissionReviewRecord with non-blank reviewId is required");
        }
        String reviewId = trimToMax(record.getReviewId(), 64);
        String campaignId = trimToMax(record.getCampaignId(), 64);
        String taskId = trimToMax(record.getTaskId(), 64);
        String submissionId = trimToMax(record.getSubmissionId(), 64);
        String participantId = trimToMax(record.getParticipantId(), 64);
        String decision = trimToMax(record.getDecision(), 32);
        if (taskId == null || submissionId == null || participantId == null || decision == null) {
            throw new IllegalArgumentException("taskId, submissionId, participantId, and decision are required");
        }
        String reason = trimToMax(record.getReason(), 1024);
        String reviewer = trimToMax(record.getReviewer(), 128);
        long reviewedAt = record.getReviewedAt() > 0L ? record.getReviewedAt() : System.currentTimeMillis();
        String aiStatus = trimToMax(record.getAiReviewStatus(), 32);
        String aiSummary = trimToMax(record.getAiReviewSummary(), 1024);

        try (Connection conn = openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_submission_reviews "
                            + "SET campaign_id = ?, task_id = ?, submission_id = ?, participant_id = ?, "
                            + "decision = ?, reason = ?, credibility_delta = ?, distance_to_task = ?, "
                            + "distance_warning = ?, reviewer = ?, reviewed_at = ?, "
                            + "ai_review_status = ?, ai_review_score = ?, ai_review_summary = ? "
                            + "WHERE review_id = ?")) {
                setNullableString(ps, 1, campaignId);
                ps.setString(2, taskId);
                ps.setString(3, submissionId);
                ps.setString(4, participantId);
                ps.setString(5, decision);
                setNullableString(ps, 6, reason);
                ps.setDouble(7, safeFinite(record.getCredibilityDelta(), 0.0));
                setNullableDouble(ps, 8, record.getDistanceToTask());
                ps.setBoolean(9, record.isDistanceWarning());
                setNullableString(ps, 10, reviewer);
                ps.setLong(11, reviewedAt);
                setNullableString(ps, 12, aiStatus);
                setNullableDouble(ps, 13, record.getAiReviewScore());
                setNullableString(ps, 14, aiSummary);
                ps.setString(15, reviewId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_submission_reviews "
                                + "(review_id, campaign_id, task_id, submission_id, participant_id, decision, "
                                + "reason, credibility_delta, distance_to_task, distance_warning, reviewer, reviewed_at, "
                                + "ai_review_status, ai_review_score, ai_review_summary) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, reviewId);
                    setNullableString(ps, 2, campaignId);
                    ps.setString(3, taskId);
                    ps.setString(4, submissionId);
                    ps.setString(5, participantId);
                    ps.setString(6, decision);
                    setNullableString(ps, 7, reason);
                    ps.setDouble(8, safeFinite(record.getCredibilityDelta(), 0.0));
                    setNullableDouble(ps, 9, record.getDistanceToTask());
                    ps.setBoolean(10, record.isDistanceWarning());
                    setNullableString(ps, 11, reviewer);
                    ps.setLong(12, reviewedAt);
                    setNullableString(ps, 13, aiStatus);
                    setNullableDouble(ps, 14, record.getAiReviewScore());
                    setNullableString(ps, 15, aiSummary);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save submission review " + reviewId + " in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized Optional<SubmissionReviewRecord> findSubmissionReview(String reviewId) {
        if (reviewId == null || reviewId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT review_id, campaign_id, task_id, submission_id, participant_id, decision, "
                             + "reason, credibility_delta, distance_to_task, distance_warning, reviewer, reviewed_at, "
                             + "ai_review_status, ai_review_score, ai_review_summary "
                             + "FROM crowdos_submission_reviews WHERE review_id = ?")) {
            ps.setString(1, reviewId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapSubmissionReview(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find submission review in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized List<SubmissionReviewRecord> listSubmissionReviews(String campaignId, String taskId) {
        String cleanCampaign = trimToMax(campaignId, 64);
        String cleanTask = trimToMax(taskId, 64);
        StringBuilder sql = new StringBuilder(
                "SELECT review_id, campaign_id, task_id, submission_id, participant_id, decision, "
                        + "reason, credibility_delta, distance_to_task, distance_warning, reviewer, reviewed_at, "
                        + "ai_review_status, ai_review_score, ai_review_summary "
                        + "FROM crowdos_submission_reviews WHERE 1=1"
        );
        List<String> params = new ArrayList<>();
        if (cleanCampaign != null) {
            sql.append(" AND campaign_id = ?");
            params.add(cleanCampaign);
        }
        if (cleanTask != null) {
            sql.append(" AND task_id = ?");
            params.add(cleanTask);
        }
        sql.append(" ORDER BY reviewed_at DESC, review_id DESC");

        List<SubmissionReviewRecord> list = new ArrayList<>();
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapSubmissionReview(rs));
                }
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list submission reviews from H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized int assignCampaignToActiveReviews(String campaignId) {
        String cleanCampaign = trimToMax(campaignId, 64);
        if (cleanCampaign == null) {
            return 0;
        }
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_submission_reviews SET campaign_id = ? WHERE campaign_id IS NULL")) {
            ps.setString(1, cleanCampaign);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to assign campaign to submission reviews: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // M9 Permanent Archive Table 4: crowdos_experiment_runs
    // -------------------------------------------------------------------------

    public synchronized void saveExperimentRun(ExperimentRunRecord record) {
        if (record == null || record.getRunId() == null || record.getRunId().trim().isEmpty()) {
            throw new IllegalArgumentException("ExperimentRunRecord with non-blank runId is required");
        }
        String runId = trimToMax(record.getRunId(), 64);
        String campaignId = trimToMax(record.getCampaignId(), 64);
        String kind = trimToMax(record.getKind(), 64);
        String title = trimToMax(record.getTitle(), 255);
        if (kind == null) {
            kind = "BENCHMARK";
        }
        if (title == null) {
            title = runId;
        }
        String summaryJson = record.getSummaryJson();
        if ((summaryJson == null || summaryJson.trim().isEmpty())
                && record.getSummary() != null && !record.getSummary().isEmpty()) {
            summaryJson = serializeObject(record.getSummary());
        }
        long createdAt = record.getCreatedAt() > 0L ? record.getCreatedAt() : System.currentTimeMillis();

        try (Connection conn = openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_experiment_runs "
                            + "SET campaign_id = ?, kind = ?, title = ?, summary_json = ?, created_at = ? "
                            + "WHERE run_id = ?")) {
                setNullableString(ps, 1, campaignId);
                ps.setString(2, kind);
                ps.setString(3, title);
                setNullableClob(ps, 4, summaryJson);
                ps.setLong(5, createdAt);
                ps.setString(6, runId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_experiment_runs "
                                + "(run_id, campaign_id, kind, title, summary_json, created_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, runId);
                    setNullableString(ps, 2, campaignId);
                    ps.setString(3, kind);
                    ps.setString(4, title);
                    setNullableClob(ps, 5, summaryJson);
                    ps.setLong(6, createdAt);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save experiment run " + runId + " in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized Optional<ExperimentRunRecord> findExperimentRun(String runId) {
        if (runId == null || runId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT run_id, campaign_id, kind, title, summary_json, created_at "
                             + "FROM crowdos_experiment_runs WHERE run_id = ?")) {
            ps.setString(1, runId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapExperimentRun(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find experiment run in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized List<ExperimentRunRecord> listExperimentRuns(String campaignId, String kind, int limit) {
        String cleanCampaign = trimToMax(campaignId, 64);
        String cleanKind = trimToMax(kind, 64);
        int effectiveLimit = limit <= 0 ? 100 : Math.min(limit, 500);

        StringBuilder sql = new StringBuilder(
                "SELECT run_id, campaign_id, kind, title, summary_json, created_at "
                        + "FROM crowdos_experiment_runs WHERE 1=1"
        );
        List<String> params = new ArrayList<>();
        if (cleanCampaign != null) {
            sql.append(" AND campaign_id = ?");
            params.add(cleanCampaign);
        }
        if (cleanKind != null) {
            sql.append(" AND kind = ?");
            params.add(cleanKind);
        }
        sql.append(" ORDER BY created_at DESC, run_id DESC");

        List<ExperimentRunRecord> list = new ArrayList<>();
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i));
            }
            ps.setMaxRows(effectiveLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapExperimentRun(rs));
                }
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list experiment runs from H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized int assignCampaignToActiveExperimentRuns(String campaignId) {
        String cleanCampaign = trimToMax(campaignId, 64);
        if (cleanCampaign == null) {
            return 0;
        }
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_experiment_runs SET campaign_id = ? WHERE campaign_id IS NULL")) {
            ps.setString(1, cleanCampaign);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to assign campaign to experiment runs: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // Schema v4 Tables: crowdos_form_templates & crowdos_users
    // -------------------------------------------------------------------------

    public synchronized void saveFormTemplate(FormTemplate tpl) {
        if (tpl == null || tpl.getId() == null || tpl.getId().trim().isEmpty()) {
            throw new IllegalArgumentException("FormTemplate with non-blank id is required");
        }
        String id = trimToMax(tpl.getId(), 64);
        String name = trimToMax(tpl.getName(), 255);
        if (name == null) {
            name = id;
        }
        String category = trimToMax(tpl.getCategory(), 64);
        if (category == null) {
            category = "CUSTOM";
        }
        String description = trimToMax(tpl.getDescription(), 1024);
        String defaultVerMode = trimToMax(tpl.getDefaultVerificationMode(), 32);
        if (defaultVerMode == null) {
            defaultVerMode = "MANUAL_REVIEW";
        }
        String fieldsJson = serializeObject(tpl.getFields() == null ? Collections.emptyList() : tpl.getFields());
        long now = System.currentTimeMillis();
        long createdAt = tpl.getCreatedAt() > 0L ? tpl.getCreatedAt() : now;
        long updatedAt = tpl.getUpdatedAt() > 0L ? tpl.getUpdatedAt() : now;

        try (Connection conn = openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_form_templates SET name = ?, category = ?, description = ?, builtin = ?, "
                            + "default_geofence_meters = ?, default_verification_mode = ?, fields_json = ?, updated_at = ? "
                            + "WHERE template_id = ?")) {
                ps.setString(1, name);
                ps.setString(2, category);
                setNullableString(ps, 3, description);
                ps.setBoolean(4, tpl.isBuiltin());
                ps.setDouble(5, safeFinite(tpl.getDefaultGeofenceMeters(), GeoUtils.DEFAULT_GEOFENCE_METERS));
                ps.setString(6, defaultVerMode);
                ps.setString(7, fieldsJson == null ? "[]" : fieldsJson);
                ps.setLong(8, updatedAt);
                ps.setString(9, id);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_form_templates "
                                + "(template_id, name, category, description, builtin, default_geofence_meters, "
                                + "default_verification_mode, fields_json, created_at, updated_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, id);
                    ps.setString(2, name);
                    ps.setString(3, category);
                    setNullableString(ps, 4, description);
                    ps.setBoolean(5, tpl.isBuiltin());
                    ps.setDouble(6, safeFinite(tpl.getDefaultGeofenceMeters(), GeoUtils.DEFAULT_GEOFENCE_METERS));
                    ps.setString(7, defaultVerMode);
                    ps.setString(8, fieldsJson == null ? "[]" : fieldsJson);
                    ps.setLong(9, createdAt);
                    ps.setLong(10, updatedAt);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save form template " + id + " in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized Optional<FormTemplate> findFormTemplate(String templateId) {
        if (templateId == null || templateId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT template_id, name, category, description, builtin, default_geofence_meters, "
                             + "default_verification_mode, fields_json, created_at, updated_at "
                             + "FROM crowdos_form_templates WHERE template_id = ?")) {
            ps.setString(1, templateId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapFormTemplate(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find form template in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized List<FormTemplate> listFormTemplates() {
        List<FormTemplate> list = new ArrayList<>();
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT template_id, name, category, description, builtin, default_geofence_meters, "
                             + "default_verification_mode, fields_json, created_at, updated_at "
                             + "FROM crowdos_form_templates ORDER BY builtin DESC, created_at ASC, template_id ASC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapFormTemplate(rs));
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list form templates from H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized boolean deleteFormTemplate(String templateId) {
        if (templateId == null || templateId.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "DELETE FROM crowdos_form_templates WHERE template_id = ?")) {
            ps.setString(1, templateId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to delete form template from H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized void saveUserAccount(UserAccountRecord user) {
        if (user == null || user.getUserId() == null || user.getUserId().trim().isEmpty()
                || user.getUsername() == null || user.getUsername().trim().isEmpty()) {
            throw new IllegalArgumentException("UserAccountRecord with non-blank userId and username is required");
        }
        String userId = trimToMax(user.getUserId(), 64);
        String username = trimToMax(user.getUsername(), 128);
        String displayName = trimToMax(user.getDisplayName(), 255);
        if (displayName == null) {
            displayName = username;
        }
        String role = trimToMax(user.getRole(), 32);
        if (role == null) {
            role = "WORKER";
        }
        String boundPid = trimToMax(user.getBoundParticipantId(), 64);
        long createdAt = user.getCreatedAt() > 0L ? user.getCreatedAt() : System.currentTimeMillis();

        try (Connection conn = openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_users SET username = ?, display_name = ?, role = ?, password_hash = ?, "
                            + "password_salt = ?, bound_participant_id = ?, enabled = ?, last_login_at = ? "
                            + "WHERE user_id = ?")) {
                ps.setString(1, username);
                ps.setString(2, displayName);
                ps.setString(3, role);
                ps.setString(4, user.getPasswordHash());
                ps.setString(5, user.getPasswordSalt());
                setNullableString(ps, 6, boundPid);
                ps.setBoolean(7, user.isEnabled());
                setNullableLong(ps, 8, user.getLastLoginAt());
                ps.setString(9, userId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_users "
                                + "(user_id, username, display_name, role, password_hash, password_salt, "
                                + "bound_participant_id, enabled, created_at, last_login_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, userId);
                    ps.setString(2, username);
                    ps.setString(3, displayName);
                    ps.setString(4, role);
                    ps.setString(5, user.getPasswordHash());
                    ps.setString(6, user.getPasswordSalt());
                    setNullableString(ps, 7, boundPid);
                    ps.setBoolean(8, user.isEnabled());
                    ps.setLong(9, createdAt);
                    setNullableLong(ps, 10, user.getLastLoginAt());
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save user account " + username + " in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized Optional<UserAccountRecord> findUserByUsername(String username) {
        if (username == null || username.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT user_id, username, display_name, role, password_hash, password_salt, "
                             + "bound_participant_id, enabled, created_at, last_login_at "
                             + "FROM crowdos_users WHERE LOWER(username) = LOWER(?)")) {
            ps.setString(1, username.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapUserAccount(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find user by username in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized Optional<UserAccountRecord> findUserById(String userId) {
        if (userId == null || userId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT user_id, username, display_name, role, password_hash, password_salt, "
                             + "bound_participant_id, enabled, created_at, last_login_at "
                             + "FROM crowdos_users WHERE user_id = ?")) {
            ps.setString(1, userId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapUserAccount(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find user by id in H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized List<UserAccountRecord> listUserAccounts() {
        List<UserAccountRecord> list = new ArrayList<>();
        try (Connection conn = openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT user_id, username, display_name, role, password_hash, password_salt, "
                             + "bound_participant_id, enabled, created_at, last_login_at "
                             + "FROM crowdos_users ORDER BY created_at ASC, user_id ASC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapUserAccount(rs));
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list user accounts from H2: " + ex.getMessage(), ex);
        }
    }

    public synchronized int countUserAccounts() {
        try (Connection conn = openConnection();
             Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM crowdos_users")) {
            if (rs.next()) {
                return rs.getInt(1);
            }
            return 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to count user accounts in H2: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // Reset / Cleanup (Preserves Permanent Campaign Archives)
    // -------------------------------------------------------------------------

    /**
     * Clears active (unarchived, {@code campaign_id IS NULL}) media rows/files and active
     * trajectories while keeping archived campaign media and permanent M9 tables intact.
     */
    public synchronized void clearFieldTables() {
        List<String> activeFiles = new ArrayList<>();
        try (Connection conn = openConnection()) {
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

    /**
     * Clears active runtime state ({@code crowdos_runtime_snapshot}), active unarchived media
     * ({@code campaign_id IS NULL}), and {@code crowdos_trajectories}, while preserving permanent
     * archived campaigns, worker profiles, submission reviews, experiment runs, and archived media.
     */
    public synchronized void clearAll() {
        List<String> activeFiles = new ArrayList<>();
        try (Connection conn = openConnection()) {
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
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to clear H2 database tables: " + ex.getMessage(), ex);
        }
        deleteRelativeMediaFiles(activeFiles);
    }

    // -------------------------------------------------------------------------
    // Schema Initialization & Helpers
    // -------------------------------------------------------------------------

    private synchronized void initializeSchema() {
        ensureStorageDirectory();
        try (Connection conn = openConnection(); Statement st = conn.createStatement()) {
            st.execute(DDL_RUNTIME_SNAPSHOT);
            st.execute(DDL_MEDIA);
            st.execute(DDL_MEDIA_MIGRATE_CAMPAIGN_ID);
            st.execute(DDL_MEDIA_MIGRATE_FILE_PATH);
            st.execute(DDL_MEDIA_MIGRATE_BLOB_NULLABLE);
            st.execute(DDL_MEDIA_MIGRATE_SHA256);
            st.execute(DDL_MEDIA_MIGRATE_EXIF_TAKEN);
            st.execute(DDL_MEDIA_MIGRATE_EXIF_LAT);
            st.execute(DDL_MEDIA_MIGRATE_EXIF_LNG);
            st.execute(DDL_MEDIA_MIGRATE_EXIF_DEVICE);
            st.execute(DDL_MEDIA_MIGRATE_EXIF_SOURCE);
            st.execute(DDL_MEDIA_INDEX);
            st.execute(DDL_MEDIA_SHA256_INDEX);
            st.execute(DDL_TRAJECTORIES);
            st.execute(DDL_TRAJECTORY_INDEX);
            st.execute(DDL_CAMPAIGNS);
            st.execute(DDL_WORKER_PROFILES);
            st.execute(DDL_SUBMISSION_REVIEWS);
            st.execute(DDL_REVIEWS_MIGRATE_AI_STATUS);
            st.execute(DDL_REVIEWS_MIGRATE_AI_SCORE);
            st.execute(DDL_REVIEWS_MIGRATE_AI_SUMMARY);
            st.execute(DDL_SUBMISSION_REVIEWS_TASK_IDX);
            st.execute(DDL_SUBMISSION_REVIEWS_CAMPAIGN_IDX);
            st.execute(DDL_EXPERIMENT_RUNS);
            st.execute(DDL_EXPERIMENT_RUNS_IDX);
            st.execute(DDL_FORM_TEMPLATES);
            st.execute(DDL_USERS);
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to initialize H2 runtime database schema at " + jdbcUrl + ": " + ex.getMessage(), ex
            );
        }
    }

    private Connection openConnection() throws SQLException {
        ensureStorageDirectory();
        return DriverManager.getConnection(jdbcUrl, DB_USER, DB_PASSWORD);
    }

    private void ensureStorageDirectory() {
        if (!Files.exists(storageDir)) {
            try {
                Files.createDirectories(storageDir);
            } catch (IOException ex) {
                throw new IllegalStateException(
                        "Failed to create H2 storage directory " + storageDir + ": " + ex.getMessage(), ex
                );
            }
        }
    }

    private String writeMediaBytesToDisk(String mediaId, String contentType, byte[] bytes) {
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
            return MEDIA_DIR_NAME + "/" + fileName;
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

    private static void loadH2Driver() {
        try {
            Class.forName(H2_DRIVER_CLASS);
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException("Embedded H2 driver (" + H2_DRIVER_CLASS + ") not found", ex);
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
        view.setWidth(readNullableInt(rs, "img_width"));
        view.setHeight(readNullableInt(rs, "img_height"));
        view.setCaption(rs.getString("caption"));
        view.setCreatedAt(rs.getLong("created_at"));
        view.setUrl("/api/v1/media/" + id);
        view.setSha256(rs.getString("sha256"));
        view.setExifTakenAt(readNullableLong(rs, "exif_taken_at"));
        view.setExifLat(readNullableDouble(rs, "exif_lat"));
        view.setExifLng(readNullableDouble(rs, "exif_lng"));
        view.setExifDevice(rs.getString("exif_device"));
        view.setExifSource(rs.getString("exif_source"));
        return view;
    }

    private static CampaignSummary mapCampaignSummary(ResultSet rs) throws SQLException {
        CampaignSummary s = new CampaignSummary();
        s.setCampaignId(rs.getString("campaign_id"));
        s.setName(rs.getString("name"));
        s.setDescription(rs.getString("description"));
        s.setStatus(rs.getString("status"));
        s.setCreatedAt(rs.getLong("created_at"));
        s.setArchivedAt(readNullableLong(rs, "archived_at"));
        s.setTaskCount(rs.getInt("task_count"));
        s.setCompletedTaskCount(rs.getInt("completed_task_count"));
        s.setSubmissionCount(rs.getInt("submission_count"));
        s.setTotalRewardPaid(rs.getDouble("total_reward_paid"));
        return s;
    }

    private static WorkerProfileResponse mapWorkerProfile(ResultSet rs) throws SQLException {
        WorkerProfileResponse p = new WorkerProfileResponse();
        p.setParticipantId(rs.getString("participant_id"));
        p.setDisplayName(rs.getString("display_name"));
        p.setNodeType(rs.getString("node_type"));
        p.setSkills(deserializeStringList(rs.getString("skills_json")));
        p.setCumulativeCredibility(rs.getDouble("cumulative_credibility"));
        p.setCumulativeReliability(rs.getDouble("cumulative_reliability"));
        p.setCumulativeReward(rs.getDouble("cumulative_reward"));
        p.setTotalCompletedTasks(rs.getInt("total_completed_tasks"));
        p.setTotalApprovedSubmissions(rs.getInt("total_approved_submissions"));
        p.setTotalRejectedSubmissions(rs.getInt("total_rejected_submissions"));
        p.setFirstSeenAt(rs.getLong("first_seen_at"));
        p.setLastSeenAt(rs.getLong("last_seen_at"));
        return p;
    }

    private static SubmissionReviewRecord mapSubmissionReview(ResultSet rs) throws SQLException {
        SubmissionReviewRecord r = new SubmissionReviewRecord();
        r.setReviewId(rs.getString("review_id"));
        r.setCampaignId(rs.getString("campaign_id"));
        r.setTaskId(rs.getString("task_id"));
        r.setSubmissionId(rs.getString("submission_id"));
        r.setParticipantId(rs.getString("participant_id"));
        r.setDecision(rs.getString("decision"));
        r.setReason(rs.getString("reason"));
        r.setCredibilityDelta(rs.getDouble("credibility_delta"));
        r.setDistanceToTask(readNullableDouble(rs, "distance_to_task"));
        r.setDistanceWarning(rs.getBoolean("distance_warning"));
        r.setReviewer(rs.getString("reviewer"));
        r.setReviewedAt(rs.getLong("reviewed_at"));
        r.setAiReviewStatus(rs.getString("ai_review_status"));
        r.setAiReviewScore(readNullableDouble(rs, "ai_review_score"));
        r.setAiReviewSummary(rs.getString("ai_review_summary"));
        return r;
    }

    private static FormTemplate mapFormTemplate(ResultSet rs) throws SQLException {
        FormTemplate t = new FormTemplate();
        t.setId(rs.getString("template_id"));
        t.setName(rs.getString("name"));
        t.setCategory(rs.getString("category"));
        t.setDescription(rs.getString("description"));
        t.setBuiltin(rs.getBoolean("builtin"));
        t.setDefaultGeofenceMeters(rs.getDouble("default_geofence_meters"));
        t.setDefaultVerificationMode(rs.getString("default_verification_mode"));
        t.setFields(deserializeFormFields(rs.getString("fields_json")));
        t.setCreatedAt(rs.getLong("created_at"));
        t.setUpdatedAt(rs.getLong("updated_at"));
        return t;
    }

    private static List<FormFieldSpec> deserializeFormFields(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            List<FormFieldSpec> parsed = JSON_MAPPER.readValue(json, new TypeReference<List<FormFieldSpec>>() {
            });
            return parsed == null ? new ArrayList<>() : new ArrayList<>(parsed);
        } catch (IOException ex) {
            return new ArrayList<>();
        }
    }

    private static UserAccountRecord mapUserAccount(ResultSet rs) throws SQLException {
        UserAccountRecord u = new UserAccountRecord();
        u.setUserId(rs.getString("user_id"));
        u.setUsername(rs.getString("username"));
        u.setDisplayName(rs.getString("display_name"));
        u.setRole(rs.getString("role"));
        u.setPasswordHash(rs.getString("password_hash"));
        u.setPasswordSalt(rs.getString("password_salt"));
        u.setBoundParticipantId(rs.getString("bound_participant_id"));
        u.setEnabled(rs.getBoolean("enabled"));
        u.setCreatedAt(rs.getLong("created_at"));
        u.setLastLoginAt(readNullableLong(rs, "last_login_at"));
        return u;
    }

    private static ExperimentRunRecord mapExperimentRun(ResultSet rs) throws SQLException {
        ExperimentRunRecord r = new ExperimentRunRecord();
        r.setRunId(rs.getString("run_id"));
        r.setCampaignId(rs.getString("campaign_id"));
        r.setKind(rs.getString("kind"));
        r.setTitle(rs.getString("title"));
        String summaryJson = rs.getString("summary_json");
        r.setSummaryJson(summaryJson);
        r.setSummary(deserializeMap(summaryJson));
        r.setCreatedAt(rs.getLong("created_at"));
        return r;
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

    private static String serializeStringList(List<String> list) {
        List<String> safe = list == null ? Collections.<String>emptyList() : list;
        try {
            return JSON_MAPPER.writeValueAsString(safe);
        } catch (IOException ex) {
            return "[]";
        }
    }

    private static List<String> deserializeStringList(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new ArrayList<>();
        }
        try {
            List<String> parsed = JSON_MAPPER.readValue(json, new TypeReference<List<String>>() {
            });
            return parsed == null ? new ArrayList<String>() : new ArrayList<>(parsed);
        } catch (IOException ex) {
            return new ArrayList<>();
        }
    }

    private static String serializeObject(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return JSON_MAPPER.writeValueAsString(value);
        } catch (IOException ex) {
            return "{}";
        }
    }

    private static Map<String, Object> deserializeMap(String json) {
        if (json == null || json.trim().isEmpty()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> parsed = JSON_MAPPER.readValue(json, new TypeReference<Map<String, Object>>() {
            });
            return parsed == null ? new LinkedHashMap<String, Object>() : new LinkedHashMap<>(parsed);
        } catch (IOException ex) {
            return new LinkedHashMap<>();
        }
    }

    private static void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }

    private static void setNullableClob(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.CLOB);
        } else {
            ps.setString(index, value);
        }
    }

    private static void setNullableInt(PreparedStatement ps, int index, Integer value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setInt(index, value.intValue());
        }
    }

    private static void setNullableLong(PreparedStatement ps, int index, Long value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.BIGINT);
        } else {
            ps.setLong(index, value.longValue());
        }
    }

    private static void setNullableDouble(PreparedStatement ps, int index, Double value) throws SQLException {
        if (value == null || !Double.isFinite(value.doubleValue())) {
            ps.setNull(index, Types.DOUBLE);
        } else {
            ps.setDouble(index, value.doubleValue());
        }
    }

    private static Integer readNullableInt(ResultSet rs, String column) throws SQLException {
        int val = rs.getInt(column);
        return rs.wasNull() ? null : Integer.valueOf(val);
    }

    private static Long readNullableLong(ResultSet rs, String column) throws SQLException {
        long val = rs.getLong(column);
        return rs.wasNull() ? null : Long.valueOf(val);
    }

    private static Double readNullableDouble(ResultSet rs, String column) throws SQLException {
        double val = rs.getDouble(column);
        return rs.wasNull() ? null : Double.valueOf(val);
    }

    private static double safeFinite(double value, double fallback) {
        return Double.isFinite(value) ? value : fallback;
    }

    private static String trimToMax(String raw, int maxLen) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() <= maxLen ? trimmed : trimmed.substring(0, maxLen);
    }
}
