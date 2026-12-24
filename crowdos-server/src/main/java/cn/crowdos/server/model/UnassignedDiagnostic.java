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
 * Diagnostic summary explaining why a live task received zero worker assignments during dispatch.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class UnassignedDiagnostic {

    private String taskId;
    private String taskTitle;
    private String reasonCode;
    private String summary;
    private List<CandidateCheckDetail> candidateDetails = new ArrayList<>();

    public UnassignedDiagnostic() {
    }

    public UnassignedDiagnostic(
            String taskId,
            String taskTitle,
            String reasonCode,
            String summary,
            List<CandidateCheckDetail> candidateDetails) {
        this.taskId = taskId;
        this.taskTitle = taskTitle;
        this.reasonCode = reasonCode;
        this.summary = summary;
        setCandidateDetails(candidateDetails);
    }

    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(String taskId) {
        this.taskId = taskId;
    }

    public String getTaskTitle() {
        return taskTitle;
    }

    public void setTaskTitle(String taskTitle) {
        this.taskTitle = taskTitle;
    }

    public String getReasonCode() {
        return reasonCode;
    }

    public void setReasonCode(String reasonCode) {
        this.reasonCode = reasonCode;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public List<CandidateCheckDetail> getCandidateDetails() {
        return candidateDetails;
    }

    public void setCandidateDetails(List<CandidateCheckDetail> candidateDetails) {
        this.candidateDetails = candidateDetails == null
                ? new ArrayList<CandidateCheckDetail>()
                : new ArrayList<>(candidateDetails);
    }
}
