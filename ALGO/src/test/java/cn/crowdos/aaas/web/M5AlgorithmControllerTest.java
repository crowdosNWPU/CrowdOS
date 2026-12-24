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
package cn.crowdos.aaas.web;

import cn.crowdos.aaas.algorithms.CCS_TAProvider;
import cn.crowdos.aaas.algorithms.HeteroCollabProvider;
import cn.crowdos.aaas.algorithms.ICrowdProvider;
import cn.crowdos.aaas.algorithms.StackelbergIncentiveProvider;
import cn.crowdos.aaas.registry.AlgorithmCatalog;
import cn.crowdos.kernel.Kernel;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;

import java.lang.reflect.Method;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

class M5AlgorithmControllerTest {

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
    void testStackelbergRouteDeclaredAndCatalogCountPreservesExactEightPaperAlgorithms() throws Exception {
        Method stackelbergMethod = AlgorithmController.class.getMethod(
                "settleStackelberg", StackelbergSettleRequest.class);
        PostMapping mapping = stackelbergMethod.getAnnotation(PostMapping.class);
        assertNotNull(mapping);
        assertArrayEquals(new String[]{"/auction/stackelberg"}, mapping.value());

        ResponseEntity<AlgorithmListResponse> allResp = controller.listAlgorithms(false);
        assertEquals(HttpStatus.OK, allResp.getStatusCode());
        AlgorithmListResponse body = allResp.getBody();
        assertNotNull(body);
        assertEquals(15, body.getTotalCount(), "Expected 5 built-in + 10 SPI algorithms");
        assertEquals(8, body.getPaperAlgorithmCount(), "Must preserve exact 8 verified paper algorithms");

        ResponseEntity<AlgorithmListResponse> papersOnlyResp = controller.listAlgorithms(true);
        assertEquals(HttpStatus.OK, papersOnlyResp.getStatusCode());
        assertNotNull(papersOnlyResp.getBody());
        assertEquals(8, papersOnlyResp.getBody().getAlgorithms().size());

        AlgorithmCatalog catalog = AlgorithmCatalog.fromKernel(Kernel.getKernel());
        AlgorithmCatalog.AlgorithmEntry stackelbergEntry = catalog.get(StackelbergIncentiveProvider.ALGO_NAME);
        AlgorithmCatalog.AlgorithmEntry heteroEntry = catalog.get(HeteroCollabProvider.ALGO_NAME);
        AlgorithmCatalog.AlgorithmEntry ccsTaEntry = catalog.get(CCS_TAProvider.ALGO_NAME);
        AlgorithmCatalog.AlgorithmEntry iCrowdEntry = catalog.get(ICrowdProvider.ALGO_NAME);
        assertNotNull(stackelbergEntry);
        assertNotNull(heteroEntry);
        assertNotNull(ccsTaEntry);
        assertNotNull(iCrowdEntry);
        assertFalse(stackelbergEntry.isBuiltIn());
        assertFalse(heteroEntry.isBuiltIn());
        assertFalse(ccsTaEntry.isBuiltIn());
        assertFalse(iCrowdEntry.isBuiltIn());
        assertFalse(stackelbergEntry.hasPaperReference());
        assertFalse(heteroEntry.hasPaperReference());
        assertTrue(ccsTaEntry.hasPaperReference());
        assertTrue(iCrowdEntry.hasPaperReference());
        assertEquals("ACM UbiComp", ccsTaEntry.getVenue());
        assertEquals(2015, ccsTaEntry.getYear());
        assertEquals("IEEE TMC", iCrowdEntry.getVenue());
        assertEquals(2016, iCrowdEntry.getYear());
        assertTrue(heteroEntry.getSupportedConstraints().contains("HeterogeneousNodeConstraint"));
        assertTrue(stackelbergEntry.getSupportedConstraints().contains("BudgetConstraint"));
        assertTrue(ccsTaEntry.getSupportedConstraints().contains("POIConstraint"));
        assertTrue(iCrowdEntry.getSupportedConstraints().contains("BudgetConstraint"));
    }

