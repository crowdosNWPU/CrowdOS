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
 * Thread-safe in-memory {@link ParticipantRepository} backed by a {@link ConcurrentHashMap}.
 */
public class InMemoryParticipantRepository implements ParticipantRepository {

    private final ConcurrentHashMap<String, ParticipantRecord> store = new ConcurrentHashMap<>();

    @Override
    public ParticipantRecord save(ParticipantRecord record) {
        if (record == null) {
            throw new IllegalArgumentException("ParticipantRecord must not be null");
        }
        String participantId = InMemoryTaskRepository.normalizeId(record.getParticipantId(), "participantId");
        ParticipantRecord copy = record.copy();
        copy.setParticipantId(participantId);
        store.put(participantId, copy);
        return copy.copy();
    }

    @Override
    public Optional<ParticipantRecord> findById(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return Optional.empty();
        }
        ParticipantRecord found = store.get(participantId.trim());
        return found == null ? Optional.<ParticipantRecord>empty() : Optional.of(found.copy());
    }

    @Override
    public List<ParticipantRecord> findAll() {
        List<ParticipantRecord> result = new ArrayList<>(store.size());
        for (ParticipantRecord record : store.values()) {
            result.add(record.copy());
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public boolean deleteById(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return false;
        }
        return store.remove(participantId.trim()) != null;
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
}
