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

import java.util.ArrayList;
import java.util.List;

/**
 * Full point-in-time system state snapshot returned by {@code GET /api/v1/system/snapshot}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SystemSnapshotResponse {

    private SystemHealthResponse health;
    private List<LiveTaskView> tasks = new ArrayList<>();
    private List<LiveParticipantView> participants = new ArrayList<>();
    private List<AssignmentEdge> assignments = new ArrayList<>();
    private List<LeaderboardEntry> leaderboard = new ArrayList<>();
    private List<ServerEventPayload> recentEvents = new ArrayList<>();
    private CampaignSummary activeCampaign;

    public SystemSnapshotResponse() {
    }

    public SystemHealthResponse getHealth() {
        return health;
    }

    public void setHealth(SystemHealthResponse health) {
        this.health = health;
    }

    public List<LiveTaskView> getTasks() {
        return tasks;
    }

    public void setTasks(List<LiveTaskView> tasks) {
        this.tasks = tasks == null
                ? new ArrayList<LiveTaskView>()
                : new ArrayList<>(tasks);
    }

    public List<LiveParticipantView> getParticipants() {
        return participants;
    }

    public void setParticipants(List<LiveParticipantView> participants) {
        this.participants = participants == null
                ? new ArrayList<LiveParticipantView>()
                : new ArrayList<>(participants);
    }

    public List<AssignmentEdge> getAssignments() {
        return assignments;
    }

    public void setAssignments(List<AssignmentEdge> assignments) {
        this.assignments = assignments == null
                ? new ArrayList<AssignmentEdge>()
                : new ArrayList<>(assignments);
    }

    public List<LeaderboardEntry> getLeaderboard() {
        return leaderboard;
    }

    public void setLeaderboard(List<LeaderboardEntry> leaderboard) {
        this.leaderboard = leaderboard == null
                ? new ArrayList<LeaderboardEntry>()
                : new ArrayList<>(leaderboard);
    }

    public List<ServerEventPayload> getRecentEvents() {
        return recentEvents;
    }

    public void setRecentEvents(List<ServerEventPayload> recentEvents) {
        this.recentEvents = recentEvents == null
                ? new ArrayList<ServerEventPayload>()
                : new ArrayList<>(recentEvents);
    }

    public CampaignSummary getActiveCampaign() {
        return activeCampaign;
    }

    public void setActiveCampaign(CampaignSummary activeCampaign) {
        this.activeCampaign = activeCampaign;
    }
}
