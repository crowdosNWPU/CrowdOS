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

/**
 * Reusable field-collection form template persisted in {@code crowdos_form_templates}
 * and attached to tasks for structured mobile capture and dataset export.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class FormTemplate {

    private String id;
    private String name;
    private String category = "CUSTOM";
    private String description;
    private boolean builtin;
    private double defaultGeofenceMeters = 150.0;
    private String defaultVerificationMode = VerificationMode.MANUAL_REVIEW.name();
    private List<FormFieldSpec> fields = new ArrayList<>();
    private long createdAt;
    private long updatedAt;

    public FormTemplate() {
    }

    public FormTemplate(FormTemplate other) {
        if (other != null) {
            this.id = other.id;
            this.name = other.name;
            this.category = other.category;
            this.description = other.description;
            this.builtin = other.builtin;
            this.defaultGeofenceMeters = other.defaultGeofenceMeters;
            this.defaultVerificationMode = other.defaultVerificationMode;
            this.fields = new ArrayList<>();
            if (other.fields != null) {
                for (FormFieldSpec spec : other.fields) {
                    if (spec != null) {
                        this.fields.add(new FormFieldSpec(spec));
                    }
                }
            }
            this.createdAt = other.createdAt;
            this.updatedAt = other.updatedAt;
        }
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public boolean isBuiltin() {
        return builtin;
    }

    public void setBuiltin(boolean builtin) {
        this.builtin = builtin;
    }

    public double getDefaultGeofenceMeters() {
        return defaultGeofenceMeters;
    }

    public void setDefaultGeofenceMeters(double defaultGeofenceMeters) {
        this.defaultGeofenceMeters = defaultGeofenceMeters;
    }

    public String getDefaultVerificationMode() {
        return defaultVerificationMode;
    }

    public void setDefaultVerificationMode(String defaultVerificationMode) {
        this.defaultVerificationMode = defaultVerificationMode;
    }

    public List<FormFieldSpec> getFields() {
        return fields;
    }

    public void setFields(List<FormFieldSpec> fields) {
        this.fields = new ArrayList<>();
        if (fields != null) {
            for (FormFieldSpec spec : fields) {
                if (spec != null) {
                    this.fields.add(new FormFieldSpec(spec));
                }
            }
        }
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }
}
