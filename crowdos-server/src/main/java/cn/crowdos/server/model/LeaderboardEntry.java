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

/**
 * Participant credibility and cumulative reward ranking entry.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class LeaderboardEntry {

    private String participantId;
    private String name;
    private String kind;
    private int credibility;
    private boolean trusted;
    private double totalRewards;
    private int completedSubmissions;

    public LeaderboardEntry() {
    }

    public LeaderboardEntry(
            String participantId,
            String name,
            String kind,
            int credibility,
            boolean trusted,
            double totalRewards,
            int completedSubmissions) {
        this.participantId = participantId;
        this.name = name;
        this.kind = kind;
        this.credibility = credibility;
        this.trusted = trusted;
        this.totalRewards = totalRewards;
        this.completedSubmissions = completedSubmissions;
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public int getCredibility() {
        return credibility;
    }

    public void setCredibility(int credibility) {
        this.credibility = credibility;
    }

    public boolean isTrusted() {
        return trusted;
    }

    public void setTrusted(boolean trusted) {
        this.trusted = trusted;
    }

    public double getTotalRewards() {
        return totalRewards;
    }

    public void setTotalRewards(double totalRewards) {
        this.totalRewards = totalRewards;
    }

    public int getCompletedSubmissions() {
        return completedSubmissions;
    }

    public void setCompletedSubmissions(int completedSubmissions) {
        this.completedSubmissions = completedSubmissions;
    }
}
