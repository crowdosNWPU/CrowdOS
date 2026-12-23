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
package cn.crowdos.server.service;

import cn.crowdos.kernel.constraint.BudgetCondition;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.NoneCondition;
import cn.crowdos.kernel.constraint.ReliabilityCondition;
import cn.crowdos.kernel.constraint.SkillSetCondition;
import cn.crowdos.kernel.resource.AbstractParticipant;
import cn.crowdos.kernel.resource.ability;
import cn.crowdos.kernel.wrapper.DateCondition;
import cn.crowdos.server.model.LiveParticipantView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Live kernel {@link cn.crowdos.kernel.resource.Participant} adapter exposing all
 * {@link ability} condition fields required across all 11 built-in and NWPU paper algorithms:
 * {@link Coordinate}, {@link DateCondition}, {@link SkillSetCondition},
 * {@link ReliabilityCondition}, {@link BudgetCondition}, and {@link NoneCondition}.
 */
public class LiveParticipant extends AbstractParticipant {

    public static final int DEFAULT_INITIAL_CREDIBILITY = 55;
    public static final int TRUSTED_CREDIBILITY_THRESHOLD = 60;

    private final String id;
    private String name;
    private String kind;
    private boolean malicious;
    private int credibility;
    private boolean trusted;
    private double totalRewards;
    private final List<String> assignedTaskIds = new ArrayList<>();
    private long lastActiveAt;

    @ability
    private volatile Coordinate location;

    @ability
    private volatile DateCondition activeTime;

    @ability
    private volatile SkillSetCondition skillSet;

    @ability
    private volatile ReliabilityCondition reliabilityCondition;

    @ability
    private volatile BudgetCondition budgetCondition;

    @ability
    private final NoneCondition noneCondition;

