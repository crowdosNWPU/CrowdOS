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

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * JSON-serializable specification of a simulated crowdsourcing participant.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class SimulatedParticipantSpec {

    private String id;
    private double x;
    private double y;
    private List<String> skills = new ArrayList<>();
    private double reliability = 1.0;
    private double bidCost = 0.0;
    private int arrivalSlot = 0;
    private boolean available = true;

    /**
     * Default no-arg constructor for Jackson deserialization.
     */
    public SimulatedParticipantSpec() {
    }

    public SimulatedParticipantSpec(
            String id,
            double x,
            double y,
            List<String> skills,
            double reliability,
            double bidCost,
            int arrivalSlot,
            boolean available) {
        this.id = id;
        this.x = x;
        this.y = y;
        setSkills(skills);
        this.reliability = reliability;
        this.bidCost = bidCost;
        this.arrivalSlot = arrivalSlot;
        this.available = available;
        validate();
    }

    /**
     * Validates all field invariants for this participant specification.
     */
    public void validate() {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Participant id must not be null or blank");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Participant coordinates must be finite: (" + x + ", " + y + ")");
        }
        if (!Double.isFinite(reliability) || reliability < 0.0 || reliability > 1.0) {
            throw new IllegalArgumentException("Participant reliability must be within [0.0, 1.0], got: " + reliability);
        }
        if (!Double.isFinite(bidCost) || bidCost < 0.0) {
            throw new IllegalArgumentException("Participant bidCost must be finite and >= 0, got: " + bidCost);
        }
        if (arrivalSlot < 0) {
            throw new IllegalArgumentException("Participant arrivalSlot must be >= 0, got: " + arrivalSlot);
        }
        if (skills != null) {
            for (String skill : skills) {
                if (skill == null || skill.trim().isEmpty()) {
                    throw new IllegalArgumentException("Participant skill must not be null or blank");
                }
            }
        }
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id == null ? null : id.trim();
    }

    public double getX() {
        return x;
    }

    public void setX(double x) {
        this.x = x;
    }

    public double getY() {
        return y;
    }

    public void setY(double y) {
        this.y = y;
    }

    public List<String> getSkills() {
        return skills == null ? Collections.<String>emptyList() : Collections.unmodifiableList(skills);
    }

    public void setSkills(List<String> skills) {
        if (skills == null) {
            this.skills = new ArrayList<>();
        } else {
            List<String> cleaned = new ArrayList<>(skills.size());
            for (String skill : skills) {
                if (skill != null && !skill.trim().isEmpty()) {
                    cleaned.add(skill.trim());
                } else {
                    cleaned.add(skill);
                }
            }
            this.skills = cleaned;
        }
    }

    public double getReliability() {
        return reliability;
    }

    public void setReliability(double reliability) {
        this.reliability = reliability;
    }

    public double getBidCost() {
        return bidCost;
    }

    public void setBidCost(double bidCost) {
        this.bidCost = bidCost;
    }

    public int getArrivalSlot() {
        return arrivalSlot;
    }

    public void setArrivalSlot(int arrivalSlot) {
        this.arrivalSlot = arrivalSlot;
    }

    public boolean isAvailable() {
        return available;
    }

    public void setAvailable(boolean available) {
        this.available = available;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SimulatedParticipantSpec)) return false;
        SimulatedParticipantSpec that = (SimulatedParticipantSpec) o;
        return Double.compare(that.x, x) == 0
                && Double.compare(that.y, y) == 0
                && Double.compare(that.reliability, reliability) == 0
                && Double.compare(that.bidCost, bidCost) == 0
                && arrivalSlot == that.arrivalSlot
                && available == that.available
                && Objects.equals(id, that.id)
                && Objects.equals(skills, that.skills);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, x, y, skills, reliability, bidCost, arrivalSlot, available);
    }

    @Override
    public String toString() {
        return "SimulatedParticipantSpec{"
                + "id='" + id + '\''
                + ", x=" + x
                + ", y=" + y
                + ", skills=" + skills
                + ", reliability=" + reliability
                + ", bidCost=" + bidCost
                + ", arrivalSlot=" + arrivalSlot
                + ", available=" + available
                + '}';
    }
}
