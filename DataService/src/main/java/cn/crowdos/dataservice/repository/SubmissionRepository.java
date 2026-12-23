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

import java.util.List;

/**
 * Repository contract for storing and querying participant {@link TaskSubmission} entries.
 */
public interface SubmissionRepository {

    /**
     * Persists a task submission.
     *
     * @param submission task submission to store (non-null with non-blank {@code taskId} and {@code participantId})
     * @return persisted submission copy
     */
    TaskSubmission save(TaskSubmission submission);

    /**
     * Returns all submissions associated with a given task.
     *
     * @param taskId task identifier
     * @return snapshot list of submissions for the task (empty list if none)
     */
    List<TaskSubmission> findByTaskId(String taskId);

    /**
     * Returns all submissions produced by a given participant across all tasks.
     *
     * @param participantId participant identifier
     * @return snapshot list of submissions for the participant (empty list if none)
     */
    List<TaskSubmission> findByParticipantId(String participantId);

    /**
     * Returns all stored submissions across all tasks.
     *
     * @return snapshot list of all submissions
     */
    List<TaskSubmission> findAll();

    /**
     * Deletes all submissions associated with the given task.
     *
     * @param taskId task identifier
     * @return number of deleted submissions
     */
    int deleteByTaskId(String taskId);

    /**
     * Returns the total number of stored submissions.
     *
     * @return total submission count
     */
    long count();
}
