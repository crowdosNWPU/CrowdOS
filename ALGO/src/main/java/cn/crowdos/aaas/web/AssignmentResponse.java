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
package cn.crowdos.aaas.web;

import cn.crowdos.kernel.algorithms.AlgorithmMetadata;

import java.util.ArrayList;
import java.util.List;

/**
 * Response DTO for {@code POST /api/v1/assign}.
 */
public class AssignmentResponse {

    private String algorithm;
    private AlgorithmMetadata paperMetadata;
    private int totalTasks;
    private int assignedTasks;
    private double assignmentRate;
    private double runtimeMillis;
    private List<TaskAssignmentDto> assignments = new ArrayList<>();

    public AssignmentResponse() {
    }

    public String getAlgorithm() {
        return algorithm;
    }

    public void setAlgorithm(String algorithm) {
        this.algorithm = algorithm;
    }

    public AlgorithmMetadata getPaperMetadata() {
        return paperMetadata;
    }

    public void setPaperMetadata(AlgorithmMetadata paperMetadata) {
        this.paperMetadata = paperMetadata;
    }

    public int getTotalTasks() {
        return totalTasks;
    }

    public void setTotalTasks(int totalTasks) {
        this.totalTasks = totalTasks;
    }

    public int getAssignedTasks() {
        return assignedTasks;
    }

    public void setAssignedTasks(int assignedTasks) {
        this.assignedTasks = assignedTasks;
    }

    public double getAssignmentRate() {
        return assignmentRate;
    }

    public void setAssignmentRate(double assignmentRate) {
        this.assignmentRate = assignmentRate;
    }

    public double getRuntimeMillis() {
        return runtimeMillis;
    }

    public void setRuntimeMillis(double runtimeMillis) {
        this.runtimeMillis = runtimeMillis;
    }

    public List<TaskAssignmentDto> getAssignments() {
        return assignments;
    }

    public void setAssignments(List<TaskAssignmentDto> assignments) {
        this.assignments = assignments == null
                ? new ArrayList<TaskAssignmentDto>()
                : new ArrayList<>(assignments);
    }

    /**
     * Assignment mapping for a single task.
     */
    public static class TaskAssignmentDto {
        private String taskId;
        private List<String> participantIds = new ArrayList<>();

        public TaskAssignmentDto() {
        }

        public TaskAssignmentDto(String taskId, List<String> participantIds) {
            this.taskId = taskId;
            this.participantIds = participantIds == null
                    ? new ArrayList<String>()
                    : new ArrayList<>(participantIds);
        }

        public String getTaskId() {
            return taskId;
        }

        public void setTaskId(String taskId) {
            this.taskId = taskId;
        }

        public List<String> getParticipantIds() {
            return participantIds;
        }

        public void setParticipantIds(List<String> participantIds) {
            this.participantIds = participantIds == null
                    ? new ArrayList<String>()
                    : new ArrayList<>(participantIds);
        }
    }
}
