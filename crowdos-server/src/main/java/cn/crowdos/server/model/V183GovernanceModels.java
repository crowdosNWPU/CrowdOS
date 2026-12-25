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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Locale;

/**
 * Shared DTOs and structured domain exceptions for CrowdOS v1.8.3 Milestone 15 governance:
 * bilateral {@code MEMBER} RBAC, task ownership &amp; soft-delete Recycle Bin, global
 * {@code AuditLog}, and public demo Auto-Sandbox isolation.
 */
public final class V183GovernanceModels {

    public static final String CODE_FORBIDDEN_NOT_OWNER = "FORBIDDEN_NOT_OWNER";
    public static final String CODE_SELF_CLAIM_FORBIDDEN = "SELF_CLAIM_FORBIDDEN";
    public static final String CODE_TASK_HAS_SUBMISSIONS = "TASK_HAS_SUBMISSIONS";
    public static final String CODE_AUTH_SETTINGS_LOCKED = "AUTH_SETTINGS_LOCKED";
    public static final String CODE_ADMIN_REQUIRED = "ADMIN_REQUIRED";

    private V183GovernanceModels() {
    }

    /**
     * Structured HTTP status exception carrying an explicit machine-readable error {@code code}
     * mapped by {@code GlobalExceptionHandler}.
     */
    public static class ApiStatusException extends RuntimeException {

        private final int status;
        private final String code;

        public ApiStatusException(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = (code == null || code.trim().isEmpty()) ? null : code.trim();
        }

        public int getStatus() {
            return status;
        }

        public String getCode() {
            return code;
        }
    }

