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

import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.config.CrowdOSDatabaseProperties;
import cn.crowdos.server.config.CrowdOSOpsProperties;
import cn.crowdos.server.model.AssignmentEdge;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.model.TrajectoryPoint;
import cn.crowdos.server.model.UserAccountRecord;
import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V18Models;
import cn.crowdos.server.model.V183GovernanceModels;
import cn.crowdos.server.model.VlmReviewModels;
import cn.crowdos.server.model.WebhookModels;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.starter.CrowdOSProperties;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Runtime state and field-data persistence store supporting {@code MEMORY}, atomic {@code JSON}
 * ({@code ${crowdos.storage-dir}/server-state.json} + {@code media/}), and embedded {@code H2}
 * ({@code ${crowdos.storage-dir}/crowdos-h2.mv.db}) backends.
 */
@Component
public class RuntimeStateStore implements AutoCloseable {

    public static final String STATE_FILE_NAME = "server-state.json";
    public static final String MEDIA_DIR_NAME = "media";

    private static final int MAX_MEMORY_MEDIA_ENTRIES = 100;
    private static final String[] MEDIA_EXTENSIONS = new String[]{".jpg", ".png", ".webp", ".bin"};
    private static final Logger LOGGER = LoggerFactory.getLogger(RuntimeStateStore.class);

    private final CrowdOSProperties.StorageType storageType;
    private final boolean enabled;
    private final Path storageDir;
    private final Path stateFile;
    private final Path mediaDir;
    private final H2RuntimeDatabase h2Database;
    private final ObjectMapper objectMapper;
    private final Map<String, StoredMediaPayload> memoryMediaStore = new LinkedHashMap<>();
    private final Map<String, CampaignDetail> memoryCampaigns = new LinkedHashMap<>();
    private final Map<String, WorkerProfileResponse> memoryWorkerProfiles = new LinkedHashMap<>();
    private final Map<String, SubmissionReviewRecord> memorySubmissionReviews = new LinkedHashMap<>();
    private final Map<String, ExperimentRunRecord> memoryExperimentRuns = new LinkedHashMap<>();
    private final Map<String, FormTemplate> memoryFormTemplates = new LinkedHashMap<>();
    private final Map<String, UserAccountRecord> memoryUsers = new LinkedHashMap<>();
    private final Map<String, WebhookModels.WebhookRecord> memoryWebhooks = new LinkedHashMap<>();
    private final List<WebhookModels.WebhookDeliveryRecord> memoryWebhookDeliveries = new ArrayList<>();
    private VlmReviewModels.VlmConfigView memoryVlmConfig;
    private final Map<String, V15Models.TaskGroupRecord> memoryTaskGroups = new LinkedHashMap<>();
    private final Map<String, V15Models.TaskScheduleRecord> memoryTaskSchedules = new LinkedHashMap<>();
    private final Map<String, V15Models.TaskBundleRecord> memoryTaskBundles = new LinkedHashMap<>();
    private final Map<String, V16Models.WorkspaceRecord> memoryWorkspaces = new LinkedHashMap<>();
    private final Map<String, V16Models.AppApiKeyRecord> memoryApiKeys = new LinkedHashMap<>();
    private final Map<String, V18Models.PayoutBatchRecord> memoryPayoutBatches = new LinkedHashMap<>();
    private final List<V183GovernanceModels.AuditLogRecord> memoryAuditLogs = new ArrayList<>();
    private final Map<String, String> mediaStorageRefs = new LinkedHashMap<>();
    private MediaStorageProvider mediaStorageProvider;

    @Autowired
    public RuntimeStateStore(
            CrowdOSProperties properties,
            ObjectProvider<CrowdOSDatabaseProperties> databasePropertiesProvider,
            ObjectProvider<MediaStorageProvider> mediaStorageProviderProvider,
            ObjectProvider<CrowdOSOpsProperties> opsPropertiesProvider) {
        this(
                properties,
                databasePropertiesProvider == null ? null : databasePropertiesProvider.getIfAvailable(),
                opsPropertiesProvider == null ? null : opsPropertiesProvider.getIfAvailable()
        );
        this.mediaStorageProvider = mediaStorageProviderProvider == null
                ? null
                : mediaStorageProviderProvider.getIfAvailable();
    }

    public RuntimeStateStore(
            CrowdOSProperties properties,
            ObjectProvider<CrowdOSDatabaseProperties> databasePropertiesProvider,
            ObjectProvider<MediaStorageProvider> mediaStorageProviderProvider) {
        this(properties, databasePropertiesProvider, mediaStorageProviderProvider, null);
    }

    public RuntimeStateStore(CrowdOSProperties properties) {
        this(properties, (CrowdOSDatabaseProperties) null, (CrowdOSOpsProperties) null);
    }

    public RuntimeStateStore(CrowdOSProperties properties, CrowdOSDatabaseProperties dbProperties) {
        this(properties, dbProperties, null);
    }

    public RuntimeStateStore(
            CrowdOSProperties properties,
            CrowdOSDatabaseProperties dbProperties,
            CrowdOSOpsProperties opsProperties) {
        this.objectMapper = createObjectMapper();
        if (properties == null) {
            this.storageType = CrowdOSProperties.StorageType.JSON;
            this.enabled = true;
            this.storageDir = new CrowdOSProperties().resolveStoragePath().toAbsolutePath().normalize();
            this.stateFile = this.storageDir.resolve(STATE_FILE_NAME);
            this.mediaDir = this.storageDir.resolve(MEDIA_DIR_NAME);
            this.h2Database = null;
        } else if (properties.isPostgresStorage()) {
            if (dbProperties == null || !dbProperties.hasUrl()) {
                throw new IllegalArgumentException(
                        "crowdos.db.url must be configured when crowdos.storage-type=POSTGRES"
                );
            }
            this.storageType = CrowdOSProperties.StorageType.POSTGRES;
            this.enabled = true;
            this.storageDir = properties.resolveStoragePath().toAbsolutePath().normalize();
            this.h2Database = H2RuntimeDatabase.forPostgres(
                    this.storageDir,
                    dbProperties.getUrl(),
                    dbProperties.getUsername(),
                    dbProperties.getPassword(),
                    opsProperties
            );
            this.stateFile = this.h2Database.getDatabaseFile();
            this.mediaDir = this.h2Database.getMediaDir();
        } else if (properties.isH2Storage()) {
            this.storageType = CrowdOSProperties.StorageType.H2;
            this.enabled = true;
            this.storageDir = properties.resolveStoragePath().toAbsolutePath().normalize();
            this.h2Database = new H2RuntimeDatabase(this.storageDir);
            this.stateFile = this.h2Database.getDatabaseFile();
            this.mediaDir = this.h2Database.getMediaDir();
        } else if (properties.isJsonStorage()) {
            this.storageType = CrowdOSProperties.StorageType.JSON;
            this.enabled = true;
            this.storageDir = properties.resolveStoragePath().toAbsolutePath().normalize();
            this.stateFile = this.storageDir.resolve(STATE_FILE_NAME);
            this.mediaDir = this.storageDir.resolve(MEDIA_DIR_NAME);
            this.h2Database = null;
        } else {
            this.storageType = CrowdOSProperties.StorageType.MEMORY;
            this.enabled = false;
            this.storageDir = null;
            this.stateFile = null;
            this.mediaDir = null;
            this.h2Database = null;
        }
    }

    /**
     * Explicit directory constructor (defaults to JSON mode when non-null, MEMORY mode when null).
     *
     * @param storageDir directory in which {@code server-state.json} is persisted (null disables persistence)
     */
    public RuntimeStateStore(Path storageDir) {
        this(storageDir, storageDir == null
                ? CrowdOSProperties.StorageType.MEMORY
                : CrowdOSProperties.StorageType.JSON);
    }

    /**
     * Explicit directory and backend type constructor (for unit tests and standalone wiring).
     *
     * @param storageDir  storage directory (required for JSON and H2)
     * @param storageType target storage strategy
     */
    public RuntimeStateStore(Path storageDir, CrowdOSProperties.StorageType storageType) {
        this.objectMapper = createObjectMapper();
        CrowdOSProperties.StorageType resolvedType = storageType == null
                ? (storageDir == null ? CrowdOSProperties.StorageType.MEMORY : CrowdOSProperties.StorageType.JSON)
                : storageType;
        if (storageDir == null || resolvedType == CrowdOSProperties.StorageType.MEMORY) {
            this.storageType = CrowdOSProperties.StorageType.MEMORY;
            this.enabled = false;
            this.storageDir = null;
            this.stateFile = null;
            this.mediaDir = null;
            this.h2Database = null;
        } else if (resolvedType == CrowdOSProperties.StorageType.H2) {
            this.storageType = CrowdOSProperties.StorageType.H2;
            this.enabled = true;
            this.storageDir = storageDir.toAbsolutePath().normalize();
            this.h2Database = new H2RuntimeDatabase(this.storageDir);
            this.stateFile = this.h2Database.getDatabaseFile();
            this.mediaDir = this.h2Database.getMediaDir();
        } else {
            this.storageType = CrowdOSProperties.StorageType.JSON;
            this.enabled = true;
            this.storageDir = storageDir.toAbsolutePath().normalize();
            this.stateFile = this.storageDir.resolve(STATE_FILE_NAME);
            this.mediaDir = this.storageDir.resolve(MEDIA_DIR_NAME);
            this.h2Database = null;
        }
    }

