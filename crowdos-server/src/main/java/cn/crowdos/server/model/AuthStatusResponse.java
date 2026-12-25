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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Response DTO returned by {@code GET /api/v1/auth/status} indicating whether field passcode
 * protection is active and whether the current request is authenticated.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AuthStatusResponse {

    private boolean enabled;
    private boolean authenticated;
    private String headerName = "X-CrowdOS-Passcode";
    private String queryParamName = "passcode";
    private boolean needsBootstrap;
    private String authMode = "DISABLED";
    private boolean registrationOpen = true;
    private boolean allowMemberSelfPublish;
    private boolean lockAuthSettings;
    private boolean autoSandbox;
    private UserAccountView user;

    public AuthStatusResponse() {
    }

    public AuthStatusResponse(
            boolean enabled,
            boolean authenticated,
            String headerName,
            String queryParamName) {
        this.enabled = enabled;
        this.authenticated = authenticated;
        this.headerName = headerName;
        this.queryParamName = queryParamName;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isAuthenticated() {
        return authenticated;
    }

    public void setAuthenticated(boolean authenticated) {
        this.authenticated = authenticated;
    }

    public String getHeaderName() {
        return headerName;
    }

    public void setHeaderName(String headerName) {
        this.headerName = headerName;
    }

    public String getQueryParamName() {
        return queryParamName;
    }

    public void setQueryParamName(String queryParamName) {
        this.queryParamName = queryParamName;
    }

    public boolean isNeedsBootstrap() {
        return needsBootstrap;
    }

    public void setNeedsBootstrap(boolean needsBootstrap) {
        this.needsBootstrap = needsBootstrap;
    }

    public String getAuthMode() {
        return authMode;
    }

    public void setAuthMode(String authMode) {
        this.authMode = authMode;
    }

    public boolean isRegistrationOpen() {
        return registrationOpen;
    }

    public void setRegistrationOpen(boolean registrationOpen) {
        this.registrationOpen = registrationOpen;
    }

    public boolean isAllowMemberSelfPublish() {
        return allowMemberSelfPublish;
    }

    public void setAllowMemberSelfPublish(boolean allowMemberSelfPublish) {
        this.allowMemberSelfPublish = allowMemberSelfPublish;
    }

    public boolean isLockAuthSettings() {
        return lockAuthSettings;
    }

    public void setLockAuthSettings(boolean lockAuthSettings) {
        this.lockAuthSettings = lockAuthSettings;
    }

    public boolean isAutoSandbox() {
        return autoSandbox;
    }

    public void setAutoSandbox(boolean autoSandbox) {
        this.autoSandbox = autoSandbox;
    }

    public UserAccountView getUser() {
        return user;
    }

    public void setUser(UserAccountView user) {
        this.user = user;
    }
}
