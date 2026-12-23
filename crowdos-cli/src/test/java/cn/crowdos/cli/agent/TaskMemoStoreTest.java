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
package cn.crowdos.cli.agent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TaskMemoStoreTest {

    @Test
    void shouldPersistReloadRecallSimilarAndTrackHitCount(@TempDir Path tempDir) {
        Path memoFile = tempDir.resolve(".crowdos").resolve("memo.json");
        TaskMemoStore store = new TaskMemoStore(memoFile);
        assertEquals(0, store.size());

        TaskMemoEntry robustEntry = store.record(
                "recommend robust algorithm for worker dropout stress",
                "recommend_algorithm",
                Collections.singleton("reliability"),
                "ROBUST_STRESS",
                "RobustTA",
                Collections.singletonList("crowdos_list_algorithms"),
                "Recommended RobustTA for high dropout risk."
        );
        store.record(
                "DAG workflow task graph dependency scheduling",
                "recommend_algorithm",
                Collections.singleton("workflow"),
                "DAG_WORKFLOW",
                "CompactDAG",
                Collections.singletonList("crowdos_list_algorithms"),
                "Recommended CompactDAG for DAG dependencies."
        );

        assertTrue(Files.exists(memoFile));
        assertEquals(2, store.size());
        assertEquals(1, robustEntry.getHitCount());

        // Reload in a brand-new TaskMemoStore instance
        TaskMemoStore reloaded = new TaskMemoStore(memoFile);
        assertEquals(2, reloaded.size());

        // Bilingual similarity recall: Chinese robust/dropout query matches English robust memo
        List<TaskMemoStore.MemoMatch> matches = reloaded.findSimilar("推荐抗爽约的鲁棒可靠算法", 0.15);
        assertFalse(matches.isEmpty());
        assertEquals("RobustTA", matches.get(0).getEntry().getRecommendedAlgorithm());

        // recallBest increments hitCount and persists
        Optional<TaskMemoStore.MemoMatch> recalled = reloaded.recallBest("recommend robust worker dropout", 0.25);
        assertTrue(recalled.isPresent());
        assertEquals("RobustTA", recalled.get().getEntry().getRecommendedAlgorithm());
        assertEquals(2, recalled.get().getEntry().getHitCount());

        // Reload again to confirm incremented hitCount survived persistence
        TaskMemoStore reloadedAgain = new TaskMemoStore(memoFile);
        TaskMemoEntry persistedRobust = null;
        for (TaskMemoEntry entry : reloadedAgain.listAll()) {
            if ("RobustTA".equals(entry.getRecommendedAlgorithm())) {
                persistedRobust = entry;
            }
        }
        assertTrue(persistedRobust != null);
        assertEquals(2, persistedRobust.getHitCount());
    }

    @Test
    void shouldDeduplicateIdenticalRecordAndIncrementHitCount(@TempDir Path tempDir) {
        Path memoFile = tempDir.resolve("memo.json");
        TaskMemoStore store = new TaskMemoStore(memoFile);

        store.record(
                "benchmark RobustTA on ROBUST_STRESS",
                "run_benchmark",
                Collections.singleton("benchmark"),
                "ROBUST_STRESS",
                "RobustTA",
                Arrays.asList("crowdos_generate_scenario", "crowdos_run_benchmark"),
                "Run 1"
        );
        TaskMemoEntry second = store.record(
                "benchmark RobustTA on ROBUST_STRESS",
                "run_benchmark",
                Collections.singleton("benchmark"),
                "ROBUST_STRESS",
                "RobustTA",
                Arrays.asList("crowdos_generate_scenario", "crowdos_run_benchmark"),
                "Run 2"
        );

        assertEquals(1, store.size());
        assertEquals(2, second.getHitCount());
        assertEquals("Run 2", second.getSummary());
    }
}
