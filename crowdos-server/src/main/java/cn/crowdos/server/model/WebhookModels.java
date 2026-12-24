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
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * DTO collection for v1.4.0 multi-channel Webhook event delivery (Generic JSON, Feishu, DingTalk, WeCom).
 */
public final class WebhookModels {

    public static final List<String> SUPPORTED_EVENTS = Collections.unmodifiableList(Arrays.asList(
            "TASK_DISPATCHED",
            "SUBMISSION_RECEIVED",
            "REVIEW_APPROVED",
            "REVIEW_REJECTED",
            "TASK_SETTLED",
            "AI_REVIEW_FLAGGED",
            "TASK_INTERRUPTED",
            "TASK_REASSIGNED"
    ));

    private WebhookModels() {
    }

    public enum ChannelType {
        GENERIC,
        FEISHU,
        DINGTALK,
        WECOM;

        public static ChannelType fromString(String raw) {
            if (raw == null || raw.trim().isEmpty()) {
                return GENERIC;
            }
            String norm = raw.trim().toUpperCase(Locale.ROOT);
            for (ChannelType ct : values()) {
                if (ct.name().equals(norm)) {
                    return ct;
                }
            }
            if ("LARK".equals(norm)) {
                return FEISHU;
            }
            if ("WECHAT".equals(norm) || "WXWORK".equals(norm)) {
                return WECOM;
            }
            return GENERIC;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookRecord {
        private String id;
        private String name;
        private String url;
        private String channelType = ChannelType.GENERIC.name();
        private String secret;
        private List<String> events = new ArrayList<>(SUPPORTED_EVENTS);
        private boolean enabled = true;
        private long createdAt;
        private long updatedAt;
        private Long lastTriggeredAt;
        private Integer lastStatusCode;
        private String lastError;

        public WebhookRecord() {
        }

        public WebhookRecord(WebhookRecord other) {
            if (other != null) {
                this.id = other.id;
                this.name = other.name;
                this.url = other.url;
                this.channelType = other.channelType;
                this.secret = other.secret;
                this.events = other.events == null ? new ArrayList<>() : new ArrayList<>(other.events);
                this.enabled = other.enabled;
                this.createdAt = other.createdAt;
                this.updatedAt = other.updatedAt;
                this.lastTriggeredAt = other.lastTriggeredAt;
                this.lastStatusCode = other.lastStatusCode;
                this.lastError = other.lastError;
            }
        }

        public WebhookView toView() {
            WebhookView v = new WebhookView();
            v.setId(id);
            v.setName(name);
            v.setUrl(url);
            v.setChannelType(channelType);
            v.setHasSecret(secret != null && !secret.trim().isEmpty());
            v.setEvents(new ArrayList<>(events));
            v.setEnabled(enabled);
            v.setCreatedAt(createdAt);
            v.setUpdatedAt(updatedAt);
            v.setLastTriggeredAt(lastTriggeredAt);
            v.setLastStatusCode(lastStatusCode);
            v.setLastError(lastError);
            return v;
        }

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getChannelType() {
            return channelType;
        }

        public void setChannelType(String channelType) {
            this.channelType = ChannelType.fromString(channelType).name();
        }

        @JsonIgnore
        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public List<String> getEvents() {
            return events;
        }

        public void setEvents(List<String> events) {
            this.events = events == null ? new ArrayList<>() : new ArrayList<>(events);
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

        public long getUpdatedAt() {
            return updatedAt;
        }

        public void setUpdatedAt(long updatedAt) {
            this.updatedAt = updatedAt;
        }

        public Long getLastTriggeredAt() {
            return lastTriggeredAt;
        }

        public void setLastTriggeredAt(Long lastTriggeredAt) {
            this.lastTriggeredAt = lastTriggeredAt;
        }

        public Integer getLastStatusCode() {
            return lastStatusCode;
        }

        public void setLastStatusCode(Integer lastStatusCode) {
            this.lastStatusCode = lastStatusCode;
        }

        public String getLastError() {
            return lastError;
        }

        public void setLastError(String lastError) {
            this.lastError = lastError;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookView {
        private String id;
        private String name;
        private String url;
        private String channelType;
        private boolean hasSecret;
        private List<String> events = new ArrayList<>();
        private boolean enabled;
        private long createdAt;
        private long updatedAt;
        private Long lastTriggeredAt;
        private Integer lastStatusCode;
        private String lastError;

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getChannelType() {
            return channelType;
        }

        public void setChannelType(String channelType) {
            this.channelType = channelType;
        }

        public boolean isHasSecret() {
            return hasSecret;
        }

        public void setHasSecret(boolean hasSecret) {
            this.hasSecret = hasSecret;
        }

        public List<String> getEvents() {
            return events;
        }

        public void setEvents(List<String> events) {
            this.events = events == null ? new ArrayList<>() : new ArrayList<>(events);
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

        public long getUpdatedAt() {
            return updatedAt;
        }

        public void setUpdatedAt(long updatedAt) {
            this.updatedAt = updatedAt;
        }

        public Long getLastTriggeredAt() {
            return lastTriggeredAt;
        }

        public void setLastTriggeredAt(Long lastTriggeredAt) {
            this.lastTriggeredAt = lastTriggeredAt;
        }

        public Integer getLastStatusCode() {
            return lastStatusCode;
        }

        public void setLastStatusCode(Integer lastStatusCode) {
            this.lastStatusCode = lastStatusCode;
        }

        public String getLastError() {
            return lastError;
        }

        public void setLastError(String lastError) {
            this.lastError = lastError;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookUpsertRequest {
        private String name;
        private String url;
        private String channelType;
        private String secret;
        private Boolean clearSecret;
        private List<String> events;
        private Boolean enabled;

        public String getName() {
            return name;
        }

        public void setName(String name) {
            this.name = name;
        }

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }

        public String getChannelType() {
            return channelType;
        }

        public void setChannelType(String channelType) {
            this.channelType = channelType;
        }

        public String getSecret() {
            return secret;
        }

        public void setSecret(String secret) {
            this.secret = secret;
        }

        public Boolean getClearSecret() {
            return clearSecret;
        }

        public void setClearSecret(Boolean clearSecret) {
            this.clearSecret = clearSecret;
        }

        public List<String> getEvents() {
            return events;
        }

        public void setEvents(List<String> events) {
            this.events = events;
        }

        public Boolean getEnabled() {
            return enabled;
        }

        public void setEnabled(Boolean enabled) {
            this.enabled = enabled;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WebhookDeliveryRecord {
        private String deliveryId;
        private String webhookId;
        private String eventType;
        private int httpStatus;
        private boolean success;
        private long latencyMs;
        private String responseSnippet;
        private String errorMessage;
        private long deliveredAt;

        public String getDeliveryId() {
            return deliveryId;
        }

        public void setDeliveryId(String deliveryId) {
            this.deliveryId = deliveryId;
        }

        public String getWebhookId() {
            return webhookId;
        }

        public void setWebhookId(String webhookId) {
            this.webhookId = webhookId;
        }

        public String getEventType() {
            return eventType;
        }

        public void setEventType(String eventType) {
            this.eventType = eventType;
        }

        public int getHttpStatus() {
            return httpStatus;
        }

        public void setHttpStatus(int httpStatus) {
            this.httpStatus = httpStatus;
        }

        public boolean isSuccess() {
            return success;
        }

        public void setSuccess(boolean success) {
            this.success = success;
        }

        public long getLatencyMs() {
            return latencyMs;
        }

        public void setLatencyMs(long latencyMs) {
            this.latencyMs = latencyMs;
        }

        public String getResponseSnippet() {
            return responseSnippet;
        }

        public void setResponseSnippet(String responseSnippet) {
            this.responseSnippet = responseSnippet;
        }

        public String getErrorMessage() {
            return errorMessage;
        }

        public void setErrorMessage(String errorMessage) {
            this.errorMessage = errorMessage;
        }

        public long getDeliveredAt() {
            return deliveredAt;
        }

        public void setDeliveredAt(long deliveredAt) {
            this.deliveredAt = deliveredAt;
        }
    }
}
