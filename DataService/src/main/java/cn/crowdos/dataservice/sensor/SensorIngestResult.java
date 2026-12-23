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
package cn.crowdos.dataservice.sensor;

import cn.crowdos.kernel.sensor.SensorData;

/**
 * Outcome of ingesting a single {@link SensorData} sample through {@link SensorPipelineService}.
 */
public final class SensorIngestResult {

    public enum Status {
        ACCEPTED,
        REJECTED_INVALID,
        REJECTED_OUTLIER
    }

    private final Status status;
    private final String reason;
    private final SensorData data;

    private SensorIngestResult(Status status, String reason, SensorData data) {
        this.status = status;
        this.reason = reason;
        this.data = data;
    }

    public static SensorIngestResult accepted(SensorData data) {
        return new SensorIngestResult(Status.ACCEPTED, "accepted", data);
    }

    public static SensorIngestResult rejectedInvalid(SensorData data, String reason) {
        return new SensorIngestResult(Status.REJECTED_INVALID, reason, data);
    }

    public static SensorIngestResult rejectedOutlier(SensorData data, String reason) {
        return new SensorIngestResult(Status.REJECTED_OUTLIER, reason, data);
    }

    public Status getStatus() {
        return status;
    }

    public String getReason() {
        return reason;
    }

    public SensorData getData() {
        return data;
    }

    public boolean isAccepted() {
        return status == Status.ACCEPTED;
    }

    public boolean isInvalid() {
        return status == Status.REJECTED_INVALID;
    }

    public boolean isOutlier() {
        return status == Status.REJECTED_OUTLIER;
    }

    @Override
    public String toString() {
        return "SensorIngestResult{"
                + "status=" + status
                + ", reason='" + reason + '\''
                + ", data=" + data
                + '}';
    }
}
