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
import cn.crowdos.server.model.LiveParticipantView;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.MediaItemView;
import cn.crowdos.server.model.V18Models;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.Year;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Multi-format AI training dataset archive builder supporting:
 * <ul>
 *   <li>{@code YOLO} (Ultralytics YOLOv8/v11: {@code images/}, {@code labels/}, {@code classes.txt}, {@code data.yaml});</li>
 *   <li>{@code COCO} (COCO 1.0: {@code images/}, {@code annotations/instances.json});</li>
 *   <li>{@code HUGGINGFACE} (Hugging Face {@code imagefolder}: {@code train/}, {@code train/metadata.jsonl}, {@code README.md});</li>
 *   <li>{@code GEOPACKAGE} (QGIS/GeoPandas GIS bundle: {@code crowdos_field_points.geojson}, {@code images/}, {@code metadata.json}).</li>
 * </ul>
 */
final class AiDatasetFormatExporter {

    private static final int DEFAULT_IMAGE_DIM = 1000;
    private static final int MAX_IMAGE_DIM = 65536;
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();
    private static final ObjectMapper PRETTY_JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final DateTimeFormatter ISO_UTC = DateTimeFormatter.ISO_INSTANT.withZone(ZoneOffset.UTC);

    private AiDatasetFormatExporter() {
    }

    static byte[] exportYoloZip(
            String campaignId,
            String campaignName,
            List<LiveTaskView> tasks,
            boolean onlyApproved,
            Function<String, Optional<StoredMediaPayload>> mediaLoader) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(8192);
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            Map<String, Integer> classIds = new LinkedHashMap<>();
            Set<String> writtenImages = new LinkedHashSet<>();
            int imageCount = 0;
            int boxCount = 0;

            for (LiveTaskView task : tasks) {
                if (task == null || task.getSubmissions() == null) {
                    continue;
                }
                for (TaskSubmission sub : task.getSubmissions()) {
                    if (sub == null || (onlyApproved && !DeliverableExportService.isAcceptedSubmission(sub))) {
                        continue;
                    }
                    List<String> mediaIds = DeliverableExportService.collectMediaIds(sub);
                    List<NormalizedBox> boxes = extractBoxesOrFallback(task, sub);
                    for (String mid : mediaIds) {
                        Optional<StoredMediaPayload> loaded = mediaLoader.apply(mid);
                        if (!loaded.isPresent()) {
                            continue;
                        }
                        StoredMediaPayload payload = loaded.get();
                        String ext = extensionFromMime(payload.getMetadata() != null
                                ? payload.getMetadata().getContentType() : null);
                        String stem = buildSafeStem(task.getId(), sub.getSubmissionId(), mid);
                        String imgEntry = "images/" + stem + ext;
                        if (!writtenImages.add(imgEntry)) {
                            continue;
                        }
                        writeZipEntry(zos, imgEntry, payload.getBytes());
                        imageCount++;

                        StringBuilder labelTxt = new StringBuilder();
                        for (NormalizedBox box : boxes) {
                            int cid = registerClassId(classIds, box.label, 0);
                            double cx = clamp01(box.x + (box.width / 2.0));
                            double cy = clamp01(box.y + (box.height / 2.0));
                            double w = clamp01(box.width);
                            double h = clamp01(box.height);
                            labelTxt.append(String.format(
                                    Locale.ROOT,
                                    "%d %.6f %.6f %.6f %.6f\n",
                                    Integer.valueOf(cid),
                                    Double.valueOf(cx),
                                    Double.valueOf(cy),
                                    Double.valueOf(w),
                                    Double.valueOf(h)
                            ));
                            boxCount++;
                        }
                        writeZipEntry(
                                zos,
                                "labels/" + stem + ".txt",
                                labelTxt.toString().getBytes(StandardCharsets.UTF_8)
                        );
                    }
                }
            }

            StringBuilder classesTxt = new StringBuilder();
            StringBuilder dataYaml = new StringBuilder();
            dataYaml.append("path: .\n");
            dataYaml.append("train: images\n");
            dataYaml.append("val: images\n");
            dataYaml.append("nc: ").append(classIds.size()).append('\n');
            dataYaml.append("names:\n");
            for (Map.Entry<String, Integer> entry : classIds.entrySet()) {
                String cleanClass = sanitizeSingleLine(entry.getKey());
                classesTxt.append(cleanClass).append('\n');
                dataYaml.append("  ")
                        .append(entry.getValue().intValue())
                        .append(": ")
                        .append(formatYamlScalar(cleanClass))
                        .append('\n');
            }

