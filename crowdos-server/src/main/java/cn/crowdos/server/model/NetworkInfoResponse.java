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
 * Response DTO returned by {@code GET /api/v1/system/network-info} describing server protocol,
 * port, auth status, and detected LAN IPv4 addresses for offline QR code generation.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class NetworkInfoResponse {

    private String scheme = "http";
    private int port;
    private boolean httpsEnabled;
    private boolean authEnabled;
    private String primaryIp;
    private List<LanAddressInfo> lanAddresses = new ArrayList<>();
    private String recommendedWorkerUrl;
    private String recommendedConsoleUrl;
    private String localhostWorkerUrl;

    public NetworkInfoResponse() {
    }

    public String getScheme() {
        return scheme;
    }

    public void setScheme(String scheme) {
        this.scheme = scheme;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public boolean isHttpsEnabled() {
        return httpsEnabled;
    }

    public void setHttpsEnabled(boolean httpsEnabled) {
        this.httpsEnabled = httpsEnabled;
    }

    public boolean isAuthEnabled() {
        return authEnabled;
    }

    public void setAuthEnabled(boolean authEnabled) {
        this.authEnabled = authEnabled;
    }

    public String getPrimaryIp() {
        return primaryIp;
    }

    public void setPrimaryIp(String primaryIp) {
        this.primaryIp = primaryIp;
    }

    public List<LanAddressInfo> getLanAddresses() {
        return lanAddresses;
    }

    public void setLanAddresses(List<LanAddressInfo> lanAddresses) {
        this.lanAddresses = lanAddresses == null
                ? new ArrayList<LanAddressInfo>()
                : new ArrayList<>(lanAddresses);
    }

    public String getRecommendedWorkerUrl() {
        return recommendedWorkerUrl;
    }

    public void setRecommendedWorkerUrl(String recommendedWorkerUrl) {
        this.recommendedWorkerUrl = recommendedWorkerUrl;
    }

    public String getRecommendedConsoleUrl() {
        return recommendedConsoleUrl;
    }

    public void setRecommendedConsoleUrl(String recommendedConsoleUrl) {
        this.recommendedConsoleUrl = recommendedConsoleUrl;
    }

    public String getLocalhostWorkerUrl() {
        return localhostWorkerUrl;
    }

    public void setLocalhostWorkerUrl(String localhostWorkerUrl) {
        this.localhostWorkerUrl = localhostWorkerUrl;
    }
}
