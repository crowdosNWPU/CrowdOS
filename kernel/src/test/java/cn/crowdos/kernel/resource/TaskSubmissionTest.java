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
package cn.crowdos.kernel.resource;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TaskSubmissionTest {

    @Test
    void testConstructorsFactoriesAndAccessors() {
        TaskSubmission full = new TaskSubmission("task-1", "worker-1", 42.5, "clean", "{\"unit\":\"dB\"}", 1700000000000L);
        assertEquals("task-1", full.getTaskId());
        assertEquals("worker-1", full.getParticipantId());
        assertEquals(42.5, full.getNumericValue(), 1e-9);
        assertEquals("clean", full.getCategoryValue());
        assertEquals("{\"unit\":\"dB\"}", full.getPayload());
        assertEquals(1700000000000L, full.getTimestamp());
        assertTrue(full.hasNumericValue());
        assertTrue(full.hasCategoryValue());

        TaskSubmission numeric = TaskSubmission.numeric("task-2", "worker-2", 18.75, 1700000001000L);
        assertTrue(numeric.hasNumericValue());
        assertFalse(numeric.hasCategoryValue());
        assertEquals(18.75, numeric.getNumericValue(), 1e-9);
        assertNull(numeric.getCategoryValue());

        TaskSubmission categorical = TaskSubmission.categorical("task-3", "worker-3", "sunny", 1700000002000L);
        assertFalse(categorical.hasNumericValue());
        assertTrue(categorical.hasCategoryValue());
        assertNull(categorical.getNumericValue());
        assertEquals("sunny", categorical.getCategoryValue());

        TaskSubmission autoTsNumeric = TaskSubmission.numeric("task-4", "worker-4", 1.0);
        assertTrue(autoTsNumeric.getTimestamp() > 0);
        TaskSubmission autoTsCat = TaskSubmission.categorical("task-5", "worker-5", "rain");
        assertTrue(autoTsCat.getTimestamp() > 0);
    }

    @Test
    void testValidationAndEquality() {
        assertThrows(IllegalArgumentException.class, () -> new TaskSubmission(null, "w1", 1.0, null, null, 0L));
        assertThrows(IllegalArgumentException.class, () -> new TaskSubmission("  ", "w1", 1.0, null, null, 0L));
        assertThrows(IllegalArgumentException.class, () -> new TaskSubmission("t1", null, 1.0, null, null, 0L));
        assertThrows(IllegalArgumentException.class, () -> new TaskSubmission("t1", " ", 1.0, null, null, 0L));
        assertThrows(IllegalArgumentException.class, () -> new TaskSubmission("t1", "w1", Double.NaN, null, null, 0L));
        assertThrows(IllegalArgumentException.class, () -> new TaskSubmission("t1", "w1", Double.POSITIVE_INFINITY, null, null, 0L));

        TaskSubmission a = TaskSubmission.numeric("t1", "w1", 12.3, 100L);
        TaskSubmission b = TaskSubmission.numeric("t1", "w1", 12.3, 100L);
        TaskSubmission c = TaskSubmission.numeric("t1", "w2", 12.3, 100L);

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, c);
        assertTrue(a.toString().contains("t1"));
    }

    @Test
    void testJacksonRoundTripSerialization() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        TaskSubmission original = new TaskSubmission("task-99", "worker-7", 36.6, "normal", "sensor-ok", 1700000123456L);
        String json = mapper.writeValueAsString(original);
        TaskSubmission restored = mapper.readValue(json, TaskSubmission.class);
        assertEquals(original, restored);
    }
}