    public CrowdOSProperties.StorageType getStorageType() {
        return storageType;
    }

    public boolean isH2Mode() {
        return storageType == CrowdOSProperties.StorageType.H2 && h2Database != null;
    }

    public boolean isPostgresMode() {
        return storageType == CrowdOSProperties.StorageType.POSTGRES && h2Database != null;
    }

    public boolean isDatabaseMode() {
        return (storageType == CrowdOSProperties.StorageType.H2
                || storageType == CrowdOSProperties.StorageType.POSTGRES)
                && h2Database != null;
    }

    public String getDatabaseDialect() {
        return h2Database == null ? storageType.name() : h2Database.getDialectName();
    }

    public boolean isJsonMode() {
        return storageType == CrowdOSProperties.StorageType.JSON && stateFile != null;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public Path getStorageDir() {
        return storageDir;
    }

    public Path getStateFile() {
        return stateFile;
    }

    public Path getMediaDir() {
        return mediaDir;
    }

    public H2RuntimeDatabase getH2Database() {
        return h2Database;
    }

    @PreDestroy
    @Override
    public synchronized void close() {
        if (h2Database != null) {
            h2Database.close();
        }
    }

    public String getStorageDirString() {
        return storageDir == null ? "" : storageDir.toString();
    }

    public MediaStorageProvider getMediaStorageProvider() {
        return mediaStorageProvider;
    }

    public synchronized void setMediaStorageProvider(MediaStorageProvider mediaStorageProvider) {
        this.mediaStorageProvider = mediaStorageProvider;
    }

    private boolean hasExternalObjectStorage() {
        return mediaStorageProvider != null
                && S3MediaStorageProvider.STORAGE_TYPE.equalsIgnoreCase(mediaStorageProvider.getStorageType());
    }

    /**
     * Loads the persisted runtime state from H2 or disk JSON if present and readable.
     * Missing, empty, or corrupt files return {@link Optional#empty()} without throwing.
     *
     * @return optional recovered {@link PersistedRuntimeState}
     */
    public synchronized Optional<PersistedRuntimeState> load() {
        if (!enabled) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return loadFromH2();
        }
        if (stateFile == null || !Files.exists(stateFile)) {
            return Optional.empty();
        }
        try {
            if (Files.isDirectory(stateFile) || Files.size(stateFile) == 0L) {
                return Optional.empty();
            }
            PersistedRuntimeState loaded = objectMapper.readValue(stateFile.toFile(), PersistedRuntimeState.class);
            if (loaded == null) {
                return Optional.empty();
            }
            return Optional.of(loaded);
        } catch (IOException | RuntimeException ex) {
            LOGGER.warn("Ignoring unreadable or corrupt runtime state file {}: {}", stateFile, ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Persists the provided {@link PersistedRuntimeState} atomically to H2 or {@code server-state.json}.
     *
     * @param state runtime state snapshot to save
     */
    public synchronized void save(PersistedRuntimeState state) {
        if (!enabled || state == null) {
            return;
        }
        long now = System.currentTimeMillis();
        state.setSavedAtEpochMs(now);

        if (isDatabaseMode()) {
            try {
                String json = objectMapper.writeValueAsString(state);
                h2Database.saveSnapshotJson(json, now);
            } catch (IOException | RuntimeException ex) {
                LOGGER.error("Failed to persist CrowdOS runtime state to H2 {}: {}",
                        h2Database.getJdbcUrl(), ex.getMessage());
            }
            return;
        }

        if (stateFile == null) {
            return;
        }
        Path tempFile = null;
        try {
            if (storageDir != null && !Files.exists(storageDir)) {
                Files.createDirectories(storageDir);
            }
            tempFile = Files.createTempFile(storageDir, STATE_FILE_NAME + ".", ".tmp");
            objectMapper.writeValue(tempFile.toFile(), state);
            try {
                Files.move(tempFile, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFallback) {
                Files.move(tempFile, stateFile, StandardCopyOption.REPLACE_EXISTING);
            }
            tempFile = null;
        } catch (IOException ex) {
            LOGGER.error("Failed to persist CrowdOS runtime state to {}: {}", stateFile, ex.getMessage());
        } finally {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort temp cleanup
                }
            }
        }
    }

    /**
     * Writes an empty clean state snapshot preserving only the provided active algorithm name
     * and clears stored media/trajectory artifacts.
     *
     * @param activeAlgorithm active algorithm name to retain
     */
    public synchronized void clear(String activeAlgorithm) {
        if (hasExternalObjectStorage()) {
            deleteActiveExternalMediaRefs();
        }
        memoryMediaStore.clear();
        mediaStorageRefs.clear();
        memoryTaskGroups.entrySet().removeIf(e -> e.getValue() == null || e.getValue().getCampaignId() == null);
        memoryTaskBundles.entrySet().removeIf(e -> e.getValue() == null || e.getValue().getCampaignId() == null);
        if (!enabled) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.clearAll();
        } else {
            clearJsonMediaDirectory();
        }
        PersistedRuntimeState empty = new PersistedRuntimeState();
        empty.setActiveAlgorithm(activeAlgorithm == null ? "DefaultAlgo" : activeAlgorithm);
        save(empty);
    }

    /**
     * Persists binary media bytes to the active {@link MediaStorageProvider} ({@code S3} or
     * {@code LOCAL}), H2/JSON disk storage, or bounded memory.
     *
     * @param meta  media metadata
     * @param bytes raw image bytes
     */
    public synchronized void saveMediaBytes(MediaItemView meta, byte[] bytes) {
        if (meta == null || meta.getId() == null || meta.getId().trim().isEmpty() || bytes == null) {
            throw new IllegalArgumentException("Media metadata and bytes must not be null");
        }
        String id = meta.getId().trim();
        if (hasExternalObjectStorage()) {
            String ref = mediaStorageProvider.store(id, meta.getContentType(), bytes);
            mediaStorageRefs.put(id, ref);
            if (isDatabaseMode()) {
                h2Database.saveMediaWithExternalRef(meta, bytes.length, ref);
            } else {
                memoryMediaStore.put(id, new StoredMediaPayload(new MediaItemView(meta), bytes));
            }
            return;
        }
        if (isDatabaseMode()) {
            if (mediaStorageProvider != null) {
                String ref = mediaStorageProvider.store(id, meta.getContentType(), bytes);
                mediaStorageRefs.put(id, ref);
                h2Database.saveMediaWithExternalRef(meta, bytes.length, ref);
            } else {
                h2Database.saveMedia(meta, bytes);
            }
            return;
        }
        if (isJsonMode() && mediaDir != null) {
            if (mediaStorageProvider != null) {
                String ref = mediaStorageProvider.store(id, meta.getContentType(), bytes);
                mediaStorageRefs.put(id, ref);
                return;
            }
            String safeId = sanitizeMediaFileStem(id);
            String ext = extensionForMime(meta.getContentType());
            Path target = mediaDir.resolve(safeId + ext);
            Path tempFile = null;
            try {
                if (!Files.exists(mediaDir)) {
                    Files.createDirectories(mediaDir);
                }
                tempFile = Files.createTempFile(mediaDir, safeId + ".", ".tmp");
                Files.write(tempFile, bytes);
                try {
                    Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException atomicFallback) {
                    Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
                }
                tempFile = null;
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
            return;
        }

        // MEMORY mode: bounded FIFO map
        memoryMediaStore.put(id, new StoredMediaPayload(new MediaItemView(meta), bytes));
        while (memoryMediaStore.size() > MAX_MEMORY_MEDIA_ENTRIES) {
            Iterator<String> it = memoryMediaStore.keySet().iterator();
            if (it.hasNext()) {
                it.next();
                it.remove();
            } else {
                break;
            }
        }
    }

    /**
     * Loads raw binary media bytes by identifier from the active storage backend.
     *
     * @param mediaId media identifier
     * @return optional raw image bytes
     */
    public synchronized Optional<byte[]> loadMediaBytes(String mediaId) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = mediaId.trim();
        if (isDatabaseMode()) {
            Optional<StoredMediaPayload> loaded = h2Database.loadMedia(trimmed, mediaStorageProvider);
            return loaded.isPresent() ? Optional.of(loaded.get().getBytes()) : Optional.empty();
        }
        if (mediaStorageProvider != null) {
            String knownRef = mediaStorageRefs.get(trimmed);
            if (knownRef != null) {
                byte[] bytes = mediaStorageProvider.load(knownRef);
                if (bytes != null) {
                    return Optional.of(bytes);
                }
            }
        }
        if (isJsonMode() && mediaDir != null && Files.isDirectory(mediaDir)) {
            String safeId = sanitizeMediaFileStem(trimmed);
            for (String ext : MEDIA_EXTENSIONS) {
                Path candidate = mediaDir.resolve(safeId + ext);
                if (Files.isRegularFile(candidate)) {
                    try {
                        return Optional.of(Files.readAllBytes(candidate));
                    } catch (IOException ex) {
                        LOGGER.warn("Failed to read media file {}: {}", candidate, ex.getMessage());
                        return Optional.empty();
                    }
                }
            }
            return Optional.empty();
        }
        StoredMediaPayload mem = memoryMediaStore.get(trimmed);
        return mem == null ? Optional.empty() : Optional.of(mem.getBytes());
    }

    /**
     * Loads full media metadata and binary bytes directly from H2 or memory cache if present.
     *
     * @param mediaId media identifier
     * @return optional {@link StoredMediaPayload}
     */
    public synchronized Optional<StoredMediaPayload> loadMediaFromDb(String mediaId) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = mediaId.trim();
        if (isDatabaseMode()) {
            return h2Database.loadMedia(trimmed, mediaStorageProvider);
        }
        StoredMediaPayload mem = memoryMediaStore.get(trimmed);
        return Optional.ofNullable(mem);
    }

