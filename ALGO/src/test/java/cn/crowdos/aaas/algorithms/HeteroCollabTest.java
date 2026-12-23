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
package cn.crowdos.aaas.algorithms;

import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.kernel.algorithms.AlgorithmMetadata;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.HeterogeneousNodeConstraint;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HeteroCollabTest {

    private CrowdKernel kernel;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(HeteroCollabProvider.ALGO_NAME);
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testSpiDiscoveryAndNoFabricatedPaperReference() {
        assertTrue(kernel.getRegisteredAlgorithms().contains(HeteroCollabProvider.ALGO_NAME));
        assertEquals(HeteroCollabProvider.ALGO_NAME, kernel.getActiveAlgorithm());

        AlgorithmMetadata meta = kernel.getAlgorithmMetadata(HeteroCollabProvider.ALGO_NAME);
        assertNotNull(meta);
        assertEquals(HeteroCollabProvider.ALGO_NAME, meta.getName());
        assertFalse(meta.hasPaperReference(),
                "HeteroCollab must NOT carry @PaperReference (preserve exact 6 NWPU paper algorithms)");
    }

    @Test
    void testUavVehicleHumanSpecializedMatching() {
        TestParticipant human = TestParticipant.builder("human-1")
                .location(10.0, 10.0).cost(3.0).reliability(0.90).nodeType(NodeType.HUMAN).build();
        TestParticipant uav = TestParticipant.builder("uav-1")
                .location(12.0, 10.0).cost(7.0).reliability(0.92).nodeType(NodeType.UAV).build();
        TestParticipant vehicle = TestParticipant.builder("vehicle-1")
                .location(15.0, 10.0).cost(8.0).reliability(0.91).nodeType(NodeType.VEHICLE).build();

        kernel.registerParticipant(human);
        kernel.registerParticipant(uav);
        kernel.registerParticipant(vehicle);

        // Task 1: Aerial high-speed inspection -> UAV only
        Task aerialTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(20.0, 10.0), 80.0),
                        HeterogeneousNodeConstraint.builder()
                                .allowNodeType(NodeType.UAV)
                                .minSpeed(35.0)
                                .minSensingRadius(25.0)
                                .build()
                ),
                Task.TaskDistributionType.ASSIGNMENT
        );

        // Task 2: Heavy-payload ground transport -> VEHICLE only
        Task heavyTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(25.0, 10.0), 80.0),
                        HeterogeneousNodeConstraint.builder()
                                .minPayloadCapacity(25.0)
                                .build()
                ),
                Task.TaskDistributionType.ASSIGNMENT
        );

        // Task 3: Human-only indoor survey
        Task humanTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(11.0, 10.0), 50.0),
                        HeterogeneousNodeConstraint.ofTypes(NodeType.HUMAN)
                ),
                Task.TaskDistributionType.ASSIGNMENT
        );

        ArrayList<Task> tasks = new ArrayList<>(Arrays.asList(aerialTask, heavyTask, humanTask));
        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);

        assertEquals(3, scheme.size());
        assertEquals(Collections.singletonList(uav), scheme.get(0));
        assertEquals(Collections.singletonList(vehicle), scheme.get(1));
        assertEquals(Collections.singletonList(human), scheme.get(2));

        assertEquals(NodeType.UAV, AlgorithmSupport.extractNodeCapability(uav).getNodeType());
        assertNotNull(AlgorithmSupport.extractHeterogeneousConstraint(aerialTask));
    }

    @Test
    void testBatteryDepletionAndUnreachableRangeStrictlyRejected() {
        // Depleted UAV at exact task coordinates -> MUST be rejected
        TestParticipant depletedUav = TestParticipant.builder("uav-depleted")
                .location(50.0, 50.0).cost(2.0).reliability(1.0)
                .nodeCapability(NodeCapabilityCondition.defaultFor(NodeType.UAV).withBatteryLevel(0.0))
                .build();

        // Low-battery UAV (10% battery, energyPerDistance=0.85 -> effective range ~11.76) at distance 30 -> MUST be rejected
        TestParticipant lowBatteryUav = TestParticipant.builder("uav-low-bat")
                .location(20.0, 50.0).cost(2.0).reliability(1.0)
                .nodeCapability(NodeCapabilityCondition.defaultFor(NodeType.UAV).withBatteryLevel(10.0))
                .build();

        // Human outside maxRange (60) at distance 75 -> MUST be rejected
        TestParticipant outOfRangeHuman = TestParticipant.builder("human-far")
                .location(125.0, 50.0).cost(1.0).reliability(1.0)
                .nodeType(NodeType.HUMAN)
                .build();

        // Healthy Vehicle at distance 80 (maxRange=250, energyReq=28 <= 100) -> MUST be selected
        TestParticipant healthyVehicle = TestParticipant.builder("vehicle-ok")
                .location(130.0, 50.0).cost(6.0).reliability(0.88)
                .nodeType(NodeType.VEHICLE)
                .build();

        kernel.registerParticipant(depletedUav);
        kernel.registerParticipant(lowBatteryUav);
        kernel.registerParticipant(outOfRangeHuman);
        kernel.registerParticipant(healthyVehicle);

        Task remoteTask = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(new Coordinate(50.0, 50.0), 200.0)),
                Task.TaskDistributionType.ASSIGNMENT
        );

        List<Participant> assigned = kernel.getTaskAssignmentScheme(remoteTask);
        assertEquals(Collections.singletonList(healthyVehicle), assigned);

        // When only depleted/low-battery candidates satisfy UAV-only constraint, task remains safely unassigned
        Task uavOnlyRemote = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(50.0, 50.0), 200.0),
                        HeterogeneousNodeConstraint.ofTypes(NodeType.UAV)
                ),
                Task.TaskDistributionType.ASSIGNMENT
        );
        List<Participant> uavAssigned = kernel.getTaskAssignmentScheme(uavOnlyRemote);
        assertTrue(uavAssigned.isEmpty(), "Depleted and low-battery UAVs must both be rejected");
    }

    @Test
    void testMultiTaskBatteryTrackingAndWorkloadBalancing() {
        // Two identical UAVs starting at (0, 0), each with 45% battery (enough for ~52.9 units, NOT two 40-unit legs)
        TestParticipant uav1 = TestParticipant.builder("uav-1")
                .location(0.0, 0.0).cost(5.0).reliability(0.90)
                .nodeCapability(NodeCapabilityCondition.defaultFor(NodeType.UAV).withBatteryLevel(45.0))
                .build();
        TestParticipant uav2 = TestParticipant.builder("uav-2")
                .location(0.0, 0.0).cost(5.0).reliability(0.90)
                .nodeCapability(NodeCapabilityCondition.defaultFor(NodeType.UAV).withBatteryLevel(45.0))
                .build();

        kernel.registerParticipant(uav1);
        kernel.registerParticipant(uav2);

        Task eastTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(40.0, 0.0), 100.0),
                        HeterogeneousNodeConstraint.ofTypes(NodeType.UAV)
                ),
                Task.TaskDistributionType.ASSIGNMENT
        );
        Task westTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(-40.0, 0.0), 100.0),
                        HeterogeneousNodeConstraint.ofTypes(NodeType.UAV)
                ),
                Task.TaskDistributionType.ASSIGNMENT
        );
        Task northTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(0.0, 40.0), 100.0),
                        HeterogeneousNodeConstraint.ofTypes(NodeType.UAV)
                ),
                Task.TaskDistributionType.ASSIGNMENT
        );

        ArrayList<Task> tasks = new ArrayList<>(Arrays.asList(eastTask, westTask, northTask));
        List<List<Participant>> scheme = kernel.getTaskAssignmentScheme(tasks);

        assertEquals(3, scheme.size());
        // Exactly 2 of the 3 distant tasks can be covered (one per UAV); the 3rd must NOT over-drain either UAV
        int assignedTasks = 0;
        List<Participant> assignedWorkers = new ArrayList<>();
        for (List<Participant> winners : scheme) {
            if (!winners.isEmpty()) {
                assignedTasks++;
                assignedWorkers.add(winners.get(0));
            }
        }
        assertEquals(2, assignedTasks, "Each 45%-battery UAV can safely reach only one 40-unit leg");
        assertTrue(assignedWorkers.contains(uav1));
        assertTrue(assignedWorkers.contains(uav2));
    }

    @Test
    void testGracefulDegradationWithoutNodeCapabilityCondition() {
        // Legacy participants WITHOUT @ability NodeCapabilityCondition, including distance > HUMAN default maxRange (60)
        TestParticipant legacyNear = TestParticipant.builder("legacy-near")
                .location(70.0, 0.0).cost(4.0).reliability(0.90).build();
        TestParticipant legacyFar = TestParticipant.builder("legacy-far")
                .location(0.0, 0.0).cost(4.0).reliability(0.90).build();

        kernel.registerParticipant(legacyNear);
        kernel.registerParticipant(legacyFar);

        assertNull(AlgorithmSupport.extractNodeCapability(legacyNear));

        Task legacyTask = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(80.0, 0.0), 100.0),
                        new BudgetConstraint(10.0)
                ),
                Task.TaskDistributionType.ASSIGNMENT
        );

        List<Participant> assigned = kernel.getTaskAssignmentScheme(legacyTask);
        assertEquals(Collections.singletonList(legacyNear), assigned);

        // Even if only legacyFar (distance 80 > 60) exists, graceful degradation still assigns it
        Kernel.shutdown();
        kernel = Kernel.getKernel();
        kernel.initial();
        kernel.algoSelect(HeteroCollabProvider.ALGO_NAME);
        kernel.registerParticipant(legacyFar);

        List<Participant> farAssigned = kernel.getTaskAssignmentScheme(legacyTask);
        assertEquals(Collections.singletonList(legacyFar), farAssigned);
    }

    @Test
    void testParticipantSelectionRankingAndEdgeCases() {
        TestParticipant fastHealthy = TestParticipant.builder("uav-fast")
                .location(0.0, 0.0).cost(5.0).reliability(0.95).nodeType(NodeType.UAV).build();
        TestParticipant slowLowBat = TestParticipant.builder("human-slow")
                .location(0.0, 0.0).cost(9.0).reliability(0.65)
                .nodeCapability(NodeCapabilityCondition.defaultFor(NodeType.HUMAN).withBatteryLevel(25.0))
                .build();

        kernel.registerParticipant(slowLowBat);
        kernel.registerParticipant(fastHealthy);

        Task task = new SimpleTask(
                Arrays.<Constraint>asList(
                        new POIConstraint(new Coordinate(20.0, 0.0), 50.0),
                        new BudgetConstraint(15.0)
                ),
                Task.TaskDistributionType.ASSIGNMENT
        );

        HeteroCollabFactory factory = new HeteroCollabFactory(kernel.getSystemResourceCollection());
        List<Participant> ranked = factory.getParticipantSelectionAlgo().getCandidates(task);
        assertEquals(2, ranked.size());
        assertEquals(fastHealthy, ranked.get(0));
        assertEquals(slowLowBat, ranked.get(1));

        assertTrue(factory.getParticipantSelectionAlgo().getCandidates((Task) null).isEmpty());
        assertTrue(factory.getTaskAssignmentAlgo().getAssignmentScheme((Task) null).isEmpty());
        assertTrue(factory.getTaskAssignmentAlgo().getAssignmentScheme(new ArrayList<Task>()).isEmpty());

        assertThrows(IllegalArgumentException.class,
                () -> new HeteroCollabFactory(kernel.getSystemResourceCollection(), -1, 0.3));
        assertThrows(IllegalArgumentException.class,
                () -> new HeteroCollabFactory(kernel.getSystemResourceCollection(), 0, -0.1));
    }
}
