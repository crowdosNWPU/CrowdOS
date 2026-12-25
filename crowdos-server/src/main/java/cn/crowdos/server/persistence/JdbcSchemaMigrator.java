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

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Idempotent JDBC schema initializer and multi-version migrator (Schema v2 through v9) for both
 * embedded H2 and PostgreSQL dialects.
 */
public final class JdbcSchemaMigrator {

    public static final int CURRENT_SCHEMA_VERSION = 9;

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

    private static final String DDL_MEDIA_MIGRATE_BLOB_NULLABLE_PG =
            "ALTER TABLE crowdos_media ALTER COLUMN payload_bytes DROP NOT NULL";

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

    private static final String DDL_WEBHOOKS =
            "CREATE TABLE IF NOT EXISTS crowdos_webhooks ("
                    + "webhook_id VARCHAR(64) PRIMARY KEY, "
                    + "name VARCHAR(255) NOT NULL, "
                    + "url VARCHAR(1024) NOT NULL, "
                    + "channel_type VARCHAR(32) NOT NULL, "
                    + "secret VARCHAR(256), "
                    + "events_json CLOB NOT NULL, "
                    + "enabled BOOLEAN NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "updated_at BIGINT NOT NULL, "
                    + "last_triggered_at BIGINT, "
                    + "last_status_code INT, "
                    + "last_error VARCHAR(1024)"
                    + ")";

    private static final String DDL_WEBHOOK_DELIVERIES =
            "CREATE TABLE IF NOT EXISTS crowdos_webhook_deliveries ("
                    + "delivery_id VARCHAR(64) PRIMARY KEY, "
                    + "webhook_id VARCHAR(64) NOT NULL, "
                    + "event_type VARCHAR(64) NOT NULL, "
                    + "http_status INT NOT NULL, "
                    + "success BOOLEAN NOT NULL, "
                    + "latency_ms BIGINT NOT NULL, "
                    + "response_snippet VARCHAR(1024), "
                    + "error_message VARCHAR(1024), "
                    + "delivered_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_WEBHOOK_DELIVERIES_IDX =
            "CREATE INDEX IF NOT EXISTS idx_webhook_deliveries_time "
                    + "ON crowdos_webhook_deliveries (delivered_at DESC)";

    private static final String DDL_VLM_CONFIG =
            "CREATE TABLE IF NOT EXISTS crowdos_vlm_config ("
                    + "config_key VARCHAR(32) PRIMARY KEY, "
                    + "enabled BOOLEAN NOT NULL, "
                    + "auto_review_on_submit BOOLEAN NOT NULL, "
                    + "base_url VARCHAR(1024), "
                    + "model VARCHAR(255), "
                    + "min_pass_score DOUBLE PRECISION NOT NULL, "
                    + "prompt_template CLOB, "
                    + "updated_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_TASK_GROUPS =
            "CREATE TABLE IF NOT EXISTS crowdos_task_groups ("
                    + "group_id VARCHAR(64) PRIMARY KEY, "
                    + "campaign_id VARCHAR(64), "
                    + "name VARCHAR(255) NOT NULL, "
                    + "description VARCHAR(1024), "
                    + "group_type VARCHAR(32) NOT NULL, "
                    + "geometry_json CLOB, "
                    + "child_task_ids_json CLOB, "
                    + "created_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_TASK_GROUPS_IDX =
            "CREATE INDEX IF NOT EXISTS idx_task_groups_campaign "
                    + "ON crowdos_task_groups (campaign_id, created_at)";

    private static final String DDL_TASK_SCHEDULES =
            "CREATE TABLE IF NOT EXISTS crowdos_task_schedules ("
                    + "schedule_id VARCHAR(64) PRIMARY KEY, "
                    + "campaign_id VARCHAR(64), "
                    + "name VARCHAR(255) NOT NULL, "
                    + "description VARCHAR(1024), "
                    + "interval_minutes INT NOT NULL, "
                    + "enabled BOOLEAN NOT NULL, "
                    + "config_json CLOB, "
                    + "last_triggered_at BIGINT, "
                    + "next_run_at BIGINT, "
                    + "run_count INT NOT NULL, "
                    + "created_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_TASK_SCHEDULES_IDX =
            "CREATE INDEX IF NOT EXISTS idx_task_schedules_campaign "
                    + "ON crowdos_task_schedules (campaign_id, created_at)";

