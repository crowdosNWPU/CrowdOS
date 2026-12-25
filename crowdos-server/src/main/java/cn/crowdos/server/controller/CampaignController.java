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

import cn.crowdos.server.config.FieldPasscodeFilter;
import cn.crowdos.server.model.ArchiveCampaignRequest;
import cn.crowdos.server.model.ArchiveCampaignResponse;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.ExperimentRunRecord;
import cn.crowdos.server.model.WorkerProfileResponse;
import cn.crowdos.server.service.DeliverableExportService;
import cn.crowdos.server.service.LiveCrowdService;
import cn.crowdos.server.service.LiveCrowdServiceImpl;
import jakarta.servlet.http.HttpServletRequest;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * REST controller exposing Milestone 9 campaign archival/history, persistent cross-campaign
 * human worker profiles, and permanent research experiment run history.
 */
@RestController
@RequestMapping("/api/v1")
public class CampaignController {

    private final LiveCrowdService liveCrowdService;
    private final DeliverableExportService exportService;

    @Autowired
    public CampaignController(
            LiveCrowdService liveCrowdService,
            ObjectProvider<DeliverableExportService> exportServiceProvider) {
        this(
                liveCrowdService,
                exportServiceProvider == null ? null : exportServiceProvider.getIfAvailable()
        );
    }

    public CampaignController(LiveCrowdService liveCrowdService) {
        this(liveCrowdService, (DeliverableExportService) null);
    }

    public CampaignController(LiveCrowdService liveCrowdService, DeliverableExportService exportService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.exportService = exportService != null
                ? exportService
                : new DeliverableExportService(this.liveCrowdService, null);
    }

    /**
     * Lists active and archived field collection campaigns newest first, scoped to the active workspace.
     *
     * @param workspaceId optional workspace filter ({@code "all"} or {@code "*"} for all workspaces)
     * @param httpRequest servlet request for header / API key workspace resolution
     * @return ordered list of campaign summaries
     */
    @GetMapping("/campaigns")
    public List<CampaignSummary> listCampaigns(
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String resolvedWorkspace = WorkspaceRequestResolver.resolveWorkspaceId(workspaceId, httpRequest);
        return liveCrowdService.listCampaigns(resolvedWorkspace);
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

    /**
     * Exports a dataset ZIP archive in {@code STANDARD}, {@code YOLO}, {@code COCO},
     * {@code HUGGINGFACE}, or {@code GEOPACKAGE} format for the active ({@code current}) or
     * archived campaign. Pure read-only.
     *
     * @param campaignId   campaign identifier or {@code current}
     * @param onlyApproved if {@code true} (default), include only APPROVED / AUTO_ACCEPTED submissions
     * @param format       export format ({@code STANDARD} default, {@code YOLO}, {@code COCO},
     *                     {@code HUGGINGFACE}, or {@code GEOPACKAGE})
     * @param workspaceId  optional workspace ID filter ({@code "all"} or {@code "*"} for all)
     * @param httpRequest  servlet request for optional header / API key workspace resolution
     * @return ZIP archive response
     */
    @GetMapping(value = "/campaigns/{campaignId}/export/dataset.zip", produces = "application/zip")
    public ResponseEntity<byte[]> exportDatasetZip(
            @PathVariable("campaignId") String campaignId,
            @RequestParam(value = "onlyApproved", required = false, defaultValue = "true") boolean onlyApproved,
            @RequestParam(value = "format", required = false, defaultValue = "STANDARD") String format,
            @RequestParam(value = "workspaceId", required = false) String workspaceId,
            HttpServletRequest httpRequest) {
        String normalizedFormat = DeliverableExportService.normalizeExportFormat(format);
        String explicitWorkspace = resolveOptionalWorkspaceId(workspaceId, httpRequest);
        byte[] zipBytes = exportService.exportDatasetZip(
                campaignId, onlyApproved, normalizedFormat, explicitWorkspace
        );
        String safeName = (campaignId == null ? "current" : campaignId.replaceAll("[^a-zA-Z0-9_\\-]", "_"));
        String formatSuffix = "STANDARD".equals(normalizedFormat)
                ? ""
                : ("-" + normalizedFormat.toLowerCase(Locale.ROOT));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("application/zip"));
        headers.setContentLength(zipBytes.length);
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"crowdos-dataset-" + safeName + formatSuffix + ".zip\"");
        headers.set("X-Content-Type-Options", "nosniff");
        return new ResponseEntity<>(zipBytes, headers, HttpStatus.OK);
    }

    private static String resolveOptionalWorkspaceId(String queryWorkspaceId, HttpServletRequest request) {
        if (queryWorkspaceId != null && !queryWorkspaceId.trim().isEmpty()) {
            return queryWorkspaceId.trim();
        }
        if (request != null) {
            String headerVal = request.getHeader(FieldPasscodeFilter.HEADER_WORKSPACE);
            if (headerVal != null && !headerVal.trim().isEmpty()) {
                return headerVal.trim();
            }
            Object attr = request.getAttribute(FieldPasscodeFilter.ATTR_API_KEY_WORKSPACE_ID);
            if (attr instanceof String && !((String) attr).trim().isEmpty()) {
                return ((String) attr).trim();
            }
        }
        return null;
    }

    /**
     * Exports a UTF-8 BOM worker payout and workload CSV sheet for the active ({@code current})
     * or archived campaign.
     *
     * @param campaignId campaign identifier or {@code current}
     * @return CSV download response
     */
    @GetMapping(value = "/campaigns/{campaignId}/export/payout.csv", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> exportPayoutCsv(@PathVariable("campaignId") String campaignId) {
        byte[] csvBytes = exportService.exportPayoutCsv(campaignId);
        String safeName = (campaignId == null ? "current" : campaignId.replaceAll("[^a-zA-Z0-9_\\-]", "_"));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType("text/csv;charset=UTF-8"));
        headers.setContentLength(csvBytes.length);
        headers.set(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"crowdos-payout-" + safeName + ".csv\"");
        headers.set("X-Content-Type-Options", "nosniff");
        return new ResponseEntity<>(csvBytes, headers, HttpStatus.OK);
    }
}
