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

import cn.crowdos.server.model.FormFieldSpec;
import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.model.UserAccountRecord;
import cn.crowdos.server.model.VlmReviewModels;
import cn.crowdos.server.model.WebhookModels;
import cn.crowdos.server.service.GeoUtils;
import com.fasterxml.jackson.core.type.TypeReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

/**
 * JDBC repository managing form templates ({@code crowdos_form_templates}), RBAC user accounts
 * ({@code crowdos_users}), outbound webhook registrations and delivery audit logs
 * ({@code crowdos_webhooks}, {@code crowdos_webhook_deliveries}), and persisted VLM review
 * configuration ({@code crowdos_vlm_config}).
 */
public class AuthFormWebhookRepository {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuthFormWebhookRepository.class);

    private final JdbcConnectionManager connectionManager;

    public AuthFormWebhookRepository(JdbcConnectionManager connectionManager) {
        this.connectionManager = connectionManager;
    }

    // -------------------------------------------------------------------------
    // crowdos_form_templates
    // -------------------------------------------------------------------------

    public void saveFormTemplate(FormTemplate tpl) {
        if (tpl == null || tpl.getId() == null || tpl.getId().trim().isEmpty()) {
            throw new IllegalArgumentException("FormTemplate with non-blank id is required");
        }
        String id = JdbcHelper.trimToMax(tpl.getId(), 64);
        String name = JdbcHelper.trimToMax(tpl.getName(), 255);
        if (name == null) {
            name = id;
        }
        String category = JdbcHelper.trimToMax(tpl.getCategory(), 64);
        if (category == null) {
            category = "CUSTOM";
        }
        String description = JdbcHelper.trimToMax(tpl.getDescription(), 1024);
        String defaultVerMode = JdbcHelper.trimToMax(tpl.getDefaultVerificationMode(), 32);
        if (defaultVerMode == null) {
            defaultVerMode = "MANUAL_REVIEW";
        }
        String fieldsJson = JdbcHelper.serializeObject(
                tpl.getFields() == null ? Collections.emptyList() : tpl.getFields()
        );
        long now = System.currentTimeMillis();
        long createdAt = tpl.getCreatedAt() > 0L ? tpl.getCreatedAt() : now;
        long updatedAt = tpl.getUpdatedAt() > 0L ? tpl.getUpdatedAt() : now;

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_form_templates SET name = ?, category = ?, description = ?, builtin = ?, "
                            + "default_geofence_meters = ?, default_verification_mode = ?, fields_json = ?, "
                            + "updated_at = ? WHERE template_id = ?")) {
                ps.setString(1, name);
                ps.setString(2, category);
                JdbcHelper.setNullableString(ps, 3, description);
                ps.setBoolean(4, tpl.isBuiltin());
                ps.setDouble(5, JdbcHelper.safeFinite(tpl.getDefaultGeofenceMeters(), GeoUtils.DEFAULT_GEOFENCE_METERS));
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
                    JdbcHelper.setNullableString(ps, 4, description);
                    ps.setBoolean(5, tpl.isBuiltin());
                    ps.setDouble(6, JdbcHelper.safeFinite(tpl.getDefaultGeofenceMeters(), GeoUtils.DEFAULT_GEOFENCE_METERS));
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

    public Optional<FormTemplate> findFormTemplate(String templateId) {
        if (templateId == null || templateId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = connectionManager.openConnection();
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

    public List<FormTemplate> listFormTemplates() {
        List<FormTemplate> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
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

    public boolean deleteFormTemplate(String templateId) {
        if (templateId == null || templateId.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "DELETE FROM crowdos_form_templates WHERE template_id = ?")) {
            ps.setString(1, templateId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to delete form template from H2: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // crowdos_users
    // -------------------------------------------------------------------------

    public void saveUserAccount(UserAccountRecord user) {
        if (user == null || user.getUserId() == null || user.getUserId().trim().isEmpty()
                || user.getUsername() == null || user.getUsername().trim().isEmpty()) {
            throw new IllegalArgumentException("UserAccountRecord with non-blank userId and username is required");
        }
        String userId = JdbcHelper.trimToMax(user.getUserId(), 64);
        String username = JdbcHelper.trimToMax(user.getUsername(), 128);
        String displayName = JdbcHelper.trimToMax(user.getDisplayName(), 255);
        if (displayName == null) {
            displayName = username;
        }
        String role = JdbcHelper.trimToMax(user.getRole(), 32);
        if (role == null) {
            role = "WORKER";
        }
        String boundPid = JdbcHelper.trimToMax(user.getBoundParticipantId(), 64);
        long createdAt = user.getCreatedAt() > 0L ? user.getCreatedAt() : System.currentTimeMillis();

        try (Connection conn = connectionManager.openConnection()) {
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
                JdbcHelper.setNullableString(ps, 6, boundPid);
                ps.setBoolean(7, user.isEnabled());
                JdbcHelper.setNullableLong(ps, 8, user.getLastLoginAt());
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
                    JdbcHelper.setNullableString(ps, 7, boundPid);
                    ps.setBoolean(8, user.isEnabled());
                    ps.setLong(9, createdAt);
                    JdbcHelper.setNullableLong(ps, 10, user.getLastLoginAt());
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save user account " + username + " in H2: " + ex.getMessage(), ex);
        }
    }

    public Optional<UserAccountRecord> findUserByUsername(String username) {
        if (username == null || username.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = connectionManager.openConnection();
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

    public Optional<UserAccountRecord> findUserById(String userId) {
        if (userId == null || userId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = connectionManager.openConnection();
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

    public List<UserAccountRecord> listUserAccounts() {
        List<UserAccountRecord> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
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

    public int countUserAccounts() {
        try (Connection conn = connectionManager.openConnection();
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
    // crowdos_webhooks & crowdos_webhook_deliveries
    // -------------------------------------------------------------------------

    public void saveWebhook(WebhookModels.WebhookRecord webhook) {
        if (webhook == null || webhook.getId() == null || webhook.getId().trim().isEmpty()) {
            throw new IllegalArgumentException("Webhook id must not be blank");
        }
        String id = JdbcHelper.trimToMax(webhook.getId(), 64);
        String name = JdbcHelper.trimToMax(webhook.getName(), 255);
        String url = JdbcHelper.trimToMax(webhook.getUrl(), 1024);
        String channelType = JdbcHelper.trimToMax(webhook.getChannelType(), 32);
        String secret = JdbcHelper.trimToMax(webhook.getSecret(), 256);
        String eventsJson = JdbcHelper.serializeStringList(webhook.getEvents());
        long now = System.currentTimeMillis();
        long createdAt = webhook.getCreatedAt() > 0L ? webhook.getCreatedAt() : now;
        long updatedAt = webhook.getUpdatedAt() > 0L ? webhook.getUpdatedAt() : now;
        String lastError = JdbcHelper.trimToMax(webhook.getLastError(), 1024);

        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_webhooks "
                            + "SET name = ?, url = ?, channel_type = ?, secret = ?, events_json = ?, "
                            + "enabled = ?, updated_at = ?, last_triggered_at = ?, last_status_code = ?, last_error = ? "
                            + "WHERE webhook_id = ?")) {
                ps.setString(1, name != null ? name : id);
                ps.setString(2, url != null ? url : "");
                ps.setString(3, channelType != null ? channelType : "GENERIC");
                JdbcHelper.setNullableString(ps, 4, secret);
                ps.setString(5, eventsJson);
                ps.setBoolean(6, webhook.isEnabled());
                ps.setLong(7, updatedAt);
                JdbcHelper.setNullableLong(ps, 8, webhook.getLastTriggeredAt());
                JdbcHelper.setNullableInt(ps, 9, webhook.getLastStatusCode());
                JdbcHelper.setNullableString(ps, 10, lastError);
                ps.setString(11, id);
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_webhooks "
                                + "(webhook_id, name, url, channel_type, secret, events_json, enabled, "
                                + "created_at, updated_at, last_triggered_at, last_status_code, last_error) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, id);
                    ps.setString(2, name != null ? name : id);
                    ps.setString(3, url != null ? url : "");
                    ps.setString(4, channelType != null ? channelType : "GENERIC");
                    JdbcHelper.setNullableString(ps, 5, secret);
                    ps.setString(6, eventsJson);
                    ps.setBoolean(7, webhook.isEnabled());
                    ps.setLong(8, createdAt);
                    ps.setLong(9, updatedAt);
                    JdbcHelper.setNullableLong(ps, 10, webhook.getLastTriggeredAt());
                    JdbcHelper.setNullableInt(ps, 11, webhook.getLastStatusCode());
                    JdbcHelper.setNullableString(ps, 12, lastError);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save webhook " + id + ": " + ex.getMessage(), ex);
        }
    }

    public List<WebhookModels.WebhookRecord> listWebhooks() {
        List<WebhookModels.WebhookRecord> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT webhook_id, name, url, channel_type, secret, events_json, enabled, "
                             + "created_at, updated_at, last_triggered_at, last_status_code, last_error "
                             + "FROM crowdos_webhooks ORDER BY created_at ASC, webhook_id ASC");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapWebhook(rs));
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list webhooks: " + ex.getMessage(), ex);
        }
        return list;
    }

    public Optional<WebhookModels.WebhookRecord> findWebhook(String webhookId) {
        if (webhookId == null || webhookId.trim().isEmpty()) {
            return Optional.empty();
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT webhook_id, name, url, channel_type, secret, events_json, enabled, "
                             + "created_at, updated_at, last_triggered_at, last_status_code, last_error "
                             + "FROM crowdos_webhooks WHERE webhook_id = ?")) {
            ps.setString(1, webhookId.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapWebhook(rs));
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to find webhook: " + ex.getMessage(), ex);
        }
    }

    public boolean deleteWebhook(String webhookId) {
        if (webhookId == null || webhookId.trim().isEmpty()) {
            return false;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement("DELETE FROM crowdos_webhooks WHERE webhook_id = ?")) {
            ps.setString(1, webhookId.trim());
            return ps.executeUpdate() > 0;
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to delete webhook: " + ex.getMessage(), ex);
        }
    }

    public void recordWebhookDelivery(WebhookModels.WebhookDeliveryRecord delivery) {
        if (delivery == null || delivery.getDeliveryId() == null || delivery.getWebhookId() == null) {
            return;
        }
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "INSERT INTO crowdos_webhook_deliveries "
                             + "(delivery_id, webhook_id, event_type, http_status, success, latency_ms, "
                             + "response_snippet, error_message, delivered_at) "
                             + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, JdbcHelper.trimToMax(delivery.getDeliveryId(), 64));
            ps.setString(2, JdbcHelper.trimToMax(delivery.getWebhookId(), 64));
            ps.setString(3, JdbcHelper.trimToMax(delivery.getEventType(), 64));
            ps.setInt(4, delivery.getHttpStatus());
            ps.setBoolean(5, delivery.isSuccess());
            ps.setLong(6, Math.max(0L, delivery.getLatencyMs()));
            JdbcHelper.setNullableString(ps, 7, JdbcHelper.trimToMax(delivery.getResponseSnippet(), 1024));
            JdbcHelper.setNullableString(ps, 8, JdbcHelper.trimToMax(delivery.getErrorMessage(), 1024));
            ps.setLong(9, delivery.getDeliveredAt() > 0L ? delivery.getDeliveredAt() : System.currentTimeMillis());
            ps.executeUpdate();
        } catch (SQLException ex) {
            LOGGER.warn("Failed to persist webhook delivery log: {}", ex.getMessage());
        }
    }

    public List<WebhookModels.WebhookDeliveryRecord> listWebhookDeliveries(String webhookId, int limit) {
        int safeLimit = Math.max(1, Math.min(200, limit));
        String cleanWebhook = JdbcHelper.trimToMax(webhookId, 64);
        String sql = cleanWebhook == null
                ? "SELECT delivery_id, webhook_id, event_type, http_status, success, latency_ms, "
                        + "response_snippet, error_message, delivered_at "
                        + "FROM crowdos_webhook_deliveries ORDER BY delivered_at DESC, delivery_id DESC LIMIT ?"
                : "SELECT delivery_id, webhook_id, event_type, http_status, success, latency_ms, "
                        + "response_snippet, error_message, delivered_at "
                        + "FROM crowdos_webhook_deliveries WHERE webhook_id = ? "
                        + "ORDER BY delivered_at DESC, delivery_id DESC LIMIT ?";
        List<WebhookModels.WebhookDeliveryRecord> list = new ArrayList<>();
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (cleanWebhook == null) {
                ps.setInt(1, safeLimit);
            } else {
                ps.setString(1, cleanWebhook);
                ps.setInt(2, safeLimit);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    WebhookModels.WebhookDeliveryRecord r = new WebhookModels.WebhookDeliveryRecord();
                    r.setDeliveryId(rs.getString("delivery_id"));
                    r.setWebhookId(rs.getString("webhook_id"));
                    r.setEventType(rs.getString("event_type"));
                    r.setHttpStatus(rs.getInt("http_status"));
                    r.setSuccess(rs.getBoolean("success"));
                    r.setLatencyMs(rs.getLong("latency_ms"));
                    r.setResponseSnippet(rs.getString("response_snippet"));
                    r.setErrorMessage(rs.getString("error_message"));
                    r.setDeliveredAt(rs.getLong("delivered_at"));
                    list.add(r);
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list webhook deliveries: " + ex.getMessage(), ex);
        }
        return list;
    }

    // -------------------------------------------------------------------------
    // crowdos_vlm_config
    // -------------------------------------------------------------------------

    public void saveVlmConfig(VlmReviewModels.VlmConfigView config) {
        if (config == null) {
            return;
        }
        long updatedAt = config.getUpdatedAt() > 0L ? config.getUpdatedAt() : System.currentTimeMillis();
        boolean pg = connectionManager.isPostgresDialect();
        try (Connection conn = connectionManager.openConnection()) {
            int updated;
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE crowdos_vlm_config "
                            + "SET enabled = ?, auto_review_on_submit = ?, base_url = ?, model = ?, "
                            + "min_pass_score = ?, prompt_template = ?, updated_at = ? "
                            + "WHERE config_key = ?")) {
                ps.setBoolean(1, config.isEnabled());
                ps.setBoolean(2, config.isAutoReviewOnSubmit());
                JdbcHelper.setNullableString(ps, 3, JdbcHelper.trimToMax(config.getBaseUrl(), 1024));
                JdbcHelper.setNullableString(ps, 4, JdbcHelper.trimToMax(config.getModel(), 255));
                ps.setDouble(5, JdbcHelper.safeFinite(config.getMinPassScore(), 70.0));
                JdbcHelper.setNullableClob(ps, 6, config.getPromptTemplate(), pg);
                ps.setLong(7, updatedAt);
                ps.setString(8, "DEFAULT");
                updated = ps.executeUpdate();
            }
            if (updated == 0) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO crowdos_vlm_config "
                                + "(config_key, enabled, auto_review_on_submit, base_url, model, "
                                + "min_pass_score, prompt_template, updated_at) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setString(1, "DEFAULT");
                    ps.setBoolean(2, config.isEnabled());
                    ps.setBoolean(3, config.isAutoReviewOnSubmit());
                    JdbcHelper.setNullableString(ps, 4, JdbcHelper.trimToMax(config.getBaseUrl(), 1024));
                    JdbcHelper.setNullableString(ps, 5, JdbcHelper.trimToMax(config.getModel(), 255));
                    ps.setDouble(6, JdbcHelper.safeFinite(config.getMinPassScore(), 70.0));
                    JdbcHelper.setNullableClob(ps, 7, config.getPromptTemplate(), pg);
                    ps.setLong(8, updatedAt);
                    ps.executeUpdate();
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to save VLM config: " + ex.getMessage(), ex);
        }
    }

    public Optional<VlmReviewModels.VlmConfigView> loadVlmConfig() {
        try (Connection conn = connectionManager.openConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT enabled, auto_review_on_submit, base_url, model, min_pass_score, prompt_template, "
                             + "updated_at FROM crowdos_vlm_config WHERE config_key = ?")) {
            ps.setString(1, "DEFAULT");
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    VlmReviewModels.VlmConfigView v = new VlmReviewModels.VlmConfigView();
                    v.setEnabled(rs.getBoolean("enabled"));
                    v.setAutoReviewOnSubmit(rs.getBoolean("auto_review_on_submit"));
                    v.setBaseUrl(rs.getString("base_url") == null ? "" : rs.getString("base_url"));
                    v.setModel(rs.getString("model") == null ? "" : rs.getString("model"));
                    v.setMinPassScore(rs.getDouble("min_pass_score"));
                    v.setPromptTemplate(rs.getString("prompt_template"));
                    v.setUpdatedAt(rs.getLong("updated_at"));
                    return Optional.of(v);
                }
            }
            return Optional.empty();
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to load VLM config: " + ex.getMessage(), ex);
        }
    }

    // -------------------------------------------------------------------------
    // Row Mappers
    // -------------------------------------------------------------------------

    private static FormTemplate mapFormTemplate(ResultSet rs) throws SQLException {
        FormTemplate t = new FormTemplate();
        t.setId(rs.getString("template_id"));
        t.setName(rs.getString("name"));
        t.setCategory(rs.getString("category"));
        t.setDescription(rs.getString("description"));
        t.setBuiltin(rs.getBoolean("builtin"));
        t.setDefaultGeofenceMeters(rs.getDouble("default_geofence_meters"));
        t.setDefaultVerificationMode(rs.getString("default_verification_mode"));
        t.setFields(JdbcHelper.deserializeList(
                rs.getString("fields_json"),
                new TypeReference<List<FormFieldSpec>>() {
                }
        ));
        t.setCreatedAt(rs.getLong("created_at"));
        t.setUpdatedAt(rs.getLong("updated_at"));
        return t;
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
        u.setLastLoginAt(JdbcHelper.readNullableLong(rs, "last_login_at"));
        return u;
    }

    private static WebhookModels.WebhookRecord mapWebhook(ResultSet rs) throws SQLException {
        WebhookModels.WebhookRecord w = new WebhookModels.WebhookRecord();
        w.setId(rs.getString("webhook_id"));
        w.setName(rs.getString("name"));
        w.setUrl(rs.getString("url"));
        w.setChannelType(rs.getString("channel_type"));
        w.setSecret(rs.getString("secret"));
        w.setEvents(JdbcHelper.deserializeStringList(rs.getString("events_json")));
        w.setEnabled(rs.getBoolean("enabled"));
        w.setCreatedAt(rs.getLong("created_at"));
        w.setUpdatedAt(rs.getLong("updated_at"));
        w.setLastTriggeredAt(JdbcHelper.readNullableLong(rs, "last_triggered_at"));
        w.setLastStatusCode(JdbcHelper.readNullableInt(rs, "last_status_code"));
        w.setLastError(rs.getString("last_error"));
        return w;
    }
}
