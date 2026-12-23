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

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe in-memory {@link SubmissionRepository} backed by {@link ConcurrentHashMap}
 * and per-task {@link CopyOnWriteArrayList} buckets.
 */
public class InMemorySubmissionRepository implements SubmissionRepository {

    private final ConcurrentHashMap<String, CopyOnWriteArrayList<TaskSubmission>> submissionsByTask =
            new ConcurrentHashMap<>();

    @Override
    public TaskSubmission save(TaskSubmission submission) {
        TaskSubmission copy = validateAndCopy(submission);
        CopyOnWriteArrayList<TaskSubmission> bucket = submissionsByTask.computeIfAbsent(
                copy.getTaskId(),
                k -> new CopyOnWriteArrayList<TaskSubmission>()
        );
        bucket.add(copy);
        return copySubmission(copy);
    }

    @Override
    public List<TaskSubmission> findByTaskId(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return Collections.emptyList();
        }
        CopyOnWriteArrayList<TaskSubmission> bucket = submissionsByTask.get(taskId.trim());
        if (bucket == null || bucket.isEmpty()) {
            return Collections.emptyList();
        }
        List<TaskSubmission> result = new ArrayList<>(bucket.size());
        for (TaskSubmission submission : bucket) {
            result.add(copySubmission(submission));
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public List<TaskSubmission> findByParticipantId(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String normalizedId = participantId.trim();
        List<TaskSubmission> result = new ArrayList<>();
        for (CopyOnWriteArrayList<TaskSubmission> bucket : submissionsByTask.values()) {
            for (TaskSubmission submission : bucket) {
                if (normalizedId.equals(submission.getParticipantId())) {
                    result.add(copySubmission(submission));
                }
            }
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public List<TaskSubmission> findAll() {
        List<TaskSubmission> result = new ArrayList<>();
        for (CopyOnWriteArrayList<TaskSubmission> bucket : submissionsByTask.values()) {
            for (TaskSubmission submission : bucket) {
                result.add(copySubmission(submission));
            }
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public int deleteByTaskId(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return 0;
        }
        CopyOnWriteArrayList<TaskSubmission> removed = submissionsByTask.remove(taskId.trim());
        return removed == null ? 0 : removed.size();
    }

    @Override
    public long count() {
        long total = 0L;
        for (CopyOnWriteArrayList<TaskSubmission> bucket : submissionsByTask.values()) {
            total += bucket.size();
        }
        return total;
    }

    /**
     * Removes all submissions from the in-memory store.
     */
    public void clear() {
        submissionsByTask.clear();
    }

    static TaskSubmission validateAndCopy(TaskSubmission submission) {
        if (submission == null) {
            throw new IllegalArgumentException("TaskSubmission must not be null");
        }
        String taskId = InMemoryTaskRepository.normalizeId(submission.getTaskId(), "taskId");
        String participantId = InMemoryTaskRepository.normalizeId(submission.getParticipantId(), "participantId");
        Double numeric = submission.getNumericValue();
        if (numeric != null && (Double.isNaN(numeric) || Double.isInfinite(numeric))) {
            throw new IllegalArgumentException("numericValue must be finite, got: " + numeric);
        }
        return new TaskSubmission(
                taskId,
                participantId,
                numeric,
                submission.getCategoryValue(),
                submission.getPayload(),
                submission.getTimestamp()
        );
    }

    static TaskSubmission copySubmission(TaskSubmission submission) {
        return new TaskSubmission(
                submission.getTaskId(),
                submission.getParticipantId(),
                submission.getNumericValue(),
                submission.getCategoryValue(),
                submission.getPayload(),
                submission.getTimestamp()
        );
    }
}
