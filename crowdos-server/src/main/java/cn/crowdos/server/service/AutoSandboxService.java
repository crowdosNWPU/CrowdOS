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

import cn.crowdos.server.config.CrowdOSDemoProperties;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V183GovernanceModels;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Public demo Auto-Sandbox isolation service creating per-visitor guest workspaces
 * ({@code ws-guest-<8hex>}) with automatic hourly TTL cleanup so concurrent public demo visitors
 * cannot clobber each other's tasks or lock each other out.
 */
@Service
public class AutoSandboxService {

    public static final String GUEST_WORKSPACE_PREFIX = "ws-guest-";

    private static final Logger LOGGER = LoggerFactory.getLogger(AutoSandboxService.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

    private final CrowdOSDemoProperties demoProperties;
    private final RuntimeStateStore stateStore;
    private final ObjectProvider<LiveCrowdService> liveCrowdServiceProvider;
    private final ObjectProvider<AuditLogService> auditLogServiceProvider;
    private final ConcurrentHashMap<String, Long> expiresAtByWorkspace = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    @Autowired
    public AutoSandboxService(
            ObjectProvider<CrowdOSDemoProperties> demoPropertiesProvider,
            RuntimeStateStore stateStore,
            ObjectProvider<LiveCrowdService> liveCrowdServiceProvider,
            ObjectProvider<AuditLogService> auditLogServiceProvider) {
        this.demoProperties = demoPropertiesProvider != null
                ? demoPropertiesProvider.getIfAvailable(CrowdOSDemoProperties::new)
                : new CrowdOSDemoProperties();
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
        this.liveCrowdServiceProvider = liveCrowdServiceProvider;
        this.auditLogServiceProvider = auditLogServiceProvider;
    }

    public CrowdOSDemoProperties getDemoProperties() {
        return demoProperties;
    }

    public static boolean isGuestWorkspaceId(String workspaceId) {
        return workspaceId != null && workspaceId.trim().startsWith(GUEST_WORKSPACE_PREFIX);
    }

    /**
     * Strictly read-only status query describing Auto-Sandbox configuration and active guest state.
     */
    public V183GovernanceModels.SandboxStatusResponse getSandboxStatus(String currentWorkspaceId) {
        String resolvedWs = (currentWorkspaceId == null || currentWorkspaceId.trim().isEmpty())
                ? V16Models.DEFAULT_WORKSPACE_ID
                : currentWorkspaceId.trim();
        long now = System.currentTimeMillis();
        long ttlMs = (long) demoProperties.getSandboxTtlHours() * 3_600_000L;

        int activeCount = 0;
        Long currentExpiresAt = null;
        List<V16Models.WorkspaceRecord> workspaces = stateStore.listWorkspaces();
        for (V16Models.WorkspaceRecord ws : workspaces) {
            if (ws == null || !isGuestWorkspaceId(ws.getWorkspaceId())) {
                continue;
            }
            long exp = resolveExpiresAt(ws, ttlMs);
            if (exp > now) {
                activeCount++;
                if (resolvedWs.equals(ws.getWorkspaceId())) {
                    currentExpiresAt = Long.valueOf(exp);
                }
            }
        }
        if (currentExpiresAt == null && isGuestWorkspaceId(resolvedWs)) {
            Long tracked = expiresAtByWorkspace.get(resolvedWs);
            if (tracked != null && tracked.longValue() > now) {
                currentExpiresAt = tracked;
            }
        }

        V183GovernanceModels.SandboxStatusResponse resp = new V183GovernanceModels.SandboxStatusResponse();
        resp.setAutoSandbox(demoProperties.isAutoSandbox());
        resp.setLockAuthSettings(demoProperties.isLockAuthSettings());
        resp.setSandboxTtlHours(demoProperties.getSandboxTtlHours());
        resp.setActiveSandboxCount(activeCount);
        resp.setCurrentWorkspaceId(resolvedWs);
        resp.setIsGuestWorkspace(isGuestWorkspaceId(resolvedWs));
        resp.setExpiresAt(currentExpiresAt);
        return resp;
    }

    /**
     * Creates or resets a visitor-isolated guest workspace ({@code ws-guest-<8hex>}), optionally
     * invoking {@code demoSeeder} to populate isolated demo tasks inside that workspace.
     */
    public V183GovernanceModels.SandboxSessionResponse createSandboxSession(
            V183GovernanceModels.SandboxSessionRequest request,
            Consumer<String> demoSeeder,
            UserAccountView actor,
            String clientIp) {
        boolean resetExisting = request != null && Boolean.TRUE.equals(request.getResetExisting());
        boolean seedDemo = request == null || request.getSeedDemo() == null || request.getSeedDemo().booleanValue();
        String existingWs = (request != null && request.getExistingWorkspaceId() != null)
                ? request.getExistingWorkspaceId().trim()
                : null;

        long now = System.currentTimeMillis();
        int ttlHours = demoProperties.getSandboxTtlHours();
        long ttlMs = (long) ttlHours * 3_600_000L;

        V16Models.WorkspaceRecord workspace;
        boolean reused = false;

        synchronized (lock) {
            if (resetExisting && isGuestWorkspaceId(existingWs)) {
                cleanupSingleGuestWorkspaceLocked(existingWs);
            } else if (!resetExisting && isGuestWorkspaceId(existingWs)) {
                Optional<V16Models.WorkspaceRecord> found = stateStore.findWorkspace(existingWs);
                if (found.isPresent()) {
                    long exp = resolveExpiresAt(found.get(), ttlMs);
                    if (exp > now) {
                        workspace = found.get();
                        expiresAtByWorkspace.put(workspace.getWorkspaceId(), Long.valueOf(exp));
                        reused = true;
                        return buildSessionResponse(workspace, exp, ttlHours, false,
                                "已恢复现有访客体验沙盒 / Restored active guest sandbox " + workspace.getWorkspaceId());
                    }
                    cleanupSingleGuestWorkspaceLocked(existingWs);
                }
            }

            String guestId = nextUniqueGuestWorkspaceIdLocked();
            String suffix = guestId.substring(GUEST_WORKSPACE_PREFIX.length()).toUpperCase(Locale.ROOT);
            workspace = new V16Models.WorkspaceRecord();
            workspace.setWorkspaceId(guestId);
            workspace.setName("体验沙盒 #" + suffix);
            workspace.setSlug(guestId.toLowerCase(Locale.ROOT));
            workspace.setDescription("Auto-Sandbox isolated guest workspace (TTL " + ttlHours + "h)");
            workspace.setDefaultWorkspace(false);
            workspace.setCreatedAt(now);
            workspace.setUpdatedAt(now);
            stateStore.saveWorkspace(workspace);
            expiresAtByWorkspace.put(guestId, Long.valueOf(now + ttlMs));
        }

        boolean seeded = false;
        if (!reused && seedDemo && demoSeeder != null) {
            try {
                demoSeeder.accept(workspace.getWorkspaceId());
                seeded = true;
            } catch (RuntimeException ex) {
                String safeMsg = ex.getMessage() == null ? "" : ex.getMessage().replace('\r', ' ').replace('\n', ' ');
                LOGGER.warn("Sandbox demo seeding skipped for {}: {}", workspace.getWorkspaceId(), safeMsg);
            }
        }

        AuditLogService audit = auditLogServiceProvider == null ? null : auditLogServiceProvider.getIfAvailable();
        if (audit != null) {
            audit.record(
                    workspace.getWorkspaceId(),
                    actor,
                    "SANDBOX_SESSION_CREATED",
                    "WORKSPACE",
                    workspace.getWorkspaceId(),
                    "Created isolated guest sandbox " + workspace.getWorkspaceId()
                            + " (ttlHours=" + ttlHours + ", seeded=" + seeded + ")",
                    clientIp
            );
        }

        return buildSessionResponse(
                workspace,
                now + ttlMs,
                ttlHours,
                seeded,
                "已创建独立访客体验沙盒，你的操作仅自己可见 / Created isolated guest sandbox " + workspace.getWorkspaceId()
        );
    }

    /**
     * Hourly scheduled cleanup removing guest workspaces whose TTL has elapsed.
     */
    @Scheduled(fixedDelayString = "${crowdos.demo.cleanup-interval-ms:3600000}")
    public void scheduledCleanupExpiredSandboxes() {
        int purged = purgeExpiredSandboxes(System.currentTimeMillis());
        if (purged > 0) {
            LOGGER.info("AutoSandboxService purged {} expired guest sandbox workspace(s)", purged);
        }
    }

    /**
     * Purges all expired {@code ws-guest-*} workspaces and their tasks as of {@code nowEpochMs}.
     */
    public int purgeExpiredSandboxes(long nowEpochMs) {
        long ttlMs = (long) demoProperties.getSandboxTtlHours() * 3_600_000L;
        int purged = 0;
        synchronized (lock) {
            List<V16Models.WorkspaceRecord> workspaces = stateStore.listWorkspaces();
            for (V16Models.WorkspaceRecord ws : workspaces) {
                if (ws == null || !isGuestWorkspaceId(ws.getWorkspaceId())) {
                    continue;
                }
                long exp = resolveExpiresAt(ws, ttlMs);
                if (nowEpochMs >= exp) {
                    cleanupSingleGuestWorkspaceLocked(ws.getWorkspaceId());
                    purged++;
                }
            }
        }
        return purged;
    }

    private void cleanupSingleGuestWorkspaceLocked(String guestWorkspaceId) {
        LiveCrowdService liveService = liveCrowdServiceProvider == null
                ? null
                : liveCrowdServiceProvider.getIfAvailable();
        if (liveService != null) {
            liveService.purgeWorkspaceTasks(guestWorkspaceId);
        }
        for (V16Models.AppApiKeyRecord key : stateStore.listApiKeys(guestWorkspaceId)) {
            stateStore.deleteApiKey(key.getKeyId());
        }
        stateStore.deleteAuditLogsByWorkspace(guestWorkspaceId);
        stateStore.deleteWorkspace(guestWorkspaceId);
        expiresAtByWorkspace.remove(guestWorkspaceId);
    }

    private long resolveExpiresAt(V16Models.WorkspaceRecord ws, long ttlMs) {
        Long tracked = expiresAtByWorkspace.get(ws.getWorkspaceId());
        if (tracked != null && tracked.longValue() > 0L) {
            return tracked.longValue();
        }
        long base = ws.getCreatedAt() > 0L ? ws.getCreatedAt() : System.currentTimeMillis();
        return base + ttlMs;
    }

    private String nextUniqueGuestWorkspaceIdLocked() {
        String candidate;
        do {
            candidate = GUEST_WORKSPACE_PREFIX + randomHex8();
        } while (stateStore.findWorkspace(candidate).isPresent());
        return candidate;
    }

    private V183GovernanceModels.SandboxSessionResponse buildSessionResponse(
            V16Models.WorkspaceRecord workspace,
            long expiresAt,
            int ttlHours,
            boolean seeded,
            String message) {
        V183GovernanceModels.SandboxSessionResponse resp = new V183GovernanceModels.SandboxSessionResponse();
        resp.setWorkspaceId(workspace.getWorkspaceId());
        resp.setName(workspace.getName());
        resp.setCreatedAt(workspace.getCreatedAt());
        resp.setExpiresAt(expiresAt);
        resp.setTtlHours(ttlHours);
        resp.setSeeded(seeded);
        resp.setAutoSandbox(demoProperties.isAutoSandbox());
        resp.setLockAuthSettings(demoProperties.isLockAuthSettings());
        resp.setInvitePath("/?workspace=" + workspace.getWorkspaceId());
        resp.setMessage(message);
        return resp;
    }

    private static String randomHex8() {
        byte[] buf = new byte[4];
        SECURE_RANDOM.nextBytes(buf);
        char[] hex = new char[8];
        for (int i = 0; i < 4; i++) {
            int v = buf[i] & 0xFF;
            hex[i * 2] = HEX_DIGITS[v >>> 4];
            hex[i * 2 + 1] = HEX_DIGITS[v & 0x0F];
        }
        return new String(hex);
    }
}
