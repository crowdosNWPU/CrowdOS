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
 * limitations under the License.
 */
package cn.crowdos.server.controller;

import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.service.TaskSlaWatchdogService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

/**
 * REST controller exposing CrowdOS v1.5.0 Kernel {@code InterruptManager} task interruption
 * and SLA watchdog timeout/offline/low-battery sweeps.
 */
@RestController
@RequestMapping("/api/v1")
public class SlaInterruptController {

    private final TaskSlaWatchdogService watchdogService;

    @Autowired
    public SlaInterruptController(TaskSlaWatchdogService watchdogService) {
        this.watchdogService = Objects.requireNonNull(watchdogService, "watchdogService must not be null");
    }

    @PostMapping("/tasks/{taskId}/interrupt")
    public V15Models.InterruptTaskResponse interruptTask(
            @PathVariable("taskId") String taskId,
            @RequestBody(required = false) V15Models.InterruptTaskRequest request) {
        return watchdogService.interruptTask(taskId, request);
    }

    @PostMapping({"/tasks/sla-sweep", "/system/sla-sweep"})
    public V15Models.SlaSweepResponse runSlaSweep() {
        return watchdogService.runSlaSweep();
    }
}
