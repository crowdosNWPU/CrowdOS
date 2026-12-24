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

import cn.crowdos.server.model.V15Models;
import cn.crowdos.server.service.SpatialInterpolationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

/**
 * REST controller exposing CrowdOS v1.5.0 TRO Inverse Distance Weighting (IDW)
 * spatial heatmap interpolation analytics.
 */
@RestController
@RequestMapping("/api/v1")
public class SpatialAnalyticsController {

    private final SpatialInterpolationService interpolationService;

    @Autowired
    public SpatialAnalyticsController(SpatialInterpolationService interpolationService) {
        this.interpolationService = Objects.requireNonNull(
                interpolationService, "interpolationService must not be null"
        );
    }

    @GetMapping({"/analytics/heatmap", "/analytics/spatial-heatmap"})
    public V15Models.SpatialHeatmapResponse getSpatialHeatmap(
            @RequestParam(value = "metric", required = false, defaultValue = "numeric") String metric,
            @RequestParam(value = "gridSize", required = false, defaultValue = "12") Integer gridSize,
            @RequestParam(value = "power", required = false, defaultValue = "2.0") Double power,
            @RequestParam(value = "campaignId", required = false) String campaignId) {
        return interpolationService.computeIdwHeatmap(metric, gridSize, power, campaignId);
    }
}
