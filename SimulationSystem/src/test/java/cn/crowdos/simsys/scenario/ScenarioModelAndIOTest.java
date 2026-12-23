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
package cn.crowdos.simsys.scenario;

import cn.crowdos.kernel.constraint.BudgetCondition;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.NoneCondition;
import cn.crowdos.kernel.constraint.ReliabilityCondition;
import cn.crowdos.kernel.constraint.SkillSetCondition;
import cn.crowdos.kernel.resource.Task;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScenarioModelAndIOTest {

    @Test
    void testSimParticipantAbilitiesAndSimTaskConstraints() {
        SimulatedParticipantSpec qualifiedSpec = new SimulatedParticipantSpec(
                "W1", 10.0, 12.0, Arrays.asList("camera", "gps", "lidar"), 0.92, 15.0, 0, true
        );
        SimulatedParticipantSpec missingSkillSpec = new SimulatedParticipantSpec(
                "W2", 10.0, 12.0, Collections.singletonList("camera"), 0.95, 10.0, 0, true
        );
        SimulatedParticipantSpec lowRelSpec = new SimulatedParticipantSpec(
                "W3", 10.0, 12.0, Arrays.asList("camera", "gps"), 0.50, 10.0, 0, true
        );
        SimulatedParticipantSpec overBudgetSpec = new SimulatedParticipantSpec(
                "W4", 10.0, 12.0, Arrays.asList("camera", "gps"), 0.95, 50.0, 0, true
        );
        SimulatedParticipantSpec tooFarSpec = new SimulatedParticipantSpec(
                "W5", 90.0, 90.0, Arrays.asList("camera", "gps"), 0.95, 10.0, 0, true
        );
        SimulatedParticipantSpec unavailableSpec = new SimulatedParticipantSpec(
                "W6", 10.0, 12.0, Arrays.asList("camera", "gps"), 0.95, 10.0, 0, false
        );

        SimParticipant qualified = new SimParticipant(qualifiedSpec);
        SimParticipant missingSkill = new SimParticipant(missingSkillSpec);
        SimParticipant lowRel = new SimParticipant(lowRelSpec);
        SimParticipant overBudget = new SimParticipant(overBudgetSpec);
        SimParticipant tooFar = new SimParticipant(tooFarSpec);
        SimParticipant unavailable = new SimParticipant(unavailableSpec);

        assertEquals("W1", qualified.getId());
        assertEquals(qualifiedSpec, qualified.getSpec());
        assertTrue(qualified.available());
        assertFalse(unavailable.available());
        assertTrue(qualified.hasAbility(Coordinate.class));
        assertTrue(qualified.hasAbility(SkillSetCondition.class));
        assertTrue(qualified.hasAbility(ReliabilityCondition.class));
        assertTrue(qualified.hasAbility(BudgetCondition.class));
        assertTrue(qualified.hasAbility(NoneCondition.class));

        SimulatedTaskSpec rootSpec = new SimulatedTaskSpec(
                "T1", 11.0, 12.0, 15.0, Arrays.asList("camera", "gps"),
                Double.valueOf(0.80), Double.valueOf(25.0), Collections.<String>emptyList(),
                0, 2, Double.valueOf(42.0)
        );
        SimulatedTaskSpec childSpec = new SimulatedTaskSpec(
                "T2", 12.0, 13.0, 15.0, Collections.singletonList("camera"),
                Double.valueOf(0.80), Double.valueOf(25.0), Collections.singletonList("T1"),
                0, 3, Double.valueOf(55.0)
        );

        SimTask rootTask = new SimTask(rootSpec);
        SimTask childTask = new SimTask(childSpec, Collections.<Task>singletonList(rootTask));

        assertEquals("T1", rootTask.getId());
        assertEquals(rootSpec, rootTask.getSpec());
        assertTrue(rootTask.canAssignTo(qualified));
        assertFalse(rootTask.canAssignTo(missingSkill));
        assertFalse(rootTask.canAssignTo(lowRel));
        assertFalse(rootTask.canAssignTo(overBudget));
        assertFalse(rootTask.canAssignTo(tooFar));

        // Dependent task cannot be assigned while predecessor is unfinished
        assertFalse(childTask.canAssignTo(qualified));
        rootTask.setTaskStatus(Task.TaskStatus.FINISHED);
        assertTrue(childTask.canAssignTo(qualified));
    }

    @Test
    void testScenarioSpecDetectsCyclesAndInvalidReferences() {
        SimulatedParticipantSpec p1 = new SimulatedParticipantSpec(
                "W1", 5.0, 5.0, Collections.singletonList("gps"), 0.9, 10.0, 0, true
        );
        SimulatedTaskSpec t1 = new SimulatedTaskSpec(
                "T1", 5.0, 5.0, 20.0, Collections.<String>emptyList(),
                null, null, Collections.singletonList("T2"), 0, 2, null
        );
        SimulatedTaskSpec t2 = new SimulatedTaskSpec(
                "T2", 6.0, 6.0, 20.0, Collections.<String>emptyList(),
                null, null, Collections.singletonList("T1"), 0, 2, null
        );

        assertThrows(IllegalArgumentException.class, () -> new ScenarioSpec(
                "cyclic", "cycle test", 1L, 3, 100.0, 100.0,
                Collections.singletonList(p1), Arrays.asList(t1, t2), null
        ));

        SimulatedTaskSpec unknownDep = new SimulatedTaskSpec(
                "T3", 5.0, 5.0, 20.0, Collections.<String>emptyList(),
                null, null, Collections.singletonList("NON_EXISTENT"), 0, 2, null
        );
        assertThrows(IllegalArgumentException.class, () -> new ScenarioSpec(
                "unknown-dep", "missing dep", 1L, 3, 100.0, 100.0,
                Collections.singletonList(p1), Collections.singletonList(unknownDep), null
        ));
    }

    @Test
    void testSyntheticScenarioGeneratorPresetsAndDeterminism() {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();

        for (SyntheticScenarioGenerator.Preset preset : SyntheticScenarioGenerator.Preset.values()) {
            ScenarioSpec run1 = generator.generate(preset, 2025L);
            ScenarioSpec run2 = generator.generate(preset, 2025L);
            ScenarioSpec diffSeed = generator.generate(preset, 9999L);

            assertEquals(run1, run2, "Same seed must produce identical ScenarioSpec for preset " + preset);
            assertNotEquals(run1, diffSeed, "Different seed should produce distinct ScenarioSpec for preset " + preset);
            assertFalse(run1.getParticipants().isEmpty());
            assertFalse(run1.getTasks().isEmpty());

            // Verify every preset cleanly instantiates CrowdOS kernel objects
            List<SimParticipant> participants = run1.instantiateParticipants();
            List<SimTask> tasks = run1.instantiateTasks();
            assertEquals(run1.getParticipants().size(), participants.size());
            assertEquals(run1.getTasks().size(), tasks.size());
        }

        // Verify preset-specific characteristics
        ScenarioSpec multiSkill = generator.generate(SyntheticScenarioGenerator.Preset.MULTI_SKILL, 42L);
        assertTrue(multiSkill.getTasks().stream().allMatch(t -> !t.getRequiredSkills().isEmpty()));
        assertTrue(multiSkill.getTasks().stream().allMatch(t -> t.getMinReliability() != null));
        assertTrue(multiSkill.getTasks().stream().allMatch(t -> t.getMaxBudget() != null));

        ScenarioSpec dag = generator.generate(SyntheticScenarioGenerator.Preset.DAG_WORKFLOW, 42L);
        long dagEdgeCount = dag.getTasks().stream().mapToLong(t -> t.getDependencyTaskIds().size()).sum();
        assertTrue(dagEdgeCount > 0, "DAG_WORKFLOW preset must generate acyclic task dependencies");
        assertEquals(dag.getTasks().size(), dag.getTopologicalTaskIds().size());

        ScenarioSpec robust = generator.generate(SyntheticScenarioGenerator.Preset.ROBUST_STRESS, 42L);
        assertTrue(robust.getParticipants().stream().allMatch(
                p -> p.getReliability() >= 0.35 && p.getReliability() <= 0.75
        ));

        ScenarioSpec hotspots = generator.generate(SyntheticScenarioGenerator.Preset.CLUSTERED_HOTSPOTS, 42L);
        assertEquals("GAUSSIAN_HOTSPOTS", hotspots.getMetadata().get("spatialDistribution"));

        ScenarioSpec custom = generator.generate(SyntheticScenarioGenerator.Preset.CAMPUS_MCS, 7L, 12, 8);
        assertEquals(12, custom.getParticipants().size());
        assertEquals(8, custom.getTasks().size());
    }

    @Test
    void testJsonScenarioIORoundTrip(@TempDir Path tempDir) throws IOException {
        SyntheticScenarioGenerator generator = new SyntheticScenarioGenerator();
        ScenarioSpec original = generator.generate(SyntheticScenarioGenerator.Preset.DAG_WORKFLOW, 1234L);

        String json = JsonScenarioIO.toJson(original);
        assertTrue(json.contains("\"dag-workflow\""));
        assertFalse(json.contains("topologicalTaskIds"), "Computed topological order should not pollute JSON");

        ScenarioSpec fromString = JsonScenarioIO.fromJson(json);
        assertEquals(original, fromString);

        Path jsonFile = tempDir.resolve("scenarios").resolve("dag_workflow.json");
        JsonScenarioIO.writeToFile(original, jsonFile);
        assertTrue(Files.exists(jsonFile));

        ScenarioSpec fromFile = JsonScenarioIO.readFromFile(jsonFile);
        assertEquals(original, fromFile);
    }

    @Test
    void testCsvScenarioLoaderParsingAndExportRoundTrip(@TempDir Path tempDir) throws IOException {
        String participantsCsv = ""
                + "# Campus participant dataset\n"
                + "id,x,y,skills,reliability,bid_cost,arrival_slot,available\n"
                + "W1,10.5,20.25,\"camera;gps\",0.92,12.5,0,true\n"
                + "W2,30.0,40.0,camera|thermal,0.75,18.0,1,true\n"
                + "W3,50.0,60.0,,0.80,10.0,2,false\n";

        String tasksCsv = ""
                + "id,x,y,radius,required_skills,min_reliability,max_budget,dependency_task_ids,arrival_slot,deadline_slot,true_value\n"
                + "T1,11.0,21.0,25.0,camera;gps,0.8,20.0,,0,2,36.5\n"
                + "T2,31.0,41.0,30.0,camera|thermal,,25.0,T1,1,3,48.0\n";

        Path pFile = tempDir.resolve("participants.csv");
        Path tFile = tempDir.resolve("tasks.csv");
        Files.write(pFile, participantsCsv.getBytes(StandardCharsets.UTF_8));
        Files.write(tFile, tasksCsv.getBytes(StandardCharsets.UTF_8));

        ScenarioSpec loaded = CsvScenarioLoader.load(pFile, tFile, "campus-csv");
        assertEquals("campus-csv", loaded.getName());
        assertEquals(3, loaded.getParticipants().size());
        assertEquals(2, loaded.getTasks().size());
        assertEquals(4, loaded.getTimeSlots());

        SimulatedParticipantSpec w1 = loaded.getParticipants().get(0);
        assertEquals("W1", w1.getId());
        assertEquals(Arrays.asList("camera", "gps"), w1.getSkills());
        assertEquals(0.92, w1.getReliability(), 1e-9);
        assertEquals(12.5, w1.getBidCost(), 1e-9);
        assertTrue(w1.isAvailable());

        SimulatedParticipantSpec w3 = loaded.getParticipants().get(2);
        assertFalse(w3.isAvailable());
        assertTrue(w3.getSkills().isEmpty());

        SimulatedTaskSpec t2 = loaded.getTasks().get(1);
        assertEquals("T2", t2.getId());
        assertNull(t2.getMinReliability());
        assertEquals(25.0, t2.getMaxBudget().doubleValue(), 1e-9);
        assertEquals(Collections.singletonList("T1"), t2.getDependencyTaskIds());
        assertEquals(48.0, t2.getTrueValue().doubleValue(), 1e-9);

        // Export & reload round-trip
        Path exportedP = tempDir.resolve("out_participants.csv");
        Path exportedT = tempDir.resolve("out_tasks.csv");
        CsvScenarioLoader.exportScenario(loaded, exportedP, exportedT);
        ScenarioSpec reloaded = CsvScenarioLoader.load(exportedP, exportedT, "campus-csv");
        assertEquals(loaded.getParticipants(), reloaded.getParticipants());
        assertEquals(loaded.getTasks(), reloaded.getTasks());

        // Missing required column raises IllegalArgumentException
        assertThrows(IllegalArgumentException.class, () -> CsvScenarioLoader.parseParticipants("id,x\nW1,10\n"));
        assertThrows(IllegalArgumentException.class, () -> CsvScenarioLoader.parseTasks("id,x,y\nT1,abc,2.0\n"));
    }

    @Test
    void testSpecValidationRejectsDuplicatesSelfDepsAndInvalidWindows() {
        SimulatedParticipantSpec dup1 = new SimulatedParticipantSpec(
                "W1", 1.0, 1.0, Collections.<String>emptyList(), 0.9, 5.0, 0, true
        );
        SimulatedParticipantSpec dup2 = new SimulatedParticipantSpec(
                "W1", 2.0, 2.0, Collections.<String>emptyList(), 0.8, 5.0, 0, true
        );
        assertThrows(IllegalArgumentException.class, () -> new ScenarioSpec(
                "dup-workers", "", 1L, 1, 100.0, 100.0,
                Arrays.asList(dup1, dup2), Collections.<SimulatedTaskSpec>emptyList(), null
        ));

        assertThrows(IllegalArgumentException.class, () -> new SimulatedTaskSpec(
                "T1", 1.0, 1.0, 10.0, Collections.<String>emptyList(),
                null, null, Collections.singletonList("T1"), 0, 2, null
        ));
        assertThrows(IllegalArgumentException.class, () -> new SimulatedTaskSpec(
                "T1", 1.0, 1.0, 10.0, Collections.<String>emptyList(),
                null, null, Collections.<String>emptyList(), 3, 2, null
        ));
    }
}