    public LiveParticipant(
            String id,
            String name,
            double x,
            double y,
            ParticipantStatus status,
            String kind,
            List<String> skills,
            double reliability,
            double bidCost,
            boolean malicious,
            int credibility,
            boolean trusted,
            double totalRewards,
            List<String> assignedTaskIds,
            long lastActiveAt) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Participant id must not be null or blank");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Participant coordinates must be finite");
        }
        if (!Double.isFinite(reliability) || reliability < 0.0 || reliability > 1.0) {
            throw new IllegalArgumentException("Participant reliability must be within [0.0, 1.0]");
        }
        if (!Double.isFinite(bidCost) || bidCost < 0.0) {
            throw new IllegalArgumentException("Participant bidCost must be finite and >= 0");
        }
        this.id = id.trim();
        this.name = (name == null || name.trim().isEmpty()) ? this.id : name.trim();
        this.status = status == null ? ParticipantStatus.AVAILABLE : status;
        this.kind = normalizeKind(kind);
        this.malicious = malicious;
        this.credibility = clampCredibility(credibility);
        this.trusted = trusted;
        this.totalRewards = Double.isFinite(totalRewards) && totalRewards >= 0.0 ? totalRewards : 0.0;
        if (assignedTaskIds != null) {
            setAssignedTaskIds(assignedTaskIds);
        }
        this.lastActiveAt = lastActiveAt > 0L ? lastActiveAt : System.currentTimeMillis();

        this.location = new Coordinate(x, y);
        this.activeTime = new DateCondition();
        this.skillSet = new SkillSetCondition(sanitizeSkills(skills));
        this.reliabilityCondition = new ReliabilityCondition(reliability);
        this.budgetCondition = new BudgetCondition(bidCost);
        this.noneCondition = new NoneCondition();
    }

    public static LiveParticipant fromView(LiveParticipantView view) {
        if (view == null) {
            throw new IllegalArgumentException("LiveParticipantView must not be null");
        }
        int cred = clampCredibility(view.getCredibility());
        return new LiveParticipant(
                view.getId(),
                view.getName(),
                view.getX(),
                view.getY(),
                parseStatus(view.getStatus()),
                view.getKind(),
                view.getSkills(),
                view.getReliability(),
                view.getBidCost(),
                view.isMalicious(),
                cred,
                view.isTrusted(),
                view.getTotalRewards(),
                view.getAssignedTaskIds(),
                view.getLastActiveAt()
        );
    }

    public LiveParticipantView toView() {
        LiveParticipantView view = new LiveParticipantView();
        view.setId(id);
        view.setName(name);
        view.setX(location.getLongitude());
        view.setY(location.getLatitude());
        view.setStatus(status == null ? ParticipantStatus.AVAILABLE.name() : status.name());
        view.setKind(kind);
        view.setSkills(new ArrayList<>(skillSet.getSkills()));
        view.setReliability(reliabilityCondition.getReliability());
        view.setBidCost(budgetCondition.getCost());
        view.setMalicious(malicious);
        view.setCredibility(credibility);
        view.setTrusted(trusted);
        view.setTotalRewards(totalRewards);
        view.setAssignedTaskIds(new ArrayList<>(assignedTaskIds));
        view.setLastActiveAt(lastActiveAt);
        return view;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        if (name != null && !name.trim().isEmpty()) {
            this.name = name.trim();
        }
    }

    public double getX() {
        return location.getLongitude();
    }

    public double getY() {
        return location.getLatitude();
    }

    public Coordinate getLocation() {
        return location;
    }

    public void updateLocation(double x, double y) {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Participant coordinates must be finite");
        }
        this.location = new Coordinate(x, y);
        touchActive();
    }

    public DateCondition getActiveTime() {
        return activeTime;
    }

    public void touchActive() {
        long now = System.currentTimeMillis();
        this.lastActiveAt = now;
        this.activeTime = new DateCondition(now);
    }

    public String getKind() {
        return kind;
    }

    public boolean isVirtual() {
        return "VIRTUAL".equalsIgnoreCase(kind);
    }

    public boolean isHuman() {
        return !isVirtual();
    }

    public SkillSetCondition getSkillSet() {
        return skillSet;
    }

    public List<String> getSkills() {
        return Collections.unmodifiableList(new ArrayList<>(skillSet.getSkills()));
    }

    public void updateSkills(List<String> skills) {
        this.skillSet = new SkillSetCondition(sanitizeSkills(skills));
        touchActive();
    }

    public ReliabilityCondition getReliabilityCondition() {
        return reliabilityCondition;
    }

    public double getReliability() {
        return reliabilityCondition.getReliability();
    }

    public void updateReliability(double reliability) {
        if (!Double.isFinite(reliability) || reliability < 0.0 || reliability > 1.0) {
            throw new IllegalArgumentException("Participant reliability must be within [0.0, 1.0]");
        }
        this.reliabilityCondition = new ReliabilityCondition(reliability);
        touchActive();
    }

    public BudgetCondition getBudgetCondition() {
        return budgetCondition;
    }

    public double getBidCost() {
        return budgetCondition.getCost();
    }

    public void updateBidCost(double bidCost) {
        if (!Double.isFinite(bidCost) || bidCost < 0.0) {
            throw new IllegalArgumentException("Participant bidCost must be finite and >= 0");
        }
        this.budgetCondition = new BudgetCondition(bidCost);
        touchActive();
    }

    public NoneCondition getNoneCondition() {
        return noneCondition;
    }

    public boolean isMalicious() {
        return malicious;
    }

    public void setMalicious(boolean malicious) {
        this.malicious = malicious;
    }

    public int getCredibility() {
        return credibility;
    }

    public void setCredibility(int credibility) {
        this.credibility = clampCredibility(credibility);
        this.trusted = this.credibility >= TRUSTED_CREDIBILITY_THRESHOLD;
    }

    public boolean isTrusted() {
        return trusted;
    }

    public void setTrusted(boolean trusted) {
        this.trusted = trusted;
    }

    public double getTotalRewards() {
        return totalRewards;
    }

    public void setTotalRewards(double totalRewards) {
        this.totalRewards = Double.isFinite(totalRewards) && totalRewards >= 0.0 ? totalRewards : 0.0;
    }

    public void addReward(double delta) {
        if (Double.isFinite(delta)) {
            this.totalRewards = Math.max(0.0, this.totalRewards + delta);
        }
    }

    public List<String> getAssignedTaskIds() {
        return Collections.unmodifiableList(new ArrayList<>(assignedTaskIds));
    }

    public void setAssignedTaskIds(List<String> taskIds) {
        assignedTaskIds.clear();
        if (taskIds != null) {
            Set<String> dedup = new LinkedHashSet<>();
            for (String taskId : taskIds) {
                if (taskId != null && !taskId.trim().isEmpty()) {
                    dedup.add(taskId.trim());
                }
            }
            assignedTaskIds.addAll(dedup);
        }
    }

    public void addAssignedTaskId(String taskId) {
        if (taskId != null && !taskId.trim().isEmpty()) {
            String trimmed = taskId.trim();
            if (!assignedTaskIds.contains(trimmed)) {
                assignedTaskIds.add(trimmed);
            }
        }
    }

    public void removeAssignedTaskId(String taskId) {
        if (taskId != null) {
            assignedTaskIds.remove(taskId.trim());
        }
    }

    public long getLastActiveAt() {
        return lastActiveAt;
    }

    public void setLastActiveAt(long lastActiveAt) {
        this.lastActiveAt = lastActiveAt;
    }

    public static ParticipantStatus parseStatus(String rawStatus) {
        if (rawStatus == null || rawStatus.trim().isEmpty()) {
            return ParticipantStatus.AVAILABLE;
        }
        String upper = rawStatus.trim().toUpperCase(Locale.ROOT);
        if ("AVAILABLE".equals(upper) || "ONLINE".equals(upper)) {
            return ParticipantStatus.AVAILABLE;
        }
        if ("BUSY".equals(upper)) {
            return ParticipantStatus.BUSY;
        }
        if ("DISABLED".equals(upper) || "OFFLINE".equals(upper)) {
            return ParticipantStatus.DISABLED;
        }
        throw new IllegalArgumentException(
                "Invalid participant status '" + rawStatus + "'. Expected AVAILABLE, BUSY, or DISABLED."
        );
    }

    public static String normalizeKind(String rawKind) {
        if (rawKind == null || rawKind.trim().isEmpty()) {
            return "HUMAN";
        }
        String upper = rawKind.trim().toUpperCase(Locale.ROOT);
        if ("VIRTUAL".equals(upper)) {
            return "VIRTUAL";
        }
        if ("HUMAN".equals(upper)) {
            return "HUMAN";
        }
        throw new IllegalArgumentException("Invalid participant kind '" + rawKind + "'. Expected HUMAN or VIRTUAL.");
    }

    public static int clampCredibility(int value) {
        if (value < 0) {
            return 0;
        }
        if (value > 100) {
            return 100;
        }
        return value;
    }

    private static List<String> sanitizeSkills(List<String> skills) {
        if (skills == null || skills.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> cleaned = new LinkedHashSet<>();
        for (String s : skills) {
            if (s != null && !s.trim().isEmpty()) {
                cleaned.add(s.trim());
            }
        }
        return new ArrayList<>(cleaned);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof LiveParticipant)) return false;
        LiveParticipant that = (LiveParticipant) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "LiveParticipant{id='" + id + "', name='" + name + "', kind='" + kind
                + "', location=" + location + ", status=" + status + '}';
    }
}
