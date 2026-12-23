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
import cn.crowdos.kernel.constraint.InvalidConstraintException;
import cn.crowdos.kernel.constraint.POIConstraint;
import cn.crowdos.kernel.constraint.PrivacyLocationConstraint;
import cn.crowdos.kernel.constraint.ReliabilityThresholdConstraint;
import cn.crowdos.kernel.constraint.SimpleTimeConstraint;
import cn.crowdos.kernel.constraint.SkillSetConstraint;
import cn.crowdos.kernel.resource.SimpleTask;
import cn.crowdos.kernel.resource.Task;
import cn.crowdos.server.model.LiveTaskView;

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
    private final String title;
    private final String description;
    private final Coordinate location;
    private final double radius;
    private final String taskType;
    private final List<String> requiredSkills;
    private final Double minReliability;
    private final Double maxBudget;
    private final double rewardPool;
    private final List<String> dependencyTaskIds;
    private final int minSubmissions;
    private final Double trueValue;
    private final long createdAt;

    private String liveStatus;
    private final List<String> assignedParticipantIds = new ArrayList<>();
    private int submissionCount;
    private QualityReport qualityReport;
    private final Map<String, Double> rewardAllocations = new LinkedHashMap<>();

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
        super(
                buildConstraints(x, y, radius, requiredSkills, minReliability, maxBudget, predecessorTasks, createdAt),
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
            long createdAt) {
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
        return list;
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
        return view;
    }

    public String getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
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

    public String getTaskType() {
        return taskType;
    }

    public String getLiveStatus() {
        return liveStatus;
    }

    public void setLiveStatus(String statusStr) {
        String normalized = normalizeLiveStatus(statusStr);
        this.liveStatus = normalized;
        if ("COMPLETED".equals(normalized)) {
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

    public List<String> getDependencyTaskIds() {
        return dependencyTaskIds;
    }

    public int getMinSubmissions() {
        return minSubmissions;
    }

    public Double getTrueValue() {
        return trueValue;
    }

    public long getCreatedAt() {
        return createdAt;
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
