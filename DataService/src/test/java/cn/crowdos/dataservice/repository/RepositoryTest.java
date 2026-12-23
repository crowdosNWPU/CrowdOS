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

import cn.crowdos.kernel.constraint.BudgetCondition;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.ReliabilityCondition;
import cn.crowdos.kernel.constraint.SkillSetCondition;
import cn.crowdos.kernel.constraint.SkillSetConstraint;
import cn.crowdos.kernel.resource.AbstractParticipant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.resource.ability;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositoryTest {

    static class RichParticipant extends AbstractParticipant {
        @ability
        Coordinate location;
        @ability
        SkillSetCondition skills;
        @ability
        ReliabilityCondition reliability;
        @ability
        BudgetCondition budget;

        RichParticipant(Coordinate location, SkillSetCondition skills,
                        ReliabilityCondition reliability, BudgetCondition budget) {
            this.status = ParticipantStatus.AVAILABLE;
            this.location = location;
            this.skills = skills;
            this.reliability = reliability;
            this.budget = budget;
        }
    }

    @Test
    void inMemoryTaskRepositoryCrudAndDefensiveCopy() {
        InMemoryTaskRepository repo = new InMemoryTaskRepository();
        assertEquals(0L, repo.count());
        assertFalse(repo.findById("t1").isPresent());

        TaskRecord t1 = new TaskRecord("t1", "READY");
        t1.setName("Air Quality Sensing");
        t1.setLatitude(34.24);
        t1.setLongitude(108.91);
        t1.setBudget(50.0);
        t1.setRequiredSkills(Arrays.asList("pm25", "gps"));
        Map<String, Object> meta = new HashMap<>();
        meta.put("zone", "campus-west");
        t1.setMetadata(meta);

        TaskRecord saved = repo.save(t1);
        assertEquals(1L, repo.count());
        assertEquals("Air Quality Sensing", saved.getName());

        // Mutating caller's object should not corrupt stored state
        t1.setStatus("CORRUPTED");
        t1.getRequiredSkills().add("injected");
        Optional<TaskRecord> loaded = repo.findById("t1");
        assertTrue(loaded.isPresent());
        assertEquals("READY", loaded.get().getStatus());
        assertEquals(Arrays.asList("pm25", "gps"), loaded.get().getRequiredSkills());

        // Update existing task
        TaskRecord updated = loaded.get();
        updated.setStatus("FINISHED");
        repo.save(updated);
        assertEquals(1L, repo.count());
        assertEquals("FINISHED", repo.findById("t1").get().getStatus());

        // Save second task & list all
        repo.save(new TaskRecord("t2", "IN_PROGRESS"));
        assertEquals(2L, repo.count());
        assertEquals(2, repo.findAll().size());

        // Delete
        assertTrue(repo.deleteById("t1"));
        assertFalse(repo.deleteById("t1"));
        assertEquals(1L, repo.count());
        assertFalse(repo.findById("t1").isPresent());

        assertThrows(IllegalArgumentException.class, () -> repo.save(null));
        assertThrows(IllegalArgumentException.class, () -> repo.save(new TaskRecord("  ", "READY")));
    }

    @Test
    void inMemoryParticipantRepositoryCrud() {
        InMemoryParticipantRepository repo = new InMemoryParticipantRepository();
        ParticipantRecord p1 = new ParticipantRecord("w1", "AVAILABLE");
        p1.setLatitude(34.25);
        p1.setLongitude(108.92);
        p1.setSkills(Arrays.asList("camera", "audio"));
        p1.setReliability(0.92);
        p1.setBidCost(12.5);
        p1.setCredibility(3);
        p1.setTrusted(true);

        repo.save(p1);
        assertEquals(1L, repo.count());
        Optional<ParticipantRecord> found = repo.findById("w1");
        assertTrue(found.isPresent());
        assertEquals(0.92, found.get().getReliability(), 1e-9);
        assertTrue(found.get().isTrusted());
        assertEquals(3, found.get().getCredibility());

        assertTrue(repo.deleteById("w1"));
        assertFalse(repo.deleteById("missing"));
        assertEquals(0L, repo.count());
    }

    @Test
    void inMemorySubmissionRepositoryCrudAndConcurrency() throws Exception {
        InMemorySubmissionRepository repo = new InMemorySubmissionRepository();
        repo.save(TaskSubmission.numeric("t1", "w1", 24.5, 1000L));
        repo.save(TaskSubmission.numeric("t1", "w2", 24.8, 1001L));
        repo.save(TaskSubmission.categorical("t2", "w1", "sunny", 1002L));

        assertEquals(3L, repo.count());
        assertEquals(2, repo.findByTaskId("t1").size());
        assertEquals(2, repo.findByParticipantId("w1").size());
        assertEquals(1, repo.findByParticipantId("w2").size());
        assertEquals(3, repo.findAll().size());

        int deleted = repo.deleteByTaskId("t1");
        assertEquals(2, deleted);
        assertEquals(0, repo.deleteByTaskId("t1"));
        assertEquals(1L, repo.count());
        assertTrue(repo.findByTaskId("t1").isEmpty());

        // Concurrent saves across threads
        int threads = 4;
        int perThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch latch = new CountDownLatch(threads);
        for (int t = 0; t < threads; t++) {
            final int threadIdx = t;
            pool.submit(() -> {
                try {
                    for (int i = 0; i < perThread; i++) {
                        repo.save(TaskSubmission.numeric("concurrent-task", "w-" + threadIdx + "-" + i, i, 2000L + i));
                    }
                } finally {
                    latch.countDown();
                }
            });
        }
        assertTrue(latch.await(10, TimeUnit.SECONDS));
        pool.shutdown();
        assertEquals(threads * perThread, repo.findByTaskId("concurrent-task").size());
    }

    @Test
    void jsonFileTaskRepositoryPersistsAndReloads(@TempDir Path tempDir) {
        JsonFileTaskRepository repo1 = new JsonFileTaskRepository(tempDir);
        assertEquals(0L, repo1.count());

        TaskRecord t1 = new TaskRecord("task-101", "READY");
        t1.setName("Noise Monitoring");
        t1.setDistributionType("ASSIGNMENT");
        t1.setLatitude(34.03);
        t1.setLongitude(108.76);
        t1.setBudget(120.0);
        t1.setRequiredSkills(Arrays.asList("microphone", "gps"));
        t1.getMetadata().put("priority", "high");

        TaskRecord t2 = new TaskRecord("task-102", "IN_PROGRESS");
        t2.setName("Traffic Tagging");

        repo1.save(t1);
        repo1.save(t2);
        assertTrue(Files.exists(tempDir.resolve(JsonFileTaskRepository.DEFAULT_FILE_NAME)));
        assertEquals(2L, repo1.count());

        // Reload in a brand new repository instance pointing at the same directory
        JsonFileTaskRepository repo2 = new JsonFileTaskRepository(tempDir);
        assertEquals(2L, repo2.count());
        Optional<TaskRecord> reloaded1 = repo2.findById("task-101");
        assertTrue(reloaded1.isPresent());
        assertEquals("Noise Monitoring", reloaded1.get().getName());
        assertEquals(120.0, reloaded1.get().getBudget(), 1e-9);
        assertEquals(Arrays.asList("microphone", "gps"), reloaded1.get().getRequiredSkills());
        assertEquals("high", reloaded1.get().getMetadata().get("priority"));

        // Delete in repo2 and verify persisted deletion on repo3
        assertTrue(repo2.deleteById("task-102"));
        JsonFileTaskRepository repo3 = new JsonFileTaskRepository(tempDir);
        assertEquals(1L, repo3.count());
        assertFalse(repo3.findById("task-102").isPresent());
        assertTrue(repo3.findById("task-101").isPresent());
    }

    @Test
    void jsonFileParticipantRepositoryPersistsAndReloads(@TempDir Path tempDir) {
        JsonFileParticipantRepository repo1 = new JsonFileParticipantRepository(tempDir);

        ParticipantRecord p1 = new ParticipantRecord("p-alpha", "AVAILABLE");
        p1.setLatitude(34.24);
        p1.setLongitude(108.91);
        p1.setSkills(Arrays.asList("temperature", "humidity"));
        p1.setReliability(0.95);
        p1.setBidCost(8.5);
        p1.setCredibility(5);
        p1.setTrusted(true);

        ParticipantRecord p2 = new ParticipantRecord("p-beta", "BUSY");
        p2.setCredibility(-1);
        p2.setTrusted(false);

        repo1.save(p1);
        repo1.save(p2);
        assertTrue(Files.exists(tempDir.resolve(JsonFileParticipantRepository.DEFAULT_FILE_NAME)));

        JsonFileParticipantRepository repo2 = new JsonFileParticipantRepository(tempDir);
        assertEquals(2L, repo2.count());
        ParticipantRecord reloaded = repo2.findById("p-alpha").orElse(null);
        assertNotNull(reloaded);
        assertEquals(0.95, reloaded.getReliability(), 1e-9);
        assertEquals(8.5, reloaded.getBidCost(), 1e-9);
        assertEquals(5, reloaded.getCredibility());
        assertTrue(reloaded.isTrusted());
        assertEquals(Arrays.asList("temperature", "humidity"), reloaded.getSkills());

        assertTrue(repo2.deleteById("p-beta"));
        JsonFileParticipantRepository repo3 = new JsonFileParticipantRepository(tempDir);
        assertEquals(1L, repo3.count());
        assertFalse(repo3.findById("p-beta").isPresent());
    }

    @Test
    void jsonFileSubmissionRepositoryPersistsAndReloads(@TempDir Path tempDir) {
        JsonFileSubmissionRepository repo1 = new JsonFileSubmissionRepository(tempDir);

        repo1.save(TaskSubmission.numeric("t-num", "w1", 23.4, 10000L));
        repo1.save(TaskSubmission.numeric("t-num", "w2", 23.6, 10001L));
        repo1.save(new TaskSubmission("t-cat", "w1", null, "clear", "{\"note\":\"ok\"}", 10002L));

        assertTrue(Files.exists(tempDir.resolve(JsonFileSubmissionRepository.DEFAULT_FILE_NAME)));
        assertEquals(3L, repo1.count());

        JsonFileSubmissionRepository repo2 = new JsonFileSubmissionRepository(tempDir);
        assertEquals(3L, repo2.count());
        List<TaskSubmission> numSubs = repo2.findByTaskId("t-num");
        assertEquals(2, numSubs.size());
        assertEquals(23.4, numSubs.get(0).getNumericValue(), 1e-9);
        assertEquals(23.6, numSubs.get(1).getNumericValue(), 1e-9);

        List<TaskSubmission> w1Subs = repo2.findByParticipantId("w1");
        assertEquals(2, w1Subs.size());

        TaskSubmission catSub = repo2.findByTaskId("t-cat").get(0);
        assertEquals("clear", catSub.getCategoryValue());
        assertEquals("{\"note\":\"ok\"}", catSub.getPayload());

        assertEquals(2, repo2.deleteByTaskId("t-num"));
        JsonFileSubmissionRepository repo3 = new JsonFileSubmissionRepository(tempDir);
        assertEquals(1L, repo3.count());
        assertTrue(repo3.findByTaskId("t-num").isEmpty());
        assertEquals(1, repo3.findByTaskId("t-cat").size());
    }

    @Test
    void recordFactoryMethodsExtractKernelMetadata() {
        List<Constraint> constraints = Arrays.<Constraint>asList(
                new BudgetConstraint(75.0),
                new SkillSetConstraint("lidar", "gps")
        );
        Task task = new SimpleTask(constraints, Task.TaskDistributionType.ASSIGNMENT);
        TaskRecord taskRecord = TaskRecord.fromTask("task-kernel-1", task);
        assertEquals("task-kernel-1", taskRecord.getTaskId());
        assertEquals("READY", taskRecord.getStatus());
        assertEquals("ASSIGNMENT", taskRecord.getDistributionType());
        assertEquals(75.0, taskRecord.getBudget(), 1e-9);
        assertEquals(Arrays.asList("lidar", "gps"), taskRecord.getRequiredSkills());

        RichParticipant participant = new RichParticipant(
                new Coordinate(108.9, 34.2),
                new SkillSetCondition("lidar", "camera"),
                new ReliabilityCondition(0.88),
                new BudgetCondition(15.0)
        );
        ParticipantRecord pRecord = ParticipantRecord.fromParticipant("p-kernel-1", participant);
        assertEquals("p-kernel-1", pRecord.getParticipantId());
        assertEquals("AVAILABLE", pRecord.getStatus());
        assertEquals(34.2, pRecord.getLatitude(), 1e-9);
        assertEquals(108.9, pRecord.getLongitude(), 1e-9);
        assertEquals(Arrays.asList("lidar", "camera"), pRecord.getSkills());
        assertEquals(0.88, pRecord.getReliability(), 1e-9);
        assertEquals(15.0, pRecord.getBidCost(), 1e-9);
    }
}