    /**
     * Global audit log record persisted in {@code crowdos_audit_logs}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AuditLogRecord {

        private String auditId;
        private String workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        private String actorUserId;
        private String actorUsername;
        private String actorRole;
        private String action;
        private String targetType;
        private String targetId;
        private String summary;
        private String clientIp;
        private long createdAt;

        public AuditLogRecord() {
        }

        public AuditLogRecord(AuditLogRecord other) {
            if (other != null) {
                this.auditId = other.auditId;
                this.workspaceId = other.workspaceId;
                this.actorUserId = other.actorUserId;
                this.actorUsername = other.actorUsername;
                this.actorRole = other.actorRole;
                this.action = other.action;
                this.targetType = other.targetType;
                this.targetId = other.targetId;
                this.summary = other.summary;
                this.clientIp = other.clientIp;
                this.createdAt = other.createdAt;
            }
        }

        public String getAuditId() {
            return auditId;
        }

        public void setAuditId(String auditId) {
            this.auditId = auditId;
        }

        public String getWorkspaceId() {
            return workspaceId;
        }

        public void setWorkspaceId(String workspaceId) {
            this.workspaceId = (workspaceId == null || workspaceId.trim().isEmpty())
                    ? V16Models.DEFAULT_WORKSPACE_ID
                    : workspaceId.trim();
        }

        public String getActorUserId() {
            return actorUserId;
        }

        public void setActorUserId(String actorUserId) {
            this.actorUserId = actorUserId;
        }

        public String getActorUsername() {
            return actorUsername;
        }

        public void setActorUsername(String actorUsername) {
            this.actorUsername = actorUsername;
        }

        public String getActorRole() {
            return actorRole;
        }

        public void setActorRole(String actorRole) {
            this.actorRole = actorRole;
        }

        public String getAction() {
            return action;
        }

        public void setAction(String action) {
            this.action = action == null ? null : action.trim().toUpperCase(Locale.ROOT);
        }

        public String getTargetType() {
            return targetType;
        }

        public void setTargetType(String targetType) {
            this.targetType = targetType;
        }

        public String getTargetId() {
            return targetId;
        }

        public void setTargetId(String targetId) {
            this.targetId = targetId;
        }

        public String getSummary() {
            return summary;
        }

        public void setSummary(String summary) {
            this.summary = summary;
        }

        public String getClientIp() {
            return clientIp;
        }

        public void setClientIp(String clientIp) {
            this.clientIp = clientIp;
        }

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long createdAt) {
            this.createdAt = createdAt;
        }
    }

    /**
     * Response DTO returned by soft-delete {@code DELETE /api/v1/tasks/{taskId}}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class DeleteTaskResponse {

        private String taskId;
        private boolean deleted;
        private boolean softDeleted;
        private Long deletedAt;
        private String deletedBy;
        private String deleteReason;

        public DeleteTaskResponse() {
        }

        public DeleteTaskResponse(
                String taskId,
                boolean deleted,
                boolean softDeleted,
                Long deletedAt,
                String deletedBy,
                String deleteReason) {
            this.taskId = taskId;
            this.deleted = deleted;
            this.softDeleted = softDeleted;
            this.deletedAt = deletedAt;
            this.deletedBy = deletedBy;
            this.deleteReason = deleteReason;
        }

        public String getTaskId() {
            return taskId;
        }

        public void setTaskId(String taskId) {
            this.taskId = taskId;
        }

        public boolean isDeleted() {
            return deleted;
        }

        public void setDeleted(boolean deleted) {
            this.deleted = deleted;
        }

        public boolean isSoftDeleted() {
            return softDeleted;
        }

        public void setSoftDeleted(boolean softDeleted) {
            this.softDeleted = softDeleted;
        }

        public Long getDeletedAt() {
            return deletedAt;
        }

        public void setDeletedAt(Long deletedAt) {
            this.deletedAt = deletedAt;
        }

        public String getDeletedBy() {
            return deletedBy;
        }

        public void setDeletedBy(String deletedBy) {
            this.deletedBy = deletedBy;
        }

        public String getDeleteReason() {
            return deleteReason;
        }

        public void setDeleteReason(String deleteReason) {
            this.deleteReason = deleteReason;
        }
    }

    /**
     * Response DTO returned by physical purge {@code DELETE /api/v1/tasks/{taskId}/purge}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class PurgeTaskResponse {

        private String taskId;
        private boolean purged;

        public PurgeTaskResponse() {
        }

        public PurgeTaskResponse(String taskId, boolean purged) {
            this.taskId = taskId;
            this.purged = purged;
        }

        public String getTaskId() {
            return taskId;
        }

        public void setTaskId(String taskId) {
            this.taskId = taskId;
        }

        public boolean isPurged() {
            return purged;
        }

        public void setPurged(boolean purged) {
            this.purged = purged;
        }
    }

    /**
     * Response DTO returned by {@code GET /api/v1/demo/sandbox-status}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SandboxStatusResponse {

        private boolean autoSandbox;
        private boolean lockAuthSettings;
        private int sandboxTtlHours;
        private int activeSandboxCount;
        private String currentWorkspaceId;
        private boolean isGuestWorkspace;
        private Long expiresAt;

        public SandboxStatusResponse() {
        }

        public boolean isAutoSandbox() {
            return autoSandbox;
        }

        public void setAutoSandbox(boolean autoSandbox) {
            this.autoSandbox = autoSandbox;
        }

        public boolean isLockAuthSettings() {
            return lockAuthSettings;
        }

        public void setLockAuthSettings(boolean lockAuthSettings) {
            this.lockAuthSettings = lockAuthSettings;
        }

        public int getSandboxTtlHours() {
            return sandboxTtlHours;
        }

        public void setSandboxTtlHours(int sandboxTtlHours) {
            this.sandboxTtlHours = sandboxTtlHours;
        }

        public int getActiveSandboxCount() {
            return activeSandboxCount;
        }

        public void setActiveSandboxCount(int activeSandboxCount) {
            this.activeSandboxCount = Math.max(0, activeSandboxCount);
        }

        public String getCurrentWorkspaceId() {
            return currentWorkspaceId;
        }

        public void setCurrentWorkspaceId(String currentWorkspaceId) {
            this.currentWorkspaceId = currentWorkspaceId;
        }

        @JsonProperty("isGuestWorkspace")
        public boolean getIsGuestWorkspace() {
            return isGuestWorkspace;
        }

        @JsonProperty("isGuestWorkspace")
        public void setIsGuestWorkspace(boolean guestWorkspace) {
            this.isGuestWorkspace = guestWorkspace;
        }

        public Long getExpiresAt() {
            return expiresAt;
        }

        public void setExpiresAt(Long expiresAt) {
            this.expiresAt = expiresAt;
        }
    }

    /**
     * Request DTO accepted by {@code POST /api/v1/demo/sandbox-session}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SandboxSessionRequest {

        private Boolean seedDemo;
        private Boolean resetExisting;
        private String existingWorkspaceId;

        public SandboxSessionRequest() {
        }

        public Boolean getSeedDemo() {
            return seedDemo;
        }

        public void setSeedDemo(Boolean seedDemo) {
            this.seedDemo = seedDemo;
        }

        public Boolean getResetExisting() {
            return resetExisting;
        }

        public void setResetExisting(Boolean resetExisting) {
            this.resetExisting = resetExisting;
        }

        public String getExistingWorkspaceId() {
            return existingWorkspaceId;
        }

        public void setExistingWorkspaceId(String existingWorkspaceId) {
            this.existingWorkspaceId = existingWorkspaceId;
        }
    }

    /**
     * Response DTO returned by {@code POST /api/v1/demo/sandbox-session}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SandboxSessionResponse {

        private String workspaceId;
        private String name;
        private long createdAt;
        private long expiresAt;
        private int ttlHours;
        private boolean seeded;
        private boolean autoSandbox;
        private boolean lockAuthSettings;
        private String invitePath;
        private String message;

        public SandboxSessionResponse() {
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

        public long getCreatedAt() {
            return createdAt;
        }

        public void setCreatedAt(long createdAt) {
            this.createdAt = createdAt;
        }

        public long getExpiresAt() {
            return expiresAt;
        }

        public void setExpiresAt(long expiresAt) {
            this.expiresAt = expiresAt;
        }

        public int getTtlHours() {
            return ttlHours;
        }

        public void setTtlHours(int ttlHours) {
            this.ttlHours = ttlHours;
        }

        public boolean isSeeded() {
            return seeded;
        }

        public void setSeeded(boolean seeded) {
            this.seeded = seeded;
        }

        public boolean isAutoSandbox() {
            return autoSandbox;
        }

        public void setAutoSandbox(boolean autoSandbox) {
            this.autoSandbox = autoSandbox;
        }

        public boolean isLockAuthSettings() {
            return lockAuthSettings;
        }

        public void setLockAuthSettings(boolean lockAuthSettings) {
            this.lockAuthSettings = lockAuthSettings;
        }

        public String getInvitePath() {
            return invitePath;
        }

        public void setInvitePath(String invitePath) {
            this.invitePath = invitePath;
        }

        public String getMessage() {
            return message;
        }

        public void setMessage(String message) {
            this.message = message;
        }
    }
}
