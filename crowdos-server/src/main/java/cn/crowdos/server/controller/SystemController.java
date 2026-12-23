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
package cn.crowdos.server.controller;

import cn.crowdos.server.model.SystemHealthResponse;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.service.LiveCrowdService;
import cn.crowdos.server.service.SseEventHub;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.Objects;

/**
 * System telemetry, real-time SSE event streaming, and OpenAPI 3.0.3 schema controller.
 */
@RestController
@RequestMapping("/api/v1")
public class SystemController {

    private final LiveCrowdService liveCrowdService;
    private final SseEventHub sseEventHub;
    private final Map<String, Object> openApiSpec;

    public SystemController(LiveCrowdService liveCrowdService, SseEventHub sseEventHub) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.sseEventHub = Objects.requireNonNull(sseEventHub, "sseEventHub must not be null");
        this.openApiSpec = OpenApiSpecBuilder.build();
    }

    /**
     * Returns current system health metrics and live runtime counters.
     *
     * @return system health response
     */
    @GetMapping("/system/health")
    public SystemHealthResponse getHealth() {
        return liveCrowdService.getHealth();
    }

    /**
     * Returns a full point-in-time snapshot of live tasks, participants, assignments,
     * leaderboard rankings, and recent events.
     *
     * @return system snapshot response
     */
    @GetMapping("/system/snapshot")
    public SystemSnapshotResponse getSnapshot() {
        return liveCrowdService.getSnapshot();
    }

    /**
     * Opens a Server-Sent Events (SSE) subscription for real-time server events.
     *
     * @return active SSE emitter
     */
    @GetMapping(value = "/events/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamEvents() {
        return sseEventHub.subscribe();
    }

    /**
     * Returns a lightweight valid OpenAPI 3.0.3 JSON specification describing every
     * {@code /api/v1/*} endpoint exposed by {@code crowdos-server} and {@code crowdos-aaas}.
     *
     * @return OpenAPI 3.0.3 document map
     */
    @GetMapping(value = "/openapi.json", produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> getOpenApiSpec() {
        return openApiSpec;
    }
}
