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
package cn.crowdos.aaas.algorithms;

import cn.crowdos.kernel.constraint.BudgetCondition;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Condition;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.DependenceConstraint;
import cn.crowdos.kernel.constraint.HeterogeneousNodeConstraint;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.constraint.PrivacyLocationConstraint;
import cn.crowdos.kernel.constraint.ReliabilityCondition;
import cn.crowdos.kernel.constraint.ReliabilityThresholdConstraint;
import cn.crowdos.kernel.constraint.SkillSetCondition;
import cn.crowdos.kernel.constraint.SkillSetConstraint;
import cn.crowdos.kernel.constraint.SpatioPoint;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.kernel.system.SystemResourceCollection;
import cn.crowdos.kernel.system.SystemResourceHandler;
import cn.crowdos.kernel.system.resource.ParticipantPool;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Shared constraint-extraction, spatial-distance, and defensive eligibility helpers
 * used across CrowdOS paper algorithms in {@code crowdos-aaas}.
 */
public final class AlgorithmSupport {

    private static final Field DEPENDENCE_PREVIOUS_TASKS_FIELD = resolveField(DependenceConstraint.class, "previousTasks");
    private static final Field SPATIO_POINT_CENTER_FIELD = resolveField(SpatioPoint.class, "center");

    private AlgorithmSupport() {
    }

    private static Field resolveField(Class<?> clazz, String fieldName) {
        try {
            Field field = clazz.getDeclaredField(fieldName);
            field.setAccessible(true);
            return field;
        } catch (NoSuchFieldException | SecurityException e) {
            return null;
        }
    }

    /**
     * Retrieves all currently available participants from the given {@link SystemResourceCollection}.
     *
     * @param resourceCollection kernel system resources
     * @return list of available non-null participants
     */
    public static List<Participant> getAvailableParticipants(SystemResourceCollection resourceCollection) {
        if (resourceCollection == null) {
            return Collections.emptyList();
        }
        SystemResourceHandler<ParticipantPool> poolHandler =
                resourceCollection.getResourceHandler(ParticipantPool.class);
        if (poolHandler == null) {
            throw new IllegalStateException("ParticipantPool is not registered in SystemResourceCollection");
        }
        ParticipantPool pool = poolHandler.getResourceView();
        if (pool == null) {
            return Collections.emptyList();
        }
        List<Participant> available = new ArrayList<>();
        for (Participant participant : pool) {
            if (participant != null && participant.available()) {
                available.add(participant);
            }
        }
        return available;
    }

    /**
     * Extracts a participant's {@link Coordinate} ability if present.
     *
     * @param participant candidate participant
     * @return coordinate or {@code null}
     */
    public static Coordinate extractCoordinate(Participant participant) {
        if (participant == null) {
            return null;
        }
        Condition ability = participant.getAbility(Coordinate.class);
        return (ability instanceof Coordinate) ? (Coordinate) ability : null;
    }

    /**
     * Extracts the target {@link Coordinate} from a task's spatial constraint
     * ({@link POIConstraint}, {@link PrivacyLocationConstraint}, or {@link SpatioPoint}).
     *
     * @param task target task
     * @return task location coordinate, or {@code null} if no spatial constraint is present
     */
    public static Coordinate extractTaskLocation(Task task) {
        if (task == null || task.constraints() == null) {
            return null;
        }
        for (Constraint constraint : task.constraints()) {
            if (constraint instanceof POIConstraint) {
                return ((POIConstraint) constraint).getLocation();
            }
            if (constraint instanceof PrivacyLocationConstraint) {
                return ((PrivacyLocationConstraint) constraint).getTargetLocation();
            }
            if (constraint instanceof SpatioPoint && SPATIO_POINT_CENTER_FIELD != null) {
                try {
                    Object center = SPATIO_POINT_CENTER_FIELD.get(constraint);
                    if (center instanceof Coordinate) {
                        return (Coordinate) center;
                    }
                } catch (IllegalAccessException ignored) {
                    // Fall through to other constraints
                }
            }
        }
        return null;
    }

    /**
     * Extracts the first {@link PrivacyLocationConstraint} attached to the task, or {@code null}.
     *
     * @param task target task
     * @return privacy location constraint or {@code null}
     */
    public static PrivacyLocationConstraint extractPrivacyLocationConstraint(Task task) {
        if (task == null || task.constraints() == null) {
            return null;
        }
        for (Constraint constraint : task.constraints()) {
            if (constraint instanceof PrivacyLocationConstraint) {
                return (PrivacyLocationConstraint) constraint;
            }
        }
        return null;
    }

