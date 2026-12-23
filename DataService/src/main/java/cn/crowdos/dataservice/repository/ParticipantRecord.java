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
package cn.crowdos.dataservice.repository;

import cn.crowdos.kernel.constraint.BudgetCondition;
import cn.crowdos.kernel.constraint.Condition;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.ReliabilityCondition;
import cn.crowdos.kernel.constraint.SkillSetCondition;
import cn.crowdos.kernel.resource.Participant;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Serializable DTO representing a persisted CrowdOS participant record.
 */
public class ParticipantRecord {

    private String participantId;
    private String status;
    private Double latitude;
    private Double longitude;
    private List<String> skills;
    private Double reliability;
    private Double bidCost;
    private int credibility;
    private boolean trusted;
    private Map<String, Object> metadata;
    private long registeredAt;
    private long updatedAt;

    public ParticipantRecord() {
        this.skills = new ArrayList<>();
        this.metadata = new LinkedHashMap<>();
    }

    public ParticipantRecord(String participantId, String status) {
        this();
        this.participantId = participantId;
        this.status = status;
        long now = System.currentTimeMillis();
        this.registeredAt = now;
        this.updatedAt = now;
    }

    public ParticipantRecord(
            String participantId,
            String status,
            Double latitude,
            Double longitude,
            List<String> skills,
            Double reliability,
            Double bidCost,
            int credibility,
            boolean trusted,
            Map<String, Object> metadata,
            long registeredAt,
            long updatedAt) {
        this.participantId = participantId;
        this.status = status;
        this.latitude = latitude;
        this.longitude = longitude;
        this.skills = skills == null ? new ArrayList<String>() : new ArrayList<>(skills);
        this.reliability = reliability;
        this.bidCost = bidCost;
        this.credibility = credibility;
        this.trusted = trusted;
        this.metadata = metadata == null ? new LinkedHashMap<String, Object>() : new LinkedHashMap<>(metadata);
        this.registeredAt = registeredAt;
        this.updatedAt = updatedAt;
    }

    /**
     * Creates a {@link ParticipantRecord} snapshot from a kernel {@link Participant} instance.
     *
     * @param participantId unique participant identifier
     * @param participant   kernel participant instance
     * @return populated participant record
     */
    public static ParticipantRecord fromParticipant(String participantId, Participant participant) {
        if (participantId == null || participantId.trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        if (participant == null) {
            throw new IllegalArgumentException("participant must not be null");
        }
        ParticipantRecord record = new ParticipantRecord(
                participantId.trim(),
                participant.getStatus() != null ? participant.getStatus().name() : null
        );
        if (participant.hasAbility(Coordinate.class)) {
            Condition c = participant.getAbility(Coordinate.class);
            if (c instanceof Coordinate) {
                Coordinate coordinate = (Coordinate) c;
                record.setLatitude(coordinate.getLatitude());
                record.setLongitude(coordinate.getLongitude());
            }
        }
        if (participant.hasAbility(SkillSetCondition.class)) {
            Condition c = participant.getAbility(SkillSetCondition.class);
            if (c instanceof SkillSetCondition) {
                record.setSkills(new ArrayList<>(((SkillSetCondition) c).getSkills()));
            }
        }
        if (participant.hasAbility(ReliabilityCondition.class)) {
            Condition c = participant.getAbility(ReliabilityCondition.class);
            if (c instanceof ReliabilityCondition) {
                record.setReliability(((ReliabilityCondition) c).getReliability());
            }
        }
        if (participant.hasAbility(BudgetCondition.class)) {
            Condition c = participant.getAbility(BudgetCondition.class);
            if (c instanceof BudgetCondition) {
                record.setBidCost(((BudgetCondition) c).getCost());
            }
        }
        return record;
    }

    /**
     * Returns a defensive shallow copy of this record.
     *
     * @return copied record
     */
    public ParticipantRecord copy() {
        return new ParticipantRecord(
                participantId,
                status,
                latitude,
                longitude,
                skills,
                reliability,
                bidCost,
                credibility,
                trusted,
                metadata,
                registeredAt,
                updatedAt
        );
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Double getLatitude() {
        return latitude;
    }

    public void setLatitude(Double latitude) {
        this.latitude = latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public void setLongitude(Double longitude) {
        this.longitude = longitude;
    }

    public List<String> getSkills() {
        return skills;
    }

    public void setSkills(List<String> skills) {
        this.skills = skills == null ? new ArrayList<String>() : new ArrayList<>(skills);
    }

    public Double getReliability() {
        return reliability;
    }

    public void setReliability(Double reliability) {
        this.reliability = reliability;
    }

    public Double getBidCost() {
        return bidCost;
    }

    public void setBidCost(Double bidCost) {
        this.bidCost = bidCost;
    }

    public int getCredibility() {
        return credibility;
    }

    public void setCredibility(int credibility) {
        this.credibility = credibility;
    }

    public boolean isTrusted() {
        return trusted;
    }

    public void setTrusted(boolean trusted) {
        this.trusted = trusted;
    }

    public Map<String, Object> getMetadata() {
        return metadata;
    }

    public void setMetadata(Map<String, Object> metadata) {
        this.metadata = metadata == null ? new LinkedHashMap<String, Object>() : new LinkedHashMap<>(metadata);
    }

    public long getRegisteredAt() {
        return registeredAt;
    }

    public void setRegisteredAt(long registeredAt) {
        this.registeredAt = registeredAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ParticipantRecord)) return false;
        ParticipantRecord that = (ParticipantRecord) o;
        return credibility == that.credibility
                && trusted == that.trusted
                && registeredAt == that.registeredAt
                && updatedAt == that.updatedAt
                && Objects.equals(participantId, that.participantId)
                && Objects.equals(status, that.status)
                && Objects.equals(latitude, that.latitude)
                && Objects.equals(longitude, that.longitude)
                && Objects.equals(skills, that.skills)
                && Objects.equals(reliability, that.reliability)
                && Objects.equals(bidCost, that.bidCost)
                && Objects.equals(metadata, that.metadata);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                participantId, status, latitude, longitude, skills, reliability,
                bidCost, credibility, trusted, metadata, registeredAt, updatedAt
        );
    }

    @Override
    public String toString() {
        return "ParticipantRecord{"
                + "participantId='" + participantId + '\''
                + ", status='" + status + '\''
                + ", latitude=" + latitude
                + ", longitude=" + longitude
                + ", skills=" + skills
                + ", reliability=" + reliability
                + ", bidCost=" + bidCost
                + ", credibility=" + credibility
                + ", trusted=" + trusted
                + '}';
    }
}
