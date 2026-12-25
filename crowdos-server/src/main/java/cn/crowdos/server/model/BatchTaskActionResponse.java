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
 * Response DTO returned by {@code POST /api/v1/tasks/batch} summarizing succeeded and failed task IDs.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class BatchTaskActionResponse {

    private String action;
    private int requestedCount;
    private int succeededCount;
    private List<String> failedTaskIds = new ArrayList<>();
    private String message;

    public BatchTaskActionResponse() {
    }

    public BatchTaskActionResponse(
            String action,
            int requestedCount,
            int succeededCount,
            List<String> failedTaskIds,
            String message) {
        this.action = action;
        this.requestedCount = Math.max(0, requestedCount);
        this.succeededCount = Math.max(0, succeededCount);
        setFailedTaskIds(failedTaskIds);
        this.message = message;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public int getRequestedCount() {
        return requestedCount;
    }

    public void setRequestedCount(int requestedCount) {
        this.requestedCount = Math.max(0, requestedCount);
    }

    public int getSucceededCount() {
        return succeededCount;
    }

    public void setSucceededCount(int succeededCount) {
        this.succeededCount = Math.max(0, succeededCount);
    }

    public List<String> getFailedTaskIds() {
        return failedTaskIds;
    }

    public void setFailedTaskIds(List<String> failedTaskIds) {
        this.failedTaskIds = failedTaskIds == null ? new ArrayList<>() : new ArrayList<>(failedTaskIds);
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
