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

import cn.crowdos.server.model.ArchiveCampaignRequest;
import cn.crowdos.server.model.ArchiveCampaignResponse;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.server.service.LiveCrowdService;
import cn.crowdos.server.service.LiveCrowdServiceImpl;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * REST controller exposing Milestone 9 campaign archival/history, persistent cross-campaign
 * human worker profiles, and permanent research experiment run history.
 */
@RestController
@RequestMapping("/api/v1")
public class CampaignController {

    private final LiveCrowdService liveCrowdService;

    public CampaignController(LiveCrowdService liveCrowdService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
    }

    /**
     * Lists all active and archived field collection campaigns newest first.
     *
     * @return ordered list of campaign summaries
     */
    @GetMapping("/campaigns")
    public List<CampaignSummary> listCampaigns() {
        return liveCrowdService.listCampaigns();
    }

    /**
     * Retrieves full details (frozen snapshot, media items, submission reviews, experiment runs)
     * for a single campaign.
     *
     * @param campaignId campaign identifier
     * @return campaign detail
     */
    @GetMapping("/campaigns/{campaignId}")
    public CampaignDetail getCampaign(@PathVariable("campaignId") String campaignId) {
        return liveCrowdService.getCampaign(campaignId);
    }

    /**
     * Archives the current active campaign and opens a fresh active campaign while optionally
     * retaining human workers along with their persistent cumulative credibility and rewards.
     *
     * @param request optional archive request parameters
     * @return archived campaign summary, new active campaign summary, and refreshed snapshot
     */
    @PostMapping("/campaigns/archive-and-new")
    public ArchiveCampaignResponse archiveAndStartNewCampaign(
            @RequestBody(required = false) ArchiveCampaignRequest request) {
        ArchiveCampaignRequest effective = request != null ? request : new ArchiveCampaignRequest();
        return liveCrowdService.archiveAndStartNewCampaign(effective);
    }

    /**
     * Lists permanent cross-campaign worker profiles ordered by cumulative reward and credibility.
     *
     * @return ordered list of worker profiles
     */
    @GetMapping("/worker-profiles")
    public List<WorkerProfileResponse> listWorkerProfiles() {
        return liveCrowdService.listWorkerProfiles();
    }

    /**
     * Lists permanent research experiment run records newest first, with optional filters.
     *
     * @param campaignId optional campaign identifier filter
     * @param kind       optional experiment kind filter (e.g. {@code BENCHMARK}, {@code SWEEP})
     * @param limit      maximum records to return (default 100)
     * @return filtered list of experiment run records
     */
    @GetMapping("/experiments/history")
    public List<ExperimentRunRecord> listExperimentRuns(
            @RequestParam(value = "campaignId", required = false) String campaignId,
            @RequestParam(value = "kind", required = false) String kind,
            @RequestParam(value = "limit", required = false, defaultValue = "100") int limit) {
        if (liveCrowdService instanceof LiveCrowdServiceImpl) {
            return ((LiveCrowdServiceImpl) liveCrowdService).listExperimentRuns(campaignId, kind, limit);
        }
        String cleanCampaign = (campaignId == null || campaignId.trim().isEmpty()) ? null : campaignId.trim();
        String cleanKind = (kind == null || kind.trim().isEmpty()) ? null : kind.trim();
        int effectiveLimit = limit <= 0 ? 100 : Math.min(limit, 500);
        List<ExperimentRunRecord> all = liveCrowdService.listExperimentRuns();
        List<ExperimentRunRecord> filtered = new ArrayList<>();
        for (ExperimentRunRecord record : all) {
            if (cleanCampaign != null && !cleanCampaign.equals(record.getCampaignId())) {
                continue;
            }
            if (cleanKind != null && !cleanKind.equalsIgnoreCase(record.getKind())) {
                continue;
            }
            filtered.add(record);
            if (filtered.size() >= effectiveLimit) {
                break;
            }
        }
        return filtered;
    }
}
