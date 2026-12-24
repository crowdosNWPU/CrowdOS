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

/**
 * Internal persistence record for {@code crowdos_users} containing salted PBKDF2 password hashes.
 */
public class UserAccountRecord {

    private String userId;
    private String username;
    private String displayName;
    private String role;
    private String passwordHash;
    private String passwordSalt;
    private String boundParticipantId;
    private boolean enabled = true;
    private long createdAt;
    private Long lastLoginAt;

    public UserAccountRecord() {
    }

    public UserAccountView toView() {
        UserAccountView view = new UserAccountView();
        view.setUserId(userId);
        view.setUsername(username);
        view.setDisplayName(displayName);
        view.setRole(role);
        view.setBoundParticipantId(boundParticipantId);
        view.setEnabled(enabled);
        view.setCreatedAt(createdAt);
        view.setLastLoginAt(lastLoginAt);
        return view;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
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

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getPasswordSalt() {
        return passwordSalt;
    }

    public void setPasswordSalt(String passwordSalt) {
        this.passwordSalt = passwordSalt;
    }

    public String getBoundParticipantId() {
        return boundParticipantId;
    }

    public void setBoundParticipantId(String boundParticipantId) {
        this.boundParticipantId = boundParticipantId;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public Long getLastLoginAt() {
        return lastLoginAt;
    }

    public void setLastLoginAt(Long lastLoginAt) {
        this.lastLoginAt = lastLoginAt;
    }
}
