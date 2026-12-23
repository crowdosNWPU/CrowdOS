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

import cn.crowdos.server.model.IncentiveEvaluateRequest;
import cn.crowdos.server.model.IncentiveEvaluateResponse;
import cn.crowdos.server.model.PrivacyConfigRequest;
import cn.crowdos.server.model.PrivacyConfigResponse;
import cn.crowdos.server.model.PrivacyTradeoffRequest;
import cn.crowdos.server.model.PrivacyTradeoffResponse;
import cn.crowdos.server.service.LiveCrowdService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Objects;

/**
 * REST controller exposing Geo-Indistinguishability (Geo-DP) location privacy configuration,
 * privacy-utility tradeoff curve computation, and game-theoretic IR/IC incentive evaluation.
 */
@RestController
@RequestMapping("/api/v1")
public class PrivacyAndIncentiveController {

    private final LiveCrowdService liveCrowdService;

    public PrivacyAndIncentiveController(LiveCrowdService liveCrowdService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
    }

    /**
     * Returns current Geo-DP privacy settings and deterministic per-participant coordinate overlays.
     *
     * @return privacy configuration response
     */
    @GetMapping("/privacy/config")
    public PrivacyConfigResponse getPrivacyConfig() {
        return liveCrowdService.getPrivacyConfig();
    }

    /**
     * Updates live Geo-DP privacy settings, persists configuration, and publishes {@code PRIVACY_CONFIG_UPDATED}.
     *
     * @param request optional privacy configuration update payload
     * @return updated privacy configuration response
     */
    @PutMapping("/privacy/config")
    public PrivacyConfigResponse updatePrivacyConfig(
            @RequestBody(required = false) PrivacyConfigRequest request) {
        PrivacyConfigRequest effective = (request != null) ? request : new PrivacyConfigRequest();
        return liveCrowdService.updatePrivacyConfig(effective);
    }

    /**
     * Evaluates the Geo-DP privacy-utility tradeoff curve across privacy budgets {@code epsilons}
     * and renders a standalone XML SVG visualization.
     *
     * @param request optional tradeoff evaluation payload
     * @return privacy-utility tradeoff points and SVG chart
     */
    @PostMapping("/privacy/tradeoff")
    public PrivacyTradeoffResponse evaluatePrivacyTradeoff(
            @RequestBody(required = false) PrivacyTradeoffRequest request) {
        PrivacyTradeoffRequest effective = (request != null) ? request : new PrivacyTradeoffRequest();
        return liveCrowdService.evaluatePrivacyTradeoff(effective);
    }

    /**
     * Evaluates and compares {@code StackelbergIncentive}, {@code PrivacyTruthfulAuction},
     * and {@code FirstPriceBaseline} on live or synthetic bidders, auditing IR and DSIC truthfulness.
     *
     * @param request optional incentive evaluation payload
     * @return comparative incentive mechanism summaries and SVG chart
     */
    @PostMapping("/incentives/evaluate")
    public IncentiveEvaluateResponse evaluateIncentives(
            @RequestBody(required = false) IncentiveEvaluateRequest request) {
        IncentiveEvaluateRequest effective = (request != null) ? request : new IncentiveEvaluateRequest();
        return liveCrowdService.evaluateIncentives(effective);
    }
}
