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
package cn.crowdos.server.config;

import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.UserRole;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.service.AuthService;
import cn.crowdos.server.service.WorkspaceAndApiKeyService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Optional HTTP servlet filter enforcing 4-role RBAC JWT authentication
 * ({@code ADMIN} / {@code REVIEWER} / {@code MEMBER} / {@code WORKER}) and backwards-compatible
 * field passcode authentication across {@code /api/v1/**} routes when
 * {@code crowdos.auth.enabled=true}.
 */
public class FieldPasscodeFilter extends OncePerRequestFilter {

    public static final String ATTR_AUTH_USER = "crowdos.auth.user";
    public static final String ATTR_AUTH_USER_ID = "crowdos.auth.userId";
    public static final String ATTR_AUTH_ROLE = "crowdos.auth.role";
    public static final String ATTR_API_KEY_WORKSPACE_ID = "crowdos.apiKeyWorkspaceId";
    public static final String ATTR_API_KEY_ROLE = "crowdos.apiKeyRole";
    public static final String ATTR_API_KEY_ID = "crowdos.apiKeyId";
    public static final String HEADER_API_KEY = "X-CrowdOS-Api-Key";
    public static final String HEADER_WORKSPACE = "X-CrowdOS-Workspace";

    private static final String API_PREFIX = "/api/v1/";
    private static final String HEALTH_PATH = "/api/v1/system/health";
    private static final String QR_PATH = "/api/v1/system/qr.svg";
    private static final String NETWORK_INFO_PATH = "/api/v1/system/network-info";
    private static final String AUTH_STATUS_PATH = "/api/v1/auth/status";
    private static final String AUTH_BOOTSTRAP_PATH = "/api/v1/auth/bootstrap";
    private static final String AUTH_LOGIN_PATH = "/api/v1/auth/login";
    private static final String AUTH_REGISTER_WORKER_PATH = "/api/v1/auth/register-worker";
    private static final String AUTH_REGISTER_PATH = "/api/v1/auth/register";
    private static final String DEMO_SANDBOX_SESSION_PATH = "/api/v1/demo/sandbox-session";
    private static final String DEMO_SANDBOX_STATUS_PATH = "/api/v1/demo/sandbox-status";

    private final CrowdOSAuthProperties authProperties;
    private final ObjectMapper objectMapper;
    private final AuthService authService;
    private final WorkspaceAndApiKeyService workspaceAndApiKeyService;

    public FieldPasscodeFilter(CrowdOSAuthProperties authProperties, ObjectMapper objectMapper) {
        this(authProperties, objectMapper, null, null);
    }

    public FieldPasscodeFilter(
            CrowdOSAuthProperties authProperties,
            ObjectMapper objectMapper,
            AuthService authService) {
        this(authProperties, objectMapper, authService, null);
    }

    public FieldPasscodeFilter(
            CrowdOSAuthProperties authProperties,
            ObjectMapper objectMapper,
            AuthService authService,
            WorkspaceAndApiKeyService workspaceAndApiKeyService) {
        this.authProperties = authProperties != null ? authProperties : new CrowdOSAuthProperties();
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
        this.authService = authService;
        this.workspaceAndApiKeyService = workspaceAndApiKeyService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String method = request.getMethod() == null ? "GET" : request.getMethod().toUpperCase(Locale.ROOT);
        String path = resolveNormalizedPath(request);

        // 0. Inspect X-CrowdOS-Api-Key header on /api/v1/** (enforced even when crowdos.auth.enabled=false)
        String rawApiKey = extractApiKey(request);
        if (!"OPTIONS".equals(method) && path.startsWith(API_PREFIX) && rawApiKey != null && !rawApiKey.isEmpty()) {
            Optional<V16Models.AppApiKeyRecord> keyOpt = workspaceAndApiKeyService == null
                    ? Optional.empty()
                    : workspaceAndApiKeyService.authenticateApiKey(rawApiKey);
            if (!keyOpt.isPresent()) {
                writeErrorResponse(
                        response,
                        HttpServletResponse.SC_UNAUTHORIZED,
                        "Invalid or disabled API key",
                        "Invalid or disabled API key"
                );
                return;
            }
            V16Models.AppApiKeyRecord keyRecord = keyOpt.get();
            String apiKeyRole = keyRecord.getRole() == null ? "ADMIN" : keyRecord.getRole().trim().toUpperCase(Locale.ROOT);
            request.setAttribute(ATTR_API_KEY_WORKSPACE_ID, keyRecord.getWorkspaceId());
            request.setAttribute(ATTR_API_KEY_ROLE, apiKeyRole);
            request.setAttribute(ATTR_API_KEY_ID, keyRecord.getKeyId());
            attachAuthenticatedUser(request, syntheticApiKeyUser(keyRecord, apiKeyRole));

            if (!isPublicApiRoute(method, path) && !isApiKeyRoleAuthorized(apiKeyRole, method, path)) {
                writeErrorResponse(
                        response,
                        HttpServletResponse.SC_FORBIDDEN,
                        "Forbidden",
                        "API key role '" + apiKeyRole + "' is not permitted to access " + method + " " + path
                );
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }

        // Always attach verified JWT user if present (even when auth.enabled=false) so UI/audit knows caller
        String bearer = extractBearerToken(request);
        UserAccountView verifiedUser = null;
        if (authService != null && bearer != null && !bearer.isEmpty()) {
            Optional<UserAccountView> userOpt = authService.verifyToken(bearer);
            if (userOpt.isPresent()) {
                verifiedUser = userOpt.get();
                attachAuthenticatedUser(request, verifiedUser);
            }
        }

        if (!authProperties.isEnabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        if ("OPTIONS".equals(method)) {
            filterChain.doFilter(request, response);
            return;
        }

        if (!path.startsWith(API_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        if (isPublicApiRoute(method, path)) {
            filterChain.doFilter(request, response);
            return;
        }

        // 1. Check JWT RBAC user
        if (verifiedUser != null) {
            UserRole role = UserRole.fromString(verifiedUser.getRole(), UserRole.WORKER);
            if (isRoleAuthorized(role, method, path)) {
                filterChain.doFilter(request, response);
                return;
            }
            writeErrorResponse(
                    response,
                    HttpServletResponse.SC_FORBIDDEN,
                    "Forbidden",
                    "Role '" + role.name() + "' is not permitted to access " + method + " " + path
            );
            return;
        }

        // 2. Fallback to legacy field passcode (grants ADMIN access when configured & matching)
        String candidate = extractCandidatePasscode(request, authProperties);
        if (candidate != null && !candidate.isEmpty() && authProperties.matches(candidate)) {
            attachAuthenticatedUser(request, AuthService.syntheticPasscodeAdmin());
            filterChain.doFilter(request, response);
            return;
        }

        writeErrorResponse(
                response,
                HttpServletResponse.SC_UNAUTHORIZED,
                "Unauthorized",
                "Authentication required (provide Bearer JWT token or valid field passcode)"
        );
    }

    private static boolean isPublicApiRoute(String method, String path) {
        if ("GET".equals(method)) {
            if (HEALTH_PATH.equals(path)
                    || AUTH_STATUS_PATH.equals(path)
                    || QR_PATH.equals(path)
                    || NETWORK_INFO_PATH.equals(path)
                    || DEMO_SANDBOX_STATUS_PATH.equals(path)) {
                return true;
            }
        }
        if ("POST".equals(method)) {
            return AUTH_BOOTSTRAP_PATH.equals(path)
                    || AUTH_LOGIN_PATH.equals(path)
                    || AUTH_REGISTER_WORKER_PATH.equals(path)
                    || AUTH_REGISTER_PATH.equals(path)
                    || DEMO_SANDBOX_SESSION_PATH.equals(path);
        }
        return false;
    }

    private static boolean isRoleAuthorized(UserRole role, String method, String path) {
        if (role == UserRole.ADMIN) {
            return true;
        }
        if ("GET".equals(method) && "/api/v1/auth/me".equals(path)) {
            return true;
        }
        // Admin-only routes blocked upfront for all non-ADMIN roles
        if (path.startsWith("/api/v1/auth/users")
                || path.startsWith("/api/v1/auth/settings")
                || path.startsWith("/api/v1/audit-logs")
                || path.startsWith("/api/v1/payout-batches")
                || path.endsWith("/export/payout.csv")) {
            return false;
        }
        if ("DELETE".equals(method) && path.startsWith("/api/v1/participants/")) {
            return false;
        }
        if ("DELETE".equals(method) && path.startsWith("/api/v1/tasks/") && path.endsWith("/purge")) {
            return false;
        }
        if ("POST".equals(method) && path.startsWith("/api/v1/withdrawals/") && path.endsWith("/reject")) {
            return false;
        }

        if (role == UserRole.REVIEWER) {
            if ("GET".equals(method)) {
                return true;
            }
            if ("POST".equals(method)) {
                return (path.startsWith("/api/v1/tasks/")
                        && (path.endsWith("/review")
                        || path.endsWith("/ai-review")
                        || (path.contains("/submissions/") && path.endsWith("/appeal/resolve"))))
                        || path.equals("/api/v1/reviews/batch")
                        || path.equals("/api/v1/agent/chat")
                        || path.equals("/api/v1/agent/reset");
            }
            if ("PUT".equals(method)) {
                return path.startsWith("/api/v1/tasks/")
                        && path.contains("/submissions/")
                        && path.endsWith("/annotations");
            }
            return false;
        }

        if (role == UserRole.MEMBER) {
            if ("GET".equals(method)) {
                return path.equals("/api/v1/tasks")
                        || path.equals("/api/v1/tasks/open")
                        || path.equals("/api/v1/tasks/trash")
                        || (path.startsWith("/api/v1/tasks/") && !path.contains("/export"))
                        || path.startsWith("/api/v1/bundles")
                        || path.startsWith("/api/v1/task-groups")
                        || path.startsWith("/api/v1/form-templates")
                        || path.startsWith("/api/v1/participants")
                        || path.startsWith("/api/v1/media")
                        || path.equals("/api/v1/workspaces")
                        || path.equals("/api/v1/events/stream")
                        || path.equals("/api/v1/system/snapshot")
                        || path.equals("/api/v1/agent/status")
                        || path.startsWith("/api/v1/algorithms")
                        || path.equals("/api/v1/withdrawals")
                        || path.equals("/api/v1/payout-gateways");
            }
            if ("POST".equals(method)) {
                return path.equals("/api/v1/tasks")
                        || path.equals("/api/v1/tasks/dispatch")
                        || path.equals("/api/v1/tasks/batch")
                        || path.equals("/api/v1/dispatch")
                        || (path.startsWith("/api/v1/tasks/")
                        && (path.endsWith("/claim")
                        || path.endsWith("/respond")
                        || path.endsWith("/submissions")
                        || path.endsWith("/review")
                        || path.endsWith("/ai-review")
                        || path.endsWith("/assign-manual")
                        || path.endsWith("/evaluate")
                        || path.endsWith("/settle")
                        || path.endsWith("/close")
                        || path.endsWith("/restore")
                        || (path.contains("/submissions/") && path.endsWith("/appeal"))
                        || (path.contains("/submissions/") && path.endsWith("/appeal/resolve"))))
                        || (path.startsWith("/api/v1/bundles/") && path.endsWith("/claim"))
                        || path.equals("/api/v1/participants")
                        || (path.startsWith("/api/v1/participants/") && path.endsWith("/trajectory"))
                        || path.equals("/api/v1/media/upload")
                        || path.equals("/api/v1/withdrawals")
                        || path.equals("/api/v1/agent/chat")
                        || path.equals("/api/v1/agent/reset");
            }
            if ("PUT".equals(method)) {
                return path.startsWith("/api/v1/tasks/")
                        || path.startsWith("/api/v1/participants/");
            }
            if ("DELETE".equals(method)) {
                // Soft-delete own task allowed (ownership checked in service guard); /purge blocked above
                return path.startsWith("/api/v1/tasks/") && !path.endsWith("/purge");
            }
            return false;
        }

        // WORKER role: read open/assigned tasks, bundles, task groups, templates, own media/wallet/withdrawals;
        // claim/respond/submit/appeal/upload/trajectory/withdraw
        if ("GET".equals(method)) {
            return path.equals("/api/v1/tasks")
                    || path.equals("/api/v1/tasks/open")
                    || (path.startsWith("/api/v1/tasks/")
                    && !path.equals("/api/v1/tasks/trash")
                    && !path.contains("/export"))
                    || path.startsWith("/api/v1/bundles")
                    || path.startsWith("/api/v1/task-groups")
                    || path.startsWith("/api/v1/form-templates")
                    || path.startsWith("/api/v1/participants")
                    || path.startsWith("/api/v1/media")
                    || path.equals("/api/v1/workspaces")
                    || path.equals("/api/v1/events/stream")
                    || path.equals("/api/v1/system/snapshot")
                    || path.equals("/api/v1/agent/status")
                    || path.equals("/api/v1/withdrawals")
                    || path.equals("/api/v1/payout-gateways");
        }
        if ("POST".equals(method)) {
            return (path.startsWith("/api/v1/tasks/")
                    && (path.endsWith("/claim")
                    || path.endsWith("/respond")
                    || path.endsWith("/submissions")
                    || (path.contains("/submissions/") && path.endsWith("/appeal"))))
                    || (path.startsWith("/api/v1/bundles/") && path.endsWith("/claim"))
                    || path.equals("/api/v1/participants")
                    || (path.startsWith("/api/v1/participants/") && path.endsWith("/trajectory"))
                    || path.equals("/api/v1/media/upload")
                    || path.equals("/api/v1/withdrawals")
                    || path.equals("/api/v1/agent/chat")
                    || path.equals("/api/v1/agent/reset");
        }
        if ("PUT".equals(method)) {
            return path.startsWith("/api/v1/participants/");
        }
        return false;
    }

    private static boolean isApiKeyRoleAuthorized(String role, String method, String path) {
        if ("ADMIN".equals(role)) {
            return true;
        }
        if ("OPERATOR".equals(role)) {
            return !path.startsWith("/api/v1/auth/users")
                    && !path.startsWith("/api/v1/auth/settings")
                    && !path.startsWith("/api/v1/audit-logs");
        }
        if ("READONLY".equals(role)) {
            return "GET".equals(method)
                    && !path.startsWith("/api/v1/auth/users")
                    && !path.startsWith("/api/v1/auth/settings")
                    && !path.startsWith("/api/v1/audit-logs");
        }
        if ("REVIEWER".equals(role)) {
            return isRoleAuthorized(UserRole.REVIEWER, method, path);
        }
        if ("MEMBER".equals(role)) {
            return isRoleAuthorized(UserRole.MEMBER, method, path);
        }
        return isRoleAuthorized(UserRole.WORKER, method, path);
    }

    private static void attachAuthenticatedUser(HttpServletRequest request, UserAccountView user) {
        if (request == null || user == null) {
            return;
        }
        request.setAttribute(ATTR_AUTH_USER, user);
        if (user.getUserId() != null) {
            request.setAttribute(ATTR_AUTH_USER_ID, user.getUserId());
        }
        if (user.getRole() != null) {
            request.setAttribute(ATTR_AUTH_ROLE, user.getRole());
        }
    }

    /**
     * Returns the authenticated {@link UserAccountView} attached to the request by this filter,
     * or {@code null} when unauthenticated.
     */
    public static UserAccountView getAuthenticatedUser(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        Object attr = request.getAttribute(ATTR_AUTH_USER);
        return (attr instanceof UserAccountView) ? (UserAccountView) attr : null;
    }

    /**
     * Returns the authenticated user's {@code userId}, or {@code null} when unauthenticated.
     */
    public static String getAuthenticatedUserId(HttpServletRequest request) {
        UserAccountView user = getAuthenticatedUser(request);
        if (user != null && user.getUserId() != null && !user.getUserId().trim().isEmpty()) {
            return user.getUserId().trim();
        }
        if (request != null) {
            Object attr = request.getAttribute(ATTR_AUTH_USER_ID);
            if (attr instanceof String && !((String) attr).trim().isEmpty()) {
                return ((String) attr).trim();
            }
        }
        return null;
    }

    /**
     * Returns the authenticated user's {@link UserRole}, or {@code null} when unauthenticated.
     */
    public static UserRole getAuthenticatedRole(HttpServletRequest request) {
        UserAccountView user = getAuthenticatedUser(request);
        if (user != null && user.getRole() != null && !user.getRole().trim().isEmpty()) {
            return UserRole.fromString(user.getRole(), null);
        }
        if (request != null) {
            Object attr = request.getAttribute(ATTR_AUTH_ROLE);
            if (attr instanceof String && !((String) attr).trim().isEmpty()) {
                return UserRole.fromString((String) attr, null);
            }
        }
        return null;
    }

    /**
     * Resolves a sanitized best-effort client IP address from {@code X-Forwarded-For} or
     * {@link HttpServletRequest#getRemoteAddr()}.
     */
    public static String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        String raw = (forwarded != null && !forwarded.trim().isEmpty())
                ? forwarded.split(",")[0].trim()
                : request.getRemoteAddr();
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        String clean = raw.replace('\r', ' ').replace('\n', ' ').trim();
        return clean.length() <= 64 ? clean : clean.substring(0, 64);
    }

    private static UserAccountView syntheticApiKeyUser(V16Models.AppApiKeyRecord keyRecord, String apiKeyRole) {
        UserAccountView view = new UserAccountView();
        view.setUserId("apikey-" + keyRecord.getKeyId());
        view.setUsername(keyRecord.getKeyPrefix() != null ? keyRecord.getKeyPrefix() : keyRecord.getKeyId());
        view.setDisplayName(keyRecord.getName() != null ? keyRecord.getName() : "API Key");
        view.setRole(apiKeyRole);
        view.setEnabled(true);
        return view;
    }

    public static String extractApiKey(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String headerVal = request.getHeader(HEADER_API_KEY);
        return (headerVal == null || headerVal.trim().isEmpty()) ? null : headerVal.trim();
    }

    public static String extractCandidatePasscode(HttpServletRequest request, CrowdOSAuthProperties properties) {
        if (request == null || properties == null) {
            return null;
        }
        String candidate = request.getHeader(properties.getHeaderName());
        if (candidate == null || candidate.trim().isEmpty()) {
            candidate = request.getParameter(properties.getQueryParamName());
        }
        return candidate == null ? null : candidate.trim();
    }

    public static String extractBearerToken(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.regionMatches(true, 0, "Bearer ", 0, 7)) {
            String trimmed = authHeader.substring(7).trim();
            if (!trimmed.isEmpty()) {
                return trimmed;
            }
        }
        String queryToken = request.getParameter("token");
        if (queryToken != null && !queryToken.trim().isEmpty()) {
            return queryToken.trim();
        }
        return null;
    }

    private static String resolveNormalizedPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) {
            return "";
        }
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            uri = uri.substring(contextPath.length());
        }
        return uri;
    }

    private void writeErrorResponse(
            HttpServletResponse response, int status, String error, String message) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Access-Control-Allow-Origin", "*");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Long.valueOf(System.currentTimeMillis()));
        body.put("status", Integer.valueOf(status));
        body.put("error", error);
        body.put("message", message);

        byte[] payload = objectMapper.writeValueAsBytes(body);
        response.setContentLength(payload.length);
        response.getOutputStream().write(payload);
        response.getOutputStream().flush();
    }
}
