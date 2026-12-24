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
 * Request DTO for archiving the current field collection campaign and opening a fresh campaign
 * while preserving permanent human worker profiles via {@code POST /api/v1/campaigns/archive-and-new}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ArchiveCampaignRequest {

    private String name;
    private String description;
    private Boolean keepHumanWorkers = Boolean.TRUE;

    public ArchiveCampaignRequest() {
    }

    public ArchiveCampaignRequest(String name, String description, Boolean keepHumanWorkers) {
        this.name = name;
        this.description = description;
        this.keepHumanWorkers = keepHumanWorkers == null ? Boolean.TRUE : keepHumanWorkers;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Boolean getKeepHumanWorkers() {
        return keepHumanWorkers;
    }

    public void setKeepHumanWorkers(Boolean keepHumanWorkers) {
        this.keepHumanWorkers = keepHumanWorkers;
    }
}
