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
 * limitations under the License.
 */
package cn.crowdos.server.controller;

import cn.crowdos.server.config.CrowdOSAuthProperties;
import cn.crowdos.server.config.FieldPasscodeFilter;
import cn.crowdos.server.model.AllTrajectoriesResponse;
import cn.crowdos.server.model.AuthStatusResponse;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.MediaUploadRequest;
import cn.crowdos.server.model.NetworkInfoResponse;
import cn.crowdos.server.model.ParticipantTrajectoryResponse;
import cn.crowdos.server.model.TrajectoryPointRequest;
import cn.crowdos.server.model.TrajectoryReportResponse;
import cn.crowdos.server.service.AuthService;
import cn.crowdos.server.service.FieldDeploymentService;
import cn.crowdos.server.service.StoredMediaPayload;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Objects;

/**
 * REST controller exposing Milestone 6 campus field-deployment endpoints:
 * LAN network discovery, optional passcode auth status, multimodal photo upload/retrieval,
 * and continuous GPS/simulated trajectory reporting.
 */
@RestController
@RequestMapping("/api/v1")
public class FieldDeploymentController {

    private final FieldDeploymentService fieldDeploymentService;
    private final CrowdOSAuthProperties authProperties;
    private final AuthService authService;

    @Autowired
    public FieldDeploymentController(
            FieldDeploymentService fieldDeploymentService,
            ObjectProvider<CrowdOSAuthProperties> authPropertiesProvider,
            ObjectProvider<AuthService> authServiceProvider) {
        this(
                fieldDeploymentService,
                authPropertiesProvider == null ? null : authPropertiesProvider.getIfAvailable(),
                authServiceProvider == null ? null : authServiceProvider.getIfAvailable()
        );
    }

    public FieldDeploymentController(
            FieldDeploymentService fieldDeploymentService,
            CrowdOSAuthProperties authProperties) {
        this(fieldDeploymentService, authProperties, null);
    }

    public FieldDeploymentController(
            FieldDeploymentService fieldDeploymentService,
            CrowdOSAuthProperties authProperties,
            AuthService authService) {
        this.fieldDeploymentService = Objects.requireNonNull(
                fieldDeploymentService, "fieldDeploymentService must not be null"
        );
        this.authProperties = authProperties != null ? authProperties : new CrowdOSAuthProperties();
        this.authService = authService;
    }

    /**
     * Detects active non-loopback LAN IPv4 addresses and constructs recommended HTTP/HTTPS
     * worker and console onboarding URLs for offline QR code rendering.
     *
     * @param request active HTTP servlet request
     * @return network discovery response
     */
    @GetMapping("/system/network-info")
    public NetworkInfoResponse getNetworkInfo(HttpServletRequest request) {
        String scheme = request != null ? request.getScheme() : "http";
        String host = request != null ? request.getServerName() : "127.0.0.1";
        int port = request != null ? request.getServerPort() : 8080;
        return fieldDeploymentService.getNetworkInfo(scheme, host, port);
    }

    /**
     * Returns whether field passcode protection is active and whether the current request
     * carries a valid passcode via header or query parameter.
     *
     * @param request active HTTP servlet request
     * @return authentication status response
     */
    @GetMapping("/auth/status")
    public AuthStatusResponse getAuthStatus(HttpServletRequest request) {
        String candidate = FieldPasscodeFilter.extractCandidatePasscode(request, authProperties);
        if (authService != null) {
            String bearer = FieldPasscodeFilter.extractBearerToken(request);
            return authService.buildStatus(bearer, candidate);
        }
        return fieldDeploymentService.getAuthStatus(candidate);
    }

    /**
     * Validates, decodes, stores, and indexes an uploaded multimodal image attachment.
     *
     * @param request media upload payload
     * @return HTTP 201 Created response containing stored media metadata
     */
    @PostMapping("/media/upload")
    public ResponseEntity<MediaItemView> uploadMedia(@RequestBody MediaUploadRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Media upload request body must not be null");
        }
        MediaItemView created = fieldDeploymentService.uploadMedia(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    /**
     * Lists uploaded media metadata in reverse chronological order with optional filters.
     *
     * @param taskId        optional task identifier filter
     * @param participantId optional participant identifier filter
     * @param limit         maximum number of entries to return (default 50)
     * @return ordered list of media metadata views
     */
    @GetMapping("/media")
    public List<MediaItemView> listMedia(
            @RequestParam(value = "taskId", required = false) String taskId,
            @RequestParam(value = "participantId", required = false) String participantId,
            @RequestParam(value = "limit", required = false, defaultValue = "50") int limit) {
        return fieldDeploymentService.listMedia(taskId, participantId, limit);
    }

    /**
     * Streams raw binary image bytes for a stored media attachment with safe nosniff and cache headers.
     *
     * @param id media identifier
     * @return HTTP 200 raw image response or HTTP 404 when absent
     */
    @GetMapping("/media/{id}")
    public ResponseEntity<byte[]> getMediaBytes(@PathVariable("id") String id) {
        StoredMediaPayload payload = fieldDeploymentService.loadMedia(id);
        byte[] bytes = payload.getBytes();
        String contentType = payload.getMetadata() != null && payload.getMetadata().getContentType() != null
                ? payload.getMetadata().getContentType()
                : MediaType.APPLICATION_OCTET_STREAM_VALUE;

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(contentType));
        headers.setContentLength(bytes.length);
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Cache-Control", "public, max-age=3600");
        return new ResponseEntity<>(bytes, headers, HttpStatus.OK);
    }

    /**
     * Records a GPS or simulated trajectory sample for the specified participant.
     *
     * @param id      participant identifier
     * @param request trajectory point payload
     * @return HTTP 201 Created response containing the recorded point and refreshed participant view
     */
    @PostMapping("/participants/{id}/trajectory")
    public ResponseEntity<TrajectoryReportResponse> recordTrajectory(
            @PathVariable("id") String id,
            @RequestBody TrajectoryPointRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Trajectory point request body must not be null");
        }
        TrajectoryReportResponse response = fieldDeploymentService.recordTrajectory(id, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Retrieves recorded trajectory history for a single participant.
     *
     * @param id    participant identifier
     * @param limit maximum number of recent points to return (default 200)
     * @return participant trajectory response
     */
    @GetMapping("/participants/{id}/trajectory")
    public ParticipantTrajectoryResponse getParticipantTrajectory(
            @PathVariable("id") String id,
            @RequestParam(value = "limit", required = false, defaultValue = "200") int limit) {
        return fieldDeploymentService.getParticipantTrajectory(id, limit);
    }

    /**
     * Retrieves recorded trajectories across all participants with movement histories.
     *
     * @param limitPerParticipant maximum number of recent points per participant (default 200)
     * @return aggregated trajectories response
     */
    @GetMapping("/trajectories")
    public AllTrajectoriesResponse getAllTrajectories(
            @RequestParam(value = "limitPerParticipant", required = false, defaultValue = "200") int limitPerParticipant) {
        return fieldDeploymentService.getAllTrajectories(limitPerParticipant);
    }
}
