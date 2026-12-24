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

import cn.crowdos.dataservice.feedback.QualityFeedbackService;
import cn.crowdos.dataservice.quality.QualityEvaluatorRegistry;
import cn.crowdos.dataservice.sensor.SensorPipelineService;
import cn.crowdos.kernel.Kernel;
import cn.crowdos.server.model.BulkImportModels;
import cn.crowdos.server.model.FormFieldSpec;
import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.MediaUploadRequest;
import cn.crowdos.server.model.RegisterParticipantRequest;
import cn.crowdos.server.model.SettleTaskRequest;
import cn.crowdos.server.model.SubmissionAckResponse;
import cn.crowdos.server.model.SubmissionReviewRequest;
import cn.crowdos.server.model.SubmitDataRequest;
import cn.crowdos.server.service.BulkTaskImportService;
import cn.crowdos.server.service.DeliverableExportService;
import cn.crowdos.server.service.FieldDeploymentServiceImpl;
import cn.crowdos.server.service.FormTemplateService;
import cn.crowdos.server.service.LiveCrowdServiceImpl;
import cn.crowdos.server.service.RuntimeStateStore;
import cn.crowdos.server.service.SseEventHubImpl;
import cn.crowdos.simsys.benchmark.BenchmarkRunner;
import cn.crowdos.simsys.dataset.DatasetRegistry;
import cn.crowdos.starter.CrowdOSProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Integration tests covering FormTemplate CRUD/seeding, CSV &amp; GeoJSON bulk import
 * (with dry-run error highlighting), and streaming Dataset ZIP + Payout CSV deliverable export.
 */
class V13FormAndBulkIoTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void formTemplatesSeedThreeBuiltinsAndSupportCloneCreateUpdateDeleteWithH2Persistence(@TempDir Path tempDir) {
        RuntimeStateStore store1 = new RuntimeStateStore(tempDir, CrowdOSProperties.StorageType.H2);
        FormTemplateService svc1 = new FormTemplateService(store1);

        List<FormTemplate> initial = svc1.listTemplates();
        assertEquals(3, initial.size());
        assertTrue(initial.stream().allMatch(FormTemplate::isBuiltin));
        assertTrue(svc1.findTemplate(FormTemplateService.TPL_AI_DATASET).isPresent());
        assertTrue(svc1.findTemplate(FormTemplateService.TPL_FACILITY_INSPECTION).isPresent());
        assertTrue(svc1.findTemplate(FormTemplateService.TPL_POI_AUDIT).isPresent());

        // Built-in templates cannot be deleted or overwritten directly
        assertThrows(IllegalArgumentException.class, () -> svc1.deleteTemplate(FormTemplateService.TPL_AI_DATASET));

        // Clone built-in template, customize it, and verify H2 reload
        FormTemplate cloned = svc1.cloneTemplate(FormTemplateService.TPL_FACILITY_INSPECTION, "市政路灯专项巡检");
        assertFalse(cloned.isBuiltin());
        assertEquals("市政路灯专项巡检", cloned.getName());

        FormFieldSpec custom = new FormFieldSpec();
        custom.setId("pole_code");
        custom.setLabel("灯杆编号");
        custom.setType("TEXT");
        custom.setRequired(true);
        List<FormFieldSpec> fields = cloned.getFields();
        fields.add(custom);
        cloned.setFields(fields);
        FormTemplate updated = svc1.updateTemplate(cloned.getId(), cloned);
        assertEquals(fields.size(), updated.getFields().size());

        // Reopen H2 store
        RuntimeStateStore store2 = new RuntimeStateStore(tempDir, CrowdOSProperties.StorageType.H2);
        FormTemplateService svc2 = new FormTemplateService(store2);
        assertEquals(4, svc2.listTemplates().size());
        assertEquals("市政路灯专项巡检", svc2.getTemplate(cloned.getId()).getName());

