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
package cn.crowdos.server.service;

import cn.crowdos.kernel.InterruptManager;
import cn.crowdos.server.model.V15Models;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * OS Kernel {@link InterruptManager} SLA Watchdog service for CrowdOS v1.5.0:
 * supports explicit task interruption and periodic automated SLA sweeps detecting expired
 * deadlines, offline assignees, and critically low-battery nodes (&le; 5%), triggering
 * release, requeue, auto-redispatch, SSE notifications, and webhook alerts.
 */
@Service
public class TaskSlaWatchdogService {

    private static final Logger LOGGER = LoggerFactory.getLogger(TaskSlaWatchdogService.class);

    private final LiveCrowdServiceImpl liveCrowdService;

    @Autowired
    public TaskSlaWatchdogService(LiveCrowdServiceImpl liveCrowdService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
    }

    /**
     * Exposes the active kernel {@link InterruptManager}.
     *
     * @return kernel interrupt manager
     */
    public InterruptManager getInterruptManager() {
        return liveCrowdService.getKernel().getInterruptManager();
    }

    /**
     * Explicitly interrupts a task via kernel {@link InterruptManager}, releasing assignees
     * and optionally requeuing and auto-redispatching to healthy alternative workers.
     *
     * @param taskId  target task identifier
     * @param request optional interrupt parameters
     * @return interrupt and reassignment result
     */
    public V15Models.InterruptTaskResponse interruptTask(
            String taskId,
            V15Models.InterruptTaskRequest request) {
        V15Models.InterruptTaskRequest effective = request != null ? request : new V15Models.InterruptTaskRequest();
        return liveCrowdService.interruptAndReassignTask(taskId, effective);
    }

    /**
     * Scans all {@code IN_PROGRESS} tasks for SLA violations (expired {@code expiresAt},
     * offline/disabled assignees, or battery &le; 5%) and interrupts/reassigns them via
     * kernel {@link InterruptManager}.
     *
     * @return SLA sweep summary
     */
    public V15Models.SlaSweepResponse runSlaSweep() {
        return liveCrowdService.sweepSlaViolations();
    }

    /**
     * Periodic background SLA watchdog sweeping every 30 seconds.
     */
    @Scheduled(fixedDelay = 30_000L, initialDelay = 30_000L)
    public void scheduledSlaSweep() {
        try {
            V15Models.SlaSweepResponse sweep = runSlaSweep();
            if (sweep.getInterruptedCount() > 0) {
                LOGGER.info(
                        "SLA watchdog interrupted {} task(s) (redispatched {}) out of {} IN_PROGRESS checked",
                        sweep.getInterruptedCount(),
                        sweep.getRedispatchedCount(),
                        sweep.getCheckedTasks()
                );
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("Scheduled SLA watchdog sweep encountered an error: {}", ex.getMessage());
        }
    }
}
