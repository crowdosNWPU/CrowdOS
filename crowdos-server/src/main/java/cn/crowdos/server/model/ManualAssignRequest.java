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
 * Request DTO for manually assigning one or more participants to a live task via
 * {@code POST /api/v1/tasks/{taskId}/assign-manual}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ManualAssignRequest {

    private List<String> participantIds = new ArrayList<>();
    private Boolean force = Boolean.TRUE;
    private String note;

    public ManualAssignRequest() {
    }

    public ManualAssignRequest(List<String> participantIds, Boolean force, String note) {
        setParticipantIds(participantIds);
        this.force = force == null ? Boolean.TRUE : force;
        this.note = note;
    }

    public List<String> getParticipantIds() {
        return participantIds;
    }

    public void setParticipantIds(List<String> participantIds) {
        this.participantIds = participantIds == null
                ? new ArrayList<String>()
                : new ArrayList<>(participantIds);
    }

    public Boolean getForce() {
        return force;
    }

    public void setForce(Boolean force) {
        this.force = force;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
