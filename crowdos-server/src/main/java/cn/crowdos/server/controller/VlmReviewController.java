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

import cn.crowdos.server.model.BatchReviewModels;
import cn.crowdos.server.model.VlmReviewModels;
import cn.crowdos.server.service.LiveCrowdService;
import cn.crowdos.server.service.VlmVisualReviewService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

/**
 * REST controller for v1.4.0 VLM visual pre-review configuration, on-demand AI submission review,
 * and high-speed batch human submission reviews.
 */
@RestController
@RequestMapping("/api/v1")
public class VlmReviewController {

    private final VlmVisualReviewService vlmVisualReviewService;
    private final LiveCrowdService liveCrowdService;

    @Autowired
    public VlmReviewController(
            VlmVisualReviewService vlmVisualReviewService,
            LiveCrowdService liveCrowdService) {
        this.vlmVisualReviewService = Objects.requireNonNull(
                vlmVisualReviewService, "vlmVisualReviewService must not be null"
        );
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
    }

    @GetMapping("/ai-review/config")
    public VlmReviewModels.VlmConfigView getConfig() {
        return vlmVisualReviewService.getConfig();
    }

    @PutMapping("/ai-review/config")
    public VlmReviewModels.VlmConfigView updateConfig(
            @RequestBody VlmReviewModels.VlmConfigUpdateRequest request) {
        return vlmVisualReviewService.updateConfig(request);
    }

    @PostMapping("/tasks/{taskId}/submissions/{submissionId}/ai-review")
    public VlmReviewModels.AiReviewResult triggerAiReview(
            @PathVariable("taskId") String taskId,
            @PathVariable("submissionId") String submissionId) {
        return liveCrowdService.runAiPreReview(taskId, submissionId);
    }

    @PostMapping("/reviews/batch")
    public BatchReviewModels.BatchReviewResponse batchReview(
            @RequestBody BatchReviewModels.BatchReviewRequest request) {
        return liveCrowdService.batchReviewSubmissions(request);
    }
}
