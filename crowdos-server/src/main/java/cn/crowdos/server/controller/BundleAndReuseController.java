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

import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.service.TaskBundlingAndReuseService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * REST controller exposing CrowdOS v1.5.0 IRM cross-task data reuse discovery/application
 * and opportunistic spatial task bundling with atomic 1-tap bundle claiming.
 */
@RestController
@RequestMapping("/api/v1")
public class BundleAndReuseController {

    private final TaskBundlingAndReuseService bundlingAndReuseService;

    @Autowired
    public BundleAndReuseController(TaskBundlingAndReuseService bundlingAndReuseService) {
        this.bundlingAndReuseService = Objects.requireNonNull(
                bundlingAndReuseService, "bundlingAndReuseService must not be null"
        );
    }

    @GetMapping("/tasks/{taskId}/reusable-data")
    public List<V15Models.ReusableDataCandidate> findReusableData(
            @PathVariable("taskId") String taskId,
            @RequestParam(value = "maxDistanceMeters", required = false, defaultValue = "200") Double maxDistanceMeters,
            @RequestParam(value = "maxAgeMinutes", required = false, defaultValue = "180") Double maxAgeMinutes) {
        return bundlingAndReuseService.findReusableData(taskId, maxDistanceMeters, maxAgeMinutes);
    }

    @PostMapping("/tasks/{taskId}/reuse-data")
    public SubmissionAckResponse reuseData(
            @PathVariable("taskId") String taskId,
            @RequestBody V15Models.ReuseDataRequest request) {
        return bundlingAndReuseService.reuseData(taskId, request);
    }

    @PostMapping("/bundles/auto")
    public ResponseEntity<List<V15Models.TaskBundleRecord>> autoGenerateBundles(
            @RequestBody(required = false) V15Models.AutoBundleRequest request) {
        List<V15Models.TaskBundleRecord> created = bundlingAndReuseService.autoGenerateBundles(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @GetMapping("/bundles")
    public List<V15Models.TaskBundleRecord> listBundles(
            @RequestParam(value = "status", required = false) String status,
            @RequestParam(value = "campaignId", required = false) String campaignId) {
        return bundlingAndReuseService.listBundles(status, campaignId);
    }

    @GetMapping("/bundles/{bundleId}")
    public V15Models.TaskBundleRecord getBundle(@PathVariable("bundleId") String bundleId) {
        return bundlingAndReuseService.getBundle(bundleId);
    }

    @PostMapping("/bundles/{bundleId}/claim")
    public V15Models.TaskBundleRecord claimBundle(
            @PathVariable("bundleId") String bundleId,
            @RequestBody V15Models.ClaimBundleRequest request) {
        return bundlingAndReuseService.claimBundle(bundleId, request);
    }

    @DeleteMapping("/bundles/{bundleId}")
    public Map<String, Object> deleteBundle(@PathVariable("bundleId") String bundleId) {
        boolean deleted = bundlingAndReuseService.deleteBundle(bundleId);
        if (!deleted) {
            throw new NoSuchElementException("Task bundle not found: " + bundleId);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("bundleId", bundleId);
        body.put("deleted", Boolean.TRUE);
        return body;
    }
}
