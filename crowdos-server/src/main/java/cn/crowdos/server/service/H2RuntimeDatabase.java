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

import cn.crowdos.server.config.CrowdOSOpsProperties;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.TrajectoryPoint;
import cn.crowdos.server.model.UserAccountRecord;
import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.model.V183GovernanceModels;
import cn.crowdos.server.model.VlmReviewModels;
import cn.crowdos.server.model.WebhookModels;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.server.persistence.AuditLogRepository;
import cn.crowdos.server.persistence.AuthFormWebhookRepository;
import cn.crowdos.server.persistence.CampaignReviewRepository;
import cn.crowdos.server.persistence.CoreStateMediaRepository;
import cn.crowdos.server.persistence.JdbcConnectionManager;
import cn.crowdos.server.persistence.JdbcSchemaMigrator;
import cn.crowdos.server.persistence.PaperOsTenantRepository;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Facade over CrowdOS JDBC persistence repositories ({@code cn.crowdos.server.persistence.*})
 * supporting both embedded H2 2.x (Schema v9) and pooled PostgreSQL deployments.
 *
 * <p>Preserves full backwards compatibility with all historical constructors, constants, and
 * data-access methods while delegating connection lifecycle, schema migration, and domain CRUD
 * to cohesive repository modules.</p>
 */
public class H2RuntimeDatabase implements AutoCloseable {

    public static final String DATABASE_BASE_NAME = JdbcConnectionManager.DATABASE_BASE_NAME;
    public static final String SNAPSHOT_KEY_CURRENT = CoreStateMediaRepository.SNAPSHOT_KEY_CURRENT;
    public static final String MEDIA_DIR_NAME = JdbcConnectionManager.MEDIA_DIR_NAME;
    public static final int CURRENT_SCHEMA_VERSION = JdbcSchemaMigrator.CURRENT_SCHEMA_VERSION;

    private final JdbcConnectionManager connectionManager;
    private final CoreStateMediaRepository coreStateMediaRepository;
    private final CampaignReviewRepository campaignReviewRepository;
    private final AuthFormWebhookRepository authFormWebhookRepository;
    private final PaperOsTenantRepository paperOsTenantRepository;
    private final AuditLogRepository auditLogRepository;

    public H2RuntimeDatabase(Path storageDir) {
        this(new JdbcConnectionManager(storageDir));
    }

    /**
     * Constructs a JDBC runtime database backed by an external PostgreSQL server or a custom
     * JDBC URL (for example H2 in {@code MODE=PostgreSQL} for integration testing).
     */
    public H2RuntimeDatabase(
            Path storageDir,
            String jdbcUrl,
            String username,
            String password,
            boolean postgresDialect) {
        this(storageDir, jdbcUrl, username, password, postgresDialect, null);
    }

    /**
     * Constructs a JDBC runtime database with optional HikariCP pool sizing overrides from
     * {@link CrowdOSOpsProperties}.
     */
    public H2RuntimeDatabase(
            Path storageDir,
            String jdbcUrl,
            String username,
            String password,
            boolean postgresDialect,
            CrowdOSOpsProperties opsProperties) {
        this(new JdbcConnectionManager(storageDir, jdbcUrl, username, password, postgresDialect, opsProperties));
    }

    private H2RuntimeDatabase(JdbcConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
        this.coreStateMediaRepository = new CoreStateMediaRepository(connectionManager);
        this.campaignReviewRepository = new CampaignReviewRepository(connectionManager);
        this.authFormWebhookRepository = new AuthFormWebhookRepository(connectionManager);
        this.paperOsTenantRepository = new PaperOsTenantRepository(connectionManager);
        this.auditLogRepository = new AuditLogRepository(connectionManager);
        try {
            JdbcSchemaMigrator.initializeSchema(this.connectionManager);
        } catch (RuntimeException ex) {
            this.connectionManager.close();
            throw ex;
        }
    }

    public static H2RuntimeDatabase forPostgres(
            Path storageDir, String jdbcUrl, String username, String password) {
        return new H2RuntimeDatabase(storageDir, jdbcUrl, username, password, true, null);
    }

    public static H2RuntimeDatabase forPostgres(
            Path storageDir,
            String jdbcUrl,
            String username,
            String password,
            CrowdOSOpsProperties opsProperties) {
        return new H2RuntimeDatabase(storageDir, jdbcUrl, username, password, true, opsProperties);
    }

