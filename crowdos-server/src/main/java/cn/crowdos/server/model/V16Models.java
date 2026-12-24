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
package cn.crowdos.server.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Shared DTO collection for CrowdOS v1.6.0 Open Ecosystem &amp; Quality-Gated Platform capabilities:
 * <ul>
 *   <li>Multi-tenant project workspaces ({@link WorkspaceRecord}, {@link CreateWorkspaceRequest});</li>
 *   <li>Scoped Developer API Keys ({@link AppApiKeyRecord}, {@link AppApiKeyView},
 *       {@link CreateApiKeyRequest}, {@link CreateApiKeyResponse});</li>
 *   <li>Gold-standard task calibration &amp; worker qualification tiers ({@link WorkerTier});</li>
 *   <li>Pluggable S3 / MinIO / Local media storage status ({@link MediaStorageStatusView}).</li>
 * </ul>
 */
public final class V16Models {

    public static final String DEFAULT_WORKSPACE_ID = "ws-default";
    public static final double DEFAULT_GOLD_NUMERIC_TOLERANCE = 0.05;

    private V16Models() {
    }

    /**
     * Qualification tier for crowdsensing workers, gated by gold-standard accuracy and review track record.
     */
    public enum WorkerTier {
        TRAINEE(0),
        VERIFIED(1),
        EXPERT(2);

        private final int rank;

        WorkerTier(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }

        public boolean meetsMinimum(WorkerTier minTier) {
            return minTier == null || this.rank >= minTier.rank;
        }

        public boolean meetsMinimum(String rawMinTier) {
            return meetsMinimum(fromString(rawMinTier, TRAINEE));
        }

        public static WorkerTier fromString(String raw, WorkerTier fallback) {
            WorkerTier safeFallback = fallback == null ? TRAINEE : fallback;
            if (raw == null || raw.trim().isEmpty()) {
                return safeFallback;
            }
            String normalized = raw.trim().toUpperCase(Locale.ROOT);
            for (WorkerTier tier : values()) {
                if (tier.name().equals(normalized)) {
                    return tier;
                }
            }
            return safeFallback;
        }
    }

