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

import cn.crowdos.server.model.AgentChatRequest;
import cn.crowdos.server.model.AgentChatResponse;
import cn.crowdos.server.model.BenchmarkRunRequest;
import cn.crowdos.server.model.BenchmarkRunResponse;
import cn.crowdos.server.model.HybridPresetRequest;
import cn.crowdos.server.model.HybridSpawnRequest;
import cn.crowdos.server.model.HybridStepRequest;
import cn.crowdos.server.model.HybridStepResponse;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.SystemSnapshotResponse;
import cn.crowdos.server.service.AgentChatService;
import cn.crowdos.server.service.HybridCrowdService;
import cn.crowdos.server.service.LiveCrowdService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Objects;

/**
 * REST controller exposing hybrid human/virtual crowd simulation controls,
 * multi-algorithm benchmark execution, and embedded MeCo AI assistant chat.
 */
@RestController
@RequestMapping("/api/v1")
public class HybridAndBenchmarkController {

    private final HybridCrowdService hybridCrowdService;
    private final LiveCrowdService liveCrowdService;
    private final AgentChatService agentChatService;

    public HybridAndBenchmarkController(
            HybridCrowdService hybridCrowdService,
            LiveCrowdService liveCrowdService,
            AgentChatService agentChatService) {
        this.hybridCrowdService = Objects.requireNonNull(hybridCrowdService, "hybridCrowdService must not be null");
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.agentChatService = Objects.requireNonNull(agentChatService, "agentChatService must not be null");
    }

    /**
     * Loads a synthetic scenario preset into the live hybrid crowd canvas.
     *
     * @param request optional preset configuration (defaults to empty {@link HybridPresetRequest} when omitted)
     * @return updated system snapshot
     */
    @PostMapping("/hybrid/preset")
    public SystemSnapshotResponse loadPreset(@RequestBody(required = false) HybridPresetRequest request) {
        HybridPresetRequest effective = (request != null) ? request : new HybridPresetRequest();
        return hybridCrowdService.loadPreset(effective);
    }

    /**
     * Spawns additional virtual crowd workers on the live canvas.
     *
     * @param request optional spawn parameters (defaults to empty {@link HybridSpawnRequest} when omitted)
     * @return newly spawned virtual participants
     */
    @PostMapping("/hybrid/spawn")
    public List<LiveParticipantView> spawnVirtualWorkers(
            @RequestBody(required = false) HybridSpawnRequest request) {
        HybridSpawnRequest effective = (request != null) ? request : new HybridSpawnRequest();
        return hybridCrowdService.spawnVirtualWorkers(effective);
    }

    /**
     * Advances the hybrid crowd simulation by one discrete mobility and submission step.
     *
     * @param request optional step parameters (defaults to empty {@link HybridStepRequest} when omitted)
     * @return step outcome summary and updated snapshot
     */
    @PostMapping("/hybrid/step")
    public HybridStepResponse step(@RequestBody(required = false) HybridStepRequest request) {
        HybridStepRequest effective = (request != null) ? request : new HybridStepRequest();
        return hybridCrowdService.step(effective);
    }

    /**
     * Resets the hybrid step counter and clears live crowd state.
     *
     * @return clean system snapshot after reset
     */
    @PostMapping("/hybrid/reset")
    public SystemSnapshotResponse reset() {
        return hybridCrowdService.reset();
    }

    /**
     * Executes a multi-algorithm benchmark against a preset or the current live canvas.
     *
     * @param request optional benchmark parameters (defaults to empty {@link BenchmarkRunRequest} when omitted)
     * @return benchmark results with Markdown and CSV exports
     */
    @PostMapping("/benchmark/run")
    public BenchmarkRunResponse runBenchmark(@RequestBody(required = false) BenchmarkRunRequest request) {
        BenchmarkRunRequest effective = (request != null) ? request : new BenchmarkRunRequest();
        return liveCrowdService.runBenchmark(effective);
    }

    /**
     * Sends a prompt to the embedded CrowdOS AI assistant with MeCo memoization.
     *
     * @param request chat request payload
     * @return assistant reply with metadata and optional action result
     */
    @PostMapping("/agent/chat")
    public AgentChatResponse chat(@RequestBody AgentChatRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Agent chat request body must not be null");
        }
        return agentChatService.chat(request);
    }
}