    // -------------------------------------------------------------------------
    // Dialect, Connection & Lifecycle Accessors
    // -------------------------------------------------------------------------

    public JdbcConnectionManager getConnectionManager() {
        return connectionManager;
    }

    public boolean isPostgresDialect() {
        return connectionManager.isPostgresDialect();
    }

    public String getDialectName() {
        return connectionManager.getDialectName();
    }

    public Path getStorageDir() {
        return connectionManager.getStorageDir();
    }

    public Path getMediaDir() {
        return connectionManager.getMediaDir();
    }

    public Path getDatabaseFile() {
        return connectionManager.getDatabaseFile();
    }

    public String getJdbcUrl() {
        return connectionManager.getJdbcUrl();
    }

    public String getSchemaJdbcUrl() {
        return connectionManager.getSchemaJdbcUrl();
    }

    public boolean isPooled() {
        return connectionManager.isPooled();
    }

    public String getPoolName() {
        return connectionManager.getPoolName();
    }

    public boolean isClosed() {
        return connectionManager.isClosed();
    }

    @Override
    public synchronized void close() {
        connectionManager.close();
    }

    // -------------------------------------------------------------------------
    // Runtime Snapshot, Media & Trajectories
    // -------------------------------------------------------------------------

    public synchronized void saveSnapshotJson(String json, long savedAt) {
        coreStateMediaRepository.saveSnapshotJson(json, savedAt);
    }

    public synchronized Optional<String> loadSnapshotJson() {
        return coreStateMediaRepository.loadSnapshotJson();
    }

    public synchronized void saveMedia(MediaItemView meta, byte[] bytes) {
        coreStateMediaRepository.saveMedia(meta, bytes);
    }

    /**
     * Persists media metadata alongside an external storage reference (e.g., S3 object key or
     * {@link MediaStorageProvider} reference) without duplicating binary bytes on local disk.
     *
     * @param meta       media metadata
     * @param sizeBytes  payload size in bytes
     * @param storageRef external object key or relative path stored in {@code file_path}
     */
    public synchronized void saveMediaWithExternalRef(MediaItemView meta, int sizeBytes, String storageRef) {
        coreStateMediaRepository.saveMediaWithExternalRef(meta, sizeBytes, storageRef);
    }

    public synchronized boolean updateMediaAttachment(String mediaId, String taskId, String participantId) {
        return coreStateMediaRepository.updateMediaAttachment(mediaId, taskId, participantId);
    }

    public synchronized int assignCampaignToActiveMedia(String campaignId) {
        return coreStateMediaRepository.assignCampaignToActiveMedia(campaignId);
    }

    public synchronized Optional<StoredMediaPayload> findMedia(String mediaId) {
        return loadMedia(mediaId);
    }

    public synchronized Optional<StoredMediaPayload> loadMedia(String mediaId) {
        return loadMedia(mediaId, null);
    }

    public synchronized Optional<StoredMediaPayload> loadMedia(String mediaId, MediaStorageProvider provider) {
        return coreStateMediaRepository.loadMedia(mediaId, provider);
    }

    public synchronized List<String> listActiveMediaRefs() {
        return coreStateMediaRepository.listActiveMediaRefs();
    }

    public synchronized List<MediaItemView> listAllMediaMetadata() {
        return coreStateMediaRepository.listAllMediaMetadata();
    }

    public synchronized List<MediaItemView> listActiveMediaMetadata() {
        return coreStateMediaRepository.listActiveMediaMetadata();
    }

    public synchronized List<MediaItemView> listMediaMetadata(String campaignId, String taskId) {
        return coreStateMediaRepository.listMediaMetadata(campaignId, taskId);
    }

    public synchronized Optional<MediaItemView> findFirstMediaBySha256(String sha256, String excludeMediaId) {
        return coreStateMediaRepository.findFirstMediaBySha256(sha256, excludeMediaId);
    }

    public synchronized void appendTrajectoryPoint(TrajectoryPoint pt) {
        coreStateMediaRepository.appendTrajectoryPoint(pt);
    }

    public synchronized Map<String, List<TrajectoryPoint>> loadAllTrajectories(int limitPerParticipant) {
        return coreStateMediaRepository.loadAllTrajectories(limitPerParticipant);
    }

