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
package cn.crowdos.cli.service;

import cn.crowdos.simsys.scenario.CsvScenarioLoader;
import cn.crowdos.simsys.scenario.ScenarioSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrowdOSFacadeTest {

    @Test
    void shouldLoadScenarioFromCsvAndRunAssignment(@TempDir Path tempDir) throws Exception {
        CrowdOSFacade facade = new CrowdOSFacade();
        ScenarioSpec generated = facade.generateScenario("campus-mcs", 123L, 5, 8, null);

        Path participantsCsv = tempDir.resolve("participants.csv");
        Path tasksCsv = tempDir.resolve("tasks.csv");
        CsvScenarioLoader.exportScenario(generated, participantsCsv, tasksCsv);

        ScenarioSpec loaded = facade.loadScenarioFromCsv(participantsCsv, tasksCsv, "csv-test");
        assertEquals("csv-test", loaded.getName());
        assertEquals(5, loaded.getTasks().size());
        assertEquals(8, loaded.getParticipants().size());

        // Inline JSON loading
        String json = facade.scenarioToJson(loaded);
        ScenarioSpec fromInline = facade.loadScenario(null, json);
        assertEquals(5, fromInline.getTasks().size());

        AssignmentRunResult assignment = facade.runAssignment("STCorrelatedMTA", fromInline, null);
        assertEquals("STCorrelatedMTA", assignment.getAlgorithm());
        assertTrue(assignment.getAssignedTasks() > 0);
    }

    @Test
    void shouldRejectInvalidPluginScaffoldNamesAndPackages(@TempDir Path tempDir) {
        CrowdOSFacade facade = new CrowdOSFacade();
        assertThrows(IllegalArgumentException.class,
                () -> facade.scaffoldPlugin("123Bad", "cn.example.crowdos", tempDir));
        assertThrows(IllegalArgumentException.class,
                () -> facade.scaffoldPlugin("GoodAlgo", "bad..pkg", tempDir));
        assertThrows(IllegalArgumentException.class,
                () -> CrowdOSFacade.parsePreset("NO_SUCH_PRESET"));
    }
}
