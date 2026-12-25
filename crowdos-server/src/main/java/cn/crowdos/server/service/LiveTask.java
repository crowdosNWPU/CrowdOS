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

import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.kernel.constraint.BudgetConstraint;
import cn.crowdos.kernel.constraint.Constraint;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.constraint.DependenceConstraint;
import cn.crowdos.kernel.constraint.HeterogeneousNodeConstraint;
import cn.crowdos.kernel.constraint.InvalidConstraintException;
import cn.crowdos.kernel.constraint.NodeType;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.constraint.PrivacyLocationConstraint;
import cn.crowdos.kernel.constraint.ReliabilityThresholdConstraint;
import cn.crowdos.kernel.constraint.SimpleTimeConstraint;
import cn.crowdos.kernel.constraint.SkillSetConstraint;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.server.model.AssignmentResponseStatus;
import cn.crowdos.server.model.EvaluateTaskResponse;
import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.V16Models;
import cn.crowdos.server.model.VerificationMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Live kernel {@link Task} adapter bridging {@link LiveTaskView} metadata with CrowdOS kernel
 * constraints ({@link POIConstraint}, {@link SimpleTimeConstraint}, optional
 * {@link SkillSetConstraint}, {@link ReliabilityThresholdConstraint}, {@link BudgetConstraint},
 * {@link DependenceConstraint}, and optional {@link PrivacyLocationConstraint} helper) so all
 * 11 built-in and NWPU paper scheduling algorithms run seamlessly without casting errors.
 */
public class LiveTask extends SimpleTask {

    private static final long ONE_DAY_MILLIS = 24L * 60L * 60L * 1000L;
    private static final long ONE_YEAR_MILLIS = 365L * ONE_DAY_MILLIS;

    private final String id;
    private String title;
    private String description;
    private Coordinate location;
    private double radius;
    private final String taskType;
    private List<String> requiredSkills;
    private final Double minReliability;
    private final Double maxBudget;
    private double rewardPool;
    private final List<String> dependencyTaskIds;
    private int minSubmissions;
    private final Double trueValue;
    private final long createdAt;
    private final List<String> allowedNodeTypes;
    private final Double minBatteryLevel;
    private final Double minSpeed;
    private final Double minSensingRadius;
    private final Double minPayloadCapacity;
    private final Double requiredRange;

    private String liveStatus;
    private final List<String> assignedParticipantIds = new ArrayList<>();
    private int submissionCount;
    private QualityReport qualityReport;
    private final Map<String, Double> rewardAllocations = new LinkedHashMap<>();
    private VerificationMode verificationMode = VerificationMode.TRO_CONSENSUS;
    private boolean autoSettleOnMinSubmissions = true;
    private boolean openForClaim = true;
    private boolean settled;
    private Long settledAt;
    private EvaluateTaskResponse lastTruthPreview;
    private final Map<String, AssignmentResponseStatus> assignmentResponses = new LinkedHashMap<>();
    private String campaignId;
    private Double latitude;
    private Double longitude;
    private Double geofenceMeters;
    private String coordinateMode = "SIM_GRID";
    private String formTemplateId;
    private FormTemplate formSchema;
    private String referenceMediaId;
    private String referenceImageUrl;
    private boolean requireWatermark;
    private String parentTaskId;
    private String groupId;
    private String groupType = "SINGLE";
    private String bundleId;
    private Integer slaMinutes;
    private Long expiresAt;
    private Integer maxReassignCount;
    private int reassignCount;
    private Long interruptedAt;
    private String interruptReason;
    private String reusedFromSubmissionId;
    private String workspaceId = V16Models.DEFAULT_WORKSPACE_ID;
    private boolean goldStandard;
    private Double goldExpectedNumeric;
    private Double goldNumericTolerance = V16Models.DEFAULT_GOLD_NUMERIC_TOLERANCE;
    private String goldExpectedCategory;
    private String minWorkerTier = V16Models.WorkerTier.TRAINEE.name();
    private boolean requireSecondReview;
    private final List<String> annotationLabels = new ArrayList<>();
    private String creatorUserId;
    private String creatorDisplayName;
    private Long deletedAt;
    private String deletedBy;
    private String deleteReason;

