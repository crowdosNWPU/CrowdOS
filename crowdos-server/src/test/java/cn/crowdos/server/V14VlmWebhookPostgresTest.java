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

import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.kernel.CrowdKernel;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.config.CrowdOSDatabaseProperties;
import cn.crowdos.server.config.CrowdOSVlmProperties;
import cn.crowdos.server.model.BatchReviewModels;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.MediaUploadRequest;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmissionReviewRecord;
import cn.crowdos.server.model.SubmissionReviewRequest;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.model.VlmReviewModels;
import cn.crowdos.server.model.WebhookModels;
import cn.crowdos.server.service.FieldDeploymentServiceImpl;
import cn.crowdos.server.service.H2RuntimeDatabase;
import cn.crowdos.server.service.LiveCrowdServiceImpl;
import cn.crowdos.server.service.RuntimeStateStore;
import cn.crowdos.server.service.SseEventHubImpl;
import cn.crowdos.server.service.VlmVisualReviewService;
import cn.crowdos.server.service.WebhookService;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.starter.CrowdOSProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests for CrowdOS v1.4.0 backend features:
 * VLM visual pre-review (remote OpenAI Vision API + deterministic forensics fallback),
 * multi-channel Webhooks (Generic HMAC-SHA256 / Feishu / DingTalk / WeCom),
 * batch review, reference photo &amp; watermark task fields, and PostgreSQL JDBC dialect.
 */
