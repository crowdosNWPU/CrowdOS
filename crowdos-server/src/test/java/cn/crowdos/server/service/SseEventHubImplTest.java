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

import cn.crowdos.kernel.event.KernelEventBus;
import cn.crowdos.kernel.event.KernelEventType;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.server.model.ServerEventPayload;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SseEventHubImplTest {

    @Test
    void subscribePublishHistoryAndUnsubscribeWorkCleanly() {
        SseEventHubImpl hub = new SseEventHubImpl();
        assertEquals(0, hub.getSubscriberCount());

        SseEmitter emitter = hub.subscribe();
        assertNotNull(emitter);
        assertEquals(1, hub.getSubscriberCount());

        for (int i = 1; i <= 120; i++) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("seq", Integer.valueOf(i));
            hub.publish(new ServerEventPayload(null, "TEST_EVENT", System.currentTimeMillis(), "msg-" + i, data));
        }

        List<ServerEventPayload> allRecent = hub.getRecentEvents(200);
        assertEquals(SseEventHubImpl.MAX_HISTORY, allRecent.size());
        assertEquals("msg-21", allRecent.get(0).getSummary());
        assertEquals("msg-120", allRecent.get(allRecent.size() - 1).getSummary());

        List<ServerEventPayload> lastFive = hub.getRecentEvents(5);
        assertEquals(5, lastFive.size());
        assertEquals("msg-116", lastFive.get(0).getSummary());
        assertEquals("msg-120", lastFive.get(4).getSummary());

        assertEquals(0, hub.getRecentEvents(0).size());

        hub.clearHistory();
        assertTrue(hub.getRecentEvents(10).isEmpty());

        hub.shutdown();
        assertEquals(0, hub.getSubscriberCount());
    }

    @Test
    void kernelEventBusBridgeTranslatesEventsSafely() {
        KernelEventBus bus = new KernelEventBus();
        SseEventHubImpl hub = new SseEventHubImpl(bus);
        assertTrue(hub.isSubscribedTo(bus));

        LiveParticipant participant = new LiveParticipant(
                "W-bridge",
                "BridgeWorker",
                12.0,
                34.0,
                Participant.ParticipantStatus.AVAILABLE,
                "HUMAN",
                Collections.singletonList("gps"),
                0.95,
                8.0,
                false,
                55,
                false,
                0.0,
                Collections.<String>emptyList(),
                System.currentTimeMillis()
        );
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("participant", participant);
        bus.publish(KernelEventType.PARTICIPANT_REGISTERED, participant, attrs);

        List<ServerEventPayload> recent = hub.getRecentEvents(10);
        assertEquals(1, recent.size());
        ServerEventPayload event = recent.get(0);
        assertEquals("PARTICIPANT_REGISTERED", event.getType());
        assertEquals("W-bridge", event.getData().get("participantId"));
        assertEquals("BridgeWorker", event.getData().get("name"));
        assertEquals("kernel", event.getData().get("source"));

        hub.shutdown();
        assertEquals(0, bus.getGlobalListenerCount());
    }
}