    private static final String DDL_TASK_BUNDLES =
            "CREATE TABLE IF NOT EXISTS crowdos_task_bundles ("
                    + "bundle_id VARCHAR(64) PRIMARY KEY, "
                    + "campaign_id VARCHAR(64), "
                    + "name VARCHAR(255) NOT NULL, "
                    + "task_ids_json CLOB, "
                    + "stops_json CLOB, "
                    + "total_reward DOUBLE PRECISION NOT NULL, "
                    + "estimated_route_meters DOUBLE PRECISION NOT NULL, "
                    + "status VARCHAR(32) NOT NULL, "
                    + "claimed_by VARCHAR(64), "
                    + "created_at BIGINT NOT NULL, "
                    + "claimed_at BIGINT"
                    + ")";

    private static final String DDL_TASK_BUNDLES_IDX =
            "CREATE INDEX IF NOT EXISTS idx_task_bundles_campaign "
                    + "ON crowdos_task_bundles (campaign_id, created_at)";

    private static final String DDL_WORKSPACES =
            "CREATE TABLE IF NOT EXISTS crowdos_workspaces ("
                    + "workspace_id VARCHAR(64) PRIMARY KEY, "
                    + "name VARCHAR(255) NOT NULL, "
                    + "slug VARCHAR(128) NOT NULL UNIQUE, "
                    + "description VARCHAR(1024), "
                    + "default_workspace BOOLEAN NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "updated_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_APP_API_KEYS =
            "CREATE TABLE IF NOT EXISTS crowdos_app_api_keys ("
                    + "key_id VARCHAR(64) PRIMARY KEY, "
                    + "workspace_id VARCHAR(64) NOT NULL, "
                    + "name VARCHAR(255) NOT NULL, "
                    + "key_prefix VARCHAR(32) NOT NULL, "
                    + "key_hash VARCHAR(128) NOT NULL UNIQUE, "
                    + "role VARCHAR(32) NOT NULL, "
                    + "scopes_json CLOB, "
                    + "enabled BOOLEAN NOT NULL, "
                    + "created_at BIGINT NOT NULL, "
                    + "last_used_at BIGINT, "
                    + "expires_at BIGINT"
                    + ")";

    private static final String DDL_APP_API_KEYS_IDX =
            "CREATE INDEX IF NOT EXISTS idx_api_keys_ws "
                    + "ON crowdos_app_api_keys (workspace_id, created_at)";

    private static final String DDL_WORKER_PROFILES_MIGRATE_TIER =
            "ALTER TABLE crowdos_worker_profiles ADD COLUMN IF NOT EXISTS worker_tier VARCHAR(32)";

    private static final String DDL_WORKER_PROFILES_MIGRATE_GOLD_ATTEMPTS =
            "ALTER TABLE crowdos_worker_profiles ADD COLUMN IF NOT EXISTS gold_attempts INT";

    private static final String DDL_WORKER_PROFILES_MIGRATE_GOLD_PASSED =
            "ALTER TABLE crowdos_worker_profiles ADD COLUMN IF NOT EXISTS gold_passed INT";

    private static final String DDL_CAMPAIGNS_MIGRATE_WORKSPACE_ID =
            "ALTER TABLE crowdos_campaigns ADD COLUMN IF NOT EXISTS workspace_id VARCHAR(64)";

    private static final String DDL_PAYOUT_BATCHES =
            "CREATE TABLE IF NOT EXISTS crowdos_payout_batches ("
                    + "batch_id VARCHAR(64) PRIMARY KEY, "
                    + "workspace_id VARCHAR(64) NOT NULL, "
                    + "campaign_id VARCHAR(64), "
                    + "title VARCHAR(255) NOT NULL, "
                    + "notes VARCHAR(1024), "
                    + "status VARCHAR(32) NOT NULL, "
                    + "created_by VARCHAR(128), "
                    + "created_at BIGINT NOT NULL, "
                    + "paid_at BIGINT, "
                    + "paid_by VARCHAR(128), "
                    + "worker_count INT NOT NULL, "
                    + "submission_count INT NOT NULL, "
                    + "total_amount DOUBLE PRECISION NOT NULL, "
                    + "items_json CLOB NOT NULL"
                    + ")";

