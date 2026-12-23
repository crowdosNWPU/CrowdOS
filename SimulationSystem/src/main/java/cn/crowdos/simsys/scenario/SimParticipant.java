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
import cn.crowdos.kernel.resource.AbstractParticipant;
import cn.crowdos.kernel.resource.ability;

import java.util.Objects;

/**
 * Simulated CrowdOS participant backed by {@link SimulatedParticipantSpec}, exposing
 * spatial location, skill set, reliability, budget, and {@link NoneCondition} abilities via {@link ability}.
 */
public class SimParticipant extends AbstractParticipant {

    private final String id;
    private final SimulatedParticipantSpec spec;

    @ability
    private final Coordinate location;

    @ability
    private final SkillSetCondition skillSet;

    @ability
    private final ReliabilityCondition reliability;

    @ability
    private final BudgetCondition budget;

    @ability
    private final NoneCondition noneCondition;

    public SimParticipant(SimulatedParticipantSpec spec) {
        if (spec == null) {
            throw new IllegalArgumentException("SimulatedParticipantSpec must not be null");
        }
        spec.validate();
        this.id = spec.getId();
        this.spec = spec;
        this.location = new Coordinate(spec.getX(), spec.getY());
        this.skillSet = new SkillSetCondition(spec.getSkills());
        this.reliability = new ReliabilityCondition(spec.getReliability());
        this.budget = new BudgetCondition(spec.getBidCost());
        this.noneCondition = new NoneCondition();
        this.status = spec.isAvailable() ? ParticipantStatus.AVAILABLE : ParticipantStatus.DISABLED;
    }

    public String getId() {
        return id;
    }

    public SimulatedParticipantSpec getSpec() {
        return spec;
    }

    public Coordinate getLocation() {
        return location;
    }

    public SkillSetCondition getSkillSet() {
        return skillSet;
    }

    public ReliabilityCondition getReliabilityCondition() {
        return reliability;
    }

    public BudgetCondition getBudgetCondition() {
        return budget;
    }

    public double getReliability() {
        return reliability.getReliability();
    }

    public double getBidCost() {
        return budget.getCost();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SimParticipant)) return false;
        SimParticipant that = (SimParticipant) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "SimParticipant{id='" + id + "', location=" + location
                + ", reliability=" + reliability.getReliability()
                + ", bidCost=" + budget.getCost()
                + ", status=" + status + '}';
    }
}
