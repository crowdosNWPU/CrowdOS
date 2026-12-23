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
package cn.crowdos.kernel.resource;

import java.util.Objects;

/**
 * Shared data contract representing a participant's submitted result for a crowdsourcing or sensing task.
 *
 * <p>Supports numeric sensing readings ({@code numericValue}), discrete categorical labels
 * ({@code categoryValue}), and arbitrary string payloads ({@code payload}), bridging
 * {@code kernel}, {@code DataService} (TRO quality evaluation), and {@code SimulationSystem}.</p>
 */
public class TaskSubmission {

    private String taskId;
    private String participantId;
    private Double numericValue;
    private String categoryValue;
    private String payload;
    private long timestamp;

    /**
     * Default no-arg constructor for serialization frameworks (e.g., Jackson).
     */
    public TaskSubmission() {
    }

    public TaskSubmission(
            String taskId,
            String participantId,
            Double numericValue,
            String categoryValue,
            String payload,
            long timestamp) {
        if (taskId == null || taskId.trim().isEmpty()) {
            throw new IllegalArgumentException("taskId must not be null or blank");
        }
        if (participantId == null || participantId.trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        if (numericValue != null && (Double.isNaN(numericValue) || Double.isInfinite(numericValue))) {
            throw new IllegalArgumentException("numericValue must be finite, got: " + numericValue);
        }
        this.taskId = taskId.trim();
        this.participantId = participantId.trim();
        this.numericValue = numericValue;
        this.categoryValue = categoryValue;
        this.payload = payload;
        this.timestamp = timestamp;
    }

    public static TaskSubmission numeric(String taskId, String participantId, double numericValue) {
        return numeric(taskId, participantId, numericValue, System.currentTimeMillis());
    }

    public static TaskSubmission numeric(String taskId, String participantId, double numericValue, long timestamp) {
        return new TaskSubmission(taskId, participantId, Double.valueOf(numericValue), null, null, timestamp);
    }

    public static TaskSubmission categorical(String taskId, String participantId, String categoryValue) {
        return categorical(taskId, participantId, categoryValue, System.currentTimeMillis());
    }

    public static TaskSubmission categorical(String taskId, String participantId, String categoryValue, long timestamp) {
        return new TaskSubmission(taskId, participantId, null, categoryValue, null, timestamp);
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public Double getNumericValue() {
        return numericValue;
    }

    public void setNumericValue(Double numericValue) {
        this.numericValue = numericValue;
    }

    public String getCategoryValue() {
        return categoryValue;
    }

    public void setCategoryValue(String categoryValue) {
        this.categoryValue = categoryValue;
    }

    public String getPayload() {
        return payload;
    }

    public void setPayload(String payload) {
        this.payload = payload;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public boolean hasNumericValue() {
        return numericValue != null;
    }

    public boolean hasCategoryValue() {
        return categoryValue != null && !categoryValue.trim().isEmpty();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TaskSubmission)) return false;
        TaskSubmission that = (TaskSubmission) o;
        return timestamp == that.timestamp
                && Objects.equals(taskId, that.taskId)
                && Objects.equals(participantId, that.participantId)
                && Objects.equals(numericValue, that.numericValue)
                && Objects.equals(categoryValue, that.categoryValue)
                && Objects.equals(payload, that.payload);
    }

    @Override
    public int hashCode() {
        return Objects.hash(taskId, participantId, numericValue, categoryValue, payload, timestamp);
    }

    @Override
    public String toString() {
        return "TaskSubmission{"
                + "taskId='" + taskId + '\''
                + ", participantId='" + participantId + '\''
                + ", numericValue=" + numericValue
                + ", categoryValue='" + categoryValue + '\''
                + ", payload='" + payload + '\''
                + ", timestamp=" + timestamp
                + '}';
    }
}
