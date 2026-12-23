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

import cn.crowdos.server.model.ActiveAlgorithmRequest;
import cn.crowdos.server.model.ActiveAlgorithmResponse;
import cn.crowdos.server.service.LiveCrowdService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

/**
 * REST controller for querying and switching the active CrowdOS scheduling algorithm.
 *
 * <p>Intentionally maps only {@code /api/v1/algorithms/active} so it never duplicates
 * {@code crowdos-aaas}'s {@code GET /api/v1/algorithms}, {@code POST /api/v1/assign},
 * or {@code POST /api/v1/auction/settle} routes.</p>
 */
@RestController
@RequestMapping("/api/v1/algorithms")
public class ActiveAlgorithmController {

    private final LiveCrowdService liveCrowdService;

    public ActiveAlgorithmController(LiveCrowdService liveCrowdService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
    }

    /**
     * Returns the currently active scheduling algorithm and its paper metadata.
     *
     * @return active algorithm response
     */
    @GetMapping("/active")
    public ActiveAlgorithmResponse getActiveAlgorithm() {
        return liveCrowdService.getActiveAlgorithm();
    }

    /**
     * Switches the active scheduling algorithm in {@code CrowdKernel}.
     *
     * @param request request specifying the target algorithm name
     * @return updated active algorithm response
     */
    @PutMapping("/active")
    public ActiveAlgorithmResponse setActiveAlgorithm(@RequestBody ActiveAlgorithmRequest request) {
        if (request == null || request.getAlgorithm() == null || request.getAlgorithm().trim().isEmpty()) {
            throw new IllegalArgumentException("Request field 'algorithm' must not be null or blank");
        }
        return liveCrowdService.setActiveAlgorithm(request.getAlgorithm().trim());
    }
}
