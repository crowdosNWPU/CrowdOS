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

import cn.crowdos.server.config.CrowdOSAuthProperties;
import cn.crowdos.server.config.CrowdOSDemoProperties;
import cn.crowdos.server.model.AuthModels;
import cn.crowdos.server.model.AuthStatusResponse;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.ServerEventPayload;
import cn.crowdos.server.model.UserAccountRecord;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.UserRole;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.V183GovernanceModels;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

/**
 * Pure-JDK 4-role RBAC authentication service ({@code ADMIN}, {@code REVIEWER}, {@code MEMBER},
 * {@code WORKER}) using salted PBKDF2WithHmacSHA256 password hashing and stateless HMAC-SHA256 JWT
 * tokens, with full backwards compatibility for legacy {@code X-CrowdOS-Passcode} authentication.
 */
@Service
public class AuthService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuthService.class);
    private static final String PBKDF2_ALGO = "PBKDF2WithHmacSHA256";
    private static final int PBKDF2_ITERATIONS = 65_536;
    private static final int PBKDF2_KEY_BITS = 256;
    private static final String HMAC_ALGO = "HmacSHA256";
    private static final String JWT_HEADER_B64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private final RuntimeStateStore stateStore;
    private final CrowdOSAuthProperties authProperties;
    private final CrowdOSDemoProperties demoProperties;
    private final ObjectProvider<LiveCrowdService> liveCrowdServiceProvider;
    private final ObjectProvider<SseEventHub> sseEventHubProvider;
    private final ObjectProvider<AuditLogService> auditLogServiceProvider;
    private final Object lock = new Object();

    @Autowired
    public AuthService(
            RuntimeStateStore stateStore,
            ObjectProvider<CrowdOSAuthProperties> authPropertiesProvider,
            ObjectProvider<LiveCrowdService> liveCrowdServiceProvider,
            ObjectProvider<SseEventHub> sseEventHubProvider,
            ObjectProvider<CrowdOSDemoProperties> demoPropertiesProvider,
            ObjectProvider<AuditLogService> auditLogServiceProvider) {
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
        CrowdOSAuthProperties resolved = authPropertiesProvider == null
                ? null
                : authPropertiesProvider.getIfAvailable();
        this.authProperties = resolved != null ? resolved : new CrowdOSAuthProperties();
        CrowdOSDemoProperties resolvedDemo = demoPropertiesProvider == null
                ? null
                : demoPropertiesProvider.getIfAvailable();
        this.demoProperties = resolvedDemo != null ? resolvedDemo : new CrowdOSDemoProperties();
        this.liveCrowdServiceProvider = liveCrowdServiceProvider;
        this.sseEventHubProvider = sseEventHubProvider;
        this.auditLogServiceProvider = auditLogServiceProvider;
        bootstrapConfiguredAdminIfRequested();
    }

    public AuthService(
            RuntimeStateStore stateStore,
            ObjectProvider<CrowdOSAuthProperties> authPropertiesProvider,
            ObjectProvider<LiveCrowdService> liveCrowdServiceProvider,
            ObjectProvider<SseEventHub> sseEventHubProvider) {
        this(stateStore, authPropertiesProvider, liveCrowdServiceProvider, sseEventHubProvider, null, null);
    }

    public AuthService(RuntimeStateStore stateStore, CrowdOSAuthProperties authProperties) {
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
        this.authProperties = authProperties != null ? authProperties : new CrowdOSAuthProperties();
        this.demoProperties = new CrowdOSDemoProperties();
        this.liveCrowdServiceProvider = null;
        this.sseEventHubProvider = null;
        this.auditLogServiceProvider = null;
        bootstrapConfiguredAdminIfRequested();
    }

    public CrowdOSAuthProperties getAuthProperties() {
        return authProperties;
    }

    public CrowdOSDemoProperties getDemoProperties() {
        return demoProperties;
    }

    public boolean isAuthEnabled() {
        return authProperties.isEnabled();
    }

    public AuthStatusResponse updateSettings(
            AuthModels.AuthSettingsRequest request,
            String bearerToken,
            String passcodeCandidate) {
        return updateSettings(request, bearerToken, passcodeCandidate, null, null);
    }

    public AuthStatusResponse updateSettings(
            AuthModels.AuthSettingsRequest request,
            String bearerToken,
            String passcodeCandidate,
            UserAccountView actor,
            String clientIp) {
        if (demoProperties != null && demoProperties.isLockAuthSettings()) {
            throw new V183GovernanceModels.ApiStatusException(
                    403,
                    V183GovernanceModels.CODE_AUTH_SETTINGS_LOCKED,
                    "演示站已锁定全局权限设置，禁止修改 RBAC 配置 / Auth settings are locked by crowdos.demo.lock-auth-settings"
            );
        }
        if (request == null
                || (request.getEnabled() == null
                && request.getAllowMemberSelfPublish() == null
                && request.getWorkerInviteCode() == null)) {
            throw new IllegalArgumentException(
                    "AuthSettingsRequest must provide at least one setting (enabled, allowMemberSelfPublish, or workerInviteCode)"
            );
        }
        boolean targetEnabled;
        boolean previousEnabled;
        boolean targetAllowMemberSelfPublish;
        boolean previousAllowMemberSelfPublish;
        boolean hasInviteCode;

        synchronized (lock) {
            previousEnabled = authProperties.isEnabled();
            previousAllowMemberSelfPublish = authProperties.isAllowMemberSelfPublish();
            targetEnabled = request.getEnabled() != null
                    ? request.getEnabled().booleanValue()
                    : previousEnabled;
            targetAllowMemberSelfPublish = request.getAllowMemberSelfPublish() != null
                    ? request.getAllowMemberSelfPublish().booleanValue()
                    : previousAllowMemberSelfPublish;

            if (targetEnabled) {
                boolean hasActiveAdmin = false;
                for (UserAccountRecord acc : stateStore.listUserAccounts()) {
                    if (acc != null && acc.isEnabled() && UserRole.ADMIN.name().equalsIgnoreCase(acc.getRole())) {
                        hasActiveAdmin = true;
                        break;
                    }
                }
                if (!hasActiveAdmin) {
                    throw new IllegalArgumentException("请先创建至少 1 个管理员账号后再开启权限认证");
                }
            }
            authProperties.setEnabled(targetEnabled);
            authProperties.setAllowMemberSelfPublish(targetAllowMemberSelfPublish);
            if (request.getWorkerInviteCode() != null) {
                authProperties.setWorkerInviteCode(request.getWorkerInviteCode());
            }
            String currentInvite = authProperties.getWorkerInviteCode();
            hasInviteCode = currentInvite != null && !currentInvite.isEmpty();
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("enabled", Boolean.valueOf(targetEnabled));
        data.put("previousEnabled", Boolean.valueOf(previousEnabled));
        data.put("allowMemberSelfPublish", Boolean.valueOf(targetAllowMemberSelfPublish));
        data.put("previousAllowMemberSelfPublish", Boolean.valueOf(previousAllowMemberSelfPublish));
        data.put("hasWorkerInviteCode", Boolean.valueOf(hasInviteCode));
        String summary = "Runtime RBAC updated: enabled=" + targetEnabled
                + ", allowMemberSelfPublish=" + targetAllowMemberSelfPublish;

        LiveCrowdService liveService = liveCrowdServiceProvider == null
                ? null
                : liveCrowdServiceProvider.getIfAvailable();
        if (liveService instanceof LiveCrowdServiceImpl) {
            ((LiveCrowdServiceImpl) liveService).publishServerEvent("AUTH_SETTINGS_UPDATED", summary, data);
        } else {
            SseEventHub hub = sseEventHubProvider == null ? null : sseEventHubProvider.getIfAvailable();
            if (hub != null) {
                hub.publish(new ServerEventPayload(null, "AUTH_SETTINGS_UPDATED", System.currentTimeMillis(), summary, data));
            }
        }

        UserAccountView effectiveActor = actor != null ? actor : verifyToken(bearerToken).orElse(null);
        recordAudit(
                V16Models.DEFAULT_WORKSPACE_ID,
                effectiveActor,
                "AUTH_SETTINGS_UPDATE",
                "AUTH_SETTINGS",
                "global",
                summary,
                clientIp
        );

        return buildStatus(bearerToken, passcodeCandidate);
    }

    public boolean needsBootstrap() {
        synchronized (lock) {
            return stateStore.countUserAccounts() == 0;
        }
    }

    public AuthStatusResponse buildStatus(String bearerToken, String passcodeCandidate) {
        boolean enabled = authProperties.isEnabled();
        boolean needsBoot = needsBootstrap();
        Optional<UserAccountView> jwtUser = verifyToken(bearerToken);
        boolean passcodeOk = enabled
                && passcodeCandidate != null
                && !passcodeCandidate.trim().isEmpty()
                && authProperties.matches(passcodeCandidate.trim());

        boolean authenticated;
        String mode;
        UserAccountView activeUser = null;
        if (!enabled) {
            authenticated = true;
            mode = "DISABLED";
            activeUser = jwtUser.orElse(null);
        } else if (jwtUser.isPresent()) {
            authenticated = true;
            mode = "RBAC_JWT";
            activeUser = jwtUser.get();
        } else if (passcodeOk) {
            authenticated = true;
            mode = "PASSCODE";
            activeUser = syntheticPasscodeAdmin();
        } else {
            authenticated = false;
            mode = needsBoot ? "BOOTSTRAP_REQUIRED" : "RBAC_JWT";
        }

        AuthStatusResponse resp = new AuthStatusResponse(
                enabled,
                authenticated,
                authProperties.getHeaderName(),
                authProperties.getQueryParamName()
        );
        resp.setNeedsBootstrap(needsBoot);
        resp.setAuthMode(mode);
        resp.setRegistrationOpen(true);
        resp.setAllowMemberSelfPublish(authProperties.isAllowMemberSelfPublish());
        resp.setLockAuthSettings(demoProperties != null && demoProperties.isLockAuthSettings());
        resp.setAutoSandbox(demoProperties != null && demoProperties.isAutoSandbox());
        resp.setUser(activeUser);
        return resp;
    }

    public AuthModels.LoginResponse bootstrapAdmin(AuthModels.BootstrapRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Bootstrap request body must not be null");
        }
        String username = validateUsername(request.getUsername());
        String password = validatePassword(request.getPassword());
        String displayName = (request.getDisplayName() == null || request.getDisplayName().trim().isEmpty())
                ? "系统管理员"
                : request.getDisplayName().trim();

        synchronized (lock) {
            if (stateStore.countUserAccounts() > 0) {
                throw new IllegalStateException("Admin account already initialized; use /api/v1/auth/login instead");
            }
            UserAccountRecord admin = createRecord(username, password, displayName, UserRole.ADMIN, null);
            admin.setLastLoginAt(Long.valueOf(System.currentTimeMillis()));
            stateStore.saveUserAccount(admin);
            return issueLoginResponse(admin);
        }
    }

    public AuthModels.LoginResponse login(AuthModels.LoginRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Login request body must not be null");
        }
        String username = request.getUsername() == null ? "" : request.getUsername().trim();
        String password = request.getPassword() == null ? "" : request.getPassword();
        if (username.isEmpty() || password.isEmpty()) {
            throw new IllegalArgumentException("Username and password are required");
        }

        synchronized (lock) {
            UserAccountRecord record = stateStore.findUserByUsername(username)
                    .orElseThrow(() -> new SecurityException("Invalid username or password"));
            if (!record.isEnabled()) {
                throw new SecurityException("Account is disabled");
            }
            if (!verifyPassword(password, record.getPasswordSalt(), record.getPasswordHash())) {
                throw new SecurityException("Invalid username or password");
            }
            record.setLastLoginAt(Long.valueOf(System.currentTimeMillis()));
            stateStore.saveUserAccount(record);

            // If a WORKER or MEMBER logs in and their bound participant is not yet in the active session, auto-restore it
            if (UserRole.WORKER.name().equals(record.getRole())
                    || UserRole.MEMBER.name().equals(record.getRole())) {
                ensureWorkerParticipantRestored(record, null, null, null);
            }
            return issueLoginResponse(record);
        }
    }

    public AuthModels.LoginResponse registerWorker(AuthModels.WorkerRegisterRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Worker registration request body must not be null");
        }
        String requiredInvite = authProperties.getWorkerInviteCode();
        if (requiredInvite != null && !requiredInvite.isEmpty()) {
            String supplied = request.getInviteCode() == null ? "" : request.getInviteCode().trim();
            if (!constantTimeEquals(requiredInvite, supplied)) {
                throw new SecurityException("Invalid worker invite code");
            }
        }
        String username = validateUsername(request.getUsername());
        String password = validatePassword(request.getPassword());
        String displayName = (request.getDisplayName() == null || request.getDisplayName().trim().isEmpty())
                ? username
                : request.getDisplayName().trim();

        UserRole targetRole;
        if (request.getRole() != null && !request.getRole().trim().isEmpty()) {
            UserRole requestedRole = UserRole.fromString(request.getRole(), null);
            if (requestedRole == null) {
                throw new IllegalArgumentException("Unsupported registration role: " + request.getRole());
            }
            if (requestedRole == UserRole.ADMIN || requestedRole == UserRole.REVIEWER) {
                throw new SecurityException("Self-registration is restricted to WORKER or MEMBER accounts");
            }
            if (requestedRole == UserRole.MEMBER && !authProperties.isAllowMemberSelfPublish()) {
                throw new SecurityException("Bilateral MEMBER self-registration is currently disabled");
            }
            targetRole = requestedRole;
        } else {
            targetRole = authProperties.isAllowMemberSelfPublish() ? UserRole.MEMBER : UserRole.WORKER;
        }

        synchronized (lock) {
            if (stateStore.findUserByUsername(username).isPresent()) {
                throw new IllegalArgumentException("Username '" + username + "' is already registered");
            }
            String boundPid = "W-U-" + sanitizeIdFragment(username);
            UserAccountRecord record = createRecord(username, password, displayName, targetRole, boundPid);
            record.setLastLoginAt(Long.valueOf(System.currentTimeMillis()));
            stateStore.saveUserAccount(record);
            ensureWorkerParticipantRestored(
                    record,
                    request.getSkills(),
                    request.getLatitude(),
                    request.getLongitude()
            );
            return issueLoginResponse(record);
        }
    }

    public List<UserAccountView> listUsers() {
        synchronized (lock) {
            List<UserAccountRecord> records = stateStore.listUserAccounts();
            List<UserAccountView> out = new ArrayList<>(records.size());
            for (UserAccountRecord r : records) {
                out.add(r.toView());
            }
            return out;
        }
    }

    public UserAccountView createUser(AuthModels.CreateUserRequest request) {
        return createUser(request, null, null);
    }

    public UserAccountView createUser(
            AuthModels.CreateUserRequest request,
            UserAccountView actor,
            String clientIp) {
        if (request == null) {
            throw new IllegalArgumentException("CreateUserRequest body must not be null");
        }
        String username = validateUsername(request.getUsername());
        String password = validatePassword(request.getPassword());
        UserRole role = UserRole.fromString(request.getRole(), UserRole.REVIEWER);
        String displayName = (request.getDisplayName() == null || request.getDisplayName().trim().isEmpty())
                ? username
                : request.getDisplayName().trim();

        UserAccountView createdView;
        synchronized (lock) {
            if (stateStore.findUserByUsername(username).isPresent()) {
                throw new IllegalArgumentException("Username '" + username + "' already exists");
            }
            String boundPid = request.getBoundParticipantId();
            if ((boundPid == null || boundPid.trim().isEmpty())
                    && (role == UserRole.WORKER || role == UserRole.MEMBER)) {
                boundPid = "W-U-" + sanitizeIdFragment(username);
            }
            UserAccountRecord record = createRecord(username, password, displayName, role, boundPid);
            stateStore.saveUserAccount(record);
            if (role == UserRole.WORKER || role == UserRole.MEMBER) {
                ensureWorkerParticipantRestored(record, null, null, null);
            }
            createdView = record.toView();
        }
        recordAudit(
                V16Models.DEFAULT_WORKSPACE_ID,
                actor,
                "USER_CREATE",
                "USER",
                createdView.getUserId(),
                "Created user " + createdView.getUsername() + " with role " + createdView.getRole(),
                clientIp
        );
        return createdView;
    }

    public UserAccountView updateUser(String userId, AuthModels.UpdateUserRequest request) {
        return updateUser(userId, request, null, null);
    }

    public UserAccountView updateUser(
            String userId,
            AuthModels.UpdateUserRequest request,
            UserAccountView actor,
            String clientIp) {
        if (userId == null || userId.trim().isEmpty()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        if (request == null) {
            throw new IllegalArgumentException("UpdateUserRequest body must not be null");
        }
        String previousRole;
        String nextRole;
        boolean roleChanged = false;
        UserAccountView updatedView;
        synchronized (lock) {
            UserAccountRecord record = stateStore.findUserById(userId.trim())
                    .orElseThrow(() -> new NoSuchElementException("User not found: " + userId));
            previousRole = record.getRole();
            if (request.getDisplayName() != null && !request.getDisplayName().trim().isEmpty()) {
                record.setDisplayName(request.getDisplayName().trim());
            }
            if (request.getRole() != null && !request.getRole().trim().isEmpty()) {
                UserRole parsed = UserRole.fromString(request.getRole(), UserRole.REVIEWER);
                record.setRole(parsed.name());
                roleChanged = !parsed.name().equalsIgnoreCase(previousRole);
                if ((parsed == UserRole.MEMBER || parsed == UserRole.WORKER)
                        && (record.getBoundParticipantId() == null || record.getBoundParticipantId().trim().isEmpty())) {
                    record.setBoundParticipantId("W-U-" + sanitizeIdFragment(record.getUsername()));
                }
            }
            if (request.getEnabled() != null) {
                record.setEnabled(request.getEnabled().booleanValue());
            }
            if (request.getNewPassword() != null && !request.getNewPassword().isEmpty()) {
                String cleanPwd = validatePassword(request.getNewPassword());
                byte[] saltBytes = new byte[16];
                SECURE_RANDOM.nextBytes(saltBytes);
                String saltB64 = Base64.getEncoder().encodeToString(saltBytes);
                record.setPasswordSalt(saltB64);
                record.setPasswordHash(hashPassword(cleanPwd, saltB64));
            }
            nextRole = record.getRole();
            stateStore.saveUserAccount(record);
            if (UserRole.MEMBER.name().equals(nextRole) || UserRole.WORKER.name().equals(nextRole)) {
                ensureWorkerParticipantRestored(record, null, null, null);
            }
            updatedView = record.toView();
        }
        if (roleChanged) {
            recordAudit(
                    V16Models.DEFAULT_WORKSPACE_ID,
                    actor,
                    "ROLE_CHANGE",
                    "USER",
                    updatedView.getUserId(),
                    "Changed role for user " + updatedView.getUsername() + ": " + previousRole + " -> " + nextRole,
                    clientIp
            );
        } else {
            recordAudit(
                    V16Models.DEFAULT_WORKSPACE_ID,
                    actor,
                    "USER_UPDATE",
                    "USER",
                    updatedView.getUserId(),
                    "Updated user " + updatedView.getUsername() + " (enabled=" + updatedView.isEnabled() + ")",
                    clientIp
            );
        }
        return updatedView;
    }

    private void recordAudit(
            String workspaceId,
            UserAccountView actor,
            String action,
            String targetType,
            String targetId,
            String summary,
            String clientIp) {
        AuditLogService audit = auditLogServiceProvider == null ? null : auditLogServiceProvider.getIfAvailable();
        if (audit != null) {
            audit.record(workspaceId, actor, action, targetType, targetId, summary, clientIp);
        }
    }

    public Optional<UserAccountView> verifyToken(String token) {
        if (token == null || token.trim().isEmpty()) {
            return Optional.empty();
        }
        String raw = token.trim();
        if (raw.regionMatches(true, 0, "Bearer ", 0, 7)) {
            raw = raw.substring(7).trim();
        }
        String[] parts = raw.split("\\.");
        if (parts.length != 3) {
            return Optional.empty();
        }
        String signingInput = parts[0] + "." + parts[1];
        String expectedSig = hmacSha256Base64Url(signingInput, authProperties.resolveEffectiveJwtSecret());
        if (!constantTimeEquals(expectedSig, parts[2])) {
            return Optional.empty();
        }
        try {
            byte[] payloadBytes = Base64.getUrlDecoder().decode(parts[1]);
            Map<String, Object> claims = JSON_MAPPER.readValue(
                    payloadBytes, new TypeReference<Map<String, Object>>() {
                    }
            );
            Object expObj = claims.get("exp");
            long expEpochSec = expObj instanceof Number ? ((Number) expObj).longValue() : 0L;
            if (expEpochSec <= System.currentTimeMillis() / 1000L) {
                return Optional.empty();
            }
            String userId = claims.get("sub") == null ? null : String.valueOf(claims.get("sub"));
            if (userId == null || userId.trim().isEmpty()) {
                return Optional.empty();
            }
            Optional<UserAccountRecord> recordOpt = stateStore.findUserById(userId);
            if (!recordOpt.isPresent() || !recordOpt.get().isEnabled()) {
                return Optional.empty();
            }
            return Optional.of(recordOpt.get().toView());
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public static UserAccountView syntheticPasscodeAdmin() {
        UserAccountView v = new UserAccountView();
        v.setUserId("passcode-admin");
        v.setUsername("passcode");
        v.setDisplayName("Field Passcode Admin");
        v.setRole(UserRole.ADMIN.name());
        v.setEnabled(true);
        return v;
    }

    private void bootstrapConfiguredAdminIfRequested() {
        String adminUser = authProperties.getAdminUsername();
        String adminPass = authProperties.getAdminPassword();
        if (adminUser == null || adminUser.trim().isEmpty()
                || adminPass == null || adminPass.length() < 6) {
            return;
        }
        synchronized (lock) {
            if (stateStore.countUserAccounts() == 0) {
                UserAccountRecord admin = createRecord(
                        adminUser.trim(), adminPass, "Administrator", UserRole.ADMIN, null
                );
                stateStore.saveUserAccount(admin);
                LOGGER.info("CrowdOS bootstrapped initial ADMIN account '{}' from configuration", admin.getUsername());
            }
        }
    }

    private void ensureWorkerParticipantRestored(
            UserAccountRecord record, List<String> skills, Double lat, Double lng) {
        LiveCrowdService liveService = liveCrowdServiceProvider == null
                ? null
                : liveCrowdServiceProvider.getIfAvailable();
        if (liveService == null || record.getBoundParticipantId() == null) {
            return;
        }
        String pid = record.getBoundParticipantId();
        try {
            liveService.getParticipant(pid);
            return;
        } catch (NoSuchElementException ignored) {
            // Register participant with bound deterministic ID so historical worker profile & rewards link automatically
        }
        try {
            RegisterParticipantRequest reg = new RegisterParticipantRequest();
            reg.setId(pid);
            reg.setName(record.getDisplayName());
            reg.setKind("HUMAN");
            reg.setNodeType("HUMAN");
            reg.setUserId(record.getUserId());
            if (skills != null && !skills.isEmpty()) {
                reg.setSkills(skills);
            } else {
                List<String> defaults = new ArrayList<>();
                defaults.add("photo");
                defaults.add("gps");
                reg.setSkills(defaults);
            }
            if (GeoUtils.isValidLatLng(lat, lng)) {
                reg.setLatitude(lat);
                reg.setLongitude(lng);
            } else {
                reg.setX(Double.valueOf(50.0));
                reg.setY(Double.valueOf(50.0));
            }
            LiveParticipantView created = liveService.registerParticipant(reg);
            if (created != null && created.getId() != null && !created.getId().equals(pid)) {
                record.setBoundParticipantId(created.getId());
                stateStore.saveUserAccount(record);
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("Could not auto-bind participant {} for worker {}: {}", pid, record.getUsername(), ex.getMessage());
        }
    }

    private AuthModels.LoginResponse issueLoginResponse(UserAccountRecord record) {
        long nowSec = System.currentTimeMillis() / 1000L;
        long expSec = nowSec + (long) authProperties.getTokenTtlHours() * 3600L;
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("sub", record.getUserId());
        claims.put("usr", record.getUsername());
        claims.put("role", record.getRole());
        if (record.getBoundParticipantId() != null) {
            claims.put("pid", record.getBoundParticipantId());
        }
        claims.put("iat", Long.valueOf(nowSec));
        claims.put("exp", Long.valueOf(expSec));
        try {
            String payloadB64 = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(JSON_MAPPER.writeValueAsBytes(claims));
            String signingInput = JWT_HEADER_B64 + "." + payloadB64;
            String sig = hmacSha256Base64Url(signingInput, authProperties.resolveEffectiveJwtSecret());
            AuthModels.LoginResponse resp = new AuthModels.LoginResponse();
            resp.setToken(signingInput + "." + sig);
            resp.setExpiresAt(expSec * 1000L);
            resp.setUser(record.toView());
            return resp;
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign JWT token: " + ex.getMessage(), ex);
        }
    }

    private static UserAccountRecord createRecord(
            String username, String password, String displayName, UserRole role, String boundParticipantId) {
        byte[] saltBytes = new byte[16];
        SECURE_RANDOM.nextBytes(saltBytes);
        String saltB64 = Base64.getEncoder().encodeToString(saltBytes);
        String hashB64 = hashPassword(password, saltB64);

        UserAccountRecord r = new UserAccountRecord();
        r.setUserId("U-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10));
        r.setUsername(username);
        r.setDisplayName(displayName);
        r.setRole(role.name());
        r.setPasswordSalt(saltB64);
        r.setPasswordHash(hashB64);
        r.setBoundParticipantId(boundParticipantId);
        r.setEnabled(true);
        r.setCreatedAt(System.currentTimeMillis());
        return r;
    }

    private static String validateUsername(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException("Username must not be blank");
        }
        String trimmed = raw.trim();
        if (trimmed.length() < 2 || trimmed.length() > 64) {
            throw new IllegalArgumentException("Username length must be between 2 and 64 characters");
        }
        return trimmed;
    }

    private static String validatePassword(String raw) {
        if (raw == null || raw.length() < 6) {
            throw new IllegalArgumentException("Password must be at least 6 characters");
        }
        return raw;
    }

    private static String sanitizeIdFragment(String username) {
        String cleaned = username.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_\\-]", "");
        if (cleaned.isEmpty()) {
            return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        }
        return cleaned.length() > 24 ? cleaned.substring(0, 24) : cleaned;
    }

    private static String hashPassword(String password, String saltB64) {
        try {
            byte[] salt = Base64.getDecoder().decode(saltB64);
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS);
            SecretKeyFactory skf = SecretKeyFactory.getInstance(PBKDF2_ALGO);
            byte[] derived = skf.generateSecret(spec).getEncoded();
            return Base64.getEncoder().encodeToString(derived);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("PBKDF2 password hashing unavailable", ex);
        }
    }

    private static boolean verifyPassword(String password, String saltB64, String expectedHashB64) {
        if (password == null || saltB64 == null || expectedHashB64 == null) {
            return false;
        }
        String actual = hashPassword(password, saltB64);
        return constantTimeEquals(expectedHashB64, actual);
    }

    private static String hmacSha256Base64Url(String input, String secret) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGO);
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), HMAC_ALGO));
            byte[] sig = mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(sig);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", ex);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8)
        );
    }
}
