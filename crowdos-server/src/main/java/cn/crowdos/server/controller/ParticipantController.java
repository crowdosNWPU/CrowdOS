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
package cn.crowdos.server.controller;

import cn.crowdos.dataservice.sensor.SensorIngestResult;
import cn.crowdos.dataservice.sensor.SensorSummary;
import cn.crowdos.server.config.FieldPasscodeFilter;
import cn.crowdos.server.model.DeleteParticipantResponse;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.RechargeParticipantRequest;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SensorIngestRequest;
import cn.crowdos.server.model.UpdateParticipantRequest;
import cn.crowdos.server.model.UserAccountView;
import cn.crowdos.server.model.WorkerAssignmentsResponse;
import cn.crowdos.server.service.AuditLogService;
import cn.crowdos.server.service.LiveCrowdService;
import cn.crowdos.server.service.domain.TaskOwnershipGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Objects;

/**
 * REST controller managing live participants, worker assignments, and sensor data ingestion/summaries.
 */
@RestController
@RequestMapping("/api/v1")
public class ParticipantController {

    private final LiveCrowdService liveCrowdService;
    private final AuditLogService auditLogService;

    @Autowired
    public ParticipantController(
            LiveCrowdService liveCrowdService,
            ObjectProvider<AuditLogService> auditLogServiceProvider) {
        this(liveCrowdService, auditLogServiceProvider == null ? null : auditLogServiceProvider.getIfAvailable());
    }

    public ParticipantController(LiveCrowdService liveCrowdService) {
        this(liveCrowdService, (AuditLogService) null);
    }

    public ParticipantController(LiveCrowdService liveCrowdService, AuditLogService auditLogService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.auditLogService = auditLogService;
    }

    /**
     * Lists all registered human and virtual participants.
     *
     * @return ordered list of participant views
     */
    @GetMapping("/participants")
    public List<LiveParticipantView> listParticipants() {
        return liveCrowdService.listParticipants();
    }

    /**
     * Retrieves a single participant by identifier.
     *
     * @param id participant identifier
     * @return participant view
     */
    @GetMapping("/participants/{id}")
    public LiveParticipantView getParticipant(@PathVariable("id") String id) {
        return liveCrowdService.getParticipant(id);
    }

    /**
     * Registers a new human or virtual participant and returns HTTP 201 Created.
     *
     * @param request participant registration payload
     * @return 201 Created response containing the registered participant view
     */
    @PostMapping("/participants")
    public ResponseEntity<LiveParticipantView> registerParticipant(
            @RequestBody RegisterParticipantRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Participant registration request body must not be null");
        }
        LiveParticipantView created = liveCrowdService.registerParticipant(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Updates mutable attributes of an existing participant.
     *
     * @param id      participant identifier
     * @param request partial update payload
     * @return updated participant view
     */
    @PutMapping("/participants/{id}")
    public LiveParticipantView updateParticipant(
            @PathVariable("id") String id,
            @RequestBody UpdateParticipantRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Participant update request body must not be null");
        }
        return liveCrowdService.updateParticipant(id, request);
    }

    /**
     * Evicts a participant from the active runtime pool, releases unassigned active tasks back to
     * {@code READY}, clears their live trajectory, and optionally purges their persistent worker profile.
     *
     * @param id           participant identifier
     * @param purgeProfile whether to also delete the persistent worker profile (defaults to {@code false})
     * @return deletion summary response
     */
    @DeleteMapping("/participants/{id}")
    public DeleteParticipantResponse deleteParticipant(
            @PathVariable("id") String id,
            @RequestParam(value = "purgeProfile", required = false, defaultValue = "false") boolean purgeProfile,
            HttpServletRequest httpRequest) {
        UserAccountView actor = FieldPasscodeFilter.getAuthenticatedUser(httpRequest);
        TaskOwnershipGuard.assertAdmin(actor, "evict participant " + id);
        DeleteParticipantResponse resp = liveCrowdService.deleteParticipant(id, purgeProfile);
        if (auditLogService != null) {
            String ws = WorkspaceRequestResolver.resolveWorkspaceId(null, httpRequest);
            auditLogService.recordFromRequest(
                    httpRequest,
                    ws,
                    "PARTICIPANT_EVICT",
                    "PARTICIPANT",
                    id,
                    "Evicted participant " + id + " (purgeProfile=" + purgeProfile
                            + ", releasedTasks=" + resp.getReleasedTaskIds().size() + ")"
            );
        }
        return resp;
    }

    /**
     * Recharges a participant's battery level (defaulting to {@code 100.0}, clamped to {@code [0, 100]}).
     *
     * @param id      participant identifier
     * @param request optional recharge request payload
     * @return updated participant view
     */
    @PostMapping("/participants/{id}/recharge")
    public LiveParticipantView rechargeParticipant(
            @PathVariable("id") String id,
            @RequestBody(required = false) RechargeParticipantRequest request) {
        RechargeParticipantRequest effective = (request != null) ? request : new RechargeParticipantRequest();
        return liveCrowdService.rechargeParticipant(id, effective);
    }

    /**
     * Retrieves assigned tasks and recent submissions for a specific participant.
     *
     * @param id participant identifier
     * @return worker assignments response
     */
    @GetMapping("/participants/{id}/assignments")
    public WorkerAssignmentsResponse getWorkerAssignments(@PathVariable("id") String id) {
        return liveCrowdService.getWorkerAssignments(id);
    }

    /**
     * Ingests a raw sensor reading through {@code SensorPipelineService}.
     *
     * @param request sensor ingest payload
     * @return sensor ingest outcome
     */
    @PostMapping("/sensors/ingest")
    public SensorIngestResult ingestSensor(@RequestBody SensorIngestRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Sensor ingest request body must not be null");
        }
        return liveCrowdService.ingestSensor(request);
    }

    /**
     * Computes aggregate summary statistics for a device sensor stream over an optional time window.
     *
     * @param deviceId   device identifier
     * @param sensorType required sensor type identifier
     * @param from       optional inclusive window start timestamp (epoch millis)
     * @param to         optional inclusive window end timestamp (epoch millis)
     * @return aggregated sensor summary
     */
    @GetMapping("/sensors/{deviceId}/summary")
    public SensorSummary getSensorSummary(
            @PathVariable("deviceId") String deviceId,
            @RequestParam(value = "sensorType", required = true) String sensorType,
            @RequestParam(value = "from", required = false) Long from,
            @RequestParam(value = "to", required = false) Long to) {
        if (sensorType == null || sensorType.trim().isEmpty()) {
            throw new IllegalArgumentException("Query parameter 'sensorType' must not be blank");
        }
        return liveCrowdService.getSensorSummary(deviceId, sensorType.trim(), from, to);
    }
}
