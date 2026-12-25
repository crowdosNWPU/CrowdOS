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
 * Response DTO returned by {@code POST /api/v1/demo/clear} summarizing cleared participants
 * and tasks along with the refreshed live system snapshot.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DemoClearResponse {

    private int removedParticipants;
    private int removedTasks;
    private String message;
    private SystemSnapshotResponse snapshot;

    public DemoClearResponse() {
    }

    public DemoClearResponse(
            int removedParticipants,
            int removedTasks,
            String message,
            SystemSnapshotResponse snapshot) {
        this.removedParticipants = Math.max(0, removedParticipants);
        this.removedTasks = Math.max(0, removedTasks);
        this.message = message;
        this.snapshot = snapshot;
    }

    public int getRemovedParticipants() {
        return removedParticipants;
    }

    public void setRemovedParticipants(int removedParticipants) {
        this.removedParticipants = Math.max(0, removedParticipants);
    }

    public int getRemovedTasks() {
        return removedTasks;
    }

    public void setRemovedTasks(int removedTasks) {
        this.removedTasks = Math.max(0, removedTasks);
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public SystemSnapshotResponse getSnapshot() {
        return snapshot;
    }

    public void setSnapshot(SystemSnapshotResponse snapshot) {
        this.snapshot = snapshot;
    }
}
