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
 * Response DTO returned by {@code DELETE /api/v1/participants/{id}} confirming eviction
 * from the active participant pool, released active task IDs, removed assignment edge count,
 * and whether the persistent worker profile was purged.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DeleteParticipantResponse {

    private boolean deleted;
    private String participantId;
    private boolean purgedProfile;
    private List<String> releasedTaskIds = new ArrayList<>();
    private int removedEdgeCount;

    public DeleteParticipantResponse() {
    }

    public DeleteParticipantResponse(
            boolean deleted,
            String participantId,
            boolean purgedProfile,
            List<String> releasedTaskIds,
            int removedEdgeCount) {
        this.deleted = deleted;
        this.participantId = participantId;
        this.purgedProfile = purgedProfile;
        setReleasedTaskIds(releasedTaskIds);
        this.removedEdgeCount = Math.max(0, removedEdgeCount);
    }

    public boolean isDeleted() {
        return deleted;
    }

    public void setDeleted(boolean deleted) {
        this.deleted = deleted;
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public boolean isPurgedProfile() {
        return purgedProfile;
    }

    public void setPurgedProfile(boolean purgedProfile) {
        this.purgedProfile = purgedProfile;
    }

    public List<String> getReleasedTaskIds() {
        return releasedTaskIds;
    }

    public void setReleasedTaskIds(List<String> releasedTaskIds) {
        this.releasedTaskIds = releasedTaskIds == null ? new ArrayList<>() : new ArrayList<>(releasedTaskIds);
    }

    public int getRemovedEdgeCount() {
        return removedEdgeCount;
    }

    public void setRemovedEdgeCount(int removedEdgeCount) {
        this.removedEdgeCount = Math.max(0, removedEdgeCount);
    }
}
