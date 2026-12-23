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

import cn.crowdos.kernel.resource.TaskSubmission;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Response DTO acknowledging a persisted task submission and any triggered auto-evaluation.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SubmissionAckResponse {

    private TaskSubmission submission;
    private int taskSubmissionCount;
    private boolean autoEvaluated;
    private EvaluateTaskResponse evaluation;
    private MediaItemView media;

    public SubmissionAckResponse() {
    }

    public TaskSubmission getSubmission() {
        return submission;
    }

    public void setSubmission(TaskSubmission submission) {
        this.submission = submission;
    }

    public int getTaskSubmissionCount() {
        return taskSubmissionCount;
    }

    public void setTaskSubmissionCount(int taskSubmissionCount) {
        this.taskSubmissionCount = taskSubmissionCount;
    }

    public boolean isAutoEvaluated() {
        return autoEvaluated;
    }

    public void setAutoEvaluated(boolean autoEvaluated) {
        this.autoEvaluated = autoEvaluated;
    }

    public EvaluateTaskResponse getEvaluation() {
        return evaluation;
    }

    public void setEvaluation(EvaluateTaskResponse evaluation) {
        this.evaluation = evaluation;
    }

    public MediaItemView getMedia() {
        return media;
    }

    public void setMedia(MediaItemView media) {
        this.media = media;
    }
}
