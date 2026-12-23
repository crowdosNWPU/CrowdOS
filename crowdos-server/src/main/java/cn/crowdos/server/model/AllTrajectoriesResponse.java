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

import java.util.ArrayList;
import java.util.List;

/**
 * Aggregated response DTO returned by {@code GET /api/v1/trajectories} across all participants
 * with recorded movement histories.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class AllTrajectoriesResponse {

    private int totalParticipantsWithTrajectories;
    private int totalPoints;
    private List<ParticipantTrajectoryResponse> trajectories = new ArrayList<>();

    public AllTrajectoriesResponse() {
    }

    public int getTotalParticipantsWithTrajectories() {
        return totalParticipantsWithTrajectories;
    }

    public void setTotalParticipantsWithTrajectories(int totalParticipantsWithTrajectories) {
        this.totalParticipantsWithTrajectories = totalParticipantsWithTrajectories;
    }

    public int getTotalPoints() {
        return totalPoints;
    }

    public void setTotalPoints(int totalPoints) {
        this.totalPoints = totalPoints;
    }

    public List<ParticipantTrajectoryResponse> getTrajectories() {
        return trajectories;
    }

    public void setTrajectories(List<ParticipantTrajectoryResponse> trajectories) {
        this.trajectories = trajectories == null
                ? new ArrayList<ParticipantTrajectoryResponse>()
                : new ArrayList<>(trajectories);
    }
}
