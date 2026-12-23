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
package cn.crowdos.dataservice.repository;

import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.SkillSetConstraint;
import cn.crowdos.kernel.resource.Task;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Serializable DTO representing a persisted CrowdOS task record.
 */
public class TaskRecord {

    private String taskId;
    private String name;
    private String status;
    private String distributionType;
    private Double latitude;
    private Double longitude;
    private Double budget;
    private List<String> requiredSkills;
    private Map<String, Object> metadata;
    private long createdAt;
    private long updatedAt;

    public TaskRecord() {
        this.requiredSkills = new ArrayList<>();
        this.metadata = new LinkedHashMap<>();
    }

    public TaskRecord(String taskId, String status) {
        this();
        this.taskId = taskId;
        this.status = status;
        long now = System.currentTimeMillis();
        this.createdAt = now;
        this.updatedAt = now;
    }

    public TaskRecord(
            String taskId,
            String name,
            String status,
            String distributionType,
            Double latitude,
            Double longitude,
            Double budget,
            List<String> requiredSkills,
            Map<String, Object> metadata,
            long createdAt,
            long updatedAt) {
        this.taskId = taskId;
        this.name = name;
        this.status = status;
        this.distributionType = distributionType;
        this.latitude = latitude;
        this.longitude = longitude;
        this.budget = budget;
        this.requiredSkills = requiredSkills == null ? new ArrayList<String>() : new ArrayList<>(requiredSkills);
        this.metadata = metadata == null ? new LinkedHashMap<String, Object>() : new LinkedHashMap<>(metadata);
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    /**
     * Creates a {@link TaskRecord} snapshot from a kernel {@link Task} instance.
     *
     * @param taskId unique task identifier
     * @param task   kernel task instance
     * @return populated task record
     */
    public static TaskRecord fromTask(String taskId, Task task) {
        if (taskId == null || taskId.trim().isEmpty()) {
            throw new IllegalArgumentException("taskId must not be null or blank");
        }
        if (task == null) {
            throw new IllegalArgumentException("task must not be null");
        }
        TaskRecord record = new TaskRecord(
                taskId.trim(),
                task.getTaskStatus() != null ? task.getTaskStatus().name() : null
        );
        if (task.getTaskDistributionType() != null) {
            record.setDistributionType(task.getTaskDistributionType().name());
        }
        List<Constraint> constraints = task.constraints();
        if (constraints != null) {
            for (Constraint constraint : constraints) {
                if (constraint instanceof BudgetConstraint) {
                    record.setBudget(((BudgetConstraint) constraint).getMaxBudget());
                } else if (constraint instanceof SkillSetConstraint) {
                    record.setRequiredSkills(new ArrayList<>(((SkillSetConstraint) constraint).getRequiredSkills()));
                }
            }
        }
        return record;
    }

    /**
     * Returns a defensive shallow copy of this record.
     *
     * @return copied record
     */
    public TaskRecord copy() {
        return new TaskRecord(
                taskId,
                name,
                status,
                distributionType,
                latitude,
                longitude,
                budget,
                requiredSkills,
                metadata,
                createdAt,
                updatedAt
        );
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getDistributionType() {
        return distributionType;
    }

    public void setDistributionType(String distributionType) {
        this.distributionType = distributionType;
    }

    public Double getLatitude() {
        return latitude;
    }

    public void setLatitude(Double latitude) {
        this.latitude = latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public void setLongitude(Double longitude) {
        this.longitude = longitude;
    }

    public Double getBudget() {
        return budget;
    }

    public void setBudget(Double budget) {
        this.budget = budget;
    }

    public List<String> getRequiredSkills() {
        return requiredSkills;
    }

    public void setRequiredSkills(List<String> requiredSkills) {
        this.requiredSkills = requiredSkills == null ? new ArrayList<String>() : new ArrayList<>(requiredSkills);
    }

    public Map<String, Object> getMetadata() {
        return metadata;
    }

    public void setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata == null ? new LinkedHashMap<String, Object>() : new LinkedHashMap<>(metadata);
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TaskRecord)) return false;
        TaskRecord that = (TaskRecord) o;
        return createdAt == that.createdAt
                && updatedAt == that.updatedAt
                && Objects.equals(taskId, that.taskId)
                && Objects.equals(name, that.name)
                && Objects.equals(status, that.status)
                && Objects.equals(distributionType, that.distributionType)
                && Objects.equals(latitude, that.latitude)
                && Objects.equals(longitude, that.longitude)
                && Objects.equals(budget, that.budget)
                && Objects.equals(requiredSkills, that.requiredSkills)
                && Objects.equals(metadata, that.metadata);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                taskId, name, status, distributionType, latitude, longitude,
                budget, requiredSkills, metadata, createdAt, updatedAt
        );
    }

    @Override
    public String toString() {
        return "TaskRecord{"
                + "taskId='" + taskId + '\''
                + ", name='" + name + '\''
                + ", status='" + status + '\''
                + ", distributionType='" + distributionType + '\''
                + ", latitude=" + latitude
                + ", longitude=" + longitude
                + ", budget=" + budget
                + ", requiredSkills=" + requiredSkills
                + ", createdAt=" + createdAt
                + ", updatedAt=" + updatedAt
                + '}';
    }
}
