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
import cn.crowdos.kernel.constraint.NodeCapabilityCondition;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.constraint.NoneCondition;
import cn.crowdos.kernel.constraint.ReliabilityCondition;
import cn.crowdos.kernel.constraint.SkillSetCondition;
import cn.crowdos.kernel.resource.AbstractParticipant;
import cn.crowdos.kernel.resource.ability;
import cn.crowdos.kernel.wrapper.DateCondition;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.V16Models;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Live kernel {@link cn.crowdos.kernel.resource.Participant} adapter exposing all
 * {@link ability} condition fields required across all 13 built-in, NWPU paper, and SPI extension algorithms:
 * {@link Coordinate}, {@link DateCondition}, {@link SkillSetCondition},
 * {@link ReliabilityCondition}, {@link BudgetCondition}, {@link NodeCapabilityCondition}, and {@link NoneCondition}.
 */
public class LiveParticipant extends AbstractParticipant {

    public static final int DEFAULT_INITIAL_CREDIBILITY = 60;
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
    private volatile Double latitude;
    private volatile Double longitude;
    private volatile Double locationAccuracyMeters;
    private volatile String userId;
    private volatile String workerTier = V16Models.WorkerTier.TRAINEE.name();
    private volatile int goldAttempts;
    private volatile int goldPassed;
    private volatile double goldAccuracy;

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
    private volatile NodeCapabilityCondition nodeCapability;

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
        this(
                id,
                name,
                x,
                y,
                status,
                kind,
                skills,
                reliability,
                bidCost,
                malicious,
                credibility,
                trusted,
                totalRewards,
                assignedTaskIds,
                lastActiveAt,
                NodeCapabilityCondition.defaultFor(NodeType.HUMAN)
        );
    }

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
            long lastActiveAt,
            NodeCapabilityCondition nodeCapability) {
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
        this.nodeCapability = nodeCapability == null
                ? NodeCapabilityCondition.defaultFor(NodeType.HUMAN)
                : nodeCapability;
        this.noneCondition = new NoneCondition();
    }

    public static NodeCapabilityCondition resolveCapability(
            String rawNodeType,
            Double batteryLevel,
            Double maxRange,
            Double speed,
            Double sensingRadius,
            Double energyPerDistance,
            Double payloadCapacity) {
        NodeType nodeType = NodeType.fromString(rawNodeType);
        NodeCapabilityCondition defaults = NodeCapabilityCondition.defaultFor(nodeType);
        return new NodeCapabilityCondition(
                nodeType,
                batteryLevel != null ? batteryLevel.doubleValue() : defaults.getBatteryLevel(),
                maxRange != null ? maxRange.doubleValue() : defaults.getMaxRange(),
                speed != null ? speed.doubleValue() : defaults.getSpeed(),
                sensingRadius != null ? sensingRadius.doubleValue() : defaults.getSensingRadius(),
                energyPerDistance != null ? energyPerDistance.doubleValue() : defaults.getEnergyPerDistance(),
                payloadCapacity != null ? payloadCapacity.doubleValue() : defaults.getPayloadCapacity()
        );
    }

    public static LiveParticipant fromView(LiveParticipantView view) {
        if (view == null) {
            throw new IllegalArgumentException("LiveParticipantView must not be null");
        }
        int cred = clampCredibility(view.getCredibility());
        NodeType nodeType = NodeType.fromString(view.getNodeType());
        NodeCapabilityCondition defaults = NodeCapabilityCondition.defaultFor(nodeType);
        double battery = (Double.isFinite(view.getBatteryLevel())
                && view.getBatteryLevel() >= 0.0 && view.getBatteryLevel() <= 100.0)
                ? view.getBatteryLevel() : defaults.getBatteryLevel();
        double maxRange = (Double.isFinite(view.getMaxRange()) && view.getMaxRange() > 0.0)
                ? view.getMaxRange() : defaults.getMaxRange();
        double speed = (Double.isFinite(view.getSpeed()) && view.getSpeed() > 0.0)
                ? view.getSpeed() : defaults.getSpeed();
        double sensing = (Double.isFinite(view.getSensingRadius()) && view.getSensingRadius() > 0.0)
                ? view.getSensingRadius() : defaults.getSensingRadius();
        double epd = (Double.isFinite(view.getEnergyPerDistance()) && view.getEnergyPerDistance() >= 0.0)
                ? view.getEnergyPerDistance() : defaults.getEnergyPerDistance();
        double payload = (Double.isFinite(view.getPayloadCapacity()) && view.getPayloadCapacity() >= 0.0)
                ? view.getPayloadCapacity() : defaults.getPayloadCapacity();
        NodeCapabilityCondition capability = new NodeCapabilityCondition(
                nodeType, battery, maxRange, speed, sensing, epd, payload
        );

        LiveParticipant lp = new LiveParticipant(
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
                view.getLastActiveAt(),
                capability
        );
        lp.setLatitude(view.getLatitude());
        lp.setLongitude(view.getLongitude());
        lp.setLocationAccuracyMeters(view.getLocationAccuracyMeters());
        lp.setUserId(view.getUserId());
        lp.setWorkerTier(view.getWorkerTier());
        lp.setGoldAttempts(view.getGoldAttempts());
        lp.setGoldPassed(view.getGoldPassed());
        if (view.getGoldAttempts() == 0 && view.getGoldAccuracy() > 0.0) {
            lp.setGoldAccuracy(view.getGoldAccuracy());
        }
        return lp;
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
        NodeCapabilityCondition cap = this.nodeCapability;
        view.setNodeType(cap.getNodeType().name());
        view.setBatteryLevel(LiveCrowdServiceImpl.round4(cap.getBatteryLevel()));
        view.setMaxRange(LiveCrowdServiceImpl.round4(cap.getMaxRange()));
        view.setSpeed(LiveCrowdServiceImpl.round4(cap.getSpeed()));
        view.setSensingRadius(LiveCrowdServiceImpl.round4(cap.getSensingRadius()));
        view.setEnergyPerDistance(LiveCrowdServiceImpl.round4(cap.getEnergyPerDistance()));
        view.setPayloadCapacity(LiveCrowdServiceImpl.round4(cap.getPayloadCapacity()));
        view.setLatitude(latitude);
        view.setLongitude(longitude);
        view.setLocationAccuracyMeters(locationAccuracyMeters);
        view.setUserId(userId);
        view.setWorkerTier(workerTier);
        view.setGoldAttempts(goldAttempts);
        view.setGoldPassed(goldPassed);
        view.setGoldAccuracy(LiveCrowdServiceImpl.round4(goldAccuracy));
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

    void setLocationInternal(Coordinate coordinate) {
        if (coordinate != null) {
            this.location = coordinate;
        }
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

    public NodeCapabilityCondition getNodeCapability() {
        return nodeCapability;
    }

    public void updateNodeCapability(NodeCapabilityCondition capability) {
        if (capability == null) {
            throw new IllegalArgumentException("NodeCapabilityCondition must not be null");
        }
        this.nodeCapability = capability;
        touchActive();
    }

    public NodeType getNodeType() {
        return nodeCapability.getNodeType();
    }

    public double getBatteryLevel() {
        return nodeCapability.getBatteryLevel();
    }

    public double getMaxRange() {
        return nodeCapability.getMaxRange();
    }

    public double getSpeed() {
        return nodeCapability.getSpeed();
    }

    public double getSensingRadius() {
        return nodeCapability.getSensingRadius();
    }

    public double getEnergyPerDistance() {
        return nodeCapability.getEnergyPerDistance();
    }

    public double getPayloadCapacity() {
        return nodeCapability.getPayloadCapacity();
    }

    public boolean isDepleted() {
        return nodeCapability.getBatteryLevel() <= 0.01;
    }

    public void consumeEnergy(double distance) {
        if (Double.isFinite(distance) && distance > 0.0) {
            this.nodeCapability = this.nodeCapability.consumeEnergy(distance);
        }
    }

    public void setBatteryLevel(double targetBattery) {
        if (!Double.isFinite(targetBattery)) {
            throw new IllegalArgumentException("targetBattery must be finite");
        }
        double clamped = Math.max(0.0, Math.min(100.0, targetBattery));
        this.nodeCapability = this.nodeCapability.withBatteryLevel(clamped);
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

    public Double getLocationAccuracyMeters() {
        return locationAccuracyMeters;
    }

    public void setLocationAccuracyMeters(Double locationAccuracyMeters) {
        this.locationAccuracyMeters = locationAccuracyMeters;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = (userId == null || userId.trim().isEmpty()) ? null : userId.trim();
    }

    public String getWorkerTier() {
        return workerTier;
    }

    public void setWorkerTier(String workerTier) {
        this.workerTier = V16Models.WorkerTier.fromString(workerTier, V16Models.WorkerTier.TRAINEE).name();
    }

    public int getGoldAttempts() {
        return goldAttempts;
    }

    public void setGoldAttempts(int goldAttempts) {
        this.goldAttempts = Math.max(0, goldAttempts);
        recomputeGoldAccuracy();
    }

    public int getGoldPassed() {
        return goldPassed;
    }

    public void setGoldPassed(int goldPassed) {
        this.goldPassed = Math.max(0, goldPassed);
        recomputeGoldAccuracy();
    }

    public double getGoldAccuracy() {
        return goldAccuracy;
    }

    public void setGoldAccuracy(double goldAccuracy) {
        if (Double.isFinite(goldAccuracy)) {
            this.goldAccuracy = Math.max(0.0, Math.min(1.0, goldAccuracy));
        }
    }

    private void recomputeGoldAccuracy() {
        if (this.goldAttempts > 0) {
            this.goldAccuracy = Math.max(0.0, Math.min(1.0, (double) this.goldPassed / (double) this.goldAttempts));
        } else {
            this.goldAccuracy = 0.0;
        }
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