    /**
     * Extracts the first {@link POIConstraint} attached to the task, or {@code null}.
     *
     * @param task target task
     * @return POI constraint or {@code null}
     */
    public static POIConstraint extractPoiConstraint(Task task) {
        if (task == null || task.constraints() == null) {
            return null;
        }
        for (Constraint constraint : task.constraints()) {
            if (constraint instanceof POIConstraint) {
                return (POIConstraint) constraint;
            }
        }
        return null;
    }

    /**
     * Extracts the tightest {@link BudgetConstraint} maximum budget on the task,
     * or {@link Double#POSITIVE_INFINITY} if none is specified.
     *
     * @param task target task
     * @return budget upper bound
     */
    public static double extractBudgetLimit(Task task) {
        if (task == null || task.constraints() == null) {
            return Double.POSITIVE_INFINITY;
        }
        double minBudget = Double.POSITIVE_INFINITY;
        for (Constraint constraint : task.constraints()) {
            if (constraint instanceof BudgetConstraint) {
                double maxBudget = ((BudgetConstraint) constraint).getMaxBudget();
                if (maxBudget < minBudget) {
                    minBudget = maxBudget;
                }
            }
        }
        return minBudget;
    }

    /**
     * Extracts a participant's bid/execution cost from {@link BudgetCondition},
     * falling back to {@code defaultCost} if absent.
     *
     * @param participant candidate participant
     * @param defaultCost fallback cost when no {@link BudgetCondition} is present
     * @return non-negative cost
     */
    public static double extractWorkerCost(Participant participant, double defaultCost) {
        if (participant == null) {
            return defaultCost;
        }
        Condition ability = participant.getAbility(BudgetCondition.class);
        if (ability instanceof BudgetCondition) {
            return ((BudgetCondition) ability).getCost();
        }
        return defaultCost;
    }

    /**
     * Checks whether a participant explicitly carries a {@link BudgetCondition}.
     *
     * @param participant candidate participant
     * @return {@code true} if {@link BudgetCondition} is present
     */
    public static boolean hasWorkerCost(Participant participant) {
        return participant != null && participant.getAbility(BudgetCondition.class) instanceof BudgetCondition;
    }

    /**
     * Extracts the union of all required skills across {@link SkillSetConstraint}s on the task.
     *
     * @param task target task
     * @return immutable set of required skill names (possibly empty)
     */
    public static Set<String> extractRequiredSkills(Task task) {
        if (task == null || task.constraints() == null) {
            return Collections.emptySet();
        }
        Set<String> required = new LinkedHashSet<>();
        for (Constraint constraint : task.constraints()) {
            if (constraint instanceof SkillSetConstraint) {
                required.addAll(((SkillSetConstraint) constraint).getRequiredSkills());
            }
        }
        return required.isEmpty() ? Collections.<String>emptySet() : Collections.unmodifiableSet(required);
    }

    /**
     * Extracts the skill set possessed by a participant via {@link SkillSetCondition}.
     *
     * @param participant candidate participant
     * @return immutable set of skills (empty if absent)
     */
    public static Set<String> extractWorkerSkills(Participant participant) {
        if (participant == null) {
            return Collections.emptySet();
        }
        Condition ability = participant.getAbility(SkillSetCondition.class);
        if (ability instanceof SkillSetCondition) {
            return ((SkillSetCondition) ability).getSkills();
        }
        return Collections.emptySet();
    }

    /**
     * Extracts the highest required reliability threshold across {@link ReliabilityThresholdConstraint}s
     * on the task, or {@code defaultThreshold} if none is attached.
     *
     * @param task             target task
     * @param defaultThreshold fallback threshold when unconstrained
     * @return target reliability threshold in {@code [0, 1]}
     */
    public static double extractReliabilityThreshold(Task task, double defaultThreshold) {
        if (task == null || task.constraints() == null) {
            return defaultThreshold;
        }
        double threshold = -1.0;
        for (Constraint constraint : task.constraints()) {
            if (constraint instanceof ReliabilityThresholdConstraint) {
                double minRel = ((ReliabilityThresholdConstraint) constraint).getMinReliability();
                if (minRel > threshold) {
                    threshold = minRel;
                }
            }
        }
        return threshold >= 0.0 ? threshold : defaultThreshold;
    }

    /**
     * Extracts a participant's reliability probability from {@link ReliabilityCondition},
     * falling back to {@code defaultReliability} if absent.
     *
     * @param participant        candidate participant
     * @param defaultReliability fallback reliability
     * @return reliability in {@code [0, 1]}
     */
    public static double extractWorkerReliability(Participant participant, double defaultReliability) {
        if (participant == null) {
            return defaultReliability;
        }
        Condition ability = participant.getAbility(ReliabilityCondition.class);
        if (ability instanceof ReliabilityCondition) {
            return ((ReliabilityCondition) ability).getReliability();
        }
        return defaultReliability;
    }

