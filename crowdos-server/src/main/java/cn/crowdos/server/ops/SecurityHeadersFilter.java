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
package cn.crowdos.server.ops;

import cn.crowdos.server.config.CrowdOSOpsProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Servlet filter applying baseline HTTP security hardening response headers across all
 * CrowdOS UI, API, and Actuator routes when {@code crowdos.ops.security-headers-enabled=true}.
 */
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class SecurityHeadersFilter extends OncePerRequestFilter implements Ordered {

    public static final String HEADER_CONTENT_TYPE_OPTIONS = "X-Content-Type-Options";
    public static final String HEADER_FRAME_OPTIONS = "X-Frame-Options";
    public static final String HEADER_REFERRER_POLICY = "Referrer-Policy";
    public static final String HEADER_PERMISSIONS_POLICY = "Permissions-Policy";

    public static final String VALUE_CONTENT_TYPE_OPTIONS = "nosniff";
    public static final String VALUE_FRAME_OPTIONS = "SAMEORIGIN";
    public static final String VALUE_REFERRER_POLICY = "strict-origin-when-cross-origin";
    public static final String VALUE_PERMISSIONS_POLICY = "camera=(self), geolocation=(self), microphone=(self)";

    private final CrowdOSOpsProperties opsProperties;

    public SecurityHeadersFilter(CrowdOSOpsProperties opsProperties) {
        this.opsProperties = opsProperties != null ? opsProperties : new CrowdOSOpsProperties();
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (opsProperties.isSecurityHeadersEnabled()) {
            response.setHeader(HEADER_CONTENT_TYPE_OPTIONS, VALUE_CONTENT_TYPE_OPTIONS);
            response.setHeader(HEADER_FRAME_OPTIONS, VALUE_FRAME_OPTIONS);
            response.setHeader(HEADER_REFERRER_POLICY, VALUE_REFERRER_POLICY);
            response.setHeader(HEADER_PERMISSIONS_POLICY, VALUE_PERMISSIONS_POLICY);
        }
        filterChain.doFilter(request, response);
    }
}
