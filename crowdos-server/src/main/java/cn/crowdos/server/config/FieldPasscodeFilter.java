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

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Optional HTTP servlet filter enforcing campus field-deployment passcode authentication
 * across {@code /api/v1/**} routes when {@code crowdos.auth.enabled=true}.
 *
 * <p>Always permits {@code OPTIONS} CORS preflight requests, static UI paths outside
 * {@code /api/v1/}, {@code GET /api/v1/system/health}, and {@code GET /api/v1/auth/status}.
 * Accepts credentials from the configured header ({@code X-CrowdOS-Passcode}) or query
 * parameter ({@code passcode}) so browser {@code fetch()}, SSE {@code EventSource}, and
 * {@code <img>} media tags authenticate seamlessly.</p>
 */
public class FieldPasscodeFilter extends OncePerRequestFilter {

    private static final String API_PREFIX = "/api/v1/";
    private static final String HEALTH_PATH = "/api/v1/system/health";
    private static final String AUTH_STATUS_PATH = "/api/v1/auth/status";

    private final CrowdOSAuthProperties authProperties;
    private final ObjectMapper objectMapper;

    public FieldPasscodeFilter(CrowdOSAuthProperties authProperties, ObjectMapper objectMapper) {
        this.authProperties = authProperties != null ? authProperties : new CrowdOSAuthProperties();
        this.objectMapper = objectMapper != null ? objectMapper : new ObjectMapper();
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!authProperties.isEnabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        String method = request.getMethod();
        if ("OPTIONS".equalsIgnoreCase(method)) {
            filterChain.doFilter(request, response);
            return;
        }

        String path = resolveNormalizedPath(request);
        if (!path.startsWith(API_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }

        if ("GET".equalsIgnoreCase(method) && (HEALTH_PATH.equals(path) || AUTH_STATUS_PATH.equals(path))) {
            filterChain.doFilter(request, response);
            return;
        }

        String candidate = extractCandidatePasscode(request, authProperties);
        if (authProperties.matches(candidate)) {
            filterChain.doFilter(request, response);
            return;
        }

        writeUnauthorizedResponse(response);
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

    private void writeUnauthorizedResponse(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader("Access-Control-Allow-Origin", "*");

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Long.valueOf(System.currentTimeMillis()));
        body.put("status", Integer.valueOf(HttpServletResponse.SC_UNAUTHORIZED));
        body.put("error", "Unauthorized");
        body.put("message", "Field passcode required or invalid");

        byte[] payload = objectMapper.writeValueAsBytes(body);
        response.setContentLength(payload.length);
        response.getOutputStream().write(payload);
        response.getOutputStream().flush();
    }
}
