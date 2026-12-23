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
package cn.crowdos.simsys.dataset;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.Objects;

/**
 * Summary descriptor for a built-in or imported real-world crowdsensing dataset sample.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DatasetSummary {

    private String id;
    private String name;
    private DatasetFormat format;
    private String description;
    private String sampleResource;
    private int participantCount;
    private int taskCount;
    private int timeSlots;
    private int recordCount;

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public DatasetSummary() {
    }

    public DatasetSummary(
            String id,
            String name,
            DatasetFormat format,
            String description,
            String sampleResource,
            int participantCount,
            int taskCount,
            int timeSlots,
            int recordCount) {
        this.id = id;
        this.name = name;
        this.format = format;
        this.description = description;
        this.sampleResource = sampleResource;
        this.participantCount = participantCount;
        this.taskCount = taskCount;
        this.timeSlots = timeSlots;
        this.recordCount = recordCount;
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public DatasetFormat getFormat() {
        return format;
    }

    public void setFormat(DatasetFormat format) {
        this.format = format;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getSampleResource() {
        return sampleResource;
    }

    public void setSampleResource(String sampleResource) {
        this.sampleResource = sampleResource;
    }

    public int getParticipantCount() {
        return participantCount;
    }

    public void setParticipantCount(int participantCount) {
        this.participantCount = participantCount;
    }

    public int getTaskCount() {
        return taskCount;
    }

    public void setTaskCount(int taskCount) {
        this.taskCount = taskCount;
    }

    public int getTimeSlots() {
        return timeSlots;
    }

    public void setTimeSlots(int timeSlots) {
        this.timeSlots = timeSlots;
    }

    public int getRecordCount() {
        return recordCount;
    }

    public void setRecordCount(int recordCount) {
        this.recordCount = recordCount;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DatasetSummary)) return false;
        DatasetSummary that = (DatasetSummary) o;
        return participantCount == that.participantCount
                && taskCount == that.taskCount
                && timeSlots == that.timeSlots
                && recordCount == that.recordCount
                && Objects.equals(id, that.id)
                && Objects.equals(name, that.name)
                && format == that.format
                && Objects.equals(description, that.description)
                && Objects.equals(sampleResource, that.sampleResource);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                id, name, format, description, sampleResource,
                participantCount, taskCount, timeSlots, recordCount
        );
    }

    @Override
    public String toString() {
        return "DatasetSummary{"
                + "id='" + id + '\''
                + ", name='" + name + '\''
                + ", format=" + format
                + ", participantCount=" + participantCount
                + ", taskCount=" + taskCount
                + ", timeSlots=" + timeSlots
                + ", recordCount=" + recordCount
                + '}';
    }
}