    @Test
    void testPostAssignWithHeteroCollabAndStackelbergIncentive() throws Exception {
        String heteroJson = "{"
                + "\"algorithm\":\"" + HeteroCollabProvider.ALGO_NAME + "\","
                + "\"participants\":["
                + "  {\"id\":\"uav-ok\",\"longitude\":10,\"latitude\":10,\"nodeType\":\"UAV\",\"batteryLevel\":90,\"bidCost\":5.0,\"reliability\":0.92},"
                + "  {\"id\":\"uav-dead\",\"longitude\":10,\"latitude\":10,\"nodeType\":\"UAV\",\"batteryLevel\":0,\"bidCost\":1.0,\"reliability\":1.0},"
                + "  {\"id\":\"veh-1\",\"longitude\":12,\"latitude\":10,\"nodeType\":\"VEHICLE\",\"batteryLevel\":95,\"bidCost\":6.0,\"reliability\":0.90},"
                + "  {\"id\":\"hum-1\",\"longitude\":10,\"latitude\":11,\"nodeType\":\"HUMAN\",\"batteryLevel\":85,\"bidCost\":2.0,\"reliability\":0.88}"
                + "],"
                + "\"tasks\":["
                + "  {\"id\":\"aerial-1\",\"longitude\":15,\"latitude\":10,\"radius\":60,\"allowedNodeTypes\":[\"UAV\"],\"minSpeed\":35.0},"
                + "  {\"id\":\"cargo-1\",\"longitude\":18,\"latitude\":10,\"radius\":60,\"minPayloadCapacity\":30.0}"
                + "]"
                + "}";

        AssignmentRequest heteroReq = objectMapper.readValue(heteroJson, AssignmentRequest.class);
        ResponseEntity<AssignmentResponse> heteroResp = controller.assign(heteroReq);
        assertEquals(HttpStatus.OK, heteroResp.getStatusCode());
        AssignmentResponse heteroBody = heteroResp.getBody();
        assertNotNull(heteroBody);
        assertEquals(HeteroCollabProvider.ALGO_NAME, heteroBody.getAlgorithm());
        assertFalse(heteroBody.getPaperMetadata().hasPaperReference());
        assertEquals(2, heteroBody.getAssignedTasks());
        assertEquals(Collections.singletonList("uav-ok"), heteroBody.getAssignments().get(0).getParticipantIds());
        assertEquals(Collections.singletonList("veh-1"), heteroBody.getAssignments().get(1).getParticipantIds());

        String stackelbergAssignJson = "{"
                + "\"algorithm\":\"" + StackelbergIncentiveProvider.ALGO_NAME + "\","
                + "\"participants\":["
                + "  {\"id\":\"w1\",\"longitude\":1,\"latitude\":1,\"bidCost\":3.0,\"reliability\":0.95,\"nodeType\":\"HUMAN\"},"
                + "  {\"id\":\"w2\",\"longitude\":2,\"latitude\":1,\"bidCost\":5.0,\"reliability\":0.90,\"nodeType\":\"UAV\"},"
                + "  {\"id\":\"w3\",\"longitude\":2,\"latitude\":2,\"bidCost\":20.0,\"reliability\":0.85,\"nodeType\":\"VEHICLE\"}"
                + "],"
                + "\"tasks\":["
                + "  {\"id\":\"st-1\",\"longitude\":1,\"latitude\":1,\"radius\":20,\"maxBudget\":12.0}"
                + "]"
                + "}";
        ResponseEntity<AssignmentResponse> stackResp = controller.assign(
                objectMapper.readValue(stackelbergAssignJson, AssignmentRequest.class));
        assertEquals(HttpStatus.OK, stackResp.getStatusCode());
        assertNotNull(stackResp.getBody());
        assertEquals(1, stackResp.getBody().getAssignedTasks());
        assertFalse(stackResp.getBody().getAssignments().get(0).getParticipantIds().contains("w3"));
    }