    public LiveTask(
            String id,
            String title,
            String description,
            double x,
            double y,
            double radius,
            String taskType,
            String liveStatus,
            List<String> requiredSkills,
            Double minReliability,
            Double maxBudget,
            double rewardPool,
            List<String> dependencyTaskIds,
            List<Task> predecessorTasks,
            int minSubmissions,
            Double trueValue,
            long createdAt) {
        this(
                id,
                title,
                description,
                x,
                y,
                radius,
                taskType,
                liveStatus,
                requiredSkills,
                minReliability,
                maxBudget,
                rewardPool,
                dependencyTaskIds,
                predecessorTasks,
                minSubmissions,
                trueValue,
                createdAt,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    public LiveTask(
            String id,
            String title,
            String description,
            double x,
            double y,
            double radius,
            String taskType,
            String liveStatus,
            List<String> requiredSkills,
            Double minReliability,
            Double maxBudget,
            double rewardPool,
            List<String> dependencyTaskIds,
            List<Task> predecessorTasks,
            int minSubmissions,
            Double trueValue,
            long createdAt,
            List<String> allowedNodeTypes,
            Double minBatteryLevel,
            Double minSpeed,
            Double minSensingRadius,
            Double minPayloadCapacity,
            Double requiredRange) {
        super(
                buildConstraints(
                        x, y, radius, requiredSkills, minReliability, maxBudget, predecessorTasks, createdAt,
                        allowedNodeTypes, minBatteryLevel, minSpeed, minSensingRadius, minPayloadCapacity, requiredRange
                ),
                TaskDistributionType.ASSIGNMENT
        );
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Task id must not be null or blank");
        }
        this.id = id.trim();
        this.title = (title == null || title.trim().isEmpty()) ? this.id : title.trim();
        this.description = description == null ? "" : description.trim();
        this.location = new Coordinate(x, y);
        this.radius = radius;
        this.taskType = normalizeTaskType(taskType);
        this.requiredSkills = Collections.unmodifiableList(sanitizeStrings(requiredSkills));
        this.minReliability = minReliability;
        this.maxBudget = maxBudget;
        this.rewardPool = rewardPool;
        this.dependencyTaskIds = Collections.unmodifiableList(sanitizeStrings(dependencyTaskIds));
        this.minSubmissions = Math.max(1, minSubmissions);
        this.trueValue = trueValue;
        this.createdAt = createdAt > 0L ? createdAt : System.currentTimeMillis();
        List<NodeType> parsedTypes = parseAllowedNodeTypes(allowedNodeTypes);
        List<String> normalizedTypes = new ArrayList<>(parsedTypes.size());
        for (NodeType nt : parsedTypes) {
            normalizedTypes.add(nt.name());
        }
        this.allowedNodeTypes = Collections.unmodifiableList(normalizedTypes);
        this.minBatteryLevel = minBatteryLevel;
        this.minSpeed = minSpeed;
        this.minSensingRadius = minSensingRadius;
        this.minPayloadCapacity = minPayloadCapacity;
        this.requiredRange = requiredRange;
        setLiveStatus(liveStatus);
    }

    private static List<Constraint> buildConstraints(
            double x,
            double y,
            double radius,
            List<String> requiredSkills,
            Double minReliability,
            Double maxBudget,
            List<Task> predecessorTasks,
            long createdAt,
            List<String> allowedNodeTypes,
            Double minBatteryLevel,
            Double minSpeed,
            Double minSensingRadius,
            Double minPayloadCapacity,
            Double requiredRange) {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Task coordinates must be finite");
        }
        if (!Double.isFinite(radius) || radius <= 0.0) {
            throw new IllegalArgumentException("Task radius must be finite and > 0");
        }
        if (minReliability != null && (!Double.isFinite(minReliability.doubleValue())
                || minReliability.doubleValue() < 0.0 || minReliability.doubleValue() > 1.0)) {
            throw new IllegalArgumentException("Task minReliability must be within [0.0, 1.0]");
        }
        if (maxBudget != null && (!Double.isFinite(maxBudget.doubleValue()) || maxBudget.doubleValue() < 0.0)) {
            throw new IllegalArgumentException("Task maxBudget must be finite and >= 0");
        }
        if (minBatteryLevel != null && (!Double.isFinite(minBatteryLevel.doubleValue())
                || minBatteryLevel.doubleValue() < 0.0 || minBatteryLevel.doubleValue() > 100.0)) {
            throw new IllegalArgumentException("Task minBatteryLevel must be within [0.0, 100.0]");
        }
        if (minSpeed != null && (!Double.isFinite(minSpeed.doubleValue()) || minSpeed.doubleValue() < 0.0)) {
            throw new IllegalArgumentException("Task minSpeed must be finite and >= 0");
        }
        if (minSensingRadius != null
                && (!Double.isFinite(minSensingRadius.doubleValue()) || minSensingRadius.doubleValue() < 0.0)) {
            throw new IllegalArgumentException("Task minSensingRadius must be finite and >= 0");
        }
        if (minPayloadCapacity != null
                && (!Double.isFinite(minPayloadCapacity.doubleValue()) || minPayloadCapacity.doubleValue() < 0.0)) {
            throw new IllegalArgumentException("Task minPayloadCapacity must be finite and >= 0");
        }
        if (requiredRange != null
                && (!Double.isFinite(requiredRange.doubleValue()) || requiredRange.doubleValue() < 0.0)) {
            throw new IllegalArgumentException("Task requiredRange must be finite and >= 0");
        }

        List<Constraint> list = new ArrayList<>();
        // Exactly one POIConstraint is required by AbstractDistanceMatrixAlgoFactory (PTMost, T_Most, T_Random, GGA_I)
        list.add(new POIConstraint(new Coordinate(x, y), radius));

        long anchor = createdAt > 0L ? createdAt : System.currentTimeMillis();
        try {
            list.add(new SimpleTimeConstraint(new Date(anchor - ONE_DAY_MILLIS), new Date(anchor + ONE_YEAR_MILLIS)));
        } catch (InvalidConstraintException e) {
            throw new IllegalStateException("Failed to construct SimpleTimeConstraint", e);
        }

        List<String> cleanSkills = sanitizeStrings(requiredSkills);
        if (!cleanSkills.isEmpty()) {
            list.add(new SkillSetConstraint(cleanSkills));
        }
        if (minReliability != null) {
            list.add(new ReliabilityThresholdConstraint(minReliability.doubleValue()));
        }
        if (maxBudget != null) {
            list.add(new BudgetConstraint(maxBudget.doubleValue()));
        }
        if (predecessorTasks != null && !predecessorTasks.isEmpty()) {
            list.add(new DependenceConstraint(new ArrayList<>(predecessorTasks)));
        }

        List<NodeType> parsedNodeTypes = parseAllowedNodeTypes(allowedNodeTypes);
        double minBatt = minBatteryLevel != null ? minBatteryLevel.doubleValue() : 0.0;
        double minSpd = minSpeed != null ? minSpeed.doubleValue() : 0.0;
        double minSens = minSensingRadius != null ? minSensingRadius.doubleValue() : 0.0;
        double minPay = minPayloadCapacity != null ? minPayloadCapacity.doubleValue() : 0.0;
        double reqRng = requiredRange != null ? requiredRange.doubleValue() : 0.0;
        if (!parsedNodeTypes.isEmpty()
                || minBatt > 0.0
                || minSpd > 0.0
                || minSens > 0.0
                || minPay > 0.0
                || reqRng > 0.0) {
            list.add(new HeterogeneousNodeConstraint(
                    parsedNodeTypes, minBatt, minSpd, minSens, minPay, reqRng
            ));
        }
        return list;
    }

