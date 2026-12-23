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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable lifecycle event published on {@link KernelEventBus}.
 */
public final class KernelEvent {

    private final KernelEventType type;
    private final long timestamp;
    private final Object source;
    private final Map<String, Object> attributes;

    public KernelEvent(KernelEventType type, Object source) {
        this(type, source, Collections.<String, Object>emptyMap(), System.currentTimeMillis());
    }

    public KernelEvent(KernelEventType type, Object source, Map<String, Object> attributes) {
        this(type, source, attributes, System.currentTimeMillis());
    }

    public KernelEvent(KernelEventType type, Object source, Map<String, Object> attributes, long timestamp) {
        if (type == null) {
            throw new IllegalArgumentException("Event type must not be null");
        }
        this.type = type;
        this.source = source;
        this.timestamp = timestamp;
        if (attributes == null || attributes.isEmpty()) {
            this.attributes = Collections.emptyMap();
        } else {
            this.attributes = Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
        }
    }

    public KernelEventType getType() {
        return type;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public Object getSource() {
        return source;
    }

    public Map<String, Object> getAttributes() {
        return attributes;
    }

    public Object getAttribute(String key) {
        return attributes.get(key);
    }

    public <T> T getAttribute(String key, Class<T> expectedType) {
        if (expectedType == null) {
            return null;
        }
        Object value = attributes.get(key);
        return expectedType.isInstance(value) ? expectedType.cast(value) : null;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof KernelEvent)) return false;
        KernelEvent that = (KernelEvent) o;
        return timestamp == that.timestamp
                && type == that.type
                && Objects.equals(source, that.source)
                && Objects.equals(attributes, that.attributes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, timestamp, source, attributes);
    }

    @Override
    public String toString() {
        return "KernelEvent{"
                + "type=" + type
                + ", timestamp=" + timestamp
                + ", source=" + source
                + ", attributes=" + attributes
                + '}';
    }
}
