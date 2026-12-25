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

import java.util.ArrayList;
import java.util.List;

/**
 * Auth request/response DTOs for RBAC bootstrap, login, worker self-registration, and admin user management.
 */
public final class AuthModels {

    private AuthModels() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BootstrapRequest {
        private String username;
        private String password;
        private String displayName;

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getDisplayName() {
            return displayName;
        }

        public void setDisplayName(String displayName) {
            this.displayName = displayName;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class LoginRequest {
        private String username;
        private String password;

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class LoginResponse {
        private String token;
        private long expiresAt;
        private UserAccountView user;

        public String getToken() {
            return token;
        }

        public void setToken(String token) {
            this.token = token;
        }

        public long getExpiresAt() {
            return expiresAt;
        }

        public void setExpiresAt(long expiresAt) {
            this.expiresAt = expiresAt;
        }

        public UserAccountView getUser() {
            return user;
        }

        public void setUser(UserAccountView user) {
            this.user = user;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class WorkerRegisterRequest {
        private String username;
        private String password;
        private String displayName;
        private String inviteCode;
        private String role;
        private List<String> skills = new ArrayList<>();
        private Double latitude;
        private Double longitude;

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getDisplayName() {
            return displayName;
        }

        public void setDisplayName(String displayName) {
            this.displayName = displayName;
        }

        public String getInviteCode() {
            return inviteCode;
        }

        public void setInviteCode(String inviteCode) {
            this.inviteCode = inviteCode;
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = role;
        }

        public List<String> getSkills() {
            return skills;
        }

        public void setSkills(List<String> skills) {
            this.skills = skills == null ? new ArrayList<>() : new ArrayList<>(skills);
        }

        public Double getLatitude() {
            return latitude;
        }

        public void setLatitude(Double latitude) {
            this.latitude = latitude;
        }

        public Double getLongitude() {
            return longitude;
        }

        public void setLongitude(Double longitude) {
            this.longitude = longitude;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CreateUserRequest {
        private String username;
        private String password;
        private String displayName;
        private String role = UserRole.REVIEWER.name();
        private String boundParticipantId;

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public String getDisplayName() {
            return displayName;
        }

        public void setDisplayName(String displayName) {
            this.displayName = displayName;
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = role;
        }

        public String getBoundParticipantId() {
            return boundParticipantId;
        }

        public void setBoundParticipantId(String boundParticipantId) {
            this.boundParticipantId = boundParticipantId;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class UpdateUserRequest {
        private String displayName;
        private String role;
        private Boolean enabled;
        private String newPassword;

        public String getDisplayName() {
            return displayName;
        }

        public void setDisplayName(String displayName) {
            this.displayName = displayName;
        }

        public String getRole() {
            return role;
        }

        public void setRole(String role) {
            this.role = role;
        }

        public Boolean getEnabled() {
            return enabled;
        }

        public void setEnabled(Boolean enabled) {
            this.enabled = enabled;
        }

        public String getNewPassword() {
            return newPassword;
        }

        public void setNewPassword(String newPassword) {
            this.newPassword = newPassword;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AuthSettingsRequest {
        private Boolean enabled;
        private String workerInviteCode;
        private Boolean allowMemberSelfPublish;

        public AuthSettingsRequest() {
        }

        public AuthSettingsRequest(Boolean enabled, String workerInviteCode) {
            this.enabled = enabled;
            this.workerInviteCode = workerInviteCode;
        }

        public AuthSettingsRequest(Boolean enabled, String workerInviteCode, Boolean allowMemberSelfPublish) {
            this.enabled = enabled;
            this.workerInviteCode = workerInviteCode;
            this.allowMemberSelfPublish = allowMemberSelfPublish;
        }

        public Boolean getEnabled() {
            return enabled;
        }

        public void setEnabled(Boolean enabled) {
            this.enabled = enabled;
        }

        public String getWorkerInviteCode() {
            return workerInviteCode;
        }

        public void setWorkerInviteCode(String workerInviteCode) {
            this.workerInviteCode = workerInviteCode;
        }

        public Boolean getAllowMemberSelfPublish() {
            return allowMemberSelfPublish;
        }

        public void setAllowMemberSelfPublish(Boolean allowMemberSelfPublish) {
            this.allowMemberSelfPublish = allowMemberSelfPublish;
        }
    }
}