            String readme = "CrowdOS YOLO Dataset Export (Ultralytics YOLOv8/v11 Ready)\r\n"
                    + "==========================================================\r\n"
                    + "Campaign ID   : " + campaignId + "\r\n"
                    + "Campaign Name : " + campaignName + "\r\n"
                    + "Exported UTC  : " + ISO_UTC.format(Instant.now()) + "\r\n"
                    + "Filter Mode   : " + (onlyApproved ? "APPROVED / AUTO_ACCEPTED ONLY" : "ALL SUBMISSIONS") + "\r\n"
                    + "Images        : " + imageCount + "\r\n"
                    + "Annotations   : " + boxCount + "\r\n"
                    + "Classes       : " + classIds.size() + "\r\n\r\n"
                    + "Quickstart:\r\n"
                    + "  yolo detect train data=data.yaml model=yolov8n.pt epochs=50 imgsz=640\r\n";

            writeZipEntry(zos, "classes.txt", classesTxt.toString().getBytes(StandardCharsets.UTF_8));
            writeZipEntry(zos, "data.yaml", dataYaml.toString().getBytes(StandardCharsets.UTF_8));
            writeZipEntry(zos, "README.txt", readme.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to build YOLO dataset ZIP: " + ex.getMessage(), ex);
        }
        return baos.toByteArray();
    }

    static byte[] exportCocoZip(
            String campaignId,
            String campaignName,
            List<LiveTaskView> tasks,
            boolean onlyApproved,
            Function<String, Optional<StoredMediaPayload>> mediaLoader) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(8192);
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            Map<String, Integer> categoryIds = new LinkedHashMap<>();
            List<Map<String, Object>> cocoImages = new ArrayList<>();
            List<Map<String, Object>> cocoAnnotations = new ArrayList<>();
            Set<String> writtenImages = new LinkedHashSet<>();

            int nextImageId = 1;
            int nextAnnotationId = 1;

            for (LiveTaskView task : tasks) {
                if (task == null || task.getSubmissions() == null) {
                    continue;
                }
                for (TaskSubmission sub : task.getSubmissions()) {
                    if (sub == null || (onlyApproved && !DeliverableExportService.isAcceptedSubmission(sub))) {
                        continue;
                    }
                    List<String> mediaIds = DeliverableExportService.collectMediaIds(sub);
                    List<NormalizedBox> boxes = extractBoxesOrFallback(task, sub);
                    Double effectiveLat = GeoUtils.isValidLatLng(sub.getSubmittedLat(), sub.getSubmittedLng())
                            ? sub.getSubmittedLat() : task.getLatitude();
                    Double effectiveLng = GeoUtils.isValidLatLng(sub.getSubmittedLat(), sub.getSubmittedLng())
                            ? sub.getSubmittedLng() : task.getLongitude();
                    String isoTime = sub.getTimestamp() > 0L
                            ? ISO_UTC.format(Instant.ofEpochMilli(sub.getTimestamp()))
                            : "";

                    for (String mid : mediaIds) {
                        Optional<StoredMediaPayload> loaded = mediaLoader.apply(mid);
                        if (!loaded.isPresent()) {
                            continue;
                        }
                        StoredMediaPayload payload = loaded.get();
                        MediaItemView meta = payload.getMetadata();
                        String ext = extensionFromMime(meta != null ? meta.getContentType() : null);
                        String stem = buildSafeStem(task.getId(), sub.getSubmissionId(), mid);
                        String safeFileName = stem + ext;
                        String imgEntry = "images/" + safeFileName;
                        if (!writtenImages.add(imgEntry)) {
                            continue;
                        }
                        writeZipEntry(zos, imgEntry, payload.getBytes());

                        int[] dims = resolveImageDimensions(meta, payload.getBytes());
                        int imgW = dims[0];
                        int imgH = dims[1];
                        int imageId = nextImageId++;

                        Map<String, Object> imgObj = new LinkedHashMap<>();
                        imgObj.put("id", Integer.valueOf(imageId));
                        imgObj.put("license", Integer.valueOf(1));
                        imgObj.put("file_name", safeFileName);
                        imgObj.put("width", Integer.valueOf(imgW));
                        imgObj.put("height", Integer.valueOf(imgH));
                        imgObj.put("date_captured", isoTime);
                        imgObj.put("crowdos_task_id", task.getId());
                        imgObj.put("crowdos_submission_id", sub.getSubmissionId());
                        imgObj.put("lat", effectiveLat);
                        imgObj.put("lng", effectiveLng);
                        cocoImages.add(imgObj);

                        for (NormalizedBox box : boxes) {
                            int catId = registerClassId(categoryIds, box.label, 1);
                            double xPx = round2(box.x * imgW);
                            double yPx = round2(box.y * imgH);
                            double wPx = round2(box.width * imgW);
                            double hPx = round2(box.height * imgH);
                            double area = round2(wPx * hPx);

                            Map<String, Object> annObj = new LinkedHashMap<>();
                            annObj.put("id", Integer.valueOf(nextAnnotationId++));
                            annObj.put("image_id", Integer.valueOf(imageId));
                            annObj.put("category_id", Integer.valueOf(catId));
                            annObj.put("bbox", Arrays.asList(
                                    Double.valueOf(xPx),
                                    Double.valueOf(yPx),
                                    Double.valueOf(wPx),
                                    Double.valueOf(hPx)
                            ));
                            annObj.put("area", Double.valueOf(area));
                            annObj.put("iscrowd", Integer.valueOf(0));
                            annObj.put("segmentation", new ArrayList<>());
                            cocoAnnotations.add(annObj);
                        }
                    }
                }
            }

            List<Map<String, Object>> categories = new ArrayList<>(categoryIds.size());
            for (Map.Entry<String, Integer> entry : categoryIds.entrySet()) {
                Map<String, Object> cat = new LinkedHashMap<>();
                cat.put("id", entry.getValue());
                cat.put("name", entry.getKey());
                cat.put("supercategory", "crowdos");
                categories.add(cat);
            }

            Map<String, Object> info = new LinkedHashMap<>();
            info.put("description", "CrowdOS Field Dataset - " + campaignName);
            info.put("url", "https://github.com/crowdosNWPU/CrowdOS");
            info.put("version", "1.8.3");
            info.put("year", Integer.valueOf(Year.now(ZoneOffset.UTC).getValue()));
            info.put("contributor", "CrowdOS");
            info.put("date_created", ISO_UTC.format(Instant.now()));

            Map<String, Object> license = new LinkedHashMap<>();
            license.put("id", Integer.valueOf(1));
            license.put("name", "Apache-2.0");
            license.put("url", "https://www.apache.org/licenses/LICENSE-2.0");

            Map<String, Object> cocoRoot = new LinkedHashMap<>();
            cocoRoot.put("info", info);
            cocoRoot.put("licenses", Arrays.asList(license));
            cocoRoot.put("categories", categories);
            cocoRoot.put("images", cocoImages);
            cocoRoot.put("annotations", cocoAnnotations);

            String readme = "CrowdOS COCO 1.0 Dataset Export\r\n"
                    + "===============================\r\n"
                    + "Campaign ID   : " + campaignId + "\r\n"
                    + "Campaign Name : " + campaignName + "\r\n"
                    + "Exported UTC  : " + ISO_UTC.format(Instant.now()) + "\r\n"
                    + "Images        : " + cocoImages.size() + "\r\n"
                    + "Annotations   : " + cocoAnnotations.size() + "\r\n"
                    + "Categories    : " + categories.size() + "\r\n\r\n"
                    + "Contents:\r\n"
                    + "- images/                     : Collected image assets\r\n"
                    + "- annotations/instances.json  : Valid COCO 1.0 object detection JSON\r\n";

            writeZipEntry(
                    zos,
                    "annotations/instances.json",
                    PRETTY_JSON.writeValueAsString(cocoRoot).getBytes(StandardCharsets.UTF_8)
            );
            writeZipEntry(zos, "README.txt", readme.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to build COCO dataset ZIP: " + ex.getMessage(), ex);
        }
        return baos.toByteArray();
    }

    static byte[] exportHuggingFaceZip(
            String campaignId,
            String campaignName,
            List<LiveTaskView> tasks,
            boolean onlyApproved,
            Function<String, Optional<StoredMediaPayload>> mediaLoader) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(8192);
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            StringBuilder metadataJsonl = new StringBuilder();
            Set<String> writtenImages = new LinkedHashSet<>();
            int imageCount = 0;

            for (LiveTaskView task : tasks) {
                if (task == null || task.getSubmissions() == null) {
                    continue;
                }
                for (TaskSubmission sub : task.getSubmissions()) {
                    if (sub == null || (onlyApproved && !DeliverableExportService.isAcceptedSubmission(sub))) {
                        continue;
                    }
                    List<String> mediaIds = DeliverableExportService.collectMediaIds(sub);
                    List<NormalizedBox> boxes = extractBoxesOrFallback(task, sub);
                    Double effectiveLat = GeoUtils.isValidLatLng(sub.getSubmittedLat(), sub.getSubmittedLng())
                            ? sub.getSubmittedLat() : task.getLatitude();
                    Double effectiveLng = GeoUtils.isValidLatLng(sub.getSubmittedLat(), sub.getSubmittedLng())
                            ? sub.getSubmittedLng() : task.getLongitude();

                    List<List<Double>> objBboxes = new ArrayList<>(boxes.size());
                    List<String> objCategories = new ArrayList<>(boxes.size());
                    for (NormalizedBox box : boxes) {
                        objBboxes.add(Arrays.asList(
                                Double.valueOf(box.x),
                                Double.valueOf(box.y),
                                Double.valueOf(box.width),
                                Double.valueOf(box.height)
                        ));
                        objCategories.add(box.label);
                    }
                    String primaryLabel = !objCategories.isEmpty()
                            ? objCategories.get(0)
                            : resolveFallbackLabel(task, sub);

                    for (String mid : mediaIds) {
                        Optional<StoredMediaPayload> loaded = mediaLoader.apply(mid);
                        if (!loaded.isPresent()) {
                            continue;
                        }
                        StoredMediaPayload payload = loaded.get();
                        String ext = extensionFromMime(payload.getMetadata() != null
                                ? payload.getMetadata().getContentType() : null);
                        String stem = buildSafeStem(task.getId(), sub.getSubmissionId(), mid);
                        String safeFileName = stem + ext;
                        String imgEntry = "train/" + safeFileName;
                        if (!writtenImages.add(imgEntry)) {
                            continue;
                        }
                        writeZipEntry(zos, imgEntry, payload.getBytes());
                        imageCount++;

                        Map<String, Object> objects = new LinkedHashMap<>();
                        objects.put("bbox", objBboxes);
                        objects.put("category", objCategories);

                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("file_name", safeFileName);
                        row.put("task_id", task.getId());
                        row.put("task_title", task.getTitle());
                        row.put("submission_id", sub.getSubmissionId());
                        row.put("participant_id", sub.getParticipantId());
                        row.put("label", primaryLabel);
                        row.put("numeric_value", sub.getNumericValue());
                        row.put("review_status", sub.getReviewStatus());
                        row.put("ai_review_score", sub.getAiReviewScore());
                        row.put("lat", effectiveLat);
                        row.put("lng", effectiveLng);
                        row.put("objects", objects);
                        metadataJsonl.append(JSON_MAPPER.writeValueAsString(row)).append('\n');
                    }
                }
            }

            String readmeMd = "---\n"
                    + "license: apache-2.0\n"
                    + "task_categories:\n"
                    + "  - object-detection\n"
                    + "  - image-classification\n"
                    + "tags:\n"
                    + "  - crowdos\n"
                    + "  - field-sensing\n"
                    + "  - spatial-crowdsourcing\n"
                    + "---\n\n"
                    + "# CrowdOS Field Dataset (`" + sanitizeSingleLine(campaignId) + "`)\n\n"
                    + "- **Campaign**: " + sanitizeSingleLine(campaignName) + "\n"
                    + "- **Exported UTC**: " + ISO_UTC.format(Instant.now()) + "\n"
                    + "- **Train Images**: " + imageCount + "\n\n"
                    + "## Quickstart (Hugging Face `datasets`)\n\n"
                    + "```python\n"
                    + "from datasets import load_dataset\n"
                    + "ds = load_dataset(\"imagefolder\", data_dir=\".\")\n"
                    + "print(ds[\"train\"][0])\n"
                    + "```\n";

            writeZipEntry(
                    zos,
                    "train/metadata.jsonl",
                    metadataJsonl.toString().getBytes(StandardCharsets.UTF_8)
            );
            writeZipEntry(zos, "README.md", readmeMd.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to build HuggingFace dataset ZIP: " + ex.getMessage(), ex);
        }
        return baos.toByteArray();
    }

    static byte[] exportGeoPackageZip(
            String campaignId,
            String campaignName,
            List<LiveTaskView> tasks,
            Map<String, LiveParticipantView> participantsById,
            boolean onlyApproved,
            Function<String, Optional<StoredMediaPayload>> mediaLoader) {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(8192);
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            List<Map<String, Object>> features = new ArrayList<>();
            Set<String> writtenImages = new LinkedHashSet<>();
            int submissionCount = 0;
            int imageCount = 0;

            for (LiveTaskView task : tasks) {
                if (task == null || task.getSubmissions() == null) {
                    continue;
                }
                for (TaskSubmission sub : task.getSubmissions()) {
                    if (sub == null || (onlyApproved && !DeliverableExportService.isAcceptedSubmission(sub))) {
                        continue;
                    }
                    submissionCount++;
                    List<String> mediaIds = DeliverableExportService.collectMediaIds(sub);
                    List<String> mediaFiles = new ArrayList<>();
                    for (String mid : mediaIds) {
                        Optional<StoredMediaPayload> loaded = mediaLoader.apply(mid);
                        if (!loaded.isPresent()) {
                            continue;
                        }
                        StoredMediaPayload payload = loaded.get();
                        String ext = extensionFromMime(payload.getMetadata() != null
                                ? payload.getMetadata().getContentType() : null);
                        String stem = buildSafeStem(task.getId(), sub.getSubmissionId(), mid);
                        String relPath = "images/" + stem + ext;
                        mediaFiles.add(relPath);
                        if (writtenImages.add(relPath)) {
                            writeZipEntry(zos, relPath, payload.getBytes());
                            imageCount++;
                        }
                    }

                    Double lat = GeoUtils.isValidLatLng(sub.getSubmittedLat(), sub.getSubmittedLng())
                            ? sub.getSubmittedLat() : task.getLatitude();
                    Double lng = GeoUtils.isValidLatLng(sub.getSubmittedLat(), sub.getSubmittedLng())
                            ? sub.getSubmittedLng() : task.getLongitude();
                    if (!GeoUtils.isValidLatLng(lat, lng)) {
                        continue;
                    }

                    LiveParticipantView worker = participantsById.get(sub.getParticipantId());
                    String workerName = worker != null ? worker.getName() : sub.getParticipantId();
                    String isoTime = sub.getTimestamp() > 0L
                            ? ISO_UTC.format(Instant.ofEpochMilli(sub.getTimestamp()))
                            : "";

                    Map<String, Object> geometry = new LinkedHashMap<>();
                    geometry.put("type", "Point");
                    geometry.put("coordinates", Arrays.asList(lng, lat));

                    Map<String, Object> props = new LinkedHashMap<>();
                    props.put("campaign_id", campaignId);
                    props.put("workspace_id", task.getWorkspaceId());
                    props.put("task_id", task.getId());
                    props.put("task_title", task.getTitle());
                    props.put("submission_id", sub.getSubmissionId());
                    props.put("participant_id", sub.getParticipantId());
                    props.put("participant_name", workerName);
                    props.put("review_status", sub.getReviewStatus());
                    props.put("appeal_status", sub.getAppealStatus());
                    props.put("ai_review_score", sub.getAiReviewScore());
                    props.put("ai_review_status", sub.getAiReviewStatus());
                    props.put("numeric_value", sub.getNumericValue());
                    props.put("category_value", sub.getCategoryValue());
                    props.put("payload", sub.getPayload());
                    props.put("annotations", sub.getAnnotations() == null
                            ? new ArrayList<>() : sub.getAnnotations());
                    props.put("media_files", mediaFiles);
                    props.put("payout_batch_id", sub.getPayoutBatchId());
                    props.put("distance_meters", sub.getDistanceMeters());
                    props.put("submitted_at_utc", isoTime);

                    Map<String, Object> feature = new LinkedHashMap<>();
                    feature.put("type", "Feature");
                    feature.put("geometry", geometry);
                    feature.put("properties", props);
                    features.add(feature);
                }
            }

            Map<String, Object> collection = new LinkedHashMap<>();
            collection.put("type", "FeatureCollection");
            collection.put("features", features);

            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("format", "GEOPACKAGE");
            metadata.put("crs", "EPSG:4326");
            metadata.put("campaign_id", campaignId);
            metadata.put("campaign_name", campaignName);
            metadata.put("exported_at_utc", ISO_UTC.format(Instant.now()));
            metadata.put("only_approved", Boolean.valueOf(onlyApproved));
            metadata.put("task_count", Integer.valueOf(tasks.size()));
            metadata.put("submission_count", Integer.valueOf(submissionCount));
            metadata.put("feature_count", Integer.valueOf(features.size()));
            metadata.put("image_count", Integer.valueOf(imageCount));

            String readme = "CrowdOS GeoPackage / QGIS Spatial Dataset Export\r\n"
                    + "================================================\r\n"
                    + "Campaign ID   : " + campaignId + "\r\n"
                    + "Campaign Name : " + campaignName + "\r\n"
                    + "CRS           : WGS84 (EPSG:4326)\r\n"
                    + "Features      : " + features.size() + "\r\n"
                    + "Images        : " + imageCount + "\r\n\r\n"
                    + "QGIS 1-Click Import:\r\n"
                    + "  Layer -> Add Layer -> Add Vector Layer -> select crowdos_field_points.geojson\r\n\r\n"
                    + "GeoPandas -> GeoPackage (.gpkg):\r\n"
                    + "  import geopandas as gpd\r\n"
                    + "  gdf = gpd.read_file(\"crowdos_field_points.geojson\")\r\n"
                    + "  gdf.to_file(\"crowdos_field_points.gpkg\", driver=\"GPKG\")\r\n";

            writeZipEntry(
                    zos,
                    "crowdos_field_points.geojson",
                    PRETTY_JSON.writeValueAsString(collection).getBytes(StandardCharsets.UTF_8)
            );
            writeZipEntry(
                    zos,
                    "metadata.json",
                    PRETTY_JSON.writeValueAsString(metadata).getBytes(StandardCharsets.UTF_8)
            );
            writeZipEntry(zos, "README.txt", readme.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to build GeoPackage dataset ZIP: " + ex.getMessage(), ex);
        }
        return baos.toByteArray();
    }

    private static List<NormalizedBox> extractBoxesOrFallback(LiveTaskView task, TaskSubmission sub) {
        List<NormalizedBox> out = new ArrayList<>();
        if (sub.getAnnotations() != null && !sub.getAnnotations().isEmpty()) {
            for (Map<String, Object> rawMap : sub.getAnnotations()) {
                V18Models.AnnotationBox box = V18Models.AnnotationBox.fromMap(rawMap);
                if (box == null || box.getLabel() == null || box.getLabel().trim().isEmpty()) {
                    continue;
                }
                double x = clamp01(box.getX());
                double y = clamp01(box.getY());
                double w = Math.min(clamp01(box.getWidth()), Math.max(0.0, 1.0 - x));
                double h = Math.min(clamp01(box.getHeight()), Math.max(0.0, 1.0 - y));
                if (w > 0.0 && h > 0.0) {
                    out.add(new NormalizedBox(box.getLabel().trim(), x, y, w, h));
                }
            }
        }
        if (out.isEmpty()) {
            out.add(new NormalizedBox(resolveFallbackLabel(task, sub), 0.0, 0.0, 1.0, 1.0));
        }
        return out;
    }

    private static String resolveFallbackLabel(LiveTaskView task, TaskSubmission sub) {
        if (sub.getCategoryValue() != null && !sub.getCategoryValue().trim().isEmpty()) {
            return sub.getCategoryValue().trim();
        }
        if (task.getAnnotationLabels() != null) {
            for (String candidate : task.getAnnotationLabels()) {
                if (candidate != null && !candidate.trim().isEmpty()) {
                    return candidate.trim();
                }
            }
        }
        if (task.getTitle() != null && !task.getTitle().trim().isEmpty()) {
            return task.getTitle().trim();
        }
        return "object";
    }

    private static int registerClassId(Map<String, Integer> classIds, String label, int startIndex) {
        Integer existing = classIds.get(label);
        if (existing != null) {
            return existing.intValue();
        }
        int next = startIndex + classIds.size();
        classIds.put(label, Integer.valueOf(next));
        return next;
    }

    private static int[] resolveImageDimensions(MediaItemView meta, byte[] bytes) {
        if (meta != null && meta.getWidth() != null && meta.getHeight() != null
                && meta.getWidth().intValue() > 0 && meta.getHeight().intValue() > 0) {
            int w = Math.min(MAX_IMAGE_DIM, meta.getWidth().intValue());
            int h = Math.min(MAX_IMAGE_DIM, meta.getHeight().intValue());
            return new int[]{w, h};
        }
        if (bytes != null && bytes.length > 0) {
            try {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
                if (img != null && img.getWidth() > 0 && img.getHeight() > 0) {
                    int w = Math.min(MAX_IMAGE_DIM, img.getWidth());
                    int h = Math.min(MAX_IMAGE_DIM, img.getHeight());
                    return new int[]{w, h};
                }
            } catch (Exception ignored) {
                // Fall back to default dimensions for synthetic/non-decodable payloads
            }
        }
        return new int[]{DEFAULT_IMAGE_DIM, DEFAULT_IMAGE_DIM};
    }

    static String sanitizeZipEntryPath(String rawPath) {
        if (rawPath == null || rawPath.trim().isEmpty()) {
            throw new IllegalArgumentException("ZIP entry name must not be blank");
        }
        String normalized = rawPath.replace('\\', '/').trim();
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        String[] parts = normalized.split("/");
        StringBuilder safe = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                continue;
            }
            String cleanPart = part.replaceAll("[\\r\\n\\x00-\\x1F\\x7F]", "_");
            if (cleanPart.contains("..")) {
                cleanPart = cleanPart.replace("..", "_");
            }
            if (safe.length() > 0) {
                safe.append('/');
            }
            safe.append(cleanPart);
        }
        if (safe.length() == 0) {
            throw new IllegalArgumentException("Sanitized ZIP entry path is empty");
        }
        return safe.toString();
    }

    static void writeZipEntry(ZipOutputStream zos, String name, byte[] bytes) throws IOException {
        String safePath = sanitizeZipEntryPath(name);
        ZipEntry entry = new ZipEntry(safePath);
        zos.putNextEntry(entry);
        zos.write(bytes);
        zos.closeEntry();
    }

    private static String buildSafeStem(String taskId, String submissionId, String mediaId) {
        return DeliverableExportService.sanitizeSegment(taskId)
                + "_" + DeliverableExportService.sanitizeSegment(submissionId != null ? submissionId : "sub")
                + "_" + DeliverableExportService.sanitizeSegment(mediaId);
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

    private static String sanitizeSingleLine(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace('\r', ' ').replace('\n', ' ').trim();
    }

    private static String formatYamlScalar(String value) {
        if (value.isEmpty()) {
            return "\"\"";
        }
        boolean needsQuote = value.indexOf(':') >= 0
                || value.indexOf('#') >= 0
                || value.indexOf('"') >= 0
                || value.indexOf('\'') >= 0
                || value.indexOf('{') >= 0
                || value.indexOf('}') >= 0
                || value.indexOf('[') >= 0
                || value.indexOf(']') >= 0
                || value.indexOf(',') >= 0;
        if (!needsQuote) {
            return value;
        }
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static double clamp01(double v) {
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, v));
    }

    private static double round2(double v) {
        if (!Double.isFinite(v)) {
            return 0.0;
        }
        double bounded = Math.max(-1.0e12, Math.min(1.0e12, v));
        return Math.round(bounded * 100.0) / 100.0;
    }

    private static final class NormalizedBox {
        final String label;
        final double x;
        final double y;
        final double width;
        final double height;

        NormalizedBox(String label, double x, double y, double width, double height) {
            this.label = label;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }
    }
}
