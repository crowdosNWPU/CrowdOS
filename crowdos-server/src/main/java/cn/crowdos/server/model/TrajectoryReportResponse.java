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
package cn.crowdos.server.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Response DTO acknowledging a recorded trajectory point and returning the refreshed participant view.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class TrajectoryReportResponse {

    private String participantId;
    private TrajectoryPoint point;
    private int totalPoints;
    private LiveParticipantView participant;

    public TrajectoryReportResponse() {
    }

    public TrajectoryReportResponse(
            String participantId,
            TrajectoryPoint point,
            int totalPoints,
            LiveParticipantView participant) {
        this.participantId = participantId;
        this.point = point;
        this.totalPoints = totalPoints;
        this.participant = participant;
    }

    public String getParticipantId() {
        return participantId;
    }

    public void setParticipantId(String participantId) {
        this.participantId = participantId;
    }

    public TrajectoryPoint getPoint() {
        return point;
    }

    public void setPoint(TrajectoryPoint point) {
        this.point = point;
    }

    public int getTotalPoints() {
        return totalPoints;
    }

    public void setTotalPoints(int totalPoints) {
        this.totalPoints = totalPoints;
    }

    public LiveParticipantView getParticipant() {
        return participant;
    }

    public void setParticipant(LiveParticipantView participant) {
        this.participant = participant;
    }
}
