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

import cn.crowdos.server.model.AgentChatRequest;
import cn.crowdos.server.model.AgentChatResponse;

/**
 * Frozen contract for the embedded CrowdOS AI assistant with MeCo-style task memoization
 * and live tool orchestration over the running server.
 */
public interface AgentChatService {

    /**
     * Processes a natural-language user prompt, optionally consulting/updating task memoization
     * and invoking live server tools (dispatch, benchmark, algorithm recommendation, evaluation).
     *
     * @param request chat request payload
     * @return assistant reply with metadata and optional structured action result
     */
    AgentChatResponse chat(AgentChatRequest request);
}
