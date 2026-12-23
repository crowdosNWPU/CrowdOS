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

import cn.crowdos.kernel.resource.TaskSubmission;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;

/**
 * Response DTO returning a worker's profile, assigned tasks, and recent submissions
 * via {@code GET /api/v1/participants/{id}/assignments}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class WorkerAssignmentsResponse {

    private LiveParticipantView participant;
    private List<LiveTaskView> assignedTasks = new ArrayList<>();
    private List<TaskSubmission> recentSubmissions = new ArrayList<>();

    public WorkerAssignmentsResponse() {
    }

    public LiveParticipantView getParticipant() {
        return participant;
    }

    public void setParticipant(LiveParticipantView participant) {
        this.participant = participant;
    }

    public List<LiveTaskView> getAssignedTasks() {
        return assignedTasks;
    }

    public void setAssignedTasks(List<LiveTaskView> assignedTasks) {
        this.assignedTasks = assignedTasks == null
                ? new ArrayList<LiveTaskView>()
                : new ArrayList<>(assignedTasks);
    }

    public List<TaskSubmission> getRecentSubmissions() {
        return recentSubmissions;
    }

    public void setRecentSubmissions(List<TaskSubmission> recentSubmissions) {
        this.recentSubmissions = recentSubmissions == null
                ? new ArrayList<TaskSubmission>()
                : new ArrayList<>(recentSubmissions);
    }
}
