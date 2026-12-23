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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Structured event envelope broadcast over SSE ({@code /api/v1/events/stream})
 * and included in system snapshots.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ServerEventPayload {

    private String eventId;
    private String type;
    private long timestamp;
    private String summary;
    private Map<String, Object> data = new LinkedHashMap<>();

    public ServerEventPayload() {
    }

    public ServerEventPayload(
            String eventId,
            String type,
            long timestamp,
            String summary,
            Map<String, Object> data) {
        this.eventId = eventId;
        this.type = type;
        this.timestamp = timestamp;
        this.summary = summary;
        setData(data);
    }

    public String getEventId() {
        return eventId;
    }

    public void setEventId(String eventId) {
        this.eventId = eventId;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public Map<String, Object> getData() {
        return data;
    }

    public void setData(Map<String, Object> data) {
        this.data = data == null
                ? new LinkedHashMap<String, Object>()
                : new LinkedHashMap<>(data);
    }
}
