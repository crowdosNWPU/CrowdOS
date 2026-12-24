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

import cn.crowdos.server.model.BulkImportModels;
import cn.crowdos.server.model.CreateTaskRequest;
import cn.crowdos.server.model.LiveTaskView;
import cn.crowdos.server.model.VerificationMode;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Parses CSV and RFC 7946 GeoJSON point collections into real-world WGS84 tasks with
 * dry-run preview validation, bilingual column aliasing, and template generation.
 */
@Service
public class BulkTaskImportService {

    public static final int MAX_IMPORT_ROWS = 500;
    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private final LiveCrowdService liveCrowdService;

    public BulkTaskImportService(LiveCrowdService liveCrowdService) {
        this.liveCrowdService = Objects.requireNonNull(liveCrowdService, "liveCrowdService must not be null");
    }

    public BulkImportModels.BulkImportResponse importCsv(BulkImportModels.BulkImportRequest request) {
        if (request == null || request.getContent() == null || request.getContent().trim().isEmpty()) {
            throw new IllegalArgumentException("CSV content must not be empty");
        }
        String content = stripBom(request.getContent());
        List<List<String>> rows = parseCsvRows(content);
        if (rows.size() < 2) {
            throw new IllegalArgumentException("CSV must include a header row and at least one data row");
        }

        List<String> headers = rows.get(0);
        Map<String, Integer> colIndex = mapCsvColumns(headers);
        if (!colIndex.containsKey("latitude") || !colIndex.containsKey("longitude")) {
            throw new IllegalArgumentException(
                    "CSV header must include latitude/纬度 and longitude/经度 columns"
            );
        }

        List<BulkImportModels.BulkImportRowPreview> previews = new ArrayList<>();
        int maxIdx = Math.min(rows.size(), MAX_IMPORT_ROWS + 1);
        for (int i = 1; i < maxIdx; i++) {
            List<String> cells = rows.get(i);
            if (isAllBlank(cells)) {
                continue;
            }
            BulkImportModels.BulkImportRowPreview row = parseCsvRow(i + 1, cells, colIndex, request);
            previews.add(row);
        }
        return finalizeImport("CSV", previews, request);
    }

    public BulkImportModels.BulkImportResponse importGeoJson(BulkImportModels.BulkImportRequest request) {
        if (request == null || request.getContent() == null || request.getContent().trim().isEmpty()) {
            throw new IllegalArgumentException("GeoJSON content must not be empty");
        }
        JsonNode root;
        try {
            root = JSON_MAPPER.readTree(stripBom(request.getContent()));
        } catch (IOException ex) {
            throw new IllegalArgumentException("Invalid GeoJSON syntax: " + ex.getMessage());
        }
        if (root == null || !"FeatureCollection".equalsIgnoreCase(root.path("type").asText())) {
            throw new IllegalArgumentException("GeoJSON root must be a FeatureCollection");
        }
        JsonNode features = root.path("features");
        if (!features.isArray() || features.size() == 0) {
            throw new IllegalArgumentException("GeoJSON FeatureCollection must contain at least one Feature");
        }

        List<BulkImportModels.BulkImportRowPreview> previews = new ArrayList<>();
        int count = Math.min(features.size(), MAX_IMPORT_ROWS);
        for (int i = 0; i < count; i++) {
            JsonNode feat = features.get(i);
            BulkImportModels.BulkImportRowPreview row = parseGeoJsonFeature(i + 1, feat, request);
            previews.add(row);
        }
        return finalizeImport("GEOJSON", previews, request);
    }

    public String sampleCsvTemplate() {
        return "\uFEFFtitle,latitude,longitude,geofenceMeters,rewardPool,minSubmissions,templateId,skills,description\r\n"
                + "图书馆北门街景实采,34.033850,108.764920,120,25,1,tpl_ai_dataset,\"photo,gps\",拍摄入口全景及标牌清晰图\r\n"
                + "东区充电桩巡检点-01,34.031210,108.768140,100,20,1,tpl_facility_inspection,\"photo,gps\",检查外观与指示灯状态\r\n"
                + "商业街南口门店核查,34.028940,108.762380,100,15,1,tpl_poi_audit,\"photo,gps\",确认门头与营业状态\r\n";
    }

