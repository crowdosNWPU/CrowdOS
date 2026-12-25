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

import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V183GovernanceModels;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * JDBC repository for global platform governance audit logs ({@code crowdos_audit_logs}, Schema v9),
 * supporting both embedded H2 2.x and PostgreSQL dialects.
 */
public class AuditLogRepository {

    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 1000;

    private final JdbcConnectionManager connectionManager;

    public AuditLogRepository(JdbcConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    public void saveAuditLog(V183GovernanceModels.AuditLogRecord record) {
        if (record == null || record.getAuditId() == null || record.getAuditId().trim().isEmpty()) {
            throw new IllegalArgumentException("AuditLogRecord with non-blank auditId is required");
        }
        String auditId = JdbcHelper.trimToMax(record.getAuditId(), 64);
        String workspaceId = JdbcHelper.trimToMax(record.getWorkspaceId(), 64);
        if (workspaceId == null) {
            workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        }
        String actorUserId = JdbcHelper.trimToMax(record.getActorUserId(), 64);
        String actorUsername = JdbcHelper.trimToMax(record.getActorUsername(), 128);
        String actorRole = JdbcHelper.trimToMax(record.getActorRole(), 32);
        String action = JdbcHelper.trimToMax(record.getAction(), 64);
        if (action == null) {
            action = "UNKNOWN";
        } else {
            action = action.toUpperCase(Locale.ROOT);
        }
        String targetType = JdbcHelper.trimToMax(record.getTargetType(), 64);
        String targetId = JdbcHelper.trimToMax(record.getTargetId(), 128);
        String summary = JdbcHelper.trimToMax(record.getSummary(), 1024);
        if (summary == null) {
            summary = action;
        }
        String clientIp = JdbcHelper.trimToMax(record.getClientIp(), 64);
        long createdAt = record.getCreatedAt() > 0L ? record.getCreatedAt() : System.currentTimeMillis();

        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO crowdos_audit_logs "
                             + "(audit_id, workspace_id, actor_user_id, actor_username, actor_role, "
                             + "action, target_type, target_id, summary, client_ip, created_at) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, auditId);
            ps.setString(2, workspaceId);
            JdbcHelper.setNullableString(ps, 3, actorUserId);
            JdbcHelper.setNullableString(ps, 4, actorUsername);
            JdbcHelper.setNullableString(ps, 5, actorRole);
            ps.setString(6, action);
            JdbcHelper.setNullableString(ps, 7, targetType);
            JdbcHelper.setNullableString(ps, 8, targetId);
            ps.setString(9, summary);
            JdbcHelper.setNullableString(ps, 10, clientIp);
            ps.setLong(11, createdAt);
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save audit log " + auditId + ": " + ex.getMessage(), ex);
        }
    }

    /**
     * Strictly read-only filtered query returning audit logs in reverse chronological order.
     */
    public List<V183GovernanceModels.AuditLogRecord> listAuditLogs(
            String workspaceId,
            String action,
            String actor,
            int limit) {
        int safeLimit = clampLimit(limit);
        String cleanWs = JdbcHelper.trimToMax(workspaceId, 64);
        boolean filterWs = cleanWs != null && !"all".equalsIgnoreCase(cleanWs) && !"*".equals(cleanWs);
        String cleanAction = JdbcHelper.trimToMax(action, 64);
        String cleanActor = JdbcHelper.trimToMax(actor, 128);

        StringBuilder sql = new StringBuilder(
                "SELECT audit_id, workspace_id, actor_user_id, actor_username, actor_role, "
                        + "action, target_type, target_id, summary, client_ip, created_at "
                        + "FROM crowdos_audit_logs WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (filterWs) {
            sql.append(" AND workspace_id = ?");
            params.add(cleanWs);
        }
        if (cleanAction != null) {
            sql.append(" AND UPPER(action) = ?");
            params.add(cleanAction.toUpperCase(Locale.ROOT));
        }
        if (cleanActor != null) {
            sql.append(" AND (LOWER(COALESCE(actor_username, '')) LIKE ? OR LOWER(COALESCE(actor_user_id, '')) LIKE ?)");
            String pattern = "%" + cleanActor.toLowerCase(Locale.ROOT) + "%";
            params.add(pattern);
            params.add(pattern);
        }
        sql.append(" ORDER BY created_at DESC, audit_id DESC LIMIT ?");
        params.add(Integer.valueOf(safeLimit));

        List<V183GovernanceModels.AuditLogRecord> out = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                Object val = params.get(i);
                if (val instanceof Integer) {
                    ps.setInt(i + 1, ((Integer) val).intValue());
                } else {
                    ps.setString(i + 1, String.valueOf(val));
                }
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(mapAuditLog(rs));
                }
            }
            return out;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list audit logs: " + ex.getMessage(), ex);
        }
    }

    public int deleteAuditLogsByWorkspace(String workspaceId) {
        if (workspaceId == null || workspaceId.trim().isEmpty()) {
            return 0;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "DELETE FROM crowdos_audit_logs WHERE workspace_id = ?")) {
            ps.setString(1, workspaceId.trim());
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to delete audit logs for workspace " + workspaceId + ": " + ex.getMessage(), ex
            );
        }
    }

    public static int clampLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_LIMIT;
        }
        return Math.min(limit, MAX_LIMIT);
    }

    private static V183GovernanceModels.AuditLogRecord mapAuditLog(ResultSet rs) throws SQLException {
        V183GovernanceModels.AuditLogRecord r = new V183GovernanceModels.AuditLogRecord();
        r.setAuditId(rs.getString("audit_id"));
        r.setWorkspaceId(rs.getString("workspace_id"));
        r.setActorUserId(rs.getString("actor_user_id"));
        r.setActorUsername(rs.getString("actor_username"));
        r.setActorRole(rs.getString("actor_role"));
        r.setAction(rs.getString("action"));
        r.setTargetType(rs.getString("target_type"));
        r.setTargetId(rs.getString("target_id"));
        r.setSummary(rs.getString("summary"));
        r.setClientIp(rs.getString("client_ip"));
        r.setCreatedAt(rs.getLong("created_at"));
        return r;
    }
}