    /**
     * Project workspace record stored in {@code crowdos_workspaces}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WorkspaceRecord {

        private String workspaceId;
        private String name;
        private String slug;
        private String description;
        private boolean defaultWorkspace;
        private long createdAt;
        private long updatedAt;
        private int taskCount;
        private int campaignCount;

        public WorkspaceRecord() {
        }

        public WorkspaceRecord(WorkspaceRecord other) {
            if (other != null) {
                this.workspaceId = other.workspaceId;
                this.name = other.name;
                this.slug = other.slug;
                this.description = other.description;
                this.defaultWorkspace = other.defaultWorkspace;
                this.createdAt = other.createdAt;
                this.updatedAt = other.updatedAt;
                this.taskCount = other.taskCount;
                this.campaignCount = other.campaignCount;
            }
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = workspaceId;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getSlug() {
            return slug;
        }

        public void setSlug(String slug) {
            this.slug = slug;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public boolean isDefaultWorkspace() {
            return defaultWorkspace;
        }

        public void setDefaultWorkspace(boolean defaultWorkspace) {
            this.defaultWorkspace = defaultWorkspace;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long createdAt) {
            this.createdAt = createdAt;
        }

        public long getUpdatedAt() {
            return updatedAt;
        }

        public void setUpdatedAt(long updatedAt) {
            this.updatedAt = updatedAt;
        }

        public int getTaskCount() {
            return taskCount;
        }

        public void setTaskCount(int taskCount) {
            this.taskCount = Math.max(0, taskCount);
        }

        public int getCampaignCount() {
            return campaignCount;
        }

        public void setCampaignCount(int campaignCount) {
            this.campaignCount = Math.max(0, campaignCount);
        }
    }

    /**
     * Request DTO for creating or updating a workspace.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CreateWorkspaceRequest {

        private String name;
        private String slug;
        private String description;

        public CreateWorkspaceRequest() {
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getSlug() {
            return slug;
        }

        public void setSlug(String slug) {
            this.slug = slug;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }
    }

    /**
     * Internal persisted record for a scoped developer API key stored in {@code crowdos_app_api_keys}.
     * The SHA-256 hash {@code keyHash} is marked {@link JsonIgnore} and must never be serialized to HTTP responses.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AppApiKeyRecord {

        private String keyId;
        private String workspaceId = DEFAULT_WORKSPACE_ID;
        private String name;
        private String keyPrefix;
        @JsonIgnore
        private String keyHash;
        private String role = "ADMIN";
        private List<String> scopes = new ArrayList<>();
        private boolean enabled = true;
        private long createdAt;
        private Long lastUsedAt;
        private Long expiresAt;

        public AppApiKeyRecord() {
        }

        public AppApiKeyRecord(AppApiKeyRecord other) {
            if (other != null) {
                this.keyId = other.keyId;
                this.workspaceId = other.workspaceId;
                this.name = other.name;
                this.keyPrefix = other.keyPrefix;
                this.keyHash = other.keyHash;
                this.role = other.role;
                this.scopes = other.scopes == null ? new ArrayList<>() : new ArrayList<>(other.scopes);
                this.enabled = other.enabled;
                this.createdAt = other.createdAt;
                this.lastUsedAt = other.lastUsedAt;
                this.expiresAt = other.expiresAt;
            }
        }

        public AppApiKeyView toView() {
            AppApiKeyView view = new AppApiKeyView();
            view.setKeyId(keyId);
            view.setWorkspaceId(workspaceId);
            view.setName(name);
            view.setKeyPrefix(keyPrefix);
            view.setRole(role);
            view.setScopes(new ArrayList<>(scopes));
            view.setEnabled(enabled);
            view.setCreatedAt(createdAt);
            view.setLastUsedAt(lastUsedAt);
            view.setExpiresAt(expiresAt);
            return view;
        }

        public String getKeyId() {
            return keyId;
        }

        public void setKeyId(String keyId) {
            this.keyId = keyId;
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = (workspaceId == null || workspaceId.trim().isEmpty())
                    ? DEFAULT_WORKSPACE_ID
                    : workspaceId.trim();
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getKeyPrefix() {
            return keyPrefix;
        }

        public void setKeyPrefix(String keyPrefix) {
            this.keyPrefix = keyPrefix;
        }

        @JsonIgnore
        public String getKeyHash() {
            return keyHash;
        }

        @JsonIgnore
        public void setKeyHash(String keyHash) {
            this.keyHash = keyHash;
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = (role == null || role.trim().isEmpty())
                    ? "ADMIN"
                    : role.trim().toUpperCase(Locale.ROOT);
        }

        public List<String> getScopes() {
            return scopes;
        }

        public void setScopes(List<String> scopes) {
            this.scopes = scopes == null ? new ArrayList<>() : new ArrayList<>(scopes);
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long createdAt) {
            this.createdAt = createdAt;
        }

        public Long getLastUsedAt() {
            return lastUsedAt;
        }

        public void setLastUsedAt(Long lastUsedAt) {
            this.lastUsedAt = lastUsedAt;
        }

        public Long getExpiresAt() {
            return expiresAt;
        }

        public void setExpiresAt(Long expiresAt) {
            this.expiresAt = expiresAt;
        }
    }

    /**
     * Public API view for a developer API key (excludes the hashed secret).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AppApiKeyView {

        private String keyId;
        private String workspaceId = DEFAULT_WORKSPACE_ID;
        private String name;
        private String keyPrefix;
        private String role = "ADMIN";
        private List<String> scopes = new ArrayList<>();
        private boolean enabled = true;
        private long createdAt;
        private Long lastUsedAt;
        private Long expiresAt;

        public AppApiKeyView() {
        }

        public String getKeyId() {
            return keyId;
        }

        public void setKeyId(String keyId) {
            this.keyId = keyId;
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = (workspaceId == null || workspaceId.trim().isEmpty())
                    ? DEFAULT_WORKSPACE_ID
                    : workspaceId.trim();
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getKeyPrefix() {
            return keyPrefix;
        }

        public void setKeyPrefix(String keyPrefix) {
            this.keyPrefix = keyPrefix;
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = role;
        }

        public List<String> getScopes() {
            return scopes;
        }

        public void setScopes(List<String> scopes) {
            this.scopes = scopes == null ? new ArrayList<>() : new ArrayList<>(scopes);
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long createdAt) {
            this.createdAt = createdAt;
        }

        public Long getLastUsedAt() {
            return lastUsedAt;
        }

        public void setLastUsedAt(Long lastUsedAt) {
            this.lastUsedAt = lastUsedAt;
        }

        public Long getExpiresAt() {
            return expiresAt;
        }

        public void setExpiresAt(Long expiresAt) {
            this.expiresAt = expiresAt;
        }
    }

    /**
     * Request DTO for issuing a scoped developer API key.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CreateApiKeyRequest {

        private String workspaceId;
        private String name;
        private String role;
        private List<String> scopes = new ArrayList<>();
        private Integer expiresInDays;

        public CreateApiKeyRequest() {
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = workspaceId;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = role;
        }

        public List<String> getScopes() {
            return scopes;
        }

        public void setScopes(List<String> scopes) {
            this.scopes = scopes == null ? new ArrayList<>() : new ArrayList<>(scopes);
        }

        public Integer getExpiresInDays() {
            return expiresInDays;
        }

        public void setExpiresInDays(Integer expiresInDays) {
            this.expiresInDays = expiresInDays;
        }
    }

    /**
     * One-time response returned when issuing a new developer API key.
     * {@code plaintextKey} is shown once and never retrievable again.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CreateApiKeyResponse {

        private AppApiKeyView apiKey;
        private String plaintextKey;

        public CreateApiKeyResponse() {
        }

        public CreateApiKeyResponse(AppApiKeyView apiKey, String plaintextKey) {
            this.apiKey = apiKey;
            this.plaintextKey = plaintextKey;
        }

        public AppApiKeyView getApiKey() {
            return apiKey;
        }

        public void setApiKey(AppApiKeyView apiKey) {
            this.apiKey = apiKey;
        }

        public String getPlaintextKey() {
            return plaintextKey;
        }

        public void setPlaintextKey(String plaintextKey) {
            this.plaintextKey = plaintextKey;
        }
    }

    /**
     * Runtime status DTO for the active media storage backend ({@code LOCAL} or {@code S3}).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class MediaStorageStatusView {

        private String storageType = "LOCAL";
        private String endpoint;
        private String bucket;
        private String region;
        private String keyPrefix;
        private boolean healthy = true;

        public MediaStorageStatusView() {
        }

        public MediaStorageStatusView(
                String storageType,
                String endpoint,
                String bucket,
                String region,
                String keyPrefix,
                boolean healthy) {
            this.storageType = storageType;
            this.endpoint = endpoint;
            this.bucket = bucket;
            this.region = region;
            this.keyPrefix = keyPrefix;
            this.healthy = healthy;
        }

        public String getStorageType() {
            return storageType;
        }

        public void setStorageType(String storageType) {
            this.storageType = (storageType == null || storageType.trim().isEmpty())
                    ? "LOCAL"
                    : storageType.trim().toUpperCase(Locale.ROOT);
        }

        public String getEndpoint() {
            return endpoint;
        }

        public void setEndpoint(String endpoint) {
            this.endpoint = endpoint;
        }

        public String getBucket() {
            return bucket;
        }

        public void setBucket(String bucket) {
            this.bucket = bucket;
        }

        public String getRegion() {
            return region;
        }

        public void setRegion(String region) {
            this.region = region;
        }

        public String getKeyPrefix() {
            return keyPrefix;
        }

        public void setKeyPrefix(String keyPrefix) {
            this.keyPrefix = keyPrefix;
        }

        public boolean isHealthy() {
            return healthy;
        }

        public void setHealthy(boolean healthy) {
            this.healthy = healthy;
        }
    }
}
