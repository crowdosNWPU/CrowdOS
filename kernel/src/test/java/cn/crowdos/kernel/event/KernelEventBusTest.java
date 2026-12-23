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
package cn.crowdos.kernel.event;

import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.UninitializedKernelException;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleParticipant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.system.resource.Mission;
import cn.crowdos.kernel.system.resource.MissionHistory;
import cn.crowdos.kernel.system.resource.MissionUpdateException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class KernelEventBusTest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testSubscribeUnsubscribeAndFaultIsolation() {
        Logger busLogger = Logger.getLogger(KernelEventBus.class.getName());
        Level previousLevel = busLogger.getLevel();
        busLogger.setLevel(Level.OFF);
        try {
            KernelEventBus bus = new KernelEventBus();
            List<KernelEvent> globalReceived = new ArrayList<>();
            List<KernelEvent> typedReceived = new ArrayList<>();

            KernelEventListener globalListener = globalReceived::add;
            KernelEventListener typedListener = typedReceived::add;
            KernelEventListener failingListener = event -> {
                throw new IllegalStateException("simulated listener error");
            };

            bus.subscribe(failingListener);
            bus.subscribe(globalListener);
            bus.subscribe(globalListener); // deduplicated
            bus.subscribe(KernelEventType.SUBMISSION_RECEIVED, typedListener);
            bus.subscribe(KernelEventType.SUBMISSION_RECEIVED, typedListener); // deduplicated

            assertEquals(2, bus.getGlobalListenerCount());
            assertEquals(1, bus.getListenerCount(KernelEventType.SUBMISSION_RECEIVED));
            assertEquals(3, bus.getListenerCount());

            TaskSubmission submission = TaskSubmission.numeric("task-1", "worker-1", 10.5, 1000L);
            bus.publish(KernelEventType.SUBMISSION_RECEIVED, submission, Collections.<String, Object>singletonMap("submission", submission));
            bus.publish(KernelEventType.QUALITY_EVALUATED, "report-1");

            // Failing listener must not prevent subsequent listeners from receiving events
            assertEquals(2, globalReceived.size());
            assertEquals(1, typedReceived.size());
            assertEquals(submission, typedReceived.get(0).getSource());
            assertEquals(submission, typedReceived.get(0).getAttribute("submission", TaskSubmission.class));
            assertNull(typedReceived.get(0).getAttribute("submission", Integer.class));

            bus.unsubscribe(KernelEventType.SUBMISSION_RECEIVED, typedListener);
            assertEquals(0, bus.getListenerCount(KernelEventType.SUBMISSION_RECEIVED));

            bus.unsubscribe(globalListener);
            bus.publish(KernelEventType.QUALITY_EVALUATED, "report-2");
            assertEquals(2, globalReceived.size());

            bus.clear();
            assertEquals(0, bus.getListenerCount());

            assertThrows(IllegalArgumentException.class, () -> bus.subscribe(null));
            assertThrows(IllegalArgumentException.class, () -> bus.subscribe(null, globalListener));
            assertThrows(IllegalArgumentException.class, () -> bus.subscribe(KernelEventType.TASK_SUBMITTED, null));
            assertThrows(IllegalArgumentException.class, () -> bus.publish(null));
            assertThrows(IllegalArgumentException.class, () -> new KernelEvent(null, "src"));
        } finally {
            busLogger.setLevel(previousLevel);
        }
    }

    @Test
    void testThreadSafeConcurrentPublishAndSubscribe() throws InterruptedException {
        KernelEventBus bus = new KernelEventBus();
        AtomicInteger receivedCount = new AtomicInteger(0);
        bus.subscribe(KernelEventType.SUBMISSION_RECEIVED, event -> receivedCount.incrementAndGet());

        int threads = 8;
        int eventsPerThread = 100;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(threads);

        for (int t = 0; t < threads; t++) {
            final int workerIdx = t;
            executor.submit(() -> {
                try {
                    startLatch.await();
                    KernelEventListener transientListener = e -> {
                    };
                    bus.subscribe(KernelEventType.SUBMISSION_RECEIVED, transientListener);
                    for (int i = 0; i < eventsPerThread; i++) {
                        bus.publish(KernelEventType.SUBMISSION_RECEIVED, "w-" + workerIdx + "-" + i);
                    }
                    bus.unsubscribe(KernelEventType.SUBMISSION_RECEIVED, transientListener);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        assertTrue(doneLatch.await(10, TimeUnit.SECONDS));
        executor.shutdownNow();

        assertEquals(threads * eventsPerThread, receivedCount.get());
        assertEquals(1, bus.getListenerCount(KernelEventType.SUBMISSION_RECEIVED));
    }

    @Test
    void testKernelPublishesLifecycleEventsEndToEnd() throws MissionUpdateException {
        List<KernelEvent> allEvents = new CopyOnWriteArrayList<>();
        List<KernelEvent> assignedEvents = new CopyOnWriteArrayList<>();
        List<KernelEvent> rewardEvents = new CopyOnWriteArrayList<>();

        KernelEventBus bus = kernel.getEventBus();
        assertNotNull(bus);
        bus.subscribe(allEvents::add);
        bus.subscribe(KernelEventType.TASK_ASSIGNED, assignedEvents::add);
        bus.subscribe(KernelEventType.REWARD_ALLOCATED, rewardEvents::add);

        SimpleParticipant p1 = new SimpleParticipant(new Coordinate(1, 1));
        SimpleParticipant p2 = new SimpleParticipant(new Coordinate(2, 2));
        kernel.registerParticipant(p1);
        kernel.registerParticipant(p2);

        Task task1 = new SimpleTask(
                Collections.singletonList(new POIConstraint(new Coordinate(0, 0), 10.0)),
                Task.TaskDistributionType.ASSIGNMENT
        );
        Task task2 = new SimpleTask(
                Collections.singletonList(new POIConstraint(new Coordinate(1, 1), 10.0)),
                Task.TaskDistributionType.ASSIGNMENT
        );
        kernel.submitTask(task1);
        kernel.submitTask(task2);

        // Single-task assignment
        List<Participant> singleAssigned = kernel.getTaskAssignmentScheme(task1);
        assertEquals(2, singleAssigned.size());

        // Batch assignment
        ArrayList<Task> batch = new ArrayList<>(Arrays.asList(task1, task2));
        List<List<Participant>> batchAssigned = kernel.getTaskAssignmentScheme(batch);
        assertEquals(2, batchAssigned.size());

        // Missing mission -> should NOT publish REWARD_ALLOCATED
        assertTrue(kernel.getTaskIncentiveAssignmentScheme(task1, 100.0).isEmpty());
        assertTrue(rewardEvents.isEmpty());

        // Valid mission -> should publish REWARD_ALLOCATED
        MissionHistory history = kernel.getSystemResourceCollection()
                .getResourceHandler(MissionHistory.class)
                .getResource();
        history.newMission(task1, Arrays.asList(p1, p2));
        Mission mission = history.getMissionsByTask(task1).get(0);
        mission.updateSubmit(p1);

        Map<Participant, Double> rewards = kernel.getTaskIncentiveAssignmentScheme(task1, 100.0);
        assertEquals(2, rewards.size());

        // Verify event counts and payloads
        long registeredCount = allEvents.stream()
                .filter(e -> e.getType() == KernelEventType.PARTICIPANT_REGISTERED).count();
        long submittedCount = allEvents.stream()
                .filter(e -> e.getType() == KernelEventType.TASK_SUBMITTED).count();
        assertEquals(2, registeredCount);
        assertEquals(2, submittedCount);

        // 1 from single assignment + 2 from batch assignment = 3 TASK_ASSIGNED events
        assertEquals(3, assignedEvents.size());
        assertEquals(task1, assignedEvents.get(0).getSource());
        assertEquals("DefaultAlgo", assignedEvents.get(0).getAttribute("algorithm", String.class));
        assertNotNull(assignedEvents.get(0).getAttribute("participants", List.class));

        assertEquals(1, rewardEvents.size());
        assertEquals(task1, rewardEvents.get(0).getSource());
        assertEquals(100.0, rewardEvents.get(0).getAttribute("totalRewards", Double.class), 1e-9);
        assertEquals(p1, rewardEvents.get(0).getAttribute("firstSubmitParticipant", Participant.class));
        assertEquals(2, rewardEvents.get(0).getAttribute("allocations", Map.class).size());
    }

    @Test
    void testGetEventBusRespectsUninitializedKernelGuard() {
        Kernel.shutdown();
        CrowdKernel uninitialized = Kernel.getKernel();
        assertThrows(UninitializedKernelException.class, uninitialized::getEventBus);
    }
}
