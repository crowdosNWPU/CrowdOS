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
package cn.crowdos.kernel.constraint;

import cn.crowdos.kernel.DecomposeException;
import cn.crowdos.kernel.resource.AbstractParticipant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.ability;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class M5HeterogeneousConstraintsTest {

    static class HeterogeneousParticipant extends AbstractParticipant {
        @ability
        private final Coordinate location;

        @ability
        private NodeCapabilityCondition capability;

        HeterogeneousParticipant(Coordinate location, NodeCapabilityCondition capability) {
            this.location = location;
            this.capability = capability;
            this.status = ParticipantStatus.AVAILABLE;
        }

        void setCapability(NodeCapabilityCondition capability) {
            this.capability = capability;
        }
    }

    static class LegacyLocationOnlyParticipant extends AbstractParticipant {
        @ability
        private final Coordinate location;

        LegacyLocationOnlyParticipant(Coordinate location) {
            this.location = location;
            this.status = ParticipantStatus.AVAILABLE;
        }
    }

    // ==================== NodeType ====================

    @Test
    void testNodeTypeParsingAliasesAndJackson() throws Exception {
        assertEquals(NodeType.HUMAN, NodeType.fromString("HUMAN"));
        assertEquals(NodeType.HUMAN, NodeType.fromString("human"));
        assertEquals(NodeType.HUMAN, NodeType.fromString(" person "));
        assertEquals(NodeType.HUMAN, NodeType.fromString("Pedestrian"));
        assertEquals(NodeType.HUMAN, NodeType.fromString(null));
        assertEquals(NodeType.HUMAN, NodeType.fromString(""));
        assertEquals(NodeType.HUMAN, NodeType.fromString("   "));

        assertEquals(NodeType.UAV, NodeType.fromString("UAV"));
        assertEquals(NodeType.UAV, NodeType.fromString("uav"));
        assertEquals(NodeType.UAV, NodeType.fromString("drone"));
        assertEquals(NodeType.UAV, NodeType.fromString(" DRONE "));

        assertEquals(NodeType.VEHICLE, NodeType.fromString("VEHICLE"));
        assertEquals(NodeType.VEHICLE, NodeType.fromString("vehicle"));
        assertEquals(NodeType.VEHICLE, NodeType.fromString("car"));
        assertEquals(NodeType.VEHICLE, NodeType.fromString("UGV"));

        assertEquals("Human", NodeType.HUMAN.getDisplayName());
        assertEquals("UAV", NodeType.UAV.getDisplayName());
        assertEquals("Vehicle", NodeType.VEHICLE.getDisplayName());

        assertThrows(IllegalArgumentException.class, () -> NodeType.fromString("boat"));
        assertThrows(IllegalArgumentException.class, () -> NodeType.fromString("mixed"));
        assertThrows(IllegalArgumentException.class, () -> NodeType.fromString("robot"));

        ObjectMapper mapper = new ObjectMapper();
        assertEquals("\"UAV\"", mapper.writeValueAsString(NodeType.UAV));
        assertEquals(NodeType.UAV, mapper.readValue("\"drone\"", NodeType.class));
        assertEquals(NodeType.VEHICLE, mapper.readValue("\"ugv\"", NodeType.class));
        assertEquals(NodeType.HUMAN, mapper.readValue("\"pedestrian\"", NodeType.class));
        assertEquals(NodeType.HUMAN, mapper.readValue("\"\"", NodeType.class));
        assertThrows(Exception.class, () -> mapper.readValue("\"submarine\"", NodeType.class));
    }

    // ==================== NodeCapabilityCondition ====================

    @Test
    void testNodeCapabilityDefaultsAndValidation() {
        NodeCapabilityCondition human = NodeCapabilityCondition.defaultFor(NodeType.HUMAN);
        assertEquals(NodeType.HUMAN, human.getNodeType());
        assertEquals(100.0, human.getBatteryLevel(), 1e-9);
        assertEquals(60.0, human.getMaxRange(), 1e-9);
        assertEquals(15.0, human.getSpeed(), 1e-9);
        assertEquals(12.0, human.getSensingRadius(), 1e-9);
        assertEquals(0.20, human.getEnergyPerDistance(), 1e-9);
        assertEquals(2.0, human.getPayloadCapacity(), 1e-9);
        assertEquals(human, NodeCapabilityCondition.defaultFor(null));

        NodeCapabilityCondition uav = NodeCapabilityCondition.defaultFor(NodeType.UAV);
        assertEquals(NodeType.UAV, uav.getNodeType());
        assertEquals(100.0, uav.getBatteryLevel(), 1e-9);
        assertEquals(140.0, uav.getMaxRange(), 1e-9);
        assertEquals(40.0, uav.getSpeed(), 1e-9);
        assertEquals(28.0, uav.getSensingRadius(), 1e-9);
        assertEquals(0.85, uav.getEnergyPerDistance(), 1e-9);
        assertEquals(5.0, uav.getPayloadCapacity(), 1e-9);

        NodeCapabilityCondition vehicle = NodeCapabilityCondition.defaultFor(NodeType.VEHICLE);
        assertEquals(NodeType.VEHICLE, vehicle.getNodeType());
        assertEquals(100.0, vehicle.getBatteryLevel(), 1e-9);
        assertEquals(250.0, vehicle.getMaxRange(), 1e-9);
        assertEquals(30.0, vehicle.getSpeed(), 1e-9);
        assertEquals(20.0, vehicle.getSensingRadius(), 1e-9);
        assertEquals(0.35, vehicle.getEnergyPerDistance(), 1e-9);
        assertEquals(50.0, vehicle.getPayloadCapacity(), 1e-9);

        // Boundary valid values
        NodeCapabilityCondition boundary = new NodeCapabilityCondition(
                NodeType.HUMAN, 0.0, 1.0, 0.5, 0.5, 0.0, 0.0);
        assertTrue(boundary.isDepleted());
        assertEquals(0.0, boundary.effectiveRemainingRange(), 1e-9);

        // Invalid parameters rejected
        assertThrows(IllegalArgumentException.class,
                () -> new NodeCapabilityCondition(null, 50, 60, 10, 10, 0.2, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new NodeCapabilityCondition(NodeType.HUMAN, -0.1, 60, 10, 10, 0.2, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new NodeCapabilityCondition(NodeType.HUMAN, 100.1, 60, 10, 10, 0.2, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new NodeCapabilityCondition(NodeType.HUMAN, Double.NaN, 60, 10, 10, 0.2, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new NodeCapabilityCondition(NodeType.HUMAN, 50, 0.0, 10, 10, 0.2, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new NodeCapabilityCondition(NodeType.HUMAN, 50, 60, 0.0, 10, 0.2, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new NodeCapabilityCondition(NodeType.HUMAN, 50, 60, 10, -1.0, 0.2, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new NodeCapabilityCondition(NodeType.HUMAN, 50, 60, 10, 10, -0.1, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new NodeCapabilityCondition(NodeType.HUMAN, 50, 60, 10, 10, 0.2, -1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new NodeCapabilityCondition(NodeType.HUMAN, 50, Double.POSITIVE_INFINITY, 10, 10, 0.2, 1.0));
    }

    @Test
    void testNodeCapabilityRangeEnergyConsumptionDepletionAndRecharge() {
        NodeCapabilityCondition human = NodeCapabilityCondition.defaultFor(NodeType.HUMAN);
        // 100 / 0.20 = 500 > maxRange(60) -> capped at 60
        assertEquals(60.0, human.effectiveRemainingRange(), 1e-9);
        assertTrue(human.canReach(60.0));
        assertFalse(human.canReach(60.01));
        assertEquals(12.0, human.energyRequired(60.0), 1e-9);

        NodeCapabilityCondition uav = NodeCapabilityCondition.defaultFor(NodeType.UAV);
        // 100 / 0.85 = 117.647... < maxRange(140) -> energy-limited
        double expectedUavRange = 100.0 / 0.85;
        assertEquals(expectedUavRange, uav.effectiveRemainingRange(), 1e-9);
        assertTrue(uav.canReach(117.6));
        assertFalse(uav.canReach(120.0));
        assertEquals(85.0, uav.energyRequired(100.0), 1e-9);

        // Consume energy immutably
        NodeCapabilityCondition afterFlight = uav.consumeEnergy(100.0);
        assertEquals(100.0, uav.getBatteryLevel(), 1e-9, "Original condition must remain immutable");
        assertEquals(15.0, afterFlight.getBatteryLevel(), 1e-9);
        assertFalse(afterFlight.isDepleted());
        assertEquals(15.0 / 0.85, afterFlight.effectiveRemainingRange(), 1e-9);
        assertTrue(afterFlight.canReach(17.0));
        assertFalse(afterFlight.canReach(20.0));

        // Over-depletion clamps at 0.0
        NodeCapabilityCondition depleted = afterFlight.consumeEnergy(50.0);
        assertEquals(0.0, depleted.getBatteryLevel(), 1e-9);
        assertTrue(depleted.isDepleted());
        assertEquals(0.0, depleted.effectiveRemainingRange(), 1e-9);
        assertTrue(depleted.canReach(0.0));
        assertFalse(depleted.canReach(0.01));

        // Recharge immutably and clamp at 100.0
        NodeCapabilityCondition rechargedPartial = depleted.recharge(42.5);
        assertEquals(0.0, depleted.getBatteryLevel(), 1e-9);
        assertEquals(42.5, rechargedPartial.getBatteryLevel(), 1e-9);
        assertFalse(rechargedPartial.isDepleted());

        NodeCapabilityCondition rechargedFull = rechargedPartial.recharge(80.0);
        assertEquals(100.0, rechargedFull.getBatteryLevel(), 1e-9);
        assertEquals(uav, rechargedFull);
        assertEquals(uav.hashCode(), rechargedFull.hashCode());
        assertTrue(rechargedFull.toString().contains("nodeType=UAV"));

        // Zero energy-per-distance node
        NodeCapabilityCondition tethered = new NodeCapabilityCondition(
                NodeType.VEHICLE, 50.0, 200.0, 25.0, 15.0, 0.0, 30.0);
        assertEquals(200.0, tethered.effectiveRemainingRange(), 1e-9);
        assertTrue(tethered.canReach(200.0));
        assertFalse(tethered.canReach(200.1));
        assertEquals(tethered, tethered.consumeEnergy(150.0));
        NodeCapabilityCondition tetheredDead = tethered.withBatteryLevel(0.0);
        assertEquals(0.0, tetheredDead.effectiveRemainingRange(), 1e-9);
        assertFalse(tetheredDead.canReach(1.0));

        // Negative / non-finite distance or recharge delta rejected
        assertThrows(IllegalArgumentException.class, () -> uav.energyRequired(-1.0));
        assertThrows(IllegalArgumentException.class, () -> uav.canReach(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> uav.consumeEnergy(-0.5));
        assertThrows(IllegalArgumentException.class, () -> uav.recharge(-10.0));
        assertThrows(IllegalArgumentException.class, () -> uav.recharge(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> uav.withBatteryLevel(101.0));
    }

    // ==================== HeterogeneousNodeConstraint ====================

    @Test
    void testHeterogeneousNodeConstraintSatisfyDecomposerAndValidation() throws DecomposeException {
        HeterogeneousNodeConstraint unrestricted = HeterogeneousNodeConstraint.any();
        assertTrue(unrestricted.isDefault());
        assertFalse(unrestricted.isRestricted());
        assertEquals(NodeCapabilityCondition.class, unrestricted.getConditionClass());
        assertTrue(unrestricted.getAllowedNodeTypes().isEmpty());
        assertTrue(unrestricted.allowsNodeType(NodeType.HUMAN));
        assertTrue(unrestricted.allowsNodeType(NodeType.UAV));
        assertTrue(unrestricted.allowsNodeType(NodeType.VEHICLE));
        assertFalse(unrestricted.allowsNodeType(null));
        assertTrue(unrestricted.satisfy(NodeCapabilityCondition.defaultFor(NodeType.HUMAN)));
        assertTrue(unrestricted.satisfy(NodeCapabilityCondition.defaultFor(NodeType.UAV)));
        assertTrue(unrestricted.satisfy(NodeCapabilityCondition.defaultFor(NodeType.VEHICLE)));
        assertFalse(unrestricted.satisfy(new Coordinate(0, 0)));
        assertFalse(unrestricted.satisfy(null));

        // Source mutation does not mutate constraint; returned set is unmodifiable
        Set<NodeType> mutableTypes = EnumSet.of(NodeType.UAV, NodeType.VEHICLE);
        HeterogeneousNodeConstraint aerialOrGround = HeterogeneousNodeConstraint.builder()
                .allowedNodeTypes(mutableTypes)
                .minBatteryLevel(30.0)
                .minSpeed(25.0)
                .minSensingRadius(18.0)
                .minPayloadCapacity(4.0)
                .requiredRange(80.0)
                .build();
        mutableTypes.add(NodeType.HUMAN);
        assertEquals(EnumSet.of(NodeType.UAV, NodeType.VEHICLE), aerialOrGround.getAllowedNodeTypes());
        assertThrows(UnsupportedOperationException.class,
                () -> aerialOrGround.getAllowedNodeTypes().add(NodeType.HUMAN));
        assertFalse(aerialOrGround.isDefault());
        assertTrue(aerialOrGround.isRestricted());

        NodeCapabilityCondition human = NodeCapabilityCondition.defaultFor(NodeType.HUMAN);
        NodeCapabilityCondition uav = NodeCapabilityCondition.defaultFor(NodeType.UAV);
        NodeCapabilityCondition vehicle = NodeCapabilityCondition.defaultFor(NodeType.VEHICLE);

        assertFalse(aerialOrGround.satisfy(human));
        assertTrue(aerialOrGround.satisfy(uav));
        assertTrue(aerialOrGround.satisfy(vehicle));

        // Individual threshold rejections
        // 1) Battery threshold
        assertFalse(aerialOrGround.satisfy(uav.withBatteryLevel(29.9)));
        // 2) Range threshold via effectiveRemainingRange (UAV at 50% -> 50/0.85 = 58.82 < 80)
        assertFalse(aerialOrGround.satisfy(uav.withBatteryLevel(50.0)));
        // 3) Speed threshold
        assertFalse(aerialOrGround.satisfy(
                new NodeCapabilityCondition(NodeType.VEHICLE, 100, 250, 24.9, 20, 0.35, 50)));
        // 4) Sensing radius threshold
        assertFalse(aerialOrGround.satisfy(
                new NodeCapabilityCondition(NodeType.VEHICLE, 100, 250, 30, 17.9, 0.35, 50)));
        // 5) Payload threshold
        assertFalse(aerialOrGround.satisfy(
                new NodeCapabilityCondition(NodeType.UAV, 100, 140, 40, 28, 0.85, 3.9)));
        // 6) Depleted node fails tiny positive requiredRange
        HeterogeneousNodeConstraint tinyRange = HeterogeneousNodeConstraint.builder()
                .requiredRange(1e-9)
                .build();
        assertFalse(tinyRange.satisfy(human.withBatteryLevel(0.0)));

        // Decomposer preserves exact equality for both restricted and default instances
        List<Constraint> decomposed = aerialOrGround.decomposer().trivialDecompose();
        assertEquals(1, decomposed.size());
        assertEquals(aerialOrGround, decomposed.get(0));
        assertEquals(aerialOrGround.hashCode(), decomposed.get(0).hashCode());

        List<Constraint> scaled = aerialOrGround.decomposer().scaleDecompose(3);
        assertEquals(1, scaled.size());
        assertEquals(aerialOrGround, scaled.get(0));

        List<Constraint> defaultDecomposed = unrestricted.decomposer().trivialDecompose();
        assertEquals(1, defaultDecomposed.size());
        assertEquals(unrestricted, defaultDecomposed.get(0));

        // Convenience factories and constructors
        assertEquals(
                new HeterogeneousNodeConstraint(NodeType.UAV),
                HeterogeneousNodeConstraint.ofTypes(NodeType.UAV));
        assertEquals(unrestricted, new HeterogeneousNodeConstraint());

        // Invalid parameters rejected
        assertThrows(IllegalArgumentException.class,
                () -> new HeterogeneousNodeConstraint(Collections.singletonList((NodeType) null), 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new HeterogeneousNodeConstraint(Collections.<NodeType>emptySet(), -1, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new HeterogeneousNodeConstraint(Collections.<NodeType>emptySet(), 101, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new HeterogeneousNodeConstraint(Collections.<NodeType>emptySet(), 0, -1, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new HeterogeneousNodeConstraint(Collections.<NodeType>emptySet(), 0, 0, -1, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new HeterogeneousNodeConstraint(Collections.<NodeType>emptySet(), 0, 0, 0, -1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new HeterogeneousNodeConstraint(Collections.<NodeType>emptySet(), 0, 0, 0, 0, -1));
        assertThrows(IllegalArgumentException.class,
                () -> HeterogeneousNodeConstraint.builder().allowNodeType(null));
    }

    // ==================== AbstractTask.canAssignTo() Integration ====================

    @Test
    void testCanAssignToWithHeterogeneousNodeConstraintAndAbilityReflection() {
        Coordinate taskPoint = new Coordinate(50.0, 50.0);
        HeterogeneousNodeConstraint aerialInspection = HeterogeneousNodeConstraint.builder()
                .allowedNodeTypes(NodeType.UAV)
                .minBatteryLevel(35.0)
                .minSensingRadius(25.0)
                .requiredRange(80.0)
                .build();

        Task heteroTask = new SimpleTask(
                Arrays.asList(new POIConstraint(taskPoint), aerialInspection),
                Task.TaskDistributionType.ASSIGNMENT
        );
        Task legacyTask = new SimpleTask(
                Collections.<Constraint>singletonList(new POIConstraint(taskPoint)),
                Task.TaskDistributionType.ASSIGNMENT
        );

        HeterogeneousParticipant uavWorker = new HeterogeneousParticipant(
                taskPoint, NodeCapabilityCondition.defaultFor(NodeType.UAV));
        HeterogeneousParticipant humanWorker = new HeterogeneousParticipant(
                taskPoint, NodeCapabilityCondition.defaultFor(NodeType.HUMAN));
        HeterogeneousParticipant vehicleWorker = new HeterogeneousParticipant(
                taskPoint, NodeCapabilityCondition.defaultFor(NodeType.VEHICLE));
        LegacyLocationOnlyParticipant legacyWorker = new LegacyLocationOnlyParticipant(taskPoint);

        assertTrue(uavWorker.hasAbility(NodeCapabilityCondition.class));
        assertFalse(legacyWorker.hasAbility(NodeCapabilityCondition.class));

        // Restricted heterogeneous task accepts only capable UAV
        assertTrue(heteroTask.canAssignTo(uavWorker));
        assertFalse(heteroTask.canAssignTo(humanWorker));
        assertFalse(heteroTask.canAssignTo(vehicleWorker));
        assertFalse(heteroTask.canAssignTo(legacyWorker),
                "Strict AbstractTask.canAssignTo() must reject participants lacking @ability NodeCapabilityCondition");

        // After heavy energy consumption, UAV fails battery/range check until recharged
        uavWorker.setCapability(uavWorker.capability.consumeEnergy(90.0));
        assertFalse(heteroTask.canAssignTo(uavWorker));

        uavWorker.setCapability(uavWorker.capability.recharge(80.0));
        assertTrue(heteroTask.canAssignTo(uavWorker));

        // Legacy task without HeterogeneousNodeConstraint remains compatible with both legacy and heterogeneous workers
        assertTrue(legacyTask.canAssignTo(legacyWorker));
        assertTrue(legacyTask.canAssignTo(uavWorker));
        assertTrue(legacyTask.canAssignTo(humanWorker));
    }

    // ==================== PrivacyLocationConstraint M5 Helpers ====================

    @Test
    void testPrivacyLocationConstraintExpectedDistanceAndPerturbClamped() {
        // expectedPerturbationDistance = 2.0 / epsilon
        assertEquals(40.0, PrivacyLocationConstraint.expectedPerturbationDistance(0.05), 1e-9);
        assertEquals(4.0, PrivacyLocationConstraint.expectedPerturbationDistance(0.5), 1e-9);
        assertEquals(2.0, PrivacyLocationConstraint.expectedPerturbationDistance(1.0), 1e-9);
        assertEquals(0.4, PrivacyLocationConstraint.expectedPerturbationDistance(5.0), 1e-9);

        assertThrows(IllegalArgumentException.class,
                () -> PrivacyLocationConstraint.expectedPerturbationDistance(0.0));
        assertThrows(IllegalArgumentException.class,
                () -> PrivacyLocationConstraint.expectedPerturbationDistance(-0.5));
        assertThrows(IllegalArgumentException.class,
                () -> PrivacyLocationConstraint.expectedPerturbationDistance(Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> PrivacyLocationConstraint.expectedPerturbationDistance(Double.POSITIVE_INFINITY));

        // Deterministic clamping within tight bounds even with very small epsilon (large noise)
        Coordinate corner = new Coordinate(2.0, 98.0);
        Coordinate p1 = PrivacyLocationConstraint.perturbClamped(
                corner, 0.05, new Random(2025L), 0.0, 100.0, 0.0, 100.0);
        Coordinate p2 = PrivacyLocationConstraint.perturbClamped(
                corner, 0.05, new Random(2025L), 0.0, 100.0, 0.0, 100.0);
        assertEquals(p1, p2);

        Random rng = new Random(77L);
        for (int i = 0; i < 2000; i++) {
            Coordinate clamped = PrivacyLocationConstraint.perturbClamped(
                    corner, 0.05, rng, 0.0, 100.0, 0.0, 100.0);
            assertTrue(clamped.getLongitude() >= 0.0 && clamped.getLongitude() <= 100.0);
            assertTrue(clamped.getLatitude() >= 0.0 && clamped.getLatitude() <= 100.0);
        }

        // Within wide bounds where unclamped stays strictly interior, perturbClamped matches perturb identically
        Coordinate center = new Coordinate(50.0, 50.0);
        Coordinate raw = PrivacyLocationConstraint.perturb(center, 10.0, new Random(31415L));
        Coordinate clampedWide = PrivacyLocationConstraint.perturbClamped(
                center, 10.0, new Random(31415L), -1000.0, 1000.0, -1000.0, 1000.0);
        assertEquals(raw, clampedWide);

        // Degenerate single-point bounding box
        Coordinate pointBox = PrivacyLocationConstraint.perturbClamped(
                center, 0.5, new Random(1L), 10.0, 10.0, 20.0, 20.0);
        assertEquals(new Coordinate(10.0, 20.0), pointBox);

        // Smaller epsilon yields larger mean distance than larger epsilon even when clamped
        Random rSmall = new Random(123L);
        Random rLarge = new Random(123L);
        double distSmall = 0.0;
        double distLarge = 0.0;
        int samples = 1000;
        for (int i = 0; i < samples; i++) {
            distSmall += center.distanceTo(
                    PrivacyLocationConstraint.perturbClamped(center, 0.1, rSmall, 0.0, 100.0, 0.0, 100.0));
            distLarge += center.distanceTo(
                    PrivacyLocationConstraint.perturbClamped(center, 4.0, rLarge, 0.0, 100.0, 0.0, 100.0));
        }
        assertTrue(distSmall / samples > (distLarge / samples) * 5.0);

        // Invalid bounds and arguments rejected
        assertThrows(IllegalArgumentException.class,
                () -> PrivacyLocationConstraint.perturbClamped(null, 1.0, new Random(1L), 0, 10, 0, 10));
        assertThrows(IllegalArgumentException.class,
                () -> PrivacyLocationConstraint.perturbClamped(center, 0.0, new Random(1L), 0, 10, 0, 10));
        assertThrows(IllegalArgumentException.class,
                () -> PrivacyLocationConstraint.perturbClamped(center, 1.0, null, 0, 10, 0, 10));
        assertThrows(IllegalArgumentException.class,
                () -> PrivacyLocationConstraint.perturbClamped(center, 1.0, new Random(1L), 10, 5, 0, 10));
        assertThrows(IllegalArgumentException.class,
                () -> PrivacyLocationConstraint.perturbClamped(center, 1.0, new Random(1L), 0, 10, 10, 5));
        assertThrows(IllegalArgumentException.class,
                () -> PrivacyLocationConstraint.perturbClamped(center, 1.0, new Random(1L), Double.NaN, 10, 0, 10));
        assertThrows(IllegalArgumentException.class,
                () -> PrivacyLocationConstraint.perturbClamped(center, 1.0, new Random(1L), 0, 10, 0, Double.POSITIVE_INFINITY));

        // Guard frozen Coordinate squared-distance semantics
        Coordinate a = new Coordinate(0.0, 0.0);
        Coordinate b = new Coordinate(3.0, 4.0);
        assertEquals(25.0, a.euclideanDistance(b), 1e-9);
        assertEquals(5.0, a.distanceTo(b), 1e-9);
    }
}
