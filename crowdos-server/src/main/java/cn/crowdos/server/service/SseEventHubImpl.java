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

import cn.crowdos.kernel.event.KernelEvent;
import cn.crowdos.kernel.event.KernelEventBus;
import cn.crowdos.kernel.event.KernelEventListener;
import cn.crowdos.kernel.event.KernelEventType;
import cn.crowdos.server.model.ServerEventPayload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe {@link SseEventHub} implementation backed by {@link CopyOnWriteArrayList}
 * for active {@link SseEmitter} subscribers and a bounded 100-event ring buffer for recent history.
 *
 * <p>Automatically subscribes to {@link KernelEventBus} when available and translates kernel
 * lifecycle events into JSON-safe {@link ServerEventPayload} broadcasts.</p>
 */
@Service
public class SseEventHubImpl implements SseEventHub {

    public static final int MAX_HISTORY = 100;

    private static final Logger LOGGER = LoggerFactory.getLogger(SseEventHubImpl.class);

    private final CopyOnWriteArrayList<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    private final Deque<ServerEventPayload> history = new ArrayDeque<>(MAX_HISTORY);
    private final AtomicLong sequence = new AtomicLong(0L);
    private final KernelEventBus kernelEventBus;
    private final KernelEventListener kernelEventListener;

    @Autowired
    public SseEventHubImpl(ObjectProvider<KernelEventBus> kernelEventBusProvider) {
        this(kernelEventBusProvider == null ? null : kernelEventBusProvider.getIfAvailable());
    }

    public SseEventHubImpl() {
        this((KernelEventBus) null);
    }

    public SseEventHubImpl(KernelEventBus kernelEventBus) {
        this.kernelEventBus = kernelEventBus;
        if (kernelEventBus != null) {
            this.kernelEventListener = new KernelEventListener() {
                @Override
                public void onEvent(KernelEvent event) {
                    handleKernelEvent(event);
                }
            };
            kernelEventBus.subscribe(this.kernelEventListener);
        } else {
            this.kernelEventListener = null;
        }
    }

    @PreDestroy
    public void shutdown() {
        if (kernelEventBus != null && kernelEventListener != null) {
            kernelEventBus.unsubscribe(kernelEventListener);
        }
        List<SseEmitter> snapshot = new ArrayList<>(emitters);
        emitters.clear();
        for (SseEmitter emitter : snapshot) {
            try {
                emitter.complete();
            } catch (Exception ignored) {
                // Ignore emitter completion errors during shutdown
            }
        }
    }

    boolean isSubscribedTo(KernelEventBus bus) {
        return bus != null && this.kernelEventBus == bus;
    }

    @Override
    public SseEmitter subscribe() {
        final SseEmitter emitter = new SseEmitter(0L);
        emitters.add(emitter);

        emitter.onCompletion(new Runnable() {
            @Override
            public void run() {
                emitters.remove(emitter);
            }
        });
        emitter.onTimeout(new Runnable() {
            @Override
            public void run() {
                emitters.remove(emitter);
                try {
                    emitter.complete();
                } catch (Exception ignored) {
                    // Best-effort completion on timeout
                }
            }
        });
        emitter.onError(new java.util.function.Consumer<Throwable>() {
            @Override
            public void accept(Throwable throwable) {
                emitters.remove(emitter);
            }
        });

        Map<String, Object> handshake = new LinkedHashMap<>();
        handshake.put("status", "connected");
        handshake.put("timestamp", Long.valueOf(System.currentTimeMillis()));
        handshake.put("subscribers", Integer.valueOf(emitters.size()));

        try {
            emitter.send(SseEmitter.event()
                    .id("conn-" + sequence.incrementAndGet())
                    .name("connected")
                    .data(handshake));
        } catch (IOException | IllegalStateException ex) {
            emitters.remove(emitter);
            LOGGER.debug("Failed to send SSE connected handshake: {}", ex.getMessage());
        }

        return emitter;
    }