    private static List<NodeType> parseAllowedNodeTypes(List<String> rawTypes) {
        if (rawTypes == null || rawTypes.isEmpty()) {
            return Collections.emptyList();
        }
        Set<NodeType> unique = new LinkedHashSet<>();
        for (String raw : rawTypes) {
            if (raw != null && !raw.trim().isEmpty()) {
                unique.add(NodeType.fromString(raw.trim()));
            }
        }
        return new ArrayList<>(unique);
    }

    /**
     * Constructs a {@link PrivacyLocationConstraint} matching this task's spatial target and radius.
     *
     * @param epsilon Geo-Indistinguishability privacy parameter ({@code > 0})
     * @param seed    optional deterministic seed
     * @return configured {@link PrivacyLocationConstraint}
     */
    public PrivacyLocationConstraint createPrivacyLocationConstraint(double epsilon, Long seed) {
        if (seed != null) {
            return new PrivacyLocationConstraint(location, epsilon, radius, seed.longValue());
        }
        return new PrivacyLocationConstraint(location, epsilon, radius);
    }

    public LiveTaskView toView() {
        LiveTaskView view = new LiveTaskView();
        view.setId(id);
        view.setTitle(title);
        view.setDescription(description);
        view.setX(location.getLongitude());
        view.setY(location.getLatitude());
        view.setRadius(radius);
        view.setTaskType(taskType);
        view.setStatus(liveStatus);
        view.setRequiredSkills(new ArrayList<>(requiredSkills));
        view.setMinReliability(minReliability);
        view.setMaxBudget(maxBudget);
        view.setRewardPool(rewardPool);
        view.setDependencyTaskIds(new ArrayList<>(dependencyTaskIds));
        view.setMinSubmissions(minSubmissions);
        view.setAssignedParticipantIds(new ArrayList<>(assignedParticipantIds));
        view.setSubmissionCount(submissionCount);
        view.setQualityReport(qualityReport);
        view.setRewardAllocations(new LinkedHashMap<>(rewardAllocations));
        view.setTrueValue(trueValue);
        view.setCreatedAt(createdAt);
        view.setAllowedNodeTypes(new ArrayList<>(allowedNodeTypes));
        view.setMinBatteryLevel(minBatteryLevel);
        view.setMinSpeed(minSpeed);
        view.setMinSensingRadius(minSensingRadius);
        view.setMinPayloadCapacity(minPayloadCapacity);
        view.setRequiredRange(requiredRange);
        view.setVerificationMode(verificationMode != null ? verificationMode.name() : VerificationMode.TRO_CONSENSUS.name());
        view.setAutoSettleOnMinSubmissions(autoSettleOnMinSubmissions);
        view.setOpenForClaim(openForClaim);
        view.setSettled(settled);
        view.setSettledAt(settledAt);
        view.setLastTruthPreview(lastTruthPreview);
        Map<String, String> responseViews = new LinkedHashMap<>();
        for (Map.Entry<String, AssignmentResponseStatus> entry : assignmentResponses.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                responseViews.put(entry.getKey(), entry.getValue().name());
            }
        }
        view.setAssignmentResponses(responseViews);
        view.setCampaignId(campaignId);
        view.setLatitude(latitude);
        view.setLongitude(longitude);
        view.setGeofenceMeters(geofenceMeters);
        view.setCoordinateMode(coordinateMode);
        view.setFormTemplateId(formTemplateId);
        view.setFormSchema(formSchema);
        view.setReferenceMediaId(referenceMediaId);
        view.setReferenceImageUrl(referenceImageUrl);
        view.setRequireWatermark(requireWatermark);
        view.setParentTaskId(parentTaskId);
        view.setGroupId(groupId);
        view.setGroupType(groupType);
        view.setBundleId(bundleId);
        view.setSlaMinutes(slaMinutes);
        view.setExpiresAt(expiresAt);
        view.setMaxReassignCount(maxReassignCount);
        view.setReassignCount(reassignCount);
        view.setInterruptedAt(interruptedAt);
        view.setInterruptReason(interruptReason);
        view.setReusedFromSubmissionId(reusedFromSubmissionId);
        view.setWorkspaceId(workspaceId);
        view.setGoldStandard(goldStandard);
        view.setGoldExpectedNumeric(goldExpectedNumeric);
        view.setGoldNumericTolerance(goldNumericTolerance);
        view.setGoldExpectedCategory(goldExpectedCategory);
        view.setMinWorkerTier(minWorkerTier);
        view.setRequireSecondReview(requireSecondReview);
        view.setAnnotationLabels(new ArrayList<>(annotationLabels));
        view.setCreatorUserId(creatorUserId);
        view.setCreatorDisplayName(creatorDisplayName);
        view.setDeletedAt(deletedAt);
        view.setDeletedBy(deletedBy);
        view.setDeleteReason(deleteReason);
        return view;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        if (title == null || title.trim().isEmpty()) {
            throw new IllegalArgumentException("Task title must not be blank");
        }
        this.title = title.trim();
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description == null ? "" : description.trim();
    }

    public Coordinate getLocation() {
        return location;
    }

    public double getX() {
        return location.getLongitude();
    }

    public double getY() {
        return location.getLatitude();
    }

    public double getRadius() {
        return radius;
    }

    /**
     * Atomically updates spatial coordinates, logical radius, and required skills on this task
     * while keeping the underlying kernel {@link POIConstraint} and {@link SkillSetConstraint}
     * synchronized in place.
     */
    public void updateSpatialAndSkillConstraints(
            double x,
            double y,
            double radius,
            List<String> requiredSkills) {
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Task coordinates must be finite");
        }
        if (!Double.isFinite(radius) || radius <= 0.0) {
            throw new IllegalArgumentException("Task radius must be finite and > 0");
        }
        Coordinate nextCoord = new Coordinate(x, y);
        List<String> cleanSkills = Collections.unmodifiableList(sanitizeStrings(requiredSkills));
        this.location = nextCoord;
        this.radius = radius;
        this.requiredSkills = cleanSkills;

        if (this.constraints != null) {
            List<Constraint> updated = new ArrayList<>(this.constraints.size() + 1);
            updated.add(new POIConstraint(nextCoord, radius));
            for (Constraint c : this.constraints) {
                if (c instanceof POIConstraint || c instanceof SkillSetConstraint) {
                    continue;
                }
                updated.add(c);
            }
            if (!cleanSkills.isEmpty()) {
                updated.add(new SkillSetConstraint(cleanSkills));
            }
            this.constraints.clear();
            this.constraints.addAll(updated);
        }
    }

    public String getTaskType() {
        return taskType;
    }

    public String getLiveStatus() {
        return liveStatus;
    }

    public void setLiveStatus(String statusStr) {
        String normalized = normalizeLiveStatus(statusStr);
        this.liveStatus = normalized;
        if ("COMPLETED".equals(normalized) || "CLOSED".equals(normalized)) {
            setTaskStatus(TaskStatus.FINISHED);
        } else if ("IN_PROGRESS".equals(normalized)) {
            setTaskStatus(TaskStatus.IN_PROGRESS);
        } else {
            setTaskStatus(TaskStatus.READY);
        }
    }

    public List<String> getRequiredSkills() {
        return requiredSkills;
    }

    public Double getMinReliability() {
        return minReliability;
    }

    public Double getMaxBudget() {
        return maxBudget;
    }

    public double getRewardPool() {
        return rewardPool;
    }

    public void setRewardPool(double rewardPool) {
        if (!Double.isFinite(rewardPool) || rewardPool < 0.0) {
            throw new IllegalArgumentException("rewardPool must be finite and >= 0");
        }
        this.rewardPool = rewardPool;
    }

    public List<String> getDependencyTaskIds() {
        return dependencyTaskIds;
    }

    public int getMinSubmissions() {
        return minSubmissions;
    }

    public void setMinSubmissions(int minSubmissions) {
        if (minSubmissions < 1) {
            throw new IllegalArgumentException("minSubmissions must be >= 1");
        }
        this.minSubmissions = minSubmissions;
    }

    public Double getTrueValue() {
        return trueValue;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public List<String> getAllowedNodeTypes() {
        return allowedNodeTypes;
    }

    public Double getMinBatteryLevel() {
        return minBatteryLevel;
    }

    public Double getMinSpeed() {
        return minSpeed;
    }

    public Double getMinSensingRadius() {
        return minSensingRadius;
    }

    public Double getMinPayloadCapacity() {
        return minPayloadCapacity;
    }

    public Double getRequiredRange() {
        return requiredRange;
    }

    public List<String> getAssignedParticipantIds() {
        return Collections.unmodifiableList(new ArrayList<>(assignedParticipantIds));
    }

    public void setAssignedParticipantIds(List<String> participantIds) {
        assignedParticipantIds.clear();
        if (participantIds != null) {
            Set<String> dedup = new LinkedHashSet<>();
            for (String pid : participantIds) {
                if (pid != null && !pid.trim().isEmpty()) {
                    dedup.add(pid.trim());
                }
            }
            assignedParticipantIds.addAll(dedup);
        }
    }

    public int getSubmissionCount() {
        return submissionCount;
    }

    public void setSubmissionCount(int submissionCount) {
        this.submissionCount = Math.max(0, submissionCount);
    }

    public QualityReport getQualityReport() {
        return qualityReport;
    }

    public void setQualityReport(QualityReport qualityReport) {
        this.qualityReport = qualityReport;
    }

    public Map<String, Double> getRewardAllocations() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(rewardAllocations));
    }

    public void setRewardAllocations(Map<String, Double> allocations) {
        rewardAllocations.clear();
        if (allocations != null) {
            rewardAllocations.putAll(allocations);
        }
    }

    public VerificationMode getVerificationMode() {
        return verificationMode;
    }

    public void setVerificationMode(VerificationMode verificationMode) {
        this.verificationMode = verificationMode == null ? VerificationMode.TRO_CONSENSUS : verificationMode;
    }

    public boolean isAutoSettleOnMinSubmissions() {
        return autoSettleOnMinSubmissions;
    }

    public void setAutoSettleOnMinSubmissions(boolean autoSettleOnMinSubmissions) {
        this.autoSettleOnMinSubmissions = autoSettleOnMinSubmissions;
    }

    public boolean isOpenForClaim() {
        return openForClaim;
    }

    public void setOpenForClaim(boolean openForClaim) {
        this.openForClaim = openForClaim;
    }

    public boolean isSettled() {
        return settled;
    }

    public void setSettled(boolean settled) {
        this.settled = settled;
    }

    public Long getSettledAt() {
        return settledAt;
    }

    public void setSettledAt(Long settledAt) {
        this.settledAt = settledAt;
    }

    public EvaluateTaskResponse getLastTruthPreview() {
        return lastTruthPreview;
    }

    public void setLastTruthPreview(EvaluateTaskResponse lastTruthPreview) {
        this.lastTruthPreview = lastTruthPreview;
    }

    public Map<String, AssignmentResponseStatus> getAssignmentResponses() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(assignmentResponses));
    }

    public void setAssignmentResponse(String participantId, AssignmentResponseStatus status) {
        if (participantId != null && !participantId.trim().isEmpty()) {
            String trimmed = participantId.trim();
            if (status == null) {
                assignmentResponses.remove(trimmed);
            } else {
                assignmentResponses.put(trimmed, status);
            }
        }
    }

    public void setAssignmentResponses(Map<String, AssignmentResponseStatus> responses) {
        assignmentResponses.clear();
        if (responses != null) {
            for (Map.Entry<String, AssignmentResponseStatus> entry : responses.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().trim().isEmpty() && entry.getValue() != null) {
                    assignmentResponses.put(entry.getKey().trim(), entry.getValue());
                }
            }
        }
    }

    public void setAssignmentResponsesFromStrings(Map<String, String> responses) {
        assignmentResponses.clear();
        if (responses != null) {
            for (Map.Entry<String, String> entry : responses.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().trim().isEmpty() && entry.getValue() != null) {
                    assignmentResponses.put(
                            entry.getKey().trim(),
                            AssignmentResponseStatus.fromString(entry.getValue(), AssignmentResponseStatus.ASSIGNED)
                    );
                }
            }
        }
    }

    public String getCampaignId() {
        return campaignId;
    }

    public void setCampaignId(String campaignId) {
        this.campaignId = (campaignId == null || campaignId.trim().isEmpty()) ? null : campaignId.trim();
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

    public Double getGeofenceMeters() {
        return geofenceMeters;
    }

    public void setGeofenceMeters(Double geofenceMeters) {
        this.geofenceMeters = geofenceMeters;
    }

    public String getCoordinateMode() {
        return coordinateMode;
    }

    public void setCoordinateMode(String coordinateMode) {
        this.coordinateMode = (coordinateMode == null || coordinateMode.trim().isEmpty())
                ? "SIM_GRID"
                : coordinateMode.trim().toUpperCase(Locale.ROOT);
    }

    public String getFormTemplateId() {
        return formTemplateId;
    }

    public void setFormTemplateId(String formTemplateId) {
        this.formTemplateId = (formTemplateId == null || formTemplateId.trim().isEmpty()) ? null : formTemplateId.trim();
    }

    public FormTemplate getFormSchema() {
        return formSchema == null ? null : new FormTemplate(formSchema);
    }

    public void setFormSchema(FormTemplate formSchema) {
        this.formSchema = formSchema == null ? null : new FormTemplate(formSchema);
    }

    public String getReferenceMediaId() {
        return referenceMediaId;
    }

    public void setReferenceMediaId(String referenceMediaId) {
        this.referenceMediaId = (referenceMediaId == null || referenceMediaId.trim().isEmpty())
                ? null
                : referenceMediaId.trim();
    }

    public String getReferenceImageUrl() {
        return referenceImageUrl;
    }

    public void setReferenceImageUrl(String referenceImageUrl) {
        this.referenceImageUrl = (referenceImageUrl == null || referenceImageUrl.trim().isEmpty())
                ? null
                : referenceImageUrl.trim();
    }

    public boolean isRequireWatermark() {
        return requireWatermark;
    }

    public void setRequireWatermark(boolean requireWatermark) {
        this.requireWatermark = requireWatermark;
    }

    public String getParentTaskId() {
        return parentTaskId;
    }

    public void setParentTaskId(String parentTaskId) {
        this.parentTaskId = (parentTaskId == null || parentTaskId.trim().isEmpty())
                ? null
                : parentTaskId.trim();
    }

    public String getGroupId() {
        return groupId;
    }

    public void setGroupId(String groupId) {
        this.groupId = (groupId == null || groupId.trim().isEmpty())
                ? null
                : groupId.trim();
    }

    public String getGroupType() {
        return groupType;
    }

    public void setGroupType(String groupType) {
        this.groupType = (groupType == null || groupType.trim().isEmpty())
                ? "SINGLE"
                : groupType.trim().toUpperCase(Locale.ROOT);
    }

    public String getBundleId() {
        return bundleId;
    }

    public void setBundleId(String bundleId) {
        this.bundleId = (bundleId == null || bundleId.trim().isEmpty())
                ? null
                : bundleId.trim();
    }

    public Integer getSlaMinutes() {
        return slaMinutes;
    }

    public void setSlaMinutes(Integer slaMinutes) {
        this.slaMinutes = slaMinutes;
    }

    public Long getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Long expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Integer getMaxReassignCount() {
        return maxReassignCount;
    }

    public void setMaxReassignCount(Integer maxReassignCount) {
        this.maxReassignCount = maxReassignCount;
    }

    public int getReassignCount() {
        return reassignCount;
    }

    public void setReassignCount(int reassignCount) {
        this.reassignCount = Math.max(0, reassignCount);
    }

    public Long getInterruptedAt() {
        return interruptedAt;
    }

    public void setInterruptedAt(Long interruptedAt) {
        this.interruptedAt = interruptedAt;
    }

    public String getInterruptReason() {
        return interruptReason;
    }

    public void setInterruptReason(String interruptReason) {
        this.interruptReason = (interruptReason == null || interruptReason.trim().isEmpty())
                ? null
                : interruptReason.trim();
    }

    public String getReusedFromSubmissionId() {
        return reusedFromSubmissionId;
    }

    public void setReusedFromSubmissionId(String reusedFromSubmissionId) {
        this.reusedFromSubmissionId = (reusedFromSubmissionId == null || reusedFromSubmissionId.trim().isEmpty())
                ? null
                : reusedFromSubmissionId.trim();
    }

    public String getWorkspaceId() {
        return workspaceId;
    }

    public void setWorkspaceId(String workspaceId) {
        this.workspaceId = (workspaceId == null || workspaceId.trim().isEmpty())
                ? V16Models.DEFAULT_WORKSPACE_ID
                : workspaceId.trim();
    }

    public boolean isGoldStandard() {
        return goldStandard;
    }

    public void setGoldStandard(boolean goldStandard) {
        this.goldStandard = goldStandard;
    }

    public Double getGoldExpectedNumeric() {
        return goldExpectedNumeric;
    }

    public void setGoldExpectedNumeric(Double goldExpectedNumeric) {
        this.goldExpectedNumeric = goldExpectedNumeric;
    }

    public Double getGoldNumericTolerance() {
        return goldNumericTolerance;
    }

    public void setGoldNumericTolerance(Double goldNumericTolerance) {
        this.goldNumericTolerance = (goldNumericTolerance == null || !Double.isFinite(goldNumericTolerance) || goldNumericTolerance < 0.0)
                ? V16Models.DEFAULT_GOLD_NUMERIC_TOLERANCE
                : goldNumericTolerance;
    }

    public String getGoldExpectedCategory() {
        return goldExpectedCategory;
    }

    public void setGoldExpectedCategory(String goldExpectedCategory) {
        this.goldExpectedCategory = (goldExpectedCategory == null || goldExpectedCategory.trim().isEmpty())
                ? null
                : goldExpectedCategory.trim();
    }

    public String getMinWorkerTier() {
        return minWorkerTier;
    }

    public void setMinWorkerTier(String minWorkerTier) {
        this.minWorkerTier = V16Models.WorkerTier.fromString(minWorkerTier, V16Models.WorkerTier.TRAINEE).name();
    }

    public boolean isRequireSecondReview() {
        return requireSecondReview;
    }

    public void setRequireSecondReview(boolean requireSecondReview) {
        this.requireSecondReview = requireSecondReview;
    }

    public List<String> getAnnotationLabels() {
        return Collections.unmodifiableList(new ArrayList<>(annotationLabels));
    }

    public void setAnnotationLabels(List<String> labels) {
        annotationLabels.clear();
        annotationLabels.addAll(sanitizeStrings(labels));
    }

    public String getCreatorUserId() {
        return creatorUserId;
    }

    public void setCreatorUserId(String creatorUserId) {
        this.creatorUserId = (creatorUserId == null || creatorUserId.trim().isEmpty())
                ? null
                : creatorUserId.trim();
    }

    public String getCreatorDisplayName() {
        return creatorDisplayName;
    }

    public void setCreatorDisplayName(String creatorDisplayName) {
        this.creatorDisplayName = (creatorDisplayName == null || creatorDisplayName.trim().isEmpty())
                ? null
                : creatorDisplayName.trim();
    }

    public Long getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(Long deletedAt) {
        this.deletedAt = deletedAt;
    }

    public boolean isDeleted() {
        return deletedAt != null && deletedAt.longValue() > 0L;
    }

    public String getDeletedBy() {
        return deletedBy;
    }

    public void setDeletedBy(String deletedBy) {
        this.deletedBy = (deletedBy == null || deletedBy.trim().isEmpty())
                ? null
                : deletedBy.trim();
    }

    public String getDeleteReason() {
        return deleteReason;
    }

    public void setDeleteReason(String deleteReason) {
        this.deleteReason = (deleteReason == null || deleteReason.trim().isEmpty())
                ? null
                : deleteReason.trim();
    }

    private static String normalizeTaskType(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "NUMERIC";
        }
        return raw.trim().toUpperCase(Locale.ROOT);
    }

    private static String normalizeLiveStatus(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "READY";
        }
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if ("CLOSED".equals(upper)) {
            return "CLOSED";
        }
        if ("COMPLETED".equals(upper) || "FINISHED".equals(upper)) {
            return "COMPLETED";
        }
        if ("IN_PROGRESS".equals(upper) || "ASSIGNED".equals(upper)) {
            return "IN_PROGRESS";
        }
        return "READY";
    }

    private static List<String> sanitizeStrings(List<String> items) {
        if (items == null || items.isEmpty()) {
            return Collections.emptyList();
        }
        Set<String> cleaned = new LinkedHashSet<>();
        for (String item : items) {
            if (item != null && !item.trim().isEmpty()) {
                cleaned.add(item.trim());
            }
        }
        return new ArrayList<>(cleaned);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof LiveTask)) return false;
        LiveTask that = (LiveTask) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id);
    }

    @Override
    public String toString() {
        return "LiveTask{id='" + id + "', title='" + title + "', location=" + location
                + ", status='" + liveStatus + "'}";
    }
}
