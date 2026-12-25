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
 * Response DTO returned by {@code POST /api/v1/demo/seed} summarizing seeded demo workers,
 * tasks, annotated photo submissions, and the refreshed live system snapshot.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class DemoSeedResponse {

    private int workerCount;
    private int taskCount;
    private int submissionCount;
    private String message;
    private SystemSnapshotResponse snapshot;

    public DemoSeedResponse() {
    }

    public DemoSeedResponse(
            int workerCount,
            int taskCount,
            int submissionCount,
            String message,
            SystemSnapshotResponse snapshot) {
        this.workerCount = Math.max(0, workerCount);
        this.taskCount = Math.max(0, taskCount);
        this.submissionCount = Math.max(0, submissionCount);
        this.message = message;
        this.snapshot = snapshot;
    }

    public int getWorkerCount() {
        return workerCount;
    }

    public void setWorkerCount(int workerCount) {
        this.workerCount = Math.max(0, workerCount);
    }

    public int getTaskCount() {
        return taskCount;
    }

    public void setTaskCount(int taskCount) {
        this.taskCount = Math.max(0, taskCount);
    }

    public int getSubmissionCount() {
        return submissionCount;
    }

    public void setSubmissionCount(int submissionCount) {
        this.submissionCount = Math.max(0, submissionCount);
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public SystemSnapshotResponse getSnapshot() {
        return snapshot;
    }

    public void setSnapshot(SystemSnapshotResponse snapshot) {
        this.snapshot = snapshot;
    }
}
