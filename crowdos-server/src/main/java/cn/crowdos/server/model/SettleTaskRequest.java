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
 * Request DTO for explicitly settling a task and distributing rewards via
 * {@code POST /api/v1/tasks/{taskId}/settle}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SettleTaskRequest {

    private Boolean distributeRewards = Boolean.TRUE;
    private String note;

    public SettleTaskRequest() {
    }

    public SettleTaskRequest(Boolean distributeRewards, String note) {
        this.distributeRewards = distributeRewards == null ? Boolean.TRUE : distributeRewards;
        this.note = note;
    }

    public Boolean getDistributeRewards() {
        return distributeRewards;
    }

    public void setDistributeRewards(Boolean distributeRewards) {
        this.distributeRewards = distributeRewards;
    }

    public String getNote() {
        return note;
    }

    public void setNote(String note) {
        this.note = note;
    }
}
