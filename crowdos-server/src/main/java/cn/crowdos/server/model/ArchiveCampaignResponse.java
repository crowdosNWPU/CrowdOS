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
 * Response DTO returned by {@code POST /api/v1/campaigns/archive-and-new} containing the newly
 * archived campaign summary, the newly activated campaign, and the fresh live system snapshot.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class ArchiveCampaignResponse {

    private CampaignSummary archivedCampaign;
    private CampaignSummary activeCampaign;
    private SystemSnapshotResponse snapshot;

    public ArchiveCampaignResponse() {
    }

    public ArchiveCampaignResponse(
            CampaignSummary archivedCampaign,
            CampaignSummary activeCampaign,
            SystemSnapshotResponse snapshot) {
        this.archivedCampaign = archivedCampaign;
        this.activeCampaign = activeCampaign;
        this.snapshot = snapshot;
    }

    public CampaignSummary getArchivedCampaign() {
        return archivedCampaign;
    }

    public void setArchivedCampaign(CampaignSummary archivedCampaign) {
        this.archivedCampaign = archivedCampaign;
    }

    public CampaignSummary getActiveCampaign() {
        return activeCampaign;
    }

    public void setActiveCampaign(CampaignSummary activeCampaign) {
        this.activeCampaign = activeCampaign;
    }

    public SystemSnapshotResponse getSnapshot() {
        return snapshot;
    }

    public void setSnapshot(SystemSnapshotResponse snapshot) {
        this.snapshot = snapshot;
    }
}
