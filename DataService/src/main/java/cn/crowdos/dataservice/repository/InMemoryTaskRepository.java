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
package cn.crowdos.dataservice.repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory {@link TaskRepository} backed by a {@link ConcurrentHashMap}.
 */
public class InMemoryTaskRepository implements TaskRepository {

    private final ConcurrentHashMap<String, TaskRecord> store = new ConcurrentHashMap<>();

    @Override
    public TaskRecord save(TaskRecord record) {
        if (record == null) {
            throw new IllegalArgumentException("TaskRecord must not be null");
        }
        String taskId = normalizeId(record.getTaskId(), "taskId");
        TaskRecord copy = record.copy();
        copy.setTaskId(taskId);
        store.put(taskId, copy);
        return copy.copy();
    }

    @Override
    public Optional<TaskRecord> findById(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return Optional.empty();
        }
        TaskRecord found = store.get(taskId.trim());
        return found == null ? Optional.<TaskRecord>empty() : Optional.of(found.copy());
    }

    @Override
    public List<TaskRecord> findAll() {
        List<TaskRecord> result = new ArrayList<>(store.size());
        for (TaskRecord record : store.values()) {
            result.add(record.copy());
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public boolean deleteById(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return false;
        }
        return store.remove(taskId.trim()) != null;
    }

    @Override
    public long count() {
        return store.size();
    }

    /**
     * Removes all records from the in-memory store.
     */
    public void clear() {
        store.clear();
    }

    static String normalizeId(String id, String fieldName) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be null or blank");
        }
        return id.trim();
    }
}