    private static final String DDL_PAYOUT_BATCHES_IDX =
            "CREATE INDEX IF NOT EXISTS idx_payout_batches_ws "
                    + "ON crowdos_payout_batches (workspace_id, created_at DESC)";

    // Schema v9 (v1.8.3): M15 Global Audit Logs & M16 Worker Payout Profiles / Withdrawals / Gateway Extensions
    private static final String DDL_AUDIT_LOGS =
            "CREATE TABLE IF NOT EXISTS crowdos_audit_logs ("
                    + "audit_id VARCHAR(64) PRIMARY KEY, "
                    + "workspace_id VARCHAR(64) NOT NULL, "
                    + "actor_user_id VARCHAR(64), "
                    + "actor_username VARCHAR(128), "
                    + "actor_role VARCHAR(32), "
                    + "action VARCHAR(64) NOT NULL, "
                    + "target_type VARCHAR(64), "
                    + "target_id VARCHAR(128), "
                    + "summary VARCHAR(1024) NOT NULL, "
                    + "client_ip VARCHAR(64), "
                    + "created_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_AUDIT_LOGS_WS_IDX =
            "CREATE INDEX IF NOT EXISTS idx_audit_logs_ws_time "
                    + "ON crowdos_audit_logs (workspace_id, created_at DESC)";

    private static final String DDL_AUDIT_LOGS_ACTION_IDX =
            "CREATE INDEX IF NOT EXISTS idx_audit_logs_action_time "
                    + "ON crowdos_audit_logs (action, created_at DESC)";

    private static final String DDL_WORKER_PAYOUT_PROFILES =
            "CREATE TABLE IF NOT EXISTS crowdos_worker_payout_profiles ("
                    + "participant_id VARCHAR(64) PRIMARY KEY, "
                    + "workspace_id VARCHAR(64) NOT NULL, "
                    + "payout_method VARCHAR(32) NOT NULL, "
                    + "account_name VARCHAR(255), "
                    + "account_number_enc CLOB, "
                    + "account_masked VARCHAR(128), "
                    + "bank_or_school_unit VARCHAR(255), "
                    + "qr_media_id VARCHAR(64), "
                    + "updated_at BIGINT NOT NULL"
                    + ")";

    private static final String DDL_WORKER_PAYOUT_PROFILES_IDX =
            "CREATE INDEX IF NOT EXISTS idx_payout_profiles_ws "
                    + "ON crowdos_worker_payout_profiles (workspace_id, updated_at DESC)";

    private static final String DDL_WITHDRAWAL_REQUESTS =
            "CREATE TABLE IF NOT EXISTS crowdos_withdrawal_requests ("
                    + "request_id VARCHAR(64) PRIMARY KEY, "
                    + "workspace_id VARCHAR(64) NOT NULL, "
                    + "participant_id VARCHAR(64) NOT NULL, "
                    + "amount_cny DOUBLE PRECISION NOT NULL, "
                    + "status VARCHAR(32) NOT NULL, "
                    + "payout_batch_id VARCHAR(64), "
                    + "note VARCHAR(1024), "
                    + "created_at BIGINT NOT NULL, "
                    + "processed_at BIGINT, "
                    + "processed_by VARCHAR(128)"
                    + ")";

    private static final String DDL_WITHDRAWAL_REQUESTS_WS_IDX =
            "CREATE INDEX IF NOT EXISTS idx_withdrawals_ws_time "
                    + "ON crowdos_withdrawal_requests (workspace_id, created_at DESC)";

    private static final String DDL_WITHDRAWAL_REQUESTS_PART_IDX =
            "CREATE INDEX IF NOT EXISTS idx_withdrawals_part_time "
                    + "ON crowdos_withdrawal_requests (participant_id, created_at DESC)";

    private static final String DDL_PAYOUT_BATCHES_MIGRATE_GATEWAY_ID =
            "ALTER TABLE crowdos_payout_batches ADD COLUMN IF NOT EXISTS gateway_id VARCHAR(64)";

    private static final String DDL_PAYOUT_BATCHES_MIGRATE_IDEMPOTENCY_KEY =
            "ALTER TABLE crowdos_payout_batches ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128)";

    private static final String DDL_PAYOUT_BATCHES_MIGRATE_APPROVED_BY =
            "ALTER TABLE crowdos_payout_batches ADD COLUMN IF NOT EXISTS approved_by VARCHAR(128)";

