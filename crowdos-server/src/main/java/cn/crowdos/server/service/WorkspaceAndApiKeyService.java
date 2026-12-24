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

import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.V16Models;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Manages multi-tenant CrowdOS project workspaces and scoped developer API keys
 * ({@code crdos_live_*}) persisted via {@link RuntimeStateStore}.
 *
 * <p>Plaintext API keys are returned exactly once on creation and only their SHA-256 hex digest
 * is stored in {@code crowdos_app_api_keys}.</p>
 */
@Service
public class WorkspaceAndApiKeyService {

    public static final String DEFAULT_WORKSPACE_ID = V16Models.DEFAULT_WORKSPACE_ID;
    public static final String DEFAULT_WORKSPACE_NAME = "默认工作空间";
    public static final String DEFAULT_WORKSPACE_SLUG = "default";
    public static final String API_KEY_PREFIX = "crdos_live_";

    private static final Set<String> VALID_API_KEY_ROLES = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList("ADMIN", "OPERATOR", "REVIEWER", "WORKER", "READONLY"))
    );
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    private final RuntimeStateStore stateStore;
    private final SseEventHub sseEventHub;
    private final ObjectProvider<LiveCrowdService> liveCrowdServiceProvider;
    private final Object lock = new Object();

    @Autowired
    public WorkspaceAndApiKeyService(
            RuntimeStateStore stateStore,
            ObjectProvider<SseEventHub> sseEventHubProvider,
            ObjectProvider<LiveCrowdService> liveCrowdServiceProvider) {
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
        this.sseEventHub = sseEventHubProvider == null ? null : sseEventHubProvider.getIfAvailable();
        this.liveCrowdServiceProvider = liveCrowdServiceProvider;
        ensureDefaultWorkspace();
    }

    public WorkspaceAndApiKeyService(RuntimeStateStore stateStore, SseEventHub sseEventHub) {
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
        this.sseEventHub = sseEventHub;
        this.liveCrowdServiceProvider = null;
        ensureDefaultWorkspace();
    }

    public V16Models.WorkspaceRecord ensureDefaultWorkspace() {
        synchronized (lock) {
            Optional<V16Models.WorkspaceRecord> existing = stateStore.findWorkspace(DEFAULT_WORKSPACE_ID);
            if (existing.isPresent()) {
                return existing.get();
            }
            long now = System.currentTimeMillis();
            V16Models.WorkspaceRecord def = new V16Models.WorkspaceRecord();
            def.setWorkspaceId(DEFAULT_WORKSPACE_ID);
            def.setName(DEFAULT_WORKSPACE_NAME);
            def.setSlug(DEFAULT_WORKSPACE_SLUG);
            def.setDescription("CrowdOS 默认项目工作空间 / Default CrowdOS Workspace");
            def.setDefaultWorkspace(true);
            def.setCreatedAt(now);
            def.setUpdatedAt(now);
            stateStore.saveWorkspace(def);
            return new V16Models.WorkspaceRecord(def);
        }
    }

    public List<V16Models.WorkspaceRecord> listWorkspaces() {
        List<V16Models.WorkspaceRecord> list;
        synchronized (lock) {
            ensureDefaultWorkspace();
            list = stateStore.listWorkspaces();
        }
        enrichWorkspaceCounts(list);
        return list;
    }

    public V16Models.WorkspaceRecord createWorkspace(V16Models.CreateWorkspaceRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Workspace request body must not be null");
        }
        String name = request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Workspace name must not be blank");
        }

        V16Models.WorkspaceRecord created;
        synchronized (lock) {
            ensureDefaultWorkspace();
            String slug = normalizeSlug(request.getSlug(), name);
            if (stateStore.findWorkspaceBySlug(slug).isPresent()) {
                throw new IllegalArgumentException("Workspace slug already exists: " + slug);
            }
            long now = System.currentTimeMillis();
            created = new V16Models.WorkspaceRecord();
            created.setWorkspaceId("ws-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
            created.setName(name);
            created.setSlug(slug);
            created.setDescription(request.getDescription() == null ? "" : request.getDescription().trim());
            created.setDefaultWorkspace(false);
            created.setCreatedAt(now);
            created.setUpdatedAt(now);
            stateStore.saveWorkspace(created);
        }

        publishWorkspaceEvent("CREATED", created);
        return new V16Models.WorkspaceRecord(created);
    }

    public V16Models.WorkspaceRecord updateWorkspace(
            String workspaceId,
            V16Models.CreateWorkspaceRequest request) {
        if (workspaceId == null || workspaceId.trim().isEmpty()) {
            throw new IllegalArgumentException("workspaceId must not be blank");
        }
        if (request == null) {
            throw new IllegalArgumentException("Workspace update body must not be null");
        }
        String id = workspaceId.trim();
        V16Models.WorkspaceRecord updated;
        synchronized (lock) {
            ensureDefaultWorkspace();
            V16Models.WorkspaceRecord existing = stateStore.findWorkspace(id)
                    .orElseThrow(() -> new NoSuchElementException("Workspace not found: " + id));
            if (request.getName() != null && !request.getName().trim().isEmpty()) {
                existing.setName(request.getName().trim());
            }
            if (request.getDescription() != null) {
                existing.setDescription(request.getDescription().trim());
            }
            if (request.getSlug() != null && !request.getSlug().trim().isEmpty()) {
                String candidateSlug = normalizeSlug(request.getSlug(), existing.getName());
                Optional<V16Models.WorkspaceRecord> bySlug = stateStore.findWorkspaceBySlug(candidateSlug);
                if (bySlug.isPresent() && !existing.getWorkspaceId().equals(bySlug.get().getWorkspaceId())) {
                    throw new IllegalArgumentException("Workspace slug already exists: " + candidateSlug);
                }
                existing.setSlug(candidateSlug);
            }
            existing.setUpdatedAt(System.currentTimeMillis());
            stateStore.saveWorkspace(existing);
            updated = new V16Models.WorkspaceRecord(existing);
        }

        enrichWorkspaceCounts(Collections.singletonList(updated));
        publishWorkspaceEvent("UPDATED", updated);
        return updated;
    }

    public boolean deleteWorkspace(String workspaceId) {
        if (workspaceId == null || workspaceId.trim().isEmpty()) {
            throw new IllegalArgumentException("workspaceId must not be blank");
        }
        String id = workspaceId.trim();
        if (DEFAULT_WORKSPACE_ID.equals(id)) {
            throw new IllegalArgumentException("Cannot delete default workspace '" + DEFAULT_WORKSPACE_ID + "'");
        }

        V16Models.WorkspaceRecord deletedRecord;
        synchronized (lock) {
            ensureDefaultWorkspace();
            deletedRecord = stateStore.findWorkspace(id)
                    .orElseThrow(() -> new NoSuchElementException("Workspace not found: " + id));
            if (deletedRecord.isDefaultWorkspace()) {
                throw new IllegalArgumentException("Cannot delete default workspace '" + id + "'");
            }
            List<V16Models.AppApiKeyRecord> keys = stateStore.listApiKeys(id);
            for (V16Models.AppApiKeyRecord key : keys) {
                stateStore.deleteApiKey(key.getKeyId());
            }
            stateStore.deleteWorkspace(id);
        }

        publishWorkspaceEvent("DELETED", deletedRecord);
        return true;
    }

    public List<V16Models.AppApiKeyView> listApiKeys(String workspaceId) {
        String cleanWs = (workspaceId == null || workspaceId.trim().isEmpty()
                || "all".equalsIgnoreCase(workspaceId.trim()) || "*".equals(workspaceId.trim()))
                ? null
                : workspaceId.trim();
        synchronized (lock) {
            ensureDefaultWorkspace();
            List<V16Models.AppApiKeyRecord> records = stateStore.listApiKeys(cleanWs);
            List<V16Models.AppApiKeyView> views = new ArrayList<>(records.size());
            for (V16Models.AppApiKeyRecord rec : records) {
                views.add(rec.toView());
            }
            return views;
        }
    }

    public V16Models.CreateApiKeyResponse createApiKey(V16Models.CreateApiKeyRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("CreateApiKeyRequest body must not be null");
        }
        String name = request.getName() == null ? "" : request.getName().trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("API key name must not be blank");
        }
        String workspaceId = (request.getWorkspaceId() == null || request.getWorkspaceId().trim().isEmpty())
                ? DEFAULT_WORKSPACE_ID
                : request.getWorkspaceId().trim();
        String role = normalizeRole(request.getRole());

        synchronized (lock) {
            ensureDefaultWorkspace();
            if (!stateStore.findWorkspace(workspaceId).isPresent()) {
                throw new NoSuchElementException("Workspace not found: " + workspaceId);
            }
            long now = System.currentTimeMillis();
            String plaintext = API_KEY_PREFIX + randomHex(24);
            String keyHash = sha256Hex(plaintext);
            String keyPrefix = plaintext.substring(0, Math.min(19, plaintext.length())) + "...";

            V16Models.AppApiKeyRecord record = new V16Models.AppApiKeyRecord();
            record.setKeyId("key-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
            record.setWorkspaceId(workspaceId);
            record.setName(name);
            record.setKeyPrefix(keyPrefix);
            record.setKeyHash(keyHash);
            record.setRole(role);
            record.setScopes(request.getScopes() == null ? Collections.<String>emptyList() : request.getScopes());
            record.setEnabled(true);
            record.setCreatedAt(now);
            if (request.getExpiresInDays() != null && request.getExpiresInDays().intValue() > 0) {
                record.setExpiresAt(Long.valueOf(now + request.getExpiresInDays().longValue() * 86_400_000L));
            }
            stateStore.saveApiKey(record);
            return new V16Models.CreateApiKeyResponse(record.toView(), plaintext);
        }
    }

    public V16Models.AppApiKeyView toggleApiKey(String keyId, boolean enabled) {
        if (keyId == null || keyId.trim().isEmpty()) {
            throw new IllegalArgumentException("keyId must not be blank");
        }
        synchronized (lock) {
            V16Models.AppApiKeyRecord record = stateStore.findApiKey(keyId.trim())
                    .orElseThrow(() -> new NoSuchElementException("API key not found: " + keyId));
            record.setEnabled(enabled);
            stateStore.saveApiKey(record);
            return record.toView();
        }
    }

    public boolean deleteApiKey(String keyId) {
        if (keyId == null || keyId.trim().isEmpty()) {
            throw new IllegalArgumentException("keyId must not be blank");
        }
        synchronized (lock) {
            boolean deleted = stateStore.deleteApiKey(keyId.trim());
            if (!deleted) {
                throw new NoSuchElementException("API key not found: " + keyId);
            }
            return true;
        }
    }

    /**
     * Authenticates a raw {@code X-CrowdOS-Api-Key} header token by hashing with SHA-256, verifying
     * enabled &amp; expiration status, and updating {@code lastUsedAt}.
     *
     * @param rawKey plaintext API key from request header
     * @return matching active {@link V16Models.AppApiKeyRecord}, or empty if invalid/disabled/expired
     */
    public Optional<V16Models.AppApiKeyRecord> authenticateApiKey(String rawKey) {
        if (rawKey == null || rawKey.trim().isEmpty()) {
            return Optional.empty();
        }
        String hash = sha256Hex(rawKey.trim());
        long now = System.currentTimeMillis();
        synchronized (lock) {
            Optional<V16Models.AppApiKeyRecord> found = stateStore.findApiKeyByHash(hash);
            if (!found.isPresent()) {
                return Optional.empty();
            }
            V16Models.AppApiKeyRecord rec = found.get();
            if (!rec.isEnabled()) {
                return Optional.empty();
            }
            if (rec.getExpiresAt() != null && rec.getExpiresAt().longValue() <= now) {
                return Optional.empty();
            }
            stateStore.touchApiKeyLastUsed(rec.getKeyId(), now);
            rec.setLastUsedAt(Long.valueOf(now));
            return Optional.of(new V16Models.AppApiKeyRecord(rec));
        }
    }

    public static String sha256Hex(String raw) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            char[] hex = new char[digest.length * 2];
            for (int i = 0; i < digest.length; i++) {
                int v = digest[i] & 0xFF;
                hex[i * 2] = HEX_DIGITS[v >>> 4];
                hex[i * 2 + 1] = HEX_DIGITS[v & 0x0F];
            }
            return new String(hex);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 digest unavailable", ex);
        }
    }

    private void enrichWorkspaceCounts(List<V16Models.WorkspaceRecord> workspaces) {
        if (workspaces == null || workspaces.isEmpty() || liveCrowdServiceProvider == null) {
            return;
        }
        LiveCrowdService liveService = liveCrowdServiceProvider.getIfAvailable();
        if (liveService == null) {
            return;
        }
        Map<String, Integer> taskCounts = new LinkedHashMap<>();
        try {
            for (LiveTaskView task : liveService.listTasks()) {
                String wsId = normalizeWorkspaceId(task.getWorkspaceId());
                Integer prev = taskCounts.get(wsId);
                taskCounts.put(wsId, Integer.valueOf(prev == null ? 1 : prev.intValue() + 1));
            }
        } catch (RuntimeException ignored) {
            // Leave task counts zero if live service unavailable
        }
        Map<String, Integer> campaignCounts = new LinkedHashMap<>();
        try {
            for (CampaignSummary c : liveService.listCampaigns()) {
                String wsId = normalizeWorkspaceId(c.getWorkspaceId());
                Integer prev = campaignCounts.get(wsId);
                campaignCounts.put(wsId, Integer.valueOf(prev == null ? 1 : prev.intValue() + 1));
            }
        } catch (RuntimeException ignored) {
            // Leave campaign counts zero
        }
        for (V16Models.WorkspaceRecord ws : workspaces) {
            if (ws != null && ws.getWorkspaceId() != null) {
                Integer tc = taskCounts.get(ws.getWorkspaceId());
                Integer cc = campaignCounts.get(ws.getWorkspaceId());
                ws.setTaskCount(tc == null ? 0 : tc.intValue());
                ws.setCampaignCount(cc == null ? 0 : cc.intValue());
            }
        }
    }

    private void publishWorkspaceEvent(String action, V16Models.WorkspaceRecord workspace) {
        if (sseEventHub == null || workspace == null) {
            return;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("action", action);
        data.put("workspaceId", workspace.getWorkspaceId());
        data.put("name", workspace.getName());
        data.put("slug", workspace.getSlug());
        sseEventHub.publish(LiveCrowdServiceImpl.buildEvent(
                "WORKSPACE_UPDATED",
                "Workspace " + action.toLowerCase(Locale.ROOT) + ": " + workspace.getName()
                        + " (" + workspace.getWorkspaceId() + ")",
                data
        ));
    }

    private static String normalizeWorkspaceId(String raw) {
        return (raw == null || raw.trim().isEmpty()) ? DEFAULT_WORKSPACE_ID : raw.trim();
    }

    private static String normalizeSlug(String rawSlug, String fallbackName) {
        String source = (rawSlug != null && !rawSlug.trim().isEmpty()) ? rawSlug.trim() : fallbackName;
        String cleaned = source.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9\\-_]+", "-")
                .replaceAll("-{2,}", "-")
                .replaceAll("^-+|-+$", "");
        if (cleaned.isEmpty()) {
            cleaned = "ws-" + UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        }
        return cleaned.length() > 64 ? cleaned.substring(0, 64) : cleaned;
    }

    private static String normalizeRole(String rawRole) {
        if (rawRole == null || rawRole.trim().isEmpty()) {
            return "ADMIN";
        }
        String upper = rawRole.trim().toUpperCase(Locale.ROOT);
        if (!VALID_API_KEY_ROLES.contains(upper)) {
            throw new IllegalArgumentException(
                    "Invalid API key role '" + rawRole + "'. Expected one of: " + VALID_API_KEY_ROLES
            );
        }
        return upper;
    }

    private static String randomHex(int numBytes) {
        byte[] buf = new byte[numBytes];
        SECURE_RANDOM.nextBytes(buf);
        char[] hex = new char[numBytes * 2];
        for (int i = 0; i < numBytes; i++) {
            int v = buf[i] & 0xFF;
            hex[i * 2] = HEX_DIGITS[v >>> 4];
            hex[i * 2 + 1] = HEX_DIGITS[v & 0x0F];
        }
        return new String(hex);
    }
}