    /**
     * Extracts a participant's {@link NodeCapabilityCondition} ability if present.
     *
     * @param participant candidate participant
     * @return node capability condition or {@code null}
     */
    public static NodeCapabilityCondition extractNodeCapability(Participant participant) {
        if (participant == null) {
            return null;
        }
        Condition ability = participant.getAbility(NodeCapabilityCondition.class);
        return (ability instanceof NodeCapabilityCondition) ? (NodeCapabilityCondition) ability : null;
    }

    /**
     * Extracts the first {@link HeterogeneousNodeConstraint} attached to the task, or {@code null}.
     *
     * @param task target task
     * @return heterogeneous node constraint or {@code null}
     */
    public static HeterogeneousNodeConstraint extractHeterogeneousConstraint(Task task) {
        if (task == null || task.constraints() == null) {
            return null;
        }
        for (Constraint constraint : task.constraints()) {
            if (constraint instanceof HeterogeneousNodeConstraint) {
                return (HeterogeneousNodeConstraint) constraint;
            }
        }
        return null;
    }

    /**
     * Extracts predecessor tasks declared via {@link DependenceConstraint} on the given task.
     *
     * @param task target task
     * @return list of predecessor tasks (never null)
     */
    @SuppressWarnings("unchecked")
    public static List<Task> extractDependencies(Task task) {
        if (task == null || task.constraints() == null || DEPENDENCE_PREVIOUS_TASKS_FIELD == null) {
            return Collections.emptyList();
        }
        List<Task> dependencies = new ArrayList<>();
        for (Constraint constraint : task.constraints()) {
            if (constraint instanceof DependenceConstraint) {
                try {
                    Object value = DEPENDENCE_PREVIOUS_TASKS_FIELD.get(constraint);
                    if (value instanceof List) {
                        for (Object item : (List<?>) value) {
                            if (item instanceof Task) {
                                dependencies.add((Task) item);
                            }
                        }
                    }
                } catch (IllegalAccessException ignored) {
                    // Ignore inaccessible field
                }
            }
        }
        return dependencies;
    }

    /**
     * Evaluates whether a participant satisfies every constraint on {@code task} EXCEPT those
     * whose type is assignable from any class in {@code ignoredConstraintTypes}.
     *
     * <p>This enables algorithms such as {@link OnlineMultiSkillFactory}, {@link RobustTAFactory},
     * {@link CompactDAGFactory}, and {@link PrivacyTruthfulAuctionFactory} to handle team-level,
     * DAG-level, or privacy-perturbed constraints directly while still honoring all other
     * task constraints.</p>
     *
     * @param task                   target task
     * @param participant            candidate participant
     * @param ignoredConstraintTypes constraint classes handled directly by the caller
     * @return {@code true} if the participant is available and satisfies all non-ignored constraints
     */
    public static boolean satisfiesConstraintsIgnoring(
            Task task,
            Participant participant,
            Set<Class<? extends Constraint>> ignoredConstraintTypes) {
        if (task == null || participant == null || !participant.available()) {
            return false;
        }
        List<Constraint> constraints = task.constraints();
        if (constraints == null || constraints.isEmpty()) {
            return true;
        }
        for (Constraint constraint : constraints) {
            if (constraint == null) {
                continue;
            }
            if (isIgnored(constraint, ignoredConstraintTypes)) {
                continue;
            }
            if (constraint instanceof DependenceConstraint) {
                if (!constraint.satisfy()) {
                    return false;
                }
                continue;
            }
            Class<? extends Condition> conditionClass = constraint.getConditionClass();
            if (!participant.hasAbility(conditionClass)) {
                return false;
            }
            if (!constraint.satisfy(participant.getAbility(conditionClass))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isIgnored(Constraint constraint, Set<Class<? extends Constraint>> ignoredTypes) {
        if (ignoredTypes == null || ignoredTypes.isEmpty()) {
            return false;
        }
        for (Class<? extends Constraint> ignored : ignoredTypes) {
            if (ignored != null && ignored.isAssignableFrom(constraint.getClass())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Computes Euclidean distance between two coordinates, returning {@code 0.0} when either is {@code null}.
     *
     * @param a first coordinate
     * @param b second coordinate
     * @return Euclidean distance ({@code >= 0.0})
     */
    public static double distance(Coordinate a, Coordinate b) {
        if (a == null || b == null) {
            return 0.0;
        }
        return a.distanceTo(b);
    }

    /**
     * Creates an assignment list containing {@code taskCount} empty participant lists.
     *
     * @param taskCount number of tasks
     * @return mutable list of empty participant lists
     */
    public static List<List<Participant>> emptyScheme(int taskCount) {
        List<List<Participant>> result = new ArrayList<>(Math.max(0, taskCount));
        for (int i = 0; i < taskCount; i++) {
            result.add(new ArrayList<Participant>());
        }
        return result;
    }
}