    private static final String DDL_PAYOUT_BATCHES_MIGRATE_APPROVED_AT =
            "ALTER TABLE crowdos_payout_batches ADD COLUMN IF NOT EXISTS approved_at BIGINT";

    private static final String DDL_PAYOUT_BATCHES_MIGRATE_RECEIPT_MEDIA_ID =
            "ALTER TABLE crowdos_payout_batches ADD COLUMN IF NOT EXISTS receipt_media_id VARCHAR(64)";

    private static final String DDL_PAYOUT_BATCHES_MIGRATE_GATEWAY_TX_ID =
            "ALTER TABLE crowdos_payout_batches ADD COLUMN IF NOT EXISTS gateway_tx_id VARCHAR(128)";

    private static final String DDL_PAYOUT_BATCHES_MIGRATE_FAILURE_REASON =
            "ALTER TABLE crowdos_payout_batches ADD COLUMN IF NOT EXISTS failure_reason VARCHAR(1024)";

    private static final String DDL_PAYOUT_BATCHES_IDEM_IDX =
            "CREATE INDEX IF NOT EXISTS idx_payout_batches_idem "
                    + "ON crowdos_payout_batches (idempotency_key)";

    private JdbcSchemaMigrator() {
    }

    public static String adaptDdl(String ddl, boolean postgresDialect) {
        if (!postgresDialect) {
            return ddl;
        }
        return ddl.replace(" CLOB", " TEXT")
                .replace(" BLOB", " BYTEA");
    }

