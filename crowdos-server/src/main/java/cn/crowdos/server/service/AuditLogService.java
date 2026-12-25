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

import cn.crowdos.server.config.FieldPasscodeFilter;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V183GovernanceModels;
import cn.crowdos.server.persistence.AuditLogRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Non-blocking global governance audit log service backed by {@link RuntimeStateStore}
 * ({@code crowdos_audit_logs}, Schema v9).
 *
 * <p>Never logs passwords, JWT tokens, API keys, secrets, or plaintext payout account numbers,
 * and strictly bounds all read queries and CSV exports.</p>
 */
@Service
public class AuditLogService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuditLogService.class);
    private static final DateTimeFormatter ISO_UTC = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC);

    private final RuntimeStateStore stateStore;

    @Autowired
    public AuditLogService(RuntimeStateStore stateStore) {
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
    }

    /**
     * Records a governance or payout audit event non-blockingly using an optional authenticated
     * {@link UserAccountView} actor.
     *
     * @param workspaceId workspace identifier (defaults to {@code ws-default} when blank)
     * @param actor       authenticated user view (may be {@code null} in open mode)
     * @param action      canonical action code (e.g. {@code TASK_CREATE}, {@code PAYOUT_BATCH_PAID})
     * @param targetType  logical target category (e.g. {@code TASK}, {@code PARTICIPANT}, {@code PAYOUT_BATCH})
     * @param targetId    target entity identifier
     * @param summary     concise human-readable description (never containing secrets/passwords/tokens)
     * @param clientIp    sanitized caller IP address (optional)
     * @return recorded {@link V183GovernanceModels.AuditLogRecord}, or {@code null} if persistence failed softly
     */
    public V183GovernanceModels.AuditLogRecord record(
            String workspaceId,
            UserAccountView actor,
            String action,
            String targetType,
            String targetId,
            String summary,
            String clientIp) {
        String actorUserId = actor != null ? actor.getUserId() : null;
        String actorUsername = actor != null ? actor.getUsername() : "local-operator";
        String actorRole = actor != null ? actor.getRole() : "SYSTEM";
        return record(workspaceId, actorUserId, actorUsername, actorRole, action, targetType, targetId, summary, clientIp);
    }

    /**
     * Records a governance or payout audit event non-blockingly using explicit actor fields.
     */
    public V183GovernanceModels.AuditLogRecord record(
            String workspaceId,
            String actorUserId,
            String actorUsername,
            String actorRole,
            String action,
            String targetType,
            String targetId,
            String summary,
            String clientIp) {
        try {
            V183GovernanceModels.AuditLogRecord rec = new V183GovernanceModels.AuditLogRecord();
            rec.setAuditId("AUD-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT));
            rec.setWorkspaceId((workspaceId == null || workspaceId.trim().isEmpty())
                    ? V16Models.DEFAULT_WORKSPACE_ID
                    : sanitizeText(workspaceId, 64));
            rec.setActorUserId(sanitizeText(actorUserId, 64));
            rec.setActorUsername(sanitizeText(actorUsername, 128));
            rec.setActorRole(sanitizeText(actorRole, 32));
            String cleanAction = sanitizeText(action, 64);
            rec.setAction(cleanAction == null ? "ACTION" : cleanAction.toUpperCase(Locale.ROOT));
            rec.setTargetType(sanitizeText(targetType, 64));
            rec.setTargetId(sanitizeText(targetId, 128));
            String cleanSummary = sanitizeSummary(summary);
            rec.setSummary(cleanSummary == null ? rec.getAction() : cleanSummary);
            rec.setClientIp(sanitizeText(clientIp, 64));
            rec.setCreatedAt(System.currentTimeMillis());
            stateStore.saveAuditLog(rec);
            return rec;
        } catch (RuntimeException ex) {
            String safeAction = sanitizeText(action, 64);
            String safeMsg = sanitizeText(ex.getMessage(), 256);
            LOGGER.warn("Non-blocking audit log write skipped for action {}: {}", safeAction, safeMsg);
            return null;
        }
    }

    /**
     * Convenience helper extracting actor identity and client IP from an active {@link HttpServletRequest}.
     */
    public V183GovernanceModels.AuditLogRecord recordFromRequest(
            HttpServletRequest request,
            String workspaceId,
            String action,
            String targetType,
            String targetId,
            String summary) {
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(request);
        String clientIp = FieldPasscodeFilter.resolveClientIp(request);
        return record(workspaceId, actor, action, targetType, targetId, summary, clientIp);
    }

    /**
     * Strictly read-only filtered query returning audit logs newest first.
     */
    public List<V183GovernanceModels.AuditLogRecord> listAuditLogs(
            String workspaceId,
            String action,
            String actor,
            Integer limit) {
        int safeLimit = AuditLogRepository.clampLimit(limit == null ? AuditLogRepository.DEFAULT_LIMIT : limit.intValue());
        return stateStore.listAuditLogs(workspaceId, action, actor, safeLimit);
    }

    /**
     * Strictly read-only UTF-8 BOM CSV export of filtered audit logs with formula-injection neutralization.
     */
    public byte[] exportAuditLogsCsv(
            String workspaceId,
            String action,
            String actor,
            Integer limit) {
        int safeLimit = AuditLogRepository.clampLimit(limit == null ? AuditLogRepository.MAX_LIMIT : limit.intValue());
        List<V183GovernanceModels.AuditLogRecord> rows = stateStore.listAuditLogs(workspaceId, action, actor, safeLimit);
        StringBuilder sb = new StringBuilder(Math.max(512, rows.size() * 128));
        sb.append('\uFEFF');
        sb.append("audit_id,workspace_id,created_at,actor_user_id,actor_username,actor_role,")
                .append("action,target_type,target_id,summary,client_ip\r\n");
        for (V183GovernanceModels.AuditLogRecord r : rows) {
            if (r == null) {
                continue;
            }
            String createdIso = r.getCreatedAt() > 0L
                    ? ISO_UTC.format(Instant.ofEpochMilli(r.getCreatedAt()))
                    : "";
            sb.append(csvCell(r.getAuditId())).append(',')
                    .append(csvCell(r.getWorkspaceId())).append(',')
                    .append(csvCell(createdIso)).append(',')
                    .append(csvCell(r.getActorUserId())).append(',')
                    .append(csvCell(r.getActorUsername())).append(',')
                    .append(csvCell(r.getActorRole())).append(',')
                    .append(csvCell(r.getAction())).append(',')
                    .append(csvCell(r.getTargetType())).append(',')
                    .append(csvCell(r.getTargetId())).append(',')
                    .append(csvCell(r.getSummary())).append(',')
                    .append(csvCell(r.getClientIp())).append("\r\n");
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String sanitizeText(String raw, int maxLen) {
        if (raw == null) {
            return null;
        }
        String clean = raw.replace('\r', ' ').replace('\n', ' ').trim();
        if (clean.isEmpty()) {
            return null;
        }
        return clean.length() <= maxLen ? clean : clean.substring(0, maxLen);
    }

    private static String sanitizeSummary(String raw) {
        String clean = sanitizeText(raw, 1024);
        if (clean == null) {
            return null;
        }
        // Defensively redact common secret/token patterns if accidentally included
        clean = clean.replaceAll("(?i)(password|passcode|api[_-]?key|secret|bearer\\s+token|authorization)\\s*[:=]\\s*\\S+", "$1=[REDACTED]");
        clean = clean.replaceAll("(?i)Bearer\\s+[A-Za-z0-9._\\-]{16,}", "Bearer [REDACTED]");
        clean = clean.replaceAll("crdos_live_[A-Za-z0-9]+", "crdos_live_[REDACTED]");
        return clean.length() <= 1024 ? clean : clean.substring(0, 1024);
    }

    private static String csvCell(String raw) {
        if (raw == null) {
            return "";
        }
        String safe = raw.replace('\r', ' ').replace('\n', ' ');
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t') {
                safe = "'" + safe;
            }
        }
        boolean needsQuote = safe.indexOf(',') >= 0 || safe.indexOf('"') >= 0;
        if (!needsQuote) {
            return safe;
        }
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}