    public String sampleGeoJsonTemplate() {
        return "{\n"
                + "  \"type\": \"FeatureCollection\",\n"
                + "  \"features\": [\n"
                + "    {\n"
                + "      \"type\": \"Feature\",\n"
                + "      \"geometry\": { \"type\": \"Point\", \"coordinates\": [108.764920, 34.033850] },\n"
                + "      \"properties\": {\n"
                + "        \"title\": \"图书馆北门街景实采\",\n"
                + "        \"geofenceMeters\": 120,\n"
                + "        \"rewardPool\": 25,\n"
                + "        \"minSubmissions\": 1,\n"
                + "        \"templateId\": \"tpl_ai_dataset\",\n"
                + "        \"skills\": [\"photo\", \"gps\"],\n"
                + "        \"description\": \"拍摄入口全景及标牌清晰图\"\n"
                + "      }\n"
                + "    },\n"
                + "    {\n"
                + "      \"type\": \"Feature\",\n"
                + "      \"geometry\": { \"type\": \"Point\", \"coordinates\": [108.768140, 34.031210] },\n"
                + "      \"properties\": {\n"
                + "        \"title\": \"东区充电桩巡检点-01\",\n"
                + "        \"geofenceMeters\": 100,\n"
                + "        \"rewardPool\": 20,\n"
                + "        \"minSubmissions\": 1,\n"
                + "        \"templateId\": \"tpl_facility_inspection\",\n"
                + "        \"skills\": [\"photo\", \"gps\"],\n"
                + "        \"description\": \"检查外观与指示灯状态\"\n"
                + "      }\n"
                + "    }\n"
                + "  ]\n"
                + "}\n";
    }

    private BulkImportModels.BulkImportResponse finalizeImport(
            String format,
            List<BulkImportModels.BulkImportRowPreview> previews,
            BulkImportModels.BulkImportRequest request) {
        int valid = 0;
        int errors = 0;
        List<LiveTaskView> created = new ArrayList<>();
        for (BulkImportModels.BulkImportRowPreview row : previews) {
            if (row.isValid()) {
                valid++;
            } else {
                errors++;
            }
        }
        if (!request.isDryRun()) {
            boolean openForClaim = request.getOpenForClaim() == null || request.getOpenForClaim().booleanValue();
            for (BulkImportModels.BulkImportRowPreview row : previews) {
                if (!row.isValid()) {
                    continue;
                }
                CreateTaskRequest ctr = new CreateTaskRequest();
                ctr.setTitle(row.getTitle());
                ctr.setDescription(row.getDescription());
                ctr.setLatitude(row.getLatitude());
                ctr.setLongitude(row.getLongitude());
                ctr.setGeofenceMeters(Double.valueOf(row.getGeofenceMeters()));
                ctr.setCoordinateMode("GEO");
                ctr.setTaskType("PHOTO");
                ctr.setRewardPool(Double.valueOf(row.getRewardPool()));
                ctr.setMinSubmissions(Integer.valueOf(row.getMinSubmissions()));
                ctr.setFormTemplateId(row.getFormTemplateId());
                ctr.setVerificationMode(row.getVerificationMode());
                ctr.setAutoSettleOnMinSubmissions(Boolean.FALSE);
                ctr.setOpenForClaim(Boolean.valueOf(openForClaim));
                ctr.setRequiredSkills(row.getRequiredSkills());
                created.add(liveCrowdService.createTask(ctr));
            }
        }

        BulkImportModels.BulkImportResponse resp = new BulkImportModels.BulkImportResponse();
        resp.setFormat(format);
        resp.setDryRun(request.isDryRun());
        resp.setTotalRows(previews.size());
        resp.setValidRows(valid);
        resp.setErrorRows(errors);
        resp.setCreatedCount(created.size());
        resp.setPreviewRows(previews);
        resp.setCreatedTasks(created);
        return resp;
    }

