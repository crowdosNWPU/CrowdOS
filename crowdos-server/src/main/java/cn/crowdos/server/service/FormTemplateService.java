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

import cn.crowdos.server.model.FormFieldSpec;
import cn.crowdos.server.model.FormTemplate;
import cn.crowdos.server.model.VerificationMode;
import cn.crowdos.server.model.VisibleWhenRule;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Manages reusable field-collection {@link FormTemplate} schemas backed by {@link RuntimeStateStore}.
 *
 * <p>Automatically seeds 3 ready-to-use industry templates on first boot:
 * <ol>
 *   <li>{@code tpl_ai_dataset} — AI Physical-World Dataset Capture;</li>
 *   <li>{@code tpl_facility_inspection} — Campus / Park Facility Inspection;</li>
 *   <li>{@code tpl_poi_audit} — Offline POI &amp; Storefront Verification.</li>
 * </ol>
 * </p>
 */
@Service
public class FormTemplateService {

    public static final String TPL_AI_DATASET = "tpl_ai_dataset";
    public static final String TPL_FACILITY_INSPECTION = "tpl_facility_inspection";
    public static final String TPL_POI_AUDIT = "tpl_poi_audit";

    private static final Set<String> VALID_FIELD_TYPES = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(
                    "PHOTO", "SINGLE_SELECT", "MULTI_SELECT", "NUMBER", "TEXT", "LOCATION_CHECK"
            ))
    );

    private static final Set<String> VALID_VISIBLE_WHEN_OPERATORS = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(
                    "EQUALS", "NOT_EQUALS", "IN", "CONTAINS", "GT", "LT", "NON_EMPTY"
            ))
    );

    private final RuntimeStateStore stateStore;
    private final Object lock = new Object();

    @Autowired
    public FormTemplateService(RuntimeStateStore stateStore) {
        this.stateStore = stateStore != null ? stateStore : new RuntimeStateStore((java.nio.file.Path) null);
        ensureBuiltInTemplates();
    }

    public List<FormTemplate> listTemplates() {
        synchronized (lock) {
            ensureBuiltInTemplates();
            return stateStore.listFormTemplates();
        }
    }

    public Optional<FormTemplate> findTemplate(String templateId) {
        if (templateId == null || templateId.trim().isEmpty()) {
            return Optional.empty();
        }
        synchronized (lock) {
            ensureBuiltInTemplates();
            return stateStore.findFormTemplate(templateId.trim());
        }
    }

    public FormTemplate getTemplate(String templateId) {
        return findTemplate(templateId)
                .orElseThrow(() -> new NoSuchElementException("Form template not found: " + templateId));
    }

    public FormTemplate createTemplate(FormTemplate request) {
        if (request == null) {
            throw new IllegalArgumentException("FormTemplate body must not be null");
        }
        synchronized (lock) {
            ensureBuiltInTemplates();
            FormTemplate normalized = normalizeTemplate(request, null, false);
            stateStore.saveFormTemplate(normalized);
            return new FormTemplate(normalized);
        }
    }

    public FormTemplate updateTemplate(String templateId, FormTemplate request) {
        if (templateId == null || templateId.trim().isEmpty()) {
            throw new IllegalArgumentException("templateId must not be blank");
        }
        if (request == null) {
            throw new IllegalArgumentException("FormTemplate body must not be null");
        }
        synchronized (lock) {
            ensureBuiltInTemplates();
            FormTemplate existing = stateStore.findFormTemplate(templateId.trim())
                    .orElseThrow(() -> new NoSuchElementException("Form template not found: " + templateId));
            if (existing.isBuiltin()) {
                throw new IllegalArgumentException(
                        "Built-in template '" + existing.getId() + "' is read-only; clone it to customize."
                );
            }
            FormTemplate updated = normalizeTemplate(request, existing.getId(), false);
            updated.setCreatedAt(existing.getCreatedAt());
            stateStore.saveFormTemplate(updated);
            return new FormTemplate(updated);
        }
    }

    public FormTemplate cloneTemplate(String sourceId, String customName) {
        synchronized (lock) {
            ensureBuiltInTemplates();
            FormTemplate source = stateStore.findFormTemplate(sourceId == null ? "" : sourceId.trim())
                    .orElseThrow(() -> new NoSuchElementException("Source form template not found: " + sourceId));
            FormTemplate copy = new FormTemplate(source);
            copy.setId("tpl_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8));
            copy.setBuiltin(false);
            String targetName = (customName == null || customName.trim().isEmpty())
                    ? source.getName() + "（自定义副本）"
                    : customName.trim();
            copy.setName(targetName);
            long now = System.currentTimeMillis();
            copy.setCreatedAt(now);
            copy.setUpdatedAt(now);
            stateStore.saveFormTemplate(copy);
            return new FormTemplate(copy);
        }
    }

    public boolean deleteTemplate(String templateId) {
        if (templateId == null || templateId.trim().isEmpty()) {
            return false;
        }
        synchronized (lock) {
            ensureBuiltInTemplates();
            Optional<FormTemplate> existing = stateStore.findFormTemplate(templateId.trim());
            if (!existing.isPresent()) {
                return false;
            }
            if (existing.get().isBuiltin()) {
                throw new IllegalArgumentException("Built-in template '" + templateId + "' cannot be deleted");
            }
            return stateStore.deleteFormTemplate(templateId.trim());
        }
    }

    private FormTemplate normalizeTemplate(FormTemplate raw, String forcedId, boolean builtin) {
        String name = raw.getName() == null ? "" : raw.getName().trim();
        if (name.isEmpty()) {
            throw new IllegalArgumentException("Template name must not be blank");
        }
        List<FormFieldSpec> fields = raw.getFields();
        if (fields == null || fields.isEmpty()) {
            throw new IllegalArgumentException("Template must contain at least one field");
        }

        List<FormFieldSpec> cleanedFields = new ArrayList<>();
        Set<String> seenIds = new LinkedHashSet<>();
        int idx = 1;
        for (FormFieldSpec f : fields) {
            if (f == null) {
                continue;
            }
            String fid = (f.getId() == null || f.getId().trim().isEmpty())
                    ? "field_" + idx
                    : f.getId().trim().replaceAll("[^a-zA-Z0-9_\\-]", "_");
            while (seenIds.contains(fid)) {
                fid = fid + "_" + idx;
            }
            seenIds.add(fid);

            String label = (f.getLabel() == null || f.getLabel().trim().isEmpty()) ? fid : f.getLabel().trim();
            String type = (f.getType() == null || f.getType().trim().isEmpty())
                    ? "TEXT"
                    : f.getType().trim().toUpperCase(Locale.ROOT);
            if (!VALID_FIELD_TYPES.contains(type)) {
                throw new IllegalArgumentException("Unsupported field type '" + type + "' in field " + fid);
            }
            if (("SINGLE_SELECT".equals(type) || "MULTI_SELECT".equals(type))
                    && (f.getOptions() == null || f.getOptions().isEmpty())) {
                throw new IllegalArgumentException("Select field '" + label + "' must declare at least one option");
            }

            FormFieldSpec clean = new FormFieldSpec(f);
            clean.setId(fid);
            clean.setLabel(label);
            clean.setType(type);
            if ("PHOTO".equals(type)) {
                int minP = f.getMinPhotos() == null ? (f.isRequired() ? 1 : 0) : Math.max(0, f.getMinPhotos());
                int maxP = f.getMaxPhotos() == null ? Math.max(1, minP) : Math.max(minP, Math.min(6, f.getMaxPhotos()));
                clean.setMinPhotos(Integer.valueOf(minP));
                clean.setMaxPhotos(Integer.valueOf(maxP));
                if (clean.getCameraOnly() == null) {
                    clean.setCameraOnly(Boolean.TRUE);
                }
            }
            VisibleWhenRule rule = clean.getVisibleWhen();
            if (rule != null) {
                if (rule.getFieldId() == null || rule.getFieldId().trim().isEmpty()) {
                    clean.setVisibleWhen(null);
                } else {
                    String depId = rule.getFieldId().trim();
                    if (fid.equals(depId)) {
                        throw new IllegalArgumentException(
                                "visibleWhen on field '" + fid + "' cannot reference itself"
                        );
                    }
                    String op = (rule.getOperator() == null || rule.getOperator().trim().isEmpty())
                            ? "EQUALS"
                            : rule.getOperator().trim().toUpperCase(Locale.ROOT);
                    if (!VALID_VISIBLE_WHEN_OPERATORS.contains(op)) {
                        throw new IllegalArgumentException(
                                "Unsupported visibleWhen operator '" + op + "' in field " + fid
                        );
                    }
                    VisibleWhenRule cleanRule = new VisibleWhenRule(depId, op, rule.getValue(), rule.getValues());
                    clean.setVisibleWhen(cleanRule);
                }
            }
            cleanedFields.add(clean);
            idx++;
        }

        if (cleanedFields.isEmpty()) {
            throw new IllegalArgumentException("Template must contain at least one valid field");
        }

        long now = System.currentTimeMillis();
        FormTemplate out = new FormTemplate();
        String id = forcedId;
        if (id == null || id.trim().isEmpty()) {
            String candidate = raw.getId() == null ? "" : raw.getId().trim().replaceAll("[^a-zA-Z0-9_\\-]", "_");
            id = candidate.isEmpty()
                    ? "tpl_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8)
                    : candidate;
        }
        out.setId(id);
        out.setName(name);
        String cat = raw.getCategory() == null || raw.getCategory().trim().isEmpty()
                ? "CUSTOM"
                : raw.getCategory().trim().toUpperCase(Locale.ROOT);
        out.setCategory(cat);
        out.setDescription(raw.getDescription() == null ? "" : raw.getDescription().trim());
        out.setBuiltin(builtin);
        out.setDefaultGeofenceMeters(GeoUtils.normalizeGeofenceMeters(Double.valueOf(raw.getDefaultGeofenceMeters())));
        out.setDefaultVerificationMode(
                VerificationMode.fromString(raw.getDefaultVerificationMode(), VerificationMode.MANUAL_REVIEW).name()
        );
        out.setFields(cleanedFields);
        out.setCreatedAt(raw.getCreatedAt() > 0L ? raw.getCreatedAt() : now);
        out.setUpdatedAt(now);
        return out;
    }

    /**
     * Evaluates a {@link FormFieldSpec}'s optional {@link VisibleWhenRule} against submitted
     * {@code answers}. Fields without a {@code visibleWhen} rule are always visible.
     *
     * @param field   form field definition
     * @param answers submitted form answers map
     * @return {@code true} if the field should be shown and validated; {@code false} if hidden
     */
    public static boolean isFieldVisible(FormFieldSpec field, Map<String, Object> answers) {
        if (field == null || field.getVisibleWhen() == null) {
            return true;
        }
        VisibleWhenRule rule = field.getVisibleWhen();
        if (rule.getFieldId() == null || rule.getFieldId().trim().isEmpty()) {
            return true;
        }
        Object depVal = answers == null ? null : answers.get(rule.getFieldId().trim());
        String op = (rule.getOperator() == null || rule.getOperator().trim().isEmpty())
                ? "EQUALS"
                : rule.getOperator().trim().toUpperCase(Locale.ROOT);
        String expected = rule.getValue() == null ? "" : rule.getValue().trim();

        if ("NON_EMPTY".equals(op)) {
            return isNonEmptyAnswer(depVal);
        }
        if ("EQUALS".equals(op)) {
            if (depVal == null) {
                return expected.isEmpty();
            }
            return String.valueOf(depVal).trim().equalsIgnoreCase(expected);
        }
        if ("NOT_EQUALS".equals(op)) {
            String actual = depVal == null ? "" : String.valueOf(depVal).trim();
            return !actual.equalsIgnoreCase(expected);
        }
        if ("IN".equals(op)) {
            List<String> candidates = new ArrayList<>();
            if (rule.getValues() != null && !rule.getValues().isEmpty()) {
                for (String v : rule.getValues()) {
                    if (v != null && !v.trim().isEmpty()) {
                        candidates.add(v.trim());
                    }
                }
            } else if (!expected.isEmpty()) {
                for (String part : expected.split(",")) {
                    if (!part.trim().isEmpty()) {
                        candidates.add(part.trim());
                    }
                }
            }
            if (candidates.isEmpty() || depVal == null) {
                return false;
            }
            if (depVal instanceof Collection<?>) {
                for (Object item : (Collection<?>) depVal) {
                    if (item == null) {
                        continue;
                    }
                    String s = String.valueOf(item).trim();
                    for (String c : candidates) {
                        if (s.equalsIgnoreCase(c)) {
                            return true;
                        }
                    }
                }
                return false;
            }
            String actual = String.valueOf(depVal).trim();
            for (String c : candidates) {
                if (actual.equalsIgnoreCase(c)) {
                    return true;
                }
            }
            return false;
        }
        if ("CONTAINS".equals(op)) {
            if (depVal == null || expected.isEmpty()) {
                return false;
            }
            if (depVal instanceof Collection<?>) {
                for (Object item : (Collection<?>) depVal) {
                    if (item != null && String.valueOf(item).trim().toLowerCase(Locale.ROOT)
                            .contains(expected.toLowerCase(Locale.ROOT))) {
                        return true;
                    }
                }
                return false;
            }
            return String.valueOf(depVal).trim().toLowerCase(Locale.ROOT)
                    .contains(expected.toLowerCase(Locale.ROOT));
        }
        if ("GT".equals(op) || "LT".equals(op)) {
            Double actualNum = parseFiniteDouble(depVal);
            Double expectedNum = parseFiniteDouble(expected);
            if (actualNum == null || expectedNum == null) {
                return false;
            }
            return "GT".equals(op)
                    ? actualNum.doubleValue() > expectedNum.doubleValue()
                    : actualNum.doubleValue() < expectedNum.doubleValue();
        }
        return true;
    }

    public static boolean isNonEmptyAnswer(Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof String) {
            return !((String) value).trim().isEmpty();
        }
        if (value instanceof Collection<?>) {
            return !((Collection<?>) value).isEmpty();
        }
        if (value instanceof Map<?, ?>) {
            return !((Map<?, ?>) value).isEmpty();
        }
        return true;
    }

    private static Double parseFiniteDouble(Object raw) {
        if (raw == null) {
            return null;
        }
        if (raw instanceof Number) {
            double v = ((Number) raw).doubleValue();
            return Double.isFinite(v) ? Double.valueOf(v) : null;
        }
        String s = String.valueOf(raw).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            double v = Double.parseDouble(s);
            return Double.isFinite(v) ? Double.valueOf(v) : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private void ensureBuiltInTemplates() {
        List<FormTemplate> existing = stateStore.listFormTemplates();
        Set<String> ids = new LinkedHashSet<>();
        for (FormTemplate t : existing) {
            ids.add(t.getId());
        }
        long seedTime = 1_700_000_000_000L;

        if (!ids.contains(TPL_AI_DATASET)) {
            FormTemplate ai = new FormTemplate();
            ai.setId(TPL_AI_DATASET);
            ai.setName("AI 实景数据采集");
            ai.setCategory("AI_DATASET");
            ai.setDescription("面向视觉/具身智能/城市计算数据集采集：强制实拍全景照 + 细节照 + 光照天气与遮挡多维标注。");
            ai.setBuiltin(true);
            ai.setDefaultGeofenceMeters(150.0);
            ai.setDefaultVerificationMode(VerificationMode.MANUAL_REVIEW.name());
            ai.setCreatedAt(seedTime);
            ai.setUpdatedAt(seedTime);
            ai.setFields(Arrays.asList(
                    photoField("overview_photo", "主体全景实拍", true, 1, 2, true),
                    photoField("detail_photo", "局部细节补充照（选填）", false, 0, 2, false),
                    singleSelect("lighting", "现场光照与天气", true,
                            Arrays.asList("晴天自然光", "阴天漫射光", "夜间/弱光", "室内照明", "雨雪雾天")),
                    multiSelect("scene_tags", "画面特征与遮挡情况", false,
                            Arrays.asList("画面清晰无遮挡", "行人/车辆部分遮挡", "强反光/逆光", "包含文字标牌", "存在施工围挡")),
                    textField("notes", "采集说明与备注", false, "补充拍摄角度、目标编号或环境异常说明...")
            ));
            stateStore.saveFormTemplate(ai);
        }

        if (!ids.contains(TPL_FACILITY_INSPECTION)) {
            FormTemplate insp = new FormTemplate();
            insp.setId(TPL_FACILITY_INSPECTION);
            insp.setName("园区/校园设施巡检");
            insp.setCategory("FACILITY_INSPECTION");
            insp.setDescription("面向校园/园区/物业/市政巡检与隐患整改：实拍留证 + 状态分级 + 隐患标签 + 整改建议。");
            insp.setBuiltin(true);
            insp.setDefaultGeofenceMeters(120.0);
            insp.setDefaultVerificationMode(VerificationMode.MANUAL_REVIEW.name());
            insp.setCreatedAt(seedTime + 1000L);
            insp.setUpdatedAt(seedTime + 1000L);
            insp.setFields(Arrays.asList(
                    photoField("site_photo", "现场实拍留证", true, 1, 3, true),
                    singleSelect("facility_status", "设施当前状态", true,
                            Arrays.asList("运行正常", "轻度异常（需关注）", "严重隐患（需立即整改）")),
                    multiSelect("issue_types", "异常类型（如有）", false,
                            Arrays.asList("外观破损", "积水/漏水", "占道/杂物堆积", "照明/供电故障", "标识缺失", "安全防护缺陷")),
                    numberField("severity_score", "现场环境读数 / 评分（选填）", false, 0.0, 100.0, "分/值"),
                    textField("rectification_note", "现场描述与整改建议", false, "记录具体位置、损坏程度或建议维修部门...")
            ));
            stateStore.saveFormTemplate(insp);
        }

        if (!ids.contains(TPL_POI_AUDIT)) {
            FormTemplate poi = new FormTemplate();
            poi.setId(TPL_POI_AUDIT);
            poi.setName("线下点位与门店核查");
            poi.setCategory("POI_AUDIT");
            poi.setDescription("面向地图 POI 核验、渠道门店督导与线下点位真实性盘点：门头实拍 + 营业状态 + 核实说明。");
            poi.setBuiltin(true);
            poi.setDefaultGeofenceMeters(100.0);
            poi.setDefaultVerificationMode(VerificationMode.MANUAL_REVIEW.name());
            poi.setCreatedAt(seedTime + 2000L);
            poi.setUpdatedAt(seedTime + 2000L);
            poi.setFields(Arrays.asList(
                    photoField("storefront_photo", "门头 / 点位实景照", true, 1, 2, true),
                    singleSelect("poi_status", "点位当前核实状态", true,
                            Arrays.asList("正常存在/营业中", "暂停营业/装修中", "已搬迁或关闭", "名称/坐标信息不符")),
                    textField("verified_name", "现场实际名称/门牌号", false, "如与任务标题不一致请填写现场实际招牌名称"),
                    textField("audit_note", "核查备注", false, "补充营业时间、联系人或无法进入原因...")
            ));
            stateStore.saveFormTemplate(poi);
        }
    }

    private static FormFieldSpec photoField(
            String id, String label, boolean required, int minPhotos, int maxPhotos, boolean cameraOnly) {
        FormFieldSpec f = new FormFieldSpec();
        f.setId(id);
        f.setLabel(label);
        f.setType("PHOTO");
        f.setRequired(required);
        f.setMinPhotos(Integer.valueOf(minPhotos));
        f.setMaxPhotos(Integer.valueOf(maxPhotos));
        f.setCameraOnly(Boolean.valueOf(cameraOnly));
        return f;
    }

    private static FormFieldSpec singleSelect(String id, String label, boolean required, List<String> options) {
        FormFieldSpec f = new FormFieldSpec();
        f.setId(id);
        f.setLabel(label);
        f.setType("SINGLE_SELECT");
        f.setRequired(required);
        f.setOptions(options);
        return f;
    }

    private static FormFieldSpec multiSelect(String id, String label, boolean required, List<String> options) {
        FormFieldSpec f = new FormFieldSpec();
        f.setId(id);
        f.setLabel(label);
        f.setType("MULTI_SELECT");
        f.setRequired(required);
        f.setOptions(options);
        return f;
    }

    private static FormFieldSpec numberField(
            String id, String label, boolean required, double min, double max, String unit) {
        FormFieldSpec f = new FormFieldSpec();
        f.setId(id);
        f.setLabel(label);
        f.setType("NUMBER");
        f.setRequired(required);
        f.setMinValue(Double.valueOf(min));
        f.setMaxValue(Double.valueOf(max));
        f.setUnit(unit);
        return f;
    }

    private static FormFieldSpec textField(String id, String label, boolean required, String placeholder) {
        FormFieldSpec f = new FormFieldSpec();
        f.setId(id);
        f.setLabel(label);
        f.setType("TEXT");
        f.setRequired(required);
        f.setPlaceholder(placeholder);
        return f;
    }
}
