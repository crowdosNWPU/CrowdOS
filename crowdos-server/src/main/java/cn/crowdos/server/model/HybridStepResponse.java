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
 * Response DTO summarizing the effects of a single hybrid simulation step.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class HybridStepResponse {

    private int stepNumber;
    private int movedWorkers;
    private int newSubmissions;
    private int dropouts;
    private int evaluatedTasks;
    private SystemSnapshotResponse snapshot;

    public HybridStepResponse() {
    }

    public int getStepNumber() {
        return stepNumber;
    }

    public void setStepNumber(int stepNumber) {
        this.stepNumber = stepNumber;
    }

    public int getMovedWorkers() {
        return movedWorkers;
    }

    public void setMovedWorkers(int movedWorkers) {
        this.movedWorkers = movedWorkers;
    }

    public int getNewSubmissions() {
        return newSubmissions;
    }

    public void setNewSubmissions(int newSubmissions) {
        this.newSubmissions = newSubmissions;
    }

    public int getDropouts() {
        return dropouts;
    }

    public void setDropouts(int dropouts) {
        this.dropouts = dropouts;
    }

    public int getEvaluatedTasks() {
        return evaluatedTasks;
    }

    public void setEvaluatedTasks(int evaluatedTasks) {
        this.evaluatedTasks = evaluatedTasks;
    }

    public SystemSnapshotResponse getSnapshot() {
        return snapshot;
    }

    public void setSnapshot(SystemSnapshotResponse snapshot) {
        this.snapshot = snapshot;
    }
}
