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

import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.DependenceConstraint;
import cn.crowdos.kernel.constraint.HeterogeneousNodeConstraint;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.constraint.ReliabilityThresholdConstraint;
import cn.crowdos.kernel.constraint.SkillSetConstraint;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Simulated CrowdOS task backed by {@link SimulatedTaskSpec} and configured with a single
 * {@link POIConstraint} plus optional {@link SkillSetConstraint},
 * {@link ReliabilityThresholdConstraint}, {@link BudgetConstraint}, {@link DependenceConstraint},
 * and {@link HeterogeneousNodeConstraint} (attached only when heterogeneous restrictions are specified).
 */
public class SimTask extends SimpleTask {

    private final String id;
    private final SimulatedTaskSpec spec;
    private final Coordinate location;
    private final List<Task> dependencies;
    private final HeterogeneousNodeConstraint heterogeneousConstraint;

    public SimTask(SimulatedTaskSpec spec) {
        this(spec, Collections.<Task>emptyList());
    }

    public SimTask(SimulatedTaskSpec spec, List<Task> predecessorTasks) {
        super(buildConstraints(spec, predecessorTasks), TaskDistributionType.ASSIGNMENT);
        this.id = spec.getId();
        this.spec = spec;
        this.location = new Coordinate(spec.getX(), spec.getY());
        this.heterogeneousConstraint = spec.toHeterogeneousNodeConstraint();
        if (predecessorTasks == null || predecessorTasks.isEmpty()) {
            this.dependencies = Collections.emptyList();
        } else {
            this.dependencies = Collections.unmodifiableList(new ArrayList<>(predecessorTasks));
        }
    }

    private static List<Constraint> buildConstraints(SimulatedTaskSpec spec, List<Task> predecessorTasks) {
        if (spec == null) {
            throw new IllegalArgumentException("SimulatedTaskSpec must not be null");
        }
        spec.validate();
        List<Constraint> constraints = new ArrayList<>();
        constraints.add(new POIConstraint(new Coordinate(spec.getX(), spec.getY()), spec.getRadius()));

        if (!spec.getRequiredSkills().isEmpty()) {
            constraints.add(new SkillSetConstraint(spec.getRequiredSkills()));
        }
        if (spec.getMinReliability() != null) {
            constraints.add(new ReliabilityThresholdConstraint(spec.getMinReliability().doubleValue()));
        }
        if (spec.getMaxBudget() != null) {
            constraints.add(new BudgetConstraint(spec.getMaxBudget().doubleValue()));
        }
        if (predecessorTasks != null && !predecessorTasks.isEmpty()) {
            constraints.add(new DependenceConstraint(new ArrayList<>(predecessorTasks)));
        }
        HeterogeneousNodeConstraint heteroConstraint = spec.toHeterogeneousNodeConstraint();
        if (heteroConstraint != null) {
            constraints.add(heteroConstraint);
        }
        return Collections.unmodifiableList(constraints);
    }

    public String getId() {
        return id;
    }

    public SimulatedTaskSpec getSpec() {
        return spec;
    }

    public Coordinate getLocation() {
        return location;
    }

    public List<Task> getDependencies() {
        return dependencies;
    }

    public HeterogeneousNodeConstraint getHeterogeneousConstraint() {
        return heterogeneousConstraint;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SimTask)) return false;
        SimTask that = (SimTask) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "SimTask{id='" + id + "', location=" + location
                + ", radius=" + spec.getRadius()
                + ", status=" + status + '}';
    }
}
