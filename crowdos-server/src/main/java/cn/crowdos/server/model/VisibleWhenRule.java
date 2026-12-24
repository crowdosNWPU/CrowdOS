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
package cn.crowdos.server.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Conditional visibility rule for a {@link FormFieldSpec} inside a dynamic collection form.
 *
 * <p>Supported {@code operator} values:
 * {@code EQUALS}, {@code NOT_EQUALS}, {@code IN}, {@code CONTAINS}, {@code GT}, {@code LT},
 * and {@code NON_EMPTY}.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class VisibleWhenRule {

    private String fieldId;
    private String operator = "EQUALS";
    private String value;
    private List<String> values = new ArrayList<>();

    public VisibleWhenRule() {
    }

    public VisibleWhenRule(String fieldId, String operator, String value, List<String> values) {
        this.fieldId = fieldId;
        setOperator(operator);
        this.value = value;
        setValues(values);
    }

    public VisibleWhenRule(VisibleWhenRule other) {
        if (other != null) {
            this.fieldId = other.fieldId;
            this.operator = other.operator;
            this.value = other.value;
            this.values = other.values == null ? new ArrayList<>() : new ArrayList<>(other.values);
        }
    }

    public String getFieldId() {
        return fieldId;
    }

    public void setFieldId(String fieldId) {
        this.fieldId = (fieldId == null || fieldId.trim().isEmpty()) ? null : fieldId.trim();
    }

    public String getOperator() {
        return operator;
    }

    public void setOperator(String operator) {
        this.operator = (operator == null || operator.trim().isEmpty())
                ? "EQUALS"
                : operator.trim().toUpperCase(Locale.ROOT);
    }

    public String getValue() {
        return value;
    }

    public void setValue(String value) {
        this.value = value;
    }

    public List<String> getValues() {
        return values;
    }

    public void setValues(List<String> values) {
        this.values = values == null ? new ArrayList<>() : new ArrayList<>(values);
    }
}
