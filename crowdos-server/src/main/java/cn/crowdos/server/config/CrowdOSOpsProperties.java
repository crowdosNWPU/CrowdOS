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

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Externalized production operations, resilience, and security hardening properties
 * ({@code crowdos.ops.*}).
 *
 * <p>Configures per-client token-bucket rate limiting quotas, HTTP security response headers,
 * and HikariCP connection pool sizing for external PostgreSQL deployments.</p>
 */
@ConfigurationProperties(prefix = "crowdos.ops")
public class CrowdOSOpsProperties {

    private boolean rateLimitEnabled = true;
    private int apiRequestsPerMinute = 600;
    private int authRequestsPerMinute = 60;
    private int uploadRequestsPerMinute = 120;
    private boolean securityHeadersEnabled = true;
    private int dbPoolMaxSize = 10;
    private int dbPoolMinIdle = 2;
    private long dbPoolConnectionTimeoutMs = 10_000L;

    public boolean isRateLimitEnabled() {
        return rateLimitEnabled;
    }

    public void setRateLimitEnabled(boolean rateLimitEnabled) {
        this.rateLimitEnabled = rateLimitEnabled;
    }

    public int getApiRequestsPerMinute() {
        return apiRequestsPerMinute;
    }

    public void setApiRequestsPerMinute(int apiRequestsPerMinute) {
        this.apiRequestsPerMinute = apiRequestsPerMinute > 0 ? apiRequestsPerMinute : 600;
    }

    public int getAuthRequestsPerMinute() {
        return authRequestsPerMinute;
    }

    public void setAuthRequestsPerMinute(int authRequestsPerMinute) {
        this.authRequestsPerMinute = authRequestsPerMinute > 0 ? authRequestsPerMinute : 60;
    }

    public int getUploadRequestsPerMinute() {
        return uploadRequestsPerMinute;
    }

    public void setUploadRequestsPerMinute(int uploadRequestsPerMinute) {
        this.uploadRequestsPerMinute = uploadRequestsPerMinute > 0 ? uploadRequestsPerMinute : 120;
    }

    public boolean isSecurityHeadersEnabled() {
        return securityHeadersEnabled;
    }

    public void setSecurityHeadersEnabled(boolean securityHeadersEnabled) {
        this.securityHeadersEnabled = securityHeadersEnabled;
    }

    public int getDbPoolMaxSize() {
        return dbPoolMaxSize;
    }

    public void setDbPoolMaxSize(int dbPoolMaxSize) {
        this.dbPoolMaxSize = dbPoolMaxSize > 0 ? dbPoolMaxSize : 10;
    }

    public int getDbPoolMinIdle() {
        return dbPoolMinIdle;
    }

    public void setDbPoolMinIdle(int dbPoolMinIdle) {
        this.dbPoolMinIdle = Math.max(0, dbPoolMinIdle);
    }

    public long getDbPoolConnectionTimeoutMs() {
        return dbPoolConnectionTimeoutMs;
    }

    public void setDbPoolConnectionTimeoutMs(long dbPoolConnectionTimeoutMs) {
        this.dbPoolConnectionTimeoutMs = dbPoolConnectionTimeoutMs > 0L ? dbPoolConnectionTimeoutMs : 10_000L;
    }
}
