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
 * Request DTO for dispatching live tasks via {@code POST /api/v1/tasks/dispatch}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DispatchRequest {

    private List<String> taskIds;
    private String algorithm;
    private Double privacyEpsilon;
    private String workspaceId;

    public DispatchRequest() {
    }

    public List<String> getTaskIds() {
        return taskIds;
    }

    public void setTaskIds(List<String> taskIds) {
        this.taskIds = taskIds == null ? null : new ArrayList<>(taskIds);
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public Double getPrivacyEpsilon() {
        return privacyEpsilon;
    }

    public void setPrivacyEpsilon(Double privacyEpsilon) {
        this.privacyEpsilon = privacyEpsilon;
    }

    public String getWorkspaceId() {
        return workspaceId;
    }

    public void setWorkspaceId(String workspaceId) {
        this.workspaceId = (workspaceId == null || workspaceId.trim().isEmpty()) ? null : workspaceId.trim();
    }
}