    /**
     * Initializes or idempotently migrates all 21 CrowdOS tables and indexes (Schema v9) using
     * {@link JdbcConnectionManager#openSchemaConnection()} (which forces {@code WRITE_DELAY=0}
     * on embedded H2 file URLs so catalog chunks flush durably on connection close).
     */
    public static void initializeSchema(JdbcConnectionManager connectionManager) {
        connectionManager.ensureStorageDirectory();
        boolean pg = connectionManager.isPostgresDialect();
        try (Connection conn = connectionManager.openSchemaConnection();
             Statement st = conn.createStatement()) {
            st.execute(adaptDdl(DDL_RUNTIME_SNAPSHOT, pg));
            st.execute(adaptDdl(DDL_MEDIA, pg));
            st.execute(adaptDdl(DDL_MEDIA_MIGRATE_CAMPAIGN_ID, pg));
            st.execute(adaptDdl(DDL_MEDIA_MIGRATE_FILE_PATH, pg));
            st.execute(pg ? DDL_MEDIA_MIGRATE_BLOB_NULLABLE_PG : DDL_MEDIA_MIGRATE_BLOB_NULLABLE);
            st.execute(adaptDdl(DDL_MEDIA_MIGRATE_SHA256, pg));
            st.execute(adaptDdl(DDL_MEDIA_MIGRATE_EXIF_TAKEN, pg));
            st.execute(adaptDdl(DDL_MEDIA_MIGRATE_EXIF_LAT, pg));
            st.execute(adaptDdl(DDL_MEDIA_MIGRATE_EXIF_LNG, pg));
            st.execute(adaptDdl(DDL_MEDIA_MIGRATE_EXIF_DEVICE, pg));
            st.execute(adaptDdl(DDL_MEDIA_MIGRATE_EXIF_SOURCE, pg));
            st.execute(adaptDdl(DDL_MEDIA_INDEX, pg));
            st.execute(adaptDdl(DDL_MEDIA_SHA256_INDEX, pg));
            st.execute(adaptDdl(DDL_TRAJECTORIES, pg));
            st.execute(adaptDdl(DDL_TRAJECTORY_INDEX, pg));
            st.execute(adaptDdl(DDL_CAMPAIGNS, pg));
            st.execute(adaptDdl(DDL_WORKER_PROFILES, pg));
            st.execute(adaptDdl(DDL_SUBMISSION_REVIEWS, pg));
            st.execute(adaptDdl(DDL_REVIEWS_MIGRATE_AI_STATUS, pg));
            st.execute(adaptDdl(DDL_REVIEWS_MIGRATE_AI_SCORE, pg));
            st.execute(adaptDdl(DDL_REVIEWS_MIGRATE_AI_SUMMARY, pg));
            st.execute(adaptDdl(DDL_SUBMISSION_REVIEWS_TASK_IDX, pg));
            st.execute(adaptDdl(DDL_SUBMISSION_REVIEWS_CAMPAIGN_IDX, pg));
            st.execute(adaptDdl(DDL_EXPERIMENT_RUNS, pg));
            st.execute(adaptDdl(DDL_EXPERIMENT_RUNS_IDX, pg));
            st.execute(adaptDdl(DDL_FORM_TEMPLATES, pg));
            st.execute(adaptDdl(DDL_USERS, pg));
            st.execute(adaptDdl(DDL_WEBHOOKS, pg));
            st.execute(adaptDdl(DDL_WEBHOOK_DELIVERIES, pg));
            st.execute(adaptDdl(DDL_WEBHOOK_DELIVERIES_IDX, pg));
            st.execute(adaptDdl(DDL_VLM_CONFIG, pg));
            st.execute(adaptDdl(DDL_TASK_GROUPS, pg));
            st.execute(adaptDdl(DDL_TASK_GROUPS_IDX, pg));
            st.execute(adaptDdl(DDL_TASK_SCHEDULES, pg));
            st.execute(adaptDdl(DDL_TASK_SCHEDULES_IDX, pg));
            st.execute(adaptDdl(DDL_TASK_BUNDLES, pg));
            st.execute(adaptDdl(DDL_TASK_BUNDLES_IDX, pg));
            st.execute(adaptDdl(DDL_WORKSPACES, pg));
            st.execute(adaptDdl(DDL_APP_API_KEYS, pg));
            st.execute(adaptDdl(DDL_APP_API_KEYS_IDX, pg));
            st.execute(adaptDdl(DDL_WORKER_PROFILES_MIGRATE_TIER, pg));
            st.execute(adaptDdl(DDL_WORKER_PROFILES_MIGRATE_GOLD_ATTEMPTS, pg));
            st.execute(adaptDdl(DDL_WORKER_PROFILES_MIGRATE_GOLD_PASSED, pg));
            st.execute(adaptDdl(DDL_CAMPAIGNS_MIGRATE_WORKSPACE_ID, pg));
            st.execute(adaptDdl(DDL_PAYOUT_BATCHES, pg));
            st.execute(adaptDdl(DDL_PAYOUT_BATCHES_IDX, pg));
            st.execute(adaptDdl(DDL_PAYOUT_BATCHES_MIGRATE_GATEWAY_ID, pg));
            st.execute(adaptDdl(DDL_PAYOUT_BATCHES_MIGRATE_IDEMPOTENCY_KEY, pg));
            st.execute(adaptDdl(DDL_PAYOUT_BATCHES_MIGRATE_APPROVED_BY, pg));
            st.execute(adaptDdl(DDL_PAYOUT_BATCHES_MIGRATE_APPROVED_AT, pg));
            st.execute(adaptDdl(DDL_PAYOUT_BATCHES_MIGRATE_RECEIPT_MEDIA_ID, pg));
            st.execute(adaptDdl(DDL_PAYOUT_BATCHES_MIGRATE_GATEWAY_TX_ID, pg));
            st.execute(adaptDdl(DDL_PAYOUT_BATCHES_MIGRATE_FAILURE_REASON, pg));
            st.execute(adaptDdl(DDL_PAYOUT_BATCHES_IDEM_IDX, pg));
            st.execute(adaptDdl(DDL_AUDIT_LOGS, pg));
            st.execute(adaptDdl(DDL_AUDIT_LOGS_WS_IDX, pg));
            st.execute(adaptDdl(DDL_AUDIT_LOGS_ACTION_IDX, pg));
            st.execute(adaptDdl(DDL_WORKER_PAYOUT_PROFILES, pg));
            st.execute(adaptDdl(DDL_WORKER_PAYOUT_PROFILES_IDX, pg));
            st.execute(adaptDdl(DDL_WITHDRAWAL_REQUESTS, pg));
            st.execute(adaptDdl(DDL_WITHDRAWAL_REQUESTS_WS_IDX, pg));
            st.execute(adaptDdl(DDL_WITHDRAWAL_REQUESTS_PART_IDX, pg));
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to initialize runtime database schema (" + connectionManager.getDialectName()
                            + ") at " + connectionManager.getJdbcUrl() + ": " + ex.getMessage(), ex
            );
        }
    }
}