        assertTrue(svc2.deleteTemplate(cloned.getId()));
        assertEquals(3, svc2.listTemplates().size());
    }

    @Test
    void bulkCsvGeoJsonImportAndDatasetZipPayoutCsvExportEndToEnd(@TempDir Path tempDir) throws Exception {
        RuntimeStateStore store = new RuntimeStateStore(tempDir, CrowdOSProperties.StorageType.H2);
        SseEventHubImpl hub = new SseEventHubImpl();
        FieldDeploymentServiceImpl field = new FieldDeploymentServiceImpl(null, store, hub, null, null);
        Kernel.shutdown();
        LiveCrowdServiceImpl live = new LiveCrowdServiceImpl(
                Kernel.getKernel(), null, new QualityEvaluatorRegistry(), null,
                new SensorPipelineService(), new BenchmarkRunner(), new DatasetRegistry(),
                hub, store, null, field
        );

        BulkTaskImportService importer = new BulkTaskImportService(live);
        DeliverableExportService exporter = new DeliverableExportService(live, store);

        // 1. Dry-run CSV with BOM, Chinese headers, and 1 invalid latitude row
        String csv = "\uFEFF名称,纬度,经度,围栏米数,奖励,份数,模板,技能,说明\n"
                + "钟楼南广场实景,34.2594,108.9470,120,30,1,tpl_ai_dataset,\"photo,gps\",拍摄正面全景\n"
                + "异常经纬度行,999.0,108.9470,100,10,1,tpl_poi_audit,photo,应当被校验拦截\n";
        BulkImportModels.BulkImportRequest dryReq = new BulkImportModels.BulkImportRequest();
        dryReq.setContent(csv);
        dryReq.setDryRun(true);
        BulkImportModels.BulkImportResponse dryResp = importer.importCsv(dryReq);
        assertTrue(dryResp.isDryRun());
        assertEquals(2, dryResp.getTotalRows());
        assertEquals(1, dryResp.getValidRows());
        assertEquals(1, dryResp.getErrorRows());
        assertEquals(0, dryResp.getCreatedCount());
        assertTrue(live.listTasks().isEmpty());

        // Commit CSV import
        dryReq.setDryRun(false);
        BulkImportModels.BulkImportResponse commitCsv = importer.importCsv(dryReq);
        assertEquals(1, commitCsv.getCreatedCount());
        LiveTaskView importedTask = commitCsv.getCreatedTasks().get(0);
        assertEquals("钟楼南广场实景", importedTask.getTitle());
        assertEquals("GEO", importedTask.getCoordinateMode());
        assertEquals(34.2594, importedTask.getLatitude().doubleValue(), 1e-4);

        // 2. Import sample GeoJSON template
        BulkImportModels.BulkImportRequest geoReq = new BulkImportModels.BulkImportRequest();
        geoReq.setContent(importer.sampleGeoJsonTemplate());
        geoReq.setDryRun(false);
        BulkImportModels.BulkImportResponse geoResp = importer.importGeoJson(geoReq);
        assertEquals(2, geoResp.getCreatedCount());
        assertEquals(3, live.listTasks().size());

        // 3. Register human worker, upload 2 photos, submit dynamic form answers, approve & settle
        RegisterParticipantRequest wReq = new RegisterParticipantRequest();
        wReq.setName("外业小王");
        wReq.setSkills(Arrays.asList("photo", "gps"));
        LiveParticipantView worker = live.registerParticipant(wReq);

        byte[] photoA = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x01, 0x02, 0x03, (byte) 0xFF, (byte) 0xD9};
        byte[] photoB = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x04, 0x05, 0x06, (byte) 0xFF, (byte) 0xD9};
        MediaItemView mA = uploadSample(field, worker.getId(), importedTask.getId(), "a.jpg", photoA);
        MediaItemView mB = uploadSample(field, worker.getId(), importedTask.getId(), "b.jpg", photoB);

        Map<String, Object> answers = new LinkedHashMap<>();
        answers.put("lighting", "晴天自然光");
        answers.put("scene_tags", Arrays.asList("画面清晰无遮挡", "包含文字标牌"));
        answers.put("notes", "北侧角度清晰");

        SubmitDataRequest subReq = new SubmitDataRequest();
        subReq.setParticipantId(worker.getId());
        subReq.setMediaIds(Arrays.asList(mA.getId(), mB.getId()));
        subReq.setFormAnswers(answers);
        subReq.setSubmittedLat(Double.valueOf(34.25945));
        subReq.setSubmittedLng(Double.valueOf(108.94702));
        SubmissionAckResponse ack = live.submitData(importedTask.getId(), subReq);
        assertNotNull(ack.getSubmission().getSubmissionId());
        assertEquals(2, ack.getSubmission().getMediaIds().size());

        // Approve and settle task so payout CSV has non-zero payout
        SubmissionReviewRequest rev = new SubmissionReviewRequest();
        rev.setDecision("APPROVE");
        rev.setReviewer("qa_lead");
        rev.setReason("构图清晰合规");
        live.reviewSubmission(importedTask.getId(), ack.getSubmission().getSubmissionId(), rev);
        live.settleTask(importedTask.getId(), new SettleTaskRequest(Boolean.TRUE, "验收结单"));

        // 4. Export Dataset ZIP and thoroughly validate all 5 artifact layers inside
        byte[] zipBytes = exporter.exportDatasetZip("current", true);
        Map<String, byte[]> entries = unzipToMap(zipBytes);
        assertTrue(entries.containsKey("README.txt"));
        assertTrue(entries.containsKey("manifest.jsonl"));
        assertTrue(entries.containsKey("submissions.csv"));
        assertTrue(entries.containsKey("points.geojson"));

        String manifestText = new String(entries.get("manifest.jsonl"), StandardCharsets.UTF_8).trim();
        String[] lines = manifestText.split("\n");
        assertEquals(1, lines.length);
        JsonNode lineNode = JSON.readTree(lines[0]);
        assertEquals(importedTask.getId(), lineNode.path("task_id").asText());
        assertEquals("晴天自然光", lineNode.path("form_answers").path("lighting").asText());
        assertEquals(2, lineNode.path("media_files").size());
        String relPathA = lineNode.path("media_files").get(0).asText();
        String relPathB = lineNode.path("media_files").get(1).asText();
        assertArrayEquals(photoA, entries.get(relPathA));
        assertArrayEquals(photoB, entries.get(relPathB));

        String subCsv = new String(entries.get("submissions.csv"), StandardCharsets.UTF_8);
        assertTrue(subCsv.startsWith("\uFEFF"), "CSV should carry UTF-8 BOM for Excel");
        assertTrue(subCsv.contains("钟楼南广场实景"));

        JsonNode geoNode = JSON.readTree(entries.get("points.geojson"));
        assertEquals("FeatureCollection", geoNode.path("type").asText());
        assertTrue(geoNode.path("features").size() >= 4); // 3 tasks + 1 submission point

        // 5. Export Payout CSV and assert UTF-8 BOM + exact 30.00 payout
        byte[] payoutBytes = exporter.exportPayoutCsv("current");
        String payoutCsv = new String(payoutBytes, StandardCharsets.UTF_8);
        assertTrue(payoutCsv.startsWith("\uFEFF"));
        assertTrue(payoutCsv.contains("外业小王"));
        assertTrue(payoutCsv.contains("30.00"));
    }

    private static MediaItemView uploadSample(
            FieldDeploymentServiceImpl field, String pid, String tid, String name, byte[] bytes) {
        MediaUploadRequest req = new MediaUploadRequest();
        req.setParticipantId(pid);
        req.setTaskId(tid);
        req.setFileName(name);
        req.setContentType("image/jpeg");
        req.setDataBase64(Base64.getEncoder().encodeToString(bytes));
        return field.uploadMedia(req);
    }

    private static Map<String, byte[]> unzipToMap(byte[] zipBytes) throws Exception {
        Map<String, byte[]> map = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8)) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = zis.read(buf)) > 0) {
                    bos.write(buf, 0, n);
                }
                map.put(entry.getName(), bos.toByteArray());
                zis.closeEntry();
            }
        }
        return map;
    }
}
