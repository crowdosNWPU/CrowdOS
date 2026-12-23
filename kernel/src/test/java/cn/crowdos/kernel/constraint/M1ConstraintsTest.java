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
package cn.crowdos.kernel.constraint;

import cn.crowdos.kernel.DecomposeException;
import cn.crowdos.kernel.resource.AbstractParticipant;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.resource.ability;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class M1ConstraintsTest {

    static class FullFeaturedParticipant extends AbstractParticipant {
        @ability
        private final Coordinate location;

        @ability
        private final SkillSetCondition skills;

        @ability
        private final ReliabilityCondition reliability;

        @ability
        private final BudgetCondition budget;

        FullFeaturedParticipant(
                Coordinate location,
                SkillSetCondition skills,
                ReliabilityCondition reliability,
                BudgetCondition budget) {
            this.location = location;
            this.skills = skills;
            this.reliability = reliability;
            this.budget = budget;
            this.status = ParticipantStatus.AVAILABLE;
        }
    }

    static class SkillOnlyParticipant extends AbstractParticipant {
        @ability
        private final SkillSetCondition skills;

        SkillOnlyParticipant(String... skills) {
            this.skills = new SkillSetCondition(skills);
            this.status = ParticipantStatus.AVAILABLE;
        }
    }

    // ==================== SkillSetCondition & SkillSetConstraint ====================

    @Test
    void testSkillSetConditionImmutabilityHasAllAndCoverageRatio() {
        Set<String> mutableSource = new HashSet<>(Arrays.asList("camera", "gps", "lidar"));
        SkillSetCondition condition = new SkillSetCondition(mutableSource);
        mutableSource.add("acoustic");

        assertEquals(3, condition.size());
        assertFalse(condition.hasSkill("acoustic"));
        assertTrue(condition.hasSkill("camera"));
        assertThrows(UnsupportedOperationException.class, () -> condition.getSkills().add("thermal"));

        assertTrue(condition.hasAll(Arrays.asList("camera", "gps")));
        assertTrue(condition.hasAll(Collections.<String>emptyList()));
        assertFalse(condition.hasAll(Arrays.asList("camera", "thermal")));

        assertEquals(1.0, condition.coverageRatio(Arrays.asList("camera", "gps")), 1e-9);
        assertEquals(2.0 / 3.0, condition.coverageRatio(Arrays.asList("camera", "gps", "thermal")), 1e-9);
        assertEquals(0.0, condition.coverageRatio(Arrays.asList("thermal", "radar")), 1e-9);
        assertEquals(1.0, condition.coverageRatio(Collections.<String>emptyList()), 1e-9);

        assertThrows(IllegalArgumentException.class, () -> new SkillSetCondition("camera", " "));
        assertThrows(IllegalArgumentException.class, () -> new SkillSetCondition(Collections.singletonList((String) null)));
    }

    @Test
    void testSkillSetConstraintSatisfyDecomposerAndValidation() throws DecomposeException {
        SkillSetConstraint constraint = new SkillSetConstraint("camera", "gps");
        assertEquals(SkillSetCondition.class, constraint.getConditionClass());
        assertEquals(new HashSet<>(Arrays.asList("camera", "gps")), constraint.getRequiredSkills());
        assertThrows(UnsupportedOperationException.class, () -> constraint.getRequiredSkills().add("imu"));

        assertTrue(constraint.satisfy(new SkillSetCondition("camera", "gps", "imu")));
        assertFalse(constraint.satisfy(new SkillSetCondition("camera")));
        assertFalse(constraint.satisfy(new Coordinate(0, 0)));
        assertEquals(0.5, constraint.coverageScore(new SkillSetCondition("camera")), 1e-9);
        assertEquals(0.0, constraint.coverageScore(new Coordinate(0, 0)), 1e-9);

        List<Constraint> trivial = constraint.decomposer().trivialDecompose();
        assertEquals(1, trivial.size());
        assertEquals(constraint, trivial.get(0));

        List<Constraint> scaled = constraint.decomposer().scaleDecompose(3);
        assertEquals(1, scaled.size());
        assertEquals(constraint, scaled.get(0));

        assertThrows(IllegalArgumentException.class, () -> new SkillSetConstraint((Set<String>) null));
        assertThrows(IllegalArgumentException.class, () -> new SkillSetConstraint("camera", ""));
    }

    // ==================== ReliabilityCondition & ReliabilityThresholdConstraint ====================

    @Test
    void testReliabilityConditionAndConstraint() throws DecomposeException {
        assertEquals(0.0, new ReliabilityCondition(0.0).getReliability(), 1e-9);
        assertEquals(1.0, new ReliabilityCondition(1.0).getReliability(), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> new ReliabilityCondition(-0.01));
        assertThrows(IllegalArgumentException.class, () -> new ReliabilityCondition(1.01));
        assertThrows(IllegalArgumentException.class, () -> new ReliabilityCondition(Double.NaN));

        ReliabilityThresholdConstraint constraint = new ReliabilityThresholdConstraint(0.8);
        assertEquals(ReliabilityCondition.class, constraint.getConditionClass());
        assertEquals(0.8, constraint.getMinReliability(), 1e-9);

        assertTrue(constraint.satisfy(new ReliabilityCondition(0.8)));
        assertTrue(constraint.satisfy(new ReliabilityCondition(0.95)));
        assertFalse(constraint.satisfy(new ReliabilityCondition(0.7999)));
        assertFalse(constraint.satisfy(new BudgetCondition(1.0)));

        List<Constraint> decomposed = constraint.decomposer().trivialDecompose();
        assertEquals(1, decomposed.size());
        assertEquals(constraint, decomposed.get(0));

        assertThrows(IllegalArgumentException.class, () -> new ReliabilityThresholdConstraint(-0.1));
        assertThrows(IllegalArgumentException.class, () -> new ReliabilityThresholdConstraint(1.5));
        assertThrows(IllegalArgumentException.class, () -> new ReliabilityThresholdConstraint(Double.NaN));
    }

    // ==================== BudgetCondition & BudgetConstraint ====================

    @Test
    void testBudgetConditionAndConstraint() throws DecomposeException {
        assertEquals(0.0, new BudgetCondition(0.0).getCost(), 1e-9);
        assertEquals(25.5, new BudgetCondition(25.5).getCost(), 1e-9);
        assertThrows(IllegalArgumentException.class, () -> new BudgetCondition(-1.0));
        assertThrows(IllegalArgumentException.class, () -> new BudgetCondition(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new BudgetCondition(Double.POSITIVE_INFINITY));

        BudgetConstraint constraint = new BudgetConstraint(50.0);
        assertEquals(BudgetCondition.class, constraint.getConditionClass());
        assertEquals(50.0, constraint.getMaxBudget(), 1e-9);

        assertTrue(constraint.satisfy(new BudgetCondition(0.0)));
        assertTrue(constraint.satisfy(new BudgetCondition(50.0)));
        assertFalse(constraint.satisfy(new BudgetCondition(50.01)));
        assertFalse(constraint.satisfy(new ReliabilityCondition(0.9)));

        List<Constraint> decomposed = constraint.decomposer().trivialDecompose();
        assertEquals(1, decomposed.size());
        assertEquals(constraint, decomposed.get(0));

        assertThrows(IllegalArgumentException.class, () -> new BudgetConstraint(-0.01));
        assertThrows(IllegalArgumentException.class, () -> new BudgetConstraint(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new BudgetConstraint(Double.POSITIVE_INFINITY));
    }

    // ==================== PrivacyLocationConstraint ====================

    @Test
    void testPrivacyLocationConstraintDeterminismAndGeoIndistinguishabilityDistribution() throws DecomposeException {
        Coordinate target = new Coordinate(108.9, 34.2);

        // Deterministic perturb(Coordinate, Random)
        PrivacyLocationConstraint c1 = new PrivacyLocationConstraint(target, 2.0, 5.0, 42L);
        PrivacyLocationConstraint c2 = new PrivacyLocationConstraint(target, 2.0, 5.0, 42L);

        Coordinate p1 = c1.perturb(target, new Random(12345L));
        Coordinate p2 = c2.perturb(target, new Random(12345L));
        assertEquals(p1, p2);
        assertNotEquals(target, p1, "Perturbed coordinate should include planar Laplace noise");

        // Deterministic seeded satisfy sequence
        Coordinate near = new Coordinate(108.9, 34.2);
        for (int i = 0; i < 10; i++) {
            assertEquals(c1.satisfy(near), c2.satisfy(near));
        }

        // Wrong condition type returns false
        assertFalse(c1.satisfy(new BudgetCondition(1.0)));

        // High epsilon -> very small noise -> near passes, far fails
        PrivacyLocationConstraint highEps = new PrivacyLocationConstraint(target, 1000.0, 1.0, 7L);
        assertTrue(highEps.satisfy(new Coordinate(108.95, 34.25)));
        assertFalse(highEps.satisfy(new Coordinate(120.0, 40.0)));

        // Empirical planar Laplace radial mean E[r] = 2 / epsilon
        double epsSmall = 0.5;
        double epsLarge = 4.0;
        Random rngSmall = new Random(99L);
        Random rngLarge = new Random(99L);
        int samples = 10000;
        double sumDistSmall = 0.0;
        double sumDistLarge = 0.0;
        for (int i = 0; i < samples; i++) {
            sumDistSmall += target.distanceTo(PrivacyLocationConstraint.perturb(target, epsSmall, rngSmall));
            sumDistLarge += target.distanceTo(PrivacyLocationConstraint.perturb(target, epsLarge, rngLarge));
        }
        double meanSmall = sumDistSmall / samples;
        double meanLarge = sumDistLarge / samples;
        assertEquals(2.0 / epsSmall, meanSmall, 0.15);
        assertEquals(2.0 / epsLarge, meanLarge, 0.05);
        assertTrue(meanSmall > meanLarge * 5.0, "Smaller epsilon must produce strictly stronger perturbation");

        // Decomposer preserves both seeded and unseeded constructors
        List<Constraint> seededDecomposed = c1.decomposer().trivialDecompose();
        assertEquals(1, seededDecomposed.size());
        assertEquals(c1, seededDecomposed.get(0));

        PrivacyLocationConstraint unseeded = new PrivacyLocationConstraint(target, 1.5, 10.0);
        assertNull(unseeded.getSeed());
        List<Constraint> unseededDecomposed = unseeded.decomposer().trivialDecompose();
        assertEquals(1, unseededDecomposed.size());
        assertEquals(unseeded, unseededDecomposed.get(0));

        // Invalid parameters rejected
        assertThrows(IllegalArgumentException.class, () -> new PrivacyLocationConstraint(null, 1.0, 5.0));
        assertThrows(IllegalArgumentException.class, () -> new PrivacyLocationConstraint(target, 0.0, 5.0));
        assertThrows(IllegalArgumentException.class, () -> new PrivacyLocationConstraint(target, -1.0, 5.0));
        assertThrows(IllegalArgumentException.class, () -> new PrivacyLocationConstraint(target, 1.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new PrivacyLocationConstraint(target, 1.0, -5.0));
        assertThrows(IllegalArgumentException.class, () -> c1.perturb(null, new Random(1L)));
        assertThrows(IllegalArgumentException.class, () -> c1.perturb(target, null));
    }

    // ==================== @ability Reflection & AbstractTask.canAssignTo() ====================

    @Test
    void testAllFourConstraintsIntegrateWithAbilityReflectionAndCanAssignTo() {
        Coordinate target = new Coordinate(108.9, 34.2);
        Task richTask = new SimpleTask(
                Arrays.asList(
                        new SkillSetConstraint("camera", "gps"),
                        new ReliabilityThresholdConstraint(0.85),
                        new BudgetConstraint(30.0),
                        new PrivacyLocationConstraint(target, 1000.0, 2.0, 101L)
                ),
                Task.TaskDistributionType.ASSIGNMENT
        );

        FullFeaturedParticipant qualified = new FullFeaturedParticipant(
                new Coordinate(108.92, 34.21),
                new SkillSetCondition("camera", "gps", "noise"),
                new ReliabilityCondition(0.92),
                new BudgetCondition(25.0)
        );
        FullFeaturedParticipant missingSkill = new FullFeaturedParticipant(
                new Coordinate(108.92, 34.21),
                new SkillSetCondition("camera"),
                new ReliabilityCondition(0.92),
                new BudgetCondition(25.0)
        );
        FullFeaturedParticipant lowReliability = new FullFeaturedParticipant(
                new Coordinate(108.92, 34.21),
                new SkillSetCondition("camera", "gps"),
                new ReliabilityCondition(0.60),
                new BudgetCondition(25.0)
        );
        FullFeaturedParticipant overBudget = new FullFeaturedParticipant(
                new Coordinate(108.92, 34.21),
                new SkillSetCondition("camera", "gps"),
                new ReliabilityCondition(0.95),
                new BudgetCondition(45.0)
        );
        FullFeaturedParticipant tooFar = new FullFeaturedParticipant(
                new Coordinate(120.0, 45.0),
                new SkillSetCondition("camera", "gps"),
                new ReliabilityCondition(0.95),
                new BudgetCondition(15.0)
        );
        SkillOnlyParticipant incompleteAbilities = new SkillOnlyParticipant("camera", "gps");

        assertTrue(qualified.hasAbility(SkillSetCondition.class));
        assertTrue(qualified.hasAbility(ReliabilityCondition.class));
        assertTrue(qualified.hasAbility(BudgetCondition.class));
        assertTrue(qualified.hasAbility(Coordinate.class));

        assertTrue(richTask.canAssignTo(qualified));
        assertFalse(richTask.canAssignTo(missingSkill));
        assertFalse(richTask.canAssignTo(lowReliability));
        assertFalse(richTask.canAssignTo(overBudget));
        assertFalse(richTask.canAssignTo(tooFar));
        assertFalse(richTask.canAssignTo(incompleteAbilities));
    }
}
