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
package cn.crowdos.server.service;

import cn.crowdos.server.model.ServerEventPayload;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * Frozen contract for Server-Sent Events (SSE) real-time event broadcasting
 * and bounded recent-event history management.
 */
public interface SseEventHub {

    /**
     * Registers a new SSE client subscriber and returns its {@link SseEmitter}.
     *
     * @return active SSE emitter
     */
    SseEmitter subscribe();

    /**
     * Records an event in recent history and broadcasts it to all active SSE subscribers.
     *
     * @param event server event payload
     */
    void publish(ServerEventPayload event);

    /**
     * Returns up to {@code limit} most recent server events.
     *
     * @param limit maximum number of events to return
     * @return list of recent events
     */
    List<ServerEventPayload> getRecentEvents(int limit);

    /**
     * Returns the current count of connected SSE subscribers.
     *
     * @return active subscriber count
     */
    int getSubscriberCount();

    /**
     * Clears the bounded in-memory recent event history.
     */
    void clearHistory();
}
