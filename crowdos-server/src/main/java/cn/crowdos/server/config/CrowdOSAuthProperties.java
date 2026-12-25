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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Optional field-deployment passcode authentication properties bound from {@code crowdos.auth.*}.
 *
 * <p>Disabled by default ({@code crowdos.auth.enabled=false}) so local demos remain zero-friction.
 * When enabled with a blank {@code passcode}, a 6-character uppercase alphanumeric passcode is
 * generated once per instance and cached for the lifetime of the server.</p>
 */
@ConfigurationProperties(prefix = "crowdos.auth")
public class CrowdOSAuthProperties {

    public static final String DEFAULT_HEADER_NAME = "X-CrowdOS-Passcode";
    public static final String DEFAULT_QUERY_PARAM_NAME = "passcode";

    private static final String PASSCODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int GENERATED_PASSCODE_LENGTH = 6;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private boolean enabled = false;
    private String passcode = "";
    private String headerName = DEFAULT_HEADER_NAME;
    private String queryParamName = DEFAULT_QUERY_PARAM_NAME;
    private String jwtSecret = "";
    private int tokenTtlHours = 168;
    private String adminUsername = "";
    private String adminPassword = "";
    private String workerInviteCode = "";
    private boolean allowMemberSelfPublish = false;

    private volatile String generatedPasscode;
    private volatile String generatedJwtSecret;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getPasscode() {
        return passcode;
    }

    public void setPasscode(String passcode) {
        this.passcode = passcode == null ? "" : passcode;
    }

    public String getHeaderName() {
        return (headerName == null || headerName.trim().isEmpty())
                ? DEFAULT_HEADER_NAME
                : headerName.trim();
    }

    public void setHeaderName(String headerName) {
        this.headerName = (headerName == null || headerName.trim().isEmpty())
                ? DEFAULT_HEADER_NAME
                : headerName.trim();
    }

    public String getQueryParamName() {
        return (queryParamName == null || queryParamName.trim().isEmpty())
                ? DEFAULT_QUERY_PARAM_NAME
                : queryParamName.trim();
    }

    public void setQueryParamName(String queryParamName) {
        this.queryParamName = (queryParamName == null || queryParamName.trim().isEmpty())
                ? DEFAULT_QUERY_PARAM_NAME
                : queryParamName.trim();
    }

    public String getJwtSecret() {
        return jwtSecret;
    }

    public void setJwtSecret(String jwtSecret) {
        this.jwtSecret = jwtSecret == null ? "" : jwtSecret;
    }

    public int getTokenTtlHours() {
        return tokenTtlHours <= 0 ? 168 : tokenTtlHours;
    }

    public void setTokenTtlHours(int tokenTtlHours) {
        this.tokenTtlHours = tokenTtlHours <= 0 ? 168 : tokenTtlHours;
    }

    public String getAdminUsername() {
        return adminUsername;
    }

    public void setAdminUsername(String adminUsername) {
        this.adminUsername = adminUsername == null ? "" : adminUsername.trim();
    }

    public String getAdminPassword() {
        return adminPassword;
    }

    public void setAdminPassword(String adminPassword) {
        this.adminPassword = adminPassword == null ? "" : adminPassword;
    }

    public String getWorkerInviteCode() {
        return workerInviteCode;
    }

    public void setWorkerInviteCode(String workerInviteCode) {
        this.workerInviteCode = workerInviteCode == null ? "" : workerInviteCode.trim();
    }

    public boolean isAllowMemberSelfPublish() {
        return allowMemberSelfPublish;
    }

    public void setAllowMemberSelfPublish(boolean allowMemberSelfPublish) {
        this.allowMemberSelfPublish = allowMemberSelfPublish;
    }

    /**
     * Resolves the HMAC-SHA256 signing secret for RBAC JWT tokens.
     *
     * @return non-blank secret string
     */
    public String resolveEffectiveJwtSecret() {
        if (jwtSecret != null && !jwtSecret.trim().isEmpty()) {
            return jwtSecret.trim();
        }
        String cached = generatedJwtSecret;
        if (cached == null) {
            synchronized (this) {
                cached = generatedJwtSecret;
                if (cached == null) {
                    byte[] raw = new byte[32];
                    SECURE_RANDOM.nextBytes(raw);
                    cached = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
                    generatedJwtSecret = cached;
                }
            }
        }
        return cached;
    }

    /**
     * Returns {@code true} when authentication is enabled and no explicit passcode was configured,
     * meaning an ephemeral 6-character uppercase alphanumeric passcode is auto-generated on demand.
     *
     * @return {@code true} if an auto-generated passcode is active
     */
    public boolean isPasscodeAutoGenerated() {
        return enabled && (passcode == null || passcode.trim().isEmpty());
    }

    /**
     * Resolves the effective passcode.
     *
     * <p>If an explicit non-blank passcode is configured, returns its trimmed value.
     * Otherwise, if authentication is enabled, generates and caches a 6-character uppercase
     * alphanumeric passcode once per instance. When authentication is disabled and no passcode is
     * configured, returns an empty string.</p>
     *
     * @return effective passcode or empty string when disabled and unset
     */
    public String resolveEffectivePasscode() {
        if (passcode != null && !passcode.trim().isEmpty()) {
            return passcode.trim();
        }
        if (!enabled) {
            return "";
        }
        String cached = generatedPasscode;
        if (cached == null) {
            synchronized (this) {
                cached = generatedPasscode;
                if (cached == null) {
                    cached = generateRandomPasscode();
                    generatedPasscode = cached;
                }
            }
        }
        return cached;
    }

    /**
     * Checks whether the provided candidate matches the effective passcode using constant-time
     * {@link MessageDigest#isEqual(byte[], byte[])}. Always returns {@code true} when
     * authentication is disabled.
     *
     * @param candidate caller-supplied passcode (may be {@code null})
     * @return {@code true} if authentication is disabled or {@code candidate} matches
     */
    public boolean matches(String candidate) {
        if (!enabled) {
            return true;
        }
        if (candidate == null || candidate.isEmpty()) {
            return false;
        }
        String effective = resolveEffectivePasscode();
        if (effective.isEmpty()) {
            return false;
        }
        byte[] expectedBytes = effective.getBytes(StandardCharsets.UTF_8);
        byte[] candidateBytes = candidate.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, candidateBytes);
    }

    private static String generateRandomPasscode() {
        StringBuilder sb = new StringBuilder(GENERATED_PASSCODE_LENGTH);
        for (int i = 0; i < GENERATED_PASSCODE_LENGTH; i++) {
            int idx = SECURE_RANDOM.nextInt(PASSCODE_ALPHABET.length());
            sb.append(PASSCODE_ALPHABET.charAt(idx));
        }
        return sb.toString();
    }
}
