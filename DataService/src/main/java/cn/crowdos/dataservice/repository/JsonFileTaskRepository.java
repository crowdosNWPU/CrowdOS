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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Zero-external-DB JSON file-backed implementation of {@link TaskRepository}.
 *
 * <p>Persists {@link TaskRecord} entries into {@code tasks.json} inside the configured directory
 * using Jackson and reloads them automatically on startup.</p>
 */
public class JsonFileTaskRepository implements TaskRepository {

    public static final String DEFAULT_FILE_NAME = "tasks.json";

    private static final TypeReference<List<TaskRecord>> LIST_TYPE =
            new TypeReference<List<TaskRecord>>() {};

    private final Path storageFile;
    private final ObjectMapper objectMapper;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, TaskRecord> cache = new LinkedHashMap<>();

    public JsonFileTaskRepository(Path storageDirectory) {
        this(storageDirectory, JsonFileStorageSupport.createDefaultObjectMapper());
    }

    public JsonFileTaskRepository(File storageDirectory) {
        this(storageDirectory == null ? null : storageDirectory.toPath(),
                JsonFileStorageSupport.createDefaultObjectMapper());
    }

    public JsonFileTaskRepository(Path storageDirectory, ObjectMapper objectMapper) {
        if (objectMapper == null) {
            throw new IllegalArgumentException("objectMapper must not be null");
        }
        this.storageFile = JsonFileStorageSupport.resolveStorageFile(storageDirectory, DEFAULT_FILE_NAME);
        this.objectMapper = objectMapper;
        reload();
    }

    /**
     * Reloads the in-memory cache from the backing JSON file on disk.
     */
    public void reload() {
        lock.writeLock().lock();
        try {
            cache.clear();
            List<TaskRecord> loaded = JsonFileStorageSupport.readIfExists(objectMapper, storageFile, LIST_TYPE);
            if (loaded != null) {
                for (TaskRecord record : loaded) {
                    if (record != null && record.getTaskId() != null && !record.getTaskId().trim().isEmpty()) {
                        String id = record.getTaskId().trim();
                        TaskRecord copy = record.copy();
                        copy.setTaskId(id);
                        cache.put(id, copy);
                    }
                }
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    public Path getStorageFile() {
        return storageFile;
    }

    @Override
    public TaskRecord save(TaskRecord record) {
        if (record == null) {
            throw new IllegalArgumentException("TaskRecord must not be null");
        }
        String id = InMemoryTaskRepository.normalizeId(record.getTaskId(), "taskId");
        TaskRecord copy = record.copy();
        copy.setTaskId(id);
        lock.writeLock().lock();
        try {
            cache.put(id, copy);
            persistLocked();
            return copy.copy();
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public Optional<TaskRecord> findById(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return Optional.empty();
        }
        lock.readLock().lock();
        try {
            TaskRecord found = cache.get(taskId.trim());
            return found == null ? Optional.<TaskRecord>empty() : Optional.of(found.copy());
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public List<TaskRecord> findAll() {
        lock.readLock().lock();
        try {
            List<TaskRecord> result = new ArrayList<>(cache.size());
            for (TaskRecord record : cache.values()) {
                result.add(record.copy());
            }
            return Collections.unmodifiableList(result);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public boolean deleteById(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return false;
        }
        lock.writeLock().lock();
        try {
            TaskRecord removed = cache.remove(taskId.trim());
            if (removed != null) {
                persistLocked();
                return true;
            }
            return false;
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public long count() {
        lock.readLock().lock();
        try {
            return cache.size();
        } finally {
            lock.readLock().unlock();
        }
    }

    private void persistLocked() {
        JsonFileStorageSupport.writeAtomically(objectMapper, storageFile, new ArrayList<>(cache.values()));
    }
}
