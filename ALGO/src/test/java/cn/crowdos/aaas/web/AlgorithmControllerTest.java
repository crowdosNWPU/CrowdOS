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
package cn.crowdos.aaas.web;

import cn.crowdos.aaas.ALGO;
import cn.crowdos.aaas.algorithms.CompactDAGProvider;
import cn.crowdos.aaas.algorithms.OnlineMultiSkillProvider;
import cn.crowdos.aaas.algorithms.PrivacyTruthfulAuctionProvider;
import cn.crowdos.aaas.algorithms.RobustTAProvider;
import cn.crowdos.aaas.algorithms.STCorrelatedMTAProvider;
import cn.crowdos.aaas.algorithms.TaskMeProvider;
import cn.crowdos.kernel.Kernel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AlgorithmControllerTest {

    private AlgorithmController controller;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
        controller = new AlgorithmController();
        objectMapper = new ObjectMapper();
    }

    @AfterEach
    void tearDown() {
        Kernel.shutdown();
    }

    @Test
    void testSpringMvcAnnotationsAndRoutesAreDeclared() throws Exception {
        assertTrue(AlgorithmController.class.isAnnotationPresent(RestController.class));
        RequestMapping classMapping = AlgorithmController.class.getAnnotation(RequestMapping.class);
        assertNotNull(classMapping);
        assertArrayEquals(new String[]{"/api/v1"}, classMapping.value());

        Method listMethod = AlgorithmController.class.getMethod("listAlgorithms", boolean.class);
        GetMapping getMapping = listMethod.getAnnotation(GetMapping.class);
        assertNotNull(getMapping);
        assertArrayEquals(new String[]{"/algorithms"}, getMapping.value());

        Method assignMethod = AlgorithmController.class.getMethod("assign", AssignmentRequest.class);
        PostMapping assignMapping = assignMethod.getAnnotation(PostMapping.class);
        assertNotNull(assignMapping);
        assertArrayEquals(new String[]{"/assign"}, assignMapping.value());

        Method settleMethod = AlgorithmController.class.getMethod("settleAuction", AuctionSettleRequest.class);
        PostMapping settleMapping = settleMethod.getAnnotation(PostMapping.class);
        assertNotNull(settleMapping);
        assertArrayEquals(new String[]{"/auction/settle"}, settleMapping.value());
    }

    @Test
    void testGetAlgorithmsEndpointAndJsonSerialization() throws Exception {
        ResponseEntity<AlgorithmListResponse> allResp = controller.listAlgorithms(false);
        assertEquals(HttpStatus.OK, allResp.getStatusCode());
        AlgorithmListResponse body = allResp.getBody();
        assertNotNull(body);
        assertEquals(ALGO.version(), body.getVersion());
        assertTrue(body.getTotalCount() >= 11);
        assertTrue(body.getPaperAlgorithmCount() >= 6);

        ResponseEntity<AlgorithmListResponse> papersOnlyResp = controller.listAlgorithms(true);
        assertEquals(HttpStatus.OK, papersOnlyResp.getStatusCode());
        assertNotNull(papersOnlyResp.getBody());
        assertEquals(body.getPaperAlgorithmCount(), papersOnlyResp.getBody().getAlgorithms().size());

        String json = objectMapper.writeValueAsString(body);
        assertTrue(json.contains("STCorrelatedMTA"));
        assertTrue(json.contains("CompactDAG"));
        assertTrue(json.contains("OnlineMultiSkill"));
        assertTrue(json.contains("RobustTA"));
        assertTrue(json.contains("TaskMe"));
        assertTrue(json.contains("PrivacyTruthfulAuction"));
        assertTrue(json.contains("IEEE TMC"));
        assertTrue(json.contains("ACM UbiComp"));
    }

    @Test
    void testPostAssignEndpointWithOnlineMultiSkillAndCompactDagJsonPayload() throws Exception {
        // Test 1: OnlineMultiSkill multi-worker team via JSON request
        String multiSkillJson = "{"
                + "\"algorithm\":\"" + OnlineMultiSkillProvider.ALGO_NAME + "\","
                + "\"participants\":["
                + "  {\"id\":\"w1\",\"longitude\":0,\"latitude\":0,\"skills\":[\"camera\",\"gps\"],\"bidCost\":4.0,\"reliability\":0.9},"
                + "  {\"id\":\"w2\",\"longitude\":1,\"latitude\":0,\"skills\":[\"thermal\"],\"bidCost\":3.0,\"reliability\":0.9}"
                + "],"
                + "\"tasks\":["
                + "  {\"id\":\"t1\",\"longitude\":0,\"latitude\":0,\"radius\":20,\"requiredSkills\":[\"camera\",\"gps\",\"thermal\"],\"maxBudget\":10.0}"
                + "]"
                + "}";
        AssignmentRequest request = objectMapper.readValue(multiSkillJson, AssignmentRequest.class);
        ResponseEntity<AssignmentResponse> resp = controller.assign(request);
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        AssignmentResponse body = resp.getBody();
        assertNotNull(body);
        assertEquals(OnlineMultiSkillProvider.ALGO_NAME, body.getAlgorithm());
        assertNotNull(body.getPaperMetadata());
        assertEquals(2023, body.getPaperMetadata().getYear());
        assertEquals(1, body.getTotalTasks());
        assertEquals(1, body.getAssignedTasks());
        assertEquals(1.0, body.getAssignmentRate(), 1e-9);
        assertEquals(2, body.getAssignments().get(0).getParticipantIds().size());
        assertTrue(body.getAssignments().get(0).getParticipantIds().containsAll(Arrays.asList("w1", "w2")));

        // Round-trip response JSON serialization check
        String respJson = objectMapper.writeValueAsString(body);
        assertTrue(respJson.contains("\"taskId\":\"t1\""));

        // Test 2: CompactDAG with dependencyTaskIds
        String dagJson = "{"
                + "\"algorithm\":\"" + CompactDAGProvider.ALGO_NAME + "\","
                + "\"participants\":[{\"id\":\"w1\",\"longitude\":0,\"latitude\":0}],"
                + "\"tasks\":["
                + "  {\"id\":\"step2\",\"longitude\":1,\"latitude\":0,\"radius\":20,\"dependencyTaskIds\":[\"step1\"]},"
                + "  {\"id\":\"step1\",\"longitude\":0,\"latitude\":0,\"radius\":20}"
                + "]"
                + "}";
        AssignmentRequest dagReq = objectMapper.readValue(dagJson, AssignmentRequest.class);
        ResponseEntity<AssignmentResponse> dagResp = controller.assign(dagReq);
        assertEquals(HttpStatus.OK, dagResp.getStatusCode());
        assertNotNull(dagResp.getBody());
        assertEquals(2, dagResp.getBody().getAssignedTasks());

        // Test 3: RobustTA endpoint
        String robustJson = "{"
                + "\"algorithm\":\"" + RobustTAProvider.ALGO_NAME + "\","
                + "\"participants\":["
                + "  {\"id\":\"r1\",\"longitude\":0,\"latitude\":0,\"reliability\":0.7},"
                + "  {\"id\":\"r2\",\"longitude\":1,\"latitude\":0,\"reliability\":0.7}"
                + "],"
                + "\"tasks\":["
                + "  {\"id\":\"rt1\",\"longitude\":0,\"latitude\":0,\"radius\":20,\"minReliability\":0.9}"
                + "]"
                + "}";
        ResponseEntity<AssignmentResponse> robustResp = controller.assign(
                objectMapper.readValue(robustJson, AssignmentRequest.class)
        );
        assertEquals(HttpStatus.OK, robustResp.getStatusCode());
        assertEquals(2, robustResp.getBody().getAssignments().get(0).getParticipantIds().size());

        // Test 4: STCorrelatedMTA, TaskMe, and PrivacyTruthfulAuction (with PrivacyLocationConstraint)
        for (String algo : Arrays.asList(
                STCorrelatedMTAProvider.ALGO_NAME,
                TaskMeProvider.ALGO_NAME,
                PrivacyTruthfulAuctionProvider.ALGO_NAME)) {
            String payload = "{"
                    + "\"algorithm\":\"" + algo + "\","
                    + "\"participants\":["
                    + "  {\"id\":\"w1\",\"longitude\":1.0,\"latitude\":1.0,\"bidCost\":4.0,\"reliability\":0.9},"
                    + "  {\"id\":\"w2\",\"longitude\":2.0,\"latitude\":1.0,\"bidCost\":7.0,\"reliability\":0.85}"
                    + "],"
                    + "\"tasks\":["
                    + "  {\"id\":\"pt1\",\"longitude\":1.0,\"latitude\":1.0,\"radius\":20.0,"
                    + (PrivacyTruthfulAuctionProvider.ALGO_NAME.equals(algo) ? "\"privacyEpsilon\":2.0,\"privacySeed\":99," : "")
                    + "   \"maxBudget\":12.0}"
                    + "]"
                    + "}";
            ResponseEntity<AssignmentResponse> algoResp = controller.assign(
                    objectMapper.readValue(payload, AssignmentRequest.class)
            );
            assertEquals(HttpStatus.OK, algoResp.getStatusCode(), "REST /assign failed for " + algo);
            assertNotNull(algoResp.getBody());
            assertEquals(1, algoResp.getBody().getAssignedTasks(), "REST /assign left task unassigned for " + algo);
            assertTrue(algoResp.getBody().getPaperMetadata().hasPaperReference());
        }
    }

    @Test
    void testPostAuctionSettleEndpointExactAndPrivacyPerturbed() throws Exception {
        String settleJson = "{"
                + "\"taskId\":\"auction-task-1\","
                + "\"targetLongitude\":10.0,"
                + "\"targetLatitude\":10.0,"
                + "\"budgetLimit\":10.0,"
                + "\"maxWinners\":2,"
                + "\"bidders\":["
                + "  {\"id\":\"w1\",\"bid\":2.0,\"value\":1.0,\"longitude\":10.1,\"latitude\":10.0},"
                + "  {\"id\":\"w2\",\"bid\":3.0,\"value\":1.0,\"longitude\":10.2,\"latitude\":10.0},"
                + "  {\"id\":\"w3\",\"bid\":6.0,\"value\":1.0,\"longitude\":11.0,\"latitude\":10.0}"
                + "]"
                + "}";

        AuctionSettleRequest req = objectMapper.readValue(settleJson, AuctionSettleRequest.class);
        ResponseEntity<AuctionSettleResponse> resp = controller.settleAuction(req);
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        AuctionSettleResponse body = resp.getBody();
        assertNotNull(body);
        assertEquals("auction-task-1", body.getTaskId());
        assertEquals(PrivacyTruthfulAuctionProvider.ALGO_NAME, body.getAlgorithm());
        assertNotNull(body.getPaperMetadata());
        assertEquals(2023, body.getPaperMetadata().getYear());
        assertEquals(2, body.getWinnerCount());
        assertTrue(body.isIndividuallyRational());
        assertFalse(body.isPrivacyPerturbed());
        assertEquals(10.0, body.getTotalPayment(), 1e-9);

        String responseJson = objectMapper.writeValueAsString(body);
        assertTrue(responseJson.contains("\"individuallyRational\":true"));

        // Privacy-perturbed mode via REST DTO
        req.setLocationEpsilon(1.5);
        req.setBidEpsilon(2.0);
        req.setSeed(Long.valueOf(7L));
        ResponseEntity<AuctionSettleResponse> dpResp = controller.settleAuction(req);
        assertEquals(HttpStatus.OK, dpResp.getStatusCode());
        assertNotNull(dpResp.getBody());
        assertTrue(dpResp.getBody().isPrivacyPerturbed());
        assertTrue(dpResp.getBody().isIndividuallyRational());
    }

    @Test
    void testErrorHandlingForInvalidRequests() {
        AssignmentRequest unknownAlgo = new AssignmentRequest();
        unknownAlgo.setAlgorithm("NoSuchAlgorithm");
        unknownAlgo.setTasks(Collections.<AssignmentRequest.TaskDto>emptyList());

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> controller.assign(unknownAlgo));
        ResponseEntity<Map<String, String>> errResp = controller.handleIllegalArgument(ex);
        assertEquals(HttpStatus.BAD_REQUEST, errResp.getStatusCode());
        assertNotNull(errResp.getBody());
        assertTrue(errResp.getBody().get("error").contains("NoSuchAlgorithm"));

        assertThrows(IllegalArgumentException.class, () -> controller.assign(null));
        assertThrows(IllegalArgumentException.class, () -> controller.settleAuction(null));
    }
}
