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

import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.model.AgentChatRequest;
import cn.crowdos.server.model.AgentChatResponse;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AgentChatServiceImplTest {

    private LiveCrowdServiceImpl createLiveService(Path storageDir) {
        Kernel.shutdown();
        CrowdKernel kernel = Kernel.getKernel();
        kernel.initial();
        return new LiveCrowdServiceImpl(
                kernel,
                AlgorithmCatalog.fromKernel(kernel),
                new QualityEvaluatorRegistry(),
                null,
                new SensorPipelineService(),
                new BenchmarkRunner(),
                new SseEventHubImpl(),
                new RuntimeStateStore(storageDir),
                null
        );
    }

    @Test
    void meCoMemoHitsPersistAndResetCleanly(@TempDir Path tempDir) {
        Path memoFile = tempDir.resolve("agent-memo.json");
        LiveCrowdServiceImpl liveService = createLiveService(tempDir.resolve("state"));
        HybridCrowdServiceImpl hybridService = new HybridCrowdServiceImpl(liveService);
        AlgorithmCatalog catalog = liveService.getAlgorithmCatalog();

        AgentChatServiceImpl agent = new AgentChatServiceImpl(
                liveService, hybridService, catalog, memoFile, "", "", ""
        );
        assertFalse(agent.isLlmConfigured());

        // First call -> memo miss, returns RobustTA with verified @PaperReference
        AgentChatResponse first = agent.chat(new AgentChatRequest("推荐适合工人容易爽约场景的鲁棒算法"));
        assertFalse(first.isMemoHit());
        assertEquals(0, first.getMemoHits());
        assertEquals("RobustTA", first.getRecommendedAlgorithm());
        assertEquals("recommend_algorithm", first.getToolUsed());
        assertTrue(first.getReply().contains("IEEE TMC"));
        assertNotNull(first.getActionResult());

        // Semantically equivalent second call -> MeCo memo hit!
        AgentChatResponse second = agent.chat(new AgentChatRequest("工人容易爽约应该推荐什么鲁棒算法"));
        assertTrue(second.isMemoHit());
        assertEquals(1, second.getMemoHits());
        assertEquals("RobustTA", second.getRecommendedAlgorithm());
        assertTrue(second.getReply().contains("MeCo Memo Hit"));

        // Third repetition on fresh service instance pointing to same memoFile -> survives restart!
        AgentChatServiceImpl restartedAgent = new AgentChatServiceImpl(
                liveService, hybridService, catalog, memoFile, "", "", ""
        );
        AgentChatResponse third = restartedAgent.chat(new AgentChatRequest("recommend robust algorithm for worker dropout"));
        assertTrue(third.isMemoHit());
        assertEquals(2, third.getMemoHits());
        assertEquals("RobustTA", third.getRecommendedAlgorithm());

        // Reset memo clears store
        AgentChatRequest resetReq = new AgentChatRequest("recommend algorithm for DAG workflow");
        resetReq.setResetMemo(Boolean.TRUE);
        AgentChatResponse afterReset = restartedAgent.chat(resetReq);
        assertFalse(afterReset.isMemoHit());
        assertEquals(0, afterReset.getMemoHits());
        assertEquals("CompactDAG", afterReset.getRecommendedAlgorithm());
        assertTrue(afterReset.getReply().contains("IEEE TMC"));
    }

    @Test
    void liveToolsAndUnreachableLlmFallbackWork(@TempDir Path tempDir) {
        Path memoFile = tempDir.resolve("tools-memo.json");
        LiveCrowdServiceImpl liveService = createLiveService(tempDir.resolve("state"));
        HybridCrowdServiceImpl hybridService = new HybridCrowdServiceImpl(liveService);
        AlgorithmCatalog catalog = liveService.getAlgorithmCatalog();

        // Point LLM to guaranteed unreachable port to verify graceful offline fallback
        AgentChatServiceImpl agent = new AgentChatServiceImpl(
                liveService, hybridService, catalog, memoFile,
                "test-key", "http://127.0.0.1:1/v1", "test-model"
        );
        assertTrue(agent.isLlmConfigured());

        // Load preset via agent
        AgentChatResponse presetResp = agent.chat(new AgentChatRequest("load preset CAMPUS_MCS seed=42"));
        assertEquals("load_preset", presetResp.getToolUsed());
        assertNotNull(presetResp.getActionResult());
        assertTrue(liveService.listTasks().size() > 0);

        // Dispatch via agent
        AgentChatResponse dispatchResp = agent.chat(new AgentChatRequest("一键派单 using PrivacyTruthfulAuction"));
        assertEquals("dispatch_tasks", dispatchResp.getToolUsed());
        assertEquals("PrivacyTruthfulAuction", dispatchResp.getRecommendedAlgorithm());
        assertNotNull(dispatchResp.getActionResult());

        // Summarize snapshot via agent
        AgentChatResponse snapResp = agent.chat(new AgentChatRequest("总结当前系统状态"));
        assertEquals("system_snapshot", snapResp.getToolUsed());
        assertTrue(snapResp.getReply().contains("CrowdOS Live System Summary"));

        // Run quick benchmark via agent
        AgentChatResponse benchResp = agent.chat(new AgentChatRequest("benchmark RobustTA and T_Most on ROBUST_STRESS seed=7"));
        assertEquals("run_benchmark", benchResp.getToolUsed());
        assertNotNull(benchResp.getRecommendedAlgorithm());
        assertTrue(benchResp.getReply().contains("RobustTA"));
    }
}
