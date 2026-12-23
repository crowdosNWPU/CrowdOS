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
 * Request DTO for importing a built-in or inline real-world crowdsensing dataset
 * via {@code POST /api/v1/datasets/import}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DatasetImportRequest {

    private String sampleId;
    private String format;
    private String rawContent;
    private String scenarioName;
    private Integer maxTasks = Integer.valueOf(15);
    private Integer maxParticipants = Integer.valueOf(25);
    private Integer timeSlots = Integer.valueOf(3);
    private Double taskRadius = Double.valueOf(22.0);
    private Long seed = Long.valueOf(42L);
    private Boolean loadToCanvas = Boolean.FALSE;
    private Boolean clearExisting = Boolean.TRUE;

    public DatasetImportRequest() {
    }

    public String getSampleId() {
        return sampleId;
    }

    public void setSampleId(String sampleId) {
        this.sampleId = sampleId;
    }

    public String getFormat() {
        return format;
    }

    public void setFormat(String format) {
        this.format = format;
    }

    public String getRawContent() {
        return rawContent;
    }

    public void setRawContent(String rawContent) {
        this.rawContent = rawContent;
    }

    public String getScenarioName() {
        return scenarioName;
    }

    public void setScenarioName(String scenarioName) {
        this.scenarioName = scenarioName;
    }

    public Integer getMaxTasks() {
        return maxTasks;
    }

    public void setMaxTasks(Integer maxTasks) {
        this.maxTasks = maxTasks;
    }

    public Integer getMaxParticipants() {
        return maxParticipants;
    }

    public void setMaxParticipants(Integer maxParticipants) {
        this.maxParticipants = maxParticipants;
    }

    public Integer getTimeSlots() {
        return timeSlots;
    }

    public void setTimeSlots(Integer timeSlots) {
        this.timeSlots = timeSlots;
    }

    public Double getTaskRadius() {
        return taskRadius;
    }

    public void setTaskRadius(Double taskRadius) {
        this.taskRadius = taskRadius;
    }

    public Long getSeed() {
        return seed;
    }

    public void setSeed(Long seed) {
        this.seed = seed;
    }

    public Boolean getLoadToCanvas() {
        return loadToCanvas;
    }

    public void setLoadToCanvas(Boolean loadToCanvas) {
        this.loadToCanvas = loadToCanvas;
    }

    public Boolean getClearExisting() {
        return clearExisting;
    }

    public void setClearExisting(Boolean clearExisting) {
        this.clearExisting = clearExisting;
    }
}
