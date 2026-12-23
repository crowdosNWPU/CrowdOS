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

import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.quality.QualityReport;
import cn.crowdos.dataservice.repository.InMemorySubmissionRepository;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentive;
import cn.crowdos.kernel.Incentive.CredibilityBasedIncentiveImpl;
import cn.crowdos.kernel.constraint.Coordinate;
import cn.crowdos.kernel.event.KernelEvent;
import cn.crowdos.kernel.event.KernelEventBus;
import cn.crowdos.kernel.event.KernelEventType;
import cn.crowdos.kernel.resource.Participant;
import cn.crowdos.kernel.resource.SimpleParticipant;
import cn.crowdos.kernel.resource.TaskSubmission;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QualityFeedbackServiceTest {

    @Test
    void endToEndQualityFeedbackPromotesGoodWorkersPenalizesAnomaliesAndEmitsEvents() {
        InMemorySubmissionRepository submissionRepo = new InMemorySubmissionRepository();
        QualityEvaluatorRegistry registry = new QualityEvaluatorRegistry();
        CredibilityBasedIncentive incentive = new CredibilityBasedIncentiveImpl();
        KernelEventBus eventBus = new KernelEventBus();

        List<KernelEvent> submissionEvents = new ArrayList<>();
        List<KernelEvent> qualityEvents = new ArrayList<>();
        eventBus.subscribe(KernelEventType.SUBMISSION_RECEIVED, submissionEvents::add);
        eventBus.subscribe(KernelEventType.QUALITY_EVALUATED, qualityEvents::add);

        QualityFeedbackService service = new QualityFeedbackService(
                submissionRepo, registry, incentive, eventBus
        );

        SimpleParticipant honest1 = new SimpleParticipant(new Coordinate(1.0, 1.0));
        SimpleParticipant honest2 = new SimpleParticipant(new Coordinate(2.0, 2.0));
        SimpleParticipant honest3 = new SimpleParticipant(new Coordinate(3.0, 3.0));
        SimpleParticipant malicious = new SimpleParticipant(new Coordinate(4.0, 4.0));

        // Pre-add malicious worker to trust chain so we verify eviction once credibility < 0
        incentive.addTrustedParticipant(malicious);
        assertTrue(incentive.isTrustedParticipant(malicious));

        service.registerParticipant("h1", honest1);
        service.registerParticipant("h2", honest2);
        service.registerParticipant("h3", honest3);
        service.registerParticipant("mal", malicious);

        service.recordSubmissions(Arrays.asList(
                TaskSubmission.numeric("task-pm25", "h1", 35.0, 1000L),
                TaskSubmission.numeric("task-pm25", "h2", 35.2, 1001L),
                TaskSubmission.numeric("task-pm25", "h3", 34.8, 1002L),
                TaskSubmission.numeric("task-pm25", "mal", 450.0, 1003L)
        ));

        assertEquals(4, submissionEvents.size());
        assertEquals("task-pm25", submissionEvents.get(0).getAttribute("taskId"));
        assertEquals("h1", submissionEvents.get(0).getAttribute("participantId"));
        assertNotNull(submissionEvents.get(0).getAttribute("submission", TaskSubmission.class));

        QualityReport report = service.evaluateAndUpdateCredibility("task-pm25", "truth-discovery");
        assertEquals(35.0, report.getAggregatedNumericTruth(), 0.25);
        assertTrue(report.isAnomaly("mal"));
        assertFalse(report.isAnomaly("h1"));

        // Honest participants promoted & added to trust chain
        assertEquals(1, incentive.getCredibility(honest1));
        assertEquals(1, incentive.getCredibility(honest2));
        assertEquals(1, incentive.getCredibility(honest3));
        assertTrue(incentive.isTrustedParticipant(honest1));
        assertTrue(incentive.isTrustedParticipant(honest2));
        assertTrue(incentive.isTrustedParticipant(honest3));

        // Malicious participant penalized below 0 & removed from trust chain
        assertEquals(-1, incentive.getCredibility(malicious));
        assertFalse(incentive.isTrustedParticipant(malicious));

        // Verify QUALITY_EVALUATED event payload
        assertEquals(1, qualityEvents.size());
        KernelEvent evalEvent = qualityEvents.get(0);
        assertEquals("task-pm25", evalEvent.getAttribute("taskId"));
        assertEquals("truth-discovery", evalEvent.getAttribute("method"));
        assertEquals(report, evalEvent.getAttribute("report", QualityReport.class));
        @SuppressWarnings("unchecked")
        Set<String> promoted = (Set<String>) evalEvent.getAttribute("promotedParticipants");
        @SuppressWarnings("unchecked")
        Set<String> penalized = (Set<String>) evalEvent.getAttribute("penalizedParticipants");
        assertTrue(promoted.containsAll(Arrays.asList("h1", "h2", "h3")));
        assertTrue(penalized.contains("mal"));
    }

    @Test
    void trustChainRemovalWaitsUntilCredibilityDropsBelowZero() {
        InMemorySubmissionRepository repo = new InMemorySubmissionRepository();
        QualityEvaluatorRegistry registry = new QualityEvaluatorRegistry();
        CredibilityBasedIncentive incentive = new CredibilityBasedIncentiveImpl();
        QualityFeedbackService service = new QualityFeedbackService(repo, registry, incentive);

        SimpleParticipant p1 = new SimpleParticipant(new Coordinate(0, 0));
        SimpleParticipant p2 = new SimpleParticipant(new Coordinate(1, 1));
        SimpleParticipant p3 = new SimpleParticipant(new Coordinate(2, 2));
        SimpleParticipant shaky = new SimpleParticipant(new Coordinate(3, 3));

        // Start shaky worker with credibility = 1 and trusted
        incentive.addCredibility(shaky);
        incentive.addTrustedParticipant(shaky);
        assertEquals(1, incentive.getCredibility(shaky));
        assertTrue(incentive.isTrustedParticipant(shaky));

        Map<String, Participant> map = new HashMap<>();
        map.put("p1", p1);
        map.put("p2", p2);
        map.put("p3", p3);
        map.put("shaky", shaky);

        // First bad submission -> credibility drops from 1 to 0 (still >= 0, remains in trust chain)
        service.recordSubmissions(Arrays.asList(
                TaskSubmission.categorical("t1", "p1", "cat"),
                TaskSubmission.categorical("t1", "p2", "cat"),
                TaskSubmission.categorical("t1", "p3", "cat"),
                TaskSubmission.categorical("t1", "shaky", "dog")
        ));
        service.evaluateAndUpdateCredibility("t1", "majority", map);
        assertEquals(0, incentive.getCredibility(shaky));
        assertTrue(incentive.isTrustedParticipant(shaky));

        // Second bad submission -> credibility drops from 0 to -1 (< 0, evicted from trust chain)
        service.recordSubmissions(Arrays.asList(
                TaskSubmission.categorical("t2", "p1", "car"),
                TaskSubmission.categorical("t2", "p2", "car"),
                TaskSubmission.categorical("t2", "p3", "car"),
                TaskSubmission.categorical("t2", "shaky", "boat")
        ));
        service.evaluateAndUpdateCredibility("t2", "majority", map);
        assertEquals(-1, incentive.getCredibility(shaky));
        assertFalse(incentive.isTrustedParticipant(shaky));
    }

    @Test
    void handlesUnmappedParticipantsAndValidatesConstructorArguments() {
        InMemorySubmissionRepository repo = new InMemorySubmissionRepository();
        QualityEvaluatorRegistry registry = new QualityEvaluatorRegistry();
        CredibilityBasedIncentive incentive = new CredibilityBasedIncentiveImpl();
        QualityFeedbackService service = new QualityFeedbackService(repo, registry, incentive);

        // Record submissions without registering participants -> should not throw
        service.recordSubmission(TaskSubmission.numeric("t-unmapped", "ghost1", 10.0));
        service.recordSubmission(TaskSubmission.numeric("t-unmapped", "ghost2", 10.1));
        QualityReport report = service.evaluateAndUpdateCredibility("t-unmapped", "outlier-mean");
        assertEquals(10.05, report.getAggregatedNumericTruth(), 1e-6);
        assertTrue(incentive.getTrustedParticipants().isEmpty());

        assertThrows(IllegalArgumentException.class,
                () -> service.evaluateAndUpdateCredibility("t-unmapped", "missing-algo"));
        assertThrows(IllegalArgumentException.class,
                () -> new QualityFeedbackService(repo, registry, incentive, null, 0.3, 0.8));
    }
}
