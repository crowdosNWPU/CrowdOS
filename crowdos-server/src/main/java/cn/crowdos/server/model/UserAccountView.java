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
 * Public user account view exposed by auth and admin user-management APIs (never includes password hashes).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UserAccountView {

    private String userId;
    private String username;
    private String displayName;
    private String role;
    private String boundParticipantId;
    private boolean enabled = true;
    private long createdAt;
    private Long lastLoginAt;

    public UserAccountView() {
    }

    public UserAccountView(UserAccountView other) {
        if (other != null) {
            this.userId = other.userId;
            this.username = other.username;
            this.displayName = other.displayName;
            this.role = other.role;
            this.boundParticipantId = other.boundParticipantId;
            this.enabled = other.enabled;
            this.createdAt = other.createdAt;
            this.lastLoginAt = other.lastLoginAt;
        }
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