    private BulkImportModels.BulkImportRowPreview parseCsvRow(
            int rowIndex,
            List<String> cells,
            Map<String, Integer> colIndex,
            BulkImportModels.BulkImportRequest defaults) {
        BulkImportModels.BulkImportRowPreview row = new BulkImportModels.BulkImportRowPreview();
        row.setRowIndex(rowIndex);

        String title = readCell(cells, colIndex.get("title"));
        if (title.isEmpty()) {
            title = "批量采集点 #" + (rowIndex - 1);
        }
        row.setTitle(title);
        row.setDescription(readCell(cells, colIndex.get("description")));

        Double lat = parseDoubleOrNull(readCell(cells, colIndex.get("latitude")));
        Double lng = parseDoubleOrNull(readCell(cells, colIndex.get("longitude")));
        row.setLatitude(lat);
        row.setLongitude(lng);

        Double geofence = parseDoubleOrNull(readCell(cells, colIndex.get("geofenceMeters")));
        if (geofence == null) {
            geofence = defaults.getDefaultGeofenceMeters();
        }
        row.setGeofenceMeters(GeoUtils.normalizeGeofenceMeters(geofence));

        Double reward = parseDoubleOrNull(readCell(cells, colIndex.get("rewardPool")));
        if (reward == null) {
            reward = defaults.getDefaultRewardPool() != null ? defaults.getDefaultRewardPool() : Double.valueOf(20.0);
        }
        row.setRewardPool(Math.max(0.0, reward.doubleValue()));

        Integer minSub = parseIntOrNull(readCell(cells, colIndex.get("minSubmissions")));
        if (minSub == null) {
            minSub = defaults.getDefaultMinSubmissions() != null ? defaults.getDefaultMinSubmissions() : Integer.valueOf(1);
        }
        row.setMinSubmissions(Math.max(1, minSub.intValue()));

        String tplId = readCell(cells, colIndex.get("templateId"));
        if (tplId.isEmpty()) {
            tplId = defaults.getDefaultFormTemplateId() != null ? defaults.getDefaultFormTemplateId().trim() : "";
        }
        row.setFormTemplateId(tplId.isEmpty() ? null : tplId);

        String verMode = readCell(cells, colIndex.get("verificationMode"));
        if (verMode.isEmpty()) {
            verMode = defaults.getDefaultVerificationMode();
        }
        row.setVerificationMode(VerificationMode.fromString(verMode, VerificationMode.MANUAL_REVIEW).name());
        row.setRequiredSkills(parseSkillTokens(readCell(cells, colIndex.get("skills"))));

        if (!GeoUtils.isValidLatLng(lat, lng)) {
            row.setValid(false);
            row.setError("经纬度缺失或超出 WGS84 合法范围 (-90..90, -180..180)");
        }
        return row;
    }

    private BulkImportModels.BulkImportRowPreview parseGeoJsonFeature(
            int idx, JsonNode feat, BulkImportModels.BulkImportRequest defaults) {
        BulkImportModels.BulkImportRowPreview row = new BulkImportModels.BulkImportRowPreview();
        row.setRowIndex(idx);
        JsonNode props = feat.path("properties");
        JsonNode geom = feat.path("geometry");

        String title = firstNonBlank(
                props.path("title").asText(""),
                props.path("name").asText(""),
                props.path("名称").asText("")
        );
        row.setTitle(title.isEmpty() ? "GeoJSON 点位 #" + idx : title);
        row.setDescription(firstNonBlank(
                props.path("description").asText(""),
                props.path("说明").asText(""),
                props.path("note").asText("")
        ));

        Double lat = null;
        Double lng = null;
        if ("Point".equalsIgnoreCase(geom.path("type").asText()) && geom.path("coordinates").isArray()
                && geom.path("coordinates").size() >= 2) {
            JsonNode coords = geom.path("coordinates");
            if (coords.get(0).isNumber() && coords.get(1).isNumber()) {
                lng = Double.valueOf(coords.get(0).asDouble());
                lat = Double.valueOf(coords.get(1).asDouble());
            }
        }
        row.setLatitude(lat);
        row.setLongitude(lng);

        Double geofence = props.has("geofenceMeters") && props.get("geofenceMeters").isNumber()
                ? Double.valueOf(props.get("geofenceMeters").asDouble())
                : defaults.getDefaultGeofenceMeters();
        row.setGeofenceMeters(GeoUtils.normalizeGeofenceMeters(geofence));

        double reward = props.has("rewardPool") && props.get("rewardPool").isNumber()
                ? props.get("rewardPool").asDouble()
                : (defaults.getDefaultRewardPool() != null ? defaults.getDefaultRewardPool().doubleValue() : 20.0);
        row.setRewardPool(Math.max(0.0, reward));

        int minSub = props.has("minSubmissions") && props.get("minSubmissions").isNumber()
                ? props.get("minSubmissions").asInt()
                : (defaults.getDefaultMinSubmissions() != null ? defaults.getDefaultMinSubmissions().intValue() : 1);
        row.setMinSubmissions(Math.max(1, minSub));

        String tplId = firstNonBlank(
                props.path("templateId").asText(""),
                props.path("formTemplateId").asText(""),
                defaults.getDefaultFormTemplateId() == null ? "" : defaults.getDefaultFormTemplateId()
        );
        row.setFormTemplateId(tplId.isEmpty() ? null : tplId);

        String verMode = firstNonBlank(
                props.path("verificationMode").asText(""),
                defaults.getDefaultVerificationMode() == null ? "" : defaults.getDefaultVerificationMode()
        );
        row.setVerificationMode(VerificationMode.fromString(verMode, VerificationMode.MANUAL_REVIEW).name());

        List<String> skills = new ArrayList<>();
        JsonNode skillsNode = props.path("skills");
        if (skillsNode.isArray()) {
            for (JsonNode s : skillsNode) {
                String txt = s.asText("").trim();
                if (!txt.isEmpty()) {
                    skills.add(txt);
                }
            }
        } else if (skillsNode.isTextual()) {
            skills = parseSkillTokens(skillsNode.asText());
        }
        row.setRequiredSkills(skills);

        if (!GeoUtils.isValidLatLng(lat, lng)) {
            row.setValid(false);
            row.setError("Feature 缺少合法 Point 经纬度坐标 [lng, lat]");
        }
        return row;
    }