class V14VlmWebhookPostgresTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @BeforeEach
    void resetBefore() {
        Kernel.shutdown();
    }

    @AfterEach
    void resetAfter() {
        Kernel.shutdown();
    }

    @Test
    void heuristicVlmPreReviewScoresCleanAndFlaggedSubmissionsAndPersists(@TempDir Path tempDir) {
        CrowdOSProperties props = new CrowdOSProperties();
        props.setStorageType(CrowdOSProperties.StorageType.H2);
        props.setStorageDir(tempDir.toString());

        RuntimeStateStore store = new RuntimeStateStore(props);
        SseEventHubImpl sse = new SseEventHubImpl();
        WebhookService webhookService = new WebhookService(store, MAPPER);
        VlmVisualReviewService vlm = new VlmVisualReviewService(new CrowdOSVlmProperties(), store, sse, webhookService, MAPPER);
        FieldDeploymentServiceImpl field = new FieldDeploymentServiceImpl(null, store, sse, null, null);

        CrowdKernel kernel = Kernel.getKernel();
        LiveCrowdServiceImpl live = new LiveCrowdServiceImpl(
                kernel, null, new QualityEvaluatorRegistry(), null,
                new SensorPipelineService(), new BenchmarkRunner(), new DatasetRegistry(),
                sse, store, props, field
        );
        live.setVlmVisualReviewService(vlm);
        live.setWebhookService(webhookService);

        try {
            // Upload reference photo & create task with reference photo + watermark requirement
            byte[] refBytes = createLargeSampleJpeg(6400);
            MediaItemView refMedia = uploadPhoto(field, "ADMIN", "REF_SAMPLE", "ref.jpg", refBytes, 800, 600);

            CreateTaskRequest taskReq = new CreateTaskRequest();
            taskReq.setTitle("NWPU Gate Sign Check");
            taskReq.setDescription("Capture front view of the campus gate sign");
            taskReq.setLatitude(34.0320);
            taskReq.setLongitude(108.7650);
            taskReq.setGeofenceMeters(200.0);
            taskReq.setTaskType("PHOTO");
            taskReq.setVerificationMode("MANUAL_REVIEW");
            taskReq.setReferenceMediaId(refMedia.getId());
            taskReq.setRequireWatermark(true);
            LiveTaskView task = live.createTask(taskReq);

            assertEquals(refMedia.getId(), task.getReferenceMediaId());
            assertEquals("/api/v1/media/" + refMedia.getId(), task.getReferenceImageUrl());
            assertTrue(task.isRequireWatermark());

            // Register worker inside geofence
            RegisterParticipantRequest reg = new RegisterParticipantRequest();
            reg.setName("FieldTester");
            reg.setLatitude(34.0321);
            reg.setLongitude(108.7651);
            LiveParticipantView worker = live.registerParticipant(reg);

            // Submit clean photo -> heuristic VLM auto pre-review runs and recommends APPROVE
            byte[] goodPhoto = createLargeSampleJpeg(8192);
            MediaItemView m1 = uploadPhoto(field, worker.getId(), task.getId(), "gate_clean.jpg", goodPhoto, 1280, 960);
            SubmitDataRequest sub1 = new SubmitDataRequest();
            sub1.setParticipantId(worker.getId());
            sub1.setMediaId(m1.getId());
            sub1.setSubmittedLat(Double.valueOf(34.0321));
            sub1.setSubmittedLng(Double.valueOf(108.7651));
            sub1.setPayload("Clear daylight photo");
            SubmissionAckResponse ack1 = live.submitData(task.getId(), sub1);

            assertNotNull(ack1.getSubmission().getAiReviewStatus());
            assertEquals(VlmVisualReviewService.STATUS_RECOMMEND_APPROVE, ack1.getSubmission().getAiReviewStatus());
            assertTrue(ack1.getSubmission().getAiReviewScore() >= 70.0);

            // Submit duplicate photo out of geofence -> heuristic VLM flags RECOMMEND_REJECT
            MediaItemView m2 = uploadPhoto(field, worker.getId(), task.getId(), "gate_dup.jpg", goodPhoto, 1280, 960);
            SubmitDataRequest sub2 = new SubmitDataRequest();
            sub2.setParticipantId(worker.getId());
            sub2.setMediaId(m2.getId());
            sub2.setSubmittedLat(Double.valueOf(34.0500));
            sub2.setSubmittedLng(Double.valueOf(108.8000));
            SubmissionAckResponse ack2 = live.submitData(task.getId(), sub2);

            assertEquals(VlmVisualReviewService.STATUS_RECOMMEND_REJECT, ack2.getSubmission().getAiReviewStatus());
            assertTrue(ack2.getSubmission().getAiReviewScore() < 45.0);

            // Batch approve first submission + verify persisted AI review columns in H2
            BatchReviewModels.BatchReviewItem item1 = new BatchReviewModels.BatchReviewItem();
            item1.setTaskId(task.getId());
            item1.setSubmissionId(ack1.getSubmission().getSubmissionId());
            BatchReviewModels.BatchReviewItem missing = new BatchReviewModels.BatchReviewItem();
            missing.setTaskId(task.getId());
            missing.setSubmissionId("SUB-NONEXISTENT");

            BatchReviewModels.BatchReviewRequest batchReq = new BatchReviewModels.BatchReviewRequest();
            batchReq.setDecision("APPROVE");
            batchReq.setReviewer("QA-Lead");
            batchReq.setItems(Arrays.asList(item1, missing));

            BatchReviewModels.BatchReviewResponse batchRes = live.batchReviewSubmissions(batchReq);
            assertEquals(2, batchRes.getRequested());
            assertEquals(1, batchRes.getSucceeded());
            assertEquals(1, batchRes.getFailed());
            SubmissionReviewRecord persistedRec = batchRes.getRecords().get(0);
            assertEquals(VlmVisualReviewService.STATUS_RECOMMEND_APPROVE, persistedRec.getAiReviewStatus());
            assertNotNull(persistedRec.getAiReviewScore());

            List<SubmissionReviewRecord> dbReviews = store.listSubmissionReviews(null, task.getId());
            assertEquals(1, dbReviews.size());
            assertEquals(VlmVisualReviewService.STATUS_RECOMMEND_APPROVE, dbReviews.get(0).getAiReviewStatus());
        } finally {
            webhookService.shutdown();
        }
    }

    @Test
    void remoteOpenAiCompatibleVlmVisionCallParsesVerdictAndDoesNotLeakApiKey(@TempDir Path tempDir) throws Exception {
        AtomicReference<String> capturedAuth = new AtomicReference<>();
        AtomicReference<String> capturedBody = new AtomicReference<>();

        HttpServer mockVlm = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockVlm.createContext("/v1/chat/completions", exchange -> {
            capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            capturedBody.set(new String(reqBytes, StandardCharsets.UTF_8));
            String reply = "{\"choices\":[{\"message\":{\"content\":"
                    + "\"{\\\"status\\\":\\\"RECOMMEND_APPROVE\\\",\\\"score\\\":94,"
                    + "\\\"summary\\\":\\\"画面清晰且与路标任务一致\\\",\\\"issues\\\":[]}\"}}]}";
            byte[] out = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, out.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(out);
            }
        });
        mockVlm.start();

        CrowdOSProperties props = new CrowdOSProperties();
        props.setStorageType(CrowdOSProperties.StorageType.H2);
        props.setStorageDir(tempDir.toString());
        RuntimeStateStore store = new RuntimeStateStore(props);
        SseEventHubImpl sse = new SseEventHubImpl();
        WebhookService webhookService = new WebhookService(store, MAPPER);

        try {
            VlmVisualReviewService vlm = new VlmVisualReviewService(new CrowdOSVlmProperties(), store, sse, webhookService, MAPPER);
            VlmReviewModels.VlmConfigUpdateRequest upd = new VlmReviewModels.VlmConfigUpdateRequest();
            upd.setEnabled(true);
            upd.setAutoReviewOnSubmit(false);
            upd.setBaseUrl("http://127.0.0.1:" + mockVlm.getAddress().getPort() + "/v1");
            upd.setModel("qwen2.5-vl-7b-instruct");
            upd.setApiKey("sk-test-secret-key-123");
            VlmReviewModels.VlmConfigView cfg = vlm.updateConfig(upd);
            assertEquals("REMOTE_VLM", cfg.getMode());
            assertTrue(cfg.isHasApiKey());

            // Verify API key is NOT stored in H2 vlm_config
            VlmReviewModels.VlmConfigView loaded = store.loadVlmConfig().orElseThrow();
            assertEquals("qwen2.5-vl-7b-instruct", loaded.getModel());
            assertFalse(loaded.isHasApiKey());

            FieldDeploymentServiceImpl field = new FieldDeploymentServiceImpl(null, store, sse, null, null);
            LiveCrowdServiceImpl live = new LiveCrowdServiceImpl(
                    Kernel.getKernel(), null, new QualityEvaluatorRegistry(), null,
                    new SensorPipelineService(), new BenchmarkRunner(), new DatasetRegistry(),
                    sse, store, props, field
            );
            live.setVlmVisualReviewService(vlm);

            CreateTaskRequest tReq = new CreateTaskRequest();
            tReq.setTitle("Inspect Traffic Light");
            tReq.setTaskType("PHOTO");
            tReq.setVerificationMode("MANUAL_REVIEW");
            tReq.setLatitude(34.0320);
            tReq.setLongitude(108.7650);
            LiveTaskView task = live.createTask(tReq);

            RegisterParticipantRequest rReq = new RegisterParticipantRequest();
            rReq.setName("VlmWorker");
            rReq.setLatitude(34.0320);
            rReq.setLongitude(108.7650);
            LiveParticipantView worker = live.registerParticipant(rReq);

            MediaItemView img = uploadPhoto(field, worker.getId(), task.getId(), "light.jpg", createLargeSampleJpeg(7000), 640, 480);
            SubmitDataRequest sReq = new SubmitDataRequest();
            sReq.setParticipantId(worker.getId());
            sReq.setMediaId(img.getId());
            sReq.setSubmittedLat(Double.valueOf(34.0320));
            sReq.setSubmittedLng(Double.valueOf(108.7650));
            SubmissionAckResponse ack = live.submitData(task.getId(), sReq);
            assertNull(ack.getSubmission().getAiReviewStatus()); // autoReviewOnSubmit was false

            VlmReviewModels.AiReviewResult aiRes = live.runAiPreReview(task.getId(), ack.getSubmission().getSubmissionId());
            assertTrue(aiRes.isUsedRemoteVlm());
            assertEquals("qwen2.5-vl-7b-instruct", aiRes.getModelUsed());
            assertEquals(VlmVisualReviewService.STATUS_RECOMMEND_APPROVE, aiRes.getAiReviewStatus());
            assertEquals(94.0, aiRes.getAiReviewScore(), 0.01);
            assertEquals("Bearer sk-test-secret-key-123", capturedAuth.get());
            assertTrue(capturedBody.get().contains("data:image/jpeg;base64,"));
        } finally {
            webhookService.shutdown();
            mockVlm.stop(0);
        }
    }

    @Test
    void webhookServiceSignsGenericPayloadsAndFormatsFeishuDingtalkWecom(@TempDir Path tempDir) throws Exception {
        List<String> receivedBodies = new CopyOnWriteArrayList<>();
        AtomicReference<String> receivedSig = new AtomicReference<>();
        AtomicReference<String> receivedEventHeader = new AtomicReference<>();

        HttpServer mockHook = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockHook.createContext("/hook", exchange -> {
            byte[] reqBytes = exchange.getRequestBody().readAllBytes();
            receivedBodies.add(new String(reqBytes, StandardCharsets.UTF_8));
            receivedSig.set(exchange.getRequestHeaders().getFirst("X-CrowdOS-Signature"));
            receivedEventHeader.set(exchange.getRequestHeaders().getFirst("X-CrowdOS-Event"));
            byte[] resp = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(resp);
            }
        });
        mockHook.start();

        CrowdOSProperties props = new CrowdOSProperties();
        props.setStorageType(CrowdOSProperties.StorageType.H2);
        props.setStorageDir(tempDir.toString());
        RuntimeStateStore store = new RuntimeStateStore(props);
        WebhookService webhookService = new WebhookService(store, MAPPER);

        try {
            WebhookModels.WebhookUpsertRequest req = new WebhookModels.WebhookUpsertRequest();
            req.setName("Local Test Receiver");
            req.setUrl("http://127.0.0.1:" + mockHook.getAddress().getPort() + "/hook");
            req.setChannelType("GENERIC");
            req.setSecret("my-signing-secret");
            req.setEvents(Collections.singletonList("REVIEW_APPROVED"));

            WebhookModels.WebhookView created = webhookService.createWebhook(req);
            assertTrue(created.isHasSecret());
            assertEquals("GENERIC", created.getChannelType());

            WebhookModels.WebhookDeliveryRecord testDelivery = webhookService.testWebhook(created.getId());
            assertTrue(testDelivery.isSuccess());
            assertEquals(200, testDelivery.getHttpStatus());
            assertEquals("WEBHOOK_TEST", receivedEventHeader.get());
            assertNotNull(receivedSig.get());
            assertTrue(receivedSig.get().startsWith("sha256="));

            // Verify HMAC-SHA256 matches raw delivered payload
            String rawBody = receivedBodies.get(0);
            String expectedSig = "sha256=" + WebhookService.hmacSha256Hex(
                    "my-signing-secret", rawBody.getBytes(StandardCharsets.UTF_8));
            assertEquals(expectedSig, receivedSig.get());

            // Verify Feishu / DingTalk / WeCom channel payload formatting
            WebhookModels.WebhookRecord feishu = new WebhookModels.WebhookRecord();
            feishu.setChannelType("FEISHU");
            feishu.setSecret("feishu-sec");
            Map<String, Object> feishuBody = webhookService.buildChannelPayload(
                    feishu, "TASK_SETTLED", "Task settled", Collections.singletonMap("taskId", "T-1"), 1700000000000L);
            assertEquals("text", feishuBody.get("msg_type"));
            assertNotNull(feishuBody.get("sign"));

            WebhookModels.WebhookRecord ding = new WebhookModels.WebhookRecord();
            ding.setChannelType("DINGTALK");
            Map<String, Object> dingBody = webhookService.buildChannelPayload(
                    ding, "TASK_SETTLED", "Task settled", Collections.singletonMap("taskId", "T-1"), 1700000000000L);
            assertEquals("markdown", dingBody.get("msgtype"));

            WebhookModels.WebhookRecord wecom = new WebhookModels.WebhookRecord();
            wecom.setChannelType("WECOM");
            Map<String, Object> wecomBody = webhookService.buildChannelPayload(
                    wecom, "TASK_SETTLED", "Task settled", Collections.singletonMap("taskId", "T-1"), 1700000000000L);
            assertEquals("markdown", wecomBody.get("msgtype"));

            List<WebhookModels.WebhookDeliveryRecord> deliveries = webhookService.listDeliveries(created.getId(), 10);
            assertEquals(1, deliveries.size());
            assertTrue(webhookService.deleteWebhook(created.getId()));
            assertEquals(0, webhookService.listWebhooks().size());
        } finally {
            webhookService.shutdown();
            mockHook.stop(0);
        }
    }

    @Test
    void postgresDialectSchemaV5InitializesAndRoundTripsViaH2PostgresMode(@TempDir Path tempDir) {
        String pgEmulatedUrl = "jdbc:h2:file:" + tempDir.resolve("crowdos-pg-emu").toString().replace('\\', '/')
                + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;AUTO_SERVER=FALSE";

        CrowdOSProperties props = new CrowdOSProperties();
        props.setStorageType(CrowdOSProperties.StorageType.POSTGRES);
        props.setStorageDir(tempDir.toString());

        CrowdOSDatabaseProperties dbProps = new CrowdOSDatabaseProperties();
        dbProps.setUrl(pgEmulatedUrl);
        dbProps.setUsername("sa");
        dbProps.setPassword("");

        RuntimeStateStore pgStore = new RuntimeStateStore(props, dbProps);
        assertTrue(pgStore.isPostgresMode());
        assertTrue(pgStore.isDatabaseMode());
        assertFalse(pgStore.isH2Mode());
        assertEquals("POSTGRES", pgStore.getDatabaseDialect());

        // Round-trip webhook, VLM config, review with AI columns, and runtime snapshot
        WebhookModels.WebhookRecord wh = new WebhookModels.WebhookRecord();
        wh.setId("wh-pg-1");
        wh.setName("PG Webhook");
        wh.setUrl("https://example.org/hook");
        wh.setChannelType("FEISHU");
        wh.setEvents(Arrays.asList("TASK_DISPATCHED", "TASK_SETTLED"));
        wh.setEnabled(true);
        pgStore.saveWebhook(wh);
        assertEquals(1, pgStore.listWebhooks().size());
        assertEquals("PG Webhook", pgStore.findWebhook("wh-pg-1").orElseThrow().getName());

        VlmReviewModels.VlmConfigView vlmCfg = new VlmReviewModels.VlmConfigView();
        vlmCfg.setEnabled(true);
        vlmCfg.setAutoReviewOnSubmit(true);
        vlmCfg.setBaseUrl("http://localhost:8000/v1");
        vlmCfg.setModel("Qwen2.5-VL-7B");
        vlmCfg.setMinPassScore(75.0);
        vlmCfg.setPromptTemplate("Review prompt");
        pgStore.saveVlmConfig(vlmCfg);
        VlmReviewModels.VlmConfigView loadedCfg = pgStore.loadVlmConfig().orElseThrow();
        assertEquals("Qwen2.5-VL-7B", loadedCfg.getModel());
        assertEquals(75.0, loadedCfg.getMinPassScore(), 0.001);

        SubmissionReviewRecord rev = new SubmissionReviewRecord();
        rev.setReviewId("REV-PG-1");
        rev.setCampaignId("CAMP-1");
        rev.setTaskId("T-1");
        rev.setSubmissionId("SUB-1");
        rev.setParticipantId("W-1");
        rev.setDecision("APPROVE");
        rev.setAiReviewStatus(VlmVisualReviewService.STATUS_RECOMMEND_APPROVE);
        rev.setAiReviewScore(88.5);
        rev.setAiReviewSummary("Clear street photo");
        rev.setReviewedAt(System.currentTimeMillis());
        pgStore.saveSubmissionReview(rev);

        List<SubmissionReviewRecord> reviews = pgStore.listSubmissionReviews("CAMP-1", "T-1");
        assertEquals(1, reviews.size());
        assertEquals(88.5, reviews.get(0).getAiReviewScore(), 0.001);
        assertEquals(H2RuntimeDatabase.CURRENT_SCHEMA_VERSION, 5);
    }

    private static MediaItemView uploadPhoto(
            FieldDeploymentServiceImpl field,
            String participantId,
            String taskId,
            String fileName,
            byte[] bytes,
            int width,
            int height) {
        MediaUploadRequest req = new MediaUploadRequest();
        req.setParticipantId(participantId);
        req.setTaskId(taskId);
        req.setFileName(fileName);
        req.setContentType("image/jpeg");
        req.setDataBase64(Base64.getEncoder().encodeToString(bytes));
        req.setWidth(Integer.valueOf(width));
        req.setHeight(Integer.valueOf(height));
        return field.uploadMedia(req);
    }

    private static byte[] createLargeSampleJpeg(int size) {
        byte[] bytes = new byte[Math.max(size, 1024)];
        bytes[0] = (byte) 0xFF;
        bytes[1] = (byte) 0xD8;
        bytes[2] = (byte) 0xFF;
        bytes[3] = (byte) 0xE0;
        for (int i = 4; i < bytes.length - 2; i++) {
            bytes[i] = (byte) ((i * 31 + 17) & 0x7F);
        }
        bytes[bytes.length - 2] = (byte) 0xFF;
        bytes[bytes.length - 1] = (byte) 0xD9;
        return bytes;
    }
}