    public synchronized int deleteParticipantTrajectory(String participantId) {
        return coreStateMediaRepository.deleteParticipantTrajectory(participantId);
    }

    /**
     * Clears active (unarchived, {@code campaign_id IS NULL}) media rows/files and active
     * trajectories while keeping archived campaign media and permanent archive tables intact.
     */
    public synchronized void clearFieldTables() {
        coreStateMediaRepository.clearFieldTables();
    }

    /**
     * Clears active runtime state ({@code crowdos_runtime_snapshot}), active unarchived media
     * ({@code campaign_id IS NULL}), {@code crowdos_trajectories}, and active task groups/bundles
     * while preserving permanent campaign archives, worker profiles, submission reviews, and
     * experiment runs.
     */
    public synchronized void clearAll() {
        coreStateMediaRepository.clearAll();
    }

    // -------------------------------------------------------------------------
    // Permanent Archives: Campaigns, Worker Profiles, Reviews & Experiment Runs
    // -------------------------------------------------------------------------

    public synchronized void saveCampaign(CampaignSummary summary, String snapshotJson) {
        campaignReviewRepository.saveCampaign(summary, snapshotJson);
    }

    public synchronized List<CampaignSummary> listCampaigns() {
        return campaignReviewRepository.listCampaigns();
    }

    public synchronized Optional<CampaignDetail> findCampaign(String campaignId) {
        return campaignReviewRepository.findCampaign(campaignId);
    }

    public synchronized void saveWorkerProfile(WorkerProfileResponse profile) {
        campaignReviewRepository.saveWorkerProfile(profile);
    }

    public synchronized Optional<WorkerProfileResponse> findWorkerProfile(String participantId) {
        return campaignReviewRepository.findWorkerProfile(participantId);
    }

    public synchronized List<WorkerProfileResponse> listWorkerProfiles() {
        return campaignReviewRepository.listWorkerProfiles();
    }

    public synchronized boolean deleteWorkerProfile(String participantId) {
        return campaignReviewRepository.deleteWorkerProfile(participantId);
    }

    public synchronized void saveSubmissionReview(SubmissionReviewRecord record) {
        campaignReviewRepository.saveSubmissionReview(record);
    }

    public synchronized Optional<SubmissionReviewRecord> findSubmissionReview(String reviewId) {
        return campaignReviewRepository.findSubmissionReview(reviewId);
    }

    public synchronized List<SubmissionReviewRecord> listSubmissionReviews(String campaignId, String taskId) {
        return campaignReviewRepository.listSubmissionReviews(campaignId, taskId);
    }

    public synchronized int assignCampaignToActiveReviews(String campaignId) {
        return campaignReviewRepository.assignCampaignToActiveReviews(campaignId);
    }

    public synchronized void updateSubmissionAiReview(
            String taskId,
            String submissionId,
            String aiStatus,
            Double aiScore,
            String aiSummary) {
        campaignReviewRepository.updateSubmissionAiReview(taskId, submissionId, aiStatus, aiScore, aiSummary);
    }

    public synchronized void saveExperimentRun(ExperimentRunRecord record) {
        campaignReviewRepository.saveExperimentRun(record);
    }

    public synchronized Optional<ExperimentRunRecord> findExperimentRun(String runId) {
        return campaignReviewRepository.findExperimentRun(runId);
    }

    public synchronized List<ExperimentRunRecord> listExperimentRuns(String campaignId, String kind, int limit) {
        return campaignReviewRepository.listExperimentRuns(campaignId, kind, limit);
    }

    public synchronized int assignCampaignToActiveExperimentRuns(String campaignId) {
        return campaignReviewRepository.assignCampaignToActiveExperimentRuns(campaignId);
    }

    // -------------------------------------------------------------------------
    // Form Templates, Users, Webhooks & VLM Configuration
    // -------------------------------------------------------------------------

    public synchronized void saveFormTemplate(FormTemplate tpl) {
        authFormWebhookRepository.saveFormTemplate(tpl);
    }

    public synchronized Optional<FormTemplate> findFormTemplate(String templateId) {
        return authFormWebhookRepository.findFormTemplate(templateId);
    }

    public synchronized List<FormTemplate> listFormTemplates() {
        return authFormWebhookRepository.listFormTemplates();
    }

    public synchronized boolean deleteFormTemplate(String templateId) {
        return authFormWebhookRepository.deleteFormTemplate(templateId);
    }

