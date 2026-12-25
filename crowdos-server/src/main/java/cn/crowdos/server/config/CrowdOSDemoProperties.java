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
 * Optional public demo Auto-Sandbox and settings-lock properties bound from {@code crowdos.demo.*}.
 *
 * <p>All flags default to {@code false} so normal multi-user campus or production deployments are
 * completely unaffected unless explicitly enabled for a public live demo site.</p>
 */
@ConfigurationProperties(prefix = "crowdos.demo")
public class CrowdOSDemoProperties {

    public static final int DEFAULT_SANDBOX_TTL_HOURS = 24;
    public static final int MAX_SANDBOX_TTL_HOURS = 24 * 30;

    private boolean autoSandbox = false;
    private int sandboxTtlHours = DEFAULT_SANDBOX_TTL_HOURS;
    private boolean lockAuthSettings = false;

    public boolean isAutoSandbox() {
        return autoSandbox;
    }

    public void setAutoSandbox(boolean autoSandbox) {
        this.autoSandbox = autoSandbox;
    }

    public int getSandboxTtlHours() {
        if (sandboxTtlHours <= 0) {
            return DEFAULT_SANDBOX_TTL_HOURS;
        }
        return Math.min(sandboxTtlHours, MAX_SANDBOX_TTL_HOURS);
    }

    public void setSandboxTtlHours(int sandboxTtlHours) {
        if (sandboxTtlHours <= 0) {
            this.sandboxTtlHours = DEFAULT_SANDBOX_TTL_HOURS;
        } else {
            this.sandboxTtlHours = Math.min(sandboxTtlHours, MAX_SANDBOX_TTL_HOURS);
        }
    }

    public boolean isLockAuthSettings() {
        return lockAuthSettings;
    }

    public void setLockAuthSettings(boolean lockAuthSettings) {
        this.lockAuthSettings = lockAuthSettings;
    }
}
