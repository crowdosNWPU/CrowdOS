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
package cn.crowdos.dataservice.feedback;

import cn.crowdos.dataservice.quality.QualityEvaluator;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.dataservice.repository.SubmissionRepository;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.event.KernelEventBus;
import cn.crowdos.kernel.event.KernelEventType;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.TaskSubmission;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Closed-loop quality-to-credibility feedback service bridging TRO quality evaluation with
 * {@link CredibilityBasedIncentive} and {@link KernelEventBus}.
 *
 * <p>Records incoming {@link TaskSubmission} entries (publishing {@link KernelEventType#SUBMISSION_RECEIVED}),
 * evaluates task quality using a registered {@link QualityEvaluator} (publishing
 * {@link KernelEventType#QUALITY_EVALUATED}), promotes high-quality participants into the trust chain,
 * and penalizes anomalous/low-quality participants (removing them from the trust chain when
 * credibility drops below zero).</p>
 */
public class QualityFeedbackService {

    public static final double DEFAULT_GOOD_THRESHOLD = 0.7;
    public static final double DEFAULT_BAD_THRESHOLD = 0.4;

    private final SubmissionRepository submissionRepository;
    private final QualityEvaluatorRegistry evaluatorRegistry;
    private final CredibilityBasedIncentive credibilityIncentive;
    private final KernelEventBus eventBus;
    private final double goodThreshold;
    private final double badThreshold;
    private final ConcurrentHashMap<String, Participant> participantRegistry = new ConcurrentHashMap<>();

    public QualityFeedbackService(
            SubmissionRepository submissionRepository,
            QualityEvaluatorRegistry evaluatorRegistry,
            CredibilityBasedIncentive credibilityIncentive) {
        this(submissionRepository, evaluatorRegistry, credibilityIncentive,
                null, DEFAULT_GOOD_THRESHOLD, DEFAULT_BAD_THRESHOLD);
    }

    public QualityFeedbackService(
            SubmissionRepository submissionRepository,
            QualityEvaluatorRegistry evaluatorRegistry,
            CredibilityBasedIncentive credibilityIncentive,
            KernelEventBus eventBus) {
        this(submissionRepository, evaluatorRegistry, credibilityIncentive,
                eventBus, DEFAULT_GOOD_THRESHOLD, DEFAULT_BAD_THRESHOLD);
    }

    public QualityFeedbackService(
            SubmissionRepository submissionRepository,
            QualityEvaluatorRegistry evaluatorRegistry,
            CredibilityBasedIncentive credibilityIncentive,
            KernelEventBus eventBus,
            double goodThreshold,
            double badThreshold) {
        if (submissionRepository == null) {
            throw new IllegalArgumentException("submissionRepository must not be null");
        }
        if (evaluatorRegistry == null) {
            throw new IllegalArgumentException("evaluatorRegistry must not be null");
        }
        if (credibilityIncentive == null) {
            throw new IllegalArgumentException("credibilityIncentive must not be null");
        }
        if (Double.isNaN(goodThreshold) || Double.isNaN(badThreshold)
                || badThreshold < 0.0 || goodThreshold > 1.0 || badThreshold > goodThreshold) {
            throw new IllegalArgumentException(
                    "Thresholds must satisfy 0.0 <= badThreshold <= goodThreshold <= 1.0, got bad="
                            + badThreshold + ", good=" + goodThreshold
            );
        }
        this.submissionRepository = submissionRepository;
        this.evaluatorRegistry = evaluatorRegistry;
        this.credibilityIncentive = credibilityIncentive;
        this.eventBus = eventBus;
        this.goodThreshold = goodThreshold;
        this.badThreshold = badThreshold;
    }

    /**
     * Associates a participant identifier with its kernel {@link Participant} instance for credibility updates.
     *
     * @param participantId participant identifier (non-blank)
     * @param participant   kernel participant instance (non-null)
     */
    public void registerParticipant(String participantId, Participant participant) {
        if (participantId == null || participantId.trim().isEmpty()) {
            throw new IllegalArgumentException("participantId must not be null or blank");
        }
        if (participant == null) {
            throw new IllegalArgumentException("participant must not be null");
        }
        participantRegistry.put(participantId.trim(), participant);
    }

    /**
     * Removes a previously registered participant ID mapping.
     *
     * @param participantId participant identifier
     * @return {@code true} if a mapping existed and was removed
     */
    public boolean unregisterParticipant(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return false;
        }
        return participantRegistry.remove(participantId.trim()) != null;
    }

    /**
     * Looks up a registered kernel {@link Participant} by identifier.
     *
     * @param participantId participant identifier
     * @return optional participant
     */
    public Optional<Participant> findRegisteredParticipant(String participantId) {
        if (participantId == null || participantId.trim().isEmpty()) {
            return Optional.empty();
        }
        return Optional.ofNullable(participantRegistry.get(participantId.trim()));
    }

    /**
     * Persists a task submission and publishes a {@link KernelEventType#SUBMISSION_RECEIVED} event if
     * an event bus is configured.
     *
     * @param submission submission to record (non-null)
     * @return persisted submission copy
     */
    public TaskSubmission recordSubmission(TaskSubmission submission) {
        TaskSubmission saved = submissionRepository.save(submission);
        if (eventBus != null) {
            Map<String, Object> attrs = new LinkedHashMap<>();
            attrs.put("taskId", saved.getTaskId());
            attrs.put("participantId", saved.getParticipantId());
            attrs.put("submission", saved);
            eventBus.publish(KernelEventType.SUBMISSION_RECEIVED, this, attrs);
        }
        return saved;
    }

    /**
     * Records a collection of submissions sequentially.
     *
     * @param submissions submissions to record
     * @return list of persisted submissions
     */
    public List<TaskSubmission> recordSubmissions(Collection<TaskSubmission> submissions) {
        if (submissions == null || submissions.isEmpty()) {
            return Collections.emptyList();
        }
        List<TaskSubmission> saved = new ArrayList<>(submissions.size());
        for (TaskSubmission submission : submissions) {
            saved.add(recordSubmission(submission));
        }
        return Collections.unmodifiableList(saved);
    }

    /**
     * Evaluates all stored submissions for {@code taskId} using the registered evaluator named
     * {@code methodName}, updates participant credibility using internal participant mappings,
     * and publishes a {@link KernelEventType#QUALITY_EVALUATED} event if an event bus is configured.
     *
     * @param taskId     task identifier
     * @param methodName registered quality evaluation method name
     * @return evaluation {@link QualityReport}
     */
    public QualityReport evaluateAndUpdateCredibility(String taskId, String methodName) {
        return evaluateAndUpdateCredibility(taskId, methodName, null);
    }

    /**
     * Evaluates all stored submissions for {@code taskId} using the registered evaluator named
     * {@code methodName}, updates credibility for mapped participants (preferring {@code participantMap}
     * and falling back to registered mappings), and publishes {@link KernelEventType#QUALITY_EVALUATED}.
     *
     * @param taskId         task identifier (non-blank)
     * @param methodName     registered quality evaluation method name
     * @param participantMap optional per-call mapping from participant ID to {@link Participant}
     * @return evaluation {@link QualityReport}
     */
    public QualityReport evaluateAndUpdateCredibility(
            String taskId,
            String methodName,
            Map<String, Participant> participantMap) {
        if (taskId == null || taskId.trim().isEmpty()) {
            throw new IllegalArgumentException("taskId must not be null or blank");
        }
        String normalizedTaskId = taskId.trim();
        QualityEvaluator evaluator = evaluatorRegistry.getOrThrow(methodName);
        List<TaskSubmission> submissions = submissionRepository.findByTaskId(normalizedTaskId);
        QualityReport report = evaluator.evaluate(normalizedTaskId, submissions);

        Set<String> evaluatedParticipantIds = new LinkedHashSet<>();
        evaluatedParticipantIds.addAll(report.getParticipantQualityScores().keySet());
        evaluatedParticipantIds.addAll(report.getAnomalyParticipantIds());

        Set<String> promotedIds = new LinkedHashSet<>();
        Set<String> penalizedIds = new LinkedHashSet<>();

        for (String participantId : evaluatedParticipantIds) {
            Participant participant = resolveParticipant(participantId, participantMap);
            if (participant == null) {
                continue;
            }
            Double scoreObj = report.getQualityScore(participantId);
            double score = scoreObj == null ? 0.0 : scoreObj;
            boolean anomaly = report.isAnomaly(participantId);

            if (anomaly || score < badThreshold) {
                credibilityIncentive.penalizeCredibility(participant);
                if (credibilityIncentive.getCredibility(participant) < 0) {
                    credibilityIncentive.removeTrustedParticipant(participant);
                }
                penalizedIds.add(participantId);
            } else if (score >= goodThreshold) {
                credibilityIncentive.addCredibility(participant);
                credibilityIncentive.addTrustedParticipant(participant);
                promotedIds.add(participantId);
            }
        }

        if (eventBus != null) {
            Map<String, Object> attrs = new LinkedHashMap<>();
            attrs.put("taskId", normalizedTaskId);
            attrs.put("method", evaluator.getMethodName());
            attrs.put("report", report);
            attrs.put("promotedParticipants", Collections.unmodifiableSet(promotedIds));
            attrs.put("penalizedParticipants", Collections.unmodifiableSet(penalizedIds));
            eventBus.publish(KernelEventType.QUALITY_EVALUATED, this, attrs);
        }

        return report;
    }

    private Participant resolveParticipant(String participantId, Map<String, Participant> overrideMap) {
        if (participantId == null) {
            return null;
        }
        if (overrideMap != null && overrideMap.containsKey(participantId)) {
            return overrideMap.get(participantId);
        }
        return participantRegistry.get(participantId);
    }

    public SubmissionRepository getSubmissionRepository() {
        return submissionRepository;
    }

    public QualityEvaluatorRegistry getEvaluatorRegistry() {
        return evaluatorRegistry;
    }

    public CredibilityBasedIncentive getCredibilityIncentive() {
        return credibilityIncentive;
    }

    public KernelEventBus getEventBus() {
        return eventBus;
    }

    public double getGoodThreshold() {
        return goodThreshold;
    }

    public double getBadThreshold() {
        return badThreshold;
    }
}
