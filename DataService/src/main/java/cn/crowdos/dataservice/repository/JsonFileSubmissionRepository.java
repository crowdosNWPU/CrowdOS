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

import cn.crowdos.kernel.resource.TaskSubmission;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * Zero-external-DB JSON file-backed implementation of {@link SubmissionRepository}.
 *
 * <p>Persists {@link TaskSubmission} records into {@code submissions.json} inside the configured
 * directory using Jackson and reloads them automatically on startup.</p>
 */
public class JsonFileSubmissionRepository implements SubmissionRepository {

    public static final String DEFAULT_FILE_NAME = "submissions.json";

    private static final TypeReference<List<TaskSubmission>> LIST_TYPE =
            new TypeReference<List<TaskSubmission>>() {};

    private final Path storageFile;
    private final ObjectMapper objectMapper;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, List<TaskSubmission>> submissionsByTask = new LinkedHashMap<>();

    public JsonFileSubmissionRepository(Path storageDirectory) {
        this(storageDirectory, JsonFileStorageSupport.createDefaultObjectMapper());
    }

    public JsonFileSubmissionRepository(File storageDirectory) {
        this(storageDirectory == null ? null : storageDirectory.toPath(),
                JsonFileStorageSupport.createDefaultObjectMapper());
    }

    public JsonFileSubmissionRepository(Path storageDirectory, ObjectMapper objectMapper) {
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
            submissionsByTask.clear();
            List<TaskSubmission> loaded =
                    JsonFileStorageSupport.readIfExists(objectMapper, storageFile, LIST_TYPE);
            if (loaded != null) {
                for (TaskSubmission submission : loaded) {
                    if (submission != null
                            && submission.getTaskId() != null && !submission.getTaskId().trim().isEmpty()
                            && submission.getParticipantId() != null && !submission.getParticipantId().trim().isEmpty()) {
                        TaskSubmission copy = InMemorySubmissionRepository.validateAndCopy(submission);
                        List<TaskSubmission> bucket = submissionsByTask.computeIfAbsent(
                                copy.getTaskId(),
                                k -> new ArrayList<TaskSubmission>()
                        );
                        bucket.add(copy);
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
    public TaskSubmission save(TaskSubmission submission) {
        TaskSubmission copy = InMemorySubmissionRepository.validateAndCopy(submission);
        lock.writeLock().lock();
        try {
            List<TaskSubmission> bucket = submissionsByTask.computeIfAbsent(
                    copy.getTaskId(),
                    k -> new ArrayList<TaskSubmission>()
            );
            bucket.add(copy);
            persistLocked();
            return InMemorySubmissionRepository.copySubmission(copy);
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public List<TaskSubmission> findByTaskId(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return Collections.emptyList();
        }
        lock.readLock().lock();
        try {
            List<TaskSubmission> bucket = submissionsByTask.get(taskId.trim());
            if (bucket == null || bucket.isEmpty()) {
                return Collections.emptyList();
            }
            List<TaskSubmission> result = new ArrayList<>(bucket.size());
            for (TaskSubmission submission : bucket) {
                result.add(InMemorySubmissionRepository.copySubmission(submission));
            }
            return Collections.unmodifiableList(result);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public List<TaskSubmission> findByParticipantId(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String normalizedId = participantId.trim();
        lock.readLock().lock();
        try {
            List<TaskSubmission> result = new ArrayList<>();
            for (List<TaskSubmission> bucket : submissionsByTask.values()) {
                for (TaskSubmission submission : bucket) {
                    if (normalizedId.equals(submission.getParticipantId())) {
                        result.add(InMemorySubmissionRepository.copySubmission(submission));
                    }
                }
            }
            return Collections.unmodifiableList(result);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public List<TaskSubmission> findAll() {
        lock.readLock().lock();
        try {
            List<TaskSubmission> result = new ArrayList<>();
            for (List<TaskSubmission> bucket : submissionsByTask.values()) {
                for (TaskSubmission submission : bucket) {
                    result.add(InMemorySubmissionRepository.copySubmission(submission));
                }
            }
            return Collections.unmodifiableList(result);
        } finally {
            lock.readLock().unlock();
        }
    }

    @Override
    public int deleteByTaskId(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return 0;
        }
        lock.writeLock().lock();
        try {
            List<TaskSubmission> removed = submissionsByTask.remove(taskId.trim());
            if (removed != null && !removed.isEmpty()) {
                persistLocked();
                return removed.size();
            }
            return 0;
        } finally {
            lock.writeLock().unlock();
        }
    }

    @Override
    public long count() {
        lock.readLock().lock();
        try {
            long total = 0L;
            for (List<TaskSubmission> bucket : submissionsByTask.values()) {
                total += bucket.size();
            }
            return total;
        } finally {
            lock.readLock().unlock();
        }
    }

    private void persistLocked() {
        List<TaskSubmission> all = new ArrayList<>();
        for (List<TaskSubmission> bucket : submissionsByTask.values()) {
            all.addAll(bucket);
        }
        JsonFileStorageSupport.writeAtomically(objectMapper, storageFile, all);
    }
}
