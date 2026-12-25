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

import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V18Models;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * JDBC repository managing Paper-OS task orchestration tables ({@code crowdos_task_groups},
 * {@code crowdos_task_schedules}, {@code crowdos_task_bundles}), multi-tenant workspace /
 * developer API key tables ({@code crowdos_workspaces}, {@code crowdos_app_api_keys}), and
 * auditable payout batches ({@code crowdos_payout_batches}).
 */
public class PaperOsTenantRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger(PaperOsTenantRepository.class);

    private final JdbcConnectionManager connectionManager;

    public PaperOsTenantRepository(JdbcConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private static class ScheduleConfigPayload {
        public CreateTaskRequest taskTemplate;
        public V15Models.PolygonDecomposeRequest polygonRequest;
        public V15Models.PolylineDecomposeRequest polylineRequest;
    }

    // -------------------------------------------------------------------------
    // crowdos_task_groups
    // -------------------------------------------------------------------------

    public void saveTaskGroup(V15Models.TaskGroupRecord group) {
        if (group == null || group.getGroupId() == null || group.getGroupId().trim().isEmpty()) {
            throw new IllegalArgumentException("TaskGroupRecord with non-blank groupId is required");
        }
        String groupId = JdbcHelper.trimToMax(group.getGroupId(), 64);
        String campaignId = JdbcHelper.trimToMax(group.getCampaignId(), 64);
        String name = JdbcHelper.trimToMax(group.getName(), 255);
        if (name == null) {
            name = groupId;
        }
        String description = JdbcHelper.trimToMax(group.getDescription(), 1024);
        String groupType = JdbcHelper.trimToMax(group.getGroupType(), 32);
        if (groupType == null) {
            groupType = "SINGLE";
        }
        String childIdsJson = JdbcHelper.serializeStringList(group.getChildTaskIds());
        long createdAt = group.getCreatedAt() > 0L ? group.getCreatedAt() : System.currentTimeMillis();
        boolean pg = connectionManager.isPostgresDialect();

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_task_groups "
                            + "SET campaign_id = ?, name = ?, description = ?, group_type = ?, "
                            + "geometry_json = ?, child_task_ids_json = ?, created_at = ? "
                            + "WHERE group_id = ?")) {
                JdbcHelper.setNullableString(ps, 1, campaignId);
                ps.setString(2, name);
                JdbcHelper.setNullableString(ps, 3, description);
                ps.setString(4, groupType);
                JdbcHelper.setNullableClob(ps, 5, group.getGeometryJson(), pg);
                JdbcHelper.setNullableClob(ps, 6, childIdsJson, pg);
                ps.setLong(7, createdAt);
                ps.setString(8, groupId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_task_groups "
                                + "(group_id, campaign_id, name, description, group_type, geometry_json, "
                                + "child_task_ids_json, created_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, groupId);
                    JdbcHelper.setNullableString(ps, 2, campaignId);
                    ps.setString(3, name);
                    JdbcHelper.setNullableString(ps, 4, description);
                    ps.setString(5, groupType);
                    JdbcHelper.setNullableClob(ps, 6, group.getGeometryJson(), pg);
                    JdbcHelper.setNullableClob(ps, 7, childIdsJson, pg);
                    ps.setLong(8, createdAt);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save task group " + groupId + ": " + ex.getMessage(), ex);
        }
    }

    public Optional<V15Models.TaskGroupRecord> findTaskGroup(String groupId) {
        if (groupId == null || groupId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT group_id, campaign_id, name, description, group_type, geometry_json, "
                             + "child_task_ids_json, created_at "
                             + "FROM crowdos_task_groups WHERE group_id = ?")) {
            ps.setString(1, groupId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapTaskGroup(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find task group: " + ex.getMessage(), ex);
        }
    }

    public List<V15Models.TaskGroupRecord> listTaskGroups() {
        return listTaskGroups(null);
    }

    public List<V15Models.TaskGroupRecord> listTaskGroups(String campaignId) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        String sql = cleanCampaign == null
                ? "SELECT group_id, campaign_id, name, description, group_type, geometry_json, "
                        + "child_task_ids_json, created_at FROM crowdos_task_groups ORDER BY created_at DESC, group_id DESC"
                : "SELECT group_id, campaign_id, name, description, group_type, geometry_json, "
                        + "child_task_ids_json, created_at FROM crowdos_task_groups WHERE campaign_id = ? "
                        + "ORDER BY created_at DESC, group_id DESC";
        List<V15Models.TaskGroupRecord> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (cleanCampaign != null) {
                ps.setString(1, cleanCampaign);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapTaskGroup(rs));
                }
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list task groups: " + ex.getMessage(), ex);
        }
    }

    public boolean deleteTaskGroup(String groupId) {
        if (groupId == null || groupId.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM crowdos_task_groups WHERE group_id = ?")) {
            ps.setString(1, groupId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to delete task group: " + ex.getMessage(), ex);
        }
    }

    public int assignCampaignToActiveTaskGroups(String campaignId) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        if (cleanCampaign == null) {
            return 0;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_task_groups SET campaign_id = ? WHERE campaign_id IS NULL")) {
            ps.setString(1, cleanCampaign);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to assign campaign to task groups: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // crowdos_task_schedules
    // -------------------------------------------------------------------------

    public void saveTaskSchedule(V15Models.TaskScheduleRecord schedule) {
        if (schedule == null || schedule.getScheduleId() == null || schedule.getScheduleId().trim().isEmpty()) {
            throw new IllegalArgumentException("TaskScheduleRecord with non-blank scheduleId is required");
        }
        String scheduleId = JdbcHelper.trimToMax(schedule.getScheduleId(), 64);
        String campaignId = JdbcHelper.trimToMax(schedule.getCampaignId(), 64);
        String name = JdbcHelper.trimToMax(schedule.getName(), 255);
        if (name == null) {
            name = scheduleId;
        }
        String description = JdbcHelper.trimToMax(schedule.getDescription(), 1024);
        ScheduleConfigPayload cfg = new ScheduleConfigPayload();
        cfg.taskTemplate = schedule.getTaskTemplate();
        cfg.polygonRequest = schedule.getPolygonRequest();
        cfg.polylineRequest = schedule.getPolylineRequest();
        String configJson = JdbcHelper.serializeObject(cfg);
        long createdAt = schedule.getCreatedAt() > 0L ? schedule.getCreatedAt() : System.currentTimeMillis();
        boolean pg = connectionManager.isPostgresDialect();

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_task_schedules "
                            + "SET campaign_id = ?, name = ?, description = ?, interval_minutes = ?, "
                            + "enabled = ?, config_json = ?, last_triggered_at = ?, next_run_at = ?, "
                            + "run_count = ?, created_at = ? "
                            + "WHERE schedule_id = ?")) {
                JdbcHelper.setNullableString(ps, 1, campaignId);
                ps.setString(2, name);
                JdbcHelper.setNullableString(ps, 3, description);
                ps.setInt(4, Math.max(1, schedule.getIntervalMinutes()));
                ps.setBoolean(5, schedule.isEnabled());
                JdbcHelper.setNullableClob(ps, 6, configJson, pg);
                JdbcHelper.setNullableLong(ps, 7, schedule.getLastTriggeredAt());
                JdbcHelper.setNullableLong(ps, 8, schedule.getNextRunAt());
                ps.setInt(9, Math.max(0, schedule.getRunCount()));
                ps.setLong(10, createdAt);
                ps.setString(11, scheduleId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_task_schedules "
                                + "(schedule_id, campaign_id, name, description, interval_minutes, enabled, "
                                + "config_json, last_triggered_at, next_run_at, run_count, created_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, scheduleId);
                    JdbcHelper.setNullableString(ps, 2, campaignId);
                    ps.setString(3, name);
                    JdbcHelper.setNullableString(ps, 4, description);
                    ps.setInt(5, Math.max(1, schedule.getIntervalMinutes()));
                    ps.setBoolean(6, schedule.isEnabled());
                    JdbcHelper.setNullableClob(ps, 7, configJson, pg);
                    JdbcHelper.setNullableLong(ps, 8, schedule.getLastTriggeredAt());
                    JdbcHelper.setNullableLong(ps, 9, schedule.getNextRunAt());
                    ps.setInt(10, Math.max(0, schedule.getRunCount()));
                    ps.setLong(11, createdAt);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save task schedule " + scheduleId + ": " + ex.getMessage(), ex);
        }
    }

    public Optional<V15Models.TaskScheduleRecord> findTaskSchedule(String scheduleId) {
        if (scheduleId == null || scheduleId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT schedule_id, campaign_id, name, description, interval_minutes, enabled, "
                             + "config_json, last_triggered_at, next_run_at, run_count, created_at "
                             + "FROM crowdos_task_schedules WHERE schedule_id = ?")) {
            ps.setString(1, scheduleId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapTaskSchedule(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find task schedule: " + ex.getMessage(), ex);
        }
    }

    public List<V15Models.TaskScheduleRecord> listTaskSchedules() {
        return listTaskSchedules(null);
    }

    public List<V15Models.TaskScheduleRecord> listTaskSchedules(String campaignId) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        String sql = cleanCampaign == null
                ? "SELECT schedule_id, campaign_id, name, description, interval_minutes, enabled, "
                        + "config_json, last_triggered_at, next_run_at, run_count, created_at "
                        + "FROM crowdos_task_schedules ORDER BY created_at DESC, schedule_id DESC"
                : "SELECT schedule_id, campaign_id, name, description, interval_minutes, enabled, "
                        + "config_json, last_triggered_at, next_run_at, run_count, created_at "
                        + "FROM crowdos_task_schedules WHERE campaign_id = ? ORDER BY created_at DESC, schedule_id DESC";
        List<V15Models.TaskScheduleRecord> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (cleanCampaign != null) {
                ps.setString(1, cleanCampaign);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapTaskSchedule(rs));
                }
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list task schedules: " + ex.getMessage(), ex);
        }
    }

    public boolean deleteTaskSchedule(String scheduleId) {
        if (scheduleId == null || scheduleId.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM crowdos_task_schedules WHERE schedule_id = ?")) {
            ps.setString(1, scheduleId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to delete task schedule: " + ex.getMessage(), ex);
        }
    }

    public int assignCampaignToActiveTaskSchedules(String campaignId) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        if (cleanCampaign == null) {
            return 0;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_task_schedules SET campaign_id = ? WHERE campaign_id IS NULL")) {
            ps.setString(1, cleanCampaign);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to assign campaign to task schedules: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // crowdos_task_bundles
    // -------------------------------------------------------------------------

    public void saveTaskBundle(V15Models.TaskBundleRecord bundle) {
        if (bundle == null || bundle.getBundleId() == null || bundle.getBundleId().trim().isEmpty()) {
            throw new IllegalArgumentException("TaskBundleRecord with non-blank bundleId is required");
        }
        String bundleId = JdbcHelper.trimToMax(bundle.getBundleId(), 64);
        String campaignId = JdbcHelper.trimToMax(bundle.getCampaignId(), 64);
        String name = JdbcHelper.trimToMax(bundle.getName(), 255);
        if (name == null) {
            name = bundleId;
        }
        String taskIdsJson = JdbcHelper.serializeStringList(bundle.getTaskIds());
        String stopsJson = JdbcHelper.serializeObject(
                bundle.getOrderedStops() == null ? Collections.emptyList() : bundle.getOrderedStops()
        );
        String status = JdbcHelper.trimToMax(bundle.getStatus(), 32);
        if (status == null) {
            status = "OPEN";
        }
        String claimedBy = JdbcHelper.trimToMax(bundle.getClaimedByParticipantId(), 64);
        long createdAt = bundle.getCreatedAt() > 0L ? bundle.getCreatedAt() : System.currentTimeMillis();
        boolean pg = connectionManager.isPostgresDialect();

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_task_bundles "
                            + "SET campaign_id = ?, name = ?, task_ids_json = ?, stops_json = ?, "
                            + "total_reward = ?, estimated_route_meters = ?, status = ?, claimed_by = ?, "
                            + "created_at = ?, claimed_at = ? "
                            + "WHERE bundle_id = ?")) {
                JdbcHelper.setNullableString(ps, 1, campaignId);
                ps.setString(2, name);
                JdbcHelper.setNullableClob(ps, 3, taskIdsJson, pg);
                JdbcHelper.setNullableClob(ps, 4, stopsJson, pg);
                ps.setDouble(5, JdbcHelper.safeFinite(bundle.getTotalReward(), 0.0));
                ps.setDouble(6, JdbcHelper.safeFinite(bundle.getEstimatedRouteMeters(), 0.0));
                ps.setString(7, status);
                JdbcHelper.setNullableString(ps, 8, claimedBy);
                ps.setLong(9, createdAt);
                JdbcHelper.setNullableLong(ps, 10, bundle.getClaimedAt());
                ps.setString(11, bundleId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_task_bundles "
                                + "(bundle_id, campaign_id, name, task_ids_json, stops_json, total_reward, "
                                + "estimated_route_meters, status, claimed_by, created_at, claimed_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, bundleId);
                    JdbcHelper.setNullableString(ps, 2, campaignId);
                    ps.setString(3, name);
                    JdbcHelper.setNullableClob(ps, 4, taskIdsJson, pg);
                    JdbcHelper.setNullableClob(ps, 5, stopsJson, pg);
                    ps.setDouble(6, JdbcHelper.safeFinite(bundle.getTotalReward(), 0.0));
                    ps.setDouble(7, JdbcHelper.safeFinite(bundle.getEstimatedRouteMeters(), 0.0));
                    ps.setString(8, status);
                    JdbcHelper.setNullableString(ps, 9, claimedBy);
                    ps.setLong(10, createdAt);
                    JdbcHelper.setNullableLong(ps, 11, bundle.getClaimedAt());
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save task bundle " + bundleId + ": " + ex.getMessage(), ex);
        }
    }

    public Optional<V15Models.TaskBundleRecord> findTaskBundle(String bundleId) {
        if (bundleId == null || bundleId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT bundle_id, campaign_id, name, task_ids_json, stops_json, total_reward, "
                             + "estimated_route_meters, status, claimed_by, created_at, claimed_at "
                             + "FROM crowdos_task_bundles WHERE bundle_id = ?")) {
            ps.setString(1, bundleId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapTaskBundle(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find task bundle: " + ex.getMessage(), ex);
        }
    }

    public List<V15Models.TaskBundleRecord> listTaskBundles() {
        return listTaskBundles(null, null);
    }

    public List<V15Models.TaskBundleRecord> listTaskBundles(String campaignId, String status) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        String cleanStatus = JdbcHelper.trimToMax(status, 32);
        StringBuilder sql = new StringBuilder(
                "SELECT bundle_id, campaign_id, name, task_ids_json, stops_json, total_reward, "
                        + "estimated_route_meters, status, claimed_by, created_at, claimed_at "
                        + "FROM crowdos_task_bundles WHERE 1=1"
        );
        List<String> params = new ArrayList<>();
        if (cleanCampaign != null) {
            sql.append(" AND campaign_id = ?");
            params.add(cleanCampaign);
        }
        if (cleanStatus != null) {
            sql.append(" AND status = ?");
            params.add(cleanStatus);
        }
        sql.append(" ORDER BY created_at DESC, bundle_id DESC");
        List<V15Models.TaskBundleRecord> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapTaskBundle(rs));
                }
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list task bundles: " + ex.getMessage(), ex);
        }
    }

    public boolean deleteTaskBundle(String bundleId) {
        if (bundleId == null || bundleId.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM crowdos_task_bundles WHERE bundle_id = ?")) {
            ps.setString(1, bundleId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to delete task bundle: " + ex.getMessage(), ex);
        }
    }

    public int assignCampaignToActiveTaskBundles(String campaignId) {
        String cleanCampaign = JdbcHelper.trimToMax(campaignId, 64);
        if (cleanCampaign == null) {
            return 0;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_task_bundles SET campaign_id = ? WHERE campaign_id IS NULL")) {
            ps.setString(1, cleanCampaign);
            return ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to assign campaign to task bundles: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // crowdos_workspaces & crowdos_app_api_keys
    // -------------------------------------------------------------------------

    public void saveWorkspace(V16Models.WorkspaceRecord workspace) {
        if (workspace == null || workspace.getWorkspaceId() == null || workspace.getWorkspaceId().trim().isEmpty()) {
            throw new IllegalArgumentException("WorkspaceRecord with non-blank workspaceId is required");
        }
        String workspaceId = JdbcHelper.trimToMax(workspace.getWorkspaceId(), 64);
        String name = JdbcHelper.trimToMax(workspace.getName(), 255);
        if (name == null) {
            name = workspaceId;
        }
        String slug = JdbcHelper.trimToMax(workspace.getSlug(), 128);
        if (slug == null) {
            slug = workspaceId.toLowerCase(Locale.ROOT);
        } else {
            slug = slug.toLowerCase(Locale.ROOT);
        }
        String description = JdbcHelper.trimToMax(workspace.getDescription(), 1024);
        long now = System.currentTimeMillis();
        long createdAt = workspace.getCreatedAt() > 0L ? workspace.getCreatedAt() : now;
        long updatedAt = workspace.getUpdatedAt() > 0L ? workspace.getUpdatedAt() : now;

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_workspaces "
                            + "SET name = ?, slug = ?, description = ?, default_workspace = ?, "
                            + "created_at = ?, updated_at = ? "
                            + "WHERE workspace_id = ?")) {
                ps.setString(1, name);
                ps.setString(2, slug);
                JdbcHelper.setNullableString(ps, 3, description);
                ps.setBoolean(4, workspace.isDefaultWorkspace());
                ps.setLong(5, createdAt);
                ps.setLong(6, updatedAt);
                ps.setString(7, workspaceId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_workspaces "
                                + "(workspace_id, name, slug, description, default_workspace, created_at, updated_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, workspaceId);
                    ps.setString(2, name);
                    ps.setString(3, slug);
                    JdbcHelper.setNullableString(ps, 4, description);
                    ps.setBoolean(5, workspace.isDefaultWorkspace());
                    ps.setLong(6, createdAt);
                    ps.setLong(7, updatedAt);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save workspace " + workspaceId + " in H2: " + ex.getMessage(), ex);
        }
    }

    public Optional<V16Models.WorkspaceRecord> findWorkspace(String workspaceId) {
        if (workspaceId == null || workspaceId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = workspaceId.trim();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT workspace_id, name, slug, description, default_workspace, created_at, updated_at "
                             + "FROM crowdos_workspaces WHERE workspace_id = ?")) {
            ps.setString(1, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapWorkspace(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find workspace " + trimmed + " in H2: " + ex.getMessage(), ex);
        }
    }

    public Optional<V16Models.WorkspaceRecord> findWorkspaceBySlug(String slug) {
        if (slug == null || slug.trim().isEmpty()) {
            return Optional.empty();
        }
        String normalized = slug.trim().toLowerCase(Locale.ROOT);
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT workspace_id, name, slug, description, default_workspace, created_at, updated_at "
                             + "FROM crowdos_workspaces WHERE LOWER(slug) = ?")) {
            ps.setString(1, normalized);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapWorkspace(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException(
                    "Failed to find workspace by slug " + normalized + " in H2: " + ex.getMessage(), ex
            );
        }
    }

    public List<V16Models.WorkspaceRecord> listWorkspaces() {
        List<V16Models.WorkspaceRecord> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT workspace_id, name, slug, description, default_workspace, created_at, updated_at "
                             + "FROM crowdos_workspaces "
                             + "ORDER BY default_workspace DESC, created_at ASC, workspace_id ASC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapWorkspace(rs));
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list workspaces from H2: " + ex.getMessage(), ex);
        }
    }

    public boolean deleteWorkspace(String workspaceId) {
        if (workspaceId == null || workspaceId.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "DELETE FROM crowdos_workspaces WHERE workspace_id = ?")) {
            ps.setString(1, workspaceId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to delete workspace " + workspaceId + " in H2: " + ex.getMessage(), ex);
        }
    }

    public void saveApiKey(V16Models.AppApiKeyRecord apiKey) {
        if (apiKey == null || apiKey.getKeyId() == null || apiKey.getKeyId().trim().isEmpty()) {
            throw new IllegalArgumentException("AppApiKeyRecord with non-blank keyId is required");
        }
        String keyId = JdbcHelper.trimToMax(apiKey.getKeyId(), 64);
        String workspaceId = JdbcHelper.trimToMax(apiKey.getWorkspaceId(), 64);
        if (workspaceId == null) {
            workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        }
        String name = JdbcHelper.trimToMax(apiKey.getName(), 255);
        if (name == null) {
            name = keyId;
        }
        String keyPrefix = JdbcHelper.trimToMax(apiKey.getKeyPrefix(), 32);
        if (keyPrefix == null) {
            keyPrefix = "ck_";
        }
        String keyHash = JdbcHelper.trimToMax(apiKey.getKeyHash(), 128);
        if (keyHash == null) {
            throw new IllegalArgumentException("AppApiKeyRecord with non-blank keyHash is required");
        }
        String role = JdbcHelper.trimToMax(apiKey.getRole(), 32);
        if (role == null) {
            role = "ADMIN";
        }
        String scopesJson = JdbcHelper.serializeStringList(apiKey.getScopes());
        long createdAt = apiKey.getCreatedAt() > 0L ? apiKey.getCreatedAt() : System.currentTimeMillis();
        boolean pg = connectionManager.isPostgresDialect();

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_app_api_keys "
                            + "SET workspace_id = ?, name = ?, key_prefix = ?, key_hash = ?, role = ?, "
                            + "scopes_json = ?, enabled = ?, created_at = ?, last_used_at = ?, expires_at = ? "
                            + "WHERE key_id = ?")) {
                ps.setString(1, workspaceId);
                ps.setString(2, name);
                ps.setString(3, keyPrefix);
                ps.setString(4, keyHash);
                ps.setString(5, role);
                JdbcHelper.setNullableClob(ps, 6, scopesJson, pg);
                ps.setBoolean(7, apiKey.isEnabled());
                ps.setLong(8, createdAt);
                JdbcHelper.setNullableLong(ps, 9, apiKey.getLastUsedAt());
                JdbcHelper.setNullableLong(ps, 10, apiKey.getExpiresAt());
                ps.setString(11, keyId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_app_api_keys "
                                + "(key_id, workspace_id, name, key_prefix, key_hash, role, scopes_json, "
                                + "enabled, created_at, last_used_at, expires_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, keyId);
                    ps.setString(2, workspaceId);
                    ps.setString(3, name);
                    ps.setString(4, keyPrefix);
                    ps.setString(5, keyHash);
                    ps.setString(6, role);
                    JdbcHelper.setNullableClob(ps, 7, scopesJson, pg);
                    ps.setBoolean(8, apiKey.isEnabled());
                    ps.setLong(9, createdAt);
                    JdbcHelper.setNullableLong(ps, 10, apiKey.getLastUsedAt());
                    JdbcHelper.setNullableLong(ps, 11, apiKey.getExpiresAt());
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save API key " + keyId + " in H2: " + ex.getMessage(), ex);
        }
    }

    public Optional<V16Models.AppApiKeyRecord> findApiKey(String keyId) {
        if (keyId == null || keyId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = keyId.trim();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT key_id, workspace_id, name, key_prefix, key_hash, role, scopes_json, "
                             + "enabled, created_at, last_used_at, expires_at "
                             + "FROM crowdos_app_api_keys WHERE key_id = ?")) {
            ps.setString(1, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapApiKey(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find API key " + trimmed + " in H2: " + ex.getMessage(), ex);
        }
    }

    public Optional<V16Models.AppApiKeyRecord> findApiKeyByHash(String keyHash) {
        if (keyHash == null || keyHash.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = keyHash.trim();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT key_id, workspace_id, name, key_prefix, key_hash, role, scopes_json, "
                             + "enabled, created_at, last_used_at, expires_at "
                             + "FROM crowdos_app_api_keys WHERE key_hash = ?")) {
            ps.setString(1, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapApiKey(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find API key by hash in H2: " + ex.getMessage(), ex);
        }
    }

    public List<V16Models.AppApiKeyRecord> listApiKeys(String workspaceId) {
        List<V16Models.AppApiKeyRecord> list = new ArrayList<>();
        String cleanWs = JdbcHelper.trimToMax(workspaceId, 64);
        String sql = cleanWs == null
                ? "SELECT key_id, workspace_id, name, key_prefix, key_hash, role, scopes_json, "
                        + "enabled, created_at, last_used_at, expires_at "
                        + "FROM crowdos_app_api_keys ORDER BY created_at DESC, key_id DESC"
                : "SELECT key_id, workspace_id, name, key_prefix, key_hash, role, scopes_json, "
                        + "enabled, created_at, last_used_at, expires_at "
                        + "FROM crowdos_app_api_keys WHERE workspace_id = ? ORDER BY created_at DESC, key_id DESC";
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (cleanWs != null) {
                ps.setString(1, cleanWs);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapApiKey(rs));
                }
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list API keys from H2: " + ex.getMessage(), ex);
        }
    }

    public boolean deleteApiKey(String keyId) {
        if (keyId == null || keyId.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "DELETE FROM crowdos_app_api_keys WHERE key_id = ?")) {
            ps.setString(1, keyId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to delete API key " + keyId + " in H2: " + ex.getMessage(), ex);
        }
    }

    public void touchApiKeyLastUsed(String keyId, long usedAtEpochMs) {
        if (keyId == null || keyId.trim().isEmpty()) {
            return;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "UPDATE crowdos_app_api_keys SET last_used_at = ? WHERE key_id = ?")) {
            ps.setLong(1, usedAtEpochMs > 0L ? usedAtEpochMs : System.currentTimeMillis());
            ps.setString(2, keyId.trim());
            ps.executeUpdate();
        } catch (SQLException ex) {
            LOGGER.warn("Failed to update last_used_at for API key {}: {}", keyId, ex.getMessage());
        }
    }

    // -------------------------------------------------------------------------
    // crowdos_payout_batches (Schema v8)
    // -------------------------------------------------------------------------

    public void savePayoutBatch(V18Models.PayoutBatchRecord batch) {
        if (batch == null || batch.getBatchId() == null || batch.getBatchId().trim().isEmpty()) {
            throw new IllegalArgumentException("PayoutBatchRecord with non-blank batchId is required");
        }
        String batchId = JdbcHelper.trimToMax(batch.getBatchId(), 64);
        String workspaceId = JdbcHelper.trimToMax(batch.getWorkspaceId(), 64);
        if (workspaceId == null) {
            workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
        }
        String campaignId = JdbcHelper.trimToMax(batch.getCampaignId(), 64);
        String title = JdbcHelper.trimToMax(batch.getTitle(), 255);
        if (title == null) {
            title = batchId;
        }
        String notes = JdbcHelper.trimToMax(batch.getNotes(), 1024);
        String status = JdbcHelper.trimToMax(batch.getStatus(), 32);
        if (status == null) {
            status = V18Models.PAYOUT_STATUS_LOCKED;
        } else {
            status = status.toUpperCase(Locale.ROOT);
        }
        String createdBy = JdbcHelper.trimToMax(batch.getCreatedBy(), 128);
        long createdAt = batch.getCreatedAt() > 0L ? batch.getCreatedAt() : System.currentTimeMillis();
        String paidBy = JdbcHelper.trimToMax(batch.getPaidBy(), 128);
        int workerCount = Math.max(0, batch.getWorkerCount());
        int submissionCount = Math.max(0, batch.getSubmissionCount());
        double totalAmount = JdbcHelper.safeFinite(batch.getTotalAmount(), 0.0);
        String itemsJson = JdbcHelper.serializeObject(
                batch.getItems() == null ? Collections.emptyList() : batch.getItems()
        );
        if (itemsJson == null) {
            itemsJson = "[]";
        }
        boolean pg = connectionManager.isPostgresDialect();

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_payout_batches "
                            + "SET workspace_id = ?, campaign_id = ?, title = ?, notes = ?, status = ?, "
                            + "created_by = ?, created_at = ?, paid_at = ?, paid_by = ?, "
                            + "worker_count = ?, submission_count = ?, total_amount = ?, items_json = ? "
                            + "WHERE batch_id = ?")) {
                ps.setString(1, workspaceId);
                JdbcHelper.setNullableString(ps, 2, campaignId);
                ps.setString(3, title);
                JdbcHelper.setNullableString(ps, 4, notes);
                ps.setString(5, status);
                JdbcHelper.setNullableString(ps, 6, createdBy);
                ps.setLong(7, createdAt);
                JdbcHelper.setNullableLong(ps, 8, batch.getPaidAt());
                JdbcHelper.setNullableString(ps, 9, paidBy);
                ps.setInt(10, workerCount);
                ps.setInt(11, submissionCount);
                ps.setDouble(12, totalAmount);
                JdbcHelper.setNullableClob(ps, 13, itemsJson, pg);
                ps.setString(14, batchId);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_payout_batches "
                                + "(batch_id, workspace_id, campaign_id, title, notes, status, created_by, "
                                + "created_at, paid_at, paid_by, worker_count, submission_count, "
                                + "total_amount, items_json) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, batchId);
                    ps.setString(2, workspaceId);
                    JdbcHelper.setNullableString(ps, 3, campaignId);
                    ps.setString(4, title);
                    JdbcHelper.setNullableString(ps, 5, notes);
                    ps.setString(6, status);
                    JdbcHelper.setNullableString(ps, 7, createdBy);
                    ps.setLong(8, createdAt);
                    JdbcHelper.setNullableLong(ps, 9, batch.getPaidAt());
                    JdbcHelper.setNullableString(ps, 10, paidBy);
                    ps.setInt(11, workerCount);
                    ps.setInt(12, submissionCount);
                    ps.setDouble(13, totalAmount);
                    JdbcHelper.setNullableClob(ps, 14, itemsJson, pg);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save payout batch " + batchId + ": " + ex.getMessage(), ex);
        }
    }

    public Optional<V18Models.PayoutBatchRecord> findPayoutBatch(String batchId) {
        if (batchId == null || batchId.trim().isEmpty()) {
            return Optional.empty();
        }
        String trimmed = batchId.trim();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT batch_id, workspace_id, campaign_id, title, notes, status, created_by, "
                             + "created_at, paid_at, paid_by, worker_count, submission_count, "
                             + "total_amount, items_json "
                             + "FROM crowdos_payout_batches WHERE batch_id = ?")) {
            ps.setString(1, trimmed);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapPayoutBatch(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find payout batch " + trimmed + ": " + ex.getMessage(), ex);
        }
    }

    public List<V18Models.PayoutBatchRecord> listPayoutBatches() {
        return listPayoutBatches(null);
    }

    public List<V18Models.PayoutBatchRecord> listPayoutBatches(String workspaceId) {
        String cleanWs = JdbcHelper.trimToMax(workspaceId, 64);
        boolean filterWs = cleanWs != null && !"all".equalsIgnoreCase(cleanWs) && !"*".equals(cleanWs);
        String sql = filterWs
                ? "SELECT batch_id, workspace_id, campaign_id, title, notes, status, created_by, "
                        + "created_at, paid_at, paid_by, worker_count, submission_count, "
                        + "total_amount, items_json "
                        + "FROM crowdos_payout_batches WHERE workspace_id = ? "
                        + "ORDER BY created_at DESC, batch_id DESC"
                : "SELECT batch_id, workspace_id, campaign_id, title, notes, status, created_by, "
                        + "created_at, paid_at, paid_by, worker_count, submission_count, "
                        + "total_amount, items_json "
                        + "FROM crowdos_payout_batches "
                        + "ORDER BY created_at DESC, batch_id DESC";
        List<V18Models.PayoutBatchRecord> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (filterWs) {
                ps.setString(1, cleanWs);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapPayoutBatch(rs));
                }
            }
            return list;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list payout batches: " + ex.getMessage(), ex);
        }
    }

    public boolean deletePayoutBatch(String batchId) {
        if (batchId == null || batchId.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "DELETE FROM crowdos_payout_batches WHERE batch_id = ?")) {
            ps.setString(1, batchId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to delete payout batch " + batchId + ": " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // Row Mappers
    // -------------------------------------------------------------------------

    private static V15Models.TaskGroupRecord mapTaskGroup(ResultSet rs) throws SQLException {
        V15Models.TaskGroupRecord g = new V15Models.TaskGroupRecord();
        g.setGroupId(rs.getString("group_id"));
        g.setCampaignId(rs.getString("campaign_id"));
        g.setName(rs.getString("name"));
        g.setDescription(rs.getString("description"));
        g.setGroupType(rs.getString("group_type"));
        g.setGeometryJson(rs.getString("geometry_json"));
        List<String> childIds = JdbcHelper.deserializeStringList(rs.getString("child_task_ids_json"));
        g.setChildTaskIds(childIds);
        g.setTotalTasks(childIds.size());
        g.setCreatedAt(rs.getLong("created_at"));
        return g;
    }

    private static V15Models.TaskScheduleRecord mapTaskSchedule(ResultSet rs) throws SQLException {
        V15Models.TaskScheduleRecord s = new V15Models.TaskScheduleRecord();
        s.setScheduleId(rs.getString("schedule_id"));
        s.setCampaignId(rs.getString("campaign_id"));
        s.setName(rs.getString("name"));
        s.setDescription(rs.getString("description"));
        s.setIntervalMinutes(rs.getInt("interval_minutes"));
        s.setEnabled(rs.getBoolean("enabled"));
        String configJson = rs.getString("config_json");
        if (configJson != null && !configJson.trim().isEmpty()) {
            try {
                ScheduleConfigPayload cfg = JdbcHelper.getObjectMapper()
                        .readValue(configJson, ScheduleConfigPayload.class);
                if (cfg != null) {
                    s.setTaskTemplate(cfg.taskTemplate);
                    s.setPolygonRequest(cfg.polygonRequest);
                    s.setPolylineRequest(cfg.polylineRequest);
                }
            } catch (IOException ex) {
                LOGGER.warn("Failed to deserialize task schedule config JSON for {}: {}",
                        s.getScheduleId(), ex.getMessage());
            }
        }
        s.setLastTriggeredAt(JdbcHelper.readNullableLong(rs, "last_triggered_at"));
        s.setNextRunAt(JdbcHelper.readNullableLong(rs, "next_run_at"));
        s.setRunCount(rs.getInt("run_count"));
        s.setCreatedAt(rs.getLong("created_at"));
        return s;
    }

    private static V15Models.TaskBundleRecord mapTaskBundle(ResultSet rs) throws SQLException {
        V15Models.TaskBundleRecord b = new V15Models.TaskBundleRecord();
        b.setBundleId(rs.getString("bundle_id"));
        b.setCampaignId(rs.getString("campaign_id"));
        b.setName(rs.getString("name"));
        b.setTaskIds(JdbcHelper.deserializeStringList(rs.getString("task_ids_json")));
        b.setOrderedStops(JdbcHelper.deserializeList(
                rs.getString("stops_json"),
                new TypeReference<List<V15Models.BundleStopView>>() {
                }
        ));
        b.setTotalReward(rs.getDouble("total_reward"));
        b.setEstimatedRouteMeters(rs.getDouble("estimated_route_meters"));
        b.setStatus(rs.getString("status"));
        b.setClaimedByParticipantId(rs.getString("claimed_by"));
        b.setCreatedAt(rs.getLong("created_at"));
        b.setClaimedAt(JdbcHelper.readNullableLong(rs, "claimed_at"));
        return b;
    }

    private static V16Models.WorkspaceRecord mapWorkspace(ResultSet rs) throws SQLException {
        V16Models.WorkspaceRecord w = new V16Models.WorkspaceRecord();
        w.setWorkspaceId(rs.getString("workspace_id"));
        w.setName(rs.getString("name"));
        w.setSlug(rs.getString("slug"));
        w.setDescription(rs.getString("description"));
        w.setDefaultWorkspace(rs.getBoolean("default_workspace"));
        w.setCreatedAt(rs.getLong("created_at"));
        w.setUpdatedAt(rs.getLong("updated_at"));
        return w;
    }

    private static V16Models.AppApiKeyRecord mapApiKey(ResultSet rs) throws SQLException {
        V16Models.AppApiKeyRecord k = new V16Models.AppApiKeyRecord();
        k.setKeyId(rs.getString("key_id"));
        k.setWorkspaceId(rs.getString("workspace_id"));
        k.setName(rs.getString("name"));
        k.setKeyPrefix(rs.getString("key_prefix"));
        k.setKeyHash(rs.getString("key_hash"));
        k.setRole(rs.getString("role"));
        k.setScopes(JdbcHelper.deserializeStringList(rs.getString("scopes_json")));
        k.setEnabled(rs.getBoolean("enabled"));
        k.setCreatedAt(rs.getLong("created_at"));
        k.setLastUsedAt(JdbcHelper.readNullableLong(rs, "last_used_at"));
        k.setExpiresAt(JdbcHelper.readNullableLong(rs, "expires_at"));
        return k;
    }

    private static V18Models.PayoutBatchRecord mapPayoutBatch(ResultSet rs) throws SQLException {
        V18Models.PayoutBatchRecord b = new V18Models.PayoutBatchRecord();
        b.setBatchId(rs.getString("batch_id"));
        b.setWorkspaceId(rs.getString("workspace_id"));
        b.setCampaignId(rs.getString("campaign_id"));
        b.setTitle(rs.getString("title"));
        b.setNotes(rs.getString("notes"));
        b.setStatus(rs.getString("status"));
        b.setCreatedBy(rs.getString("created_by"));
        b.setCreatedAt(rs.getLong("created_at"));
        b.setPaidAt(JdbcHelper.readNullableLong(rs, "paid_at"));
        b.setPaidBy(rs.getString("paid_by"));
        b.setWorkerCount(rs.getInt("worker_count"));
        b.setSubmissionCount(rs.getInt("submission_count"));
        b.setTotalAmount(rs.getDouble("total_amount"));
        b.setItems(JdbcHelper.deserializeList(
                rs.getString("items_json"),
                new TypeReference<List<V18Models.PayoutBatchItem>>() {
                }
        ));
        return b;
    }
}
