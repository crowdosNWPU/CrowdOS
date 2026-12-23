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
package cn.crowdos.server.service;

import cn.crowdos.server.model.HybridPresetRequest;
import cn.crowdos.server.model.HybridSpawnRequest;
import cn.crowdos.server.model.HybridStepRequest;
import cn.crowdos.server.model.HybridStepResponse;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.SystemSnapshotResponse;

import java.util.List;

/**
 * Frozen contract for hybrid human-in-the-loop and virtual crowd simulation controls:
 * loading scenario presets, spawning virtual workers, advancing discrete mobility/submission steps,
 * and resetting live hybrid state.
 */
public interface HybridCrowdService {

    /**
     * Loads a synthetic scenario preset into the live server canvas.
     *
     * @param request preset load parameters
     * @return updated system snapshot after loading the preset
     */
    SystemSnapshotResponse loadPreset(HybridPresetRequest request);

    /**
     * Spawns additional virtual workers with configurable reliability and malicious ratios.
     *
     * @param request virtual worker spawn parameters
     * @return list of newly spawned participant views
     */
    List<LiveParticipantView> spawnVirtualWorkers(HybridSpawnRequest request);

    /**
     * Advances the hybrid crowd by one discrete step: moves virtual workers toward assigned tasks,
     * simulates dropouts and noisy/malicious submissions, and optionally dispatches and evaluates tasks.
     *
     * @param request step configuration (may be {@code null} for defaults)
     * @return step outcome summary and updated snapshot
     */
    HybridStepResponse step(HybridStepRequest request);

    /**
     * Resets the hybrid step counter and clears live crowd state.
     *
     * @return clean system snapshot after reset
     */
    SystemSnapshotResponse reset();
}
