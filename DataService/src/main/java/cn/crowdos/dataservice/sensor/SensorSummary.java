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

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Objects;

/**
 * Immutable time-window aggregate statistics for a {@code (deviceId, sensorType)} data stream.
 */
public final class SensorSummary {

    private final String deviceId;
    private final String sensorType;
    private final long windowStart;
    private final long windowEnd;
    private final int count;
    private final Double min;
    private final Double max;
    private final Double mean;
    private final Double latest;
    private final Long latestTimestamp;

    @JsonCreator
    public SensorSummary(
            @JsonProperty("deviceId") String deviceId,
            @JsonProperty("sensorType") String sensorType,
            @JsonProperty("windowStart") long windowStart,
            @JsonProperty("windowEnd") long windowEnd,
            @JsonProperty("count") int count,
            @JsonProperty("min") Double min,
            @JsonProperty("max") Double max,
            @JsonProperty("mean") Double mean,
            @JsonProperty("latest") Double latest,
            @JsonProperty("latestTimestamp") Long latestTimestamp) {
        this.deviceId = deviceId;
        this.sensorType = sensorType;
        this.windowStart = windowStart;
        this.windowEnd = windowEnd;
        this.count = Math.max(0, count);
        this.min = min;
        this.max = max;
        this.mean = mean;
        this.latest = latest;
        this.latestTimestamp = latestTimestamp;
    }

    public static SensorSummary empty(String deviceId, String sensorType, long windowStart, long windowEnd) {
        return new SensorSummary(deviceId, sensorType, windowStart, windowEnd, 0, null, null, null, null, null);
    }

    public String getDeviceId() {
        return deviceId;
    }

    public String getSensorType() {
        return sensorType;
    }

    public long getWindowStart() {
        return windowStart;
    }

    public long getWindowEnd() {
        return windowEnd;
    }

    public int getCount() {
        return count;
    }

    public Double getMin() {
        return min;
    }

    public Double getMax() {
        return max;
    }

    public Double getMean() {
        return mean;
    }

    public Double getLatest() {
        return latest;
    }

    public Long getLatestTimestamp() {
        return latestTimestamp;
    }

    public boolean isEmpty() {
        return count == 0;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SensorSummary)) return false;
        SensorSummary that = (SensorSummary) o;
        return windowStart == that.windowStart
                && windowEnd == that.windowEnd
                && count == that.count
                && Objects.equals(deviceId, that.deviceId)
                && Objects.equals(sensorType, that.sensorType)
                && Objects.equals(min, that.min)
                && Objects.equals(max, that.max)
                && Objects.equals(mean, that.mean)
                && Objects.equals(latest, that.latest)
                && Objects.equals(latestTimestamp, that.latestTimestamp);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                deviceId, sensorType, windowStart, windowEnd, count, min, max, mean, latest, latestTimestamp
        );
    }

    @Override
    public String toString() {
        return "SensorSummary{"
                + "deviceId='" + deviceId + '\''
                + ", sensorType='" + sensorType + '\''
                + ", windowStart=" + windowStart
                + ", windowEnd=" + windowEnd
                + ", count=" + count
                + ", min=" + min
                + ", max=" + max
                + ", mean=" + mean
                + ", latest=" + latest
                + ", latestTimestamp=" + latestTimestamp
                + '}';
    }
}
