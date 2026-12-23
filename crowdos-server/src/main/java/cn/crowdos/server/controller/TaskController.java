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
package cn.crowdos.server.controller;

import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.DispatchRequest;
import cn.crowdos.server.model.DispatchResponse;
import cn.crowdos.server.model.EvaluateTaskRequest;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.service.LiveCrowdService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * REST controller managing live crowdsensing tasks, scheduling dispatch,
 * TRO quality evaluation, and participant task submissions.
 */
@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private final LiveCrowdService liveCrowdService;

    public TaskController(LiveCrowdService liveCrowdService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
    }

    /**
     * Lists all live tasks managed by the server.
     *
     * @return ordered list of task views
     */
    @GetMapping
    public List<LiveTaskView> listTasks() {
        return liveCrowdService.listTasks();
    }

    /**
     * Retrieves a single live task by identifier.
     *
     * @param taskId task identifier
     * @return task view
     */
    @GetMapping("/{taskId}")
    public LiveTaskView getTask(@PathVariable("taskId") String taskId) {
        return liveCrowdService.getTask(taskId);
    }

    /**
     * Creates a new live crowdsensing task and returns HTTP 201 Created.
     *
     * @param request task creation payload
     * @return 201 Created response containing the created task view
     */
    @PostMapping
    public ResponseEntity<LiveTaskView> createTask(@RequestBody CreateTaskRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Task creation request body must not be null");
        }
        LiveTaskView created = liveCrowdService.createTask(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Deletes a task by identifier or throws {@link NoSuchElementException} (HTTP 404) if absent.
     *
     * @param taskId task identifier
     * @return deletion confirmation {@code {taskId, deleted}}
     */
    @DeleteMapping("/{taskId}")
    public Map<String, Object> deleteTask(@PathVariable("taskId") String taskId) {
        boolean deleted = liveCrowdService.deleteTask(taskId);
        if (!deleted) {
            throw new NoSuchElementException("Task not found: " + taskId);
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("taskId", taskId);
        response.put("deleted", Boolean.TRUE);
        return response;
    }

    /**
     * Dispatches requested or ready live tasks using the active or requested scheduling algorithm.
     *
     * @param request optional dispatch payload (defaults to empty {@link DispatchRequest} when omitted)
     * @return dispatch summary and assignment edges
     */
    @PostMapping("/dispatch")
    public DispatchResponse dispatch(@RequestBody(required = false) DispatchRequest request) {
        DispatchRequest effective = (request != null) ? request : new DispatchRequest();
        return liveCrowdService.dispatch(effective);
    }

    /**
     * Evaluates submissions for a task via TRO quality evaluation and settles task rewards.
     *
     * @param taskId  task identifier
     * @param request optional evaluation payload (defaults to empty {@link EvaluateTaskRequest} when omitted)
     * @return evaluation response
     */
    @PostMapping("/{taskId}/evaluate")
    public EvaluateTaskResponse evaluateTask(
            @PathVariable("taskId") String taskId,
            @RequestBody(required = false) EvaluateTaskRequest request) {
        EvaluateTaskRequest effective = (request != null) ? request : new EvaluateTaskRequest();
        return liveCrowdService.evaluateTask(taskId, effective);
    }

    /**
     * Submits a participant sensing result for the specified task and returns HTTP 201 Created.
     *
     * @param taskId  task identifier
     * @param request submission payload
     * @return 201 Created response containing submission acknowledgement and optional evaluation
     */
    @PostMapping("/{taskId}/submissions")
    public ResponseEntity<SubmissionAckResponse> submitData(
            @PathVariable("taskId") String taskId,
            @RequestBody SubmitDataRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Submission request body must not be null");
        }
        SubmissionAckResponse ack = liveCrowdService.submitData(taskId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ack);
    }
}
