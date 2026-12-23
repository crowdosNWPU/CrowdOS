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
package cn.crowdos.dataservice.sensor;

import cn.crowdos.dataservice.repository.InMemorySubmissionRepository;
import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.kernel.sensor.SensorData;
import cn.crowdos.kernel.sensor.SensorManager;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SensorPipelineServiceTest {

    @Test
    void validatesInvalidInputsAndPhysicalValueRanges() {
        SensorPipelineService pipeline = new SensorPipelineService();
        pipeline.registerValueRange("temperature", -40.0, 85.0);

        assertTrue(pipeline.ingest(null).isInvalid());
        assertTrue(pipeline.ingest(new SensorData("", "temperature", 20.0f, 1000L)).isInvalid());
        assertTrue(pipeline.ingest(new SensorData("dev1", " ", 20.0f, 1000L)).isInvalid());
        assertTrue(pipeline.ingest(new SensorData("dev1", "temperature", Float.NaN, 1000L)).isInvalid());
        assertTrue(pipeline.ingest(new SensorData("dev1", "temperature", Float.POSITIVE_INFINITY, 1000L)).isInvalid());
        assertTrue(pipeline.ingest(new SensorData("dev1", "temperature", 20.0f, 0L)).isInvalid());
        assertTrue(pipeline.ingest(new SensorData("dev1", "temperature", 20.0f, -5L)).isInvalid());

        SensorIngestResult outOfRange = pipeline.ingest(new SensorData("dev1", "temperature", 150.0f, 1000L));
        assertTrue(outOfRange.isOutlier());
        assertFalse(outOfRange.isAccepted());
        assertEquals(0, pipeline.getHistorySize("dev1", "temperature"));

        SensorIngestResult valid = pipeline.ingest(new SensorData("dev1", "temperature", 22.5f, 1000L));
        assertTrue(valid.isAccepted());
        assertEquals(1, pipeline.getHistorySize("dev1", "temperature"));
    }

    @Test
    void filtersStatisticalOutliersForNoisyAndConstantStreams() {
        SensorPipelineService pipeline = new SensorPipelineService(100, 3.5, 4);

        // Noisy baseline stream
        List<SensorIngestResult> baseline = pipeline.ingestBatch(Arrays.asList(
                new SensorData("dev1", "pm25", 30.0f, 1000L),
                new SensorData("dev1", "pm25", 30.5f, 2000L),
                new SensorData("dev1", "pm25", 29.5f, 3000L),
                new SensorData("dev1", "pm25", 30.2f, 4000L)
        ));
        for (SensorIngestResult r : baseline) {
            assertTrue(r.isAccepted());
        }

        // Wild spike should be rejected as outlier
        SensorIngestResult spike = pipeline.ingest(new SensorData("dev1", "pm25", 999.0f, 5000L));
        assertTrue(spike.isOutlier());
        assertEquals(4, pipeline.getHistorySize("dev1", "pm25"));

        // Normal reading after rejected spike should still be accepted
        SensorIngestResult normal = pipeline.ingest(new SensorData("dev1", "pm25", 30.1f, 6000L));
        assertTrue(normal.isAccepted());
        assertEquals(5, pipeline.getHistorySize("dev1", "pm25"));

        // Constant stream (MAD == 0): slight natural jitter accepted, huge spike rejected
        pipeline.ingestBatch(Arrays.asList(
                new SensorData("dev2", "humidity", 50.0f, 1000L),
                new SensorData("dev2", "humidity", 50.0f, 2000L),
                new SensorData("dev2", "humidity", 50.0f, 3000L),
                new SensorData("dev2", "humidity", 50.0f, 4000L)
        ));
        assertTrue(pipeline.ingest(new SensorData("dev2", "humidity", 50.2f, 5000L)).isAccepted());
        assertTrue(pipeline.ingest(new SensorData("dev2", "humidity", 120.0f, 6000L)).isOutlier());
    }

    @Test
    void boundedHistoryEvictsOldestAndSummarizesTimeWindows() {
        SensorPipelineService pipeline = new SensorPipelineService(4, 10.0, 4);

        // Ingest 5 readings -> oldest (t=1000) evicted, retaining t=2000..5000
        pipeline.ingest(new SensorData("dev1", "noise", 40.0f, 1000L));
        pipeline.ingest(new SensorData("dev1", "noise", 42.0f, 2000L));
        pipeline.ingest(new SensorData("dev1", "noise", 46.0f, 4000L));
        pipeline.ingest(new SensorData("dev1", "noise", 44.0f, 3000L)); // out-of-order timestamp
        pipeline.ingest(new SensorData("dev1", "noise", 48.0f, 5000L));

        assertEquals(4, pipeline.getHistorySize("dev1", "noise"));

        // Window [2000, 4000] covers 42.0 (t=2000), 44.0 (t=3000), 46.0 (t=4000)
        SensorSummary windowSummary = pipeline.summarize("dev1", "noise", 2000L, 4000L);
        assertFalse(windowSummary.isEmpty());
        assertEquals(3, windowSummary.getCount());
        assertEquals(42.0, windowSummary.getMin(), 1e-6);
        assertEquals(46.0, windowSummary.getMax(), 1e-6);
        assertEquals(44.0, windowSummary.getMean(), 1e-6);
        // Latest in [2000, 4000] is t=4000 (46.0), even though t=3000 arrived later
        assertEquals(46.0, windowSummary.getLatest(), 1e-6);
        assertEquals(Long.valueOf(4000L), windowSummary.getLatestTimestamp());

        // Full summary
        SensorSummary allSummary = pipeline.summarizeAll("dev1", "noise");
        assertEquals(4, allSummary.getCount());
        assertEquals(48.0, allSummary.getLatest(), 1e-6);

        // Empty window
        SensorSummary emptySummary = pipeline.summarize("dev1", "noise", 9000L, 10000L);
        assertTrue(emptySummary.isEmpty());
        assertEquals(0, emptySummary.getCount());
        assertNull(emptySummary.getMin());
        assertNull(emptySummary.getMax());
        assertNull(emptySummary.getMean());
        assertNull(emptySummary.getLatest());

        assertThrows(IllegalArgumentException.class,
                () -> pipeline.summarize("dev1", "noise", 5000L, 1000L));
    }

    @Test
    void bridgesAcceptedReadingsToSensorManagerAndSubmissionRepository() {
        SensorManager sensorManager = new SensorManager();
        InMemorySubmissionRepository submissionRepo = new InMemorySubmissionRepository();
        SensorPipelineService pipeline = new SensorPipelineService(
                50, 3.5, 4, sensorManager, submissionRepo
        );

        pipeline.bindTask("dev-bridge", "temp", "task-temp-1");

        pipeline.ingestBatch(Arrays.asList(
                new SensorData("dev-bridge", "temp", 20.0f, 1000L),
                new SensorData("dev-bridge", "temp", 20.1f, 2000L),
                new SensorData("dev-bridge", "temp", 19.9f, 3000L),
                new SensorData("dev-bridge", "temp", 20.2f, 4000L),
                new SensorData("dev-bridge", "temp", 250.0f, 5000L) // outlier -> must NOT be bridged
        ));

        // SensorManager should have only the 4 accepted readings
        List<SensorData> managed = sensorManager.getSensorData("dev-bridge");
        assertEquals(4, managed.size());

        // SubmissionRepository should have 4 bound task submissions
        List<TaskSubmission> submissions = submissionRepo.findByTaskId("task-temp-1");
        assertEquals(4, submissions.size());
        assertEquals("dev-bridge", submissions.get(0).getParticipantId());
        assertEquals(20.0, submissions.get(0).getNumericValue(), 1e-5);

        // Explicit task override on ingest()
        SensorIngestResult overrideResult = pipeline.ingest(
                new SensorData("dev-bridge", "temp", 20.0f, 6000L),
                "task-override"
        );
        assertTrue(overrideResult.isAccepted());
        assertEquals(1, submissionRepo.findByTaskId("task-override").size());
        assertEquals(4, submissionRepo.findByTaskId("task-temp-1").size());
    }
}
