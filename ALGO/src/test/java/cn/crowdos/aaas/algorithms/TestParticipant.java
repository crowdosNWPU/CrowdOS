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
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.constraint.ReliabilityCondition;
import cn.crowdos.kernel.constraint.SkillSetCondition;
import cn.crowdos.kernel.resource.AbstractParticipant;
import cn.crowdos.kernel.resource.ability;

/**
 * Multi-ability test participant supporting spatial, skill, reliability, and budget conditions.
 */
public class TestParticipant extends AbstractParticipant {

    private final String id;

    @ability
    private final Coordinate location;

    @ability
    private final SkillSetCondition skills;

    @ability
    private final ReliabilityCondition reliability;

    @ability
    private final BudgetCondition budget;

    @ability
    private final NodeCapabilityCondition nodeCapability;

    private TestParticipant(Builder builder) {
        this.id = builder.id;
        this.location = builder.location;
        this.skills = builder.skills;
        this.reliability = builder.reliability;
        this.budget = builder.budget;
        this.nodeCapability = builder.nodeCapability;
        this.status = builder.status;
    }

    public static Builder builder(String id) {
        return new Builder(id);
    }

    public String getId() {
        return id;
    }

    @Override
    public String toString() {
        return "TestParticipant{" + id + "}";
    }

    public static final class Builder {
        private final String id;
        private Coordinate location;
        private SkillSetCondition skills;
        private ReliabilityCondition reliability;
        private BudgetCondition budget;
        private NodeCapabilityCondition nodeCapability;
        private ParticipantStatus status = ParticipantStatus.AVAILABLE;

        private Builder(String id) {
            this.id = id;
        }

        public Builder location(double lon, double lat) {
            this.location = new Coordinate(lon, lat);
            return this;
        }

        public Builder skills(String... skills) {
            this.skills = new SkillSetCondition(skills);
            return this;
        }

        public Builder reliability(double reliability) {
            this.reliability = new ReliabilityCondition(reliability);
            return this;
        }

        public Builder cost(double cost) {
            this.budget = new BudgetCondition(cost);
            return this;
        }

        public Builder nodeCapability(NodeCapabilityCondition nodeCapability) {
            this.nodeCapability = nodeCapability;
            return this;
        }

        public Builder nodeType(NodeType nodeType) {
            this.nodeCapability = NodeCapabilityCondition.defaultFor(nodeType);
            return this;
        }

        public Builder status(ParticipantStatus status) {
            this.status = status;
            return this;
        }

        public TestParticipant build() {
            return new TestParticipant(this);
        }
    }
}
