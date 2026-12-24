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
 * imitations under the License.
 */
package cn.crowdos.server.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Runtime health and live counter summary returned by {@code GET /api/v1/system/health}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SystemHealthResponse {

    private String status;
    private String version;
    private String activeAlgorithm;
    private int registeredAlgorithmCount;
    private int totalTasks;
    private int activeTasks;
    private int completedTasks;
    private int totalParticipants;
    private int onlineParticipants;
    private int humanParticipants;
    private int virtualParticipants;
    private String storageType;
    private String storageDir;
    private int sseSubscribers;
    private long uptimeMillis;
    private Map<String, Integer> nodeTypeCounts = new LinkedHashMap<>();
    private boolean researchEnabled = true;
    private boolean authEnabled;

    public SystemHealthResponse() {
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public String getActiveAlgorithm() {
        return activeAlgorithm;
    }

    public void setActiveAlgorithm(String activeAlgorithm) {
        this.activeAlgorithm = activeAlgorithm;
    }

    public int getRegisteredAlgorithmCount() {
        return registeredAlgorithmCount;
    }

    public void setRegisteredAlgorithmCount(int registeredAlgorithmCount) {
        this.registeredAlgorithmCount = registeredAlgorithmCount;
    }

    public int getTotalTasks() {
        return totalTasks;
    }

    public void setTotalTasks(int totalTasks) {
        this.totalTasks = totalTasks;
    }

    public int getActiveTasks() {
        return activeTasks;
    }

    public void setActiveTasks(int activeTasks) {
        this.activeTasks = activeTasks;
    }

    public int getCompletedTasks() {
        return completedTasks;
    }

    public void setCompletedTasks(int completedTasks) {
        this.completedTasks = completedTasks;
    }

    public int getTotalParticipants() {
        return totalParticipants;
    }

    public void setTotalParticipants(int totalParticipants) {
        this.totalParticipants = totalParticipants;
    }

    public int getOnlineParticipants() {
        return onlineParticipants;
    }

    public void setOnlineParticipants(int onlineParticipants) {
        this.onlineParticipants = onlineParticipants;
    }

    public int getHumanParticipants() {
        return humanParticipants;
    }

    public void setHumanParticipants(int humanParticipants) {
        this.humanParticipants = humanParticipants;
    }

    public int getVirtualParticipants() {
        return virtualParticipants;
    }

    public void setVirtualParticipants(int virtualParticipants) {
        this.virtualParticipants = virtualParticipants;
    }

    public String getStorageType() {
        return storageType;
    }

    public void setStorageType(String storageType) {
        this.storageType = storageType;
    }

    public String getStorageDir() {
        return storageDir;
    }

    public void setStorageDir(String storageDir) {
        this.storageDir = storageDir;
    }

    public int getSseSubscribers() {
        return sseSubscribers;
    }

    public void setSseSubscribers(int sseSubscribers) {
        this.sseSubscribers = sseSubscribers;
    }

    public long getUptimeMillis() {
        return uptimeMillis;
    }

    public void setUptimeMillis(long uptimeMillis) {
        this.uptimeMillis = uptimeMillis;
    }

    public Map<String, Integer> getNodeTypeCounts() {
        return nodeTypeCounts;
    }

    public void setNodeTypeCounts(Map<String, Integer> nodeTypeCounts) {
        this.nodeTypeCounts = nodeTypeCounts == null
                ? new LinkedHashMap<String, Integer>()
                : new LinkedHashMap<>(nodeTypeCounts);
    }

    public boolean isResearchEnabled() {
        return researchEnabled;
    }

    public void setResearchEnabled(boolean researchEnabled) {
        this.researchEnabled = researchEnabled;
    }

    public boolean isAuthEnabled() {
        return authEnabled;
    }

    public void setAuthEnabled(boolean authEnabled) {
        this.authEnabled = authEnabled;
    }
}
