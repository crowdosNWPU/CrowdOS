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
 * Single field definition inside a customizable field-collection {@link FormTemplate}.
 *
 * <p>Supported {@code type} values: {@code PHOTO}, {@code SINGLE_SELECT}, {@code MULTI_SELECT},
 * {@code NUMBER}, {@code TEXT}, and {@code LOCATION_CHECK}.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public class FormFieldSpec {

    private String id;
    private String label;
    private String type = "TEXT";
    private boolean required;
    private String placeholder;
    private List<String> options = new ArrayList<>();
    private Double minValue;
    private Double maxValue;
    private String unit;
    private Integer minPhotos;
    private Integer maxPhotos;
    private Boolean cameraOnly;
    private VisibleWhenRule visibleWhen;

    public FormFieldSpec() {
    }

    public FormFieldSpec(FormFieldSpec other) {
        if (other != null) {
            this.id = other.id;
            this.label = other.label;
            this.type = other.type;
            this.required = other.required;
            this.placeholder = other.placeholder;
            this.options = other.options == null ? new ArrayList<>() : new ArrayList<>(other.options);
            this.minValue = other.minValue;
            this.maxValue = other.maxValue;
            this.unit = other.unit;
            this.minPhotos = other.minPhotos;
            this.maxPhotos = other.maxPhotos;
            this.cameraOnly = other.cameraOnly;
            this.visibleWhen = other.visibleWhen == null ? null : new VisibleWhenRule(other.visibleWhen);
        }
    }

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public boolean isRequired() {
        return required;
    }

    public void setRequired(boolean required) {
        this.required = required;
    }

    public String getPlaceholder() {
        return placeholder;
    }

    public void setPlaceholder(String placeholder) {
        this.placeholder = placeholder;
    }

    public List<String> getOptions() {
        return options;
    }

    public void setOptions(List<String> options) {
        this.options = options == null ? new ArrayList<>() : new ArrayList<>(options);
    }

    public Double getMinValue() {
        return minValue;
    }

    public void setMinValue(Double minValue) {
        this.minValue = minValue;
    }

    public Double getMaxValue() {
        return maxValue;
    }

    public void setMaxValue(Double maxValue) {
        this.maxValue = maxValue;
    }

    public String getUnit() {
        return unit;
    }

    public void setUnit(String unit) {
        this.unit = unit;
    }

    public Integer getMinPhotos() {
        return minPhotos;
    }

    public void setMinPhotos(Integer minPhotos) {
        this.minPhotos = minPhotos;
    }

    public Integer getMaxPhotos() {
        return maxPhotos;
    }

    public void setMaxPhotos(Integer maxPhotos) {
        this.maxPhotos = maxPhotos;
    }

    public Boolean getCameraOnly() {
        return cameraOnly;
    }

    public void setCameraOnly(Boolean cameraOnly) {
        this.cameraOnly = cameraOnly;
    }

    public VisibleWhenRule getVisibleWhen() {
        return visibleWhen;
    }

    public void setVisibleWhen(VisibleWhenRule visibleWhen) {
        this.visibleWhen = visibleWhen == null ? null : new VisibleWhenRule(visibleWhen);
    }
}
