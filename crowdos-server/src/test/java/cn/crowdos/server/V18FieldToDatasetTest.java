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
package cn.crowdos.server;

import cn.crowdos.kernel.Kernel;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Full-stack Spring Boot HTTP + H2 Schema v8 integration test suite for CrowdOS v1.8.0
 * Field-to-Dataset capabilities:
 * <ol>
 *   <li>2D normalized bounding-box annotations &amp; YOLO/COCO/HuggingFace/GeoPackage AI dataset ZIP exports;</li>
 *   <li>Two-stage QA dual-review workflow ({@code requireSecondReview});</li>
 *   <li>Worker appeal workflow ({@code REJECT -> PENDING -> UPHOLD/DENY}) &amp; 3-role RBAC enforcement;</li>
 *   <li>Auditable payout batch freezing (zero double-payout), UTF-8 BOM CSV, {@code mark-paid},
 *       OpenAPI v1.8.0 spec, and full H2 Schema v8 shutdown &amp; reboot recovery.</li>
 * </ol>
 */
class V18FieldToDatasetTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final byte[] SAMPLE_PNG_BYTES = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII="
    );
    private static final byte[] SYNTHETIC_JPEG_BYTES = new byte[]{
            (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01, 0x02, 0x03, (byte) 0xFF, (byte) 0xD9
    };

    private final HttpClient http = HttpClient.newHttpClient();
    private ConfigurableApplicationContext activeContext;

    @BeforeEach
    void setUp() {
        Kernel.shutdown();
    }

    @AfterEach
    void tearDown() {
        closeContext();
        Kernel.shutdown();
    }

    @Test
    void test01AnnotationsAndMultiFormatAiDatasetExports(@TempDir Path tempDir) throws Exception {
        int port = bootServer(tempDir, false);
        String base = "http://127.0.0.1:" + port;

        // 1. Register worker & create GEO task with annotation palette
        assertEquals(201, send("POST", base + "/api/v1/participants", null,
                "{\"id\":\"w-ann\",\"name\":\"AnnotWorker\",\"x\":50,\"y\":50,\"skills\":[\"camera\"]}").statusCode());

        HttpResponse<String> taskResp = send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"Road Defect Survey\",\"latitude\":34.2594,\"longitude\":108.9470,"
                        + "\"verificationMode\":\"MANUAL_REVIEW\","
                        + "\"annotationLabels\":[\"Crack\",\"Pothole\",\"Sign\"]}");
        assertEquals(201, taskResp.statusCode());
        JsonNode taskJson = JSON.readTree(taskResp.body());
        String taskId = taskJson.path("id").asText();
        assertEquals(3, taskJson.path("annotationLabels").size());

        // 2. Upload photo 1 (explicit 800x600 dimensions) and photo 2 (unknown dimensions -> 1000x1000 fallback)
        String media1 = JSON.readTree(send("POST", base + "/api/v1/media/upload", null,
                "{\"participantId\":\"w-ann\",\"taskId\":\"" + taskId + "\",\"fileName\":\"road1.png\","
                        + "\"contentType\":\"image/png\",\"width\":800,\"height\":600,"
                        + "\"dataBase64\":\"" + Base64.getEncoder().encodeToString(SAMPLE_PNG_BYTES) + "\"}").body())
                .path("id").asText();
        String media2 = JSON.readTree(send("POST", base + "/api/v1/media/upload", null,
                "{\"participantId\":\"w-ann\",\"taskId\":\"" + taskId + "\",\"fileName\":\"road2.jpg\","
                        + "\"contentType\":\"image/jpeg\","
                        + "\"dataBase64\":\"" + Base64.getEncoder().encodeToString(SYNTHETIC_JPEG_BYTES) + "\"}").body())
                .path("id").asText();

        // 3. Submit both and approve both
        String sub1Id = JSON.readTree(send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-ann\",\"mediaId\":\"" + media1 + "\",\"categoryValue\":\"Crack\","
                        + "\"submittedLat\":34.25945,\"submittedLng\":108.94705}").body())
                .path("submission").path("submissionId").asText();
        String sub2Id = JSON.readTree(send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-ann\",\"mediaId\":\"" + media2 + "\",\"categoryValue\":\"Sign\","
                        + "\"submittedLat\":34.25950,\"submittedLng\":108.94710}").body())
                .path("submission").path("submissionId").asText();

        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1Id + "/review", null,
                "{\"decision\":\"APPROVE\",\"reviewer\":\"qa-1\"}").statusCode());
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskId + "/submissions/" + sub2Id + "/review", null,
                "{\"decision\":\"APPROVE\",\"reviewer\":\"qa-1\"}").statusCode());

        // 4. Reject invalid annotations (blank label / non-positive width -> HTTP 400)
        assertEquals(400, send("PUT", base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1Id + "/annotations", null,
                "{\"annotations\":[{\"label\":\"   \",\"x\":0.1,\"y\":0.1,\"width\":0.2,\"height\":0.2}]}").statusCode());
        assertEquals(400, send("PUT", base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1Id + "/annotations", null,
                "{\"annotations\":[{\"label\":\"Crack\",\"x\":0.1,\"y\":0.1,\"width\":0.0,\"height\":0.2}]}").statusCode());

        // 5. Save 2 normalized 2D bounding boxes onto submission 1
        String annBody = "{"
                + "\"reviewer\":\"annotator-alpha\","
                + "\"annotations\":["
                + "  {\"label\":\"Crack\",\"x\":0.1,\"y\":0.2,\"width\":0.4,\"height\":0.5,\"confidence\":0.95},"
                + "  {\"label\":\"Pothole\",\"x\":0.5,\"y\":0.4,\"width\":0.3,\"height\":0.2}"
                + "]}";
        HttpResponse<String> annResp = send(
                "PUT",
                base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1Id + "/annotations",
                null,
                annBody
        );
        assertEquals(200, annResp.statusCode());
        JsonNode annSub = JSON.readTree(annResp.body());
        assertEquals(2, annSub.path("annotations").size());
        assertTrue(annSub.path("annotations").get(0).path("id").asText().startsWith("BOX-"));
        assertEquals("Crack", annSub.path("annotations").get(0).path("label").asText());
        assertEquals("annotator-alpha", annSub.path("annotations").get(0).path("annotatedBy").asText());
        assertTrue(annSub.path("annotations").get(0).path("annotatedAt").asLong() > 0L);

        // Verify unsupported format returns 400
        assertEquals(400, sendBytes("GET",
                base + "/api/v1/campaigns/current/export/dataset.zip?format=UNSUPPORTED").statusCode());

        // 6. STANDARD format remains 100% backwards-compatible
        HttpResponse<byte[]> stdResp = sendBytes(
                "GET", base + "/api/v1/campaigns/current/export/dataset.zip?format=STANDARD&onlyApproved=true"
        );
        assertEquals(200, stdResp.statusCode());
        Map<String, byte[]> stdZip = unzipToMap(stdResp.body());
        assertTrue(stdZip.containsKey("README.txt"));
        assertTrue(stdZip.containsKey("manifest.jsonl"));
        assertTrue(stdZip.containsKey("submissions.csv"));
        assertTrue(stdZip.containsKey("points.geojson"));

        // 7. YOLO format: data.yaml, classes.txt, images/*, labels/*.txt with exact 6-decimal normalized center coords
        HttpResponse<byte[]> yoloResp = sendBytes(
                "GET", base + "/api/v1/campaigns/current/export/dataset.zip?format=YOLO&onlyApproved=true"
        );
        assertEquals(200, yoloResp.statusCode());
        Map<String, byte[]> yoloZip = unzipToMap(yoloResp.body());
        assertTrue(yoloZip.containsKey("data.yaml"));
        assertTrue(yoloZip.containsKey("classes.txt"));
        assertTrue(yoloZip.containsKey("README.txt"));

        String classesTxt = new String(yoloZip.get("classes.txt"), StandardCharsets.UTF_8);
        assertEquals("Crack\nPothole\nSign\n", classesTxt);

        String dataYaml = new String(yoloZip.get("data.yaml"), StandardCharsets.UTF_8);
        assertTrue(dataYaml.contains("path: ."));
        assertTrue(dataYaml.contains("train: images"));
        assertTrue(dataYaml.contains("val: images"));
        assertTrue(dataYaml.contains("0: Crack"));
        assertTrue(dataYaml.contains("1: Pothole"));
        assertTrue(dataYaml.contains("2: Sign"));

        String label1Key = findEntryContaining(yoloZip, "labels/", sub1Id);
        String label2Key = findEntryContaining(yoloZip, "labels/", sub2Id);
        assertNotNull(label1Key);
        assertNotNull(label2Key);
        String label1Txt = new String(yoloZip.get(label1Key), StandardCharsets.UTF_8).trim();
        assertEquals(
                "0 0.300000 0.450000 0.400000 0.500000\n1 0.650000 0.500000 0.300000 0.200000",
                label1Txt
        );
        String label2Txt = new String(yoloZip.get(label2Key), StandardCharsets.UTF_8).trim();
        assertEquals("2 0.500000 0.500000 1.000000 1.000000", label2Txt);

        // 8. COCO format: annotations/instances.json with pixel bbox & categories
        HttpResponse<byte[]> cocoResp = sendBytes(
                "GET", base + "/api/v1/campaigns/current/export/dataset.zip?format=COCO&onlyApproved=true"
        );
        assertEquals(200, cocoResp.statusCode());
        Map<String, byte[]> cocoZip = unzipToMap(cocoResp.body());
        assertTrue(cocoZip.containsKey("annotations/instances.json"));
        assertTrue(cocoZip.containsKey("README.txt"));
        JsonNode cocoJson = JSON.readTree(cocoZip.get("annotations/instances.json"));
        assertEquals("1.8.3", cocoJson.path("info").path("version").asText());
        assertEquals(3, cocoJson.path("categories").size());
        assertEquals("Crack", cocoJson.path("categories").get(0).path("name").asText());
        assertEquals(2, cocoJson.path("images").size());
        assertEquals(800, cocoJson.path("images").get(0).path("width").asInt());
        assertEquals(600, cocoJson.path("images").get(0).path("height").asInt());
        assertEquals(1000, cocoJson.path("images").get(1).path("width").asInt());
        assertEquals(1000, cocoJson.path("images").get(1).path("height").asInt());

        JsonNode firstCocoAnn = cocoJson.path("annotations").get(0);
        assertEquals(1, firstCocoAnn.path("category_id").asInt());
        assertEquals(80.0, firstCocoAnn.path("bbox").get(0).asDouble(), 1e-6);
        assertEquals(120.0, firstCocoAnn.path("bbox").get(1).asDouble(), 1e-6);
        assertEquals(320.0, firstCocoAnn.path("bbox").get(2).asDouble(), 1e-6);
        assertEquals(300.0, firstCocoAnn.path("bbox").get(3).asDouble(), 1e-6);
        assertEquals(96000.0, firstCocoAnn.path("area").asDouble(), 1e-6);
        assertEquals(0, firstCocoAnn.path("iscrowd").asInt());

        // 9. HUGGINGFACE format: train/metadata.jsonl + train/* + README.md
        HttpResponse<byte[]> hfResp = sendBytes(
                "GET", base + "/api/v1/campaigns/current/export/dataset.zip?format=HUGGINGFACE&onlyApproved=true"
        );
        assertEquals(200, hfResp.statusCode());
        Map<String, byte[]> hfZip = unzipToMap(hfResp.body());
        assertTrue(hfZip.containsKey("train/metadata.jsonl"));
        assertTrue(hfZip.containsKey("README.md"));
        String readmeMd = new String(hfZip.get("README.md"), StandardCharsets.UTF_8);
        assertTrue(readmeMd.startsWith("---\n"));
        assertTrue(readmeMd.contains("load_dataset(\"imagefolder\""));

        String[] hfLines = new String(hfZip.get("train/metadata.jsonl"), StandardCharsets.UTF_8).trim().split("\n");
        assertEquals(2, hfLines.length);
        JsonNode hfRow0 = JSON.readTree(hfLines[0]);
        assertEquals(taskId, hfRow0.path("task_id").asText());
        assertEquals(sub1Id, hfRow0.path("submission_id").asText());
        assertEquals("Crack", hfRow0.path("label").asText());
        assertEquals(2, hfRow0.path("objects").path("bbox").size());
        assertEquals("Pothole", hfRow0.path("objects").path("category").get(1).asText());
        assertTrue(hfZip.containsKey("train/" + hfRow0.path("file_name").asText()));

        // 10. GEOPACKAGE format: RFC 7946 crowdos_field_points.geojson + images/* + metadata.json + README.txt
        HttpResponse<byte[]> gpkgResp = sendBytes(
                "GET", base + "/api/v1/campaigns/current/export/dataset.zip?format=GEOPACKAGE&onlyApproved=true"
        );
        assertEquals(200, gpkgResp.statusCode());
        Map<String, byte[]> gpkgZip = unzipToMap(gpkgResp.body());
        assertTrue(gpkgZip.containsKey("crowdos_field_points.geojson"));
        assertTrue(gpkgZip.containsKey("metadata.json"));
        assertTrue(gpkgZip.containsKey("README.txt"));
        JsonNode geoJson = JSON.readTree(gpkgZip.get("crowdos_field_points.geojson"));
        assertEquals("FeatureCollection", geoJson.path("type").asText());
        assertEquals(2, geoJson.path("features").size());
        JsonNode feat0 = geoJson.path("features").get(0);
        assertEquals("Point", feat0.path("geometry").path("type").asText());
        assertEquals(108.94705, feat0.path("geometry").path("coordinates").get(0).asDouble(), 1e-5);
        assertEquals(34.25945, feat0.path("geometry").path("coordinates").get(1).asDouble(), 1e-5);
        assertEquals(2, feat0.path("properties").path("annotations").size());
        assertEquals("APPROVED", feat0.path("properties").path("review_status").asText());
        assertEquals(1, feat0.path("properties").path("media_files").size());

        // Verify SUBMISSION_ANNOTATED SSE event was published
        JsonNode recentEvents = JSON.readTree(send("GET", base + "/api/v1/system/snapshot", null, null).body())
                .path("recentEvents");
        boolean sawAnnotated = false;
        for (JsonNode ev : recentEvents) {
            if ("SUBMISSION_ANNOTATED".equals(ev.path("type").asText())) {
                sawAnnotated = true;
                break;
            }
        }
        assertTrue(sawAnnotated, "Expected SUBMISSION_ANNOTATED SSE event");
    }

    @Test
    void test02TwoStageDualReviewWorkflow(@TempDir Path tempDir) throws Exception {
        int port = bootServer(tempDir, false);
        String base = "http://127.0.0.1:" + port;

        assertEquals(201, send("POST", base + "/api/v1/participants", null,
                "{\"id\":\"w-dual\",\"name\":\"DualWorker\",\"x\":50,\"y\":50}").statusCode());

        // Create task with requireSecondReview=true
        HttpResponse<String> taskResp = send("POST", base + "/api/v1/tasks", null,
                "{\"title\":\"High Precision Audit\",\"x\":50,\"y\":50,\"rewardPool\":120.0,"
                        + "\"verificationMode\":\"MANUAL_REVIEW\",\"requireSecondReview\":true}");
        assertEquals(201, taskResp.statusCode());
        JsonNode taskJson = JSON.readTree(taskResp.body());
        String taskId = taskJson.path("id").asText();
        assertTrue(taskJson.path("requireSecondReview").asBoolean());

        // Submit 3 entries: A & B will pass both stages (promoting TRAINEE -> VERIFIED), C rejected at stage 2
        String subA = JSON.readTree(send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-dual\",\"numericValue\":21.5}").body())
                .path("submission").path("submissionId").asText();
        String subB = JSON.readTree(send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-dual\",\"numericValue\":22.0}").body())
                .path("submission").path("submissionId").asText();
        String subC = JSON.readTree(send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-dual\",\"numericValue\":99.9}").body())
                .path("submission").path("submissionId").asText();

        // Stage 1 APPROVE on subA -> PENDING_SECOND_REVIEW (no credibility / approval stats granted yet!)
        HttpResponse<String> stage1Resp = send(
                "POST",
                base + "/api/v1/tasks/" + taskId + "/submissions/" + subA + "/review",
                null,
                "{\"decision\":\"APPROVE\",\"reviewer\":\"qa-first\",\"credibilityDelta\":5,\"reason\":\"First check ok\"}"
        );
        assertEquals(200, stage1Resp.statusCode());
        assertEquals("FIRST_APPROVE", JSON.readTree(stage1Resp.body()).path("decision").asText());

        JsonNode subAAfterStage1 = findSubmissionNode(base, taskId, subA);
        assertEquals("PENDING_SECOND_REVIEW", subAAfterStage1.path("reviewStatus").asText());
        assertEquals("qa-first", subAAfterStage1.path("firstReviewedBy").asText());
        assertTrue(subAAfterStage1.path("firstReviewedAt").asLong() > 0L);

        JsonNode workerAfterStage1 = JSON.readTree(send("GET", base + "/api/v1/participants/w-dual", null, null).body());
        assertEquals(60, workerAfterStage1.path("credibility").asInt());
        assertEquals("TRAINEE", workerAfterStage1.path("workerTier").asText());
        JsonNode profilesAfterStage1 = JSON.readTree(send("GET", base + "/api/v1/worker-profiles", null, null).body());
        assertEquals(0, profilesAfterStage1.get(0).path("totalApprovedSubmissions").asInt());

        // Payout batch MUST reject while only PENDING_SECOND_REVIEW exists
        assertEquals(400, send("POST", base + "/api/v1/payout-batches", null, "{}").statusCode());

        // Stage 2 APPROVE on subA -> APPROVED + credibility + worker profile credited
        HttpResponse<String> stage2Resp = send(
                "POST",
                base + "/api/v1/tasks/" + taskId + "/submissions/" + subA + "/review",
                null,
                "{\"decision\":\"APPROVE\",\"reviewer\":\"qa-second\",\"credibilityDelta\":5,\"reason\":\"Second check ok\"}"
        );
        assertEquals(200, stage2Resp.statusCode());
        assertEquals("APPROVE", JSON.readTree(stage2Resp.body()).path("decision").asText());

        JsonNode subAAfterStage2 = findSubmissionNode(base, taskId, subA);
        assertEquals("APPROVED", subAAfterStage2.path("reviewStatus").asText());
        assertEquals("qa-first", subAAfterStage2.path("firstReviewedBy").asText());
        assertEquals("qa-second", subAAfterStage2.path("reviewedBy").asText());

        JsonNode workerAfterStage2 = JSON.readTree(send("GET", base + "/api/v1/participants/w-dual", null, null).body());
        assertEquals(65, workerAfterStage2.path("credibility").asInt());

        // Approve subB through both stages -> 2 approved submissions promotes TRAINEE -> VERIFIED
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskId + "/submissions/" + subB + "/review", null,
                "{\"decision\":\"APPROVE\",\"reviewer\":\"qa-first\"}").statusCode());
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskId + "/submissions/" + subB + "/review", null,
                "{\"decision\":\"APPROVE\",\"reviewer\":\"qa-second\"}").statusCode());

        JsonNode workerPromoted = JSON.readTree(send("GET", base + "/api/v1/participants/w-dual", null, null).body());
        assertEquals("VERIFIED", workerPromoted.path("workerTier").asText());
        JsonNode profilesPromoted = JSON.readTree(send("GET", base + "/api/v1/worker-profiles", null, null).body());
        assertEquals(2, profilesPromoted.get(0).path("totalApprovedSubmissions").asInt());

        // Stage 1 approve on subC then Stage 2 REJECT -> immediately REJECTED
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskId + "/submissions/" + subC + "/review", null,
                "{\"decision\":\"APPROVE\",\"reviewer\":\"qa-first\"}").statusCode());
        assertEquals("PENDING_SECOND_REVIEW", findSubmissionNode(base, taskId, subC).path("reviewStatus").asText());
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskId + "/submissions/" + subC + "/review", null,
                "{\"decision\":\"REJECT\",\"reviewer\":\"qa-second\",\"reason\":\"Outlier reading\"}").statusCode());
        assertEquals("REJECTED", findSubmissionNode(base, taskId, subC).path("reviewStatus").asText());
    }

    @Test
    void test03WorkerAppealFlowAndRbacEnforcement(@TempDir Path tempDir) throws Exception {
        int port = bootServer(tempDir, true);
        String base = "http://127.0.0.1:" + port;

        // 1. Bootstrap ADMIN, create REVIEWER, register WORKER
        String adminToken = JSON.readTree(send("POST", base + "/api/v1/auth/bootstrap", null,
                "{\"username\":\"admin\",\"password\":\"AdminPass123\",\"displayName\":\"Platform Admin\"}").body())
                .path("token").asText();
        Map<String, String> adminHeaders = bearer(adminToken);

        assertEquals(201, send("POST", base + "/api/v1/auth/users", adminHeaders,
                "{\"username\":\"rev01\",\"password\":\"Reviewer123\",\"displayName\":\"QA Lead\",\"role\":\"REVIEWER\"}")
                .statusCode());
        String reviewerToken = JSON.readTree(send("POST", base + "/api/v1/auth/login", null,
                "{\"username\":\"rev01\",\"password\":\"Reviewer123\"}").body()).path("token").asText();
        Map<String, String> reviewerHeaders = bearer(reviewerToken);

        JsonNode workerReg = JSON.readTree(send("POST", base + "/api/v1/auth/register-worker", null,
                "{\"username\":\"field01\",\"password\":\"WorkerPass1\",\"displayName\":\"Field Worker 1\"}").body());
        Map<String, String> workerHeaders = bearer(workerReg.path("token").asText());
        String workerPid = workerReg.path("user").path("boundParticipantId").asText();
        assertNotNull(workerPid);

        // 2. ADMIN creates task; WORKER submits 2 submissions; REVIEWER rejects both (credibility 60 -> 55 -> 50)
        String taskId = JSON.readTree(send("POST", base + "/api/v1/tasks", adminHeaders,
                "{\"title\":\"Appeal QA Task\",\"x\":50,\"y\":50,\"verificationMode\":\"MANUAL_REVIEW\"}").body())
                .path("id").asText();

        String sub1 = JSON.readTree(send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", workerHeaders,
                "{\"participantId\":\"" + workerPid + "\",\"categoryValue\":\"Crack\"}").body())
                .path("submission").path("submissionId").asText();
        String sub2 = JSON.readTree(send("POST", base + "/api/v1/tasks/" + taskId + "/submissions", workerHeaders,
                "{\"participantId\":\"" + workerPid + "\",\"categoryValue\":\"Blurry\"}").body())
                .path("submission").path("submissionId").asText();

        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1 + "/review",
                reviewerHeaders, "{\"decision\":\"REJECT\",\"reason\":\"Suspected blur\"}").statusCode());
        assertEquals(200, send("POST", base + "/api/v1/tasks/" + taskId + "/submissions/" + sub2 + "/review",
                reviewerHeaders, "{\"decision\":\"REJECT\",\"reason\":\"Out of frame\"}").statusCode());

        JsonNode workerAfterReject = JSON.readTree(
                send("GET", base + "/api/v1/participants/" + workerPid, adminHeaders, null).body()
        );
        assertEquals(50, workerAfterReject.path("credibility").asInt());

        // 3. RBAC enforcement checks for v1.8 endpoints
        // WORKER cannot annotate, resolve appeals, or create/list payout batches
        assertEquals(403, send("PUT", base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1 + "/annotations",
                workerHeaders, "{\"annotations\":[{\"label\":\"Crack\",\"x\":0.1,\"y\":0.1,\"width\":0.2,\"height\":0.2}]}")
                .statusCode());
        assertEquals(403, send("POST", base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1 + "/appeal/resolve",
                workerHeaders, "{\"decision\":\"UPHOLD\"}").statusCode());
        assertEquals(403, send("POST", base + "/api/v1/payout-batches", workerHeaders, "{}").statusCode());
        assertEquals(403, send("GET", base + "/api/v1/payout-batches", workerHeaders, null).statusCode());

        // REVIEWER CAN annotate, but CANNOT create/access payout batches
        assertEquals(200, send("PUT", base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1 + "/annotations",
                reviewerHeaders, "{\"annotations\":[{\"label\":\"Crack\",\"x\":0.1,\"y\":0.1,\"width\":0.2,\"height\":0.2}]}")
                .statusCode());
        assertEquals(403, send("POST", base + "/api/v1/payout-batches", reviewerHeaders, "{}").statusCode());
        assertEquals(403, send("GET", base + "/api/v1/payout-batches", reviewerHeaders, null).statusCode());

        // 4. WORKER submits appeal on sub1 -> PENDING; duplicate appeal -> 400!
        HttpResponse<String> appealResp = send(
                "POST",
                base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1 + "/appeal",
                workerHeaders,
                "{\"participantId\":\"" + workerPid + "\",\"reason\":\"High-res photo clearly shows road crack\"}"
        );
        assertEquals(200, appealResp.statusCode());
        JsonNode appealedSub = JSON.readTree(appealResp.body());
        assertEquals("PENDING", appealedSub.path("appealStatus").asText());
        assertEquals("High-res photo clearly shows road crack", appealedSub.path("appealReason").asText());
        assertTrue(appealedSub.path("appealedAt").asLong() > 0L);

        // Duplicate appeal returns HTTP 400
        assertEquals(400, send(
                "POST",
                base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1 + "/appeal",
                workerHeaders,
                "{\"participantId\":\"" + workerPid + "\",\"reason\":\"Duplicate appeal\"}"
        ).statusCode());

        // 5. ADMIN upholds sub1 appeal -> flips to APPROVED & restores credibility (+10 -> 60)!
        HttpResponse<String> upholdResp = send(
                "POST",
                base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1 + "/appeal/resolve",
                adminHeaders,
                "{\"decision\":\"UPHOLD\",\"note\":\"Confirmed valid evidence\",\"restoreCredibility\":true}"
        );
        assertEquals(200, upholdResp.statusCode());
        JsonNode upheldSub = JSON.readTree(upholdResp.body());
        assertEquals("UPHELD", upheldSub.path("appealStatus").asText());
        assertEquals("APPROVED", upheldSub.path("reviewStatus").asText());
        assertEquals("Confirmed valid evidence", upheldSub.path("appealResolutionNote").asText());
        assertTrue(upheldSub.path("appealResolvedAt").asLong() > 0L);

        JsonNode workerAfterUphold = JSON.readTree(
                send("GET", base + "/api/v1/participants/" + workerPid, adminHeaders, null).body()
        );
        assertEquals(60, workerAfterUphold.path("credibility").asInt());

        // Re-appealing an UPHELD submission returns 400
        assertEquals(400, send(
                "POST",
                base + "/api/v1/tasks/" + taskId + "/submissions/" + sub1 + "/appeal",
                workerHeaders,
                "{\"participantId\":\"" + workerPid + "\",\"reason\":\"Already upheld\"}"
        ).statusCode());

        // 6. WORKER appeals sub2 & REVIEWER denies it -> DENIED, remains REJECTED
        assertEquals(200, send(
                "POST",
                base + "/api/v1/tasks/" + taskId + "/submissions/" + sub2 + "/appeal",
                workerHeaders,
                "{\"participantId\":\"" + workerPid + "\",\"reason\":\"Please reconsider\"}"
        ).statusCode());
        HttpResponse<String> denyResp = send(
                "POST",
                base + "/api/v1/tasks/" + taskId + "/submissions/" + sub2 + "/appeal/resolve",
                reviewerHeaders,
                "{\"decision\":\"DENY\",\"note\":\"Target truly missing\"}"
        );
        assertEquals(200, denyResp.statusCode());
        JsonNode deniedSub = JSON.readTree(denyResp.body());
        assertEquals("DENIED", deniedSub.path("appealStatus").asText());
        assertEquals("REJECTED", deniedSub.path("reviewStatus").asText());

        // Verify SUBMISSION_APPEALED and APPEAL_RESOLVED SSE events
        JsonNode recentEvents = JSON.readTree(
                send("GET", base + "/api/v1/system/snapshot", adminHeaders, null).body()
        ).path("recentEvents");
        boolean sawAppealed = false;
        boolean sawResolved = false;
        for (JsonNode ev : recentEvents) {
            String type = ev.path("type").asText();
            if ("SUBMISSION_APPEALED".equals(type)) {
                sawAppealed = true;
            } else if ("APPEAL_RESOLVED".equals(type)) {
                sawResolved = true;
            }
        }
        assertTrue(sawAppealed, "Expected SUBMISSION_APPEALED SSE event");
        assertTrue(sawResolved, "Expected APPEAL_RESOLVED SSE event");
    }

    @Test
    void test04PayoutBatchFreezeZeroDoublePayoutCsvAndH2SchemaV8Recovery(@TempDir Path tempDir) throws Exception {
        int port1 = bootServer(tempDir, false);
        String base1 = "http://127.0.0.1:" + port1;

        // 1. Verify OpenAPI v1.8.0 documents all new endpoints & dataset export formats
        JsonNode openApi = JSON.readTree(send("GET", base1 + "/api/v1/openapi.json", null, null).body());
        assertEquals("1.8.3", openApi.path("info").path("version").asText());
        assertTrue(openApi.path("paths").has("/api/v1/tasks/{taskId}/submissions/{submissionId}/annotations"));
        assertTrue(openApi.path("paths").has("/api/v1/tasks/{taskId}/submissions/{submissionId}/appeal"));
        assertTrue(openApi.path("paths").has("/api/v1/tasks/{taskId}/submissions/{submissionId}/appeal/resolve"));
        assertTrue(openApi.path("paths").has("/api/v1/payout-batches"));
        assertTrue(openApi.path("paths").has("/api/v1/payout-batches/{batchId}"));
        assertTrue(openApi.path("paths").has("/api/v1/payout-batches/{batchId}/mark-paid"));
        assertTrue(openApi.path("paths").has("/api/v1/payout-batches/{batchId}/export.csv"));
        String datasetZipOpenApi = openApi.path("paths")
                .path("/api/v1/campaigns/{campaignId}/export/dataset.zip").toString();
        assertTrue(datasetZipOpenApi.contains("YOLO") && datasetZipOpenApi.contains("GEOPACKAGE"));

        // 2. Register 2 workers & create a task (rewardPool=100.0)
        assertEquals(201, send("POST", base1 + "/api/v1/participants", null,
                "{\"id\":\"w-pay-1\",\"name\":\"Alice Pay\",\"x\":50,\"y\":50}").statusCode());
        assertEquals(201, send("POST", base1 + "/api/v1/participants", null,
                "{\"id\":\"w-pay-2\",\"name\":\"Bob Pay\",\"x\":50,\"y\":50}").statusCode());

        String taskId = JSON.readTree(send("POST", base1 + "/api/v1/tasks", null,
                "{\"title\":\"Payout Eligible Task\",\"x\":50,\"y\":50,\"rewardPool\":100.0,"
                        + "\"verificationMode\":\"MANUAL_REVIEW\"}").body()).path("id").asText();

        String sub1 = JSON.readTree(send("POST", base1 + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-pay-1\",\"numericValue\":10.0}").body())
                .path("submission").path("submissionId").asText();
        String sub2 = JSON.readTree(send("POST", base1 + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-pay-2\",\"numericValue\":10.5}").body())
                .path("submission").path("submissionId").asText();
        // 3rd submission stays PENDING_REVIEW and must NOT be paid
        assertEquals(201, send("POST", base1 + "/api/v1/tasks/" + taskId + "/submissions", null,
                "{\"participantId\":\"w-pay-1\",\"numericValue\":11.0}").statusCode());

        assertEquals(200, send("POST", base1 + "/api/v1/tasks/" + taskId + "/submissions/" + sub1 + "/review", null,
                "{\"decision\":\"APPROVE\"}").statusCode());
        assertEquals(200, send("POST", base1 + "/api/v1/tasks/" + taskId + "/submissions/" + sub2 + "/review", null,
                "{\"decision\":\"APPROVE\"}").statusCode());

        // 3. Freeze payout batch -> LOCKED, 2 workers, 2 submissions, 100.0 total (50.0 each)
        HttpResponse<String> batchResp = send("POST", base1 + "/api/v1/payout-batches", null,
                "{\"title\":\"March Field Settlement\",\"notes\":\"Verified batch\",\"createdBy\":\"ops-admin\"}");
        assertEquals(201, batchResp.statusCode());
        JsonNode batchJson = JSON.readTree(batchResp.body());
        String batchId = batchJson.path("batchId").asText();
        assertTrue(batchId.startsWith("PAY-"));
        assertEquals("LOCKED", batchJson.path("status").asText());
        assertEquals("ws-default", batchJson.path("workspaceId").asText());
        assertEquals(2, batchJson.path("workerCount").asInt());
        assertEquals(2, batchJson.path("submissionCount").asInt());
        assertEquals(100.0, batchJson.path("totalAmount").asDouble(), 1e-6);
        assertEquals(50.0, batchJson.path("items").get(0).path("totalReward").asDouble(), 1e-6);
        assertEquals(50.0, batchJson.path("items").get(1).path("totalReward").asDouble(), 1e-6);

        // Verify submissions were stamped with payoutBatchId
        assertEquals(batchId, findSubmissionNode(base1, taskId, sub1).path("payoutBatchId").asText());
        assertEquals(batchId, findSubmissionNode(base1, taskId, sub2).path("payoutBatchId").asText());

        // 4. Second freeze call MUST return HTTP 400 (ZERO double-payout!)
        HttpResponse<String> secondFreeze = send("POST", base1 + "/api/v1/payout-batches", null, "{}");
        assertEquals(400, secondFreeze.statusCode());
        assertTrue(secondFreeze.body().contains("当前工作空间没有可冻结的未结算已通过提交"));

        // 5. Export UTF-8 BOM CSV via both /export.csv and /payout.csv alias
        HttpResponse<byte[]> csvResp = sendBytes("GET", base1 + "/api/v1/payout-batches/" + batchId + "/export.csv");
        assertEquals(200, csvResp.statusCode());
        String csvText = new String(csvResp.body(), StandardCharsets.UTF_8);
        assertTrue(csvText.startsWith("\uFEFF"), "Payout batch CSV must start with UTF-8 BOM");
        assertTrue(csvText.contains(
                "batch_id,status,participant_id,display_name,worker_tier,approved_submissions,task_ids,total_reward_cny,created_at,paid_at"
        ));
        assertTrue(csvText.contains("Alice Pay"));
        assertTrue(csvText.contains("Bob Pay"));
        assertTrue(csvText.contains("50.00"));
        assertEquals(200, sendBytes("GET", base1 + "/api/v1/payout-batches/" + batchId + "/payout.csv").statusCode());

        // 6. Mark batch PAID -> LOCKED -> PAID
        HttpResponse<String> paidResp = send("POST", base1 + "/api/v1/payout-batches/" + batchId + "/mark-paid", null,
                "{\"paidBy\":\"finance-lead\",\"notes\":\"Bank transfer #9981\"}");
        assertEquals(200, paidResp.statusCode());
        JsonNode paidJson = JSON.readTree(paidResp.body());
        assertEquals("PAID", paidJson.path("status").asText());
        assertEquals("finance-lead", paidJson.path("paidBy").asText());
        assertTrue(paidJson.path("paidAt").asLong() > 0L);

        // Verify SSE events PAYOUT_BATCH_CREATED & PAYOUT_BATCH_PAID
        JsonNode events = JSON.readTree(send("GET", base1 + "/api/v1/system/snapshot", null, null).body())
                .path("recentEvents");
        boolean sawCreated = false;
        boolean sawPaid = false;
        for (JsonNode ev : events) {
            if ("PAYOUT_BATCH_CREATED".equals(ev.path("type").asText())) {
                sawCreated = true;
            }
            if ("PAYOUT_BATCH_PAID".equals(ev.path("type").asText())) {
                sawPaid = true;
            }
        }
        assertTrue(sawCreated, "Expected PAYOUT_BATCH_CREATED SSE event");
        assertTrue(sawPaid, "Expected PAYOUT_BATCH_PAID SSE event");

        // Missing batch returns 404
        assertEquals(404, send("GET", base1 + "/api/v1/payout-batches/PAY-MISSING", null, null).statusCode());

        // 7. Full H2 Schema v8 shutdown & reboot recovery
        closeContext();
        Kernel.shutdown();

        int port2 = bootServer(tempDir, false);
        String base2 = "http://127.0.0.1:" + port2;

        HttpResponse<String> listAfterReboot = send("GET", base2 + "/api/v1/payout-batches", null, null);
        assertEquals(200, listAfterReboot.statusCode());
        JsonNode batchesAfterReboot = JSON.readTree(listAfterReboot.body());
        assertEquals(1, batchesAfterReboot.size());
        assertEquals(batchId, batchesAfterReboot.get(0).path("batchId").asText());
        assertEquals("PAID", batchesAfterReboot.get(0).path("status").asText());
        assertEquals("finance-lead", batchesAfterReboot.get(0).path("paidBy").asText());
        assertEquals(2, batchesAfterReboot.get(0).path("items").size());

        // payoutBatchId survived on live submissions -> double-payout STILL blocked after reboot!
        assertEquals(batchId, findSubmissionNode(base2, taskId, sub1).path("payoutBatchId").asText());
        assertEquals(400, send("POST", base2 + "/api/v1/payout-batches", null, "{}").statusCode());
    }

    private JsonNode findSubmissionNode(String base, String taskId, String subId) throws Exception {
        JsonNode task = JSON.readTree(send("GET", base + "/api/v1/tasks/" + taskId, null, null).body());
        for (JsonNode s : task.path("submissions")) {
            if (subId.equals(s.path("submissionId").asText())) {
                return s;
            }
        }
        throw new AssertionError("Submission " + subId + " not found on task " + taskId);
    }

    private static String findEntryContaining(Map<String, byte[]> zip, String prefix, String token) {
        for (String key : zip.keySet()) {
            if (key.startsWith(prefix) && key.contains(token)) {
                return key;
            }
        }
        return null;
    }

    private static Map<String, byte[]> unzipToMap(byte[] zipBytes) throws Exception {
        Map<String, byte[]> map = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String name = entry.getName();
                assertFalse(name.contains(".."), "ZIP entry must not contain path traversal: " + name);
                assertFalse(name.startsWith("/"), "ZIP entry must not start with /: " + name);
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = zis.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                }
                map.put(name, bos.toByteArray());
                zis.closeEntry();
            }
        }
        return map;
    }

    private int bootServer(Path storageDir, boolean authEnabled) {
        SpringApplication app = new SpringApplication(CrowdOSServerApplication.class);
        app.setBannerMode(Banner.Mode.OFF);
        List<String> args = new ArrayList<>();
        args.add("--server.port=0");
        args.add("--server.address=127.0.0.1");
        args.add("--spring.jmx.enabled=false");
        args.add("--crowdos.storage-type=H2");
        args.add("--crowdos.storage-dir=" + storageDir.toAbsolutePath().toString());
        args.add("--crowdos.server.memo-file=" + storageDir.resolve("memo.json").toAbsolutePath().toString());
        args.add("--crowdos.auth.enabled=" + authEnabled);
        args.add("--crowdos.auth.passcode=TEST-PASS-V18");
        args.add("--crowdos.auth.jwt-secret=crowdos-v18-test-jwt-secret-key-2026");
        this.activeContext = app.run(args.toArray(new String[0]));
        return ((ServletWebServerApplicationContext) activeContext).getWebServer().getPort();
    }

    private void closeContext() {
        if (activeContext != null) {
            try {
                activeContext.close();
            } finally {
                activeContext = null;
            }
        }
    }

    private Map<String, String> bearer(String token) {
        return Collections.singletonMap("Authorization", "Bearer " + token);
    }

    private HttpResponse<String> send(
            String method, String url, Map<String, String> headers, String jsonBody) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder().uri(URI.create(url));
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                b.header(e.getKey(), e.getValue());
            }
        }
        if (jsonBody != null) {
            b.header("Content-Type", "application/json; charset=UTF-8");
            b.method(method, HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private HttpResponse<byte[]> sendBytes(String method, String url) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofByteArray());
    }
}