    private static Map<String, Integer> mapCsvColumns(List<String> headers) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            String h = headers.get(i) == null ? "" : headers.get(i).trim().toLowerCase(Locale.ROOT);
            if (h.equals("title") || h.equals("name") || h.equals("任务名") || h.equals("名称") || h.equals("点位名")) {
                map.putIfAbsent("title", Integer.valueOf(i));
            } else if (h.equals("lat") || h.equals("latitude") || h.equals("纬度")) {
                map.putIfAbsent("latitude", Integer.valueOf(i));
            } else if (h.equals("lng") || h.equals("lon") || h.equals("longitude") || h.equals("经度")) {
                map.putIfAbsent("longitude", Integer.valueOf(i));
            } else if (h.equals("geofencemeters") || h.equals("geofence") || h.equals("radiusmeters")
                    || h.equals("围栏") || h.equals("围栏米数") || h.equals("半径米")) {
                map.putIfAbsent("geofenceMeters", Integer.valueOf(i));
            } else if (h.equals("rewardpool") || h.equals("reward") || h.equals("奖励") || h.equals("赏金")) {
                map.putIfAbsent("rewardPool", Integer.valueOf(i));
            } else if (h.equals("minsubmissions") || h.equals("count") || h.equals("份数") || h.equals("需采集份数")) {
                map.putIfAbsent("minSubmissions", Integer.valueOf(i));
            } else if (h.equals("templateid") || h.equals("formtemplateid") || h.equals("模板") || h.equals("表单模板")) {
                map.putIfAbsent("templateId", Integer.valueOf(i));
            } else if (h.equals("verificationmode") || h.equals("验收方式")) {
                map.putIfAbsent("verificationMode", Integer.valueOf(i));
            } else if (h.equals("skills") || h.equals("requiredskills") || h.equals("技能")) {
                map.putIfAbsent("skills", Integer.valueOf(i));
            } else if (h.equals("description") || h.equals("desc") || h.equals("note") || h.equals("说明") || h.equals("备注")) {
                map.putIfAbsent("description", Integer.valueOf(i));
            }
        }
        return map;
    }

    private static List<List<String>> parseCsvRows(String content) {
        List<List<String>> rows = new ArrayList<>();
        List<String> currentRow = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < content.length() && content.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(c);
                }
            } else {
                if (c == '"') {
                    inQuotes = true;
                } else if (c == ',') {
                    currentRow.add(field.toString());
                    field.setLength(0);
                } else if (c == '\r' || c == '\n') {
                    if (c == '\r' && i + 1 < content.length() && content.charAt(i + 1) == '\n') {
                        i++;
                    }
                    currentRow.add(field.toString());
                    field.setLength(0);
                    rows.add(currentRow);
                    currentRow = new ArrayList<>();
                } else {
                    field.append(c);
                }
            }
        }
        if (field.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(field.toString());
            rows.add(currentRow);
        }
        return rows;
    }

    private static String stripBom(String text) {
        if (text != null && !text.isEmpty() && text.charAt(0) == '\uFEFF') {
            return text.substring(1);
        }
        return text;
    }

    private static boolean isAllBlank(List<String> cells) {
        for (String c : cells) {
            if (c != null && !c.trim().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static String readCell(List<String> cells, Integer idx) {
        if (idx == null || idx.intValue() < 0 || idx.intValue() >= cells.size()) {
            return "";
        }
        String raw = cells.get(idx.intValue());
        return raw == null ? "" : raw.trim();
    }

    private static Double parseDoubleOrNull(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            double v = Double.parseDouble(raw.trim());
            return Double.isFinite(v) ? Double.valueOf(v) : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static Integer parseIntOrNull(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return null;
        }
        try {
            return Integer.valueOf(Integer.parseInt(raw.trim()));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static List<String> parseSkillTokens(String raw) {
        List<String> list = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) {
            return list;
        }
        for (String part : raw.split("[,;|\\s]+")) {
            String t = part.trim();
            if (!t.isEmpty() && !list.contains(t)) {
                list.add(t);
            }
        }
        return list;
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return "";
    }
}