    @Test
    void testPostAuctionStackelbergEndpointModesAuditAndValidation() throws Exception {
        String stackelbergJson = "{"
                + "\"taskId\":\"stack-task-1\","
                + "\"mode\":\"STACKELBERG_POSTED_PRICE\","
                + "\"budgetLimit\":18.0,"
                + "\"maxWinners\":3,"
                + "\"includeAudit\":true,"
                + "\"bidders\":["
                + "  {\"id\":\"b1\",\"trueCost\":2.0,\"qualityValue\":1.0,\"reliability\":0.95},"
                + "  {\"id\":\"b2\",\"trueCost\":3.5,\"qualityValue\":1.2,\"reliability\":0.90},"
                + "  {\"id\":\"b3\",\"trueCost\":6.0,\"qualityValue\":1.0,\"reliability\":0.85},"
                + "  {\"id\":\"b4\",\"trueCost\":10.0,\"qualityValue\":1.0,\"reliability\":0.80}"
                + "]"
                + "}";

        StackelbergSettleRequest req = objectMapper.readValue(stackelbergJson, StackelbergSettleRequest.class);
        ResponseEntity<StackelbergSettleResponse> resp = controller.settleStackelberg(req);
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        StackelbergSettleResponse body = resp.getBody();
        assertNotNull(body);
        assertEquals("stack-task-1", body.getTaskId());
        assertEquals(StackelbergIncentiveProvider.ALGO_NAME, body.getAlgorithm());
        assertEquals("STACKELBERG_POSTED_PRICE", body.getMode());
        assertTrue(body.getWinnerCount() >= 2);
        assertTrue(body.isBudgetFeasible());
        assertTrue(body.getTotalPayment() <= 18.0 + 1e-9);
        assertEquals(1.0, body.getIrSatisfactionRate(), 1e-9);
        assertNotNull(body.getAudit());
        assertTrue(body.getAudit().isIncentiveCompatible());
        assertTrue(body.getAudit().getMaxTruthfulnessRegret() <= 1e-6);
        assertEquals(4, body.getAudit().getPerBidderAudits().size());

        String serialized = objectMapper.writeValueAsString(body);
        assertTrue(serialized.contains("\"incentiveCompatible\":true"));

        // First-price baseline via same endpoint reports non-IC audit
        req.setMode("FIRST_PRICE_BASELINE");
        ResponseEntity<StackelbergSettleResponse> fpResp = controller.settleStackelberg(req);
        assertEquals(HttpStatus.OK, fpResp.getStatusCode());
        assertNotNull(fpResp.getBody());
        assertNotNull(fpResp.getBody().getAudit());
        assertFalse(fpResp.getBody().getAudit().isIncentiveCompatible());
        assertTrue(fpResp.getBody().getAudit().getMaxTruthfulnessRegret() > 0.0);

        // Online dynamic budget with includeAudit = false
        req.setMode("ONLINE_DYNAMIC_BUDGET");
        req.setPacingMultiplier(0.7);
        req.setIncludeAudit(Boolean.FALSE);
        ResponseEntity<StackelbergSettleResponse> onlineResp = controller.settleStackelberg(req);
        assertEquals(HttpStatus.OK, onlineResp.getStatusCode());
        assertNotNull(onlineResp.getBody());
        assertNull(onlineResp.getBody().getAudit());
        assertTrue(onlineResp.getBody().getTotalPayment() <= 18.0 * 0.7 + 1e-9);

        // Validation errors
        assertThrows(IllegalArgumentException.class, () -> controller.settleStackelberg(null));

        StackelbergSettleRequest badMode = new StackelbergSettleRequest();
        badMode.setMode("INVALID_MODE");
        assertThrows(IllegalArgumentException.class, () -> controller.settleStackelberg(badMode));

        StackelbergSettleRequest missingCost = new StackelbergSettleRequest();
        StackelbergSettleRequest.BidderDto emptyBidder = new StackelbergSettleRequest.BidderDto();
        emptyBidder.setId("x1");
        missingCost.setBidders(Collections.singletonList(emptyBidder));
        assertThrows(IllegalArgumentException.class, () -> controller.settleStackelberg(missingCost));
    }
}
