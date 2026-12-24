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
import cn.crowdos.server.model.AgentStatusResponse;
import cn.crowdos.server.model.ExperimentAnalysisRequest;
import cn.crowdos.server.model.ExperimentAnalysisResponse;

/**
 * Frozen contract for the embedded CrowdOS AI assistant with MeCo-style task memoization,
 * multi-step live tool orchestration, and statistically grounded experiment conclusion drafting.
 */
public interface AgentChatService {

    /**
     * Processes a natural-language user prompt, optionally consulting/updating task memoization
     * and invoking multi-step live server tools (LLM function-calling or deterministic offline workflow).
     *
     * @param request chat request payload
     * @return assistant reply with metadata, tool execution trace, and optional structured action result
     */
    AgentChatResponse chat(AgentChatRequest request);

    /**
     * Produces statistically grounded publication-ready conclusions (executive summary, key findings,
     * LaTeX discussion snippet, Markdown report, and verified {@code @PaperReference} citations)
     * for benchmark, sweep, incentive, privacy-tradeoff, or live snapshot data.
     *
     * @param request experiment analysis request payload
     * @return structured analysis response
     */
    ExperimentAnalysisResponse analyzeExperiment(ExperimentAnalysisRequest request);

    /**
     * Returns non-secret CrowdBot / MeCo runtime configuration status (whether server-default
     * LLM or {@code crowdos-slm} RAG proxy is configured, active model name, memo count, and tool count).
     *
     * @return agent status response
     */
    AgentStatusResponse getStatus();

    /**
     * Resets the agent session and clears MeCo task memoization cache.
     *
     * @param sessionId optional session identifier
     * @return updated agent status response after reset
     */
    AgentStatusResponse resetSession(String sessionId);
}
