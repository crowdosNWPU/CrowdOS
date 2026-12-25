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
package cn.crowdos.server.service;

import cn.crowdos.kernel.resource.TaskSubmission;
import cn.crowdos.server.model.CampaignDetail;
import cn.crowdos.server.model.CampaignSummary;
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.SubmissionReviewStatus;
import cn.crowdos.server.model.SystemSnapshotResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Generates real-world deliverable archives directly from active or archived campaigns:
 * <ul>
 *   <li>Standard Dataset ZIP ({@code README.txt}, original photos under {@code media/},
 *       {@code manifest.jsonl}, UTF-8 BOM {@code submissions.csv}, and RFC 7946 {@code points.geojson});</li>
 *   <li>Worker Payout &amp; Workload Sheet ({@code payout.csv} with UTF-8 BOM for direct Excel use).</li>
 * </ul>
 */
@Service
public class DeliverableExportService {

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();
    private static final ObjectMapper PRETTY_JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final DateTimeFormatter ISO_UTC = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC);

    private final LiveCrowdService liveCrowdService;
    private final RuntimeStateStore stateStore;

    public DeliverableExportService(LiveCrowdService liveCrowdService, RuntimeStateStore stateStore) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
    }

    public byte[] exportDatasetZip(String campaignId, boolean onlyApproved) {
        return exportDatasetZip(campaignId, onlyApproved, "STANDARD", null);
    }

    public byte[] exportDatasetZip(
            String campaignId,
            boolean onlyApproved,
            String format,
            String workspaceId) {
        String normalizedFormat = normalizeExportFormat(format);
        ExportContext ctx = resolveContext(campaignId, workspaceId);
        if ("YOLO".equals(normalizedFormat)) {
            return AiDatasetFormatExporter.exportYoloZip(
                    ctx.campaignId, ctx.campaignName, ctx.tasks, onlyApproved, this::loadMediaPayload
            );
        }
        if ("COCO".equals(normalizedFormat)) {
            return AiDatasetFormatExporter.exportCocoZip(
                    ctx.campaignId, ctx.campaignName, ctx.tasks, onlyApproved, this::loadMediaPayload
            );
        }
        if ("HUGGINGFACE".equals(normalizedFormat)) {
            return AiDatasetFormatExporter.exportHuggingFaceZip(
                    ctx.campaignId, ctx.campaignName, ctx.tasks, onlyApproved, this::loadMediaPayload
            );
        }
        if ("GEOPACKAGE".equals(normalizedFormat)) {
            return AiDatasetFormatExporter.exportGeoPackageZip(
                    ctx.campaignId, ctx.campaignName, ctx.tasks, ctx.participantsById,
                    onlyApproved, this::loadMediaPayload
            );
        }
        return exportStandardDatasetZip(ctx, onlyApproved);
    }

    public static String normalizeExportFormat(String rawFormat) {
        if (rawFormat == null || rawFormat.trim().isEmpty()) {
            return "STANDARD";
        }
        String upper = rawFormat.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        if ("STANDARD".equals(upper)
                || "YOLO".equals(upper)
                || "COCO".equals(upper)
                || "HUGGINGFACE".equals(upper)
                || "GEOPACKAGE".equals(upper)) {
            return upper;
        }
        throw new IllegalArgumentException(
                "Unsupported dataset export format '" + rawFormat
                        + "'. Expected STANDARD, YOLO, COCO, HUGGINGFACE, or GEOPACKAGE."
        );
    }

    private byte[] exportStandardDatasetZip(ExportContext ctx, boolean onlyApproved) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(8192);
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            StringBuilder manifestBuilder = new StringBuilder();
            StringBuilder csvBuilder = new StringBuilder();
            csvBuilder.append('\uFEFF');
            csvBuilder.append("campaign_id,task_id,task_title,task_lat,task_lng,geofence_meters,submission_id,")
                    .append("participant_id,participant_name,review_status,submitted_lat,submitted_lng,")
                    .append("distance_meters,distance_warning,exif_source,exif_device,anti_cheat_flags,")
                    .append("numeric_value,category_value,payload,form_answers_json,media_files,submitted_at_utc\r\n");

            List<Map<String, Object>> geoFeatures = new ArrayList<>();
            int exportedSubmissions = 0;
            int exportedImages = 0;
            Set<String> writtenMediaPaths = new LinkedHashSet<>();

            for (LiveTaskView task : ctx.tasks) {
                List<TaskSubmission> subs = task.getSubmissions() == null
                        ? new ArrayList<>()
                        : task.getSubmissions();

                // Add task point feature to GeoJSON if coordinates exist
                if (GeoUtils.isValidLatLng(task.getLatitude(), task.getLongitude())) {
                    Map<String, Object> feat = new LinkedHashMap<>();
                    feat.put("type", "Feature");
                    Map<String, Object> geom = new LinkedHashMap<>();
                    geom.put("type", "Point");
                    List<Double> coords = new ArrayList<>(2);
                    coords.add(task.getLongitude());
                    coords.add(task.getLatitude());
                    geom.put("coordinates", coords);
                    feat.put("geometry", geom);

                    Map<String, Object> props = new LinkedHashMap<>();
                    props.put("featureType", "TASK");
                    props.put("taskId", task.getId());
                    props.put("title", task.getTitle());
                    props.put("status", task.getStatus());
                    props.put("geofenceMeters", task.getGeofenceMeters());
                    props.put("rewardPool", Double.valueOf(task.getRewardPool()));
                    props.put("formTemplateId", task.getFormTemplateId());
                    props.put("submissionCount", Integer.valueOf(task.getSubmissionCount()));
                    feat.put("properties", props);
                    geoFeatures.add(feat);
                }

                for (TaskSubmission sub : subs) {
                    if (onlyApproved && !isAcceptedSubmission(sub)) {
                        continue;
                    }
                    exportedSubmissions++;
                    LiveParticipantView worker = ctx.participantsById.get(sub.getParticipantId());
                    String workerName = worker != null ? worker.getName() : sub.getParticipantId();

                    // Collect & write all attached media binaries into media/<taskId>/
                    List<String> mediaIds = collectMediaIds(sub);
                    List<String> relativeMediaPaths = new ArrayList<>();
                    for (String mid : mediaIds) {
                        Optional<StoredMediaPayload> loaded = loadMediaPayload(mid);
                        if (!loaded.isPresent()) {
                            continue;
                        }
                        StoredMediaPayload payload = loaded.get();
                        String ext = extensionFromMime(payload.getMetadata() != null
                                ? payload.getMetadata().getContentType() : null);
                        String subStem = sanitizeSegment(sub.getSubmissionId() != null ? sub.getSubmissionId() : "sub");
                        String taskStem = sanitizeSegment(task.getId());
                        String mediaStem = sanitizeSegment(mid);
                        String relPath = "media/" + taskStem + "/" + subStem + "_" + mediaStem + ext;
                        relativeMediaPaths.add(relPath);
                        if (writtenMediaPaths.add(relPath)) {
                            writeZipEntry(zos, relPath, payload.getBytes());
                            exportedImages++;
                        }
                    }

                    String isoTime = sub.getTimestamp() > 0L
                            ? ISO_UTC.format(Instant.ofEpochMilli(sub.getTimestamp()))
                            : "";

                    Map<String, Object> record = new LinkedHashMap<>();
                    record.put("campaign_id", ctx.campaignId);
                    record.put("task_id", task.getId());
                    record.put("task_title", task.getTitle());
                    record.put("coordinate_mode", task.getCoordinateMode());
                    record.put("task_latitude", task.getLatitude());
                    record.put("task_longitude", task.getLongitude());
                    record.put("geofence_meters", task.getGeofenceMeters());
                    record.put("form_template_id", task.getFormTemplateId());
                    record.put("submission_id", sub.getSubmissionId());
                    record.put("participant_id", sub.getParticipantId());
                    record.put("participant_name", workerName);
                    record.put("review_status", sub.getReviewStatus());
                    record.put("review_reason", sub.getReviewReason());
                    record.put("reviewed_by", sub.getReviewedBy());
                    record.put("submitted_latitude", sub.getSubmittedLat());
                    record.put("submitted_longitude", sub.getSubmittedLng());
                    record.put("gps_accuracy_meters", sub.getGpsAccuracyMeters());
                    record.put("distance_meters", sub.getDistanceMeters());
                    record.put("distance_to_task", sub.getDistanceToTask());
                    record.put("distance_warning", sub.getDistanceWarning());
                    record.put("exif_source", sub.getExifSource());
                    record.put("exif_device", sub.getExifDevice());
                    record.put("exif_taken_at", sub.getExifTakenAt());
                    record.put("stale_photo_warning", sub.getStalePhotoWarning());
                    record.put("duplicate_media_id", sub.getDuplicateMediaId());
                    record.put("duplicate_task_id", sub.getDuplicateTaskId());
                    record.put("anti_cheat_flags", sub.getAntiCheatFlags() == null
                            ? new ArrayList<>() : sub.getAntiCheatFlags());
                    record.put("numeric_value", sub.getNumericValue());
                    record.put("category_value", sub.getCategoryValue());
                    record.put("payload", sub.getPayload());
                    record.put("form_answers", sub.getFormAnswers() == null
                            ? new LinkedHashMap<>() : sub.getFormAnswers());
                    record.put("media_files", relativeMediaPaths);
                    record.put("submitted_at_ms", Long.valueOf(sub.getTimestamp()));
                    record.put("submitted_at_utc", isoTime);
                    manifestBuilder.append(JSON_MAPPER.writeValueAsString(record)).append('\n');

                    String formJson = sub.getFormAnswers() == null || sub.getFormAnswers().isEmpty()
                            ? ""
                            : JSON_MAPPER.writeValueAsString(sub.getFormAnswers());
                    String flagsStr = sub.getAntiCheatFlags() == null
                            ? ""
                            : String.join("|", sub.getAntiCheatFlags());

                    csvBuilder.append(csvCell(ctx.campaignId)).append(',')
                            .append(csvCell(task.getId())).append(',')
                            .append(csvCell(task.getTitle())).append(',')
                            .append(csvNumber(task.getLatitude())).append(',')
                            .append(csvNumber(task.getLongitude())).append(',')
                            .append(csvNumber(task.getGeofenceMeters())).append(',')
                            .append(csvCell(sub.getSubmissionId())).append(',')
                            .append(csvCell(sub.getParticipantId())).append(',')
                            .append(csvCell(workerName)).append(',')
                            .append(csvCell(sub.getReviewStatus())).append(',')
                            .append(csvNumber(sub.getSubmittedLat())).append(',')
                            .append(csvNumber(sub.getSubmittedLng())).append(',')
                            .append(csvNumber(sub.getDistanceMeters())).append(',')
                            .append(csvCell(String.valueOf(Boolean.TRUE.equals(sub.getDistanceWarning())))).append(',')
                            .append(csvCell(sub.getExifSource())).append(',')
                            .append(csvCell(sub.getExifDevice())).append(',')
                            .append(csvCell(flagsStr)).append(',')
                            .append(csvNumber(sub.getNumericValue())).append(',')
                            .append(csvCell(sub.getCategoryValue())).append(',')
                            .append(csvCell(sub.getPayload())).append(',')
                            .append(csvCell(formJson)).append(',')
                            .append(csvCell(String.join(";", relativeMediaPaths))).append(',')
                            .append(csvCell(isoTime)).append("\r\n");

                    if (GeoUtils.isValidLatLng(sub.getSubmittedLat(), sub.getSubmittedLng())) {
                        Map<String, Object> sFeat = new LinkedHashMap<>();
                        sFeat.put("type", "Feature");
                        Map<String, Object> sGeom = new LinkedHashMap<>();
                        sGeom.put("type", "Point");
                        List<Double> sCoords = new ArrayList<>(2);
                        sCoords.add(sub.getSubmittedLng());
                        sCoords.add(sub.getSubmittedLat());
                        sGeom.put("coordinates", sCoords);
                        sFeat.put("geometry", sGeom);
                        Map<String, Object> sProps = new LinkedHashMap<>();
                        sProps.put("featureType", "SUBMISSION");
                        sProps.put("submissionId", sub.getSubmissionId());
                        sProps.put("taskId", task.getId());
                        sProps.put("participantId", sub.getParticipantId());
                        sProps.put("reviewStatus", sub.getReviewStatus());
                        sProps.put("mediaFiles", relativeMediaPaths);
                        sFeat.put("properties", sProps);
                        geoFeatures.add(sFeat);
                    }
                }
            }

            Map<String, Object> geoCollection = new LinkedHashMap<>();
            geoCollection.put("type", "FeatureCollection");
            geoCollection.put("features", geoFeatures);
            String geoJson = PRETTY_JSON.writeValueAsString(geoCollection);

            String readme = "CrowdOS Field Dataset Export\r\n"
                    + "============================\r\n"
                    + "Campaign ID   : " + ctx.campaignId + "\r\n"
                    + "Campaign Name : " + ctx.campaignName + "\r\n"
                    + "Exported UTC  : " + ISO_UTC.format(Instant.now()) + "\r\n"
                    + "Filter Mode   : " + (onlyApproved ? "APPROVED / AUTO_ACCEPTED ONLY" : "ALL SUBMISSIONS") + "\r\n"
                    + "CRS           : WGS84 (EPSG:4326)\r\n"
                    + "Tasks         : " + ctx.tasks.size() + "\r\n"
                    + "Submissions   : " + exportedSubmissions + "\r\n"
                    + "Media Files   : " + exportedImages + "\r\n\r\n"
                    + "Archive Contents:\r\n"
                    + "- manifest.jsonl   : One JSON object per submission (ready for Label Studio / HuggingFace / Python)\r\n"
                    + "- submissions.csv  : UTF-8 BOM spreadsheet for direct Excel opening\r\n"
                    + "- points.geojson   : RFC 7946 WGS84 GeoJSON (tasks + submission coordinates)\r\n"
                    + "- media/<taskId>/  : Original collected image assets referenced by manifest.jsonl\r\n";

            writeZipEntry(zos, "README.txt", readme.getBytes(StandardCharsets.UTF_8));
            writeZipEntry(zos, "manifest.jsonl", manifestBuilder.toString().getBytes(StandardCharsets.UTF_8));
            writeZipEntry(zos, "submissions.csv", csvBuilder.toString().getBytes(StandardCharsets.UTF_8));
            writeZipEntry(zos, "points.geojson", geoJson.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to build dataset ZIP archive: " + ex.getMessage(), ex);
        }
        return baos.toByteArray();
    }

    public byte[] exportPayoutCsv(String campaignId) {
        ExportContext ctx = resolveContext(campaignId);
        Map<String, WorkerPayoutRow> byWorker = new LinkedHashMap<>();

        for (LiveParticipantView p : ctx.participantsById.values()) {
            WorkerPayoutRow row = new WorkerPayoutRow(p.getId(), p.getName(), p.getKind(), p.getCredibility());
            byWorker.put(p.getId(), row);
        }

        for (LiveTaskView task : ctx.tasks) {
            if (task.getSubmissions() != null) {
                for (TaskSubmission sub : task.getSubmissions()) {
                    WorkerPayoutRow row = byWorker.computeIfAbsent(
                            sub.getParticipantId(),
                            pid -> new WorkerPayoutRow(pid, pid, "HUMAN", 60)
                    );
                    row.totalSubmissions++;
                    if (isAcceptedSubmission(sub)) {
                        row.approvedSubmissions++;
                    } else if (SubmissionReviewStatus.REJECTED.name().equalsIgnoreCase(sub.getReviewStatus())) {
                        row.rejectedSubmissions++;
                    } else {
                        row.pendingSubmissions++;
                    }
                }
            }
            if (task.getRewardAllocations() != null) {
                for (Map.Entry<String, Double> alloc : task.getRewardAllocations().entrySet()) {
                    String pid = alloc.getKey();
                    double amount = alloc.getValue() == null ? 0.0 : alloc.getValue().doubleValue();
                    WorkerPayoutRow row = byWorker.computeIfAbsent(
                            pid,
                            id -> new WorkerPayoutRow(id, id, "HUMAN", 60)
                    );
                    row.payoutAmount += Math.max(0.0, amount);
                    row.settledTaskCount++;
                }
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append('\uFEFF');
        sb.append("campaign_id,campaign_name,participant_id,participant_name,kind,credibility,")
                .append("total_submissions,approved_submissions,pending_submissions,rejected_submissions,")
                .append("settled_tasks,payout_amount\r\n");

        double grandTotal = 0.0;
        for (WorkerPayoutRow row : byWorker.values()) {
            if (row.totalSubmissions == 0 && row.payoutAmount <= 0.0) {
                continue;
            }
            grandTotal += row.payoutAmount;
            sb.append(csvCell(ctx.campaignId)).append(',')
                    .append(csvCell(ctx.campaignName)).append(',')
                    .append(csvCell(row.participantId)).append(',')
                    .append(csvCell(row.displayName)).append(',')
                    .append(csvCell(row.kind)).append(',')
                    .append(row.credibility).append(',')
                    .append(row.totalSubmissions).append(',')
                    .append(row.approvedSubmissions).append(',')
                    .append(row.pendingSubmissions).append(',')
                    .append(row.rejectedSubmissions).append(',')
                    .append(row.settledTaskCount).append(',')
                    .append(String.format(Locale.ROOT, "%.2f", row.payoutAmount)).append("\r\n");
        }
        sb.append(csvCell(ctx.campaignId)).append(',')
                .append(csvCell("TOTAL / 合计")).append(",,,,,,,,,," )
                .append(String.format(Locale.ROOT, "%.2f", grandTotal)).append("\r\n");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private ExportContext resolveContext(String campaignId) {
        return resolveContext(campaignId, null);
    }

    private ExportContext resolveContext(String campaignId, String workspaceId) {
        String cleanWs = (workspaceId == null || workspaceId.trim().isEmpty()) ? null : workspaceId.trim();
        boolean filterWs = cleanWs != null && !LiveCrowdServiceImpl.isAllWorkspaces(cleanWs);
        if (campaignId == null || campaignId.trim().isEmpty() || "current".equalsIgnoreCase(campaignId.trim())) {
            SystemSnapshotResponse snap = filterWs
                    ? liveCrowdService.getSnapshot(cleanWs)
                    : liveCrowdService.getSnapshot();
            String cid = (snap.getActiveCampaign() != null && snap.getActiveCampaign().getCampaignId() != null)
                    ? snap.getActiveCampaign().getCampaignId()
                    : "current";
            String cname = (snap.getActiveCampaign() != null && snap.getActiveCampaign().getName() != null)
                    ? snap.getActiveCampaign().getName()
                    : "当前活跃场次";
            return new ExportContext(cid, cname, filterTasksByWorkspace(snap.getTasks(), cleanWs), snap.getParticipants());
        }

        CampaignDetail detail = liveCrowdService.getCampaign(campaignId.trim());
        SystemSnapshotResponse snap = detail.getSnapshot();
        List<LiveTaskView> tasks = snap != null && snap.getTasks() != null ? snap.getTasks() : new ArrayList<>();
        List<LiveParticipantView> participants = snap != null && snap.getParticipants() != null
                ? snap.getParticipants()
                : new ArrayList<>();
        String cname = (detail.getName() != null && !detail.getName().trim().isEmpty())
                ? detail.getName()
                : campaignId.trim();
        return new ExportContext(campaignId.trim(), cname, filterTasksByWorkspace(tasks, cleanWs), participants);
    }

    private static List<LiveTaskView> filterTasksByWorkspace(List<LiveTaskView> tasks, String workspaceId) {
        if (tasks == null) {
            return new ArrayList<>();
        }
        if (workspaceId == null || workspaceId.trim().isEmpty() || LiveCrowdServiceImpl.isAllWorkspaces(workspaceId)) {
            return tasks;
        }
        List<LiveTaskView> filtered = new ArrayList<>();
        for (LiveTaskView task : tasks) {
            if (task != null && LiveCrowdServiceImpl.matchesWorkspace(task.getWorkspaceId(), workspaceId)) {
                filtered.add(task);
            }
        }
        return filtered;
    }

    private Optional<StoredMediaPayload> loadMediaPayload(String mediaId) {
        if (mediaId == null || mediaId.trim().isEmpty()) {
            return Optional.empty();
        }
        Optional<StoredMediaPayload> fromDb = stateStore.loadMediaFromDb(mediaId.trim());
        if (fromDb.isPresent()) {
            return fromDb;
        }
        Optional<byte[]> rawBytes = stateStore.loadMediaBytes(mediaId.trim());
        if (rawBytes.isPresent()) {
            cn.crowdos.server.model.MediaItemView meta = new cn.crowdos.server.model.MediaItemView();
            meta.setId(mediaId.trim());
            meta.setContentType("image/jpeg");
            return Optional.of(new StoredMediaPayload(meta, rawBytes.get()));
        }
        return Optional.empty();
    }

    static List<String> collectMediaIds(TaskSubmission sub) {
        Set<String> ids = new LinkedHashSet<>();
        if (sub.getMediaId() != null && !sub.getMediaId().trim().isEmpty()) {
            ids.add(sub.getMediaId().trim());
        }
        if (sub.getMediaIds() != null) {
            for (String m : sub.getMediaIds()) {
                if (m != null && !m.trim().isEmpty()) {
                    ids.add(m.trim());
                }
            }
        }
        return new ArrayList<>(ids);
    }

    static boolean isAcceptedSubmission(TaskSubmission sub) {
        String st = sub.getReviewStatus();
        if (st == null || st.trim().isEmpty()) {
            return true;
        }
        return SubmissionReviewStatus.APPROVED.name().equalsIgnoreCase(st)
                || SubmissionReviewStatus.AUTO_ACCEPTED.name().equalsIgnoreCase(st);
    }

    private static void writeZipEntry(ZipOutputStream zos, String name, byte[] bytes) throws IOException {
        AiDatasetFormatExporter.writeZipEntry(zos, name, bytes);
    }

    private static String extensionFromMime(String mime) {
        if (mime == null) {
            return ".jpg";
        }
        String lower = mime.toLowerCase(Locale.ROOT);
        if (lower.contains("png")) {
            return ".png";
        }
        if (lower.contains("webp")) {
            return ".webp";
        }
        return ".jpg";
    }

    static String sanitizeSegment(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return "item";
        }
        String cleaned = raw.trim().replaceAll("[^a-zA-Z0-9_\\-]", "_");
        return cleaned.isEmpty() ? "item" : cleaned;
    }

    private static String csvCell(String raw) {
        if (raw == null) {
            return "";
        }
        boolean needsQuote = raw.indexOf(',') >= 0 || raw.indexOf('"') >= 0
                || raw.indexOf('\n') >= 0 || raw.indexOf('\r') >= 0;
        if (!needsQuote) {
            return raw;
        }
        return "\"" + raw.replace("\"", "\"\"") + "\"";
    }

    private static String csvNumber(Double val) {
        if (val == null || !Double.isFinite(val.doubleValue())) {
            return "";
        }
        return String.valueOf(val);
    }

    private static final class ExportContext {
        final String campaignId;
        final String campaignName;
        final List<LiveTaskView> tasks;
        final Map<String, LiveParticipantView> participantsById = new LinkedHashMap<>();

        ExportContext(
                String campaignId,
                String campaignName,
                List<LiveTaskView> tasks,
                List<LiveParticipantView> participants) {
            this.campaignId = campaignId;
            this.campaignName = campaignName;
            this.tasks = tasks == null ? new ArrayList<>() : tasks;
            if (participants != null) {
                for (LiveParticipantView p : participants) {
                    if (p != null && p.getId() != null) {
                        this.participantsById.put(p.getId(), p);
                    }
                }
            }
        }
    }

    private static final class WorkerPayoutRow {
        final String participantId;
        final String displayName;
        final String kind;
        final int credibility;
        int totalSubmissions;
        int approvedSubmissions;
        int pendingSubmissions;
        int rejectedSubmissions;
        int settledTaskCount;
        double payoutAmount;

        WorkerPayoutRow(String participantId, String displayName, String kind, int credibility) {
            this.participantId = participantId;
            this.displayName = displayName;
            this.kind = kind;
            this.credibility = credibility;
        }
    }
}
