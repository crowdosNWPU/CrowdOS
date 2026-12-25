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
package cn.crowdos.server.service;

import cn.crowdos.server.model.AllTrajectoriesResponse;
import cn.crowdos.server.model.AuthStatusResponse;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.MediaUploadRequest;
import cn.crowdos.server.model.NetworkInfoResponse;
import cn.crowdos.server.model.ParticipantTrajectoryResponse;
import cn.crowdos.server.model.TrajectoryPoint;
import cn.crowdos.server.model.TrajectoryPointRequest;
import cn.crowdos.server.model.TrajectoryReportResponse;

import java.util.List;
import java.util.Map;

/**
 * Frozen Milestone 6 service contract for campus field-deployment capabilities:
 * LAN network discovery, optional passcode status, multimodal photo upload/retrieval,
 * continuous GPS/simulated trajectory recording, and state snapshot/restore hooks.
 */
public interface FieldDeploymentService {

    /**
     * Detects active non-loopback LAN IPv4 addresses and constructs recommended HTTP/HTTPS
     * worker and console onboarding URLs.
     *
     * @param requestScheme active request scheme ({@code http} or {@code https})
     * @param requestHost   active request host header or server name
     * @param requestPort   active server listening port
     * @return network discovery response
     */
    NetworkInfoResponse getNetworkInfo(String requestScheme, String requestHost, int requestPort);

    /**
     * Evaluates whether field passcode protection is enabled and whether the caller-provided
     * passcode matches.
     *
     * @param providedPasscode caller-supplied passcode from header or query parameter (may be {@code null})
     * @return authentication status response
     */
    AuthStatusResponse getAuthStatus(String providedPasscode);

    /**
     * Validates, decodes, stores, and indexes an uploaded image attachment.
     *
     * @param request media upload payload
     * @return stored media metadata view
     */
    MediaItemView uploadMedia(MediaUploadRequest request);

    /**
     * Lists uploaded media metadata in reverse chronological order with optional filters.
     *
     * @param taskId        optional task identifier filter
     * @param participantId optional participant identifier filter
     * @param limit         maximum number of entries to return
     * @return ordered list of media metadata views
     */
    List<MediaItemView> listMedia(String taskId, String participantId, int limit);

    /**
     * Loads a stored media item's metadata and binary payload by identifier.
     *
     * @param mediaId media identifier
     * @return stored media payload
     * @throws java.util.NoSuchElementException if no media item exists with {@code mediaId}
     */
    StoredMediaPayload loadMedia(String mediaId);

    /**
     * Associates an already uploaded media item with a task and participant.
     *
     * @param mediaId       media identifier
     * @param taskId        task identifier
     * @param participantId participant identifier (optional)
     * @return updated media metadata view
     * @throws java.util.NoSuchElementException if no media item exists with {@code mediaId}
     */
    MediaItemView attachMediaToTask(String mediaId, String taskId, String participantId);

    /**
     * Returns all media items currently attached to a task.
     *
     * @param taskId task identifier
     * @return list of media metadata views for the task
     */
    List<MediaItemView> getMediaForTask(String taskId);

    /**
     * Records a GPS or simulated trajectory point for a participant, optionally updating the
     * participant's live canvas position and broadcasting {@code TRAJECTORY_UPDATED}.
     *
     * @param participantId participant identifier
     * @param request       trajectory sample payload
     * @return trajectory acknowledgement with updated participant view
     */
    TrajectoryReportResponse recordTrajectory(String participantId, TrajectoryPointRequest request);

    /**
     * Records an internal trajectory sample (e.g., from hybrid simulation stepping) without
     * re-triggering external location updates.
     *
     * @param participantId participant identifier
     * @param x             canvas x-coordinate
     * @param y             canvas y-coordinate
     * @param speed         optional speed value
     * @param source        trajectory source label (e.g. {@code SIMULATED})
     */
    void recordInternalTrajectoryPoint(String participantId, double x, double y, Double speed, String source);

    /**
     * Retrieves recorded trajectory history for a single participant.
     *
     * @param participantId participant identifier
     * @param limit         maximum number of recent trajectory points to return
     * @return participant trajectory response
     */
    ParticipantTrajectoryResponse getParticipantTrajectory(String participantId, int limit);

    /**
     * Retrieves recorded trajectories across all participants with movement histories.
     *
     * @param limitPerParticipant maximum number of recent trajectory points per participant
     * @return aggregated trajectories response
     */
    AllTrajectoriesResponse getAllTrajectories(int limitPerParticipant);

    /**
     * Clears all in-memory and persisted media attachments and trajectory records.
     */
    void clearAllFieldData();

    /**
     * Clears in-memory and persisted live trajectory records for a single evicted participant.
     *
     * @param participantId participant identifier
     */
    default void clearParticipantTrajectory(String participantId) {
        // Optional hook for implementations maintaining live trajectories
    }

    /**
     * Restores media metadata and trajectory histories from persisted state on server startup.
     *
     * @param mediaItems   persisted media metadata list
     * @param trajectories persisted map of participant identifier to trajectory points
     */
    void restoreFieldData(List<MediaItemView> mediaItems, Map<String, List<TrajectoryPoint>> trajectories);

    /**
     * Produces a defensive snapshot of all media metadata items for persistence.
     *
     * @return snapshot list of media metadata
     */
    List<MediaItemView> snapshotMediaMetadata();

    /**
     * Produces a defensive snapshot of all participant trajectories for persistence.
     *
     * @return snapshot map of participant identifier to trajectory points
     */
    Map<String, List<TrajectoryPoint>> snapshotTrajectories();
}
