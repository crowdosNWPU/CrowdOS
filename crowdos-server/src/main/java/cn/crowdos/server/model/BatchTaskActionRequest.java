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
 * Request DTO for executing a bulk {@code DELETE}, {@code CLOSE}, or {@code DISPATCH} action
 * across multiple task identifiers via {@code POST /api/v1/tasks/batch}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchTaskActionRequest {

    private String action;
    private List<String> taskIds = new ArrayList<>();
    private String algorithm;
    private String closeReason;

    public BatchTaskActionRequest() {
    }

    public BatchTaskActionRequest(String action, List<String> taskIds, String algorithm, String closeReason) {
        this.action = action;
        setTaskIds(taskIds);
        this.algorithm = algorithm;
        this.closeReason = closeReason;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public List<String> getTaskIds() {
        return taskIds;
    }

    public void setTaskIds(List<String> taskIds) {
        this.taskIds = taskIds == null ? new ArrayList<>() : new ArrayList<>(taskIds);
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public String getCloseReason() {
        return closeReason;
    }

    public void setCloseReason(String closeReason) {
        this.closeReason = closeReason;
    }
}
