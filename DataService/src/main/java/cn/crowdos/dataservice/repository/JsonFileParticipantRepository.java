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
 * Zero-external-DB JSON file-backed implementation of {@link ParticipantRepository}.
 *
 * <p>Persists {@link ParticipantRecord} entries into {@code participants.json} inside the configured
 * directory using Jackson and reloads them automatically on startup.</p>
 */
public class JsonFileParticipantRepository implements ParticipantRepository {

    public static final String DEFAULT_FILE_NAME = "participants.json";

    private static final TypeReference<List<ParticipantRecord>> LIST_TYPE =
            new TypeReference<List<ParticipantRecord>>() {};

    private final Path storageFile;
    private final ObjectMapper objectMapper;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, ParticipantRecord> cache = new LinkedHashMap<>();

    public JsonFileParticipantRepository(Path storageDirectory) {
        this(storageDirectory, JsonFileStorageSupport.createDefaultObjectMapper());
    }

    public JsonFileParticipantRepository(File storageDirectory) {
        this(storageDirectory == null ? null : storageDirectory.toPath(),
                JsonFileStorageSupport.createDefaultObjectMapper());
    }

    public JsonFileParticipantRepository(Path storageDirectory, ObjectMapper objectMapper) {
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
            List<ParticipantRecord> loaded =
                    JsonFileStorageSupport.readIfExists(objectMapper, storageFile, LIST_TYPE);
            if (loaded != null) {
                for (ParticipantRecord record : loaded) {
                    if (record != null
                            && record.getParticipantId() != null
                            && !record.getParticipantId().trim().isEmpty()) {
                        String id = record.getParticipantId().trim();
                        ParticipantRecord copy = record.copy();
                        copy.setParticipantId(id);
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
    public ParticipantRecord save(ParticipantRecord record) {
        if (record == null) {
            throw new IllegalArgumentException("ParticipantRecord must not be null");
        }
        String id = InMemoryTaskRepository.normalizeId(record.getParticipantId(), "participantId");
        ParticipantRecord copy = record.copy();
        copy.setParticipantId(id);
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
    public Optional<ParticipantRecord> findById(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return Optional.empty();
        }
        lock.readLock().lock();
        try {
            ParticipantRecord found = cache.get(participantId.trim());
            return found == null ? Optional.<ParticipantRecord>empty() : Optional.of(found.copy());
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public List<ParticipantRecord> findAll() {
        lock.readLock().lock();
        try {
            List<ParticipantRecord> result = new ArrayList<>(cache.size());
            for (ParticipantRecord record : cache.values()) {
                result.add(record.copy());
            }
            return Collections.unmodifiableList(result);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public boolean deleteById(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return false;
        }
        lock.writeLock().lock();
        try {
            ParticipantRecord removed = cache.remove(participantId.trim());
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
