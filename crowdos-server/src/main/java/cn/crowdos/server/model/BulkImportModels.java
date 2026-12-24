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
 * Request/response DTOs for CSV and GeoJSON bulk task import with dry-run validation.
 */
public final class BulkImportModels {

    private BulkImportModels() {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BulkImportRequest {
        private String content;
        private String defaultFormTemplateId;
        private Double defaultGeofenceMeters;
        private Double defaultRewardPool;
        private Integer defaultMinSubmissions;
        private String defaultVerificationMode;
        private Boolean openForClaim;
        private boolean dryRun;

        public String getContent() {
            return content;
        }

        public void setContent(String content) {
            this.content = content;
        }

        public String getDefaultFormTemplateId() {
            return defaultFormTemplateId;
        }

        public void setDefaultFormTemplateId(String defaultFormTemplateId) {
            this.defaultFormTemplateId = defaultFormTemplateId;
        }

        public Double getDefaultGeofenceMeters() {
            return defaultGeofenceMeters;
        }

        public void setDefaultGeofenceMeters(Double defaultGeofenceMeters) {
            this.defaultGeofenceMeters = defaultGeofenceMeters;
        }

        public Double getDefaultRewardPool() {
            return defaultRewardPool;
        }

        public void setDefaultRewardPool(Double defaultRewardPool) {
            this.defaultRewardPool = defaultRewardPool;
        }

        public Integer getDefaultMinSubmissions() {
            return defaultMinSubmissions;
        }

        public void setDefaultMinSubmissions(Integer defaultMinSubmissions) {
            this.defaultMinSubmissions = defaultMinSubmissions;
        }

        public String getDefaultVerificationMode() {
            return defaultVerificationMode;
        }

        public void setDefaultVerificationMode(String defaultVerificationMode) {
            this.defaultVerificationMode = defaultVerificationMode;
        }

        public Boolean getOpenForClaim() {
            return openForClaim;
        }

        public void setOpenForClaim(Boolean openForClaim) {
            this.openForClaim = openForClaim;
        }

        public boolean isDryRun() {
            return dryRun;
        }

        public void setDryRun(boolean dryRun) {
            this.dryRun = dryRun;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BulkImportRowPreview {
        private int rowIndex;
        private String title;
        private String description;
        private Double latitude;
        private Double longitude;
        private double geofenceMeters;
        private double rewardPool;
        private int minSubmissions;
        private String formTemplateId;
        private String verificationMode;
        private List<String> requiredSkills = new ArrayList<>();
        private boolean valid = true;
        private String error;

        public int getRowIndex() {
            return rowIndex;
        }

        public void setRowIndex(int rowIndex) {
            this.rowIndex = rowIndex;
        }

        public String getTitle() {
            return title;
        }

        public void setTitle(String title) {
            this.title = title;
        }

        public String getDescription() {
            return description;
        }

        public void setDescription(String description) {
            this.description = description;
        }

        public Double getLatitude() {
            return latitude;
        }

        public void setLatitude(Double latitude) {
            this.latitude = latitude;
        }

        public Double getLongitude() {
            return longitude;
        }

        public void setLongitude(Double longitude) {
            this.longitude = longitude;
        }

        public double getGeofenceMeters() {
            return geofenceMeters;
        }

        public void setGeofenceMeters(double geofenceMeters) {
            this.geofenceMeters = geofenceMeters;
        }

        public double getRewardPool() {
            return rewardPool;
        }

        public void setRewardPool(double rewardPool) {
            this.rewardPool = rewardPool;
        }

        public int getMinSubmissions() {
            return minSubmissions;
        }

        public void setMinSubmissions(int minSubmissions) {
            this.minSubmissions = minSubmissions;
        }

        public String getFormTemplateId() {
            return formTemplateId;
        }

        public void setFormTemplateId(String formTemplateId) {
            this.formTemplateId = formTemplateId;
        }

        public String getVerificationMode() {
            return verificationMode;
        }

        public void setVerificationMode(String verificationMode) {
            this.verificationMode = verificationMode;
        }

        public List<String> getRequiredSkills() {
            return requiredSkills;
        }

        public void setRequiredSkills(List<String> requiredSkills) {
            this.requiredSkills = requiredSkills == null ? new ArrayList<>() : new ArrayList<>(requiredSkills);
        }

        public boolean isValid() {
            return valid;
        }

        public void setValid(boolean valid) {
            this.valid = valid;
        }

        public String getError() {
            return error;
        }

        public void setError(String error) {
            this.error = error;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class BulkImportResponse {
        private String format;
        private boolean dryRun;
        private int totalRows;
        private int validRows;
        private int errorRows;
        private int createdCount;
        private List<BulkImportRowPreview> previewRows = new ArrayList<>();
        private List<LiveTaskView> createdTasks = new ArrayList<>();

        public String getFormat() {
            return format;
        }

        public void setFormat(String format) {
            this.format = format;
        }

        public boolean isDryRun() {
            return dryRun;
        }

        public void setDryRun(boolean dryRun) {
            this.dryRun = dryRun;
        }

        public int getTotalRows() {
            return totalRows;
        }

        public void setTotalRows(int totalRows) {
            this.totalRows = totalRows;
        }

        public int getValidRows() {
            return validRows;
        }

        public void setValidRows(int validRows) {
            this.validRows = validRows;
        }

        public int getErrorRows() {
            return errorRows;
        }

        public void setErrorRows(int errorRows) {
            this.errorRows = errorRows;
        }

        public int getCreatedCount() {
            return createdCount;
        }

        public void setCreatedCount(int createdCount) {
            this.createdCount = createdCount;
        }

        public List<BulkImportRowPreview> getPreviewRows() {
            return previewRows;
        }

        public void setPreviewRows(List<BulkImportRowPreview> previewRows) {
            this.previewRows = previewRows == null ? new ArrayList<>() : new ArrayList<>(previewRows);
        }

        public List<LiveTaskView> getCreatedTasks() {
            return createdTasks;
        }

        public void setCreatedTasks(List<LiveTaskView> createdTasks) {
            this.createdTasks = createdTasks == null ? new ArrayList<>() : new ArrayList<>(createdTasks);
        }
    }
}