    public synchronized void saveUserAccount(UserAccountRecord user) {
        authFormWebhookRepository.saveUserAccount(user);
    }

    public synchronized Optional<UserAccountRecord> findUserByUsername(String username) {
        return authFormWebhookRepository.findUserByUsername(username);
    }

    public synchronized Optional<UserAccountRecord> findUserById(String userId) {
        return authFormWebhookRepository.findUserById(userId);
    }

    public synchronized List<UserAccountRecord> listUserAccounts() {
        return authFormWebhookRepository.listUserAccounts();
    }

    public synchronized int countUserAccounts() {
        return authFormWebhookRepository.countUserAccounts();
    }

    public synchronized void saveWebhook(WebhookModels.WebhookRecord webhook) {
        authFormWebhookRepository.saveWebhook(webhook);
    }

    public synchronized List<WebhookModels.WebhookRecord> listWebhooks() {
        return authFormWebhookRepository.listWebhooks();
    }

    public synchronized Optional<WebhookModels.WebhookRecord> findWebhook(String webhookId) {
        return authFormWebhookRepository.findWebhook(webhookId);
    }

    public synchronized boolean deleteWebhook(String webhookId) {
        return authFormWebhookRepository.deleteWebhook(webhookId);
    }

    public synchronized void recordWebhookDelivery(WebhookModels.WebhookDeliveryRecord delivery) {
        authFormWebhookRepository.recordWebhookDelivery(delivery);
    }

    public synchronized List<WebhookModels.WebhookDeliveryRecord> listWebhookDeliveries(String webhookId, int limit) {
        return authFormWebhookRepository.listWebhookDeliveries(webhookId, limit);
    }

    public synchronized void saveVlmConfig(VlmReviewModels.VlmConfigView config) {
        authFormWebhookRepository.saveVlmConfig(config);
    }

    public synchronized Optional<VlmReviewModels.VlmConfigView> loadVlmConfig() {
        return authFormWebhookRepository.loadVlmConfig();
    }

    // -------------------------------------------------------------------------
    // Paper-OS Task Orchestration & Multi-Tenant Workspaces / API Keys
    // -------------------------------------------------------------------------

    public synchronized void saveTaskGroup(V15Models.TaskGroupRecord group) {
        paperOsTenantRepository.saveTaskGroup(group);
    }

    public synchronized Optional<V15Models.TaskGroupRecord> findTaskGroup(String groupId) {
        return paperOsTenantRepository.findTaskGroup(groupId);
    }

    public synchronized List<V15Models.TaskGroupRecord> listTaskGroups() {
        return paperOsTenantRepository.listTaskGroups();
    }

    public synchronized List<V15Models.TaskGroupRecord> listTaskGroups(String campaignId) {
        return paperOsTenantRepository.listTaskGroups(campaignId);
    }

    public synchronized boolean deleteTaskGroup(String groupId) {
        return paperOsTenantRepository.deleteTaskGroup(groupId);
    }

    public synchronized int assignCampaignToActiveTaskGroups(String campaignId) {
        return paperOsTenantRepository.assignCampaignToActiveTaskGroups(campaignId);
    }

    public synchronized void saveTaskSchedule(V15Models.TaskScheduleRecord schedule) {
        paperOsTenantRepository.saveTaskSchedule(schedule);
    }

    public synchronized Optional<V15Models.TaskScheduleRecord> findTaskSchedule(String scheduleId) {
        return paperOsTenantRepository.findTaskSchedule(scheduleId);
    }

    public synchronized List<V15Models.TaskScheduleRecord> listTaskSchedules() {
        return paperOsTenantRepository.listTaskSchedules();
    }

    public synchronized List<V15Models.TaskScheduleRecord> listTaskSchedules(String campaignId) {
        return paperOsTenantRepository.listTaskSchedules(campaignId);
    }

    public synchronized boolean deleteTaskSchedule(String scheduleId) {
        return paperOsTenantRepository.deleteTaskSchedule(scheduleId);
    }

    public synchronized int assignCampaignToActiveTaskSchedules(String campaignId) {
        return paperOsTenantRepository.assignCampaignToActiveTaskSchedules(campaignId);
    }

    public synchronized void saveTaskBundle(V15Models.TaskBundleRecord bundle) {
        paperOsTenantRepository.saveTaskBundle(bundle);
    }

