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

import cn.crowdos.server.model.WebhookModels;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multi-channel asynchronous Webhook dispatcher supporting Generic JSON (with optional
 * {@code X-CrowdOS-Signature} HMAC-SHA256), Feishu / Lark bots, DingTalk bots, and WeCom bots.
 */
@Service
public class WebhookService {

    private static final Logger LOGGER = LoggerFactory.getLogger(WebhookService.class);
    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int READ_TIMEOUT_MS = 6000;
    private static final int MAX_RESPONSE_SNIPPET = 512;

    private final RuntimeStateStore stateStore;
    private final ObjectMapper objectMapper;
    private final ExecutorService executor;

    @Autowired
    public WebhookService(RuntimeStateStore stateStore, ObjectMapper objectMapper) {
        this.stateStore = stateStore;
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        AtomicInteger seq = new AtomicInteger(1);
        this.executor = Executors.newFixedThreadPool(2, new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "crowdos-webhook-" + seq.getAndIncrement());
                t.setDaemon(true);
                return t;
            }
        });
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    public List<WebhookModels.WebhookView> listWebhooks() {
        List<WebhookModels.WebhookView> views = new ArrayList<>();
        for (WebhookModels.WebhookRecord rec : stateStore.listWebhooks()) {
            views.add(rec.toView());
        }
        return views;
    }

    public WebhookModels.WebhookView createWebhook(WebhookModels.WebhookUpsertRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Webhook request body must not be null");
        }
        String url = validateUrl(request.getUrl());
        String name = normalizeName(request.getName(), url);
        WebhookModels.ChannelType channel = WebhookModels.ChannelType.fromString(request.getChannelType());
        List<String> events = normalizeEvents(request.getEvents());
        long now = System.currentTimeMillis();

        WebhookModels.WebhookRecord rec = new WebhookModels.WebhookRecord();
        rec.setId("wh-" + UUID.randomUUID().toString().substring(0, 8));
        rec.setName(name);
        rec.setUrl(url);
        rec.setChannelType(channel.name());
        rec.setSecret(trimOrNull(request.getSecret()));
        rec.setEvents(events);
        rec.setEnabled(request.getEnabled() == null || request.getEnabled().booleanValue());
        rec.setCreatedAt(now);
        rec.setUpdatedAt(now);

        stateStore.saveWebhook(rec);
        return rec.toView();
    }

    public WebhookModels.WebhookView updateWebhook(String id, WebhookModels.WebhookUpsertRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Webhook update body must not be null");
        }
        WebhookModels.WebhookRecord existing = stateStore.findWebhook(id)
                .orElseThrow(() -> new NoSuchElementException("Webhook not found: " + id));
        if (request.getName() != null && !request.getName().trim().isEmpty()) {
            existing.setName(request.getName().trim());
        }
        if (request.getUrl() != null && !request.getUrl().trim().isEmpty()) {
            existing.setUrl(validateUrl(request.getUrl()));
        }
        if (request.getChannelType() != null && !request.getChannelType().trim().isEmpty()) {
            existing.setChannelType(WebhookModels.ChannelType.fromString(request.getChannelType()).name());
        }
        if (Boolean.TRUE.equals(request.getClearSecret())) {
            existing.setSecret(null);
        } else if (request.getSecret() != null && !request.getSecret().trim().isEmpty()) {
            existing.setSecret(request.getSecret().trim());
        }
        if (request.getEvents() != null) {
            existing.setEvents(normalizeEvents(request.getEvents()));
        }
        if (request.getEnabled() != null) {
            existing.setEnabled(request.getEnabled().booleanValue());
        }
        existing.setUpdatedAt(System.currentTimeMillis());
        stateStore.saveWebhook(existing);
        return existing.toView();
    }

    public boolean deleteWebhook(String id) {
        return stateStore.deleteWebhook(id);
    }

    public List<WebhookModels.WebhookDeliveryRecord> listDeliveries(String webhookId, int limit) {
        return stateStore.listWebhookDeliveries(webhookId, limit);
    }

    /**
     * Synchronously sends a diagnostic ping payload to the specified webhook and persists the delivery log.
     */
    public WebhookModels.WebhookDeliveryRecord testWebhook(String id) {
        WebhookModels.WebhookRecord webhook = stateStore.findWebhook(id)
                .orElseThrow(() -> new NoSuchElementException("Webhook not found: " + id));
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("webhookId", webhook.getId());
        data.put("channelType", webhook.getChannelType());
        data.put("message", "CrowdOS v1.4.0 Webhook 连通性测试消息 / Connectivity Test");
        return deliverNow(webhook, "WEBHOOK_TEST", "CrowdOS Webhook 连通性测试", data);
    }

    /**
     * Dispatches a domain event asynchronously to all enabled matching webhooks without blocking callers.
     */
    public void dispatchEvent(String eventType, String summary, Map<String, Object> payload) {
        if (eventType == null || eventType.trim().isEmpty() || stateStore == null) {
            return;
        }
        String normalizedEvent = eventType.trim().toUpperCase(Locale.ROOT);
        List<WebhookModels.WebhookRecord> hooks;
        try {
            hooks = stateStore.listWebhooks();
        } catch (RuntimeException ex) {
            LOGGER.warn("Failed to list webhooks for event {}: {}", normalizedEvent, ex.getMessage());
            return;
        }
        if (hooks.isEmpty()) {
            return;
        }
        Map<String, Object> safePayload = payload == null
                ? Collections.<String, Object>emptyMap()
                : new LinkedHashMap<>(payload);
        for (WebhookModels.WebhookRecord hook : hooks) {
            if (!hook.isEnabled() || !matchesEvent(hook, normalizedEvent)) {
                continue;
            }
            final WebhookModels.WebhookRecord copy = new WebhookModels.WebhookRecord(hook);
            executor.submit(() -> {
                try {
                    deliverNow(copy, normalizedEvent, summary, safePayload);
                } catch (RuntimeException ex) {
                    LOGGER.warn("Webhook async delivery failed for {}: {}", copy.getId(), ex.getMessage());
                }
            });
        }
    }

    /**
     * Builds the channel-specific JSON body for GENERIC, FEISHU, DINGTALK, or WECOM webhooks.
     */
    public Map<String, Object> buildChannelPayload(
            WebhookModels.WebhookRecord webhook,
            String eventType,
            String summary,
            Map<String, Object> data,
            long timestampMs) {
        WebhookModels.ChannelType channel = WebhookModels.ChannelType.fromString(webhook.getChannelType());
        String safeSummary = (summary == null || summary.trim().isEmpty())
                ? ("CrowdOS Event: " + eventType)
                : summary.trim();

        if (channel == WebhookModels.ChannelType.FEISHU) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("msg_type", "text");
            Map<String, Object> content = new LinkedHashMap<>();
            content.put("text", formatReadableMessage(eventType, safeSummary, data));
            body.put("content", content);
            String secret = trimOrNull(webhook.getSecret());
            if (secret != null) {
                String tsSec = String.valueOf(timestampMs / 1000L);
                body.put("timestamp", tsSec);
                body.put("sign", computeFeishuSign(tsSec, secret));
            }
            return body;
        }

        if (channel == WebhookModels.ChannelType.DINGTALK) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("msgtype", "markdown");
            Map<String, Object> md = new LinkedHashMap<>();
            md.put("title", "[CrowdOS] " + eventType);
            md.put("text", "### [CrowdOS] " + eventType + "\n\n" + formatReadableMessage(eventType, safeSummary, data));
            body.put("markdown", md);
            return body;
        }

        if (channel == WebhookModels.ChannelType.WECOM) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("msgtype", "markdown");
            Map<String, Object> md = new LinkedHashMap<>();
            md.put("content", "**[CrowdOS · " + eventType + "]**\n" + formatReadableMessage(eventType, safeSummary, data));
            body.put("markdown", md);
            return body;
        }

        // GENERIC JSON envelope
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event", eventType);
        envelope.put("version", LiveCrowdServiceImpl.SERVER_VERSION);
        envelope.put("timestamp", Long.valueOf(timestampMs));
        envelope.put("summary", safeSummary);
        envelope.put("data", data == null ? Collections.emptyMap() : data);
        return envelope;
    }

    public WebhookModels.WebhookDeliveryRecord deliverNow(
            WebhookModels.WebhookRecord webhook,
            String eventType,
            String summary,
            Map<String, Object> data) {
        long startedAt = System.currentTimeMillis();
        WebhookModels.WebhookDeliveryRecord log = new WebhookModels.WebhookDeliveryRecord();
        log.setDeliveryId("whd-" + UUID.randomUUID().toString().substring(0, 10));
        log.setWebhookId(webhook.getId());
        log.setEventType(eventType);
        log.setDeliveredAt(startedAt);

        HttpURLConnection conn = null;
        try {
            Map<String, Object> bodyObj = buildChannelPayload(webhook, eventType, summary, data, startedAt);
            byte[] jsonBytes = objectMapper.writeValueAsBytes(bodyObj);

            String targetUrl = webhook.getUrl();
            WebhookModels.ChannelType channel = WebhookModels.ChannelType.fromString(webhook.getChannelType());
            String secret = trimOrNull(webhook.getSecret());
            if (channel == WebhookModels.ChannelType.DINGTALK && secret != null) {
                String sign = computeDingTalkSign(startedAt, secret);
                String sep = targetUrl.contains("?") ? "&" : "?";
                targetUrl = targetUrl + sep + "timestamp=" + startedAt
                        + "&sign=" + URLEncoder.encode(sign, StandardCharsets.UTF_8.name());
            }

            URL url = URI.create(targetUrl).toURL();
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("User-Agent", "CrowdOS-Webhook/" + LiveCrowdServiceImpl.SERVER_VERSION);
            conn.setRequestProperty("X-CrowdOS-Event", eventType);
            conn.setRequestProperty("X-CrowdOS-Delivery", log.getDeliveryId());
            if (channel == WebhookModels.ChannelType.GENERIC && secret != null) {
                conn.setRequestProperty("X-CrowdOS-Signature", "sha256=" + hmacSha256Hex(secret, jsonBytes));
            }

            try (OutputStream os = conn.getOutputStream()) {
                os.write(jsonBytes);
                os.flush();
            }

            int status = conn.getResponseCode();
            String respText = readStreamSnippet(status >= 400 ? conn.getErrorStream() : conn.getInputStream());
            boolean ok = status >= 200 && status < 300;
            log.setHttpStatus(status);
            log.setSuccess(ok);
            log.setLatencyMs(Math.max(0L, System.currentTimeMillis() - startedAt));
            log.setResponseSnippet(respText);
            if (!ok) {
                log.setErrorMessage("HTTP " + status + (respText.isEmpty() ? "" : (": " + respText)));
            }
        } catch (Exception ex) {
            log.setHttpStatus(0);
            log.setSuccess(false);
            log.setLatencyMs(Math.max(0L, System.currentTimeMillis() - startedAt));
            log.setErrorMessage(ex.getClass().getSimpleName() + ": " + ex.getMessage());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }

        // Persist delivery log and update webhook status
        stateStore.recordWebhookDelivery(log);
        stateStore.findWebhook(webhook.getId()).ifPresent(current -> {
            current.setLastTriggeredAt(Long.valueOf(log.getDeliveredAt()));
            current.setLastStatusCode(Integer.valueOf(log.getHttpStatus()));
            current.setLastError(log.isSuccess() ? null : log.getErrorMessage());
            stateStore.saveWebhook(current);
        });
        return log;
    }

    private static boolean matchesEvent(WebhookModels.WebhookRecord hook, String eventType) {
        List<String> events = hook.getEvents();
        if (events == null || events.isEmpty()) {
            return true;
        }
        for (String e : events) {
            if (e == null) {
                continue;
            }
            String norm = e.trim().toUpperCase(Locale.ROOT);
            if ("*".equals(norm) || "ALL".equals(norm) || norm.equals(eventType)) {
                return true;
            }
        }
        return false;
    }

    private static String formatReadableMessage(String eventType, String summary, Map<String, Object> data) {
        StringBuilder sb = new StringBuilder();
        sb.append("[CrowdOS] ").append(summary);
        if (data != null && !data.isEmpty()) {
            int shown = 0;
            for (Map.Entry<String, Object> entry : data.entrySet()) {
                if (entry.getValue() == null) {
                    continue;
                }
                sb.append("\n- ").append(entry.getKey()).append(": ").append(entry.getValue());
                shown++;
                if (shown >= 8) {
                    break;
                }
            }
        }
        return sb.toString();
    }

    public static String hmacSha256Hex(String secret, byte[] payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(payload);
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", Integer.valueOf(b & 0xFF)));
            }
            return hex.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC-SHA256 calculation failed: " + ex.getMessage(), ex);
        }
    }

    private static String computeFeishuSign(String timestampSec, String secret) {
        try {
            String stringToSign = timestampSec + "\n" + secret;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(stringToSign.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] signData = mac.doFinal(new byte[0]);
            return Base64.getEncoder().encodeToString(signData);
        } catch (Exception ex) {
            throw new IllegalStateException("Feishu webhook sign failed: " + ex.getMessage(), ex);
        }
    }

    private static String computeDingTalkSign(long timestampMs, String secret) {
        try {
            String stringToSign = timestampMs + "\n" + secret;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] signData = mac.doFinal(stringToSign.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signData);
        } catch (Exception ex) {
            throw new IllegalStateException("DingTalk webhook sign failed: " + ex.getMessage(), ex);
        }
    }

    private static String validateUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("Webhook URL must not be blank");
        }
        String trimmed = rawUrl.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw new IllegalArgumentException("Webhook URL must start with http:// or https://");
        }
        try {
            URI.create(trimmed).toURL();
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid webhook URL: " + ex.getMessage());
        }
        return trimmed;
    }

    private static String normalizeName(String rawName, String fallbackUrl) {
        if (rawName != null && !rawName.trim().isEmpty()) {
            return rawName.trim();
        }
        return fallbackUrl.length() > 48 ? fallbackUrl.substring(0, 48) : fallbackUrl;
    }

    private static List<String> normalizeEvents(List<String> rawEvents) {
        if (rawEvents == null || rawEvents.isEmpty()) {
            return new ArrayList<>(WebhookModels.SUPPORTED_EVENTS);
        }
        Set<String> clean = new LinkedHashSet<>();
        for (String ev : rawEvents) {
            if (ev != null && !ev.trim().isEmpty()) {
                clean.add(ev.trim().toUpperCase(Locale.ROOT));
            }
        }
        return clean.isEmpty() ? new ArrayList<>(WebhookModels.SUPPORTED_EVENTS) : new ArrayList<>(clean);
    }

    private static String trimOrNull(String value) {
        if (value == null) {
            return null;
        }
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }

    private static String readStreamSnippet(InputStream is) {
        if (is == null) {
            return "";
        }
        try (InputStream in = is; ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[512];
            int total = 0;
            int read;
            while ((read = in.read(buf)) != -1 && total < MAX_RESPONSE_SNIPPET) {
                int toWrite = Math.min(read, MAX_RESPONSE_SNIPPET - total);
                bos.write(buf, 0, toWrite);
                total += toWrite;
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8).trim();
        } catch (IOException ignored) {
            return "";
        }
    }
}
