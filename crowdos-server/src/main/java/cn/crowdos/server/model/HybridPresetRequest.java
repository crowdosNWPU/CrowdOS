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

/**
 * Request DTO for loading a hybrid simulation scenario preset via {@code POST /api/v1/hybrid/preset}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class HybridPresetRequest {

    private String preset;
    private Long seed = Long.valueOf(42L);
    private Integer tasks;
    private Integer participants;
    private Boolean clearExisting = Boolean.TRUE;

    public HybridPresetRequest() {
    }

    public String getPreset() {
        return preset;
    }

    public void setPreset(String preset) {
        this.preset = preset;
    }

    public Long getSeed() {
        return seed;
    }

    public void setSeed(Long seed) {
        this.seed = seed;
    }

    public Integer getTasks() {
        return tasks;
    }

    public void setTasks(Integer tasks) {
        this.tasks = tasks;
    }

    public Integer getParticipants() {
        return participants;
    }

    public void setParticipants(Integer participants) {
        this.participants = participants;
    }

    public Boolean getClearExisting() {
        return clearExisting;
    }

    public void setClearExisting(Boolean clearExisting) {
        this.clearExisting = clearExisting;
    }
}
