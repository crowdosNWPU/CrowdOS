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
package cn.crowdos.kernel.event;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Thread-safe publish-subscribe event bus for CrowdOS kernel lifecycle events.
 *
 * <p>Uses {@link CopyOnWriteArrayList} for lock-free iteration during event dispatch and isolates
 * listener runtime exceptions so one faulty observer cannot disrupt kernel operations or other listeners.</p>
 */
public class KernelEventBus {

    private static final Logger LOGGER = Logger.getLogger(KernelEventBus.class.getName());

    private final CopyOnWriteArrayList<KernelEventListener> globalListeners = new CopyOnWriteArrayList<>();
    private final ConcurrentHashMap<KernelEventType, CopyOnWriteArrayList<KernelEventListener>> typedListeners =
            new ConcurrentHashMap<>();

    /**
     * Subscribes a listener to receive all {@link KernelEventType} events.
     *
     * @param listener listener to register (non-null)
     */
    public void subscribe(KernelEventListener listener) {
        if (listener == null) {
            throw new IllegalArgumentException("Listener must not be null");
        }
        globalListeners.addIfAbsent(listener);
    }

    /**
     * Subscribes a listener to receive events of a specific {@link KernelEventType}.
     *
     * @param type     target event type (non-null)
     * @param listener listener to register (non-null)
     */
    public void subscribe(KernelEventType type, KernelEventListener listener) {
        if (type == null) {
            throw new IllegalArgumentException("Event type must not be null");
        }
        if (listener == null) {
            throw new IllegalArgumentException("Listener must not be null");
        }
        CopyOnWriteArrayList<KernelEventListener> listeners =
                typedListeners.computeIfAbsent(type, k -> new CopyOnWriteArrayList<KernelEventListener>());
        listeners.addIfAbsent(listener);
    }

    /**
     * Unsubscribes a listener from global subscriptions and all event-type subscriptions.
     *
     * @param listener listener to remove
     */
    public void unsubscribe(KernelEventListener listener) {
        if (listener == null) {
            return;
        }
        globalListeners.remove(listener);
        for (CopyOnWriteArrayList<KernelEventListener> listeners : typedListeners.values()) {
            listeners.remove(listener);
        }
    }

    /**
     * Unsubscribes a listener from a specific {@link KernelEventType}.
     *
     * @param type     target event type
     * @param listener listener to remove
     */
    public void unsubscribe(KernelEventType type, KernelEventListener listener) {
        if (type == null || listener == null) {
            return;
        }
        CopyOnWriteArrayList<KernelEventListener> listeners = typedListeners.get(type);
        if (listeners != null) {
            listeners.remove(listener);
        }
    }

    /**
     * Publishes an event synchronously to all global listeners and listeners subscribed to {@code event.getType()}.
     *
     * @param event event to publish (non-null)
     */
    public void publish(KernelEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("Event must not be null");
        }
        for (KernelEventListener listener : globalListeners) {
            dispatchSafely(listener, event);
        }
        CopyOnWriteArrayList<KernelEventListener> listeners = typedListeners.get(event.getType());
        if (listeners != null) {
            for (KernelEventListener listener : listeners) {
                dispatchSafely(listener, event);
            }
        }
    }

    /**
     * Convenience overload creating and publishing a {@link KernelEvent} with no extra attributes.
     *
     * @param type   event type
     * @param source event source object
     */
    public void publish(KernelEventType type, Object source) {
        publish(new KernelEvent(type, source));
    }

    /**
     * Convenience overload creating and publishing a {@link KernelEvent} with attributes.
     *
     * @param type       event type
     * @param source     event source object
     * @param attributes optional event attributes
     */
    public void publish(KernelEventType type, Object source, Map<String, Object> attributes) {
        publish(new KernelEvent(type, source, attributes));
    }

    private void dispatchSafely(KernelEventListener listener, KernelEvent event) {
        try {
            listener.onEvent(event);
        } catch (RuntimeException ex) {
            LOGGER.log(Level.WARNING, "KernelEventListener threw an exception while handling " + event.getType(), ex);
        }
    }

    /**
     * Removes all global and typed listener registrations.
     */
    public void clear() {
        globalListeners.clear();
        typedListeners.clear();
    }

    /**
     * Returns the number of listeners registered globally (receiving all event types).
     *
     * @return global listener count
     */
    public int getGlobalListenerCount() {
        return globalListeners.size();
    }

    /**
     * Returns the number of listeners registered specifically for the given {@link KernelEventType}.
     *
     * @param type event type
     * @return listener count for {@code type}
     */
    public int getListenerCount(KernelEventType type) {
        if (type == null) {
            return 0;
        }
        CopyOnWriteArrayList<KernelEventListener> listeners = typedListeners.get(type);
        return listeners == null ? 0 : listeners.size();
    }

    /**
     * Returns the total number of listener registrations across global and typed subscriptions.
     *
     * @return total listener registration count
     */
    public int getListenerCount() {
        int total = globalListeners.size();
        for (CopyOnWriteArrayList<KernelEventListener> listeners : typedListeners.values()) {
            total += listeners.size();
        }
        return total;
    }
}