    @Override
    public void publish(ServerEventPayload event) {
        if (event == null) {
            return;
        }
        String eventId = (event.getEventId() == null || event.getEventId().trim().isEmpty())
                ? ("evt-" + sequence.incrementAndGet())
                : event.getEventId().trim();
        String type = (event.getType() == null || event.getType().trim().isEmpty())
                ? "SYSTEM_EVENT"
                : event.getType().trim();
        long timestamp = event.getTimestamp() > 0L ? event.getTimestamp() : System.currentTimeMillis();
        String summary = event.getSummary() == null ? type : event.getSummary();

        ServerEventPayload normalized = new ServerEventPayload(eventId, type, timestamp, summary, event.getData());

        synchronized (history) {
            while (history.size() >= MAX_HISTORY) {
                history.pollFirst();
            }
            history.addLast(normalized);
        }

        if (emitters.isEmpty()) {
            return;
        }

        List<SseEmitter> deadEmitters = null;
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event()
                        .id(normalized.getEventId())
                        .data(normalized));
            } catch (IOException | IllegalStateException ex) {
                if (deadEmitters == null) {
                    deadEmitters = new ArrayList<>();
                }
                deadEmitters.add(emitter);
            }
        }
        if (deadEmitters != null) {
            emitters.removeAll(deadEmitters);
            for (SseEmitter dead : deadEmitters) {
                try {
                    dead.complete();
                } catch (Exception ignored) {
                    // Ignore cleanup error
                }
            }
        }
    }

    @Override
    public List<ServerEventPayload> getRecentEvents(int limit) {
        if (limit <= 0) {
            return Collections.emptyList();
        }
        synchronized (history) {
            int size = history.size();
            if (size == 0) {
                return Collections.emptyList();
            }
            int skip = Math.max(0, size - limit);
            List<ServerEventPayload> result = new ArrayList<>(Math.min(limit, size));
            int idx = 0;
            for (ServerEventPayload item : history) {
                if (idx >= skip) {
                    result.add(new ServerEventPayload(
                            item.getEventId(),
                            item.getType(),
                            item.getTimestamp(),
                            item.getSummary(),
                            item.getData()
                    ));
                }
                idx++;
            }
            return result;
        }
    }

    @Override
    public int getSubscriberCount() {
        return emitters.size();
    }

    @Override
    public void clearHistory() {
        synchronized (history) {
            history.clear();
        }
    }

    /**
     * Convenience factory to construct and publish a {@link ServerEventPayload}.
     *
     * @param type    event type string
     * @param summary concise human-readable summary
     * @param data    optional structured JSON-safe payload map
     */
    public void publishEvent(String type, String summary, Map<String, Object> data) {
        publish(new ServerEventPayload(null, type, System.currentTimeMillis(), summary, data));
    }

    private void handleKernelEvent(KernelEvent event) {
        if (event == null || event.getType() == null) {
            return;
        }
        KernelEventType kernelType = event.getType();
        Map<String, Object> safeData = new LinkedHashMap<>();
        safeData.put("source", "kernel");

        for (Map.Entry<String, Object> entry : event.getAttributes().entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            if (value == null) {
                continue;
            }
            if (value instanceof LiveTask) {
                LiveTask t = (LiveTask) value;
                safeData.put("taskId", t.getId());
                safeData.put("title", t.getTitle());
                safeData.put("status", t.getLiveStatus());
            } else if (value instanceof LiveParticipant) {
                LiveParticipant p = (LiveParticipant) value;
                safeData.put("participantId", p.getId());
                safeData.put("name", p.getName());
                safeData.put("kind", p.getKind());
            } else if (value instanceof String || value instanceof Number || value instanceof Boolean) {
                safeData.put(key, value);
            } else if (value instanceof Collection<?>) {
                Collection<?> col = (Collection<?>) value;
                safeData.put(key + "Count", Integer.valueOf(col.size()));
            }
        }

        String summary = buildKernelSummary(kernelType, safeData);
        publish(new ServerEventPayload(
                null,
                kernelType.name(),
                event.getTimestamp(),
                summary,
                safeData
        ));
    }

    private static String buildKernelSummary(KernelEventType type, Map<String, Object> data) {
        switch (type) {
            case TASK_SUBMITTED:
                return "Kernel registered task " + String.valueOf(data.getOrDefault("taskId", ""));
            case PARTICIPANT_REGISTERED:
                return "Participant registered: " + String.valueOf(data.getOrDefault("participantId", ""));
            case TASK_ASSIGNED:
                return "Kernel assigned task " + String.valueOf(data.getOrDefault("taskId", ""))
                        + " using " + String.valueOf(data.getOrDefault("algorithm", "kernel"));
            case SUBMISSION_RECEIVED:
                return "Submission received for task " + String.valueOf(data.getOrDefault("taskId", ""));
            case QUALITY_EVALUATED:
                return "Kernel TRO quality evaluated for task " + String.valueOf(data.getOrDefault("taskId", ""));
            case REWARD_ALLOCATED:
                return "Kernel rewards allocated for task " + String.valueOf(data.getOrDefault("taskId", ""));
            default:
                return "Kernel event: " + type.name();
        }
    }
}