    public synchronized Optional<V15Models.TaskBundleRecord> findTaskBundle(String bundleId) {
        return paperOsTenantRepository.findTaskBundle(bundleId);
    }

    public synchronized List<V15Models.TaskBundleRecord> listTaskBundles() {
        return paperOsTenantRepository.listTaskBundles();
    }

    public synchronized List<V15Models.TaskBundleRecord> listTaskBundles(String campaignId, String status) {
        return paperOsTenantRepository.listTaskBundles(campaignId, status);
    }

    public synchronized boolean deleteTaskBundle(String bundleId) {
        return paperOsTenantRepository.deleteTaskBundle(bundleId);
    }

    public synchronized int assignCampaignToActiveTaskBundles(String campaignId) {
        return paperOsTenantRepository.assignCampaignToActiveTaskBundles(campaignId);
    }

    public synchronized void saveWorkspace(V16Models.WorkspaceRecord workspace) {
        paperOsTenantRepository.saveWorkspace(workspace);
    }

    public synchronized Optional<V16Models.WorkspaceRecord> findWorkspace(String workspaceId) {
        return paperOsTenantRepository.findWorkspace(workspaceId);
    }

    public synchronized Optional<V16Models.WorkspaceRecord> findWorkspaceBySlug(String slug) {
        return paperOsTenantRepository.findWorkspaceBySlug(slug);
    }

    public synchronized List<V16Models.WorkspaceRecord> listWorkspaces() {
        return paperOsTenantRepository.listWorkspaces();
    }

    public synchronized boolean deleteWorkspace(String workspaceId) {
        return paperOsTenantRepository.deleteWorkspace(workspaceId);
    }

    public synchronized void saveApiKey(V16Models.AppApiKeyRecord apiKey) {
        paperOsTenantRepository.saveApiKey(apiKey);
    }

    public synchronized Optional<V16Models.AppApiKeyRecord> findApiKey(String keyId) {
        return paperOsTenantRepository.findApiKey(keyId);
    }

    public synchronized Optional<V16Models.AppApiKeyRecord> findApiKeyByHash(String keyHash) {
        return paperOsTenantRepository.findApiKeyByHash(keyHash);
    }

    public synchronized List<V16Models.AppApiKeyRecord> listApiKeys(String workspaceId) {
        return paperOsTenantRepository.listApiKeys(workspaceId);
    }

    public synchronized boolean deleteApiKey(String keyId) {
        return paperOsTenantRepository.deleteApiKey(keyId);
    }

    public synchronized void touchApiKeyLastUsed(String keyId, long usedAtEpochMs) {
        paperOsTenantRepository.touchApiKeyLastUsed(keyId, usedAtEpochMs);
    }

    // -------------------------------------------------------------------------
    // v1.8.0 Payout Batches (Schema v8)
    // -------------------------------------------------------------------------

    public synchronized void savePayoutBatch(V18Models.PayoutBatchRecord batch) {
        paperOsTenantRepository.savePayoutBatch(batch);
    }

    public synchronized Optional<V18Models.PayoutBatchRecord> findPayoutBatch(String batchId) {
        return paperOsTenantRepository.findPayoutBatch(batchId);
    }

    public synchronized List<V18Models.PayoutBatchRecord> listPayoutBatches() {
        return paperOsTenantRepository.listPayoutBatches();
    }

    public synchronized List<V18Models.PayoutBatchRecord> listPayoutBatches(String workspaceId) {
        return paperOsTenantRepository.listPayoutBatches(workspaceId);
    }

    public synchronized boolean deletePayoutBatch(String batchId) {
        return paperOsTenantRepository.deletePayoutBatch(batchId);
    }

    // -------------------------------------------------------------------------
    // v1.8.3 Global Audit Logs (Schema v9)
    // -------------------------------------------------------------------------

    public synchronized void saveAuditLog(V183GovernanceModels.AuditLogRecord record) {
        auditLogRepository.saveAuditLog(record);
    }

    public synchronized List<V183GovernanceModels.AuditLogRecord> listAuditLogs(
            String workspaceId,
            String action,
            String actor,
            int limit) {
        return auditLogRepository.listAuditLogs(workspaceId, action, actor, limit);
    }

    public synchronized int deleteAuditLogsByWorkspace(String workspaceId) {
        return auditLogRepository.deleteAuditLogsByWorkspace(workspaceId);
    }
}