    /**
     * Updates the task/participant link metadata for a stored media attachment.
     *
     * @param mediaId       media identifier
     * @param taskId        associated task identifier
     * @param participantId associated participant identifier
     */
    public synchronized void updateMediaLink(String mediaId, String taskId, String participantId) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            return;
        }
        String trimmed = mediaId.trim();
        if (isDatabaseMode()) {
            h2Database.updateMediaAttachment(trimmed, taskId, participantId);
            return;
        }
        StoredMediaPayload existing = memoryMediaStore.get(trimmed);
        if (existing != null) {
            MediaItemView updatedMeta = new MediaItemView(existing.getMetadata());
            if (taskId != null && !taskId.trim().isEmpty()) {
                updatedMeta.setTaskId(taskId.trim());
            }
            if (participantId != null && !participantId.trim().isEmpty()) {
                updatedMeta.setParticipantId(participantId.trim());
            }
            memoryMediaStore.put(trimmed, new StoredMediaPayload(updatedMeta, existing.getBytes()));
        }
    }

    /**
     * Appends a trajectory sample directly to the embedded H2 trajectories table when H2 mode is active.
     *
     * @param point trajectory point to persist
     */
    public synchronized void appendTrajectoryToDb(TrajectoryPoint point) {
        if (isDatabaseMode() && point != null) {
            h2Database.appendTrajectoryPoint(point);
        }
    }

    /**
     * Deletes persisted trajectory rows for a single evicted participant when database mode is active.
     *
     * @param participantId participant identifier
     */
    public synchronized void deleteParticipantTrajectoryFromDb(String participantId) {
        if (isDatabaseMode() && participantId != null && !participantId.trim().isEmpty()) {
            h2Database.deleteParticipantTrajectory(participantId.trim());
        }
    }

    /**
     * Clears field-deployment media and trajectory artifacts in the active backend.
     */
    public synchronized void clearFieldStorage() {
        if (hasExternalObjectStorage()) {
            deleteActiveExternalMediaRefs();
        }
        memoryMediaStore.clear();
        mediaStorageRefs.clear();
        if (isDatabaseMode()) {
            h2Database.clearFieldTables();
        } else if (isJsonMode()) {
            clearJsonMediaDirectory();
        }
    }

    private void deleteActiveExternalMediaRefs() {
        if (mediaStorageProvider == null) {
            return;
        }
        if (isDatabaseMode()) {
            for (String ref : h2Database.listActiveMediaRefs()) {
                mediaStorageProvider.delete(ref);
            }
        } else {
            for (String ref : mediaStorageRefs.values()) {
                mediaStorageProvider.delete(ref);
            }
        }
    }

    // -------------------------------------------------------------------------
    // M9 Permanent Archive Operations (H2 backed, in-memory fallback for MEMORY/JSON)
    // -------------------------------------------------------------------------

    public synchronized void saveCampaign(CampaignSummary summary, SystemSnapshotResponse snapshot) {
        String snapshotJson = null;
        if (snapshot != null) {
            try {
                snapshotJson = objectMapper.writeValueAsString(snapshot);
            } catch (IOException ex) {
                LOGGER.warn("Failed to serialize campaign snapshot JSON: {}", ex.getMessage());
            }
        }
        saveCampaign(summary, snapshotJson, snapshot);
    }

    public synchronized void saveCampaign(CampaignSummary summary, String snapshotJson, SystemSnapshotResponse snapshot) {
        if (summary == null || summary.getCampaignId() == null || summary.getCampaignId().trim().isEmpty()) {
            throw new IllegalArgumentException("CampaignSummary with non-blank campaignId is required");
        }
        if (isDatabaseMode()) {
            h2Database.saveCampaign(summary, snapshotJson);
            return;
        }
        CampaignDetail detail = new CampaignDetail(summary);
        detail.setSnapshotJson(snapshotJson);
        detail.setSnapshot(snapshot);
        memoryCampaigns.put(summary.getCampaignId().trim(), detail);
    }

    public synchronized List<CampaignSummary> listCampaigns() {
        if (isDatabaseMode()) {
            return h2Database.listCampaigns();
        }
        List<CampaignSummary> list = new ArrayList<>(memoryCampaigns.size());
        for (CampaignDetail detail : memoryCampaigns.values()) {
            list.add(new CampaignSummary(detail));
        }
        list.sort((a, b) -> {
            long ta = a.getArchivedAt() != null ? a.getArchivedAt().longValue() : a.getCreatedAt();
            long tb = b.getArchivedAt() != null ? b.getArchivedAt().longValue() : b.getCreatedAt();
            int cmp = Long.compare(tb, ta);
            return cmp != 0 ? cmp : Long.compare(b.getCreatedAt(), a.getCreatedAt());
        });
        return list;
    }

    public synchronized Optional<CampaignDetail> findCampaign(String campaignId) {
        if (campaignId == null || campaignId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = campaignId.trim();
        if (isDatabaseMode()) {
            Optional<CampaignDetail> opt = h2Database.findCampaign(trimmed);
            if (!opt.isPresent()) {
                return Optional.empty();
            }
            CampaignDetail detail = opt.get();
            if (detail.getSnapshot() == null && detail.getSnapshotJson() != null && !detail.getSnapshotJson().trim().isEmpty()) {
                try {
                    detail.setSnapshot(objectMapper.readValue(detail.getSnapshotJson(), SystemSnapshotResponse.class));
                } catch (IOException ex) {
                    LOGGER.warn("Failed to hydrate campaign {} snapshot JSON: {}", trimmed, ex.getMessage());
                }
            }
            detail.setMediaItems(h2Database.listMediaMetadata(trimmed, null));
            detail.setReviews(h2Database.listSubmissionReviews(trimmed, null));
            detail.setExperimentRuns(h2Database.listExperimentRuns(trimmed, null, 200));
            return Optional.of(detail);
        }
        CampaignDetail cached = memoryCampaigns.get(trimmed);
        if (cached == null) {
            return Optional.empty();
        }
        CampaignDetail copy = new CampaignDetail(cached);
        copy.setSnapshotJson(cached.getSnapshotJson());
        if (cached.getSnapshot() != null) {
            copy.setSnapshot(cached.getSnapshot());
        } else if (cached.getSnapshotJson() != null && !cached.getSnapshotJson().trim().isEmpty()) {
            try {
                copy.setSnapshot(objectMapper.readValue(cached.getSnapshotJson(), SystemSnapshotResponse.class));
            } catch (IOException ignored) {
                // Keep raw JSON
            }
        }
        copy.setMediaItems(listMediaByCampaign(trimmed));
        copy.setReviews(listSubmissionReviews(trimmed, null));
        copy.setExperimentRuns(listExperimentRuns(trimmed, null, 200));
        return Optional.of(copy);
    }

    public synchronized void saveWorkerProfile(WorkerProfileResponse profile) {
        if (profile == null || profile.getParticipantId() == null || profile.getParticipantId().trim().isEmpty()) {
            throw new IllegalArgumentException("WorkerProfileResponse with non-blank participantId is required");
        }
        if (isDatabaseMode()) {
            h2Database.saveWorkerProfile(profile);
            return;
        }
        memoryWorkerProfiles.put(profile.getParticipantId().trim(), new WorkerProfileResponse(profile));
    }

    public synchronized Optional<WorkerProfileResponse> findWorkerProfile(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findWorkerProfile(participantId.trim());
        }
        WorkerProfileResponse found = memoryWorkerProfiles.get(participantId.trim());
        return found == null ? Optional.empty() : Optional.of(new WorkerProfileResponse(found));
    }

    public synchronized List<WorkerProfileResponse> listWorkerProfiles() {
        if (isDatabaseMode()) {
            return h2Database.listWorkerProfiles();
        }
        List<WorkerProfileResponse> list = new ArrayList<>(memoryWorkerProfiles.size());
        for (WorkerProfileResponse p : memoryWorkerProfiles.values()) {
            list.add(new WorkerProfileResponse(p));
        }
        list.sort((a, b) -> {
            int cmp = Double.compare(b.getCumulativeReward(), a.getCumulativeReward());
            if (cmp != 0) {
                return cmp;
            }
            cmp = Double.compare(b.getCumulativeCredibility(), a.getCumulativeCredibility());
            return cmp != 0 ? cmp : Long.compare(b.getLastSeenAt(), a.getLastSeenAt());
        });
        return list;
    }

    public synchronized boolean deleteWorkerProfile(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return false;
        }
        String trimmed = participantId.trim();
        if (isDatabaseMode()) {
            return h2Database.deleteWorkerProfile(trimmed);
        }
        return memoryWorkerProfiles.remove(trimmed) != null;
    }

    public synchronized void saveSubmissionReview(SubmissionReviewRecord record) {
        if (record == null || record.getReviewId() == null || record.getReviewId().trim().isEmpty()) {
            throw new IllegalArgumentException("SubmissionReviewRecord with non-blank reviewId is required");
        }
        if (isDatabaseMode()) {
            h2Database.saveSubmissionReview(record);
            return;
        }
        memorySubmissionReviews.put(record.getReviewId().trim(), new SubmissionReviewRecord(record));
    }

    public synchronized List<SubmissionReviewRecord> listSubmissionReviews(String campaignId, String taskId) {
        if (isDatabaseMode()) {
            return h2Database.listSubmissionReviews(campaignId, taskId);
        }
        String cleanCampaign = (campaignId == null || campaignId.trim().isEmpty()) ? null : campaignId.trim();
        String cleanTask = (taskId == null || taskId.trim().isEmpty()) ? null : taskId.trim();
        List<SubmissionReviewRecord> list = new ArrayList<>();
        for (SubmissionReviewRecord r : memorySubmissionReviews.values()) {
            if (cleanCampaign != null && !cleanCampaign.equals(r.getCampaignId())) {
                continue;
            }
            if (cleanTask != null && !cleanTask.equals(r.getTaskId())) {
                continue;
            }
            list.add(new SubmissionReviewRecord(r));
        }
        list.sort((a, b) -> Long.compare(b.getReviewedAt(), a.getReviewedAt()));
        return list;
    }

    public synchronized void saveExperimentRun(ExperimentRunRecord record) {
        if (record == null || record.getRunId() == null || record.getRunId().trim().isEmpty()) {
            throw new IllegalArgumentException("ExperimentRunRecord with non-blank runId is required");
        }
        if ((record.getSummaryJson() == null || record.getSummaryJson().trim().isEmpty())
                && record.getSummary() != null && !record.getSummary().isEmpty()) {
            try {
                record.setSummaryJson(objectMapper.writeValueAsString(record.getSummary()));
            } catch (IOException ignored) {
                // Keep summary map
            }
        }
        if (isDatabaseMode()) {
            h2Database.saveExperimentRun(record);
            return;
        }
        ExperimentRunRecord copy = new ExperimentRunRecord(record);
        if ((copy.getSummary() == null || copy.getSummary().isEmpty())
                && copy.getSummaryJson() != null && !copy.getSummaryJson().trim().isEmpty()) {
            try {
                Map<String, Object> parsed = objectMapper.readValue(
                        copy.getSummaryJson(), new TypeReference<Map<String, Object>>() {
                        }
                );
                copy.setSummary(parsed);
            } catch (IOException ignored) {
                // Leave summary empty
            }
        }
        memoryExperimentRuns.put(copy.getRunId().trim(), copy);
    }

    public synchronized List<ExperimentRunRecord> listExperimentRuns(String campaignId, String kind, int limit) {
        if (isDatabaseMode()) {
            return h2Database.listExperimentRuns(campaignId, kind, limit);
        }
        String cleanCampaign = (campaignId == null || campaignId.trim().isEmpty()) ? null : campaignId.trim();
        String cleanKind = (kind == null || kind.trim().isEmpty()) ? null : kind.trim();
        int effectiveLimit = limit <= 0 ? 100 : Math.min(limit, 500);
        List<ExperimentRunRecord> list = new ArrayList<>();
        for (ExperimentRunRecord r : memoryExperimentRuns.values()) {
            if (cleanCampaign != null && !cleanCampaign.equals(r.getCampaignId())) {
                continue;
            }
            if (cleanKind != null && !cleanKind.equalsIgnoreCase(r.getKind())) {
                continue;
            }
            list.add(new ExperimentRunRecord(r));
        }
        list.sort((a, b) -> Long.compare(b.getCreatedAt(), a.getCreatedAt()));
        if (list.size() > effectiveLimit) {
            return new ArrayList<>(list.subList(0, effectiveLimit));
        }
        return list;
    }

    public synchronized void assignCampaignToActiveRecords(String campaignId) {
        if (campaignId == null || campaignId.trim().isEmpty()) {
            return;
        }
        String cleanCampaign = campaignId.trim();
        if (isDatabaseMode()) {
            h2Database.assignCampaignToActiveMedia(cleanCampaign);
            h2Database.assignCampaignToActiveReviews(cleanCampaign);
            h2Database.assignCampaignToActiveExperimentRuns(cleanCampaign);
            h2Database.assignCampaignToActiveTaskGroups(cleanCampaign);
            h2Database.assignCampaignToActiveTaskSchedules(cleanCampaign);
            h2Database.assignCampaignToActiveTaskBundles(cleanCampaign);
            return;
        }
        for (Map.Entry<String, StoredMediaPayload> entry : memoryMediaStore.entrySet()) {
            MediaItemView meta = entry.getValue().getMetadata();
            if (meta != null && (meta.getCampaignId() == null || meta.getCampaignId().trim().isEmpty())) {
                MediaItemView updated = new MediaItemView(meta);
                updated.setCampaignId(cleanCampaign);
                entry.setValue(new StoredMediaPayload(updated, entry.getValue().getBytes()));
            }
        }
        for (SubmissionReviewRecord r : memorySubmissionReviews.values()) {
            if (r.getCampaignId() == null || r.getCampaignId().trim().isEmpty()) {
                r.setCampaignId(cleanCampaign);
            }
        }
        for (ExperimentRunRecord r : memoryExperimentRuns.values()) {
            if (r.getCampaignId() == null || r.getCampaignId().trim().isEmpty()) {
                r.setCampaignId(cleanCampaign);
            }
        }
        for (V15Models.TaskGroupRecord g : memoryTaskGroups.values()) {
            if (g.getCampaignId() == null || g.getCampaignId().trim().isEmpty()) {
                g.setCampaignId(cleanCampaign);
            }
        }
        for (V15Models.TaskScheduleRecord s : memoryTaskSchedules.values()) {
            if (s.getCampaignId() == null || s.getCampaignId().trim().isEmpty()) {
                s.setCampaignId(cleanCampaign);
            }
        }
        for (V15Models.TaskBundleRecord b : memoryTaskBundles.values()) {
            if (b.getCampaignId() == null || b.getCampaignId().trim().isEmpty()) {
                b.setCampaignId(cleanCampaign);
            }
        }
    }

    public synchronized List<MediaItemView> listMediaByCampaign(String campaignId) {
        if (campaignId == null || campaignId.trim().isEmpty()) {
            return new ArrayList<>();
        }
        String cleanCampaign = campaignId.trim();
        if (isDatabaseMode()) {
            return h2Database.listMediaMetadata(cleanCampaign, null);
        }
        List<MediaItemView> result = new ArrayList<>();
        for (StoredMediaPayload payload : memoryMediaStore.values()) {
            MediaItemView meta = payload.getMetadata();
            if (meta != null && cleanCampaign.equals(meta.getCampaignId())) {
                result.add(new MediaItemView(meta));
            }
        }
        return result;
    }

    public synchronized Optional<MediaItemView> findFirstMediaBySha256(String sha256, String excludeMediaId) {
        if (sha256 == null || sha256.trim().isEmpty()) {
            return Optional.empty();
        }
        String cleanHash = sha256.trim();
        String cleanExclude = (excludeMediaId == null || excludeMediaId.trim().isEmpty()) ? null : excludeMediaId.trim();
        if (isDatabaseMode()) {
            return h2Database.findFirstMediaBySha256(cleanHash, cleanExclude);
        }
        MediaItemView earliest = null;
        for (StoredMediaPayload payload : memoryMediaStore.values()) {
            MediaItemView meta = payload.getMetadata();
            if (meta == null || !cleanHash.equals(meta.getSha256())) {
                continue;
            }
            if (cleanExclude != null && cleanExclude.equals(meta.getId())) {
                continue;
            }
            if (earliest == null || meta.getCreatedAt() < earliest.getCreatedAt()) {
                earliest = new MediaItemView(meta);
            }
        }
        return Optional.ofNullable(earliest);
    }

    public synchronized void saveFormTemplate(FormTemplate template) {
        if (template == null || template.getId() == null || template.getId().trim().isEmpty()) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.saveFormTemplate(template);
            return;
        }
        memoryFormTemplates.put(template.getId().trim(), new FormTemplate(template));
    }

    public synchronized Optional<FormTemplate> findFormTemplate(String templateId) {
        if (templateId == null || templateId.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findFormTemplate(templateId);
        }
        FormTemplate found = memoryFormTemplates.get(templateId.trim());
        return found == null ? Optional.empty() : Optional.of(new FormTemplate(found));
    }

    public synchronized List<FormTemplate> listFormTemplates() {
        if (isDatabaseMode()) {
            return h2Database.listFormTemplates();
        }
        List<FormTemplate> out = new ArrayList<>();
        for (FormTemplate t : memoryFormTemplates.values()) {
            out.add(new FormTemplate(t));
        }
        out.sort((a, b) -> {
            if (a.isBuiltin() != b.isBuiltin()) {
                return a.isBuiltin() ? -1 : 1;
            }
            return Long.compare(a.getCreatedAt(), b.getCreatedAt());
        });
        return out;
    }

    public synchronized boolean deleteFormTemplate(String templateId) {
        if (templateId == null || templateId.trim().isEmpty()) {
            return false;
        }
        if (isDatabaseMode()) {
            return h2Database.deleteFormTemplate(templateId);
        }
        return memoryFormTemplates.remove(templateId.trim()) != null;
    }

    public synchronized void saveUserAccount(UserAccountRecord user) {
        if (user == null || user.getUserId() == null || user.getUserId().trim().isEmpty()) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.saveUserAccount(user);
            return;
        }
        UserAccountRecord copy = new UserAccountRecord();
        copy.setUserId(user.getUserId());
        copy.setUsername(user.getUsername());
        copy.setDisplayName(user.getDisplayName());
        copy.setRole(user.getRole());
        copy.setPasswordHash(user.getPasswordHash());
        copy.setPasswordSalt(user.getPasswordSalt());
        copy.setBoundParticipantId(user.getBoundParticipantId());
        copy.setEnabled(user.isEnabled());
        copy.setCreatedAt(user.getCreatedAt());
        copy.setLastLoginAt(user.getLastLoginAt());
        memoryUsers.put(user.getUserId().trim(), copy);
    }

    public synchronized Optional<UserAccountRecord> findUserByUsername(String username) {
        if (username == null || username.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findUserByUsername(username);
        }
        for (UserAccountRecord u : memoryUsers.values()) {
            if (username.trim().equalsIgnoreCase(u.getUsername())) {
                return Optional.of(u);
            }
        }
        return Optional.empty();
    }

    public synchronized Optional<UserAccountRecord> findUserById(String userId) {
        if (userId == null || userId.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findUserById(userId);
        }
        return Optional.ofNullable(memoryUsers.get(userId.trim()));
    }

    public synchronized List<UserAccountRecord> listUserAccounts() {
        if (isDatabaseMode()) {
            return h2Database.listUserAccounts();
        }
        return new ArrayList<>(memoryUsers.values());
    }

    public synchronized int countUserAccounts() {
        if (isDatabaseMode()) {
            return h2Database.countUserAccounts();
        }
        return memoryUsers.size();
    }

    // -------------------------------------------------------------------------
    // v1.4.0 Webhooks, VLM Config & AI Review Updates
    // -------------------------------------------------------------------------

    public synchronized void updateSubmissionAiReview(
            String taskId,
            String submissionId,
            String aiStatus,
            Double aiScore,
            String aiSummary) {
        if (isDatabaseMode()) {
            h2Database.updateSubmissionAiReview(taskId, submissionId, aiStatus, aiScore, aiSummary);
            return;
        }
        for (SubmissionReviewRecord rec : memorySubmissionReviews.values()) {
            if (taskId != null && taskId.equals(rec.getTaskId())
                    && submissionId != null && submissionId.equals(rec.getSubmissionId())) {
                rec.setAiReviewStatus(aiStatus);
                rec.setAiReviewScore(aiScore);
                rec.setAiReviewSummary(aiSummary);
            }
        }
    }

    public synchronized void saveWebhook(WebhookModels.WebhookRecord webhook) {
        if (webhook == null || webhook.getId() == null || webhook.getId().trim().isEmpty()) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.saveWebhook(webhook);
            return;
        }
        memoryWebhooks.put(webhook.getId().trim(), new WebhookModels.WebhookRecord(webhook));
    }

    public synchronized List<WebhookModels.WebhookRecord> listWebhooks() {
        if (isDatabaseMode()) {
            return h2Database.listWebhooks();
        }
        List<WebhookModels.WebhookRecord> out = new ArrayList<>();
        for (WebhookModels.WebhookRecord rec : memoryWebhooks.values()) {
            out.add(new WebhookModels.WebhookRecord(rec));
        }
        return out;
    }

    public synchronized Optional<WebhookModels.WebhookRecord> findWebhook(String webhookId) {
        if (webhookId == null || webhookId.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findWebhook(webhookId);
        }
        WebhookModels.WebhookRecord found = memoryWebhooks.get(webhookId.trim());
        return found == null ? Optional.empty() : Optional.of(new WebhookModels.WebhookRecord(found));
    }

    public synchronized boolean deleteWebhook(String webhookId) {
        if (webhookId == null || webhookId.trim().isEmpty()) {
            return false;
        }
        if (isDatabaseMode()) {
            return h2Database.deleteWebhook(webhookId);
        }
        return memoryWebhooks.remove(webhookId.trim()) != null;
    }

    public synchronized void recordWebhookDelivery(WebhookModels.WebhookDeliveryRecord delivery) {
        if (delivery == null) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.recordWebhookDelivery(delivery);
            return;
        }
        memoryWebhookDeliveries.add(0, delivery);
        while (memoryWebhookDeliveries.size() > 200) {
            memoryWebhookDeliveries.remove(memoryWebhookDeliveries.size() - 1);
        }
    }

    public synchronized List<WebhookModels.WebhookDeliveryRecord> listWebhookDeliveries(String webhookId, int limit) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        if (isDatabaseMode()) {
            return h2Database.listWebhookDeliveries(webhookId, safeLimit);
        }
        List<WebhookModels.WebhookDeliveryRecord> out = new ArrayList<>();
        String cleanId = webhookId == null ? null : webhookId.trim();
        for (WebhookModels.WebhookDeliveryRecord rec : memoryWebhookDeliveries) {
            if (cleanId == null || cleanId.isEmpty() || cleanId.equals(rec.getWebhookId())) {
                out.add(rec);
                if (out.size() >= safeLimit) {
                    break;
                }
            }
        }
        return out;
    }

    public synchronized void saveVlmConfig(VlmReviewModels.VlmConfigView config) {
        if (config == null) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.saveVlmConfig(config);
            return;
        }
        memoryVlmConfig = config;
    }

    public synchronized Optional<VlmReviewModels.VlmConfigView> loadVlmConfig() {
        if (isDatabaseMode()) {
            return h2Database.loadVlmConfig();
        }
        return Optional.ofNullable(memoryVlmConfig);
    }

    // -------------------------------------------------------------------------
    // v1.5.0 Task Groups, Periodic Schedules & Opportunistic Task Bundles
    // -------------------------------------------------------------------------

    public synchronized void saveTaskGroup(V15Models.TaskGroupRecord group) {
        if (group == null || group.getGroupId() == null || group.getGroupId().trim().isEmpty()) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.saveTaskGroup(group);
            return;
        }
        memoryTaskGroups.put(group.getGroupId().trim(), new V15Models.TaskGroupRecord(group));
    }

    public synchronized Optional<V15Models.TaskGroupRecord> findTaskGroup(String groupId) {
        if (groupId == null || groupId.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findTaskGroup(groupId);
        }
        V15Models.TaskGroupRecord found = memoryTaskGroups.get(groupId.trim());
        return found == null ? Optional.empty() : Optional.of(new V15Models.TaskGroupRecord(found));
    }

    public synchronized List<V15Models.TaskGroupRecord> listTaskGroups() {
        return listTaskGroups(null);
    }

    public synchronized List<V15Models.TaskGroupRecord> listTaskGroups(String campaignId) {
        if (isDatabaseMode()) {
            return h2Database.listTaskGroups(campaignId);
        }
        String cleanCampaign = (campaignId == null || campaignId.trim().isEmpty()) ? null : campaignId.trim();
        List<V15Models.TaskGroupRecord> out = new ArrayList<>();
        for (V15Models.TaskGroupRecord g : memoryTaskGroups.values()) {
            if (cleanCampaign != null && !cleanCampaign.equals(g.getCampaignId())) {
                continue;
            }
            out.add(new V15Models.TaskGroupRecord(g));
        }
        out.sort((a, b) -> Long.compare(b.getCreatedAt(), a.getCreatedAt()));
        return out;
    }

    public synchronized boolean deleteTaskGroup(String groupId) {
        if (groupId == null || groupId.trim().isEmpty()) {
            return false;
        }
        if (isDatabaseMode()) {
            return h2Database.deleteTaskGroup(groupId);
        }
        return memoryTaskGroups.remove(groupId.trim()) != null;
    }

    public synchronized void saveTaskSchedule(V15Models.TaskScheduleRecord schedule) {
        if (schedule == null || schedule.getScheduleId() == null || schedule.getScheduleId().trim().isEmpty()) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.saveTaskSchedule(schedule);
            return;
        }
        memoryTaskSchedules.put(schedule.getScheduleId().trim(), new V15Models.TaskScheduleRecord(schedule));
    }

    public synchronized Optional<V15Models.TaskScheduleRecord> findTaskSchedule(String scheduleId) {
        if (scheduleId == null || scheduleId.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findTaskSchedule(scheduleId);
        }
        V15Models.TaskScheduleRecord found = memoryTaskSchedules.get(scheduleId.trim());
        return found == null ? Optional.empty() : Optional.of(new V15Models.TaskScheduleRecord(found));
    }

    public synchronized List<V15Models.TaskScheduleRecord> listTaskSchedules() {
        return listTaskSchedules(null);
    }

    public synchronized List<V15Models.TaskScheduleRecord> listTaskSchedules(String campaignId) {
        if (isDatabaseMode()) {
            return h2Database.listTaskSchedules(campaignId);
        }
        String cleanCampaign = (campaignId == null || campaignId.trim().isEmpty()) ? null : campaignId.trim();
        List<V15Models.TaskScheduleRecord> out = new ArrayList<>();
        for (V15Models.TaskScheduleRecord s : memoryTaskSchedules.values()) {
            if (cleanCampaign != null && !cleanCampaign.equals(s.getCampaignId())) {
                continue;
            }
            out.add(new V15Models.TaskScheduleRecord(s));
        }
        out.sort((a, b) -> Long.compare(b.getCreatedAt(), a.getCreatedAt()));
        return out;
    }

    public synchronized boolean deleteTaskSchedule(String scheduleId) {
        if (scheduleId == null || scheduleId.trim().isEmpty()) {
            return false;
        }
        if (isDatabaseMode()) {
            return h2Database.deleteTaskSchedule(scheduleId);
        }
        return memoryTaskSchedules.remove(scheduleId.trim()) != null;
    }

    public synchronized void saveTaskBundle(V15Models.TaskBundleRecord bundle) {
        if (bundle == null || bundle.getBundleId() == null || bundle.getBundleId().trim().isEmpty()) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.saveTaskBundle(bundle);
            return;
        }
        memoryTaskBundles.put(bundle.getBundleId().trim(), new V15Models.TaskBundleRecord(bundle));
    }

    public synchronized Optional<V15Models.TaskBundleRecord> findTaskBundle(String bundleId) {
        if (bundleId == null || bundleId.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findTaskBundle(bundleId);
        }
        V15Models.TaskBundleRecord found = memoryTaskBundles.get(bundleId.trim());
        return found == null ? Optional.empty() : Optional.of(new V15Models.TaskBundleRecord(found));
    }

    public synchronized List<V15Models.TaskBundleRecord> listTaskBundles() {
        return listTaskBundles(null, null);
    }

    public synchronized List<V15Models.TaskBundleRecord> listTaskBundles(String campaignId, String status) {
        if (isDatabaseMode()) {
            return h2Database.listTaskBundles(campaignId, status);
        }
        String cleanCampaign = (campaignId == null || campaignId.trim().isEmpty()) ? null : campaignId.trim();
        String cleanStatus = (status == null || status.trim().isEmpty()) ? null : status.trim();
        List<V15Models.TaskBundleRecord> out = new ArrayList<>();
        for (V15Models.TaskBundleRecord b : memoryTaskBundles.values()) {
            if (cleanCampaign != null && !cleanCampaign.equals(b.getCampaignId())) {
                continue;
            }
            if (cleanStatus != null && !cleanStatus.equalsIgnoreCase(b.getStatus())) {
                continue;
            }
            out.add(new V15Models.TaskBundleRecord(b));
        }
        out.sort((a, b) -> Long.compare(b.getCreatedAt(), a.getCreatedAt()));
        return out;
    }

    public synchronized boolean deleteTaskBundle(String bundleId) {
        if (bundleId == null || bundleId.trim().isEmpty()) {
            return false;
        }
        if (isDatabaseMode()) {
            return h2Database.deleteTaskBundle(bundleId);
        }
        return memoryTaskBundles.remove(bundleId.trim()) != null;
    }

    // -------------------------------------------------------------------------
    // v1.6.0 Workspaces & Scoped Developer API Keys
    // -------------------------------------------------------------------------

    public synchronized void saveWorkspace(V16Models.WorkspaceRecord workspace) {
        if (workspace == null || workspace.getWorkspaceId() == null || workspace.getWorkspaceId().trim().isEmpty()) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.saveWorkspace(workspace);
            return;
        }
        V16Models.WorkspaceRecord copy = new V16Models.WorkspaceRecord(workspace);
        if (copy.getSlug() == null || copy.getSlug().trim().isEmpty()) {
            copy.setSlug(copy.getWorkspaceId().trim().toLowerCase(Locale.ROOT));
        } else {
            copy.setSlug(copy.getSlug().trim().toLowerCase(Locale.ROOT));
        }
        long now = System.currentTimeMillis();
        if (copy.getCreatedAt() <= 0L) {
            copy.setCreatedAt(now);
        }
        if (copy.getUpdatedAt() <= 0L) {
            copy.setUpdatedAt(now);
        }
        memoryWorkspaces.put(copy.getWorkspaceId().trim(), copy);
    }

    public synchronized Optional<V16Models.WorkspaceRecord> findWorkspace(String workspaceId) {
        if (workspaceId == null || workspaceId.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findWorkspace(workspaceId);
        }
        V16Models.WorkspaceRecord found = memoryWorkspaces.get(workspaceId.trim());
        return found == null ? Optional.empty() : Optional.of(new V16Models.WorkspaceRecord(found));
    }

    public synchronized Optional<V16Models.WorkspaceRecord> findWorkspaceBySlug(String slug) {
        if (slug == null || slug.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findWorkspaceBySlug(slug);
        }
        String normalized = slug.trim().toLowerCase(Locale.ROOT);
        for (V16Models.WorkspaceRecord ws : memoryWorkspaces.values()) {
            if (ws.getSlug() != null && normalized.equals(ws.getSlug().trim().toLowerCase(Locale.ROOT))) {
                return Optional.of(new V16Models.WorkspaceRecord(ws));
            }
        }
        return Optional.empty();
    }

    public synchronized List<V16Models.WorkspaceRecord> listWorkspaces() {
        if (isDatabaseMode()) {
            return h2Database.listWorkspaces();
        }
        List<V16Models.WorkspaceRecord> out = new ArrayList<>();
        for (V16Models.WorkspaceRecord ws : memoryWorkspaces.values()) {
            out.add(new V16Models.WorkspaceRecord(ws));
        }
        out.sort((a, b) -> {
            int defCmp = Boolean.compare(b.isDefaultWorkspace(), a.isDefaultWorkspace());
            if (defCmp != 0) {
                return defCmp;
            }
            return Long.compare(a.getCreatedAt(), b.getCreatedAt());
        });
        return out;
    }

    public synchronized boolean deleteWorkspace(String workspaceId) {
        if (workspaceId == null || workspaceId.trim().isEmpty()) {
            return false;
        }
        if (isDatabaseMode()) {
            return h2Database.deleteWorkspace(workspaceId);
        }
        return memoryWorkspaces.remove(workspaceId.trim()) != null;
    }

    public synchronized void saveApiKey(V16Models.AppApiKeyRecord apiKey) {
        if (apiKey == null || apiKey.getKeyId() == null || apiKey.getKeyId().trim().isEmpty()) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.saveApiKey(apiKey);
            return;
        }
        V16Models.AppApiKeyRecord copy = new V16Models.AppApiKeyRecord(apiKey);
        if (copy.getCreatedAt() <= 0L) {
            copy.setCreatedAt(System.currentTimeMillis());
        }
        memoryApiKeys.put(copy.getKeyId().trim(), copy);
    }

    public synchronized Optional<V16Models.AppApiKeyRecord> findApiKey(String keyId) {
        if (keyId == null || keyId.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findApiKey(keyId);
        }
        V16Models.AppApiKeyRecord found = memoryApiKeys.get(keyId.trim());
        return found == null ? Optional.empty() : Optional.of(new V16Models.AppApiKeyRecord(found));
    }

    public synchronized Optional<V16Models.AppApiKeyRecord> findApiKeyByHash(String keyHash) {
        if (keyHash == null || keyHash.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findApiKeyByHash(keyHash);
        }
        String trimmed = keyHash.trim();
        for (V16Models.AppApiKeyRecord k : memoryApiKeys.values()) {
            if (trimmed.equals(k.getKeyHash())) {
                return Optional.of(new V16Models.AppApiKeyRecord(k));
            }
        }
        return Optional.empty();
    }

    public synchronized List<V16Models.AppApiKeyRecord> listApiKeys() {
        return listApiKeys(null);
    }

    public synchronized List<V16Models.AppApiKeyRecord> listApiKeys(String workspaceId) {
        if (isDatabaseMode()) {
            return h2Database.listApiKeys(workspaceId);
        }
        String cleanWs = (workspaceId == null || workspaceId.trim().isEmpty()) ? null : workspaceId.trim();
        List<V16Models.AppApiKeyRecord> out = new ArrayList<>();
        for (V16Models.AppApiKeyRecord k : memoryApiKeys.values()) {
            if (cleanWs != null && !cleanWs.equals(k.getWorkspaceId())) {
                continue;
            }
            out.add(new V16Models.AppApiKeyRecord(k));
        }
        out.sort((a, b) -> Long.compare(b.getCreatedAt(), a.getCreatedAt()));
        return out;
    }

    public synchronized boolean deleteApiKey(String keyId) {
        if (keyId == null || keyId.trim().isEmpty()) {
            return false;
        }
        if (isDatabaseMode()) {
            return h2Database.deleteApiKey(keyId);
        }
        return memoryApiKeys.remove(keyId.trim()) != null;
    }

    public synchronized void touchApiKeyLastUsed(String keyId, long usedAtEpochMs) {
        if (keyId == null || keyId.trim().isEmpty()) {
            return;
        }
        long ts = usedAtEpochMs > 0L ? usedAtEpochMs : System.currentTimeMillis();
        if (isDatabaseMode()) {
            h2Database.touchApiKeyLastUsed(keyId, ts);
            return;
        }
        V16Models.AppApiKeyRecord existing = memoryApiKeys.get(keyId.trim());
        if (existing != null) {
            existing.setLastUsedAt(Long.valueOf(ts));
        }
    }

    // -------------------------------------------------------------------------
    // v1.8.0 Payout Batches (Schema v8, with MEMORY/JSON fallback)
    // -------------------------------------------------------------------------

    public synchronized void savePayoutBatch(V18Models.PayoutBatchRecord batch) {
        if (batch == null || batch.getBatchId() == null || batch.getBatchId().trim().isEmpty()) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.savePayoutBatch(batch);
            return;
        }
        V18Models.PayoutBatchRecord copy = new V18Models.PayoutBatchRecord(batch);
        if (copy.getCreatedAt() <= 0L) {
            copy.setCreatedAt(System.currentTimeMillis());
        }
        memoryPayoutBatches.put(copy.getBatchId().trim(), copy);
    }

    public synchronized Optional<V18Models.PayoutBatchRecord> findPayoutBatch(String batchId) {
        if (batchId == null || batchId.trim().isEmpty()) {
            return Optional.empty();
        }
        if (isDatabaseMode()) {
            return h2Database.findPayoutBatch(batchId);
        }
        V18Models.PayoutBatchRecord found = memoryPayoutBatches.get(batchId.trim());
        return found == null ? Optional.empty() : Optional.of(new V18Models.PayoutBatchRecord(found));
    }

    public synchronized List<V18Models.PayoutBatchRecord> listPayoutBatches() {
        return listPayoutBatches(null);
    }

    public synchronized List<V18Models.PayoutBatchRecord> listPayoutBatches(String workspaceId) {
        if (isDatabaseMode()) {
            return h2Database.listPayoutBatches(workspaceId);
        }
        String cleanWs = (workspaceId == null || workspaceId.trim().isEmpty()) ? null : workspaceId.trim();
        boolean filterWs = cleanWs != null && !"all".equalsIgnoreCase(cleanWs) && !"*".equals(cleanWs);
        List<V18Models.PayoutBatchRecord> out = new ArrayList<>();
        for (V18Models.PayoutBatchRecord b : memoryPayoutBatches.values()) {
            if (filterWs && !cleanWs.equals(b.getWorkspaceId())) {
                continue;
            }
            out.add(new V18Models.PayoutBatchRecord(b));
        }
        out.sort((a, b) -> {
            int cmp = Long.compare(b.getCreatedAt(), a.getCreatedAt());
            if (cmp != 0) {
                return cmp;
            }
            String idA = a.getBatchId() == null ? "" : a.getBatchId();
            String idB = b.getBatchId() == null ? "" : b.getBatchId();
            return idB.compareTo(idA);
        });
        return out;
    }

    public synchronized boolean deletePayoutBatch(String batchId) {
        if (batchId == null || batchId.trim().isEmpty()) {
            return false;
        }
        if (isDatabaseMode()) {
            return h2Database.deletePayoutBatch(batchId);
        }
        return memoryPayoutBatches.remove(batchId.trim()) != null;
    }

    // -------------------------------------------------------------------------
    // v1.8.3 Global Audit Logs (Schema v9, with MEMORY/JSON fallback)
    // -------------------------------------------------------------------------

    public synchronized void saveAuditLog(V183GovernanceModels.AuditLogRecord record) {
        if (record == null || record.getAuditId() == null || record.getAuditId().trim().isEmpty()) {
            return;
        }
        if (isDatabaseMode()) {
            h2Database.saveAuditLog(record);
            return;
        }
        V183GovernanceModels.AuditLogRecord copy = new V183GovernanceModels.AuditLogRecord(record);
        if (copy.getCreatedAt() <= 0L) {
            copy.setCreatedAt(System.currentTimeMillis());
        }
        memoryAuditLogs.add(copy);
        if (memoryAuditLogs.size() > 2000) {
            memoryAuditLogs.subList(0, memoryAuditLogs.size() - 2000).clear();
        }
    }

    public synchronized List<V183GovernanceModels.AuditLogRecord> listAuditLogs(
            String workspaceId,
            String action,
            String actor,
            int limit) {
        int safeLimit = cn.crowdos.server.persistence.AuditLogRepository.clampLimit(limit);
        if (isDatabaseMode()) {
            return h2Database.listAuditLogs(workspaceId, action, actor, safeLimit);
        }
        String cleanWs = (workspaceId == null || workspaceId.trim().isEmpty()) ? null : workspaceId.trim();
        boolean filterWs = cleanWs != null && !"all".equalsIgnoreCase(cleanWs) && !"*".equals(cleanWs);
        String cleanAction = (action == null || action.trim().isEmpty()) ? null : action.trim().toUpperCase(Locale.ROOT);
        String cleanActor = (actor == null || actor.trim().isEmpty()) ? null : actor.trim().toLowerCase(Locale.ROOT);

        List<V183GovernanceModels.AuditLogRecord> filtered = new ArrayList<>();
        for (V183GovernanceModels.AuditLogRecord r : memoryAuditLogs) {
            if (r == null) {
                continue;
            }
            if (filterWs && !cleanWs.equals(r.getWorkspaceId())) {
                continue;
            }
            if (cleanAction != null && !cleanAction.equalsIgnoreCase(r.getAction())) {
                continue;
            }
            if (cleanActor != null) {
                String u = r.getActorUsername() == null ? "" : r.getActorUsername().toLowerCase(Locale.ROOT);
                String uid = r.getActorUserId() == null ? "" : r.getActorUserId().toLowerCase(Locale.ROOT);
                if (!u.contains(cleanActor) && !uid.contains(cleanActor)) {
                    continue;
                }
            }
            filtered.add(new V183GovernanceModels.AuditLogRecord(r));
        }
        filtered.sort((a, b) -> {
            int cmp = Long.compare(b.getCreatedAt(), a.getCreatedAt());
            if (cmp != 0) {
                return cmp;
            }
            String idA = a.getAuditId() == null ? "" : a.getAuditId();
            String idB = b.getAuditId() == null ? "" : b.getAuditId();
            return idB.compareTo(idA);
        });
        if (filtered.size() > safeLimit) {
            return new ArrayList<>(filtered.subList(0, safeLimit));
        }
        return filtered;
    }

    public synchronized int deleteAuditLogsByWorkspace(String workspaceId) {
        if (workspaceId == null || workspaceId.trim().isEmpty()) {
            return 0;
        }
        String trimmed = workspaceId.trim();
        if (isDatabaseMode()) {
            return h2Database.deleteAuditLogsByWorkspace(trimmed);
        }
        int before = memoryAuditLogs.size();
        memoryAuditLogs.removeIf(r -> r != null && trimmed.equals(r.getWorkspaceId()));
        return before - memoryAuditLogs.size();
    }

    private Optional<PersistedRuntimeState> loadFromH2() {
        Optional<String> jsonOpt = h2Database.loadSnapshotJson();
        List<MediaItemView> h2Media = h2Database.listActiveMediaMetadata();
        Map<String, List<TrajectoryPoint>> h2Trajectories = h2Database.loadAllTrajectories(
                FieldDeploymentServiceImpl.MAX_TRAJECTORY_POINTS_PER_PARTICIPANT
        );
        if (!jsonOpt.isPresent() && h2Media.isEmpty() && h2Trajectories.isEmpty()) {
            return Optional.empty();
        }
        PersistedRuntimeState state = null;
        if (jsonOpt.isPresent()) {
            try {
                state = objectMapper.readValue(jsonOpt.get(), PersistedRuntimeState.class);
            } catch (IOException | RuntimeException ex) {
                LOGGER.warn("Ignoring corrupt H2 snapshot JSON in {}: {}", h2Database.getJdbcUrl(), ex.getMessage());
            }
        }
        if (state == null) {
            if (h2Media.isEmpty() && h2Trajectories.isEmpty()) {
                return Optional.empty();
            }
            state = new PersistedRuntimeState();
        }
        state.setMediaItems(h2Media);
        state.setTrajectories(h2Trajectories);
        return Optional.of(state);
    }

    private void clearJsonMediaDirectory() {
        if (mediaDir == null || !Files.isDirectory(mediaDir)) {
            return;
        }
        try (Stream<Path> files = Files.list(mediaDir)) {
            Iterator<Path> it = files.iterator();
            while (it.hasNext()) {
                Path p = it.next();
                if (Files.isRegularFile(p)) {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException ignored) {
                        // Best-effort cleanup
                    }
                }
            }
        } catch (IOException ex) {
            LOGGER.warn("Failed to list media directory {} during clear: {}", mediaDir, ex.getMessage());
        }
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

    private static ObjectMapper createObjectMapper() {
        ObjectMapper mapper = new ObjectMapper();
        mapper.enable(SerializationFeature.INDENT_OUTPUT);
        mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        return mapper;
    }

    /**
     * JSON-serializable snapshot of all live server runtime state.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PersistedRuntimeState {

        private int schemaVersion = 9;
        private String activeCampaignId;
        private String activeAlgorithm = "DefaultAlgo";
        private int stepNumber;
        private long taskSequence;
        private long participantSequence;
        private long savedAtEpochMs;
        private boolean privacyEnabled = false;
        private double privacyEpsilon = 0.5;
        private long privacySeed = 42L;
        private List<LiveTaskView> tasks = new ArrayList<>();
        private List<LiveParticipantView> participants = new ArrayList<>();
        private List<AssignmentEdge> assignments = new ArrayList<>();
        private List<TaskSubmission> submissions = new ArrayList<>();
        private Map<String, Integer> completedSubmissionsByParticipant = new LinkedHashMap<>();
        private List<MediaItemView> mediaItems = new ArrayList<>();
        private Map<String, List<TrajectoryPoint>> trajectories = new LinkedHashMap<>();

        public PersistedRuntimeState() {
        }

        public int getSchemaVersion() {
            return schemaVersion;
        }

        public void setSchemaVersion(int schemaVersion) {
            this.schemaVersion = schemaVersion;
        }

        public String getActiveCampaignId() {
            return activeCampaignId;
        }

        public void setActiveCampaignId(String activeCampaignId) {
            this.activeCampaignId = activeCampaignId;
        }

        public String getActiveAlgorithm() {
            return activeAlgorithm;
        }

        public void setActiveAlgorithm(String activeAlgorithm) {
            this.activeAlgorithm = activeAlgorithm;
        }

        public int getStepNumber() {
            return stepNumber;
        }

        public void setStepNumber(int stepNumber) {
            this.stepNumber = Math.max(0, stepNumber);
        }

        public long getTaskSequence() {
            return taskSequence;
        }

        public void setTaskSequence(long taskSequence) {
            this.taskSequence = Math.max(0L, taskSequence);
        }

        public long getParticipantSequence() {
            return participantSequence;
        }

        public void setParticipantSequence(long participantSequence) {
            this.participantSequence = Math.max(0L, participantSequence);
        }

        public long getSavedAtEpochMs() {
            return savedAtEpochMs;
        }

        public void setSavedAtEpochMs(long savedAtEpochMs) {
            this.savedAtEpochMs = savedAtEpochMs;
        }

        public boolean isPrivacyEnabled() {
            return privacyEnabled;
        }

        public void setPrivacyEnabled(boolean privacyEnabled) {
            this.privacyEnabled = privacyEnabled;
        }

        public double getPrivacyEpsilon() {
            return privacyEpsilon;
        }

        public void setPrivacyEpsilon(double privacyEpsilon) {
            if (Double.isFinite(privacyEpsilon) && privacyEpsilon > 0.0) {
                this.privacyEpsilon = privacyEpsilon;
            }
        }

        public long getPrivacySeed() {
            return privacySeed;
        }

        public void setPrivacySeed(long privacySeed) {
            this.privacySeed = privacySeed;
        }

        public List<LiveTaskView> getTasks() {
            return tasks;
        }

        public void setTasks(List<LiveTaskView> tasks) {
            this.tasks = tasks == null ? new ArrayList<LiveTaskView>() : new ArrayList<>(tasks);
        }

        public List<LiveParticipantView> getParticipants() {
            return participants;
        }

        public void setParticipants(List<LiveParticipantView> participants) {
            this.participants = participants == null
                    ? new ArrayList<LiveParticipantView>()
                    : new ArrayList<>(participants);
        }

        public List<AssignmentEdge> getAssignments() {
            return assignments;
        }

        public void setAssignments(List<AssignmentEdge> assignments) {
            this.assignments = assignments == null
                    ? new ArrayList<AssignmentEdge>()
                    : new ArrayList<>(assignments);
        }

        public List<TaskSubmission> getSubmissions() {
            return submissions;
        }

        public void setSubmissions(List<TaskSubmission> submissions) {
            this.submissions = submissions == null
                    ? new ArrayList<TaskSubmission>()
                    : new ArrayList<>(submissions);
        }

        public Map<String, Integer> getCompletedSubmissionsByParticipant() {
            return completedSubmissionsByParticipant;
        }

        public void setCompletedSubmissionsByParticipant(Map<String, Integer> completedSubmissionsByParticipant) {
            this.completedSubmissionsByParticipant = completedSubmissionsByParticipant == null
                    ? new LinkedHashMap<String, Integer>()
                    : new LinkedHashMap<>(completedSubmissionsByParticipant);
        }

        public List<MediaItemView> getMediaItems() {
            return mediaItems;
        }

        public void setMediaItems(List<MediaItemView> mediaItems) {
            this.mediaItems = mediaItems == null
                    ? new ArrayList<MediaItemView>()
                    : new ArrayList<>(mediaItems);
        }

        public Map<String, List<TrajectoryPoint>> getTrajectories() {
            return trajectories;
        }

        public void setTrajectories(Map<String, List<TrajectoryPoint>> trajectories) {
            this.trajectories = new LinkedHashMap<>();
            if (trajectories != null) {
                for (Map.Entry<String, List<TrajectoryPoint>> entry : trajectories.entrySet()) {
                    if (entry.getKey() != null) {
                        this.trajectories.put(
                                entry.getKey(),
                                entry.getValue() == null
                                        ? new ArrayList<TrajectoryPoint>()
                                        : new ArrayList<>(entry.getValue())
                        );
                    }
                }
            }
        }
    }
}
