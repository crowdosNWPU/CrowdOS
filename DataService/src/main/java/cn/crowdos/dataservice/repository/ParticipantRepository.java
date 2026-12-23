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

import java.util.List;
import java.util.Optional;

/**
 * Repository contract for storing and querying {@link ParticipantRecord} entities.
 */
public interface ParticipantRepository {

    /**
     * Inserts or updates a participant record keyed by {@code record.getParticipantId()}.
     *
     * @param record participant record to persist (non-null, non-blank {@code participantId})
     * @return persisted record copy
     */
    ParticipantRecord save(ParticipantRecord record);

    /**
     * Looks up a participant record by its unique identifier.
     *
     * @param participantId participant identifier
     * @return matching participant record if present
     */
    Optional<ParticipantRecord> findById(String participantId);

    /**
     * Returns all stored participant records.
     *
     * @return snapshot list of all participant records
     */
    List<ParticipantRecord> findAll();

    /**
     * Deletes a participant record by identifier.
     *
     * @param participantId participant identifier
     * @return {@code true} if a record existed and was removed
     */
    boolean deleteById(String participantId);

    /**
     * Returns the total number of stored participant records.
     *
     * @return stored record count
     */
    long count();
}
